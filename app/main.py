"""Rotas da galeria."""

import hmac
import re
import time
from contextlib import asynccontextmanager
from datetime import datetime
from urllib.parse import urlencode

from fastapi import FastAPI, Form, HTTPException, Request
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse, RedirectResponse, Response
from fastapi.staticfiles import StaticFiles
from fastapi.templating import Jinja2Templates
from starlette.concurrency import run_in_threadpool
from starlette.middleware.sessions import SessionMiddleware

from . import classificador, config, db
from .classificador import Fundo

PASTA = config.RAIZ / "app"
modelos = Jinja2Templates(directory=PASTA / "templates")
fundo = Fundo()

TENTATIVAS_MAX, JANELA = 5, 15 * 60
_falhas: dict[str, list[float]] = {}


def _data(iso: str | None) -> str:
    if not iso:
        return ""
    try:
        return datetime.fromisoformat(iso).astimezone(config.FUSO).strftime("%d/%m/%Y")
    except ValueError:
        return ""


modelos.env.filters["data"] = _data


def _estatico(nome: str) -> str:
    """Endereço com a versão do arquivo, para o navegador não usar uma cópia antiga após mudanças."""
    return f"/static/{nome}?v={int((PASTA / 'static' / nome).stat().st_mtime)}"


modelos.env.globals["estatico"] = _estatico


@asynccontextmanager
async def ciclo(app: FastAPI):
    if config.fundo_ativo():
        fundo.iniciar()
        fundo.acordar()
    yield
    fundo.parar()


db.iniciar()
app = FastAPI(lifespan=ciclo, docs_url=None, redoc_url=None, openapi_url=None)
app.add_middleware(
    SessionMiddleware,
    secret_key=db.ler_config("segredo_sessao"),
    session_cookie="galeria",
    max_age=60 * 60 * 24 * 30,
    same_site="lax",
    https_only=config.cookie_seguro(),
)
app.mount("/static", StaticFiles(directory=PASTA / "static"), name="static")


class PrecisaEntrar(Exception):
    pass


@app.exception_handler(PrecisaEntrar)
async def _para_login(request: Request, _):
    if request.method != "GET":
        return JSONResponse({"erro": "Sua sessão expirou. Entre de novo."}, status_code=401)
    destino = request.url.path + (f"?{request.url.query}" if request.url.query else "")
    return RedirectResponse("/entrar?" + urlencode({"voltar": destino}), status_code=303)


def sessao(request: Request) -> None:
    if not request.session.get("dentro"):
        raise PrecisaEntrar()


def token(request: Request) -> None:
    enviado = request.headers.get("authorization", "").removeprefix("Bearer ").strip()
    if not enviado or not hmac.compare_digest(enviado, db.ler_config("token")):
        raise HTTPException(401, "Token inválido. Copie o token atual na página Conexões da galeria.")


def caminho_seguro(voltar: str | None) -> str:
    return voltar if voltar and voltar.startswith("/") and not voltar.startswith("//") and "\\" not in voltar else "/"


def avisar(request: Request, texto: str, tipo: str = "ok") -> None:
    request.session["aviso"] = {"texto": texto, "tipo": tipo}


def pagina(request: Request, nome: str, **dados) -> HTMLResponse:
    dados["aviso"] = request.session.pop("aviso", None)
    return modelos.TemplateResponse(request, nome, dados)


# ---------- acesso ----------


@app.get("/entrar")
def entrar_form(request: Request, voltar: str = "/"):
    if request.session.get("dentro"):
        return RedirectResponse(caminho_seguro(voltar), status_code=303)
    return pagina(request, "entrar.html", voltar=caminho_seguro(voltar), sem_senha=not config.senha(), erro="")


@app.post("/entrar")
def entrar(request: Request, senha: str = Form(""), voltar: str = Form("/")):
    ip = request.client.host if request.client else "?"
    agora = time.time()
    recentes = [t for t in _falhas.get(ip, []) if agora - t < JANELA]
    erro = ""
    if not config.senha():
        erro = "A galeria ainda não tem senha definida."
    elif len(recentes) >= TENTATIVAS_MAX:
        erro = "Muitas tentativas com a senha errada. Aguarde 15 minutos e tente de novo."
    elif not hmac.compare_digest(senha.encode(), config.senha().encode()):
        recentes.append(agora)
        erro = "Senha incorreta."
    _falhas[ip] = recentes
    if erro:
        r = pagina(request, "entrar.html", voltar=caminho_seguro(voltar), sem_senha=not config.senha(), erro=erro)
        r.status_code = 401
        return r
    _falhas.pop(ip, None)
    request.session["dentro"] = True
    return RedirectResponse(caminho_seguro(voltar), status_code=303)


@app.post("/sair")
def sair(request: Request):
    request.session.clear()
    return RedirectResponse("/entrar", status_code=303)


# ---------- galeria ----------


@app.get("/")
def galeria(request: Request, q: str = "", categoria: str = "", revisar: int = 0, pagina_n: int = 1):
    sessao(request)
    q = q.strip()[:200]
    pagina_n = max(1, pagina_n)
    onde, args = db.filtro_sql(q, categoria, bool(revisar))
    with db.conectar() as con:
        total = con.execute(f"SELECT COUNT(*) FROM links l WHERE {onde}", args).fetchone()[0]
        links = con.execute(
            f"SELECT l.*, c.nome AS categoria FROM links l LEFT JOIN categorias c ON c.id = l.categoria_id"
            f" WHERE {onde} ORDER BY l.criado_em DESC, l.id DESC LIMIT ? OFFSET ?",
            [*args, config.POR_PAGINA, (pagina_n - 1) * config.POR_PAGINA],
        ).fetchall()
        categorias = con.execute(
            "SELECT c.id, c.nome, COUNT(l.id) AS n FROM categorias c"
            " LEFT JOIN links l ON l.categoria_id = c.id AND l.excluido_em IS NULL GROUP BY c.id ORDER BY c.nome"
        ).fetchall()
        geral = con.execute("SELECT COUNT(*) FROM links WHERE excluido_em IS NULL").fetchone()[0]
        onde_rev, args_rev = db.filtro_sql("", "", True)
        a_revisar = con.execute(f"SELECT COUNT(*) FROM links l WHERE {onde_rev}", args_rev).fetchone()[0]
        sem = con.execute(
            "SELECT COUNT(*) FROM links WHERE categoria_id IS NULL AND estado = 'pronto' AND excluido_em IS NULL"
        ).fetchone()[0]
        pendentes = db.pendentes(con)

    def endereco(**troca) -> str:
        base = {"q": q, "categoria": categoria, "revisar": revisar or "", "pagina_n": ""} | troca
        consulta = urlencode({k: v for k, v in base.items() if v not in ("", None, 0)})
        return "/" + (f"?{consulta}" if consulta else "")

    return pagina(
        request,
        "galeria.html",
        links=links,
        categorias=categorias,
        total=total,
        geral=geral,
        a_revisar=a_revisar,
        sem=sem,
        pendentes=pendentes,
        q=q,
        categoria=categoria,
        revisar=bool(revisar),
        pagina_n=pagina_n,
        paginas=max(1, -(-total // config.POR_PAGINA)),
        endereco=endereco,
        origens=db.ORIGENS,
        limite=config.limite_revisao(),
        erro_fundo=fundo.erro,
    )


MENSAGENS = {
    "criado": ("Link salvo. A galeria está lendo a página para escolher a categoria.", "ok"),
    "restaurado": ("Este link tinha sido removido e voltou para a galeria.", "ok"),
    "existente": ("Este link já está na galeria.", "info"),
    "invalido": ("Isso não parece um link. Confira o endereço e tente de novo.", "erro"),
}


def _guardar(request: Request, dados: dict, origem: str) -> None:
    with db.conectar() as con:
        _, resultado = db.salvar_link(con, dados, origem, restaurar=True)
    texto, tipo = MENSAGENS[resultado]
    if resultado == "criado" and "categoria_id" in dados:
        texto = "Link salvo na galeria."
    avisar(request, texto, tipo)
    fundo.acordar()


@app.post("/links")
def criar_link(request: Request, url: str = Form(""), voltar: str = Form("/")):
    """Salva só o endereço; a leitura e a categoria ficam para a fila."""
    sessao(request)
    _guardar(request, {"url": url}, "manual")
    return RedirectResponse(caminho_seguro(voltar), status_code=303)


@app.get("/compartilhar")
def compartilhar(request: Request, url: str = "", text: str = "", title: str = "", de: str = ""):
    """Prévia antes de salvar: destino do campo da galeria e do menu Compartilhar do celular."""
    sessao(request)
    # Muitos apps mandam o link dentro do texto.
    achado = re.search(r"https?://\S+", f"{url} {text}")
    return pagina(
        request,
        "compartilhar.html",
        url=achado.group(0) if achado else url.strip()[:2000],
        titulo=title[:300],
        origem="manual" if de == "galeria" else "compartilhado",
    )


@app.post("/previa")
def previa_web(request: Request, url: str = Form("")):
    sessao(request)
    return classificador.previa({"url": url}, fundo.classificador, fundo.buscar)


@app.post("/compartilhar")
async def compartilhar_salvar(request: Request):
    sessao(request)
    form = await request.form()
    dados = {k: str(form.get(k) or "") for k in ("url", "titulo", "texto", "autor", "imagem", "publicado_em", "aviso")}
    if form.get("com_previa"):
        # A pessoa viu a sugestão e confirmou (ou trocou) a categoria.
        dados |= {"categoria_id": str(form.get("categoria_id") or ""), "confirmado": True}
    else:
        dados = {"url": dados["url"]}  # sem prévia (JavaScript desligado): a fila lê a página
    _guardar(request, dados, "manual" if form.get("origem") == "manual" else "compartilhado")
    return RedirectResponse("/", status_code=303)


@app.post("/links/{link_id}/categoria")
def mudar_categoria(request: Request, link_id: int, categoria_id: str = Form("")):
    sessao(request)
    with db.conectar() as con:
        nova = int(categoria_id) if categoria_id.isdigit() else None
        if nova is not None and not con.execute("SELECT 1 FROM categorias WHERE id = ?", (nova,)).fetchone():
            return JSONResponse({"erro": "Essa categoria não existe mais. Atualize a página."}, status_code=404)
        feito = con.execute(
            "UPDATE links SET categoria_id = ?, categoria_manual = 1, estado = 'pronto' WHERE id = ?", (nova, link_id)
        ).rowcount
    if not feito:
        return JSONResponse({"erro": "Este link não existe mais. Atualize a página."}, status_code=404)
    return {"ok": True}


@app.post("/links/{link_id}/excluir")
def excluir_link(request: Request, link_id: int):
    sessao(request)
    with db.conectar() as con:
        con.execute("UPDATE links SET excluido_em = ? WHERE id = ? AND excluido_em IS NULL", (db.agora(), link_id))
    return {"ok": True}


@app.post("/links/{link_id}/restaurar")
def restaurar_link(request: Request, link_id: int):
    sessao(request)
    with db.conectar() as con:
        con.execute("UPDATE links SET excluido_em = NULL WHERE id = ?", (link_id,))
    return {"ok": True}


@app.get("/status")
def status(request: Request):
    sessao(request)
    with db.conectar() as con:
        return {"pendentes": db.pendentes(con), "erro": fundo.erro}


# ---------- categorias ----------


@app.get("/categorias")
def categorias_pagina(request: Request):
    sessao(request)
    with db.conectar() as con:
        categorias = con.execute(
            "SELECT c.*, COUNT(l.id) AS n FROM categorias c"
            " LEFT JOIN links l ON l.categoria_id = c.id AND l.excluido_em IS NULL GROUP BY c.id ORDER BY c.nome"
        ).fetchall()
    return pagina(
        request,
        "categorias.html",
        categorias=categorias,
        maximo=config.MAX_CATEGORIAS,
        rascunho=request.session.pop("rascunho", None) or {},
        edicao=request.session.pop("edicao", None),
        pendente_reclassificar=request.session.get("reclassificar", False),
    )


def _validar_categoria(con, nome: str, descricao: str, ignorar_id: int | None = None) -> str:
    if not nome:
        return "Informe o nome da categoria."
    if len(nome) > 40:
        return "O nome da categoria pode ter até 40 caracteres."
    if len(descricao) > 200:
        return "A descrição pode ter até 200 caracteres."
    repetida = con.execute("SELECT id FROM categorias WHERE nome = ?", (nome,)).fetchone()
    if repetida and repetida["id"] != ignorar_id:
        return f"Já existe uma categoria chamada “{nome}”."
    return ""


@app.post("/categorias")
def criar_categoria(request: Request, nome: str = Form(""), descricao: str = Form("")):
    sessao(request)
    nome, descricao = " ".join(nome.split()), " ".join(descricao.split())
    with db.conectar() as con:
        erro = _validar_categoria(con, nome, descricao)
        if not erro and con.execute("SELECT COUNT(*) FROM categorias").fetchone()[0] >= config.MAX_CATEGORIAS:
            erro = f"O limite é de {config.MAX_CATEGORIAS} categorias. Remova uma antes de criar outra."
        if not erro:
            con.execute("INSERT INTO categorias (nome, descricao) VALUES (?, ?)", (nome, descricao))
    if erro:
        avisar(request, erro, "erro")
        request.session["rascunho"] = {"nome": nome, "descricao": descricao}
    else:
        request.session["reclassificar"] = True
        avisar(request, f"Categoria “{nome}” criada.")
    return RedirectResponse("/categorias", status_code=303)


@app.post("/categorias/reclassificar")
def reclassificar(request: Request):
    sessao(request)
    with db.conectar() as con:
        n = con.execute(
            "UPDATE links SET estado = 'classificar' WHERE categoria_manual = 0 AND estado = 'pronto' AND excluido_em IS NULL"
        ).rowcount
    fundo.acordar()
    request.session.pop("reclassificar", None)
    avisar(request, f"{n} links voltaram para a fila de classificação. Os que você categorizou à mão não mudam.")
    return RedirectResponse("/categorias", status_code=303)


@app.post("/categorias/{cat_id}")
def editar_categoria(request: Request, cat_id: int, nome: str = Form(""), descricao: str = Form("")):
    sessao(request)
    nome, descricao = " ".join(nome.split()), " ".join(descricao.split())
    with db.conectar() as con:
        erro = _validar_categoria(con, nome, descricao, ignorar_id=cat_id)
        antes = con.execute("SELECT nome, descricao FROM categorias WHERE id = ?", (cat_id,)).fetchone()
        if not antes:
            erro = "Essa categoria não existe mais."
        if not erro:
            con.execute("UPDATE categorias SET nome = ?, descricao = ? WHERE id = ?", (nome, descricao, cat_id))
    if erro:
        request.session["edicao"] = {"id": cat_id, "nome": nome, "descricao": descricao}
    elif (antes["nome"], antes["descricao"]) != (nome, descricao):
        request.session["reclassificar"] = True
    avisar(request, erro or f"Categoria “{nome}” atualizada.", "erro" if erro else "ok")
    return RedirectResponse(f"/categorias#cat-{cat_id}", status_code=303)


@app.post("/categorias/{cat_id}/excluir")
def excluir_categoria(request: Request, cat_id: int):
    sessao(request)
    with db.conectar() as con:
        # Links classificados pelo modelo voltam para a fila; os escolhidos à mão ficam sem categoria.
        con.execute(
            "UPDATE links SET estado = 'classificar' WHERE categoria_id = ? AND categoria_manual = 0", (cat_id,)
        )
        con.execute("DELETE FROM categorias WHERE id = ?", (cat_id,))
    fundo.acordar()
    avisar(request, "Categoria removida. Os links dela serão classificados de novo.")
    return RedirectResponse("/categorias", status_code=303)


# ---------- conexões (extensão e celular) ----------


@app.get("/conexoes")
def conexoes(request: Request):
    sessao(request)
    return pagina(
        request,
        "conexoes.html",
        token=db.ler_config("token"),
        base=str(request.base_url).rstrip("/"),
        https=request.url.scheme == "https" or request.headers.get("x-forwarded-proto") == "https",
    )


@app.post("/conexoes/token")
def trocar_token(request: Request):
    sessao(request)
    db.novo_token()
    avisar(request, "Novo token gerado. Atualize o token nas opções da extensão.")
    return RedirectResponse("/conexoes", status_code=303)


# ---------- API da extensão (token, sem cookie) ----------

CORS = {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Headers": "Authorization, Content-Type",
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
}


@app.options("/api/{resto:path}")
def api_preflight():
    return Response(status_code=204, headers=CORS)


@app.exception_handler(HTTPException)
async def _erro_http(request: Request, e: HTTPException):
    cabecalhos = CORS if request.url.path.startswith("/api/") else None
    return JSONResponse({"erro": e.detail}, status_code=e.status_code, headers=cabecalhos)


@app.get("/api/ping")
def api_ping(request: Request):
    token(request)
    return JSONResponse({"ok": True}, headers=CORS)


@app.post("/api/x/conhecidos")
def api_x_conhecidos(request: Request):
    token(request)
    with db.conectar() as con:
        rows = con.execute("SELECT url, excluido_em FROM links WHERE dominio = 'x.com'").fetchall()
    return JSONResponse(
        {"links": [{"url": row["url"], "removido": row["excluido_em"] is not None} for row in rows]},
        headers=CORS,
    )


@app.post("/api/previa")
async def api_previa(request: Request):
    token(request)
    try:
        item = await request.json()
    except ValueError:
        item = None
    if not isinstance(item, dict):
        raise HTTPException(400, "Pedido inválido.")
    resultado = await run_in_threadpool(classificador.previa, item, fundo.classificador, fundo.buscar)
    return JSONResponse(resultado, headers=CORS)


@app.post("/api/links")
async def api_links(request: Request):
    token(request)
    try:
        corpo = await request.json()
        itens = corpo["itens"]
        valido = isinstance(itens, list) and len(itens) <= 200 and all(isinstance(i, dict) for i in itens)
    except (ValueError, KeyError, TypeError):
        valido = False
    if not valido:
        raise HTTPException(400, "Pedido inválido: envie até 200 itens por vez.")
    origem = corpo.get("origem") if corpo.get("origem") in ("x_salvos", "extensao") else "extensao"
    contagem = {"criado": 0, "existente": 0, "restaurado": 0, "ignorado": 0, "invalido": 0}
    with db.conectar() as con:
        for item in itens:
            # Salvar uma página pela extensão é um pedido direto; a importação em lote não restaura excluídos.
            _, resultado = db.salvar_link(con, item, origem, restaurar=origem == "extensao")
            contagem[resultado] += 1
    fundo.acordar()
    return JSONResponse(contagem, headers=CORS)


# ---------- app instalável ----------


@app.get("/manifest.webmanifest")
def manifesto():
    return FileResponse(PASTA / "static" / "manifest.webmanifest", media_type="application/manifest+json")


@app.get("/sw.js")
def service_worker():
    return FileResponse(PASTA / "static" / "sw.js", media_type="text/javascript")
