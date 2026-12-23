"""Conflitos entre aparelhos: dois bancos locais sincronizando pelo mesmo D1 simulado."""

import pytest

from app import d1, db
from tests.test_contas_d1 import D1EmMemoria

T1, T2, T3 = (f"2026-01-0{n}T00:00:00+00:00" for n in (1, 2, 3))


class D1Contado(D1EmMemoria):
    def __init__(self):
        self.linhas_completas = 0
        self.depois_do_resumo = None
        super().__init__()

    def executar(self, sql, params=None):
        assert len(params or []) <= 100  # limite do D1
        r = super().executar(sql, params)
        if sql.startswith("SELECT * FROM links"):
            self.linhas_completas += len(r)
        if sql.startswith("SELECT url, atualizado_em") and self.depois_do_resumo:
            acao, self.depois_do_resumo = self.depois_do_resumo, None
            acao()
        return r


@pytest.fixture
def aparelhos(tmp_path, monkeypatch):
    remoto = D1Contado()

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
                db.salvar_link(con, {"url": url, "titulo": titulo}, "manual", restaurar=True, conta_id=conta["id"])
                con.execute(
                    "UPDATE links SET titulo = ?, atualizado_em = ?, excluido_em = ? WHERE url = ?",
                    (titulo, quando, excluido, url),
                )

        def sincronizar(self):
            with self:
                return d1.sincronizar_conta(conta["id"], cliente=remoto)

        def links(self):
            with self, db.conectar() as con:
                linhas = con.execute("SELECT url, titulo, atualizado_em, excluido_em FROM links")
                return {r["url"]: tuple(r)[1:] for r in linhas}

    a, b = Aparelho("a"), Aparelho("b")
    with a, db.conectar() as con:
        con.execute("DELETE FROM contas")
        conta = db.criar_conta(con, "dois@exemplo.com", "senha-forte")
    a.sincronizar()
    with b:
        with db.conectar() as con:
            con.execute("DELETE FROM contas")
        assert d1.importar_conta_remota("dois@exemplo.com", "senha-forte", cliente=remoto)
    yield a, b, remoto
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
    remoto.depois_do_resumo = lambda: remoto.con.execute(
        "UPDATE links SET titulo = 'v2', atualizado_em = ? WHERE url = ?", (T2, URL)
    )
    b.sincronizar()
    assert b.links()[URL] == ("v2", T2, None)


def test_link_salvo_aqui_durante_a_sincronizacao(aparelhos):
    a, b, remoto = aparelhos
    a.gravar(URL, "de A", T1)
    a.sincronizar()
    remoto.depois_do_resumo = lambda: b.gravar(URL, "de B, nova", T2)
    b.sincronizar()
    assert b.links()[URL] == ("de B, nova", T2, None)
    b.sincronizar(), a.sincronizar()
    assert a.links() == b.links() == {URL: ("de B, nova", T2, None)}


@pytest.mark.parametrize("quantos", [89, 90, 91, 200])
def test_aparelho_novo_recebe_tudo_e_depois_nao_baixa_de_novo(aparelhos, quantos):
    a, b, remoto = aparelhos
    for n in range(quantos):
        a.gravar(f"https://exemplo.com/{n}", str(n), T1)
    a.sincronizar()
    assert b.sincronizar()["links_recebidos"] == quantos
    assert a.links() == b.links()
    remoto.linhas_completas = 0
    a.sincronizar(), b.sincronizar()
    assert remoto.linhas_completas == 0
    a.gravar("https://exemplo.com/3", "mudou", T2)
    a.sincronizar(), b.sincronizar()
    assert remoto.linhas_completas == 1 and b.links()["https://exemplo.com/3"][0] == "mudou"
