"""Cliente REST do Cloudflare D1 e sincronização bidirecional de contas."""

import logging
import threading
from typing import Any

import httpx

from . import config, db

log = logging.getLogger("galeria.d1")

_API_BASE = "https://api.cloudflare.com/client/v4"
_TIMEOUT = 20.0

_COMANDOS_ESQUEMA = [
    """CREATE TABLE IF NOT EXISTS contas (
        id TEXT PRIMARY KEY,
        email TEXT NOT NULL UNIQUE COLLATE NOCASE,
        senha_hash TEXT NOT NULL,
        token TEXT NOT NULL UNIQUE,
        criado_em TEXT NOT NULL,
        atualizado_em TEXT NOT NULL
    )""",
    """CREATE TABLE IF NOT EXISTS categorias (
        uid TEXT PRIMARY KEY,
        conta_id TEXT NOT NULL REFERENCES contas(id) ON DELETE CASCADE,
        nome TEXT NOT NULL COLLATE NOCASE,
        descricao TEXT NOT NULL DEFAULT '',
        atualizado_em TEXT NOT NULL,
        excluido_em TEXT
    )""",
    "CREATE INDEX IF NOT EXISTS d1_categorias_conta ON categorias(conta_id)",
    """CREATE TABLE IF NOT EXISTS links (
        conta_id TEXT NOT NULL REFERENCES contas(id) ON DELETE CASCADE,
        url TEXT NOT NULL,
        dominio TEXT NOT NULL,
        titulo TEXT NOT NULL DEFAULT '',
        texto TEXT NOT NULL DEFAULT '',
        autor TEXT NOT NULL DEFAULT '',
        imagem TEXT NOT NULL DEFAULT '',
        origem TEXT NOT NULL,
        publicado_em TEXT,
        criado_em TEXT NOT NULL,
        atualizado_em TEXT NOT NULL,
        excluido_em TEXT,
        estado TEXT NOT NULL DEFAULT 'novo',
        aviso TEXT NOT NULL DEFAULT '',
        categoria_uid TEXT,
        confianca REAL,
        categoria_manual INTEGER NOT NULL DEFAULT 0,
        PRIMARY KEY (conta_id, url)
    )""",
    "CREATE INDEX IF NOT EXISTS d1_links_conta_atualizado ON links(conta_id, atualizado_em)",
]


class ErroD1(RuntimeError):
    """Erro ao consultar ou sincronizar com o Cloudflare D1."""


class ClienteD1:
    """Wrapper leve sobre a API HTTP do Cloudflare D1."""

    def __init__(
        self,
        account_id: str | None = None,
        database_id: str | None = None,
        api_token: str | None = None,
        transport: httpx.BaseTransport | None = None,
    ) -> None:
        self.account_id = account_id if account_id is not None else config.cloudflare_account_id()
        self.database_id = database_id if database_id is not None else config.cloudflare_d1_database_id()
        self.api_token = api_token if api_token is not None else config.cloudflare_api_token()
        self._transport = transport
        self._http: httpx.Client | None = None

    def _client(self) -> httpx.Client:
        if self._http is None or self._http.is_closed:
            self._http = httpx.Client(
                timeout=_TIMEOUT,
                transport=self._transport,
                headers={"Authorization": f"Bearer {self.api_token}", "Content-Type": "application/json"},
            )
        return self._http

    def fechar(self) -> None:
        if self._http is not None and not self._http.is_closed:
            self._http.close()

    @property
    def ativo(self) -> bool:
        return bool(self.account_id and self.database_id and self.api_token)

    def _url(self) -> str:
        return f"{_API_BASE}/accounts/{self.account_id}/d1/database/{self.database_id}/query"

    def executar(self, sql: str, params: list[Any] | None = None) -> list[dict[str, Any]]:
        if not self.ativo:
            raise ErroD1("Cloudflare D1 não está configurado.")
        payload: dict[str, Any] = {"sql": sql}
        if params is not None:
            payload["params"] = params
        try:
            resp = self._client().post(self._url(), json=payload)
        except httpx.HTTPError as exc:
            raise ErroD1(f"Falha de rede ao acessar Cloudflare D1: {exc}") from exc

        try:
            corpo = resp.json()
        except ValueError as exc:
            raise ErroD1(f"Resposta inválida do Cloudflare D1 (HTTP {resp.status_code}).") from exc

        if resp.status_code >= 400 or not corpo.get("success", False):
            erros = corpo.get("errors") or []
            detalhe = "; ".join(str(e.get("message") or e) for e in erros) or f"HTTP {resp.status_code}"
            raise ErroD1(f"Erro no Cloudflare D1: {detalhe}")

        resultados = corpo.get("result") or []
        if not resultados:
            return []
        primeiro = resultados[0]
        if not primeiro.get("success", True):
            raise ErroD1(f"Consulta D1 falhou: {primeiro.get('error') or 'erro desconhecido'}")
        return list(primeiro.get("results") or [])

    def iniciar_esquema(self) -> None:
        for comando in _COMANDOS_ESQUEMA:
            self.executar(comando)

    def buscar_conta_por_email(self, email: str) -> dict[str, Any] | None:
        linhas = self.executar("SELECT * FROM contas WHERE email = ? LIMIT 1", [db.normalizar_email(email)])
        return linhas[0] if linhas else None

    def upsert_conta(self, conta: dict[str, Any]) -> None:
        self.executar(
            """INSERT INTO contas (id, email, senha_hash, token, criado_em, atualizado_em)
               VALUES (?, ?, ?, ?, ?, ?)
               ON CONFLICT(id) DO UPDATE SET
                   email = excluded.email,
                   senha_hash = excluded.senha_hash,
                   token = excluded.token,
                   atualizado_em = excluded.atualizado_em
               WHERE excluded.atualizado_em >= contas.atualizado_em""",
            [
                conta["id"],
                conta["email"],
                conta["senha_hash"],
                conta["token"],
                conta["criado_em"],
                conta["atualizado_em"],
            ],
        )


def cliente_padrao() -> ClienteD1:
    return ClienteD1()


_trava = threading.Lock()


def sincronizar_conta(conta_id: str, cliente: ClienteD1 | None = None) -> dict[str, Any]:
    """Evita sobrepor a sincronização manual à automática."""
    with _trava:
        cli = cliente or cliente_padrao()
        try:
            return _sincronizar(conta_id, cli)
        finally:
            if cliente is None:
                cli.fechar()


def _baixar_links(cli: ClienteD1, conta_id: str, urls: list[str]) -> list[dict[str, Any]]:
    """Conteúdo dos links pedidos. Se forem muitos (aparelho novo), baixa todos numa só consulta."""
    if not urls:
        return []
    if len(urls) > 90:  # o D1 aceita até 100 parâmetros por consulta
        return cli.executar("SELECT * FROM links WHERE conta_id = ?", [conta_id])
    marcas = ", ".join("?" for _ in urls)
    return cli.executar(f"SELECT * FROM links WHERE conta_id = ? AND url IN ({marcas})", [conta_id, *urls])


def _sincronizar(conta_id: str, cli: ClienteD1) -> dict[str, Any]:
    if not cli.ativo:
        raise ErroD1("Cloudflare D1 não está configurado.")

    with db.conectar() as con:
        conta = db.buscar_conta_por_id(con, conta_id)
        if not conta:
            raise ErroD1("Conta local não encontrada.")
        conta_dict = dict(conta)

    # 1. Garante a conta no D1 e atualiza token/senha se o remoto for mais recente.
    cli.upsert_conta(conta_dict)
    remota_lista = cli.executar("SELECT * FROM contas WHERE id = ? LIMIT 1", [conta_id])
    if remota_lista:
        remota = remota_lista[0]
        if str(remota.get("atualizado_em") or "") > str(conta_dict["atualizado_em"]):
            with db.conectar() as con:
                con.execute(
                    "UPDATE contas SET email = ?, senha_hash = ?, token = ?, atualizado_em = ? WHERE id = ?",
                    (remota["email"], remota["senha_hash"], remota["token"], remota["atualizado_em"], conta_id),
                )

    enviadas_cat = 0
    recebidas_cat = 0
    enviados_links = 0
    recebidos_links = 0

    # 2. Sincroniza categorias (por uid).
    with db.conectar() as con:
        locais_cat = [
            dict(r) for r in con.execute("SELECT * FROM categorias WHERE conta_id = ?", (conta_id,)).fetchall()
        ]
    remotas_cat = cli.executar("SELECT * FROM categorias WHERE conta_id = ?", [conta_id])
    mapa_rem_cat = {r["uid"]: r for r in remotas_cat}
    mapa_loc_cat = {r["uid"]: r for r in locais_cat}

    for cat in locais_cat:
        rem = mapa_rem_cat.get(cat["uid"])
        if rem is None or str(cat["atualizado_em"]) > str(rem.get("atualizado_em") or ""):
            cli.executar(
                """INSERT INTO categorias (uid, conta_id, nome, descricao, atualizado_em, excluido_em)
                   VALUES (?, ?, ?, ?, ?, ?)
                   ON CONFLICT(uid) DO UPDATE SET
                       nome = excluded.nome,
                       descricao = excluded.descricao,
                       atualizado_em = excluded.atualizado_em,
                       excluido_em = excluded.excluido_em WHERE excluded.atualizado_em > categorias.atualizado_em""",
                [cat["uid"], conta_id, cat["nome"], cat["descricao"], cat["atualizado_em"], cat["excluido_em"]],
            )
            enviadas_cat += 1

    with db.conectar() as con:
        for rem in remotas_cat:
            loc = mapa_loc_cat.get(rem["uid"])
            if loc is None:
                # Evita conflito de nome ativo com categoria padrão recém-criada localmente.
                if rem.get("excluido_em") is None:
                    conflito = con.execute(
                        "SELECT id FROM categorias WHERE conta_id = ? AND nome = ? AND excluido_em IS NULL",
                        (conta_id, rem["nome"]),
                    ).fetchone()
                    if conflito:
                        con.execute(
                            "UPDATE categorias SET uid = ?, descricao = ?, atualizado_em = ? WHERE id = ?",
                            (rem["uid"], rem.get("descricao") or "", rem["atualizado_em"], conflito["id"]),
                        )
                        recebidas_cat += 1
                        continue
                con.execute(
                    "INSERT INTO categorias (conta_id, uid, nome, descricao, atualizado_em, excluido_em)"
                    " VALUES (?, ?, ?, ?, ?, ?)",
                    (
                        conta_id,
                        rem["uid"],
                        rem["nome"],
                        rem.get("descricao") or "",
                        rem["atualizado_em"],
                        rem.get("excluido_em"),
                    ),
                )
                recebidas_cat += 1
            elif str(rem.get("atualizado_em") or "") > str(loc["atualizado_em"]):
                con.execute(
                    "UPDATE categorias SET nome = ?, descricao = ?, atualizado_em = ?, excluido_em = ?"
                    " WHERE conta_id = ? AND uid = ?",
                    (
                        rem["nome"],
                        rem.get("descricao") or "",
                        rem["atualizado_em"],
                        rem.get("excluido_em"),
                        conta_id,
                        rem["uid"],
                    ),
                )
                recebidas_cat += 1

        # Mapa atualizado de categorias locais: id <-> uid.
        cats_atual = con.execute("SELECT id, uid FROM categorias WHERE conta_id = ?", (conta_id,)).fetchall()
        id_para_uid = {r["id"]: r["uid"] for r in cats_atual}
        uid_para_id = {r["uid"]: r["id"] for r in cats_atual}

        locais_links = [dict(r) for r in con.execute("SELECT * FROM links WHERE conta_id = ?", (conta_id,)).fetchall()]

    # 3. Sincroniza links (por conta_id + url).
    # Compara só endereço e data; o conteúdo vem apenas dos links novos ou mais recentes no D1.
    resumo_links = cli.executar("SELECT url, atualizado_em FROM links WHERE conta_id = ?", [conta_id])
    mapa_rem_links = {r["url"]: r for r in resumo_links}
    mapa_loc_links = {r["url"]: r for r in locais_links}

    links_para_enviar = [
        link
        for link in locais_links
        if (rem := mapa_rem_links.get(link["url"])) is None
        or str(link["atualizado_em"]) > str(rem.get("atualizado_em") or "")
    ]
    # Envia em lotes de 5 (85 parâmetros por consulta, abaixo do limite de 100 do D1).
    for i in range(0, len(links_para_enviar), 5):
        lote = links_para_enviar[i : i + 5]
        marcadores = ", ".join(["(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"] * len(lote))
        params_lote: list[Any] = []
        for link in lote:
            params_lote.extend(
                [
                    conta_id,
                    link["url"],
                    link["dominio"],
                    link["titulo"],
                    link["texto"],
                    link["autor"],
                    link["imagem"],
                    link["origem"],
                    link["publicado_em"],
                    link["criado_em"],
                    link["atualizado_em"],
                    link["excluido_em"],
                    link["estado"],
                    link["aviso"],
                    id_para_uid.get(link["categoria_id"]),
                    link["confianca"],
                    link["categoria_manual"],
                ]
            )
        cli.executar(
            f"""INSERT INTO links (conta_id, url, dominio, titulo, texto, autor, imagem, origem, publicado_em,
                   criado_em, atualizado_em, excluido_em, estado, aviso, categoria_uid, confianca, categoria_manual)
               VALUES {marcadores}
               ON CONFLICT(conta_id, url) DO UPDATE SET
                   dominio = excluded.dominio,
                   titulo = excluded.titulo,
                   texto = excluded.texto,
                   autor = excluded.autor,
                   imagem = excluded.imagem,
                   origem = excluded.origem,
                   publicado_em = excluded.publicado_em,
                   atualizado_em = excluded.atualizado_em,
                   excluido_em = excluded.excluido_em,
                   estado = excluded.estado,
                   aviso = excluded.aviso,
                   categoria_uid = excluded.categoria_uid,
                   confianca = excluded.confianca,
                   categoria_manual = excluded.categoria_manual WHERE excluded.atualizado_em > links.atualizado_em""",
            params_lote,
        )
        enviados_links += len(lote)

    remotos_links = _baixar_links(
        cli,
        conta_id,
        [
            r["url"]
            for r in resumo_links
            if (loc := mapa_loc_links.get(r["url"])) is None
            or str(r.get("atualizado_em") or "") > str(loc["atualizado_em"])
        ],
    )
    with db.conectar() as con:
        for rem in remotos_links:
            loc = mapa_loc_links.get(rem["url"])
            cat_id = uid_para_id.get(rem.get("categoria_uid"))
            if loc is None:
                # Se o link foi salvo aqui durante a sincronização, a próxima compara as datas.
                recebidos_links += con.execute(
                    "INSERT INTO links (conta_id, url, dominio, titulo, texto, autor, imagem, origem, publicado_em,"
                    " criado_em, atualizado_em, excluido_em, estado, aviso, categoria_id, confianca, categoria_manual)"
                    " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
                    " ON CONFLICT(conta_id, url) DO NOTHING",
                    (
                        conta_id,
                        rem["url"],
                        rem["dominio"],
                        rem.get("titulo") or "",
                        rem.get("texto") or "",
                        rem.get("autor") or "",
                        rem.get("imagem") or "",
                        rem.get("origem") or "manual",
                        rem.get("publicado_em"),
                        rem["criado_em"],
                        rem["atualizado_em"],
                        rem.get("excluido_em"),
                        rem.get("estado") or "pronto",
                        rem.get("aviso") or "",
                        cat_id,
                        rem.get("confianca"),
                        int(rem.get("categoria_manual") or 0),
                    ),
                ).rowcount
            elif str(rem.get("atualizado_em") or "") > str(loc["atualizado_em"]):
                con.execute(
                    "UPDATE links SET dominio = ?, titulo = ?, texto = ?, autor = ?, imagem = ?, origem = ?,"
                    " publicado_em = ?, atualizado_em = ?, excluido_em = ?, estado = ?, aviso = ?, categoria_id = ?,"
                    " confianca = ?, categoria_manual = ? WHERE id = ? AND atualizado_em = ?",
                    (
                        rem["dominio"],
                        rem.get("titulo") or "",
                        rem.get("texto") or "",
                        rem.get("autor") or "",
                        rem.get("imagem") or "",
                        rem.get("origem") or loc["origem"],
                        rem.get("publicado_em"),
                        rem["atualizado_em"],
                        rem.get("excluido_em"),
                        rem.get("estado") or loc["estado"],
                        rem.get("aviso") or "",
                        cat_id,
                        rem.get("confianca"),
                        int(rem.get("categoria_manual") or 0),
                        loc["id"],
                        loc["atualizado_em"],
                    ),
                )
                recebidos_links += 1

    momento = db.agora()
    db.salvar_config(f"sync:{conta_id}", momento)
    return {
        "sincronizado_em": momento,
        "categorias_enviadas": enviadas_cat,
        "categorias_recebidas": recebidas_cat,
        "links_enviados": enviados_links,
        "links_recebidos": recebidos_links,
    }


def importar_conta_remota(email: str, senha: str, cliente: ClienteD1 | None = None) -> dict[str, Any] | None:
    """Se a conta existir no D1 e a senha conferir, cria localmente e sincroniza os dados."""
    cli = cliente or cliente_padrao()
    if not cli.ativo:
        return None
    remota = cli.buscar_conta_por_email(email)
    if not remota or not db.verificar_senha(senha, str(remota.get("senha_hash") or "")):
        return None
    with db.conectar() as con:
        existente = db.buscar_conta_por_id(con, remota["id"])
        if not existente:
            conta = db.criar_conta(
                con,
                remota["email"],
                senha_hash=remota["senha_hash"],
                conta_id=remota["id"],
                token=remota["token"],
                com_categorias_padrao=False,
            )
        else:
            conta = dict(existente)
    sincronizar_conta(conta["id"], cliente=cli)
    return conta
