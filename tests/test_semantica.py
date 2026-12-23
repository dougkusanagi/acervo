import numpy as np
import pytest

from app import config, db, semantica


@pytest.fixture
def vetores(monkeypatch):
    chamadas = []

    def codificar(textos):
        chamadas.extend(textos)
        saida = np.zeros((len(textos), 384), dtype=np.float32)
        for vetor, texto in zip(saida, textos, strict=True):
            if "dashboard" in texto or "painel" in texto:
                vetor[0] = 1
            elif "layout" in texto:
                vetor[:2] = (0.6, 0.8)
            else:
                vetor[1] = 1
        return saida

    monkeypatch.setattr(semantica, "_vetores", codificar)
    return chamadas


def salvar(con, titulo, conta=None):
    cid = conta or db.garantir_conta_padrao(con)["id"]
    lid, _ = db.salvar_link(
        con, {"url": f"https://example.org/{titulo}", "titulo": titulo}, origem="manual", restaurar=True, conta_id=cid
    )
    return lid


def test_relevancia_contas_filtros_e_paginas(cliente, vetores, monkeypatch):
    monkeypatch.setattr(config, "POR_PAGINA", 1)
    with db.conectar() as con:
        primeiro = salvar(con, "dashboard")
        salvar(con, "layout")
        salvar(con, "bolo")
        removido = salvar(con, "dashboard-removido")
        con.execute("UPDATE links SET excluido_em = 'hoje' WHERE id = ?", (removido,))
        outra = db.criar_conta(con, "outra@example.org", "outra-senha")
        salvar(con, "dashboard-privado", outra["id"])
        con.execute("UPDATE links SET estado = 'pronto', confianca = 0.2 WHERE id = ?", (primeiro,))

    url = "/?q=painel&ideias=1"
    html = cliente.get(url).text
    assert "2 resultados" in html and ">dashboard</a>" in html and ">layout</a>" not in html
    assert "ideias=1&amp;pagina_n=2" in html
    assert not any("privado" in t or "removido" in t for t in vetores)
    vetores.clear()
    assert ">layout</a>" in cliente.get(url + "&pagina_n=2").text
    assert vetores == ["painel"]
    assert "1 resultado por" in cliente.get(url + "&revisar=1").text
    assert "1 resultado por" in cliente.get(url + "&categoria=sem").text
    assert "Nenhum link encontrado" in cliente.get("/?q=painel").text


def test_atualiza_indice_quando_conteudo_ou_imagem_muda(cliente, vetores):
    with db.conectar() as con:
        lid = salvar(con, "foto")
        con.execute("UPDATE links SET imagem = 'a' WHERE id = ?", (lid,))
        con.execute("INSERT INTO busca_ocr VALUES (?, 'a', 'dashboard')", (lid,))
    url = "/?q=painel&ideias=1"
    assert ">foto</a>" in cliente.get(url).text
    with db.conectar() as con:
        con.execute("UPDATE links SET imagem = 'b' WHERE id = ?", (lid,))
    assert "Nenhum link encontrado" in cliente.get(url).text
    with db.conectar() as con:
        con.execute("UPDATE links SET texto = 'layout' WHERE id = ?", (lid,))
    assert ">foto</a>" in cliente.get(url).text


def test_sem_modelo_recorre_a_busca_textual(cliente, monkeypatch):
    def indisponivel(textos):
        raise FileNotFoundError

    monkeypatch.setattr(semantica, "_vetores", indisponivel)
    with db.conectar() as con:
        salvar(con, "abacate")
    html = cliente.get("/?q=abacate&ideias=1").text
    assert "Mostrando resultados por palavras" in html and ">abacate</a>" in html


def test_modelo_local_entre_idiomas():
    from huggingface_hub.errors import LocalEntryNotFoundError

    try:
        v = semantica._vetores_local(
            ["como organizar filtros em painéis", "Dashboard filter layout best practices", "Carrot cake recipe"]
        )
    except LocalEntryNotFoundError:
        pytest.skip("MiniLM opcional ainda não instalado")
    assert v[0] @ v[1] > semantica.LIMIAR > v[0] @ v[2]


def test_controle_busca_inteligente(cliente, vetores):
    from bs4 import BeautifulSoup

    for url, ativo in [("/", False), ("/?q=painel&ideias=1", True)]:
        pagina = BeautifulSoup(cliente.get(url).text, "html.parser")
        controle = pagina.select_one('input[role="switch"][aria-label="Busca inteligente"]')
        assert controle.has_attr("checked") == ativo
        assert controle.parent.find("svg") is not None
        assert pagina.select_one("#q")["placeholder"] == ("Descreva o que procura…" if ativo else "Buscar")


def test_junta_palavras_e_significado(cliente, vetores):
    with db.conectar() as con:
        cid = db.garantir_conta_padrao(con)["id"]
        por_palavra = salvar(con, "instalação-do-linux")
        ideia = salvar(con, "layout")
        os_dois = salvar(con, "dashboard-linux")
        for n in range(8):
            salvar(con, f"bolo{n}")
        filtro = db.filtro_sql(cid, "", "", False)
        # Pela semelhança sozinha, "instalação-do-linux" não entraria.
        assert semantica.buscar(con, "painel instalacao linux", *filtro) == [os_dois, por_palavra, ideia]
        # Palavras comuns ("do") não trazem resultado.
        assert por_palavra not in semantica.buscar(con, "painel do", *filtro)


def test_texto_da_imagem_nao_empurra_o_post_para_fora_do_modelo(cliente, vetores):
    with db.conectar() as con:
        cid = db.garantir_conta_padrao(con)["id"]
        for n in range(8):
            salvar(con, f"bolo{n}")
        lid = salvar(con, "foto")
        con.execute("UPDATE links SET imagem = 'a', texto = 'texto do post' WHERE id = ?", (lid,))
        con.execute("INSERT INTO busca_ocr VALUES (?, 'a', ?)", (lid, "ruído " * 200 + "abacate"))
        filtro = db.filtro_sql(cid, "", "", False)
        assert semantica.buscar(con, "painel abacate", *filtro) == [lid]  # achado pela palavra no fim da imagem
    indexado = next(t for t in vetores if "foto" in t)
    assert indexado.startswith("foto\ntexto do post") and "abacate" not in indexado
