"""Contas, login na nuvem e sincronização, contra o serviço real de nuvem/ rodando localmente."""

import time

import pytest
from fastapi.testclient import TestClient

from app import db, main, nuvem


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


def _esperar(condicao, prazo=8):
    fim = time.monotonic() + prazo
    while time.monotonic() < fim:
        if condicao():
            return True
        time.sleep(0.02)
    return False


EMAIL, SENHA = "sync@exemplo.com", "senha-forte-123"


def _contas():
    with db.conectar() as con:
        return [dict(r) for r in con.execute("SELECT * FROM contas")]


def _urls():
    with db.conectar() as con:
        return {r["url"] for r in con.execute("SELECT url FROM links")}


def _esvaziar():
    with db.conectar() as con:
        for tabela in ("links", "categorias", "contas"):
            con.execute(f"DELETE FROM {tabela}")


def test_aparelho_novo_entra_so_com_email_e_senha(anonimo, nuvem_teste):
    _esvaziar()
    conta_id = nuvem_teste.criar_conta(EMAIL, SENHA)
    nuvem_teste.sql(
        "INSERT INTO categorias VALUES ('u1', ?, 'Receitas', '', '2026-01-01T00:00:00+00:00', NULL)", conta_id
    )
    nuvem_teste.sql(
        "INSERT INTO links (conta_id, url, dominio, titulo, origem, criado_em, atualizado_em, estado, categoria_uid)"
        " VALUES (?, 'https://exemplo.com/remoto', 'exemplo.com', 'Remoto', 'manual', '2026-01-01T00:00:00+00:00',"
        " '2026-01-01T00:00:00+00:00', 'pronto', 'u1')",
        conta_id,
    )
    assert "Criar conta" in anonimo.get("/entrar").text and "GALERIA_SENHA" not in anonimo.get("/entrar").text
    assert anonimo.post("/entrar", data={"email": EMAIL, "senha": "errada"}).status_code == 401
    assert _contas() == []
    assert anonimo.post("/entrar", data={"email": f" {EMAIL.upper()} ", "senha": SENHA}).status_code == 303
    pagina = anonimo.get("/").text
    assert "Remoto" in pagina and "Receitas" in pagina
    assert [c["id"] for c in _contas()] == [conta_id]
    # O banco da nuvem nunca vê a senha nem o código da sessão.
    assert SENHA not in str(nuvem_teste.sql("SELECT * FROM sessoes"))
    assert nuvem.sessao_de(conta_id) not in str(nuvem_teste.sql("SELECT * FROM sessoes"))


def test_sem_internet_a_conta_do_aparelho_continua_abrindo(anonimo, nuvem_teste, monkeypatch):
    _esvaziar()
    nuvem_teste.criar_conta(EMAIL, SENHA)
    anonimo.post("/entrar", data={"email": EMAIL, "senha": SENHA})
    anonimo.post("/sair")
    with db.conectar() as con:
        con.execute("DELETE FROM config WHERE chave LIKE 'sessao_nuvem:%'")
    monkeypatch.setenv("GALERIA_NUVEM", "http://127.0.0.1:1")
    assert anonimo.post("/entrar", data={"email": EMAIL, "senha": SENHA}).status_code == 303
    anonimo.post("/sair")
    r = anonimo.post("/entrar", data={"email": "outra@exemplo.com", "senha": SENHA})
    assert r.status_code == 401 and "Confira a internet" in r.text


def test_conta_vazia_com_o_mesmo_email_da_lugar_a_da_nuvem(anonimo, nuvem_teste):
    """Uma instalação nova cria a conta padrão com o mesmo e-mail e outra senha."""
    conta_id = nuvem_teste.criar_conta("local@acervo.local", SENHA)
    assert anonimo.post("/entrar", data={"email": "local@acervo.local", "senha": SENHA}).status_code == 303
    (conta,) = _contas()
    assert conta["id"] == conta_id and db.verificar_senha(SENHA, conta["senha_hash"])
    assert nuvem_teste.sql("SELECT * FROM categorias") == []  # as categorias padrão daqui não foram para lá


def test_conta_com_links_e_outra_senha_nao_e_tomada_pelo_email(cliente, nuvem_teste):
    cliente.post("/links", data={"url": "https://exemplo.com/daqui"})
    cliente.post("/sair")
    nuvem_teste.criar_conta("local@acervo.local", SENHA)
    r = cliente.post("/entrar", data={"email": "local@acervo.local", "senha": SENHA})
    assert r.status_code == 401 and "outra senha" in r.text
    assert nuvem_teste.sql("SELECT * FROM links") == []


def test_ligar_conta_aberta_junta_links_e_categorias_sem_repetir(cliente, nuvem_teste):
    conta_id = nuvem_teste.criar_conta(EMAIL, SENHA)
    nuvem_teste.sql(
        "INSERT INTO categorias VALUES ('u-design', ?, 'Design', 'da nuvem', '2026-01-01T00:00:00+00:00', NULL)",
        conta_id,
    )
    cliente.post("/links", data={"url": "https://exemplo.com/daqui"})
    with db.conectar() as con:
        design = con.execute("SELECT id FROM categorias WHERE nome = 'Design'").fetchone()["id"]
        link = con.execute("SELECT id FROM links").fetchone()["id"]
    cliente.post(f"/links/{link}/categoria", data={"categoria_id": str(design)})

    cliente.post("/conexoes/nuvem", data={"email": EMAIL, "senha": "errada"})
    assert "incorretos" in cliente.get("/conexoes").text
    cliente.post("/conexoes/nuvem", data={"email": EMAIL, "senha": SENHA})
    pagina = cliente.get("/conexoes").text
    assert "conectado à nuvem" in pagina and EMAIL in pagina
    assert "exemplo.com/daqui" in cliente.get("/").text

    assert nuvem_teste.sql("SELECT url, categoria_uid FROM links") == [
        {"url": "https://exemplo.com/daqui", "categoria_uid": "u-design"}
    ]
    nomes = [c["nome"] for c in nuvem_teste.sql("SELECT nome FROM categorias WHERE excluido_em IS NULL")]
    assert sorted(nomes) == sorted(n for n, _ in db.CATEGORIAS_PADRAO)
    antes = nuvem_teste.sql("SELECT * FROM categorias ORDER BY uid")
    nuvem.sincronizar_conta(conta_id)
    assert nuvem_teste.sql("SELECT * FROM categorias ORDER BY uid") == antes


def test_categorias_repetidas_na_nuvem_viram_uma_so(cliente, nuvem_teste):
    conta_id = nuvem_teste.criar_conta(EMAIL, SENHA)
    t = "2026-01-01T00:00:00+00:00"
    for uid in ("u1", "u2"):
        nuvem_teste.sql("INSERT INTO categorias VALUES (?, ?, 'Viagem', '', ?, NULL)", uid, conta_id, t)
        nuvem_teste.sql(
            "INSERT INTO links (conta_id, url, dominio, origem, criado_em, atualizado_em, categoria_uid)"
            " VALUES (?, ?, 'a.com', 'manual', ?, ?, ?)",
            conta_id,
            f"https://a.com/{uid}",
            t,
            t,
            uid,
        )
    cliente.post("/conexoes/nuvem", data={"email": EMAIL, "senha": SENHA})
    for _ in range(3):
        r = nuvem.sincronizar_conta(conta_id)
    assert r["categorias_enviadas"] == r["categorias_recebidas"] == r["links_enviados"] == r["links_recebidos"] == 0
    assert len(nuvem_teste.sql("SELECT uid FROM categorias WHERE nome = 'Viagem' AND excluido_em IS NULL")) == 1


def test_sessao_encerrada_pede_para_entrar_de_novo(cliente, nuvem_teste):
    conta_id = nuvem_teste.criar_conta(EMAIL, SENHA)
    cliente.post("/conexoes/nuvem", data={"email": EMAIL, "senha": SENHA})
    nuvem_teste.sql("DELETE FROM sessoes")
    cliente.post("/conexoes/sincronizar")
    pagina = cliente.get("/conexoes").text
    assert "Entre de novo" in pagina and "não está mais conectado" in pagina
    assert nuvem.sessao_de(conta_id) == ""
    cliente.post("/conexoes/nuvem", data={"email": EMAIL, "senha": SENHA})
    assert "Sincronizar agora" in cliente.get("/conexoes").text


def test_desconectar_mantem_os_links_e_encerra_a_sessao(cliente, nuvem_teste):
    nuvem_teste.criar_conta(EMAIL, SENHA)
    cliente.post("/links", data={"url": "https://exemplo.com/fica"})
    cliente.post("/conexoes/nuvem", data={"email": EMAIL, "senha": SENHA})
    cliente.post("/conexoes/nuvem/sair")
    assert nuvem_teste.sql("SELECT * FROM sessoes") == []
    assert _urls() == {"https://exemplo.com/fica"}
    assert "Conectar à nuvem" in cliente.get("/conexoes").text


def test_trocar_email_e_senha_na_nuvem(cliente, nuvem_teste):
    nuvem_teste.criar_conta(EMAIL, SENHA)
    cliente.post("/conexoes/nuvem", data={"email": EMAIL, "senha": SENHA})
    dados = {"email": "eu@exemplo.com", "nova_senha": "outra-senha-9", "confirmar_senha": "outra-senha-9"}
    cliente.post("/conexoes/conta", data=dados | {"senha_atual": "errada"})
    assert "senha atual está incorreta" in cliente.get("/conexoes").text
    cliente.post("/conexoes/conta", data=dados | {"senha_atual": SENHA})
    assert "Sua conta foi atualizada" in cliente.get("/conexoes").text
    (na_nuvem,) = nuvem_teste.sql("SELECT email, senha_hash FROM contas")
    assert na_nuvem["email"] == "eu@exemplo.com" and na_nuvem["senha_hash"].startswith("pbkdf2_sha256_sha256$")
    cliente.post("/sair")
    assert cliente.post("/entrar", data={"email": EMAIL, "senha": SENHA}).status_code == 401
    assert cliente.post("/entrar", data={"email": "eu@exemplo.com", "senha": "outra-senha-9"}).status_code == 303
    _esvaziar()
    assert cliente.post("/entrar", data={"email": "eu@exemplo.com", "senha": "outra-senha-9"}).status_code == 303


def test_trocar_senha_sem_nuvem(cliente):
    dados = {
        "email": "eu@exemplo.com",
        "nova_senha": "curta",
        "confirmar_senha": "curta",
        "senha_atual": "senha-de-teste",
    }
    cliente.post("/conexoes/conta", data=dados)
    assert "pelo menos 8" in cliente.get("/conexoes").text
    cliente.post("/conexoes/conta", data=dados | {"nova_senha": "", "confirmar_senha": ""})
    (conta,) = _contas()
    assert conta["email"] == "eu@exemplo.com" and db.verificar_senha("senha-de-teste", conta["senha_hash"])


@pytest.fixture
def sincronizacao(monkeypatch, nuvem_teste):
    """Servidor com a sincronização automática ligada e já conectado à nuvem."""
    nuvem_teste.criar_conta(EMAIL, SENHA)
    nuvem_teste.vezes = 0
    sincronizar = nuvem.sincronizar_conta

    def contar(conta_id):
        nuvem_teste.vezes += 1
        return sincronizar(conta_id)

    monkeypatch.setattr(main.config, "fundo_ativo", lambda: True)
    monkeypatch.setattr(main.fundo, "iniciar", lambda: None)
    monkeypatch.setattr(main, "SYNC_CONFERIR", 0.05)
    monkeypatch.setattr(main, "SYNC_AGRUPAR", 0.1)
    monkeypatch.setattr(nuvem, "sincronizar_conta", contar)
    main._falhas_sync.clear()
    with TestClient(main.app, follow_redirects=False) as cliente:
        cliente.post("/entrar", data={"senha": "senha-de-teste"})
        cliente.post("/conexoes/nuvem", data={"email": EMAIL, "senha": SENHA})
        assert nuvem_teste.vezes
        yield cliente, nuvem_teste
    main._falhas_sync.clear()


def test_mudancas_na_galeria_sao_enviadas_sozinhas(sincronizacao):
    cliente, remoto = sincronizacao
    cliente.post("/links", data={"url": "https://exemplo.com/pela-galeria"})
    assert _esperar(lambda: remoto.sql("SELECT url FROM links"))
    with db.conectar() as con:
        link_id = con.execute("SELECT id FROM links").fetchone()["id"]
    time.sleep(1.1)  # as datas têm precisão de segundos: a remoção precisa ser posterior ao envio
    cliente.post(f"/links/{link_id}/excluir")
    assert _esperar(lambda: remoto.sql("SELECT url FROM links WHERE excluido_em IS NOT NULL"))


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
    assert _esperar(lambda: remoto.sql("SELECT url FROM links"))
    time.sleep(1.5)  # passa do segundo da mudança, em que a conferência se repete
    vezes = remoto.vezes
    time.sleep(1)  # várias conferências e pausas de agrupamento
    assert remoto.vezes == vezes


def test_falha_aparece_em_conexoes_e_a_extensao_retoma(sincronizacao, monkeypatch):
    cliente, remoto = sincronizacao
    assert "A sincronização falhou" not in cliente.get("/conexoes").text
    monkeypatch.setenv("GALERIA_NUVEM", "http://127.0.0.1:1")
    cliente.post("/links", data={"url": "https://exemplo.com/sem-internet"})
    assert _esperar(lambda: main._falhas_sync, 15)
    assert "A sincronização falhou" in cliente.get("/conexoes").text
    monkeypatch.setenv("GALERIA_NUVEM", remoto.url)
    token = {"Authorization": f"Bearer {_contas()[0]['token']}"}
    r = cliente.post("/api/links", headers=token, json={"itens": [{"url": "https://exemplo.com/extensao"}]})
    assert r.json()["criado"] == 1
    assert _esperar(lambda: len(remoto.sql("SELECT url FROM links")) == 2)
    assert _esperar(lambda: not main._falhas_sync)
    assert "A sincronização falhou" not in cliente.get("/conexoes").text


def test_conexao_com_um_clique_so_neste_computador(cliente):
    assert 'id="ext-conectar"' in cliente.get("/conexoes", headers={"host": "localhost:8420"}).text
    assert 'id="ext-conectar"' not in cliente.get("/conexoes", headers={"host": "acervo.exemplo.com"}).text


def test_link_recebido_acorda_a_fila_de_classificacao(anonimo, nuvem_teste, monkeypatch):
    _esvaziar()
    conta_id = nuvem_teste.criar_conta(EMAIL, SENHA)
    anonimo.post("/entrar", data={"email": EMAIL, "senha": SENHA})
    acordou = []
    monkeypatch.setattr(main.fundo, "acordar", lambda: acordou.append(1))
    main._sincronizar_se_ativo(conta_id)
    assert acordou == []  # nada novo
    nuvem_teste.sql(
        "INSERT INTO links (conta_id, url, dominio, origem, criado_em, atualizado_em, estado)"
        " VALUES (?, 'https://exemplo.com/celular', 'exemplo.com', 'manual', '2026-01-01T00:00:00+00:00',"
        " '2026-01-01T00:00:00+00:00', 'novo')",
        conta_id,
    )
    main._sincronizar_se_ativo(conta_id)
    assert acordou == [1]
