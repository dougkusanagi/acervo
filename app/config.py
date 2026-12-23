"""Configuração lida do ambiente."""

import os
from pathlib import Path
from zoneinfo import ZoneInfo

RAIZ = Path(__file__).resolve().parent.parent
MODELO_PADRAO = "convaiinnovations/laya-multilingual"
REVISAO_MODELO = "d271d5625fc09acfb6e28398584275fdbec9134f"


def banco() -> Path:
    return Path(os.environ.get("GALERIA_BANCO", RAIZ / "data" / "galeria.db"))


def senha() -> str:
    return os.environ.get("GALERIA_SENHA", "")


def limite_revisao() -> float:
    """Abaixo desta confiança, o link aparece em "A revisar"."""
    return float(os.environ.get("GALERIA_LIMITE_REVISAO", "0.85"))


def modelo() -> str:
    return os.environ.get("GALERIA_MODELO", MODELO_PADRAO)


def modelo_revisao() -> str | None:
    """Versão do modelo no Hugging Face. Só o modelo padrão tem versão fixada."""
    fixada = REVISAO_MODELO if modelo() == MODELO_PADRAO else ""
    return os.environ.get("GALERIA_MODELO_REVISAO", "").strip() or fixada or None


def descarga_segundos() -> float:
    """Tempo sem uso até descarregar um modelo da memória. Zero mantém carregado."""
    try:
        minutos = float(os.environ.get("GALERIA_DESCARGA_MINUTOS", "").strip() or 5)
    except ValueError:
        minutos = 5
    return minutos * 60 if 0 <= minutos <= 7 * 24 * 60 else 300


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
