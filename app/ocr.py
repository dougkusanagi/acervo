"""OCR local (offline) em imagens para enriquecer posts curtos antes do Laya."""

import logging
import threading

import httpx

from . import metadata, processos

log = logging.getLogger("galeria")

LIMITE_IMAGEM_BYTES = 5_000_000
LIMITE_TEXTO_CURTO = 160

THREADS = 4  # sem limite, cada uma das três redes cria uma thread por núcleo

_trava = threading.Lock()
_motor = None


def _carregar_motor():
    global _motor
    if _motor is None:
        from rapidocr_onnxruntime import RapidOCR

        _motor = RapidOCR(intra_op_num_threads=THREADS, inter_op_num_threads=1)
    return _motor


def ler_bytes_local(conteudo: bytes) -> str:
    """Roda RapidOCR offline sobre os bytes de uma imagem, no processo atual."""
    if not conteudo:
        return ""
    with _trava:
        motor = _carregar_motor()
        resultado, _ = motor(conteudo)
    if not resultado:
        return ""
    linhas = [str(item[1]).strip() for item in resultado if len(item) >= 3 and float(item[2]) >= 0.5]
    return " ".join(x for x in linhas if x)[:1200]


_trabalhador = processos.Trabalhador("app.ocr", "ler_bytes_local")


def extrair_texto_bytes(conteudo: bytes) -> str:
    """Lê a imagem no processo do OCR, que se encerra quando fica sem uso."""
    return _trabalhador.pedir(conteudo) if conteudo else ""


def extrair_texto_imagem(url_imagem: str, ler_bytes=extrair_texto_bytes) -> str:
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
        return ler_bytes(bytes(corpo))
    except Exception:
        log.debug("OCR ignorado para %s", url, exc_info=True)
        return ""


def precisa_ocr(titulo: str, texto: str, imagem: str) -> bool:
    """Só roda OCR quando há imagem e o texto do post é curto ou vazio."""
    if not (imagem or "").strip():
        return False
    combinado = f"{titulo or ''} {texto or ''}".strip()
    return len(combinado) < LIMITE_TEXTO_CURTO
