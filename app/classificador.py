"""Categorização com o modelo Laya e fila de processamento em segundo plano."""

import logging
import os
import threading

from . import config, db, metadata

log = logging.getLogger("galeria")


class Laya:
    """Carrega o modelo na primeira classificação e o mantém em memória."""

    def __init__(self) -> None:
        self._agente = None

    def classificar(self, texto: str, categorias: dict[str, str]) -> tuple[str, float]:
        if self._agente is None:
            os.environ.setdefault("USE_TF", "0")  # evita travamento descrito no cartão do modelo
            import laya

            self._agente = laya.load(config.modelo())
        pergunta = {
            "categoria": {
                "type": "choice",
                "instructions": "Qual é o assunto principal de `texto`?",
                "criteria": categorias,
            }
        }
        r = self._agente.predict({"texto": texto}, pergunta)["answers"]["categoria"]
        return r["choice"], float(r["answer_confidence"])


def texto_para_classificar(link) -> str:
    partes = [link["titulo"], link["texto"], f"{link['autor']} · {link['dominio']}".strip(" ·")]
    return "\n".join(p for p in partes if p)[:2000]


class Fundo:
    """Uma thread: busca metadados dos links novos e depois os categoriza."""

    def __init__(self, classificador=None, buscar=metadata.buscar) -> None:
        self.classificador = classificador or Laya()
        self.buscar = buscar
        self.erro = ""  # problema atual do classificador, mostrado na interface
        self._acordar = threading.Event()
        self._parar = threading.Event()
        self._thread: threading.Thread | None = None

    def iniciar(self) -> None:
        self._thread = threading.Thread(target=self._laco, daemon=True, name="galeria-fundo")
        self._thread.start()

    def parar(self) -> None:
        self._parar.set()
        self._acordar.set()

    def acordar(self) -> None:
        self._acordar.set()

    def _laco(self) -> None:
        while not self._parar.is_set():
            self._acordar.clear()
            try:
                trabalhou = self.processar()
            except Exception:
                log.exception("Falha no processamento em segundo plano")
                trabalhou = False
            if not trabalhou:
                # Com erro no classificador, tenta de novo em um minuto.
                self._acordar.wait(60 if self.erro else None)

    def processar(self, lote: int = 20) -> bool:
        """Processa até `lote` links de cada etapa. Devolve True se fez algo."""
        fez = False
        with db.conectar() as con:
            novos = con.execute(
                "SELECT id, url FROM links WHERE estado = 'novo' AND excluido_em IS NULL LIMIT ?", (lote,)
            ).fetchall()
        for link in novos:
            fez = True
            try:
                m = self.buscar(link["url"])
                aviso = ""
            except metadata.FalhaMetadados as e:
                m, aviso = {}, str(e)
            except Exception:
                log.exception("Falha ao buscar %s", link["url"])
                m, aviso = {}, "Não foi possível ler o conteúdo desta página."
            with db.conectar() as con:
                con.execute(
                    "UPDATE links SET titulo = ?, texto = ?, autor = ?, imagem = ?, publicado_em = ?,"
                    " aviso = ?, estado = 'classificar' WHERE id = ?",
                    (
                        (m.get("titulo") or "")[:300],
                        (m.get("texto") or "")[:8000],
                        (m.get("autor") or "")[:200],
                        (m.get("imagem") or "")[:2000],
                        m.get("publicado_em"),
                        aviso,
                        link["id"],
                    ),
                )

        with db.conectar() as con:
            fila = con.execute(
                "SELECT * FROM links WHERE estado = 'classificar' AND excluido_em IS NULL LIMIT ?", (lote,)
            ).fetchall()
            categorias = con.execute("SELECT id, nome, descricao FROM categorias").fetchall()
        if not fila:
            return fez
        por_nome = {c["nome"]: c["id"] for c in categorias}
        criterios = {c["nome"]: c["descricao"] or c["nome"] for c in categorias}
        for link in fila:
            if link["categoria_manual"]:
                resultado = (link["categoria_id"], link["confianca"])  # a escolha do usuário é mantida
            elif len(criterios) < 2 or not (link["titulo"] or link["texto"]):
                # Sem duas categorias não há o que decidir; sem conteúdo, o modelo só adivinharia pelo endereço.
                resultado = (None, None)
            else:
                try:
                    nome, confianca = self.classificador.classificar(texto_para_classificar(link), criterios)
                    resultado = (por_nome.get(nome), confianca)
                    self.erro = ""
                except Exception as e:
                    log.exception("Falha ao classificar")
                    self.erro = f"{type(e).__name__}: {e}"[:300]
                    return False
            with db.conectar() as con:
                con.execute(
                    "UPDATE links SET categoria_id = ?, confianca = ?, estado = 'pronto' WHERE id = ? AND estado = 'classificar'",
                    (*resultado, link["id"]),
                )
        return True
