"""Banco SQLite: esquema e consultas."""

import secrets
import sqlite3
from datetime import UTC, datetime, timedelta
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit

from . import config

ESQUEMA = """
CREATE TABLE IF NOT EXISTS categorias (
    id INTEGER PRIMARY KEY,
    nome TEXT NOT NULL UNIQUE COLLATE NOCASE,
    descricao TEXT NOT NULL DEFAULT ''
);
CREATE TABLE IF NOT EXISTS links (
    id INTEGER PRIMARY KEY,
    url TEXT NOT NULL UNIQUE,
    dominio TEXT NOT NULL,
    titulo TEXT NOT NULL DEFAULT '',
    texto TEXT NOT NULL DEFAULT '',
    autor TEXT NOT NULL DEFAULT '',
    imagem TEXT NOT NULL DEFAULT '',
    origem TEXT NOT NULL,
    publicado_em TEXT,
    criado_em TEXT NOT NULL,
    excluido_em TEXT,
    -- novo: falta buscar metadados; classificar: falta categorizar; pronto
    estado TEXT NOT NULL DEFAULT 'novo',
    aviso TEXT NOT NULL DEFAULT '',
    categoria_id INTEGER REFERENCES categorias(id) ON DELETE SET NULL,
    confianca REAL,
    categoria_manual INTEGER NOT NULL DEFAULT 0
);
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


def agora(menos_segundos: int = 0) -> str:
    return (datetime.now(UTC) - timedelta(seconds=menos_segundos)).isoformat(timespec="seconds")


def conectar() -> sqlite3.Connection:
    caminho = config.banco()
    caminho.parent.mkdir(parents=True, exist_ok=True)
    con = sqlite3.connect(caminho, timeout=30)
    con.row_factory = sqlite3.Row
    con.execute("PRAGMA foreign_keys = ON")
    con.execute("PRAGMA journal_mode = WAL")
    return con


def iniciar() -> None:
    with conectar() as con:
        con.executescript(ESQUEMA)
        if not con.execute("SELECT 1 FROM categorias LIMIT 1").fetchone():
            con.executemany("INSERT INTO categorias (nome, descricao) VALUES (?, ?)", CATEGORIAS_PADRAO)
        for chave in ("token", "segredo_sessao"):
            con.execute("INSERT OR IGNORE INTO config (chave, valor) VALUES (?, ?)", (chave, secrets.token_urlsafe(32)))


def ler_config(chave: str) -> str:
    with conectar() as con:
        return con.execute("SELECT valor FROM config WHERE chave = ?", (chave,)).fetchone()["valor"]


def novo_token() -> str:
    token = secrets.token_urlsafe(32)
    with conectar() as con:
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


def salvar_link(con: sqlite3.Connection, dados: dict, origem: str, restaurar: bool) -> tuple[int | None, str]:
    """Insere um link. Devolve (id, resultado): criado, existente, restaurado, ignorado ou invalido.

    `restaurar` traz de volta um link excluído (pedido direto do usuário). A importação
    em lote não restaura: quem excluiu um item salvo não quer vê-lo de novo.
    """
    url = normalizar_url(dados.get("url", ""))
    if not url:
        return None, "invalido"
    atual = con.execute("SELECT id, excluido_em FROM links WHERE url = ?", (url,)).fetchone()
    if atual:
        if not atual["excluido_em"]:
            return atual["id"], "existente"
        if not restaurar:
            return atual["id"], "ignorado"
        con.execute("UPDATE links SET excluido_em = NULL WHERE id = ?", (atual["id"],))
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
        if escolhida.isdigit() and con.execute("SELECT 1 FROM categorias WHERE id = ?", (int(escolhida),)).fetchone():
            categoria_id = int(escolhida)
        manual = 1 if dados.get("confirmado") else 0
        try:
            confianca = None if manual or categoria_id is None else min(1.0, max(0.0, float(dados.get("confianca"))))
        except (TypeError, ValueError):
            confianca = None
    cur = con.execute(
        "INSERT INTO links (url, dominio, titulo, texto, autor, imagem, origem, publicado_em, criado_em, estado,"
        " aviso, categoria_id, confianca, categoria_manual) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        (
            url,
            dominio(url),
            titulo,
            texto,
            campo("autor", 200),
            imagem,
            origem,
            campo("publicado_em", 40) or None,
            agora(_ordem(dados)),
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


def filtro_sql(q: str, categoria: str, revisar: bool) -> tuple[str, list]:
    onde, args = ["l.excluido_em IS NULL"], []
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


def pendentes(con: sqlite3.Connection) -> int:
    return con.execute("SELECT COUNT(*) FROM links WHERE estado != 'pronto' AND excluido_em IS NULL").fetchone()[0]
