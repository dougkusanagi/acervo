"""Testes de contas multi-usuário e sincronização com Cloudflare D1."""

import json
import sqlite3
import time

import httpx
import pytest
from fastapi.testclient import TestClient

from app import d1, db, main


class D1EmMemoria(d1.ClienteD1):
    """Simula um banco Cloudflare D1 remoto usando SQLite em memória."""

    def __init__(self) -> None:
        super().__init__(account_id="acc-test", database_id="db-test", api_token="tok-test")
        self.con = sqlite3.connect(":memory:", check_same_thread=False)
        self.con.row_factory = sqlite3.Row
        self.con.execute("PRAGMA foreign_keys = ON")
        self.iniciar_esquema()

    def executar(self, sql: str, params=None):
        cur = self.con.execute(sql, params or [])
        self.con.commit()
        if cur.description is None:
            return []
        return [dict(r) for r in cur.fetchall()]


def test_criar_contas_e_isolar_links_e_categorias():
    c1 = TestClient(main.app, follow_redirects=False)
    r = c1.post(
        "/criar-conta",
        data={"email": "alice@exemplo.com", "senha": "segredo-alice", "confirmar_senha": "segredo-alice"},
    )
    assert r.status_code == 303

    r_link = c1.post("/links", data={"url": "https://exemplo.com/alice"})
    assert r_link.status_code == 303

    c2 = TestClient(main.app, follow_redirects=False)
    r2 = c2.post(
        "/criar-conta",
        data={"email": "bob@exemplo.com", "senha": "segredo-bob", "confirmar_senha": "segredo-bob"},
    )
    assert r2.status_code == 303

    # Bob não vê os links da Alice e pode salvar a mesma URL na própria conta.
    assert "exemplo.com/alice" not in c2.get("/").text
    assert c2.post("/links", data={"url": "https://exemplo.com/alice"}).status_code == 303
    assert "exemplo.com/alice" in c2.get("/").text

    # Tokens da extensão são independentes por conta.
    with db.conectar() as con:
        alice = db.buscar_conta_por_email(con, "alice@exemplo.com")
        bob = db.buscar_conta_por_email(con, "bob@exemplo.com")
    assert alice["token"] != bob["token"]


def test_validacao_criar_conta(anonimo):
    r = anonimo.post(
        "/criar-conta",
        data={"email": "invalido", "senha": "123", "confirmar_senha": "123"},
    )
    assert r.status_code == 400
    assert "e-mail válido" in r.text

    r2 = anonimo.post(
        "/criar-conta",
        data={"email": "a@b.com", "senha": "senha-longa", "confirmar_senha": "outra-senha"},
    )
    assert r2.status_code == 400
    assert "não conferem" in r2.text


def test_cliente_d1_rest_transport():
    chamadas = []

    def handler(request: httpx.Request) -> httpx.Response:
        chamadas.append((request.method, str(request.url), json.loads(request.content.decode())))
        return httpx.Response(200, json={"success": True, "result": [{"success": True, "results": [{"ok": 1}]}]})

    cli = d1.ClienteD1(
        account_id="acc123",
        database_id="db456",
        api_token="secret-token",
        transport=httpx.MockTransport(handler),
    )
    res = cli.executar("SELECT 1 AS ok", [])
    assert res == [{"ok": 1}]
    assert chamadas[0][0] == "POST"
    assert "/accounts/acc123/d1/database/db456/query" in chamadas[0][1]


def test_sincronizacao_bidirecional_d1_e_importacao_em_novo_dispositivo():
    remoto = D1EmMemoria()

    with db.conectar() as con:
        conta = db.criar_conta(con, "sync@exemplo.com", "senha-forte-123")
        cat = con.execute("SELECT id, uid FROM categorias WHERE conta_id = ? LIMIT 1", (conta["id"],)).fetchone()
        db.salvar_link(
            con,
            {"url": "https://exemplo.com/local", "titulo": "Local", "categoria_id": str(cat["id"]), "confirmado": True},
            "manual",
            restaurar=True,
            conta_id=conta["id"],
        )

    # 1. Push local -> D1.
    resumo1 = d1.sincronizar_conta(conta["id"], cliente=remoto)
    assert resumo1["links_enviados"] == 1
    assert resumo1["categorias_enviadas"] == len(db.CATEGORIAS_PADRAO)

    # 2. Simula alteração remota (outro dispositivo adicionou um link no D1).
    remoto.executar(
        """INSERT INTO links (conta_id, url, dominio, titulo, texto, autor, imagem, origem, publicado_em,
               criado_em, atualizado_em, excluido_em, estado, aviso, categoria_uid, confianca, categoria_manual)
           VALUES (?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, NULL, 'pronto', '', ?, NULL, 1)""",
        [
            conta["id"],
            "https://exemplo.com/remoto",
            "exemplo.com",
            "Remoto",
            "Vindo de outro dispositivo",
            "",
            "",
            "manual",
            db.agora(),
            "2099-01-01T00:00:00+00:00",
            cat["uid"],
        ],
    )

    # 3. Pull D1 -> local.
    resumo2 = d1.sincronizar_conta(conta["id"], cliente=remoto)
    assert resumo2["links_recebidos"] == 1

    with db.conectar() as con:
        baixado = con.execute(
            "SELECT titulo, categoria_id FROM links WHERE conta_id = ? AND url = ?",
            (conta["id"], "https://exemplo.com/remoto"),
        ).fetchone()
    assert baixado is not None
    assert baixado["titulo"] == "Remoto"
    assert baixado["categoria_id"] == cat["id"]

    # 4. Simula novo dispositivo (banco local vazio): login importa a conta e todos os links do D1.
    with db.conectar() as con:
        con.execute("DELETE FROM links")
        con.execute("DELETE FROM categorias")
        con.execute("DELETE FROM contas")

    importada = d1.importar_conta_remota("sync@exemplo.com", "senha-forte-123", cliente=remoto)
    assert importada is not None
    assert importada["id"] == conta["id"]
    with db.conectar() as con:
        urls = {r["url"] for r in con.execute("SELECT url FROM links WHERE conta_id = ?", (conta["id"],)).fetchall()}
    assert urls == {"https://exemplo.com/local", "https://exemplo.com/remoto"}


def test_rota_sincronizar_em_conexoes(cliente, monkeypatch):
    remoto = D1EmMemoria()
    monkeypatch.setenv("CLOUDFLARE_ACCOUNT_ID", "acc-test")
    monkeypatch.setenv("CLOUDFLARE_D1_DATABASE_ID", "db-test")
    monkeypatch.setenv("CLOUDFLARE_API_TOKEN", "tok-test")
    monkeypatch.setattr(d1, "cliente_padrao", lambda: remoto)

    r = cliente.post("/conexoes/sincronizar")
    assert r.status_code == 303
    pagina = cliente.get("/conexoes").text
    assert "Sincronização concluída" in pagina
    assert "Última sincronização" in pagina


def test_extensao_acorda_sincronizacao_apos_falha(api, monkeypatch):
    import threading

    remoto = D1EmMemoria()
    falhou = threading.Event()
    concluiu = threading.Event()
    sincronizar = d1.sincronizar_conta

    def tentar(conta_id):
        if not falhou.is_set():
            falhou.set()
            raise d1.ErroD1("Sem conexão")
        sincronizar(conta_id, remoto)
        concluiu.set()

    monkeypatch.setattr(main.config, "fundo_ativo", lambda: True)
    monkeypatch.setattr(main.config, "d1_ativo", lambda: True)
    monkeypatch.setattr(main.fundo, "iniciar", lambda: None)
    monkeypatch.setattr(d1, "sincronizar_conta", tentar)
    with TestClient(main.app) as cliente:
        assert falhou.wait(2)
        url = "https://exemplo.com/salvo"
        resposta = cliente.post("/api/links", headers=api, json={"itens": [{"url": url}]})
        assert resposta.json()["criado"] == 1
        assert concluiu.wait(6)
        assert remoto.executar("SELECT url FROM links") == [{"url": url}]


@pytest.fixture
def sincronizacao(monkeypatch):
    """Servidor com a sincronização automática ligada e o D1 simulado; `falhar` imita a falta de internet."""
    remoto = D1EmMemoria()
    remoto.falhar = False
    remoto.vezes = 0
    sincronizar = d1.sincronizar_conta

    def tentar(conta_id):
        remoto.vezes += 1
        if remoto.falhar:
            raise d1.ErroD1("Sem conexão")
        return sincronizar(conta_id, remoto)

    monkeypatch.setattr(main.config, "fundo_ativo", lambda: True)
    monkeypatch.setattr(main.config, "d1_ativo", lambda: True)
    monkeypatch.setattr(main.fundo, "iniciar", lambda: None)
    monkeypatch.setattr(main, "SYNC_CONFERIR", 0.05)
    monkeypatch.setattr(main, "SYNC_AGRUPAR", 0.1)
    monkeypatch.setattr(d1, "sincronizar_conta", tentar)
    main._falhas_sync.clear()
    with TestClient(main.app, follow_redirects=False) as cliente:
        cliente.post("/entrar", data={"senha": "senha-de-teste"})
        assert _esperar(lambda: remoto.vezes)
        yield cliente, remoto
    main._falhas_sync.clear()


def _esperar(condicao, prazo=8):
    fim = time.monotonic() + prazo
    while time.monotonic() < fim:
        if condicao():
            return True
        time.sleep(0.02)
    return False


def test_mudancas_na_galeria_sao_enviadas_sozinhas(sincronizacao):
    cliente, remoto = sincronizacao
    cliente.post("/links", data={"url": "https://exemplo.com/pela-galeria"})
    assert _esperar(lambda: remoto.executar("SELECT url FROM links"))

    with db.conectar() as con:
        link_id = con.execute("SELECT id FROM links").fetchone()["id"]
    time.sleep(1.1)  # as datas têm precisão de segundos: a remoção precisa ser posterior ao envio
    cliente.post(f"/links/{link_id}/excluir")
    assert _esperar(lambda: remoto.executar("SELECT url FROM links WHERE excluido_em IS NOT NULL"))


def test_mudanca_no_mesmo_segundo_do_envio_nao_se_perde(cliente, monkeypatch):
    monkeypatch.setattr(db, "agora", lambda *_: "2099-01-01T00:00:00+00:00")
    cliente.post("/links", data={"url": "https://exemplo.com/primeiro"})
    assert main._marca_local() is None  # confere de novo, em vez de confiar na data
    monkeypatch.setattr(db, "agora", lambda *_: "2099-01-01T00:00:01+00:00")
    marca = main._marca_local()
    assert marca is not None and main._marca_local() == marca


def test_sem_mudancas_nao_consulta_a_nuvem_de_novo(sincronizacao):
    cliente, remoto = sincronizacao
    cliente.post("/links", data={"url": "https://exemplo.com/uma-vez"})
    assert _esperar(lambda: remoto.executar("SELECT url FROM links"))
    time.sleep(1.5)  # passa do segundo da mudança, em que a conferência se repete
    vezes = remoto.vezes
    time.sleep(1)  # várias conferências e pausas de agrupamento
    assert remoto.vezes == vezes


def test_conexoes_mostra_falha_da_sincronizacao_ate_ela_voltar(sincronizacao):
    cliente, remoto = sincronizacao
    assert "A sincronização falhou" not in cliente.get("/conexoes").text
    remoto.falhar = True
    cliente.post("/links", data={"url": "https://exemplo.com/sem-internet"})
    assert _esperar(lambda: main._falhas_sync)
    assert "A sincronização falhou" in cliente.get("/conexoes").text
    remoto.falhar = False
    assert cliente.post("/conexoes/sincronizar").status_code == 303
    assert "A sincronização falhou" not in cliente.get("/conexoes").text


def test_conexao_com_um_clique_so_neste_computador(cliente):
    assert 'id="ext-conectar"' in cliente.get("/conexoes", headers={"host": "localhost:8420"}).text
    assert 'id="ext-conectar"' not in cliente.get("/conexoes", headers={"host": "acervo.exemplo.com"}).text
