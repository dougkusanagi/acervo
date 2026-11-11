#!/usr/bin/env bash
# Inicia a galeria com as variáveis do arquivo .env.
set -euo pipefail
cd "$(dirname "$0")/.."
[ -f .env ] || { echo "Crie o arquivo .env a partir de .env.example e defina GALERIA_SENHA."; exit 1; }
set -a; . ./.env; set +a
exec uv run uvicorn app.main:app --host "${GALERIA_HOST:-127.0.0.1}" --port "${GALERIA_PORTA:-8420}" --proxy-headers
