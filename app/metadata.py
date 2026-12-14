"""Busca título, texto e imagem de uma URL."""

import ipaddress
import re
import socket
from urllib.parse import urljoin, urlsplit

import httpx
from bs4 import BeautifulSoup

AGENTE = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0 Safari/537.36"
TAMANHO_MAX = 2_000_000
_STATUS_X = re.compile(r"^https://x\.com/[^/]+/status/(\d+)$")


class FalhaMetadados(Exception):
    """Mensagem pronta para mostrar ao usuário."""


def _exigir_endereco_publico(url: str) -> None:
    """A galeria não busca endereços da rede interna em nome de quem cola um link."""
    host = urlsplit(url).hostname or ""
    try:
        infos = socket.getaddrinfo(host, None)
    except OSError as e:
        raise FalhaMetadados("O endereço do site não foi encontrado.") from e
    for info in infos:
        if not ipaddress.ip_address(info[4][0]).is_global:
            raise FalhaMetadados("O endereço aponta para uma rede interna e não foi consultado.")


def _baixar(url: str) -> tuple[str, httpx.Response]:
    with httpx.Client(timeout=15, headers={"User-Agent": AGENTE, "Accept-Language": "pt-BR,pt;q=0.9,en;q=0.8"}) as c:
        for _ in range(6):
            _exigir_endereco_publico(url)
            try:
                with c.stream("GET", url) as r:
                    if r.is_redirect and r.headers.get("location"):
                        url = urljoin(url, r.headers["location"])
                        if urlsplit(url).scheme not in ("http", "https"):
                            raise FalhaMetadados("O site redirecionou para um endereço inválido.")
                        continue
                    corpo = b""
                    for parte in r.iter_bytes():
                        corpo += parte
                        if len(corpo) > TAMANHO_MAX:
                            break
                    r._content = corpo
                    return url, r
            except httpx.HTTPError as e:
                raise FalhaMetadados("O site não respondeu.") from e
    raise FalhaMetadados("O site redirecionou várias vezes e a página não carregou.")


def _post_do_x(id_post: str) -> dict:
    # Mesmo serviço usado pelos posts incorporados em outros sites; só lê posts públicos.
    _, r = _baixar(f"https://cdn.syndication.twimg.com/tweet-result?id={id_post}&token=a")
    try:
        d = r.json() if r.status_code == 200 else {}
    except ValueError:
        d = {}
    if not d.get("text"):
        raise FalhaMetadados("O X não liberou o conteúdo deste post. Ele pode ser privado ou ter sido apagado.")
    usuario = d.get("user") or {}
    midia = d.get("mediaDetails") or []
    imagem = (midia[0].get("media_url_https") if midia else "") or ((d.get("video") or {}).get("poster") or "")
    partes = [d["text"].strip()]
    alts = [str(m.get("ext_alt_text") or "").strip() for m in midia if m.get("ext_alt_text")]
    if alts:
        partes.append("Descrição da imagem: " + " | ".join(alts))
    citado = d.get("quoted_tweet") or {}
    if citado.get("text"):
        u_cit = citado.get("user") or {}
        autor_cit = f"@{u_cit['screen_name']}" if u_cit.get("screen_name") else (u_cit.get("name") or "")
        prefixo = f"Citando {autor_cit}: " if autor_cit else "Post citado: "
        partes.append(prefixo + str(citado["text"]).strip())
        if not imagem:
            midia_cit = citado.get("mediaDetails") or []
            imagem = (midia_cit[0].get("media_url_https") if midia_cit else "") or (
                (citado.get("video") or {}).get("poster") or ""
            )
    return {
        "titulo": "",
        "texto": "\n\n".join(p for p in partes if p),
        "autor": f"{usuario.get('name', '')} (@{usuario.get('screen_name', '')})".strip(),
        "imagem": imagem,
        "publicado_em": d.get("created_at"),
    }


def ler_html(html: str, base: str) -> dict:
    sopa = BeautifulSoup(html, "html.parser")

    def meta(*nomes: str) -> str:
        for nome in nomes:
            tag = sopa.find("meta", attrs={"property": nome}) or sopa.find("meta", attrs={"name": nome})
            if tag and (tag.get("content") or "").strip():
                return tag["content"].strip()
        return ""

    titulo = meta("og:title", "twitter:title") or (sopa.title.get_text(strip=True) if sopa.title else "")
    imagem = meta("og:image", "og:image:url", "twitter:image")
    return {
        "titulo": titulo,
        "texto": meta("og:description", "twitter:description", "description"),
        "autor": meta("author", "article:author", "og:site_name"),
        "imagem": urljoin(base, imagem) if imagem else "",
        "publicado_em": meta("article:published_time") or None,
    }


def buscar(url: str) -> dict:
    achado = _STATUS_X.match(url)
    if achado:
        return _post_do_x(achado.group(1))
    final, r = _baixar(url)
    if r.status_code >= 400:
        raise FalhaMetadados(f"O site respondeu com erro ({r.status_code}).")
    if "html" not in r.headers.get("content-type", "html"):
        return {"titulo": "", "texto": "", "autor": "", "imagem": "", "publicado_em": None}
    return ler_html(r.text, final)
