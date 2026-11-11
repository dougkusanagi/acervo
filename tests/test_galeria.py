import pytest

from app import db, main, metadata
from app.classificador import Fundo


def links(onde="1=1"):
    with db.conectar() as con:
        return con.execute(f"SELECT * FROM links WHERE {onde} ORDER BY id").fetchall()


# ---------- acesso ----------


@pytest.mark.parametrize("caminho", ["/", "/categorias", "/conexoes", "/status", "/compartilhar?url=https://a.com"])
def test_paginas_exigem_login(anonimo, caminho):
    r = anonimo.get(caminho)
    assert r.status_code == 303 and r.headers["location"].startswith("/entrar")


@pytest.mark.parametrize("caminho", ["/links", "/categorias", "/links/1/excluir", "/conexoes/token"])
def test_acoes_exigem_login(anonimo, caminho):
    assert anonimo.post(caminho, data={"url": "https://a.com", "nome": "X"}).status_code == 401
    assert links() == []


def test_nao_existe_cadastro_publico(anonimo):
    for caminho in ("/register", "/cadastro", "/signup"):
        assert anonimo.get(caminho).status_code == 404
        assert anonimo.post(caminho, data={"senha": "x"}).status_code in (404, 405)


def test_senha_errada_e_bloqueio(anonimo):
    for _ in range(main.TENTATIVAS_MAX):
        r = anonimo.post("/entrar", data={"senha": "errada"})
        assert r.status_code == 401 and "Senha incorreta" in r.text
    r = anonimo.post("/entrar", data={"senha": "senha-de-teste"})
    assert r.status_code == 401 and "Muitas tentativas" in r.text


def test_login_nao_redireciona_para_fora(anonimo):
    r = anonimo.post("/entrar", data={"senha": "senha-de-teste", "voltar": "//evil.example"})
    assert r.headers["location"] == "/"


def test_api_exige_token(anonimo, cliente):
    assert anonimo.post("/api/links", json={"itens": [{"url": "https://a.com"}]}).status_code == 401
    r = anonimo.post("/api/links", json={"itens": []}, headers={"Authorization": "Bearer errado"})
    assert r.status_code == 401 and "Token inválido" in r.json()["erro"]
    assert links() == []


def test_api_responde_cors_para_a_extensao(anonimo, api):
    r = anonimo.options("/api/links")
    assert r.status_code == 204 and r.headers["access-control-allow-origin"] == "*"
    assert "Authorization" in r.headers["access-control-allow-headers"]
    assert anonimo.get("/api/ping", headers=api).headers["access-control-allow-origin"] == "*"
    assert anonimo.get("/api/ping").headers["access-control-allow-origin"] == "*"  # erro também é legível


# ---------- URLs ----------


@pytest.mark.parametrize(
    "entrada,esperado",
    [
        ("https://twitter.com/jack/status/20?s=46&t=abc", "https://x.com/jack/status/20"),
        ("https://x.com/jack/status/20/photo/1", "https://x.com/jack/status/20"),
        ("mobile.twitter.com/jack/status/20", "https://x.com/jack/status/20"),
        ("https://Exemplo.com/a?utm_source=x&id=7#topo", "https://exemplo.com/a?id=7"),
        ("exemplo.com", "https://exemplo.com/"),
        ("javascript:alert(1)", None),
        ("ftp://exemplo.com/a", None),
        ("texto solto", None),
        ("", None),
    ],
)
def test_normalizar_url(entrada, esperado):
    assert db.normalizar_url(entrada) == esperado


# ---------- links ----------


def test_colar_link_salva_uma_vez(cliente):
    cliente.post("/links", data={"url": "https://exemplo.com/artigo?utm_source=x"})
    cliente.post("/links", data={"url": "https://exemplo.com/artigo"})
    salvos = links()
    assert len(salvos) == 1 and salvos[0]["estado"] == "novo" and salvos[0]["origem"] == "manual"
    assert "já está na galeria" in cliente.get("/").text


def test_link_invalido_mostra_erro(cliente):
    cliente.post("/links", data={"url": ""})
    assert "não parece um link" in cliente.get("/").text
    assert links() == []


def test_importacao_em_lote(anonimo, api):
    itens = [
        {
            "url": "https://x.com/a/status/1",
            "texto": "primeiro",
            "autor": "A (@a)",
            "ordem": 0,
            "imagem": "https://pbs.twimg.com/media/x.jpg",
        },
        {"url": "https://x.com/b/status/2", "texto": "segundo", "ordem": 1, "imagem": "javascript:alert(1)"},
        {"url": "nada"},
    ]
    r = anonimo.post("/api/links", json={"itens": itens, "origem": "x_salvos"}, headers=api)
    assert r.json() == {"criado": 2, "existente": 0, "restaurado": 0, "ignorado": 0, "invalido": 1}
    a, b = links()
    assert a["estado"] == "classificar" and a["origem"] == "x_salvos" and a["criado_em"] > b["criado_em"]
    assert b["imagem"] == ""
    r = anonimo.post("/api/links", json={"itens": itens[:2], "origem": "x_salvos"}, headers=api)
    assert r.json()["existente"] == 2 and len(links()) == 2


def test_excluido_nao_volta_na_importacao_mas_volta_a_pedido(cliente, api):
    item = {"url": "https://x.com/a/status/1", "texto": "postagem-unica"}
    cliente.post("/api/links", json={"itens": [item], "origem": "x_salvos"}, headers=api)
    link_id = links()[0]["id"]
    cliente.post(f"/links/{link_id}/excluir")
    assert "postagem-unica" not in cliente.get("/").text
    r = cliente.post("/api/links", json={"itens": [item], "origem": "x_salvos"}, headers=api)
    assert r.json()["ignorado"] == 1 and links()[0]["excluido_em"]
    cliente.post("/links", data={"url": item["url"]})
    assert links()[0]["excluido_em"] is None


def test_desfazer_exclusao(cliente, api):
    cliente.post("/api/links", json={"itens": [{"url": "https://a.com/1", "titulo": "Um"}]}, headers=api)
    link_id = links()[0]["id"]
    cliente.post(f"/links/{link_id}/excluir")
    cliente.post(f"/links/{link_id}/restaurar")
    assert "Um" in cliente.get("/").text


def test_busca_e_filtros(cliente, api):
    itens = [{"url": f"https://a.com/{i}", "titulo": f"Receita {i}" if i % 2 else f"Código {i}"} for i in range(6)]
    cliente.post("/api/links", json={"itens": itens}, headers=api)
    cat = db.conectar().execute("SELECT id FROM categorias WHERE nome = 'Design'").fetchone()["id"]
    cliente.post(f"/links/{links()[0]['id']}/categoria", data={"categoria_id": str(cat)})
    pagina = cliente.get("/", params={"q": "Receita"}).text
    assert pagina.count('data-link="') == 3
    assert cliente.get("/", params={"categoria": str(cat)}).text.count('data-link="') == 1
    vazio = cliente.get("/", params={"q": "zzz"}).text
    assert "Nenhum link encontrado" in vazio and "Sua galeria está vazia" not in vazio


def test_galeria_vazia(cliente):
    assert "Sua galeria está vazia" in cliente.get("/").text


def test_categoria_manual_e_inexistente(cliente, api):
    cliente.post("/api/links", json={"itens": [{"url": "https://a.com/1", "titulo": "Um"}]}, headers=api)
    link_id = links()[0]["id"]
    assert cliente.post(f"/links/{link_id}/categoria", data={"categoria_id": "99999"}).status_code == 404
    assert cliente.post("/links/99999/categoria", data={"categoria_id": ""}).status_code == 404
    assert cliente.post(f"/links/{link_id}/categoria", data={"categoria_id": ""}).json() == {"ok": True}
    salvo = links()[0]
    assert salvo["categoria_manual"] == 1 and salvo["categoria_id"] is None and salvo["estado"] == "pronto"


def test_compartilhar_acha_link_no_texto_e_pede_confirmacao(cliente):
    r = cliente.get("/compartilhar", params={"text": "Veja isto https://exemplo.com/p?a=1 agora", "title": "Um post"})
    assert 'value="https://exemplo.com/p?a=1"' in r.text and links() == []
    cliente.post("/compartilhar", data={"url": "https://exemplo.com/p?a=1"})
    assert links()[0]["origem"] == "compartilhado"


def test_texto_do_link_e_escapado(cliente, api):
    item = {"url": "https://a.com/x", "titulo": "<script>alert(1)</script>", "texto": "a" * 9000}
    cliente.post("/api/links", json={"itens": [item]}, headers=api)
    pagina = cliente.get("/").text
    assert "<script>alert(1)</script>" not in pagina and "&lt;script&gt;" in pagina
    assert len(links()[0]["texto"]) == 8000


# ---------- categorias ----------


def nomes():
    with db.conectar() as con:
        return [c["nome"] for c in con.execute("SELECT nome FROM categorias ORDER BY nome")]


def test_criar_categoria_valida_campos(cliente):
    cliente.post("/categorias", data={"nome": "   ", "descricao": ""})
    assert "Informe o nome" in cliente.get("/categorias").text
    cliente.post("/categorias", data={"nome": "design", "descricao": "repetida"})
    pagina = cliente.get("/categorias").text
    assert "Já existe uma categoria" in pagina and 'value="repetida"' in pagina  # rascunho preservado
    cliente.post("/categorias", data={"nome": "x" * 41})
    assert "até 40 caracteres" in cliente.get("/categorias").text
    cliente.post("/categorias", data={"nome": "  Culinária  ", "descricao": ""})
    assert "Culinária" in nomes() and len(nomes()) == len(db.CATEGORIAS_PADRAO) + 1


def test_limite_de_categorias(cliente):
    for i in range(main.config.MAX_CATEGORIAS):
        cliente.post("/categorias", data={"nome": f"Extra {i}"})
    assert len(nomes()) == main.config.MAX_CATEGORIAS
    assert "limite" in cliente.get("/categorias").text


def test_editar_categoria(cliente):
    cat = db.conectar().execute("SELECT id FROM categorias WHERE nome = 'Humor'").fetchone()["id"]
    cliente.post(f"/categorias/{cat}", data={"nome": "", "descricao": "x"})
    assert "Humor" in nomes()
    cliente.post(f"/categorias/{cat}", data={"nome": "Design", "descricao": "x"})
    assert "Humor" in nomes()
    cliente.post(f"/categorias/{cat}", data={"nome": "Humor", "descricao": ""})  # mesmo nome, descrição limpa
    cliente.post(f"/categorias/{cat}", data={"nome": "Memes", "descricao": "piadas"})
    assert "Memes" in nomes() and "Humor" not in nomes()


def test_excluir_categoria_devolve_links_para_a_fila(cliente, api):
    itens = [{"url": "https://a.com/1", "titulo": "auto"}, {"url": "https://a.com/2", "titulo": "manual"}]
    cliente.post("/api/links", json={"itens": itens}, headers=api)
    cat = db.conectar().execute("SELECT id FROM categorias WHERE nome = 'Humor'").fetchone()["id"]
    auto, manual = links()
    with db.conectar() as con:
        con.execute(
            "UPDATE links SET categoria_id = ?, estado = 'pronto', confianca = .9 WHERE id = ?", (cat, auto["id"])
        )
    cliente.post(f"/links/{manual['id']}/categoria", data={"categoria_id": str(cat)})
    cliente.post(f"/categorias/{cat}/excluir")
    auto, manual = links()
    assert (auto["estado"], auto["categoria_id"]) == ("classificar", None)
    assert (manual["estado"], manual["categoria_id"], manual["categoria_manual"]) == ("pronto", None, 1)


# ---------- processamento ----------


class Falso:
    def __init__(self, resposta=("Design", 0.91)):
        self.resposta, self.textos = resposta, []

    def classificar(self, texto, categorias):
        self.textos.append(texto)
        assert len(categorias) >= 2
        return self.resposta


def test_fundo_busca_metadados_e_classifica(cliente):
    cliente.post("/links", data={"url": "https://exemplo.com/a"})
    falso = Falso()
    fundo = Fundo(falso, buscar=lambda url: {"titulo": "Grade tipográfica", "texto": "Sobre escalas", "autor": "Ana"})
    assert fundo.processar() is True
    salvo = links()[0]
    assert (salvo["estado"], salvo["titulo"], salvo["confianca"]) == ("pronto", "Grade tipográfica", 0.91)
    assert "Grade tipográfica" in falso.textos[0] and "exemplo.com" in falso.textos[0]
    assert fundo.processar() is False


def test_fundo_segue_quando_a_pagina_falha(cliente):
    cliente.post("/links", data={"url": "https://exemplo.com/a"})

    def falha(url):
        raise metadata.FalhaMetadados("O site não respondeu.")

    Fundo(Falso(), buscar=falha).processar()
    salvo = links()[0]
    assert salvo["estado"] == "pronto" and salvo["aviso"] == "O site não respondeu."
    assert salvo["categoria_id"] is None and salvo["confianca"] is None  # sem conteúdo, não adivinha
    assert "O site não respondeu." in cliente.get("/").text


def test_fundo_guarda_erro_do_classificador_e_mantem_a_fila(cliente, api):
    cliente.post("/api/links", json={"itens": [{"url": "https://a.com/1", "titulo": "Um"}]}, headers=api)

    class Quebrado:
        def classificar(self, texto, categorias):
            raise RuntimeError("sem GPU")

    fundo = Fundo(Quebrado())
    assert fundo.processar() is False
    assert "sem GPU" in fundo.erro and links()[0]["estado"] == "classificar"


def test_reclassificar_preserva_escolha_manual(cliente, api):
    itens = [{"url": "https://a.com/1", "titulo": "auto"}, {"url": "https://a.com/2", "titulo": "manual"}]
    cliente.post("/api/links", json={"itens": itens}, headers=api)
    Fundo(Falso(("Humor", 0.5))).processar()
    humor = db.conectar().execute("SELECT id FROM categorias WHERE nome = 'Humor'").fetchone()["id"]
    cliente.post(f"/links/{links()[1]['id']}/categoria", data={"categoria_id": str(humor)})
    cliente.post("/categorias/reclassificar")
    Fundo(Falso(("Design", 0.99))).processar()
    auto, manual = links()
    assert auto["categoria_id"] != humor and auto["confianca"] == 0.99
    assert manual["categoria_id"] == humor and manual["categoria_manual"] == 1


def test_a_revisar_lista_baixa_confianca(cliente, api):
    itens = [{"url": "https://a.com/1", "titulo": "Certo"}, {"url": "https://a.com/2", "titulo": "Duvidoso"}]
    cliente.post("/api/links", json={"itens": itens}, headers=api)
    with db.conectar() as con:
        con.execute("UPDATE links SET estado = 'pronto', confianca = CASE titulo WHEN 'Certo' THEN .97 ELSE .4 END")
    pagina = cliente.get("/", params={"revisar": 1}).text
    assert "Duvidoso" in pagina and "Certo" not in pagina


# ---------- metadados ----------


def test_ler_html():
    html = """<html><head><title>Título simples</title>
      <meta property="og:title" content="Título OG"><meta name="description" content="Descrição">
      <meta property="og:image" content="/capa.png"></head></html>"""
    m = metadata.ler_html(html, "https://exemplo.com/blog/post")
    assert m["titulo"] == "Título OG" and m["texto"] == "Descrição" and m["imagem"] == "https://exemplo.com/capa.png"
    assert metadata.ler_html("<p>sem cabeça</p>", "https://a.com")["titulo"] == ""


@pytest.mark.parametrize("url", ["http://127.0.0.1:8420/", "http://localhost/", "http://192.168.0.1/admin"])
def test_nao_busca_rede_interna(url):
    with pytest.raises(metadata.FalhaMetadados, match="rede interna"):
        metadata.buscar(url)
