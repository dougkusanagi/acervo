"""Testes do pipeline de OCR local antes do Laya."""

from app import classificador, db, ocr


class ClassificadorFalso:
    def __init__(self) -> None:
        self.ultimo_texto = ""

    def classificar(self, texto: str, categorias: dict[str, str]) -> tuple[str, float]:
        self.ultimo_texto = texto
        return next(iter(categorias)), 0.91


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
        row = con.execute("SELECT estado, categoria_id, confianca FROM links WHERE id = ?", (lid,)).fetchone()
    assert row["estado"] == "pronto"
    assert row["categoria_id"] is not None
    assert row["confianca"] == 0.91


class ClassificadorDistribuicaoFalso:
    def __init__(self, probs: dict[str, float]) -> None:
        self._probs = probs

    def classificar(self, texto: str, categorias: dict[str, str]) -> tuple[str, float]:
        melhor = max(self._probs, key=self._probs.get)
        return melhor, self._probs[melhor]

    def classificar_distribuicao(self, texto: str, categorias: dict[str, str]) -> dict[str, float]:
        return dict(self._probs)


def test_previa_usa_historico_manual_para_desempatar_laya(banco_limpo):
    with db.conectar() as con:
        conta = db.garantir_conta_padrao(con)
        cid = conta["id"]
        cats = {
            c["nome"]: c["id"]
            for c in con.execute("SELECT id, nome FROM categorias WHERE conta_id = ?", (cid,)).fetchall()
        }
        # Salva dois links categorizados manualmente em Design sobre filtros de interface
        for idx in (1, 2):
            lid, _ = db.salvar_link(
                con,
                {
                    "url": f"https://x.com/ui_designer/status/500{idx}",
                    "titulo": "Filtros de interface para apps densos",
                    "texto": "Boas práticas de filtros, navegação e onboarding em UI",
                    "autor": "UI Designer (@ui_designer)",
                },
                origem="manual",
                restaurar=True,
                conta_id=cid,
            )
            con.execute(
                "UPDATE links SET categoria_id = ?, categoria_manual = 1, estado = 'pronto' WHERE id = ?",
                (cats["Design"], lid),
            )
        con.commit()

    # Laya está quase empatado, levemente inclinado para Programação
    falso = ClassificadorDistribuicaoFalso({"Programação": 0.48, "Design": 0.42, "Outros": 0.10})
    res = classificador.previa(
        {
            "url": "https://x.com/ui_designer/status/5009",
            "titulo": "Filtros e navegação para apps densos",
            "texto": "Onboarding e interface limpa",
            "autor": "UI Designer (@ui_designer)",
        },
        falso,
        conta_id=cid,
    )
    assert res["categoria_id"] == cats["Design"]
    assert res["confianca"] > 0.42
