"""Rotas da galeria."""

import hmac
import logging
import re
import threading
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

from . import classificador, config, db, nuvem, processos, semantica
from .classificador import Fundo

log = logging.getLogger("galeria")

PASTA = config.RAIZ / "app"
modelos = Jinja2Templates(directory=PASTA / "templates")
fundo = Fundo()

TENTATIVAS_MAX, JANELA = 5, 15 * 60
_falhas: dict[str, list[float]] = {}
_EMAIL_RE = re.compile(r"^[^@\s]+@[^@\s]+\.[^@\s]+$")


def _data(iso: str | None) -> str:
    if not iso:
        return ""
    try:
        return datetime.fromisoformat(iso).astimezone(config.FUSO).strftime("%d/%m/%Y")
    except ValueError:
        return ""


def _data_hora(iso: str | None) -> str:
    if not iso:
        return ""
    try:
        return datetime.fromisoformat(iso).astimezone(config.FUSO).strftime("%d/%m/%Y às %H:%M")
    except ValueError:
        return ""


modelos.env.filters["data"] = _data
modelos.env.filters["data_hora"] = _data_hora


def _estatico(nome: str) -> str:
    """Endereço com a versão do arquivo, para o navegador não usar uma cópia antiga após mudanças."""
    return f"/static/{nome}?v={int((PASTA / 'static' / nome).stat().st_mtime)}"


modelos.env.globals["estatico"] = _estatico


SYNC_CICLO, SYNC_CONFERIR, SYNC_AGRUPAR = 300, 10, 3  # segundos: buscar na nuvem, conferir mudanças, juntar envios
_falhas_sync: dict[str, str] = {}  # conta -> momento da falha mais recente ainda não resolvida


def _marca_local() -> tuple | None:
    """Muda quando qualquer link ou categoria é criado, alterado ou removido neste aparelho.

    None: algo mudou neste mesmo segundo. Como as datas não têm fração, outra mudança ainda
    pode chegar com a mesma data, e a marca não a perceberia.
    """
    agora = db.agora()
    with db.conectar() as con:
        marca = tuple(
            tuple(con.execute(f"SELECT COUNT(*), MAX(atualizado_em) FROM {t}").fetchone())
            for t in ("links", "categorias")
        )
    return None if any(data == agora for _, data in marca) else marca


def _esperar_mudanca(acordar: threading.Event, marca: tuple | None) -> bool:
    """Espera até algo mudar aqui (True) ou chegar a hora de consultar a nuvem (False)."""
    fim = time.monotonic() + SYNC_CICLO
    while (resta := fim - time.monotonic()) > 0:
        if acordar.wait(min(SYNC_CONFERIR, resta)):
            return True
        # Pega também o que não passa pela extensão: a galeria e a fila de classificação.
        if marca is None or _marca_local() != marca:
            return True
    return False


def _sincronizacao_automatica(acordar: threading.Event, parar: threading.Event):
    while not parar.is_set():
        acordar.clear()
        marca = None
        try:
            marca = _marca_local()  # antes de enviar: o que mudar durante o envio entra na próxima vez
            with db.conectar() as con:
                contas = con.execute("SELECT id FROM contas").fetchall()
            for conta in contas:
                if parar.is_set():
                    return
                try:
                    _sincronizar_se_ativo(conta["id"])
                except Exception:
                    log.exception("Erro ao sincronizar conta. Nova tentativa em até cinco minutos.")
        except Exception:
            log.exception("Erro ao consultar contas para sincronização.")
        try:
            mudou = _esperar_mudanca(acordar, marca)
        except Exception:
            log.exception("Erro ao conferir mudanças locais para sincronização.")
            mudou = parar.wait(SYNC_CONFERIR)
        if mudou:
            # Agrupa salvamentos próximos, inclusive lotes importados do X.
            parar.wait(SYNC_AGRUPAR)


@asynccontextmanager
async def ciclo(app: FastAPI):
    tarefa = None
    processos.abrir_todos()
    if config.fundo_ativo():
        fundo.iniciar()
        fundo.acordar()
        if config.nuvem_url():
            acordar = app.state.sincronizar = threading.Event()
            parar = threading.Event()
            tarefa = threading.Thread(target=_sincronizacao_automatica, args=(acordar, parar), daemon=True)
            tarefa.start()
    try:
        yield
    finally:
        if tarefa:
            parar.set()
            acordar.set()
            del app.state.sincronizar
            await run_in_threadpool(tarefa.join, 2)
        fundo.parar()
        await run_in_threadpool(processos.fechar_todos)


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


def sessao(request: Request) -> str:
    conta_id = request.session.get("conta_id")
    if not conta_id:
        raise PrecisaEntrar()
    with db.conectar() as con:
        conta = db.buscar_conta_por_id(con, conta_id)
    if not conta:
        request.session.clear()
        raise PrecisaEntrar()
    return conta["id"]


def token(request: Request) -> str:
    enviado = request.headers.get("authorization", "").removeprefix("Bearer ").strip()
    if not enviado:
        raise HTTPException(
            401, "A extensão não está conectada a esta conta. Abra Conexões na galeria e clique em Conectar extensão."
        )
    with db.conectar() as con:
        conta = db.buscar_conta_por_token(con, enviado)
    if not conta or not hmac.compare_digest(enviado, conta["token"]):
        raise HTTPException(
            401, "A extensão não está conectada a esta conta. Abra Conexões na galeria e clique em Conectar extensão."
        )
    return conta["id"]


def caminho_seguro(voltar: str | None) -> str:
    return voltar if voltar and voltar.startswith("/") and not voltar.startswith("//") and "\\" not in voltar else "/"


def avisar(request: Request, texto: str, tipo: str = "ok") -> None:
    request.session["aviso"] = {"texto": texto, "tipo": tipo}


def pagina(request: Request, nome: str, **dados) -> HTMLResponse:
    dados["aviso"] = request.session.pop("aviso", None)
    return modelos.TemplateResponse(request, nome, dados)


def _sincronizar(conta_id: str) -> dict:
    resumo = nuvem.sincronizar_conta(conta_id)
    _falhas_sync.pop(conta_id, None)
    if resumo["links_recebidos"]:
        fundo.acordar()  # os salvos no celular chegam sem metadados ou categoria
    return resumo


def _sincronizar_se_ativo(conta_id: str) -> None:
    if not nuvem.sessao_de(conta_id):
        return
    try:
        _sincronizar(conta_id)
    except Exception as e:
        _falhas_sync[conta_id] = db.agora()
        if not isinstance(e, nuvem.ErroNuvem):
            raise
        log.warning("Falha ao sincronizar conta %s com a nuvem", conta_id, exc_info=True)


def _acordar_sincronizacao(request: Request) -> None:
    if hasattr(request.app.state, "sincronizar"):
        request.app.state.sincronizar.set()


def _primeira_sincronizacao(request: Request, conta_id: str) -> None:
    """Logo depois de entrar na nuvem, para a galeria já abrir com os links."""
    _sincronizar_se_ativo(conta_id)
    fundo.acordar()
    if conta_id in _falhas_sync:
        avisar(request, "Você entrou, mas a sincronização falhou. O Acervo tenta de novo sozinho.", "info")


# ---------- acesso ----------


@app.get("/entrar")
def entrar_form(request: Request, voltar: str = "/"):
    if request.session.get("conta_id"):
        return RedirectResponse(caminho_seguro(voltar), status_code=303)
    with db.conectar() as con:
        tem_contas = bool(con.execute("SELECT 1 FROM contas LIMIT 1").fetchone())
    return pagina(
        request,
        "entrar.html",
        voltar=caminho_seguro(voltar),
        sem_senha=not tem_contas and not config.senha() and not config.nuvem_url(),
        erro="",
        email="",
    )


@app.post("/entrar")
def entrar(request: Request, email: str = Form(""), senha: str = Form(""), voltar: str = Form("/")):
    ip = request.client.host if request.client else "?"
    agora = time.time()
    recentes = [t for t in _falhas.get(ip, []) if agora - t < JANELA]
    email_norm = db.normalizar_email(email)
    erro = ""
    conta = None

    if len(recentes) >= TENTATIVAS_MAX:
        erro = "Muitas tentativas com a senha errada. Aguarde 15 minutos e tente de novo."
    else:
        with db.conectar() as con:
            if email_norm:
                row = db.buscar_conta_por_email(con, email_norm)
                if row and db.verificar_senha(senha, row["senha_hash"]):
                    conta = dict(row)
            elif config.senha():
                # Compatibilidade com entrada direta pela senha única configurada no .env.
                row = db.garantir_conta_padrao(con)
                if row and (
                    hmac.compare_digest(senha.encode(), config.senha().encode())
                    or db.verificar_senha(senha, row["senha_hash"])
                ):
                    conta = dict(row)

        if email_norm and senha and config.nuvem_url() and not (conta and nuvem.sessao_de(conta["id"])):
            try:
                if da_nuvem := nuvem.entrar(email_norm, senha):
                    conta = da_nuvem
                    _primeira_sincronizacao(request, conta["id"])
            except nuvem.ErroNuvem as e:
                # Com a conta já neste aparelho, a senha local basta: funciona sem internet.
                log.warning("Não foi possível entrar na nuvem: %s", e)
                erro = "" if conta else str(e)

        if conta is None:
            recentes.append(agora)
            erro = erro or ("E-mail ou senha incorretos." if email_norm else "Senha incorreta.")

    _falhas[ip] = recentes
    if erro or conta is None:
        r = pagina(
            request,
            "entrar.html",
            voltar=caminho_seguro(voltar),
            sem_senha=False,
            erro=erro,
            email=email_norm,
        )
        r.status_code = 401
        return r

    _falhas.pop(ip, None)
    request.session["conta_id"] = conta["id"]
    request.session["dentro"] = True
    return RedirectResponse(caminho_seguro(voltar), status_code=303)


@app.get("/criar-conta")
def criar_conta_form(request: Request, voltar: str = "/"):
    if request.session.get("conta_id"):
        return RedirectResponse(caminho_seguro(voltar), status_code=303)
    return pagina(
        request,
        "criar_conta.html",
        voltar=caminho_seguro(voltar),
        erro="",
        email="",
    )


@app.post("/criar-conta")
def criar_conta_post(
    request: Request,
    email: str = Form(""),
    senha: str = Form(""),
    confirmar_senha: str = Form(""),
    voltar: str = Form("/"),
):
    email_norm = db.normalizar_email(email)
    erro = ""
    if not _EMAIL_RE.match(email_norm) or len(email_norm) > 120:
        erro = "Informe um endereço de e-mail válido."
    elif len(senha) < 8:
        erro = "A senha precisa ter pelo menos 8 caracteres."
    elif senha != confirmar_senha:
        erro = "As duas senhas não conferem."
    else:
        with db.conectar() as con:
            if db.buscar_conta_por_email(con, email_norm):
                erro = "Já existe uma conta com este e-mail."

    if erro:
        r = pagina(
            request,
            "criar_conta.html",
            voltar=caminho_seguro(voltar),
            erro=erro,
            email=email_norm,
        )
        r.status_code = 400
        return r

    with db.conectar() as con:
        conta = db.criar_conta(con, email_norm, senha)
    request.session["conta_id"] = conta["id"]
    request.session["dentro"] = True
    avisar(request, "Conta criada neste aparelho.")
    return RedirectResponse(caminho_seguro(voltar), status_code=303)


@app.post("/sair")
def sair(request: Request):
    request.session.clear()
    return RedirectResponse("/entrar", status_code=303)


# ---------- galeria ----------


@app.get("/")
def galeria(request: Request, q: str = "", categoria: str = "", revisar: int = 0, pagina_n: int = 1, ideias: int = 0):
    conta_id = sessao(request)
    q = q.strip()[:200]
    pagina_n = max(1, pagina_n)
    por_ideia = ideias == 1 and bool(q)
    aviso_busca = ""
    inicio = (pagina_n - 1) * config.POR_PAGINA
    with db.conectar() as con:
        ids = None
        if por_ideia:
            onde, args = db.filtro_sql(conta_id, "", categoria, bool(revisar))
            try:
                ids = semantica.buscar(con, q, onde, args)
            except Exception:
                log.exception("Busca semântica indisponível")
                aviso_busca = "Busca inteligente indisponível. Mostrando resultados por palavras."
        consulta = (
            "SELECT l.*, c.nome AS categoria FROM links l"
            " LEFT JOIN categorias c ON c.id = l.categoria_id AND c.excluido_em IS NULL"
        )
        if ids is None:
            onde, args = db.filtro_sql(conta_id, q, categoria, bool(revisar))
            total = con.execute(f"SELECT COUNT(*) FROM links l WHERE {onde}", args).fetchone()[0]
            links = con.execute(
                consulta + f" WHERE {onde} ORDER BY l.criado_em DESC, l.id DESC LIMIT ? OFFSET ?",
                [*args, config.POR_PAGINA, inicio],
            ).fetchall()
        else:
            total = len(ids)
            pagina_ids = ids[inicio : inicio + config.POR_PAGINA]
            marcas = ",".join("?" for _ in pagina_ids)
            linhas = con.execute(consulta + f" WHERE {onde} AND l.id IN ({marcas})", [*args, *pagina_ids])
            por_id = {l["id"]: l for l in linhas}
            links = [por_id[i] for i in pagina_ids if i in por_id]
        categorias = con.execute(
            "SELECT c.id, c.nome, COUNT(l.id) AS n FROM categorias c"
            " LEFT JOIN links l ON l.categoria_id = c.id AND l.conta_id = c.conta_id AND l.excluido_em IS NULL"
            " WHERE c.conta_id = ? AND c.excluido_em IS NULL GROUP BY c.id ORDER BY c.nome",
            (conta_id,),
        ).fetchall()
        geral = con.execute(
            "SELECT COUNT(*) FROM links WHERE conta_id = ? AND excluido_em IS NULL", (conta_id,)
        ).fetchone()[0]
        onde_rev, args_rev = db.filtro_sql(conta_id, "", "", True)
        a_revisar = con.execute(f"SELECT COUNT(*) FROM links l WHERE {onde_rev}", args_rev).fetchone()[0]
        sem = con.execute(
            "SELECT COUNT(*) FROM links WHERE conta_id = ? AND categoria_id IS NULL"
            " AND estado = 'pronto' AND excluido_em IS NULL",
            (conta_id,),
        ).fetchone()[0]
        pendentes = db.pendentes(con, conta_id)

    def endereco(**troca) -> str:
        base = {
            "q": q,
            "ideias": int(por_ideia),
            "categoria": categoria,
            "revisar": revisar or "",
            "pagina_n": "",
        } | troca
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
        por_ideia=por_ideia,
        aviso_busca=aviso_busca,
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


def _guardar(request: Request, conta_id: str, dados: dict, origem: str) -> None:
    with db.conectar() as con:
        _, resultado = db.salvar_link(con, dados, origem, restaurar=True, conta_id=conta_id)
    texto, tipo = MENSAGENS[resultado]
    if resultado == "criado" and "categoria_id" in dados:
        texto = "Link salvo na galeria."
    avisar(request, texto, tipo)
    fundo.acordar()


@app.post("/links")
def criar_link(request: Request, url: str = Form(""), voltar: str = Form("/")):
    """Salva só o endereço; a leitura e a categoria ficam para a fila."""
    conta_id = sessao(request)
    _guardar(request, conta_id, {"url": url}, "manual")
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
    conta_id = sessao(request)
    return classificador.previa({"url": url}, fundo.classificador, fundo.buscar, conta_id=conta_id)


@app.post("/compartilhar")
async def compartilhar_salvar(request: Request):
    conta_id = sessao(request)
    form = await request.form()
    dados = {k: str(form.get(k) or "") for k in ("url", "titulo", "texto", "autor", "imagem", "publicado_em", "aviso")}
    if form.get("com_previa"):
        # A pessoa viu a sugestão e confirmou (ou trocou) a categoria.
        dados |= {"categoria_id": str(form.get("categoria_id") or ""), "confirmado": True}
    else:
        dados = {"url": dados["url"]}  # sem prévia (JavaScript desligado): a fila lê a página
    _guardar(request, conta_id, dados, "manual" if form.get("origem") == "manual" else "compartilhado")
    return RedirectResponse("/", status_code=303)


@app.post("/links/{link_id}/categoria")
def mudar_categoria(request: Request, link_id: int, categoria_id: str = Form("")):
    conta_id = sessao(request)
    with db.conectar() as con:
        nova = int(categoria_id) if categoria_id.isdigit() else None
        if (
            nova is not None
            and not con.execute(
                "SELECT 1 FROM categorias WHERE id = ? AND conta_id = ? AND excluido_em IS NULL", (nova, conta_id)
            ).fetchone()
        ):
            return JSONResponse({"erro": "Essa categoria não existe mais. Atualize a página."}, status_code=404)
        feito = con.execute(
            "UPDATE links SET categoria_id = ?, categoria_manual = 1, estado = 'pronto', atualizado_em = ?"
            " WHERE id = ? AND conta_id = ?",
            (nova, db.agora(), link_id, conta_id),
        ).rowcount
    if not feito:
        return JSONResponse({"erro": "Este link não existe mais. Atualize a página."}, status_code=404)
    return {"ok": True}


@app.post("/links/{link_id}/excluir")
def excluir_link(request: Request, link_id: int):
    conta_id = sessao(request)
    momento = db.agora()
    with db.conectar() as con:
        con.execute(
            "UPDATE links SET excluido_em = ?, atualizado_em = ? WHERE id = ? AND conta_id = ? AND excluido_em IS NULL",
            (momento, momento, link_id, conta_id),
        )
    return {"ok": True}


@app.post("/links/{link_id}/restaurar")
def restaurar_link(request: Request, link_id: int):
    conta_id = sessao(request)
    with db.conectar() as con:
        con.execute(
            "UPDATE links SET excluido_em = NULL, atualizado_em = ? WHERE id = ? AND conta_id = ?",
            (db.agora(), link_id, conta_id),
        )
    return {"ok": True}


@app.get("/status")
def status(request: Request):
    conta_id = sessao(request)
    with db.conectar() as con:
        return {"pendentes": db.pendentes(con, conta_id), "erro": fundo.erro}


# ---------- categorias ----------


@app.get("/categorias")
def categorias_pagina(request: Request):
    conta_id = sessao(request)
    with db.conectar() as con:
        categorias = con.execute(
            "SELECT c.*, COUNT(l.id) AS n FROM categorias c"
            " LEFT JOIN links l ON l.categoria_id = c.id AND l.conta_id = c.conta_id AND l.excluido_em IS NULL"
            " WHERE c.conta_id = ? AND c.excluido_em IS NULL GROUP BY c.id ORDER BY c.nome",
            (conta_id,),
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


def _validar_categoria(con, conta_id: str, nome: str, descricao: str, ignorar_id: int | None = None) -> str:
    if not nome:
        return "Informe o nome da categoria."
    if len(nome) > 40:
        return "O nome da categoria pode ter até 40 caracteres."
    if len(descricao) > 200:
        return "A descrição pode ter até 200 caracteres."
    repetida = con.execute(
        "SELECT id FROM categorias WHERE conta_id = ? AND nome = ? AND excluido_em IS NULL", (conta_id, nome)
    ).fetchone()
    if repetida and repetida["id"] != ignorar_id:
        return f"Já existe uma categoria chamada “{nome}”."
    return ""


@app.post("/categorias")
def criar_categoria(request: Request, nome: str = Form(""), descricao: str = Form("")):
    conta_id = sessao(request)
    nome, descricao = " ".join(nome.split()), " ".join(descricao.split())
    with db.conectar() as con:
        erro = _validar_categoria(con, conta_id, nome, descricao)
        if (
            not erro
            and con.execute(
                "SELECT COUNT(*) FROM categorias WHERE conta_id = ? AND excluido_em IS NULL", (conta_id,)
            ).fetchone()[0]
            >= config.MAX_CATEGORIAS
        ):
            erro = f"O limite é de {config.MAX_CATEGORIAS} categorias. Remova uma antes de criar outra."
        if not erro:
            con.execute(
                "INSERT INTO categorias (conta_id, uid, nome, descricao, atualizado_em, excluido_em)"
                " VALUES (?, ?, ?, ?, ?, NULL)",
                (conta_id, db.novo_uid(), nome, descricao, db.agora()),
            )
    if erro:
        avisar(request, erro, "erro")
        request.session["rascunho"] = {"nome": nome, "descricao": descricao}
    else:
        request.session["reclassificar"] = True
        avisar(request, f"Categoria “{nome}” criada.")
    return RedirectResponse("/categorias", status_code=303)


@app.post("/categorias/reclassificar")
def reclassificar(request: Request):
    conta_id = sessao(request)
    with db.conectar() as con:
        n = con.execute(
            "UPDATE links SET estado = 'classificar', atualizado_em = ?"
            " WHERE conta_id = ? AND categoria_manual = 0 AND estado = 'pronto' AND excluido_em IS NULL",
            (db.agora(), conta_id),
        ).rowcount
    fundo.acordar()
    request.session.pop("reclassificar", None)
    avisar(request, f"{n} links voltaram para a fila de classificação. Os que você categorizou à mão não mudam.")
    return RedirectResponse("/categorias", status_code=303)


@app.post("/categorias/{cat_id}")
def editar_categoria(request: Request, cat_id: int, nome: str = Form(""), descricao: str = Form("")):
    conta_id = sessao(request)
    nome, descricao = " ".join(nome.split()), " ".join(descricao.split())
    with db.conectar() as con:
        erro = _validar_categoria(con, conta_id, nome, descricao, ignorar_id=cat_id)
        antes = con.execute(
            "SELECT nome, descricao FROM categorias WHERE id = ? AND conta_id = ? AND excluido_em IS NULL",
            (cat_id, conta_id),
        ).fetchone()
        if not antes:
            erro = "Essa categoria não existe mais."
        if not erro:
            con.execute(
                "UPDATE categorias SET nome = ?, descricao = ?, atualizado_em = ? WHERE id = ? AND conta_id = ?",
                (nome, descricao, db.agora(), cat_id, conta_id),
            )
    if erro:
        request.session["edicao"] = {"id": cat_id, "nome": nome, "descricao": descricao}
    elif (antes["nome"], antes["descricao"]) != (nome, descricao):
        request.session["reclassificar"] = True
    avisar(request, erro or f"Categoria “{nome}” atualizada.", "erro" if erro else "ok")
    return RedirectResponse(f"/categorias#cat-{cat_id}", status_code=303)


@app.post("/categorias/{cat_id}/excluir")
def excluir_categoria(request: Request, cat_id: int):
    conta_id = sessao(request)
    momento = db.agora()
    with db.conectar() as con:
        # Links classificados pelo modelo voltam para a fila; os escolhidos à mão ficam sem categoria.
        con.execute(
            "UPDATE links SET estado = 'classificar', categoria_id = NULL, atualizado_em = ?"
            " WHERE conta_id = ? AND categoria_id = ? AND categoria_manual = 0",
            (momento, conta_id, cat_id),
        )
        con.execute(
            "UPDATE links SET categoria_id = NULL, atualizado_em = ?"
            " WHERE conta_id = ? AND categoria_id = ? AND categoria_manual = 1",
            (momento, conta_id, cat_id),
        )
        con.execute(
            "UPDATE categorias SET excluido_em = ?, atualizado_em = ? WHERE id = ? AND conta_id = ?",
            (momento, momento, cat_id, conta_id),
        )
    fundo.acordar()
    avisar(request, "Categoria removida. Os links dela serão classificados de novo.")
    return RedirectResponse("/categorias", status_code=303)


# ---------- conexões (extensão, celular, nuvem e conta) ----------


@app.get("/conexoes")
def conexoes(request: Request):
    conta_id = sessao(request)
    with db.conectar() as con:
        conta = db.buscar_conta_por_id(con, conta_id)
    return pagina(
        request,
        "conexoes.html",
        token=conta["token"],
        conta_email=conta["email"],
        nuvem_ligada=bool(config.nuvem_url()),
        conectada=bool(nuvem.sessao_de(conta_id)),
        ultima_sync=db.ler_config(f"sync:{conta_id}"),
        falha_sync=_falhas_sync.get(conta_id, ""),
        base=str(request.base_url).rstrip("/"),
        neste_computador=request.url.hostname in ("localhost", "127.0.0.1"),
        https=request.url.scheme == "https" or request.headers.get("x-forwarded-proto") == "https",
    )


@app.post("/conexoes/token")
def trocar_token(request: Request):
    conta_id = sessao(request)
    db.novo_token(conta_id)
    avisar(request, "Novo token gerado. Clique em Conectar extensão para ela voltar a funcionar.")
    return RedirectResponse("/conexoes", status_code=303)


@app.post("/conexoes/sincronizar")
async def sincronizar_agora(request: Request):
    conta_id = sessao(request)
    try:
        resumo = await run_in_threadpool(_sincronizar, conta_id)
    except nuvem.ErroNuvem as exc:
        avisar(request, f"Não foi possível sincronizar agora: {exc}", "erro")
        return RedirectResponse("/conexoes", status_code=303)
    avisar(
        request,
        f"Sincronização concluída: {resumo['links_enviados']} links enviados, "
        f"{resumo['links_recebidos']} recebidos, {resumo['categorias_enviadas']} categorias enviadas e "
        f"{resumo['categorias_recebidas']} recebidas.",
    )
    return RedirectResponse("/conexoes", status_code=303)


@app.post("/conexoes/nuvem")
def conectar_nuvem(request: Request, email: str = Form(""), senha: str = Form("")):
    """Liga a conta aberta à conta da nuvem. Os links dos dois lados se juntam."""
    conta_id = sessao(request)
    try:
        conta = nuvem.entrar(db.normalizar_email(email), senha, conta_local=conta_id)
    except nuvem.ErroNuvem as e:
        avisar(request, str(e), "erro")
        return RedirectResponse("/conexoes", status_code=303)
    if conta is None:
        avisar(request, "E-mail ou senha da nuvem incorretos.", "erro")
        return RedirectResponse("/conexoes", status_code=303)
    request.session["conta_id"] = conta["id"]
    avisar(request, "Este aparelho está conectado à nuvem.")
    _primeira_sincronizacao(request, conta["id"])
    _acordar_sincronizacao(request)
    return RedirectResponse("/conexoes", status_code=303)


@app.post("/conexoes/nuvem/sair")
def desconectar_nuvem(request: Request):
    conta_id = sessao(request)
    nuvem.sair(conta_id)
    _falhas_sync.pop(conta_id, None)
    avisar(request, "Este aparelho não sincroniza mais. Seus links continuam aqui.")
    return RedirectResponse("/conexoes", status_code=303)


@app.post("/conexoes/conta")
def alterar_conta(
    request: Request,
    senha_atual: str = Form(""),
    email: str = Form(""),
    nova_senha: str = Form(""),
    confirmar_senha: str = Form(""),
):
    conta_id = sessao(request)
    email_norm = db.normalizar_email(email)
    with db.conectar() as con:
        conta = dict(db.buscar_conta_por_id(con, conta_id))
        dono = db.buscar_conta_por_email(con, email_norm)
    erro = ""
    if not _EMAIL_RE.match(email_norm) or len(email_norm) > 120:
        erro = "Informe um endereço de e-mail válido."
    elif nova_senha and len(nova_senha) < 8:
        erro = "A nova senha precisa ter pelo menos 8 caracteres."
    elif nova_senha != confirmar_senha:
        erro = "As duas senhas novas não conferem."
    elif dono and dono["id"] != conta_id:
        erro = "Já existe uma conta com este e-mail."
    elif nuvem.sessao_de(conta_id):
        try:
            nuvem.alterar_conta(conta, senha_atual, email_norm, nova_senha)
        except nuvem.ErroNuvem as e:
            erro = str(e)
    elif not db.verificar_senha(senha_atual, conta["senha_hash"]):
        erro = "A senha atual está incorreta."
    if not erro:
        with db.conectar() as con:
            con.execute(
                "UPDATE contas SET email = ?, senha_hash = ?, atualizado_em = ? WHERE id = ?",
                (email_norm, db.hash_senha(nova_senha or senha_atual), db.agora(), conta_id),
            )
    avisar(request, erro or "Sua conta foi atualizada.", "erro" if erro else "ok")
    return RedirectResponse("/conexoes#conta", status_code=303)


# ---------- API da extensão (token, sem cookie) ----------

CORS = {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Headers": "Authorization, Content-Type",
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Access-Control-Max-Age": "7200",  # evita um OPTIONS antes de cada pedido da extensão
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
    conta_id = token(request)
    with db.conectar() as con:
        rows = con.execute(
            "SELECT url, excluido_em FROM links WHERE conta_id = ? AND dominio = 'x.com'", (conta_id,)
        ).fetchall()
    return JSONResponse(
        {"links": [{"url": row["url"], "removido": row["excluido_em"] is not None} for row in rows]},
        headers=CORS,
    )


def url_post_x(corpo: dict) -> str:
    url = corpo.get("url")
    if not isinstance(url, str) or not re.fullmatch(r"https://x\.com/[A-Za-z0-9_]+/status/[0-9]+", url):
        raise HTTPException(400, "Endereço de post inválido.")
    return url


@app.post("/api/x/consultar")
def api_consultar_x(request: Request, corpo: dict):
    conta_id = token(request)
    url = url_post_x(corpo)
    with db.conectar() as con:
        ativo = con.execute(
            "SELECT c.nome FROM links l LEFT JOIN categorias c ON c.id = l.categoria_id AND c.excluido_em IS NULL "
            "WHERE l.conta_id = ? AND l.url = ? AND l.excluido_em IS NULL",
            (conta_id, url),
        ).fetchone()
    return JSONResponse({"existente": bool(ativo), "categoria": ativo["nome"] if ativo else None}, headers=CORS)


@app.post("/api/x/remover")
def api_remover_x(request: Request, corpo: dict):
    conta_id = token(request)
    url = url_post_x(corpo)
    with db.conectar() as con:
        agora = db.agora()
        mudou = con.execute(
            "UPDATE links SET excluido_em = ?, atualizado_em = ? "
            "WHERE conta_id = ? AND url = ? AND excluido_em IS NULL",
            (agora, agora, conta_id, url),
        ).rowcount
    if mudou:
        _acordar_sincronizacao(request)
    return JSONResponse({"removido": bool(mudou)}, headers=CORS)


@app.post("/api/previa")
async def api_previa(request: Request):
    conta_id = token(request)
    try:
        item = await request.json()
    except ValueError:
        item = None
    if not isinstance(item, dict):
        raise HTTPException(400, "Pedido inválido.")
    resultado = await run_in_threadpool(classificador.previa, item, fundo.classificador, fundo.buscar, conta_id)
    return JSONResponse(resultado, headers=CORS)


@app.post("/api/links")
async def api_links(request: Request):
    conta_id = token(request)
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
            _, resultado = db.salvar_link(con, item, origem, restaurar=origem == "extensao", conta_id=conta_id)
            contagem[resultado] = contagem.get(resultado, 0) + 1
    fundo.acordar()
    if any(contagem.get(k) for k in ("criado", "restaurado", "atualizado")):
        _acordar_sincronizacao(request)
    return JSONResponse(contagem, headers=CORS)


# ---------- app instalável ----------


@app.get("/manifest.webmanifest")
def manifesto():
    return FileResponse(PASTA / "static" / "manifest.webmanifest", media_type="application/manifest+json")


@app.get("/sw.js")
def service_worker():
    return FileResponse(PASTA / "static" / "sw.js", media_type="text/javascript")
