import os
import subprocess
import tempfile

_pasta = tempfile.mkdtemp(prefix="galeria-teste-")
os.environ["GALERIA_BANCO"] = os.path.join(_pasta, "teste.db")
os.environ["GALERIA_SENHA"] = "senha-de-teste"
os.environ["GALERIA_SEM_FUNDO"] = "1"
os.environ["GALERIA_NUVEM"] = ""

import httpx
import pytest
from fastapi.testclient import TestClient

from app import config, db, main, nuvem


@pytest.fixture(autouse=True)
def banco_limpo():
    with db.conectar() as con:
        con.execute("DELETE FROM links")
        con.execute("DELETE FROM categorias")
        con.execute("DELETE FROM contas")
        con.execute("DELETE FROM config WHERE chave LIKE 'sessao_nuvem:%' OR chave LIKE 'sync:%'")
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


class NuvemDeTeste:
    """O serviço real (nuvem/src/index.js), com o banco em memória."""

    def __init__(self, url: str) -> None:
        self.url = url

    def sql(self, sql: str, *params) -> list[dict]:
        r = httpx.post(f"{self.url}/_sql", json={"sql": sql, "params": params})
        r.raise_for_status()
        return r.json()

    def criar_conta(self, email: str, senha: str, conta_id: str = "conta-nuvem") -> str:
        t = "2026-01-01T00:00:00+00:00"
        self.sql(
            "INSERT INTO contas VALUES (?, ?, ?, ?, ?, ?)", conta_id, email, db.hash_senha(senha), f"t-{conta_id}", t, t
        )
        return conta_id


@pytest.fixture(scope="session")
def _servidor_nuvem():
    processo = subprocess.Popen(
        ["bun", "tests/nuvem/servidor.js"], cwd=config.RAIZ, stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True
    )
    yield f"http://127.0.0.1:{int(processo.stdout.readline())}"
    processo.stdin.close()
    processo.wait(5)


@pytest.fixture
def nuvem_teste(_servidor_nuvem, monkeypatch):
    httpx.post(f"{_servidor_nuvem}/_zerar")
    monkeypatch.setenv("GALERIA_NUVEM", _servidor_nuvem)
    assert nuvem.ClienteNuvem().pedir("GET", "/")["servico"] == "acervo-nuvem"
    return NuvemDeTeste(_servidor_nuvem)
