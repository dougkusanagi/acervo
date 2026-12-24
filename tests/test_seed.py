"""O banco de demonstração acompanha o esquema atual."""

import sqlite3
import subprocess
import sys

from app import config, db


def test_seed_cria_conta_e_links(tmp_path):
    banco = tmp_path / "demo.db"
    # Em outro processo e outro arquivo: o script troca o banco em uso e apaga o anterior.
    codigo = (
        "import os, pathlib, sys; sys.path.insert(0, 'scripts'); import seed;"
        " seed.BANCO = pathlib.Path(sys.argv[1]); os.environ['GALERIA_BANCO'] = sys.argv[1]; seed.main(); seed.main()"
    )
    subprocess.run([sys.executable, "-c", codigo, str(banco)], cwd=config.RAIZ, check=True)
    con = sqlite3.connect(banco)
    try:
        (senha_hash,) = con.execute("SELECT senha_hash FROM contas").fetchone()
        assert db.verificar_senha("dev", senha_hash)
        assert con.execute("SELECT COUNT(*) FROM links").fetchone()[0] == 74
        assert con.execute("SELECT COUNT(DISTINCT estado) FROM links").fetchone()[0] == 3
    finally:
        con.close()
