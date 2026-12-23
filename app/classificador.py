"""Categorização com o modelo Laya e fila de processamento em segundo plano."""

import logging
import os
import threading

from . import config, db, metadata, ocr, processos

log = logging.getLogger("galeria")


# Categorias mais prováveis primeiro, cada uma com a confiança do modelo.
Sugestoes = list[tuple[str, float]]
MAX_SUGESTOES = 3

_ARQUIVOS_MODELO = ("rl_agent_config.json", "model.safetensors", "tokenizer/*", "encoder/*")


def _pasta_modelo() -> str | None:
    """Cópia já baixada do modelo, para carregar sem consultar a internet. None se estiver incompleta."""
    from huggingface_hub import snapshot_download
    from huggingface_hub.errors import LocalEntryNotFoundError

    if os.path.exists(config.modelo()):
        return None  # já é uma pasta local
    try:
        pasta = snapshot_download(
            config.modelo(), revision=config.modelo_revisao(), allow_patterns=_ARQUIVOS_MODELO, local_files_only=True
        )
    except (LocalEntryNotFoundError, ValueError):
        return None
    necessarios = (*_ARQUIVOS_MODELO[:2], "tokenizer/tokenizer.json", "encoder/config.json")
    return pasta if all(os.path.exists(os.path.join(pasta, n)) for n in necessarios) else None


class Laya:
    """Carrega o modelo na primeira classificação e o mantém na memória do processo atual."""

    def __init__(self) -> None:
        self._agente = None
        self._trava = threading.Lock()  # a fila e a prévia usam o mesmo modelo

    def classificar(self, texto: str, categorias: dict[str, str]) -> Sugestoes:
        with self._trava:
            return self._classificar(texto, categorias)

    def _classificar(self, texto: str, categorias: dict[str, str]) -> Sugestoes:
        if self._agente is None:
            os.environ.setdefault("USE_TF", "0")  # evita travamento descrito no cartão do modelo
            import laya

            pasta = _pasta_modelo()
            self._agente = laya.load(pasta) if pasta else laya.load(config.modelo(), revision=config.modelo_revisao())
        pergunta = {
            "categoria": {
                "type": "choice",
                "instructions": "Qual é o assunto principal de `texto`?",
                "criteria": categorias,
            }
        }
        r = self._agente.predict({"texto": texto}, pergunta)["answers"]["categoria"]
        primeira = (r["choice"], float(r["answer_confidence"]))
        outras = sorted(((n, float(c)) for n, c in r.get("probabilities", {}).items()), key=lambda x: -x[1])
        return [primeira, *(o for o in outras if o[0] != primeira[0])][:MAX_SUGESTOES]


_laya = Laya()


def classificar_local(texto: str, categorias: dict[str, str]) -> Sugestoes:
    """Roda no processo do modelo."""
    return _laya.classificar(texto, categorias)


class LayaIsolado:
    """O mesmo Laya, num processo que se encerra quando fica sem uso."""

    _trabalhador = processos.Trabalhador("app.classificador", "classificar_local")

    def classificar(self, texto: str, categorias: dict[str, str]) -> Sugestoes:
        return self._trabalhador.pedir(texto, categorias)


def texto_para_classificar(link, texto_ocr: str = "") -> str:
    partes = [
        link["titulo"],
        link["texto"],
        f"Texto na imagem: {texto_ocr}" if texto_ocr else "",
        f"{link['autor']} · {link['dominio']}".strip(" ·"),
    ]
    return "\n".join(p for p in partes if p)[:2000]


def previa(
    item: dict, classificador, buscar=metadata.buscar, conta_id: str | None = None, ler_ocr=ocr.extrair_texto_imagem
) -> dict:
    """Lê a página (se preciso) e sugere a categoria, sem salvar nada."""
    url = db.normalizar_url(item.get("url", ""))
    if not url:
        return {"erro": "Isso não parece um link. Confira o endereço e tente de novo."}
    dados = {k: str(item.get(k) or "").strip() for k in ("titulo", "texto", "autor", "imagem", "publicado_em")}
    aviso = ""
    if not (dados["titulo"] or dados["texto"]):
        try:
            lido = buscar(url)
            dados = {k: str(lido.get(k) or "").strip() for k in dados}
        except metadata.FalhaMetadados as e:
            aviso = str(e)
        except Exception:
            log.exception("Falha ao buscar %s", url)
            aviso = "Não foi possível ler o conteúdo desta página."
    with db.conectar() as con:
        cid = conta_id
        if not cid:
            primeira = con.execute("SELECT id FROM contas ORDER BY criado_em LIMIT 1").fetchone()
            cid = primeira["id"] if primeira else ""
        existente = con.execute(
            "SELECT categoria_id FROM links WHERE conta_id = ? AND url = ? AND excluido_em IS NULL", (cid, url)
        ).fetchone()
        categorias = con.execute(
            "SELECT id, nome, descricao FROM categorias WHERE conta_id = ? AND excluido_em IS NULL ORDER BY nome",
            (cid,),
        ).fetchall()
    categoria_id = existente["categoria_id"] if existente else None
    confianca = None
    sugestoes = []
    texto_ocr = ""
    if not existente and len(categorias) >= 2 and ocr.precisa_ocr(dados["titulo"], dados["texto"], dados["imagem"]):
        texto_ocr = ler_ocr(dados["imagem"])
    if not existente and len(categorias) >= 2 and (dados["titulo"] or dados["texto"] or texto_ocr):
        link = dados | {"dominio": db.dominio(url)}
        try:
            provaveis = classificador.classificar(
                texto_para_classificar(link, texto_ocr), {c["nome"]: c["descricao"] or c["nome"] for c in categorias}
            )
            ids = {c["nome"]: c["id"] for c in categorias}
            sugestoes = [{"id": ids[nome], "nome": nome, "confianca": valor} for nome, valor in provaveis]
            categoria_id, confianca = sugestoes[0]["id"], sugestoes[0]["confianca"]
        except Exception:
            log.exception("Falha ao classificar na prévia")
            aviso = aviso or "O modelo não conseguiu sugerir uma categoria agora. Escolha uma abaixo."
    return dados | {
        "url": url,
        "dominio": db.dominio(url),
        "aviso": aviso,
        "existente": bool(existente),
        "categoria_id": categoria_id,
        "confianca": confianca,
        "sugestoes": sugestoes,
        "categorias": [{"id": c["id"], "nome": c["nome"]} for c in categorias],
    }


class Fundo:
    """Uma thread: busca metadados dos links novos e depois os categoriza."""

    def __init__(self, classificador=None, buscar=metadata.buscar, ler_ocr=ocr.extrair_texto_imagem) -> None:
        self.classificador = classificador or LayaIsolado()
        self.buscar = buscar
        self.ler_ocr = ler_ocr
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
                    " aviso = ?, estado = 'classificar', atualizado_em = ? WHERE id = ?",
                    (
                        (m.get("titulo") or "")[:300],
                        (m.get("texto") or "")[:8000],
                        (m.get("autor") or "")[:200],
                        (m.get("imagem") or "")[:2000],
                        m.get("publicado_em"),
                        aviso,
                        db.agora(),
                        link["id"],
                    ),
                )

        with db.conectar() as con:
            fila = con.execute(
                "SELECT * FROM links WHERE estado = 'classificar' AND excluido_em IS NULL LIMIT ?", (lote,)
            ).fetchall()
            todas_categorias = con.execute(
                "SELECT id, conta_id, nome, descricao FROM categorias WHERE excluido_em IS NULL"
            ).fetchall()
        if not fila:
            return fez
        cats_por_conta: dict[str, list] = {}
        for cat in todas_categorias:
            cats_por_conta.setdefault(cat["conta_id"], []).append(cat)
        for link in fila:
            categorias = cats_por_conta.get(link["conta_id"], [])
            por_nome = {c["nome"]: c["id"] for c in categorias}
            criterios = {c["nome"]: c["descricao"] or c["nome"] for c in categorias}
            texto_ocr = ""
            if link["categoria_manual"]:
                resultado = (link["categoria_id"], link["confianca"])  # a escolha do usuário é mantida
            else:
                if len(criterios) >= 2 and ocr.precisa_ocr(link["titulo"], link["texto"], link["imagem"]):
                    texto_ocr = self.ler_ocr(link["imagem"])
                if len(criterios) < 2 or not (link["titulo"] or link["texto"] or texto_ocr):
                    # Sem duas categorias não há o que decidir; sem conteúdo, o modelo só adivinharia pelo endereço.
                    resultado = (None, None)
                else:
                    try:
                        nome, confianca = self.classificador.classificar(
                            texto_para_classificar(link, texto_ocr), criterios
                        )[0]
                        resultado = (por_nome.get(nome), confianca)
                        self.erro = ""
                    except Exception as e:
                        log.exception("Falha ao classificar")
                        self.erro = f"{type(e).__name__}: {e}"[:300]
                        return False
            with db.conectar() as con:
                if texto_ocr:
                    con.execute(
                        "INSERT OR REPLACE INTO busca_ocr(link_id, imagem, texto)"
                        " SELECT id, imagem, ? FROM links WHERE id = ? AND imagem = ? AND conta_id = ?",
                        (texto_ocr, link["id"], link["imagem"], link["conta_id"]),
                    )
                con.execute(
                    "UPDATE links SET categoria_id = ?, confianca = ?, estado = 'pronto', atualizado_em = ?"
                    " WHERE id = ? AND estado = 'classificar'",
                    (*resultado, db.agora(), link["id"]),
                )
        return True
