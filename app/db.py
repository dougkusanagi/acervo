"""Banco SQLite: esquema, contas multi-usuário e consultas."""

import hashlib
import hmac
import secrets
import sqlite3
import uuid
from datetime import UTC, datetime, timedelta
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit

from . import config

ESQUEMA = """
CREATE TABLE IF NOT EXISTS contas (
    id TEXT PRIMARY KEY,
    email TEXT NOT NULL UNIQUE COLLATE NOCASE,
    senha_hash TEXT NOT NULL,
    token TEXT NOT NULL UNIQUE,
    criado_em TEXT NOT NULL,
    atualizado_em TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS categorias (
    id INTEGER PRIMARY KEY,
    conta_id TEXT NOT NULL REFERENCES contas(id) ON DELETE CASCADE,
    uid TEXT NOT NULL,
    nome TEXT NOT NULL COLLATE NOCASE,
    descricao TEXT NOT NULL DEFAULT '',
    atualizado_em TEXT NOT NULL,
    excluido_em TEXT,
    UNIQUE(conta_id, uid)
);
CREATE UNIQUE INDEX IF NOT EXISTS categorias_conta_nome_ativas
    ON categorias(conta_id, nome) WHERE excluido_em IS NULL;
CREATE INDEX IF NOT EXISTS categorias_conta ON categorias(conta_id);
CREATE TABLE IF NOT EXISTS links (
    id INTEGER PRIMARY KEY,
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
    -- novo: falta buscar metadados; classificar: falta categorizar; pronto
    estado TEXT NOT NULL DEFAULT 'novo',
    aviso TEXT NOT NULL DEFAULT '',
    categoria_id INTEGER REFERENCES categorias(id) ON DELETE SET NULL,
    confianca REAL,
    categoria_manual INTEGER NOT NULL DEFAULT 0,
    UNIQUE(conta_id, url)
);
CREATE TABLE IF NOT EXISTS busca_ocr (
    link_id INTEGER PRIMARY KEY REFERENCES links(id) ON DELETE CASCADE,
    imagem TEXT NOT NULL, texto TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS busca_vetores (
    link_id INTEGER PRIMARY KEY REFERENCES links(id) ON DELETE CASCADE,
    chave BLOB NOT NULL, vetor BLOB NOT NULL
);
CREATE INDEX IF NOT EXISTS links_conta ON links(conta_id);
CREATE INDEX IF NOT EXISTS links_estado ON links(estado);
CREATE INDEX IF NOT EXISTS links_categoria ON links(categoria_id);
CREATE TABLE IF NOT EXISTS config (chave TEXT PRIMARY KEY, valor TEXT NOT NULL);
"""

CATEGORIAS_PADRAO = [
    ("Inteligência artificial", "modelos de linguagem, LLMs, agentes, prompts, aprendizado de máquina"),
    ("Programação", "código, bibliotecas, frameworks, ferramentas de desenvolvimento, servidores"),
    ("Design", "interface, tipografia, UI, UX, inspiração visual"),
    ("Negócios", "startups, marketing, vendas, finanças, carreira, economia"),
    ("Ciência", "pesquisa científica, saúde, espaço, física, biologia"),
    ("Humor", "memes, piadas, situações engraçadas, animais de estimação"),
    ("Notícias", "política, governo, acontecimentos do mundo"),
    ("Outros", "assunto que não combina com nenhuma outra categoria"),
]

ORIGENS = {
    "x_salvos": "Salvos do X",
    "extensao": "Extensão",
    "manual": "Colado na galeria",
    "compartilhado": "Compartilhado",
}

# Parâmetros de rastreamento removidos antes de guardar a URL.
_RASTREIO = ("utm_", "fbclid", "gclid", "igshid", "mc_cid", "mc_eid", "ref_src", "ref_url")
_PBKDF2_ITERACOES = 200_000


def agora(menos_segundos: int = 0) -> str:
    return (datetime.now(UTC) - timedelta(seconds=menos_segundos)).isoformat(timespec="seconds")


def novo_uid() -> str:
    return str(uuid.uuid4())


def normalizar_email(email: str) -> str:
    return (email or "").strip().lower()


def hash_senha(senha: str) -> str:
    salt = secrets.token_hex(16)
    derivada = hashlib.pbkdf2_hmac("sha256", senha.encode("utf-8"), salt.encode("ascii"), _PBKDF2_ITERACOES).hex()
    return f"pbkdf2_sha256${_PBKDF2_ITERACOES}${salt}${derivada}"


def verificar_senha(senha: str, armazenado: str) -> bool:
    try:
        alg, iteracoes, salt, esperado = armazenado.split("$", 3)
        if alg != "pbkdf2_sha256":
            return False
        atual = hashlib.pbkdf2_hmac("sha256", senha.encode("utf-8"), salt.encode("ascii"), int(iteracoes)).hex()
        return hmac.compare_digest(atual, esperado)
    except (ValueError, TypeError):
        return False


class Conexao(sqlite3.Connection):
    """Ao fim do `with`, confirma ou desfaz a transação e fecha: o sqlite3 sozinho deixa aberta."""

    def __exit__(self, *erro):
        try:
            return super().__exit__(*erro)
        finally:
            self.close()


def conectar() -> sqlite3.Connection:
    caminho = config.banco()
    caminho.parent.mkdir(parents=True, exist_ok=True)
    con = sqlite3.connect(caminho, timeout=30, factory=Conexao)
    con.row_factory = sqlite3.Row
    con.execute("PRAGMA foreign_keys = ON")
    con.execute("PRAGMA journal_mode = WAL")
    return con


def _colunas(con: sqlite3.Connection, tabela: str) -> set[str]:
    return {row["name"] for row in con.execute(f"PRAGMA table_info({tabela})").fetchall()}


def _migrar_legado(con: sqlite3.Connection) -> None:
    """Migra bancos antigos (sem tabela contas / sem conta_id) preservando os dados existentes."""
    tabelas = {row["name"] for row in con.execute("SELECT name FROM sqlite_master WHERE type='table'").fetchall()}
    if "categorias" not in tabelas or "conta_id" in _colunas(con, "categorias"):
        return

    agora_iso = agora()
    con.execute("PRAGMA foreign_keys = OFF")
    con.executescript(
        """
        CREATE TABLE IF NOT EXISTS contas (
            id TEXT PRIMARY KEY,
            email TEXT NOT NULL UNIQUE COLLATE NOCASE,
            senha_hash TEXT NOT NULL,
            token TEXT NOT NULL UNIQUE,
            criado_em TEXT NOT NULL,
            atualizado_em TEXT NOT NULL
        );
        """
    )
    token_row = (
        con.execute("SELECT valor FROM config WHERE chave = 'token'").fetchone() if "config" in tabelas else None
    )
    token_atual = token_row["valor"] if token_row else secrets.token_urlsafe(32)
    conta_id = novo_uid()
    senha_base = config.senha() or secrets.token_urlsafe(24)
    con.execute(
        "INSERT INTO contas (id, email, senha_hash, token, criado_em, atualizado_em) VALUES (?, ?, ?, ?, ?, ?)",
        (conta_id, config.email_padrao(), hash_senha(senha_base), token_atual, agora_iso, agora_iso),
    )

    con.execute("ALTER TABLE categorias RENAME TO categorias_legado")
    con.execute("ALTER TABLE links RENAME TO links_legado")
    con.executescript(ESQUEMA)

    for cat in con.execute("SELECT id, nome, descricao FROM categorias_legado").fetchall():
        con.execute(
            "INSERT INTO categorias (id, conta_id, uid, nome, descricao, atualizado_em, excluido_em)"
            " VALUES (?, ?, ?, ?, ?, ?, NULL)",
            (cat["id"], conta_id, novo_uid(), cat["nome"], cat["descricao"], agora_iso),
        )
    for link in con.execute("SELECT * FROM links_legado").fetchall():
        con.execute(
            "INSERT INTO links (id, conta_id, url, dominio, titulo, texto, autor, imagem, origem, publicado_em,"
            " criado_em, atualizado_em, excluido_em, estado, aviso, categoria_id, confianca, categoria_manual)"
            " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            (
                link["id"],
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
                link["excluido_em"] or link["criado_em"] or agora_iso,
                link["excluido_em"],
                link["estado"],
                link["aviso"],
                link["categoria_id"],
                link["confianca"],
                link["categoria_manual"],
            ),
        )
    con.execute("DROP TABLE links_legado")
    con.execute("DROP TABLE categorias_legado")
    con.execute("PRAGMA foreign_keys = ON")


def criar_categorias_padrao(con: sqlite3.Connection, conta_id: str) -> None:
    agora_iso = agora()
    con.executemany(
        "INSERT INTO categorias (conta_id, uid, nome, descricao, atualizado_em, excluido_em)"
        " VALUES (?, ?, ?, ?, ?, NULL)",
        [(conta_id, novo_uid(), nome, desc, agora_iso) for nome, desc in CATEGORIAS_PADRAO],
    )


def criar_conta(
    con: sqlite3.Connection,
    email: str,
    senha: str | None = None,
    *,
    senha_hash: str | None = None,
    conta_id: str | None = None,
    token: str | None = None,
    com_categorias_padrao: bool = True,
) -> dict:
    email_norm = normalizar_email(email)
    agora_iso = agora()
    cid = conta_id or novo_uid()
    tok = token or secrets.token_urlsafe(32)
    shash = senha_hash or hash_senha(senha or "")
    con.execute(
        "INSERT INTO contas (id, email, senha_hash, token, criado_em, atualizado_em) VALUES (?, ?, ?, ?, ?, ?)",
        (cid, email_norm, shash, tok, agora_iso, agora_iso),
    )
    if com_categorias_padrao:
        criar_categorias_padrao(con, cid)
    return dict(con.execute("SELECT * FROM contas WHERE id = ?", (cid,)).fetchone())


def buscar_conta_por_id(con: sqlite3.Connection, conta_id: str):
    return con.execute("SELECT * FROM contas WHERE id = ?", (conta_id,)).fetchone()


def buscar_conta_por_email(con: sqlite3.Connection, email: str):
    return con.execute("SELECT * FROM contas WHERE email = ?", (normalizar_email(email),)).fetchone()


def buscar_conta_por_token(con: sqlite3.Connection, token: str):
    if not token:
        return None
    return con.execute("SELECT * FROM contas WHERE token = ?", (token,)).fetchone()


def garantir_conta_padrao(con: sqlite3.Connection) -> dict | None:
    """Garante uma conta inicial quando GALERIA_SENHA está definida e não há contas ainda."""
    existente = con.execute("SELECT * FROM contas ORDER BY criado_em LIMIT 1").fetchone()
    if existente:
        return dict(existente)
    if not config.senha():
        return None
    return criar_conta(con, config.email_padrao(), config.senha())


def iniciar() -> None:
    with conectar() as con:
        _migrar_legado(con)
        con.executescript(ESQUEMA)
        for chave in ("token", "segredo_sessao"):
            con.execute("INSERT OR IGNORE INTO config (chave, valor) VALUES (?, ?)", (chave, secrets.token_urlsafe(32)))
        garantir_conta_padrao(con)


def ler_config(chave: str, padrao: str = "") -> str:
    with conectar() as con:
        row = con.execute("SELECT valor FROM config WHERE chave = ?", (chave,)).fetchone()
        return row["valor"] if row else padrao


def salvar_config(chave: str, valor: str) -> None:
    with conectar() as con:
        con.execute("INSERT OR REPLACE INTO config (chave, valor) VALUES (?, ?)", (chave, valor))


def novo_token(conta_id: str | None = None) -> str:
    token = secrets.token_urlsafe(32)
    with conectar() as con:
        if conta_id:
            con.execute("UPDATE contas SET token = ?, atualizado_em = ? WHERE id = ?", (token, agora(), conta_id))
        else:
            con.execute("UPDATE config SET valor = ? WHERE chave = 'token'", (token,))
    return token


def normalizar_url(bruta: str) -> str | None:
    """Devolve a URL canônica, ou None se não for http(s) válida."""
    bruta = (bruta or "").strip()
    if not bruta:
        return None
    if "://" not in bruta:
        bruta = "https://" + bruta
    try:
        p = urlsplit(bruta)
    except ValueError:
        return None
    host = (p.hostname or "").lower()
    if p.scheme not in ("http", "https") or "." not in host or " " in bruta:
        return None
    if host in ("twitter.com", "www.twitter.com", "mobile.twitter.com", "www.x.com", "mobile.x.com"):
        host = "x.com"
    query = [(k, v) for k, v in parse_qsl(p.query, keep_blank_values=True) if not k.lower().startswith(_RASTREIO)]
    caminho = p.path or "/"
    if host == "x.com" and "/status/" in caminho:
        # Um post tem uma só URL: sem parâmetros de compartilhamento nem sufixos (/photo/1).
        partes = caminho.split("/")
        i = partes.index("status")
        if len(partes) > i + 1 and partes[i + 1].isdigit():
            caminho, query = "/".join(partes[: i + 2]), []
    porta = f":{p.port}" if p.port else ""
    return urlunsplit((p.scheme, host + porta, caminho, urlencode(query), ""))


def dominio(url: str) -> str:
    host = urlsplit(url).hostname or ""
    return host.removeprefix("www.")


def salvar_link(
    con: sqlite3.Connection, dados: dict, origem: str, restaurar: bool, conta_id: str
) -> tuple[int | None, str]:
    """Insere um link para `conta_id`. Devolve (id, resultado): criado, existente, atualizado, restaurado, ignorado ou invalido.

    `restaurar` traz de volta um link excluído (pedido direto do usuário). A importação
    em lote não restaura: quem excluiu um item salvo não quer vê-lo de novo.
    """
    url = normalizar_url(dados.get("url", ""))
    if not url:
        return None, "invalido"
    atual = con.execute("SELECT id, excluido_em FROM links WHERE conta_id = ? AND url = ?", (conta_id, url)).fetchone()
    if atual:
        if origem == "extensao" and restaurar and dados.get("confirmado") is True and "categoria_id" in dados:
            valor = dados["categoria_id"]
            nova = None
            if valor not in ("", None):
                escolha = str(valor)
                if (
                    not escolha.isascii()
                    or not escolha.isdigit()
                    or len(escolha) > 18
                    or not con.execute(
                        "SELECT 1 FROM categorias WHERE id = ? AND conta_id = ? AND excluido_em IS NULL",
                        (int(escolha), conta_id),
                    ).fetchone()
                ):
                    return atual["id"], "invalido"
                nova = int(escolha)
            con.execute(
                "UPDATE links SET categoria_id = ?, categoria_manual = 1, confianca = NULL, estado = 'pronto',"
                " atualizado_em = ? WHERE id = ? AND conta_id = ?",
                (nova, agora(), atual["id"], conta_id),
            )
            if not atual["excluido_em"]:
                return atual["id"], "atualizado"
        if not atual["excluido_em"]:
            return atual["id"], "existente"
        if not restaurar:
            return atual["id"], "ignorado"
        con.execute("UPDATE links SET excluido_em = NULL, atualizado_em = ? WHERE id = ?", (agora(), atual["id"]))
        return atual["id"], "restaurado"

    def campo(nome: str, limite: int) -> str:
        return str(dados.get(nome) or "").strip()[:limite]

    titulo, texto = campo("titulo", 300), campo("texto", 8000)
    imagem = campo("imagem", 2000)
    if not imagem.startswith(("http://", "https://")):
        imagem = ""
    # Quem já manda o conteúdo (extensão) dispensa a busca de metadados.
    estado = "classificar" if (titulo or texto) else "novo"
    categoria_id, confianca, manual = None, None, 0
    if "categoria_id" in dados:
        # Categoria já escolhida na prévia: o link entra pronto.
        estado = "pronto"
        escolhida = str(dados["categoria_id"] or "")
        if (
            escolhida.isdigit()
            and con.execute(
                "SELECT 1 FROM categorias WHERE id = ? AND conta_id = ? AND excluido_em IS NULL",
                (int(escolhida), conta_id),
            ).fetchone()
        ):
            categoria_id = int(escolhida)
        manual = 1 if dados.get("confirmado") else 0
        try:
            confianca = None if manual or categoria_id is None else min(1.0, max(0.0, float(dados.get("confianca"))))
        except (TypeError, ValueError):
            confianca = None
    criado_em = agora(_ordem(dados))
    atualizado_em = agora()
    cur = con.execute(
        "INSERT INTO links (conta_id, url, dominio, titulo, texto, autor, imagem, origem, publicado_em, criado_em,"
        " atualizado_em, estado, aviso, categoria_id, confianca, categoria_manual)"
        " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        (
            conta_id,
            url,
            dominio(url),
            titulo,
            texto,
            campo("autor", 200),
            imagem,
            origem,
            campo("publicado_em", 40) or None,
            criado_em,
            atualizado_em,
            estado,
            campo("aviso", 300),
            categoria_id,
            confianca,
            manual,
        ),
    )
    return cur.lastrowid, "criado"


def _ordem(dados: dict) -> int:
    """Posição do item numa importação: mantém na galeria a ordem da lista de origem."""
    try:
        return max(0, min(int(dados.get("ordem") or 0), 10_000_000))
    except (TypeError, ValueError):
        return 0


def filtro_sql(conta_id: str, q: str, categoria: str, revisar: bool) -> tuple[str, list]:
    onde, args = ["l.conta_id = ?", "l.excluido_em IS NULL"], [conta_id]
    if q:
        onde.append("(l.titulo LIKE ? OR l.texto LIKE ? OR l.autor LIKE ? OR l.url LIKE ?)")
        args += [f"%{q}%"] * 4
    if categoria == "sem":
        onde.append("l.categoria_id IS NULL AND l.estado = 'pronto'")
    elif categoria.isdigit():
        onde.append("l.categoria_id = ?")
        args.append(int(categoria))
    if revisar:
        onde.append("l.estado = 'pronto' AND l.categoria_manual = 0 AND (l.confianca IS NULL OR l.confianca < ?)")
        args.append(config.limite_revisao())
    return " AND ".join(onde), args


def pendentes(con: sqlite3.Connection, conta_id: str) -> int:
    return con.execute(
        "SELECT COUNT(*) FROM links WHERE conta_id = ? AND estado != 'pronto' AND excluido_em IS NULL", (conta_id,)
    ).fetchone()[0]
