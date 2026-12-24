# 0004 — Contas multi-usuário e sincronização com Cloudflare D1

- **Status:** Aceito; o acesso direto ao D1 (decisão 2) foi substituído por 0006
- **Data:** 2026-12-01

## Contexto

O Acervo nasceu como servidor local para uma única pessoa, com senha única em `.env` e dados exclusivos no SQLite local. Para usar o Acervo em múltiplos dispositivos ou com múltiplas contas independentes mantendo o modelo Laya rodando localmente, é necessário isolar dados por conta e sincronizá-los em um banco na nuvem.

## Decisão

1. **Contas no SQLite local (`contas`)**: cada conta possui `id` (UUID), `email` único, `senha_hash` (PBKDF2-HMAC-SHA256) e `token` próprio para a extensão. `categorias` e `links` passam a ter `conta_id`, `atualizado_em` e soft-delete (`excluido_em`), com `uid` (UUID) em `categorias` para evitar conflito de IDs inteiros entre dispositivos. Bancos antigos são migrados automaticamente em `db.iniciar()`.
2. **Sincronização direta via API REST do Cloudflare D1 (`app/d1.py`)**: o servidor Python consulta o endpoint oficial `/client/v4/accounts/{account_id}/d1/database/{database_id}/query` usando `httpx`, sem exigir um Cloudflare Worker intermediário.
3. **Estratégia last-write-wins por `atualizado_em`**: a sincronização é bidirecional (push + pull) por conta. Ao fazer login em um novo dispositivo com um e-mail que ainda não existe localmente, o servidor consulta o D1, valida o hash da senha, cria a conta localmente e baixa categorias e links.

## Alternativas consideradas

- **Cloudflare Worker dedicado com binding D1**: descartado para evitar manter um segundo runtime/deploy além do servidor Python.
- **Substituir o SQLite local pelo D1 como banco único**: descartado para manter baixa latência local, funcionamento offline e compatibilidade com a fila do modelo Laya.

## Consequências

- A sincronização depende de `CLOUDFLARE_ACCOUNT_ID`, `CLOUDFLARE_D1_DATABASE_ID` e `CLOUDFLARE_API_TOKEN` no `.env`.
- Sem essas variáveis, o Acervo continua funcionando normalmente 100% local com suporte a múltiplas contas.
- Mudanças simultâneas no mesmo link em dois dispositivos diferentes resolvem pelo timestamp `atualizado_em` mais recente.
