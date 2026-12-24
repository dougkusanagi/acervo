"""Conflitos entre aparelhos: dois bancos locais sincronizando pelo mesmo serviço."""

import pytest

from app import db, nuvem

T1, T2, T3 = (f"2026-01-0{n}T00:00:00+00:00" for n in (1, 2, 3))


class ClienteContado(nuvem.ClienteNuvem):
    """Conta os links baixados e permite mudar algo no meio da sincronização."""

    baixados = 0
    depois_do_estado = None

    def estado(self):
        r = super().estado()
        if acao := ClienteContado.depois_do_estado:
            ClienteContado.depois_do_estado = None
            acao()
        return r

    def buscar_links(self, urls):
        r = super().buscar_links(urls)
        ClienteContado.baixados += len(r)
        return r


@pytest.fixture
def aparelhos(tmp_path, monkeypatch, nuvem_teste):
    monkeypatch.setattr(nuvem, "ClienteNuvem", ClienteContado)
    monkeypatch.setattr(ClienteContado, "baixados", 0)
    conta_id = nuvem_teste.criar_conta("dois@exemplo.com", "senha-forte")

    class Aparelho:
        def __init__(self, nome):
            self.banco = tmp_path / f"{nome}.db"
            with self:
                db.iniciar()

        def __enter__(self):
            monkeypatch.setenv("GALERIA_BANCO", str(self.banco))

        def __exit__(self, *_):
            pass

        def gravar(self, url, titulo, quando, excluido=None):
            with self, db.conectar() as con:
                db.salvar_link(con, {"url": url, "titulo": titulo}, "manual", restaurar=True, conta_id=conta_id)
                con.execute(
                    "UPDATE links SET titulo = ?, atualizado_em = ?, excluido_em = ? WHERE url = ?",
                    (titulo, quando, excluido, url),
                )

        def sincronizar(self):
            with self:
                return nuvem.sincronizar_conta(conta_id)

        def links(self):
            with self, db.conectar() as con:
                linhas = con.execute("SELECT url, titulo, atualizado_em, excluido_em FROM links")
                return {r["url"]: tuple(r)[1:] for r in linhas}

    a, b = Aparelho("a"), Aparelho("b")
    for aparelho in (a, b):
        with aparelho:
            assert nuvem.entrar("dois@exemplo.com", "senha-forte")["id"] == conta_id
        aparelho.sincronizar()
    yield a, b, nuvem_teste
    monkeypatch.undo()


URL = "https://exemplo.com/1"


def test_edicao_mais_recente_vence_em_qualquer_ordem(aparelhos):
    a, b, _ = aparelhos
    a.gravar(URL, "original", T1)
    a.sincronizar(), b.sincronizar()
    a.gravar(URL, "de A, antiga", T2)
    b.gravar(URL, "de B, nova", T3)
    b.sincronizar(), a.sincronizar(), b.sincronizar()
    assert a.links() == b.links() == {URL: ("de B, nova", T3, None)}


def test_edicao_antiga_enviada_com_atraso_nao_se_perde(aparelhos):
    """B ficou sem internet: a edição dele é anterior à última sincronização de A."""
    a, b, _ = aparelhos
    b.gravar(URL, "feita sem internet", T1)
    a.gravar("https://exemplo.com/2", "outro", T3)
    a.sincronizar()
    b.sincronizar(), a.sincronizar()
    assert a.links() == b.links() and len(a.links()) == 2


def test_exclusao_e_restauracao_chegam_ao_outro_aparelho(aparelhos):
    a, b, _ = aparelhos
    a.gravar(URL, "x", T1)
    a.sincronizar(), b.sincronizar()
    a.gravar(URL, "x", T2, excluido=T2)
    a.sincronizar(), b.sincronizar()
    assert b.links()[URL] == ("x", T2, T2)
    b.gravar(URL, "x", T3)
    b.sincronizar(), a.sincronizar()
    assert a.links()[URL] == ("x", T3, None)


def test_exclusao_antiga_nao_apaga_edicao_nova(aparelhos):
    a, b, _ = aparelhos
    a.gravar(URL, "x", T1)
    a.sincronizar(), b.sincronizar()
    a.gravar(URL, "x", T2, excluido=T2)
    b.gravar(URL, "editado", T3)
    a.sincronizar(), b.sincronizar(), a.sincronizar()
    assert a.links() == b.links() == {URL: ("editado", T3, None)}


def test_datas_iguais_nao_sobrescrevem_nem_apagam(aparelhos):
    """Mesmo segundo nos dois lados: como antes, cada um mantém o seu até a próxima edição."""
    a, b, _ = aparelhos
    a.gravar(URL, "de A", T1)
    b.gravar(URL, "de B", T1, excluido=T1)
    a.sincronizar(), b.sincronizar(), a.sincronizar()
    assert a.links()[URL] == ("de A", T1, None)
    assert b.links()[URL] == ("de B", T1, T1)
    b.gravar(URL, "desempate", T2)
    b.sincronizar(), a.sincronizar()
    assert a.links() == b.links() == {URL: ("desempate", T2, None)}


def test_mudanca_remota_durante_a_sincronizacao(aparelhos):
    a, b, remoto = aparelhos
    a.gravar(URL, "v1", T1)
    a.sincronizar()
    ClienteContado.depois_do_estado = lambda: remoto.sql(
        "UPDATE links SET titulo = 'v2', atualizado_em = ? WHERE url = ?", T2, URL
    )
    b.sincronizar()
    assert b.links()[URL] == ("v2", T2, None)


def test_link_salvo_aqui_durante_a_sincronizacao(aparelhos):
    a, b, _ = aparelhos
    a.gravar(URL, "de A", T1)
    a.sincronizar()
    ClienteContado.depois_do_estado = lambda: b.gravar(URL, "de B, nova", T2)
    b.sincronizar()
    assert b.links()[URL] == ("de B, nova", T2, None)
    b.sincronizar(), a.sincronizar()
    assert a.links() == b.links() == {URL: ("de B, nova", T2, None)}


@pytest.mark.parametrize("quantos", [1, 50, 51, 201])
def test_aparelho_novo_recebe_tudo_e_depois_nao_baixa_de_novo(aparelhos, quantos):
    a, b, _ = aparelhos
    for n in range(quantos):
        a.gravar(f"https://exemplo.com/{n}", str(n), T1)
    a.sincronizar()
    assert b.sincronizar()["links_recebidos"] == quantos
    assert a.links() == b.links()
    ClienteContado.baixados = 0
    a.sincronizar(), b.sincronizar()
    assert ClienteContado.baixados == 0
    a.gravar("https://exemplo.com/3", "mudou", T2)
    a.sincronizar(), b.sincronizar()
    assert ClienteContado.baixados == 1 and b.links()["https://exemplo.com/3"][0] == "mudou"
