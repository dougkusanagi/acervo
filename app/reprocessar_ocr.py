"""Recupera o texto das imagens antigas sem alterar categorias ou sincronização."""

from concurrent.futures import ProcessPoolExecutor

from . import db, ocr, semantica


def _iniciar():
    from rapidocr_onnxruntime import RapidOCR

    ocr._motor = RapidOCR(intra_op_num_threads=1, inter_op_num_threads=1)


def _extrair(url):
    return ocr.extrair_texto_imagem(url, ocr.ler_bytes_local)  # já está num processo próprio


def executar():
    db.iniciar()
    with db.conectar() as con:
        urls = [
            r[0]
            for r in con.execute(
                """SELECT DISTINCT l.imagem FROM links l
            LEFT JOIN busca_ocr o ON o.link_id=l.id AND o.imagem=l.imagem
            WHERE l.excluido_em IS NULL AND l.imagem != '' AND o.link_id IS NULL"""
            )
        ]
    encontrados = 0
    with ProcessPoolExecutor(max_workers=5, initializer=_iniciar) as pool:
        for i, (url, texto) in enumerate(zip(urls, pool.map(_extrair, urls), strict=True), 1):
            if texto:
                with db.conectar() as con:
                    con.execute(
                        """INSERT OR REPLACE INTO busca_ocr(link_id,imagem,texto)
                                SELECT id,imagem,? FROM links WHERE imagem=? AND excluido_em IS NULL""",
                        (texto, url),
                    )
                encontrados += 1
            if i % 20 == 0 or i == len(urls):
                print(f"{i}/{len(urls)} imagens, {encontrados} com texto", flush=True)
    with db.conectar() as con:
        for conta in con.execute("SELECT id FROM contas").fetchall():
            semantica._indice(con, *db.filtro_sql(conta["id"], "", "", False))


if __name__ == "__main__":
    executar()
