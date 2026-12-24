import { test, expect, beforeEach } from 'bun:test';
import { pbkdf2Sync } from 'node:crypto';
import servico from '../../nuvem/src/index.js';
import { criarD1 } from './d1-local.js';

const T1 = '2026-01-01T00:00:00+00:00', T2 = '2026-01-02T00:00:00+00:00';
const SAL = 'ab'.repeat(16);
const derivar = (senha, sal = SAL, n = 1000) => pbkdf2Sync(senha, sal, n, 32, 'sha256').toString('hex');
let env;

async function pedir(rota, corpo, sessao, ip = '1.1.1.1') {
  const [metodo, caminho] = rota.split(' ');
  const r = await servico.fetch(new Request(`https://nuvem.exemplo${caminho}`, {
    method: metodo,
    headers: { 'cf-connecting-ip': ip, ...(sessao ? { authorization: `Bearer ${sessao}` } : {}) },
    body: corpo === undefined ? undefined : typeof corpo === 'string' ? corpo : JSON.stringify(corpo),
  }), env);
  return { status: r.status, ...(await r.json()) };
}
const conta = (id, email, senha) => env.DB.db.query('INSERT INTO contas VALUES (?, ?, ?, ?, ?, ?)')
  .run(id, email, `pbkdf2_sha256$1000$${SAL}$${derivar(senha)}`, `token-${id}`, T1, T1);
const entrar = async (email, senha, ip) => pedir('POST /v1/entrar', { email, derivada: derivar(senha), aparelho: 'teste' }, null, ip);
const link = (url, extra = {}) => ({ url, dominio: 'a.com', origem: 'manual', criado_em: T1, atualizado_em: T1, ...extra });

beforeEach(() => {
  env = { DB: criarD1(), SAL_SEGREDO: 'segredo-de-teste' };
  conta('alice', 'alice@exemplo.com', 'senha-alice');
  conta('bob', 'bob@exemplo.com', 'senha-bob');
});

test('entra com e-mail e senha e guarda só o hash da sessão', async () => {
  const sal = await pedir('POST /v1/sal', { email: ' Alice@Exemplo.com ' });
  expect(sal).toEqual({ status: 200, sal: SAL, iteracoes: 1000 });
  const r = await entrar('ALICE@exemplo.com', 'senha-alice');
  expect(r.conta).toEqual({ id: 'alice', email: 'alice@exemplo.com' });
  expect(JSON.stringify(env.DB.db.query('SELECT * FROM sessoes').all())).not.toContain(r.sessao);
  expect((await pedir('GET /v1/estado', undefined, r.sessao)).conta.id).toBe('alice');
});

test('e-mail desconhecido e senha errada são indistinguíveis', async () => {
  const a = await pedir('POST /v1/sal', { email: 'ninguem@exemplo.com' });
  const b = await pedir('POST /v1/sal', { email: 'ninguem@exemplo.com' });
  expect(a).toEqual(b);
  expect(a.sal).toMatch(/^[0-9a-f]{32}$/);
  expect(a.iteracoes).toBe(200000);
  expect(await entrar('ninguem@exemplo.com', 'x')).toEqual(await entrar('alice@exemplo.com', 'errada'));
});

test('recusa derivada ausente, malformada e o próprio valor guardado no formato novo', async () => {
  for (const derivada of [undefined, null, '', 123, 'zz', {}]) {
    expect((await pedir('POST /v1/entrar', { email: 'alice@exemplo.com', derivada })).status).toBe(401);
  }
  const { sessao } = await entrar('alice@exemplo.com', 'senha-alice', '2.2.2.2');
  const nova = { sal: 'cd'.repeat(16), iteracoes: 200000, derivada: derivar('nova', 'cd'.repeat(16)) };
  expect((await pedir('POST /v1/conta', { derivada: derivar('senha-alice'), nova }, sessao)).status).toBe(200);
  const guardado = env.DB.db.query("SELECT senha_hash FROM contas WHERE id = 'alice'").get().senha_hash.split('$')[3];
  expect((await pedir('POST /v1/entrar', { email: 'alice@exemplo.com', derivada: guardado }, null, '3.3.3.3')).status).toBe(401);
  expect((await pedir('POST /v1/entrar', { email: 'alice@exemplo.com', derivada: nova.derivada }, null, '3.3.3.3')).status).toBe(200);
});

test('limita tentativas por endereço e por conta, mesmo simultâneas', async () => {
  const mesmas = await Promise.all(Array.from({ length: 15 }, () => entrar('alice@exemplo.com', 'errada')));
  expect(mesmas.filter((r) => r.status === 401)).toHaveLength(10);
  expect((await entrar('alice@exemplo.com', 'senha-alice')).status).toBe(429);
  expect((await entrar('bob@exemplo.com', 'senha-bob', '9.9.9.9')).status).toBe(200);
  for (let i = 0; i < 25; i++) await entrar('alice@exemplo.com', 'errada', `8.8.8.${i}`);
  expect((await entrar('alice@exemplo.com', 'senha-alice', '7.7.7.7')).status).toBe(429);
  env.DB.db.exec('UPDATE tentativas SET inicio = inicio - 1000');
  expect((await entrar('alice@exemplo.com', 'senha-alice')).status).toBe(200);
});

test('sem sessão válida nada é lido nem gravado', async () => {
  for (const rota of ['GET /v1/estado', 'POST /v1/links', 'POST /v1/categorias', 'POST /v1/links/buscar', 'POST /v1/conta', 'POST /v1/sair']) {
    for (const s of [undefined, 'inventada']) {
      const r = await pedir(rota, rota.startsWith('GET') ? undefined : { itens: [] }, s);
      expect([r.status, r.codigo]).toEqual([401, 'sessao']);
    }
  }
  const { sessao } = await entrar('alice@exemplo.com', 'senha-alice');
  env.DB.db.exec('UPDATE sessoes SET usada_em = usada_em - 181 * 86400');
  expect((await pedir('GET /v1/estado', undefined, sessao)).codigo).toBe('sessao');
});

test('uma conta não lê nem altera dados de outra', async () => {
  const a = (await entrar('alice@exemplo.com', 'senha-alice')).sessao;
  const b = (await entrar('bob@exemplo.com', 'senha-bob')).sessao;
  await pedir('POST /v1/links', { itens: [link('https://a.com/1', { titulo: 'de alice' })] }, a);
  await pedir('POST /v1/categorias', { itens: [{ uid: 'u1', nome: 'Alice', atualizado_em: T1 }] }, a);
  await pedir('POST /v1/links', { itens: [link('https://a.com/1', { titulo: 'de bob', atualizado_em: T2, conta_id: 'alice' })] }, b);
  await pedir('POST /v1/categorias', { itens: [{ uid: 'u1', nome: 'Invadida', atualizado_em: T2, conta_id: 'alice' }] }, b);
  const ea = await pedir('GET /v1/estado', undefined, a);
  expect(ea.categorias.map((c) => c.nome)).toEqual(['Alice']);
  expect(ea.links).toEqual([{ url: 'https://a.com/1', atualizado_em: T1 }]);
  expect((await pedir('POST /v1/links/buscar', { urls: ['https://a.com/1'] }, a)).links[0].titulo).toBe('de alice');
  expect((await pedir('POST /v1/links/buscar', { urls: ['https://a.com/1'] }, b)).links[0].titulo).toBe('de bob');
});

test('a mudança mais recente vence, e os campos chegam inteiros', async () => {
  const { sessao } = await entrar('alice@exemplo.com', 'senha-alice');
  const cheio = link('https://a.com/ç?q=1\'"', { titulo: '寿司 🐈‍⬛ "aspas" \\', texto: 'linha\nnova', atualizado_em: T2, confianca: 0.5, categoria_manual: 1, categoria_uid: 'u', publicado_em: 'ontem' });
  await pedir('POST /v1/links', { itens: [cheio, link('https://a.com/2')] }, sessao);
  await pedir('POST /v1/links', { itens: [{ ...cheio, titulo: 'velho', atualizado_em: T1 }] }, sessao);
  const { links } = await pedir('POST /v1/links/buscar', { urls: [cheio.url] }, sessao);
  expect(links).toEqual([expect.objectContaining(cheio)]);
  await pedir('POST /v1/links', { itens: [{ ...cheio, excluido_em: '2026-01-03T00:00:00Z', atualizado_em: '2026-01-03T00:00:00Z' }] }, sessao);
  expect((await pedir('POST /v1/links/buscar', { urls: [cheio.url] }, sessao)).links[0].excluido_em).toBe('2026-01-03T00:00:00Z');
});

test('recusa itens inválidos sem gravar parte deles', async () => {
  const { sessao } = await entrar('alice@exemplo.com', 'senha-alice');
  for (const corpo of ['{', '[]', {}, { itens: [link('https://a.com/ok'), link('')] }, { itens: [link('https://a.com/ok', { atualizado_em: 'zzz' })] }, { itens: Array(201).fill(link('https://a.com/ok')) }]) {
    expect((await pedir('POST /v1/links', corpo, sessao)).status).toBe(400);
  }
  expect((await pedir('POST /v1/links', 'x'.repeat(1_900_001), sessao)).status).toBe(413);
  expect((await pedir('GET /v1/estado', undefined, sessao)).links).toEqual([]);
});

test('trocar a senha exige a atual e encerra os outros aparelhos', async () => {
  const s1 = (await entrar('alice@exemplo.com', 'senha-alice')).sessao;
  const s2 = (await entrar('alice@exemplo.com', 'senha-alice')).sessao;
  const nova = { sal: 'cd'.repeat(16), iteracoes: 200000, derivada: derivar('nova', 'cd'.repeat(16)) };
  expect((await pedir('POST /v1/conta', { derivada: derivar('errada'), nova }, s1)).codigo).toBe('senha_atual');
  expect((await pedir('POST /v1/conta', { derivada: derivar('senha-alice'), nova: { ...nova, iteracoes: 1 } }, s1)).status).toBe(400);
  expect((await pedir('POST /v1/conta', { derivada: derivar('senha-alice'), email: 'bob@exemplo.com' }, s1)).codigo).toBe('email_em_uso');
  const r = await pedir('POST /v1/conta', { derivada: derivar('senha-alice'), email: 'Novo@Exemplo.com', nova }, s1);
  expect(r.conta.email).toBe('novo@exemplo.com');
  expect((await pedir('GET /v1/estado', undefined, s1)).conta.email).toBe('novo@exemplo.com');
  expect((await pedir('GET /v1/estado', undefined, s2)).codigo).toBe('sessao');
});

test('sair encerra só a sessão deste aparelho', async () => {
  const s1 = (await entrar('alice@exemplo.com', 'senha-alice')).sessao;
  const s2 = (await entrar('alice@exemplo.com', 'senha-alice')).sessao;
  await pedir('POST /v1/sair', {}, s1);
  expect((await pedir('GET /v1/estado', undefined, s1)).status).toBe(401);
  expect((await pedir('GET /v1/estado', undefined, s2)).status).toBe(200);
});

test('não há cadastro público nem http', async () => {
  for (const c of ['/v1/criar-conta', '/v1/contas', '/register', '/constructor']) expect((await pedir(`POST ${c}`, {})).status).toBe(404);
  const r = await servico.fetch(new Request('http://nuvem.exemplo/'), env);
  expect(r.status).toBe(403);
});
