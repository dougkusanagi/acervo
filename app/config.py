"""Configuração lida do ambiente."""

import os
from pathlib import Path
from zoneinfo import ZoneInfo

RAIZ = Path(__file__).resolve().parent.parent


def banco() -> Path:
    return Path(os.environ.get("GALERIA_BANCO", RAIZ / "data" / "galeria.db"))


def senha() -> str:
    return os.environ.get("GALERIA_SENHA", "")


def limite_revisao() -> float:
    """Abaixo desta confiança, o link aparece em "A revisar"."""
    return float(os.environ.get("GALERIA_LIMITE_REVISAO", "0.85"))


def modelo() -> str:
    return os.environ.get("GALERIA_MODELO", "convaiinnovations/laya-multilingual")


def fundo_ativo() -> bool:
    return os.environ.get("GALERIA_SEM_FUNDO", "") != "1"


def cookie_seguro() -> bool:
    return os.environ.get("GALERIA_HTTPS", "") == "1"


def email_padrao() -> str:
    return os.environ.get("GALERIA_EMAIL", "local@acervo.local").strip().lower()


def cloudflare_account_id() -> str:
    return os.environ.get("CLOUDFLARE_ACCOUNT_ID", "").strip()


def cloudflare_d1_database_id() -> str:
    return os.environ.get("CLOUDFLARE_D1_DATABASE_ID", "").strip()


def cloudflare_api_token() -> str:
    return os.environ.get("CLOUDFLARE_API_TOKEN", "").strip()


def d1_ativo() -> bool:
    return bool(cloudflare_account_id() and cloudflare_d1_database_id() and cloudflare_api_token())


FUSO = ZoneInfo(os.environ.get("GALERIA_FUSO", "America/Sao_Paulo"))
MAX_CATEGORIAS = 20  # limite do modelo: as opções dividem 256 tokens
POR_PAGINA = 48
