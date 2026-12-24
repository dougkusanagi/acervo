"""Cliente do serviço de sincronização (nuvem/) e sincronização bidirecional de contas.

O aparelho entra com e-mail e senha e guarda uma sessão. Nenhuma chave da Cloudflare fica aqui.
"""

import hashlib
import logging
import platform
import secrets
import sqlite3
import threading
from typing import Any

import httpx

from . import config, db

log = logging.getLogger("galeria.nuvem")

_TEMPO = httpx.Timeout(25.0, connect=8.0)
_ITERACOES_MAX = 2_000_000
_LOTE_ENVIO, _LOTE_BUSCA = 50, 200

_CAMPOS_LINK = [
    "url",
    "dominio",
    "titulo",
    "texto",
    "autor",
    "imagem",
    "origem",
    "publicado_em",
    "criado_em",
    "atualizado_em",
    "excluido_em",
    "estado",
    "aviso",
    "confianca",
    "categoria_manual",
]


class ErroNuvem(RuntimeError):
    """Erro ao falar com o serviço de sincronização. A mensagem pode ser mostrada à pessoa."""

    def __init__(self, mensagem: str, codigo: str = "") -> None:
        super().__init__(mensagem)
        self.codigo = codigo


class ClienteNuvem:
    def __init__(self, sessao: str = "", url: str | None = None, transport: httpx.BaseTransport | None = None) -> None:
        self.url = (url if url is not None else config.nuvem_url()).rstrip("/")
        self.sessao = sessao
        self._http = httpx.Client(timeout=_TEMPO, transport=transport)

    def fechar(self) -> None:
        self._http.close()

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.fechar()

    def pedir(self, metodo: str, caminho: str, corpo: dict | None = None) -> dict[str, Any]:
        if not self.url:
            raise ErroNuvem("A sincronização está desligada neste servidor.")
        cabecalhos = {"Authorization": f"Bearer {self.sessao}"} if self.sessao else {}
        try:
            r = self._http.request(metodo, self.url + caminho, json=corpo, headers=cabecalhos)
        except httpx.HTTPError as e:
            raise ErroNuvem("Não foi possível falar com a nuvem. Confira a internet e tente de novo.", "rede") from e
        try:
            dados = r.json()
        except ValueError:
            dados = None
        if not isinstance(dados, dict):
            raise ErroNuvem(f"A nuvem respondeu de forma inesperada (código {r.status_code}). Tente de novo.")
        if r.status_code >= 400:
            raise ErroNuvem(dados.get("erro") or "A nuvem não conseguiu concluir o pedido.", dados.get("codigo") or "")
        return dados

    def derivar(self, email: str, senha: str) -> str:
        """A senha não sai do aparelho: a nuvem recebe só o resultado do PBKDF2."""
        sal = self.pedir("POST", "/v1/sal", {"email": email})
        iteracoes = int(sal["iteracoes"])
        if not 1 <= iteracoes <= _ITERACOES_MAX:
            raise ErroNuvem("A nuvem respondeu de forma inesperada. Tente de novo mais tarde.")
        return _pbkdf2(senha, sal["sal"], iteracoes)

    def entrar(self, email: str, senha: str) -> dict[str, str]:
        """Abre uma sessão e devolve a conta (`id` e `email`)."""
        corpo = {"email": email, "derivada": self.derivar(email, senha), "aparelho": platform.node()[:80]}
        r = self.pedir("POST", "/v1/entrar", corpo)
        self.sessao = r["sessao"]
        return r["conta"]

    def estado(self) -> dict[str, Any]:
        return self.pedir("GET", "/v1/estado")

    def enviar_categorias(self, itens: list[dict]) -> None:
        self._enviar("/v1/categorias", itens)

    def enviar_links(self, itens: list[dict]) -> None:
        self._enviar("/v1/links", itens)

    def _enviar(self, caminho: str, itens: list[dict]) -> None:
        for i in range(0, len(itens), _LOTE_ENVIO):
            self.pedir("POST", caminho, {"itens": itens[i : i + _LOTE_ENVIO]})

    def buscar_links(self, urls: list[str]) -> list[dict[str, Any]]:
        links = []
        for i in range(0, len(urls), _LOTE_BUSCA):
            links += self.pedir("POST", "/v1/links/buscar", {"urls": urls[i : i + _LOTE_BUSCA]})["links"]
        return links


def _pbkdf2(senha: str, sal: str, iteracoes: int) -> str:
    return hashlib.pbkdf2_hmac("sha256", senha.encode(), sal.encode("ascii"), iteracoes).hex()


# ---------- sessão deste aparelho ----------


def _chave_sessao(conta_id: str) -> str:
    return f"sessao_nuvem:{conta_id}"


def sessao_de(conta_id: str) -> str:
    return db.ler_config(_chave_sessao(conta_id)) if config.nuvem_url() else ""


def _esquecer_sessao(conta_id: str, sessao: str) -> None:
    with db.conectar() as con:  # só a sessão recusada: outra pode ter acabado de entrar no lugar
        con.execute("DELETE FROM config WHERE chave = ? AND valor = ?", (_chave_sessao(conta_id), sessao))


def entrar(email: str, senha: str, conta_local: str | None = None, cliente: ClienteNuvem | None = None) -> dict | None:
    """Entra na nuvem e devolve a conta local ligada a ela, ou None se e-mail ou senha não conferem.

    `conta_local` é a conta já aberta que a pessoa pediu para ligar à nuvem.
    """
    with cliente or ClienteNuvem() as cli:
        try:
            remota = cli.entrar(email, senha)
        except ErroNuvem as e:
            if e.codigo == "credenciais":
                return None
            raise
        with db.conectar() as con:
            conta = _ligar(con, remota, senha, conta_local)
            con.execute(
                "INSERT OR REPLACE INTO config (chave, valor) VALUES (?, ?)", (_chave_sessao(conta["id"]), cli.sessao)
            )
    return conta


def _ligar(con: sqlite3.Connection, remota: dict, senha: str, conta_local: str | None) -> dict:
    """Acha ou cria a conta local da conta da nuvem, com a senha usada agora valendo também sem internet."""
    conta = db.buscar_conta_por_id(con, remota["id"])
    if not conta:
        local = (
            db.buscar_conta_por_id(con, conta_local) if conta_local else db.buscar_conta_por_email(con, remota["email"])
        )
        if not local:
            return db.criar_conta(con, remota["email"], senha, conta_id=remota["id"], com_categorias_padrao=False)
        tem_links = con.execute("SELECT 1 FROM links WHERE conta_id = ? LIMIT 1", (local["id"],)).fetchone()
        if tem_links and not conta_local and not db.verificar_senha(senha, local["senha_hash"]):
            raise ErroNuvem(
                "Já existe neste aparelho uma conta com este e-mail e outra senha. Entre nela e ligue-a em Conexões."
            )
        # A conta deste aparelho passa a ser a da nuvem; links e categorias se juntam na sincronização.
        if not con.in_transaction:
            con.execute("BEGIN")
        con.execute("PRAGMA defer_foreign_keys = ON")
        con.execute("UPDATE contas SET id = ? WHERE id = ?", (remota["id"], local["id"]))
        for tabela in ("categorias", "links"):
            con.execute(f"UPDATE {tabela} SET conta_id = ? WHERE conta_id = ?", (remota["id"], local["id"]))
        if not tem_links:
            con.execute("DELETE FROM categorias WHERE conta_id = ?", (remota["id"],))
    outra = db.buscar_conta_por_email(con, remota["email"])
    if outra and outra["id"] != remota["id"]:
        raise ErroNuvem("Já existe neste aparelho outra conta com o e-mail da conta da nuvem.")
    con.execute(
        "UPDATE contas SET email = ?, senha_hash = ? WHERE id = ?",
        (remota["email"], db.hash_senha(senha), remota["id"]),
    )
    return dict(db.buscar_conta_por_id(con, remota["id"]))


def sair(conta_id: str) -> None:
    """Desliga este aparelho da nuvem. Os dados locais ficam."""
    sessao = sessao_de(conta_id)
    if not sessao:
        return
    try:
        with ClienteNuvem(sessao) as cli:
            cli.pedir("POST", "/v1/sair", {})
    except ErroNuvem:
        log.warning("A sessão não foi encerrada na nuvem; ela vence sozinha.", exc_info=True)
    _esquecer_sessao(conta_id, sessao)


def alterar_conta(conta: dict, senha_atual: str, email: str, nova_senha: str) -> None:
    """Troca e-mail e, se informada, a senha na nuvem. Encerra as sessões dos outros aparelhos se a senha mudar."""
    sessao = sessao_de(conta["id"])
    with ClienteNuvem(sessao) as cli:
        atual = cli.estado()["conta"]["email"]  # outro aparelho pode ter trocado o e-mail
        corpo: dict[str, Any] = {"derivada": cli.derivar(atual, senha_atual), "email": email}
        if nova_senha:
            sal = secrets.token_hex(16)
            corpo["nova"] = {
                "sal": sal,
                "iteracoes": db.PBKDF2_ITERACOES,
                "derivada": _pbkdf2(nova_senha, sal, db.PBKDF2_ITERACOES),
            }
        cli.pedir("POST", "/v1/conta", corpo)


# ---------- sincronização ----------

_trava = threading.Lock()


def sincronizar_conta(conta_id: str, cliente: ClienteNuvem | None = None) -> dict[str, Any]:
    """Junta os dados daqui e da nuvem. Uma por vez: a manual não se sobrepõe à automática."""
    with _trava:
        if cliente:
            return _sincronizar(conta_id, cliente)
        sessao = sessao_de(conta_id)
        if not sessao:
            raise ErroNuvem("Este aparelho não está conectado à nuvem.", "sessao")
        try:
            with ClienteNuvem(sessao) as cli:
                return _sincronizar(conta_id, cli)
        except ErroNuvem as e:
            if e.codigo == "sessao":
                _esquecer_sessao(conta_id, sessao)
            raise


def _mais_novo(a: dict, b: dict | None) -> bool:
    return b is None or str(a["atualizado_em"]) > str(b["atualizado_em"])


def _sincronizar(conta_id: str, cli: ClienteNuvem) -> dict[str, Any]:
    with db.conectar() as con:
        if not db.buscar_conta_por_id(con, conta_id):
            raise ErroNuvem("Conta local não encontrada.")
    # Compara só endereço e data; o conteúdo vem apenas dos links novos ou mais recentes na nuvem.
    estado = cli.estado()
    if estado["conta"]["id"] != conta_id:
        raise ErroNuvem("A sessão é de outra conta. Entre de novo.", "sessao")
    _atualizar_email(conta_id, estado["conta"]["email"])

    # 1. Categorias. Recebe antes de enviar: uma categoria local com o mesmo nome adota o uid da
    #    nuvem, em vez de criar lá uma repetida.
    recebidas_cat = _receber_categorias(conta_id, estado["categorias"])
    remotas_cat = {c["uid"]: c for c in estado["categorias"]}
    with db.conectar() as con:
        locais_cat = [dict(r) for r in con.execute("SELECT * FROM categorias WHERE conta_id = ?", (conta_id,))]
    enviar_cat = [c for c in locais_cat if _mais_novo(c, remotas_cat.get(c["uid"]))]
    cli.enviar_categorias(
        [{k: c[k] for k in ("uid", "nome", "descricao", "atualizado_em", "excluido_em")} for c in enviar_cat]
    )

    # 2. Links, identificados pelo endereço.
    with db.conectar() as con:
        locais = {r["url"]: dict(r) for r in con.execute("SELECT * FROM links WHERE conta_id = ?", (conta_id,))}
    remotos = {r["url"]: r for r in estado["links"]}
    uid_de = {c["id"]: c["uid"] for c in locais_cat}
    enviar = [link for url, link in locais.items() if _mais_novo(link, remotos.get(url))]
    cli.enviar_links(
        [{k: x[k] for k in _CAMPOS_LINK} | {"categoria_uid": uid_de.get(x["categoria_id"])} for x in enviar]
    )
    baixados = cli.buscar_links([url for url, r in remotos.items() if _mais_novo(r, locais.get(url))])
    recebidos = _receber_links(conta_id, baixados, locais, {c["uid"]: c["id"] for c in locais_cat})

    momento = db.agora()
    db.salvar_config(f"sync:{conta_id}", momento)
    return {
        "sincronizado_em": momento,
        "categorias_enviadas": len(enviar_cat),
        "categorias_recebidas": recebidas_cat,
        "links_enviados": len(enviar),
        "links_recebidos": recebidos,
    }


def _atualizar_email(conta_id: str, email: str) -> None:
    try:
        with db.conectar() as con:
            con.execute("UPDATE contas SET email = ? WHERE id = ? AND email <> ?", (email, conta_id, email))
    except sqlite3.IntegrityError:
        log.warning("O e-mail novo da conta já é usado por outra conta deste aparelho.")


def _receber_categorias(conta_id: str, remotas: list[dict]) -> int:
    recebidas = 0
    with db.conectar() as con:
        locais = {r["uid"]: dict(r) for r in con.execute("SELECT * FROM categorias WHERE conta_id = ?", (conta_id,))}
        for rem in remotas:
            loc = locais.get(rem["uid"])
            if not _mais_novo(rem, loc):
                continue
            valores = (rem["nome"], rem.get("descricao") or "", rem["atualizado_em"], rem.get("excluido_em"))
            conflito = (
                rem.get("excluido_em") is None
                and con.execute(
                    "SELECT id, uid FROM categorias WHERE conta_id = ? AND nome = ? AND excluido_em IS NULL AND uid <> ?",
                    (conta_id, rem["nome"], rem["uid"]),
                ).fetchone()
            )
            if conflito and (loc is not None or conflito["uid"] in {r["uid"] for r in remotas}):
                # Duas categorias já conhecidas acabaram com o mesmo nome: junta os links na que chegou.
                con.execute(
                    "UPDATE categorias SET excluido_em = ?, atualizado_em = ? WHERE id = ?",
                    (db.agora(), db.agora(), conflito["id"]),
                )
                if loc is None:
                    con.execute(
                        "INSERT INTO categorias (conta_id, uid, nome, atualizado_em) VALUES (?, ?, ?, '')",
                        (conta_id, rem["uid"], rem["nome"]),
                    )
                con.execute(
                    "UPDATE links SET categoria_id = (SELECT id FROM categorias WHERE conta_id = ? AND uid = ?),"
                    " atualizado_em = ? WHERE categoria_id = ?",
                    (conta_id, rem["uid"], db.agora(), conflito["id"]),
                )
            elif conflito:
                con.execute("UPDATE categorias SET uid = ? WHERE id = ?", (rem["uid"], conflito["id"]))
            elif loc is None:
                con.execute(
                    "INSERT INTO categorias (conta_id, uid, nome, atualizado_em, excluido_em) VALUES (?, ?, ?, '', ?)",
                    (conta_id, rem["uid"], rem["nome"], rem.get("excluido_em")),
                )
            con.execute(
                "UPDATE categorias SET nome = ?, descricao = ?, atualizado_em = ?, excluido_em = ?"
                " WHERE conta_id = ? AND uid = ?",
                (*valores, conta_id, rem["uid"]),
            )
            recebidas += 1
    return recebidas


def _receber_links(conta_id: str, remotos: list[dict], locais: dict[str, dict], id_de: dict[str, int]) -> int:
    recebidos = 0
    with db.conectar() as con:
        for rem in remotos:
            loc = locais.get(rem["url"])
            valores = {
                "dominio": rem["dominio"],
                "titulo": rem.get("titulo") or "",
                "texto": rem.get("texto") or "",
                "autor": rem.get("autor") or "",
                "imagem": rem.get("imagem") or "",
                "origem": rem.get("origem") or "manual",
                "publicado_em": rem.get("publicado_em"),
                "criado_em": loc["criado_em"] if loc else rem["criado_em"],
                "atualizado_em": rem["atualizado_em"],
                "excluido_em": rem.get("excluido_em"),
                "estado": rem.get("estado") or "pronto",
                "aviso": rem.get("aviso") or "",
                "categoria_id": id_de.get(rem.get("categoria_uid")),
                "confianca": rem.get("confianca"),
                "categoria_manual": int(rem.get("categoria_manual") or 0),
            }
            # Se o link mudou aqui durante a sincronização, a próxima compara as datas.
            if loc is None:
                recebidos += con.execute(
                    f"INSERT INTO links (conta_id, url, {', '.join(valores)})"
                    f" VALUES (?, ?, {', '.join('?' * len(valores))}) ON CONFLICT(conta_id, url) DO NOTHING",
                    (conta_id, rem["url"], *valores.values()),
                ).rowcount
            else:
                recebidos += con.execute(
                    f"UPDATE links SET {', '.join(f'{k} = ?' for k in valores)} WHERE id = ? AND atualizado_em = ?",
                    (*valores.values(), loc["id"], loc["atualizado_em"]),
                ).rowcount
    return recebidos
