#!/usr/bin/env bash
# Inicia a galeria com as variáveis do arquivo .env.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -f .env ]; then set -a; . ./.env; set +a; fi
exec uv run uvicorn app.main:app --host "${GALERIA_HOST:-127.0.0.1}" --port "${GALERIA_PORTA:-8420}" --proxy-headers
