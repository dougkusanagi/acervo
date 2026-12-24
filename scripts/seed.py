"""Cria data/dev.db com dados de demonstração, incluindo casos de borda.

Só para desenvolvimento: sempre recria data/dev.db e nunca toca no banco real.
Uso: uv run python scripts/seed.py
     GALERIA_BANCO=data/dev.db GALERIA_SEM_FUNDO=1 GALERIA_SENHA=dev uv run uvicorn app.main:app --port 8421
"""

import os
import sys
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent
BANCO = RAIZ / "data" / "dev.db"
os.environ["GALERIA_BANCO"] = str(BANCO)
os.environ["GALERIA_SENHA"] = "dev"  # senha da conta de demonstração
sys.path.insert(0, str(RAIZ))

from app import db


def foto(semente: str, largura: int, altura: int) -> str:
    return f"https://picsum.photos/seed/{semente}/{largura}/{altura}"


# (url, titulo, texto, autor, imagem, publicado_em, categoria, confianca, manual, estado, aviso)
LINKS = [
    (
        "https://x.com/bunjavascript/status/1001",
        "",
        "Acabamos de lançar o Bun 1.3 com suporte nativo a MySQL e um bundler de CSS muito mais rápido.\n\nbun upgrade",
        "Bun (@bunjavascript)",
        foto("bun", 800, 450),
        "2026-10-02T14:10:00.000Z",
        "Programação",
        0.97,
        0,
        "pronto",
        "",
    ),
    (
        "https://x.com/anapaula_dev/status/1002",
        "",
        "meu gato derrubou o café no teclado e agora o notebook só digita a letra q kkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkkk",
        "Ana Paula 🐈‍⬛ (@anapaula_dev)",
        foto("gato", 600, 900),
        "2026-11-09T23:41:00.000Z",
        "Inteligência artificial",
        0.84,
        0,
        "pronto",
        "",
    ),
    (
        "https://x.com/typewolf/status/1003",
        "",
        "A thread on how we redesigned our onboarding: type scale, spacing tokens, and the new color system 🧵",
        "Typewolf (@typewolf)",
        foto("tipo", 1200, 400),
        "2026-08-17T09:00:00.000Z",
        "Design",
        0.98,
        0,
        "pronto",
        "",
    ),
    (
        "https://arxiv.org/abs/2610.01234",
        "Sparse autoencoders recover interpretable features in a 9B parameter language model",
        "We show that dictionary learning scales to production models and that the recovered features are causally relevant for downstream behaviour.",
        "arXiv.org",
        "",
        "2026-10-21T00:00:00+00:00",
        "Ciência",
        0.46,
        0,
        "pronto",
        "",
    ),
    (
        "https://www.bcb.gov.br/detalhenoticia/20934/nota",
        "Copom mantém a taxa Selic em 13,75% ao ano",
        "O Comitê de Política Monetária decidiu, por unanimidade, manter a taxa básica de juros e sinalizou cortes a partir de janeiro.",
        "Banco Central do Brasil",
        foto("bcb", 640, 640),
        "2026-11-05T18:30:00-03:00",
        "Negócios",
        0.91,
        1,
        "pronto",
        "",
    ),
    (
        "https://x.com/nasawebb/status/1006",
        "",
        "Telescópio James Webb detecta vapor de água na atmosfera de um exoplaneta rochoso 🔭✨",
        "NASA Webb Telescope (@nasawebb)",
        foto("webb", 900, 1200),
        "2026-09-30T12:00:00.000Z",
        "Ciência",
        0.99,
        0,
        "pronto",
        "",
    ),
    (
        "https://exemplo.com.br/receitas/pao-de-queijo-de-liquidificador",
        "Receita de pão de queijo de liquidificador que fica pronto em 20 minutos",
        "Ingredientes: 2 ovos, 1 xícara de leite, 1/2 xícara de óleo, 3 xícaras de polvilho doce, 200 g de queijo meia cura ralado e sal a gosto. "
        "Bata tudo no liquidificador, despeje em forminhas untadas e asse em forno preaquecido a 200 °C até dourar. "
        * 6,
        "Cozinha da Vó Zélia",
        foto("pao", 700, 500),
        None,
        None,
        None,
        1,
        "pronto",
        "",
    ),
    (
        "https://github.com/exemplo/um-repositorio-com-nome-extremamente-longo-para-testar-quebra-de-linha-em-cartoes-estreitos",
        "exemplo/um-repositorio-com-nome-extremamente-longo-para-testar-quebra-de-linha-em-cartoes-estreitos",
        "Supercalifragilisticexpialidocious_sem_espacos_" * 4,
        "GitHub",
        foto("quebrada", 0, 0),
        None,
        "Programação",
        0.62,
        0,
        "pronto",
        "",
    ),
    (
        "https://x.com/usuario_privado/status/1009",
        "",
        "",
        "",
        "",
        None,
        "Outros",
        0.31,
        0,
        "pronto",
        "O X não liberou o conteúdo deste post. Ele pode ser privado ou ter sido apagado.",
    ),
    ("https://example.org/arquivo.pdf", "", "", "", "", None, None, None, 0, "pronto", ""),
    (
        "https://x.com/levelsio/status/1011",
        "",
        "How I grew my SaaS from $0 to $40k MRR in 11 months without paid ads",
        "@levelsio (@levelsio)",
        "",
        "2026-07-01T08:15:00.000Z",
        "Negócios",
        0.99,
        0,
        "pronto",
        "",
    ),
    (
        "https://ja.wikipedia.org/wiki/寿司",
        "寿司 - Wikipedia",
        "寿司（すし、鮨、鮓）は、酢飯と主に魚介類を組み合わせた日本料理である。 العربية · עברית · हिन्दी",
        "ウィキペディア",
        foto("sushi", 500, 500),
        None,
        "Outros",
        0.55,
        0,
        "pronto",
        "",
    ),
    (
        "https://x.com/vercel/status/1013",
        "",
        "Novidade chegando hoje às 14h.",
        "Vercel (@vercel)",
        foto("v", 1600, 300),
        "2026-11-11T13:00:00.000Z",
        None,
        None,
        0,
        "classificar",
        "",
    ),
    ("https://blog.exemplo.dev/acabou-de-chegar", "", "", "", "", None, None, None, 0, "novo", ""),
]


def main() -> None:
    for sufixo in ("", "-wal", "-shm"):
        Path(str(BANCO) + sufixo).unlink(missing_ok=True)
    db.iniciar()
    with db.conectar() as con:
        conta_id = db.garantir_conta_padrao(con)["id"]
        cats = {c["nome"]: c["id"] for c in con.execute("SELECT id, nome FROM categorias")}
        for i, (url, titulo, texto, autor, imagem, pub, cat, conf, manual, estado, aviso) in enumerate(LINKS):
            con.execute(
                "INSERT INTO links (conta_id, url, dominio, titulo, texto, autor, imagem, origem, publicado_em, criado_em,"
                " atualizado_em, estado, aviso, categoria_id, confianca, categoria_manual)"
                " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                (
                    conta_id,
                    url,
                    db.dominio(url),
                    titulo,
                    texto,
                    autor,
                    imagem,
                    "x_salvos" if "x.com" in url else "manual",
                    pub,
                    db.agora(i * 60),
                    db.agora(i * 60),
                    estado,
                    aviso,
                    cats.get(cat),
                    conf,
                    manual,
                ),
            )
        # Volume: 60 posts curtos para exercitar a paginação e as contagens.
        nomes = list(cats)
        for i in range(60):
            url = f"https://x.com/demo/status/{2000 + i}"
            con.execute(
                "INSERT INTO links (conta_id, url, dominio, texto, autor, origem, publicado_em, criado_em, atualizado_em,"
                " estado, categoria_id, confianca) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)",
                (
                    conta_id,
                    url,
                    "x.com",
                    f"Post de demonstração número {i + 1}.",
                    "Demonstração (@demo)",
                    "x_salvos",
                    f"2026-06-{(i % 28) + 1:02d}T12:00:00.000Z",
                    db.agora(3600 + i * 60),
                    db.agora(3600 + i * 60),
                    "pronto",
                    cats[nomes[i % len(nomes)]],
                    0.9,
                ),
            )
    print(f"Banco de demonstração criado em {BANCO} com {len(LINKS) + 60} links.")


if __name__ == "__main__":
    main()
