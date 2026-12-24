-- Uma sessão por aparelho. Guarda só o SHA-256 do código, que tem 256 bits aleatórios.
CREATE TABLE sessoes (
    codigo_hash TEXT PRIMARY KEY,
    conta_id TEXT NOT NULL REFERENCES contas(id) ON DELETE CASCADE,
    aparelho TEXT NOT NULL DEFAULT '',
    criada_em INTEGER NOT NULL,
    usada_em INTEGER NOT NULL
);
CREATE INDEX sessoes_conta ON sessoes(conta_id);

-- Tentativas de login por endereço e por conta, em janelas de 15 minutos.
CREATE TABLE tentativas (
    chave TEXT PRIMARY KEY,
    inicio INTEGER NOT NULL,
    total INTEGER NOT NULL
);
