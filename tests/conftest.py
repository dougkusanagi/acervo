import os
import tempfile

_pasta = tempfile.mkdtemp(prefix="galeria-teste-")
os.environ["GALERIA_BANCO"] = os.path.join(_pasta, "teste.db")
os.environ["GALERIA_SENHA"] = "senha-de-teste"
os.environ["GALERIA_SEM_FUNDO"] = "1"

import pytest
from fastapi.testclient import TestClient

from app import db, main


@pytest.fixture(autouse=True)
def banco_limpo():
    with db.conectar() as con:
        con.execute("DELETE FROM links")
        con.execute("DELETE FROM categorias")
        con.execute("DELETE FROM contas")
        db.garantir_conta_padrao(con)
    main._falhas.clear()
    main.fundo.erro = ""


@pytest.fixture
def anonimo():
    return TestClient(main.app, follow_redirects=False)


@pytest.fixture
def cliente(anonimo):
    r = anonimo.post("/entrar", data={"senha": "senha-de-teste"})
    assert r.status_code == 303
    return anonimo


@pytest.fixture
def api():
    with db.conectar() as con:
        conta = db.garantir_conta_padrao(con)
    return {"Authorization": f"Bearer {conta['token']}"}
