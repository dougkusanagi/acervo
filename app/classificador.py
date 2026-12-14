"""Categorização com o modelo Laya, histórico manual da conta e fila em segundo plano."""

import logging
import math
import os
import re
import threading
import unicodedata
from collections import Counter

from . import config, db, metadata, ocr

log = logging.getLogger("galeria")

_DOMINIOS_GENERICOS = frozenset(
    {
        "x.com",
        "twitter.com",
        "youtube.com",
        "youtu.be",
        "instagram.com",
        "reddit.com",
        "t.co",
        "bit.ly",
        "lnkd.in",
        "dlvr.it",
    }
)

_STOPWORDS = frozenset(
    {
        "de",
        "da",
        "do",
        "das",
        "dos",
        "em",
        "no",
        "na",
        "nos",
        "nas",
        "um",
        "uma",
        "uns",
        "umas",
        "para",
        "por",
        "com",
        "sem",
        "que",
        "como",
        "mais",
        "mas",
        "foi",
        "ser",
        "sao",
        "sobre",
        "isso",
        "este",
        "esta",
        "esse",
        "essa",
        "aqui",
        "the",
        "and",
        "for",
        "with",
        "that",
        "this",
        "from",
        "are",
        "was",
        "you",
        "your",
        "have",
        "not",
        "but",
        "can",
        "all",
        "just",
        "out",
        "about",
        "into",
        "new",
        "how",
        "what",
        "when",
        "why",
        "who",
        "https",
        "http",
        "www",
        "org",
        "net",
    }
)


def _normalizar_tokens(texto: str) -> list[str]:
    norm = unicodedata.normalize("NFKD", (texto or "").lower())
    sem_acento = "".join(c for c in norm if not unicodedata.combining(c))
    return [t for t in re.findall(r"[a-z0-9]{2,}", sem_acento) if t not in _STOPWORDS]


class IndiceHistorico:
    """Índice leve (TF-IDF + autor/domínio) construído com links categorizados à mão."""

    def __init__(self, exemplos: list[dict], nomes_por_id: dict[int, str]) -> None:
        self._docs: list[tuple[int | None, str, dict[str, float]]] = []
        self._idf: dict[str, float] = {}
        self._por_autor: dict[str, Counter[str]] = {}
        self._por_dominio: dict[str, Counter[str]] = {}

        brutos: list[tuple[int | None, str, Counter[str]]] = []
        df: Counter[str] = Counter()
        for ex in exemplos:
            nome_cat = nomes_por_id.get(ex["categoria_id"])
            if not nome_cat:
                continue
            autor = (ex.get("autor") or "").strip().lower()
            dominio = (ex.get("dominio") or "").strip().lower()
            if autor:
                self._por_autor.setdefault(autor, Counter())[nome_cat] += 1
            if dominio and dominio not in _DOMINIOS_GENERICOS:
                self._por_dominio.setdefault(dominio, Counter())[nome_cat] += 1

            tokens = _normalizar_tokens(texto_para_classificar(ex))
            if not tokens:
                continue
            cnt = Counter(tokens)
            for tok in cnt:
                df[tok] += 1
            brutos.append((ex.get("id"), nome_cat, cnt))

        n_docs = len(brutos)
        if not n_docs:
            return
        self._idf = {tok: math.log((n_docs + 1) / (freq + 1)) + 1.0 for tok, freq in df.items()}
        for lid, nome_cat, cnt in brutos:
            vec = self._vetorizar(cnt)
            if vec:
                self._docs.append((lid, nome_cat, vec))

    def _vetorizar(self, contagem: Counter[str]) -> dict[str, float]:
        vec: dict[str, float] = {}
        norma_sq = 0.0
        for tok, freq in contagem.items():
            idf = self._idf.get(tok)
            if idf is None:
                continue
            peso = (1.0 + math.log(freq)) * idf
            vec[tok] = peso
            norma_sq += peso * peso
        if norma_sq <= 0.0:
            return {}
        inv = 1.0 / math.sqrt(norma_sq)
        return {tok: val * inv for tok, val in vec.items()}

    def sugerir(
        self, link: dict, texto_ocr: str = "", excluir_id: int | None = None, k: int = 5
    ) -> tuple[dict[str, float] | None, dict[str, float] | None, float]:
        """Devolve (probs_tfidf, probs_autor_dominio, forca_ad)."""
        probs_tfidf: dict[str, float] | None = None
        if self._docs:
            consulta = self._vetorizar(Counter(_normalizar_tokens(texto_para_classificar(link, texto_ocr))))
            if consulta:
                sims: list[tuple[float, str]] = []
                for lid, nome_cat, vec in self._docs:
                    if excluir_id is not None and lid == excluir_id:
                        continue
                    sim = sum(peso * vec[tok] for tok, peso in consulta.items() if tok in vec)
                    if sim > 0.05:
                        sims.append((sim, nome_cat))
                if sims:
                    sims.sort(key=lambda item: item[0], reverse=True)
                    soma_por_cat: Counter[str] = Counter()
                    for sim, nome_cat in sims[:k]:
                        soma_por_cat[nome_cat] += sim
                    total = sum(soma_por_cat.values())
                    if total > 0.0:
                        probs_tfidf = {cat: val / total for cat, val in soma_por_cat.items()}

        probs_ad: dict[str, float] | None = None
        forca_ad = 0.0
        autor = (link.get("autor") or "").strip().lower()
        dominio = (link.get("dominio") or "").strip().lower()
        contagem_ad: Counter[str] = Counter()
        if autor and autor in self._por_autor:
            contagem_ad.update(self._por_autor[autor])
        if dominio and dominio not in _DOMINIOS_GENERICOS and dominio in self._por_dominio:
            contagem_ad.update(self._por_dominio[dominio])
        total_ad = sum(contagem_ad.values())
        if total_ad >= 2:
            probs_ad = {cat: val / total_ad for cat, val in contagem_ad.items()}
            forca_ad = total_ad / (total_ad + 1.0)

        return probs_tfidf, probs_ad, forca_ad


def combinar_distribuicoes(
    probs_laya: dict[str, float],
    probs_tfidf: dict[str, float] | None = None,
    probs_ad: dict[str, float] | None = None,
    forca_ad: float = 0.0,
) -> tuple[str, float]:
    """Combina probabilidades do Laya com o histórico manual da conta."""
    peso_laya = 0.70 if probs_tfidf else 1.0
    peso_tfidf = 0.30 if probs_tfidf else 0.0
    peso_ad = 0.15 * forca_ad if probs_ad and forca_ad > 0.0 else 0.0

    combinado: dict[str, float] = {}
    for nome, prob in probs_laya.items():
        val = peso_laya * float(prob)
        if probs_tfidf:
            val += peso_tfidf * probs_tfidf.get(nome, 0.0)
        if probs_ad and peso_ad > 0.0:
            val += peso_ad * probs_ad.get(nome, 0.0)
        combinado[nome] = val

    total = sum(combinado.values())
    if total > 0.0:
        combinado = {nome: val / total for nome, val in combinado.items()}
    melhor = max(combinado, key=combinado.get)
    return melhor, float(combinado[melhor])


def _carregar_historico(con, conta_id: str, nomes_por_id: dict[int, str]) -> IndiceHistorico:
    rows = con.execute(
        "SELECT id, titulo, texto, autor, dominio, categoria_id FROM links"
        " WHERE conta_id = ? AND categoria_manual = 1 AND categoria_id IS NOT NULL AND excluido_em IS NULL",
        (conta_id,),
    ).fetchall()
    return IndiceHistorico([dict(r) for r in rows], nomes_por_id)


def _classificar_item(
    classificador,
    link: dict,
    criterios: dict[str, str],
    historico: IndiceHistorico | None = None,
    texto_ocr: str = "",
    excluir_id: int | None = None,
) -> tuple[str, float]:
    texto = texto_para_classificar(link, texto_ocr)
    if historico is not None and hasattr(classificador, "classificar_distribuicao"):
        probs_laya = classificador.classificar_distribuicao(texto, criterios)
        probs_tfidf, probs_ad, forca_ad = historico.sugerir(link, texto_ocr, excluir_id=excluir_id)
        return combinar_distribuicoes(probs_laya, probs_tfidf, probs_ad, forca_ad)
    return classificador.classificar(texto, criterios)


class Laya:
    """Carrega o modelo na primeira classificação e o mantém em memória."""

    def __init__(self) -> None:
        self._agente = None
        self._trava = threading.Lock()  # a fila e a prévia usam o mesmo modelo

    def classificar(self, texto: str, categorias: dict[str, str]) -> tuple[str, float]:
        with self._trava:
            r = self._prever(texto, categorias)
            return r["choice"], float(r["answer_confidence"])

    def classificar_distribuicao(self, texto: str, categorias: dict[str, str]) -> dict[str, float]:
        with self._trava:
            r = self._prever(texto, categorias)
            probs = r.get("probabilities")
            if isinstance(probs, dict) and probs:
                return {k: float(v) for k, v in probs.items()}
            return {r["choice"]: float(r["answer_confidence"])}

    def _prever(self, texto: str, categorias: dict[str, str]) -> dict:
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
        return self._agente.predict({"texto": texto}, pergunta)["answers"]["categoria"]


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
            "SELECT 1 FROM links WHERE conta_id = ? AND url = ? AND excluido_em IS NULL", (cid, url)
        ).fetchone()
        categorias = con.execute(
            "SELECT id, nome, descricao FROM categorias WHERE conta_id = ? AND excluido_em IS NULL ORDER BY nome",
            (cid,),
        ).fetchall()
        historico = _carregar_historico(con, cid, {c["id"]: c["nome"] for c in categorias}) if not existente else None
    categoria_id, confianca = None, None
    texto_ocr = ""
    if not existente and len(categorias) >= 2 and ocr.precisa_ocr(dados["titulo"], dados["texto"], dados["imagem"]):
        texto_ocr = ler_ocr(dados["imagem"])
    if not existente and len(categorias) >= 2 and (dados["titulo"] or dados["texto"] or texto_ocr):
        link = dados | {"dominio": db.dominio(url)}
        try:
            nome, confianca = _classificar_item(
                classificador,
                link,
                {c["nome"]: c["descricao"] or c["nome"] for c in categorias},
                historico=historico,
                texto_ocr=texto_ocr,
            )
            categoria_id = next((c["id"] for c in categorias if c["nome"] == nome), None)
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
        "categorias": [{"id": c["id"], "nome": c["nome"]} for c in categorias],
    }


class Fundo:
    """Uma thread: busca metadados dos links novos e depois os categoriza."""

    def __init__(self, classificador=None, buscar=metadata.buscar, ler_ocr=ocr.extrair_texto_imagem) -> None:
        self.classificador = classificador or Laya()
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
        historicos_por_conta: dict[str, IndiceHistorico] = {}
        with db.conectar() as con:
            for cid in {link["conta_id"] for link in fila}:
                nomes_por_id = {c["id"]: c["nome"] for c in cats_por_conta.get(cid, [])}
                historicos_por_conta[cid] = _carregar_historico(con, cid, nomes_por_id)
        for link in fila:
            categorias = cats_por_conta.get(link["conta_id"], [])
            por_nome = {c["nome"]: c["id"] for c in categorias}
            criterios = {c["nome"]: c["descricao"] or c["nome"] for c in categorias}
            if link["categoria_manual"]:
                resultado = (link["categoria_id"], link["confianca"])  # a escolha do usuário é mantida
            else:
                texto_ocr = ""
                if len(criterios) >= 2 and ocr.precisa_ocr(link["titulo"], link["texto"], link["imagem"]):
                    texto_ocr = self.ler_ocr(link["imagem"])
                if len(criterios) < 2 or not (link["titulo"] or link["texto"] or texto_ocr):
                    # Sem duas categorias não há o que decidir; sem conteúdo, o modelo só adivinharia pelo endereço.
                    resultado = (None, None)
                else:
                    try:
                        nome, confianca = _classificar_item(
                            self.classificador,
                            dict(link),
                            criterios,
                            historico=historicos_por_conta.get(link["conta_id"]),
                            texto_ocr=texto_ocr,
                            excluir_id=link["id"],
                        )
                        resultado = (por_nome.get(nome), confianca)
                        self.erro = ""
                    except Exception as e:
                        log.exception("Falha ao classificar")
                        self.erro = f"{type(e).__name__}: {e}"[:300]
                        return False
            with db.conectar() as con:
                con.execute(
                    "UPDATE links SET categoria_id = ?, confianca = ?, estado = 'pronto', atualizado_em = ?"
                    " WHERE id = ? AND estado = 'classificar'",
                    (*resultado, db.agora(), link["id"]),
                )
        return True
