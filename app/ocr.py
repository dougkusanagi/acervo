"""OCR local (offline) em imagens para enriquecer posts curtos antes do Laya."""

import logging
import threading

import httpx

from . import metadata

log = logging.getLogger("galeria")

LIMITE_IMAGEM_BYTES = 5_000_000
LIMITE_TEXTO_CURTO = 160

_trava = threading.Lock()
_motor = None


def _carregar_motor():
    global _motor
    if _motor is None:
        from rapidocr_onnxruntime import RapidOCR

        _motor = RapidOCR()
    return _motor


def extrair_texto_bytes(conteudo: bytes) -> str:
    """Roda RapidOCR offline sobre os bytes de uma imagem."""
    if not conteudo:
        return ""
    with _trava:
        motor = _carregar_motor()
        resultado, _ = motor(conteudo)
    if not resultado:
        return ""
    linhas = [str(item[1]).strip() for item in resultado if len(item) >= 3 and float(item[2]) >= 0.5]
    return " ".join(x for x in linhas if x)[:1200]


def extrair_texto_imagem(url_imagem: str) -> str:
    """Baixa uma imagem pública e extrai o texto contido nela via OCR local."""
    url = (url_imagem or "").strip()
    if not url.startswith(("http://", "https://")):
        return ""
    try:
        metadata._exigir_endereco_publico(url)
        with (
            httpx.Client(timeout=10, follow_redirects=True, headers={"User-Agent": metadata.AGENTE}) as c,
            c.stream("GET", url) as r,
        ):
            if r.status_code >= 400:
                return ""
            ct = r.headers.get("content-type", "")
            if ct and "image" not in ct.lower():
                return ""
            corpo = bytearray()
            for parte in r.iter_bytes():
                corpo.extend(parte)
                if len(corpo) > LIMITE_IMAGEM_BYTES:
                    return ""
        return extrair_texto_bytes(bytes(corpo))
    except Exception:
        log.debug("OCR ignorado para %s", url, exc_info=True)
        return ""


def precisa_ocr(titulo: str, texto: str, imagem: str) -> bool:
    """Só roda OCR quando há imagem e o texto do post é curto ou vazio."""
    if not (imagem or "").strip():
        return False
    combinado = f"{titulo or ''} {texto or ''}".strip()
    return len(combinado) < LIMITE_TEXTO_CURTO
