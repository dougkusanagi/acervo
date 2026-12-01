-- Esquema Cloudflare D1 para sincronização de contas do Acervo.
-- Aplicar via: bunx wrangler d1 execute acervo-sync --remote --file=db/d1_schema.sql

CREATE TABLE IF NOT EXISTS contas (
    id TEXT PRIMARY KEY,
    email TEXT NOT NULL UNIQUE COLLATE NOCASE,
    senha_hash TEXT NOT NULL,
    token TEXT NOT NULL UNIQUE,
    criado_em TEXT NOT NULL,
    atualizado_em TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS categorias (
    uid TEXT PRIMARY KEY,
    conta_id TEXT NOT NULL REFERENCES contas(id) ON DELETE CASCADE,
    nome TEXT NOT NULL COLLATE NOCASE,
    descricao TEXT NOT NULL DEFAULT '',
    atualizado_em TEXT NOT NULL,
    excluido_em TEXT
);
CREATE INDEX IF NOT EXISTS d1_categorias_conta ON categorias(conta_id);

CREATE TABLE IF NOT EXISTS links (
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
);
CREATE INDEX IF NOT EXISTS d1_links_conta_atualizado ON links(conta_id, atualizado_em);
