"""Testes do pipeline de OCR local antes do Laya."""

from app import classificador, db, ocr


class ClassificadorFalso:
    def __init__(self) -> None:
        self.ultimo_texto = ""

    def classificar(self, texto: str, categorias: dict[str, str]) -> list[tuple[str, float]]:
        self.ultimo_texto = texto
        return [(next(iter(categorias)), 0.91)]


def test_precisa_ocr_so_quando_texto_e_curto_e_ha_imagem():
    assert ocr.precisa_ocr("", "olha isso", "https://pbs.twimg.com/media/1.jpg") is True
    assert ocr.precisa_ocr("", "", "https://pbs.twimg.com/media/1.jpg") is True
    assert ocr.precisa_ocr("", "x" * 200, "https://pbs.twimg.com/media/1.jpg") is False
    assert ocr.precisa_ocr("", "olha isso", "") is False


def test_fundo_classifica_post_sem_texto_usando_ocr(banco_limpo):
    with db.conectar() as con:
        conta = db.garantir_conta_padrao(con)
        cid = conta["id"]
        lid, _ = db.salvar_link(
            con,
            {"url": "https://x.com/alguem/status/999001", "imagem": "https://pbs.twimg.com/media/print.png"},
            origem="manual",
            restaurar=True,
            conta_id=cid,
        )
        con.execute("UPDATE links SET estado = 'classificar' WHERE id = ?", (lid,))
        con.commit()

    falso = ClassificadorFalso()
    fundo = classificador.Fundo(
        classificador=falso,
        ler_ocr=lambda _url: "Guia de SQLite e Python em produção",
    )
    assert fundo.processar() is True
    assert "Guia de SQLite e Python em produção" in falso.ultimo_texto

    with db.conectar() as con:
        assert (
            con.execute("SELECT texto FROM busca_ocr WHERE link_id = ?", (lid,)).fetchone()[0]
            == "Guia de SQLite e Python em produção"
        )
        row = con.execute("SELECT estado, categoria_id, confianca FROM links WHERE id = ?", (lid,)).fetchone()
    assert row["estado"] == "pronto"
    assert row["categoria_id"] is not None
    assert row["confianca"] == 0.91


def test_previa_preserva_confianca_baixa_sem_distribuicao(banco_limpo):
    class Agente:
        def predict(self, dados, pergunta):
            return {"answers": {"categoria": {"choice": "Design", "answer_confidence": 0.32}}}

    with db.conectar() as con:
        conta = db.garantir_conta_padrao(con)
    modelo = classificador.Laya()
    modelo._agente = Agente()
    resultado = classificador.previa(
        {"url": "https://example.org/filtros", "titulo": "Filtros de interface"}, modelo, conta_id=conta["id"]
    )
    assert resultado["categoria_id"] is not None
    assert resultado["confianca"] == 0.32


def test_laya_devolve_as_tres_mais_provaveis_em_ordem():
    class Agente:
        def predict(self, dados, pergunta):
            chances = {"Humor": 0.1, "Design": 0.4, "IA": 0.3, "Jogos": 0.2}
            return {"answers": {"categoria": {"choice": "Design", "answer_confidence": 0.4, "probabilities": chances}}}

    modelo = classificador.Laya()
    modelo._agente = Agente()
    categorias = dict.fromkeys(("Humor", "Design", "IA", "Jogos"), "")
    assert modelo.classificar("texto", categorias) == [("Design", 0.4), ("IA", 0.3), ("Jogos", 0.2)]
