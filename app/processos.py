"""Modelos pesados em processos separados, encerrados após um tempo sem uso.

Descarregar um modelo dentro do servidor não devolve a memória: as bibliotecas (PyTorch, CUDA)
continuam presas ao processo. Por isso cada modelo roda num processo próprio, iniciado no
primeiro pedido. Encerrá-lo libera toda a RAM e a GPU que ele usava.

O servidor decide quando encerrar, com a mesma trava dos pedidos: um pedido nunca é entregue a um
processo que está saindo. Se o servidor morrer, a conexão se fecha e o processo do modelo sai.
"""

import importlib
import logging
import os
import queue
import signal
import subprocess
import sys
import threading
import time
import traceback
import weakref
from multiprocessing import Pipe

from . import config

if sys.platform == "win32":
    from multiprocessing.connection import PipeConnection as Connection
else:
    from multiprocessing.connection import Connection

log = logging.getLogger("galeria")

_todos: weakref.WeakSet = weakref.WeakSet()


class ErroModelo(RuntimeError):
    """Falha do modelo ou do processo dele."""


def _iniciar_processo(identificador: int, alvo: tuple[str, str]) -> subprocess.Popen:
    """Inicia o processo do modelo, que herda só a ponta dele da conexão."""
    caminho = os.pathsep.join(p for p in (str(config.RAIZ), os.environ.get("PYTHONPATH")) if p)
    ambiente = os.environ | {"PYTHONPATH": caminho}
    executavel = sys.executable
    if sys.platform == "win32":
        # O python.exe do ambiente virtual só abre outro processo; como o multiprocessing, chama o real direto.
        # Assim, encerrar o processo encerra o modelo.
        executavel = sys._base_executable
        ambiente["__PYVENV_LAUNCHER__"] = sys.executable
        os.set_handle_inheritable(identificador, True)
        heranca = {"startupinfo": subprocess.STARTUPINFO(lpAttributeList={"handle_list": [identificador]})}
    else:
        heranca = {"pass_fds": [identificador]}
    return subprocess.Popen(
        [executavel, "-m", "app.processos", str(identificador), *alvo],
        stdin=subprocess.DEVNULL,
        env=ambiente,
        **heranca,
    )


class Trabalhador:
    """Executa `funcao` do módulo `modulo` num processo à parte, um pedido por vez.

    A função precisa ser pura: se o processo cair, o pedido é repetido uma vez.
    """

    def __init__(self, modulo: str, funcao: str) -> None:
        self._alvo = (modulo, funcao)
        self._trava = threading.Lock()  # um pedido por vez; também protege o prazo de inatividade
        self._trava_processo = threading.Lock()  # criação e encerramento; nunca espera um pedido
        self._processo: subprocess.Popen | None = None
        self._conexao: Connection | None = None
        self._fechado = False
        self._ultimo_uso = 0.0
        self._relogio: threading.Timer | None = None
        _todos.add(self)

    @property
    def pid(self) -> int | None:
        processo = self._processo
        return processo.pid if processo else None

    def pedir(self, *args):
        with self._trava:
            try:
                ok, resultado = self._trocar(args)
            finally:
                self._ultimo_uso = time.monotonic()
                self._agendar(config.descarga_segundos())
        if ok:
            return resultado
        tipo, mensagem, pilha = resultado
        # Mantém o nome do erro original sem importar as bibliotecas do modelo no servidor.
        erro = type(tipo, (ErroModelo,), {})(mensagem)
        erro.add_note(pilha)
        raise erro

    def _trocar(self, args):
        for ultima in (False, True):
            conexao = self._abrir_processo()
            try:
                conexao.send(args)
                return conexao.recv()
            except (EOFError, OSError) as e:
                self._encerrar_processo()
                if ultima:
                    raise ErroModelo("O processo do modelo foi interrompido.") from e
                if not self._fechado:
                    log.warning("O processo de %s caiu. Repetindo o pedido.", self._alvo[0])

    def _abrir_processo(self) -> Connection:
        with self._trava_processo:
            if self._fechado:
                raise ErroModelo("O servidor está sendo encerrado.")
            if self._conexao is None:
                nossa, dele = Pipe()
                with dele:  # fecha a nossa cópia: a queda do processo precisa encerrar a conexão
                    self._processo = _iniciar_processo(dele.fileno(), self._alvo)
                self._conexao = nossa
            return self._conexao

    def _encerrar_processo(self, fechar: bool = False) -> None:
        with self._trava_processo:
            self._fechado = self._fechado or fechar
            processo = self._processo
            # Sem close(): outra thread pode estar lendo. O fim do processo já a libera, e a conexão
            # se fecha quando ninguém mais a usa.
            self._processo = self._conexao = None
            if processo:
                processo.kill()
                processo.wait()

    def _agendar(self, segundos: float) -> None:
        if self._relogio is None and self._conexao is not None and segundos > 0:
            self._relogio = threading.Timer(segundos, self._conferir_uso)
            self._relogio.daemon = True
            self._relogio.start()

    def _conferir_uso(self) -> None:
        with self._trava:
            self._relogio = None
            prazo = config.descarga_segundos()
            resta = self._ultimo_uso + prazo - time.monotonic()
            if resta > 0:
                self._agendar(resta)
            elif prazo > 0:
                self._encerrar_processo()

    def abrir(self) -> None:
        with self._trava_processo:
            self._fechado = False

    def fechar(self) -> None:
        """Encerra já, mesmo com um pedido em andamento, e recusa os próximos."""
        self._encerrar_processo(fechar=True)


def abrir_todos() -> None:
    for t in list(_todos):
        t.abrir()


def fechar_todos() -> None:
    for t in list(_todos):
        t.fechar()


def _atender(identificador: int, modulo: str, funcao: str) -> None:
    """Laço do processo do modelo."""
    signal.signal(signal.SIGINT, signal.SIG_IGN)  # no Ctrl+C, quem encerra é o servidor
    conexao = Connection(identificador)
    pedidos: queue.SimpleQueue = queue.SimpleQueue()

    def receber():
        # Em thread própria para sair logo que o servidor sumir, mesmo no meio de um pedido.
        try:
            while True:
                pedidos.put(conexao.recv())
        except (EOFError, OSError):
            os._exit(0)

    threading.Thread(target=receber, daemon=True).start()
    while True:
        args = pedidos.get()
        try:
            resposta = (True, getattr(importlib.import_module(modulo), funcao)(*args))
        except Exception as e:  # noqa: BLE001 -- o servidor recebe e relança qualquer falha
            resposta = (False, (type(e).__name__, str(e), traceback.format_exc()))
        conexao.send(resposta)


if __name__ == "__main__":
    _atender(int(sys.argv[1]), sys.argv[2], sys.argv[3])
