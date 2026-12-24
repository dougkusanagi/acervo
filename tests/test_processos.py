"""Processos dos modelos: quedas, concorrência, inatividade e encerramento."""

import os
import signal
import subprocess
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor

import pytest
from fastapi.testclient import TestClient

from app import config, db, main, processos


def vivo(pid):
    if sys.platform == "win32":  # aqui, os.kill(pid, 0) enviaria Ctrl+C
        import ctypes

        kernel = ctypes.WinDLL("kernel32")
        kernel.OpenProcess.restype = ctypes.c_void_p
        processo = kernel.OpenProcess(0x00100000, False, pid)  # SYNCHRONIZE
        if not processo:
            return False
        try:
            return kernel.WaitForSingleObject(ctypes.c_void_p(processo), 0) != 0
        finally:
            kernel.CloseHandle(ctypes.c_void_p(processo))
    try:
        os.kill(pid, 0)
    except ProcessLookupError:
        return False
    # Um processo morto à espera do pai ainda responde ao sinal 0.
    with open(f"/proc/{pid}/stat") as f:
        return f.read().rsplit(")", 1)[1].split()[0] != "Z"


def esperar(condicao, prazo=8):
    fim = time.monotonic() + prazo
    while time.monotonic() < fim:
        if condicao():
            return True
        time.sleep(0.02)
    return False


@pytest.fixture
def criar():
    criados = []

    def _criar(funcao):
        criados.append(processos.Trabalhador("tests.modelo_de_teste", funcao))
        return criados[-1]

    yield _criar
    for t in criados:
        t.fechar()


def test_reaproveita_processo_separado(criar):
    t = criar("pid")
    assert t.pid is None  # nada é iniciado antes do primeiro pedido
    primeiro = t.pedir()
    assert primeiro == t.pid != os.getpid()
    assert t.pedir() == primeiro


def test_erro_do_modelo_chega_com_nome_e_mantem_processo(criar):
    t = criar("falhar")
    with pytest.raises(processos.ErroModelo, match="entrada ruim") as e:
        t.pedir()
    assert type(e.value).__name__ == "ValueError"
    assert vivo(t.pid)


def test_queda_durante_pedido_repete_uma_vez(criar, tmp_path):
    assert criar("cair_uma_vez").pedir(str(tmp_path / "marca")) == "recuperado"


def test_queda_repetida_vira_erro_e_nao_trava(criar):
    t = criar("cair_sempre")
    for _ in range(2):
        with pytest.raises(processos.ErroModelo, match="interrompido"):
            t.pedir()
    assert t.pid is None


def test_queda_enquanto_ocioso_nao_aparece(criar):
    t = criar("pid")
    antigo = t.pedir()
    os.kill(antigo, getattr(signal, "SIGKILL", signal.SIGTERM))
    assert t.pedir() != antigo


def test_pedidos_simultaneos_recebem_a_propria_resposta(criar):
    t = criar("dobro")
    with ThreadPoolExecutor(16) as pool:
        assert list(pool.map(t.pedir, range(200))) == [n * 2 for n in range(200)]


def test_encerra_por_inatividade_e_volta(criar, monkeypatch):
    monkeypatch.setattr(config, "descarga_segundos", lambda: 0.2)
    t = criar("pid")
    antigo = t.pedir()
    assert esperar(lambda: not vivo(antigo))
    assert t.pid is None
    assert t.pedir() != antigo


def test_pedido_mais_longo_que_o_prazo_nao_e_interrompido(criar, monkeypatch):
    monkeypatch.setattr(config, "descarga_segundos", lambda: 0.05)
    t = criar("pid")
    antigo = t.pedir()
    assert t.pedir(0.5) in (antigo, t.pid)


def test_pedidos_chegando_durante_a_descarga(criar, monkeypatch):
    monkeypatch.setattr(config, "descarga_segundos", lambda: 0.01)
    t = criar("dobro")
    encerrados = []
    original = t._encerrar_processo
    monkeypatch.setattr(t, "_encerrar_processo", lambda *a, **k: (encerrados.append(1), original(*a, **k)))

    def pedir(n):
        time.sleep((n % 7) * 0.005)
        return t.pedir(n)

    with ThreadPoolExecutor(4) as pool:
        for rodada in range(12):
            assert list(pool.map(pedir, range(8))) == [n * 2 for n in range(8)]
            time.sleep(0.008 + rodada * 0.001)
    assert encerrados  # a descarga aconteceu entre pedidos


def test_zero_mantem_carregado(criar, monkeypatch):
    monkeypatch.setattr(config, "descarga_segundos", lambda: 0)
    t = criar("pid")
    t.pedir()
    assert t._relogio is None


@pytest.mark.parametrize(
    ("valor", "segundos"), [("", 300), ("0", 0), ("0.5", 30), ("10", 600), ("abc", 300), ("-1", 300), ("nan", 300)]
)
def test_prazo_configuravel(monkeypatch, valor, segundos):
    monkeypatch.setenv("GALERIA_DESCARGA_MINUTOS", valor)
    assert config.descarga_segundos() == segundos


def test_encerramento_do_servidor_interrompe_pedido_sem_orfaos(criar, tmp_path):
    marca = tmp_path / "pid"
    t = criar("travar")
    erros = []

    def pedir():
        try:
            t.pedir(str(marca))
        except processos.ErroModelo as e:
            erros.append(str(e))

    with TestClient(main.app):
        pedido = threading.Thread(target=pedir)
        pedido.start()
        assert esperar(lambda: marca.exists() and marca.read_text())
        pid = int(marca.read_text())
        assert vivo(pid)
    assert not vivo(pid)
    pedido.join(5)
    assert not pedido.is_alive() and "encerrado" in erros[0]
    with pytest.raises(processos.ErroModelo):
        t.pedir(str(marca))  # não recria o processo depois do encerramento
    assert t.pid is None


@pytest.mark.parametrize("ocupado", [False, True])
def test_servidor_morto_a_forca_nao_deixa_orfaos(tmp_path, ocupado):
    marca = tmp_path / "pid"
    funcao = "travar" if ocupado else "pid"
    codigo = (
        "import pathlib, time\nfrom app.processos import Trabalhador\n"
        f"r = Trabalhador('tests.modelo_de_teste', '{funcao}').pedir({f'{str(marca)!r}' if ocupado else ''})\n"
        f"pathlib.Path({str(marca)!r}).write_text(str(r)); time.sleep(60)"
    )
    pai = subprocess.Popen([sys.executable, "-c", codigo], cwd=config.RAIZ)
    try:
        assert esperar(lambda: marca.exists() and marca.read_text())
        filho = int(marca.read_text())
        assert vivo(filho)
    finally:
        pai.kill()
        pai.wait()
    assert esperar(lambda: not vivo(filho))


def test_conexao_com_o_banco_fecha_ao_sair_do_with():
    import sqlite3

    with db.conectar() as con:
        con.execute("INSERT INTO config VALUES ('teste-fechar', '1')")
    with pytest.raises(sqlite3.ProgrammingError):
        con.execute("SELECT 1")
    assert db.ler_config("teste-fechar") == "1"
    with pytest.raises(RuntimeError), db.conectar() as con:
        con.execute("UPDATE config SET valor = '2' WHERE chave = 'teste-fechar'")
        raise RuntimeError
    assert db.ler_config("teste-fechar") == "1"
    with db.conectar() as con:
        con.execute("DELETE FROM config WHERE chave = 'teste-fechar'")


def test_revisao_fixada_so_para_o_modelo_padrao(monkeypatch):
    monkeypatch.delenv("GALERIA_MODELO", raising=False)
    monkeypatch.delenv("GALERIA_MODELO_REVISAO", raising=False)
    assert config.modelo_revisao() == config.REVISAO_MODELO
    monkeypatch.setenv("GALERIA_MODELO", "outro/modelo")
    assert config.modelo_revisao() is None
    monkeypatch.setenv("GALERIA_MODELO_REVISAO", "abc")
    assert config.modelo_revisao() == "abc"
