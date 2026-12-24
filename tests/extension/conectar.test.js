import { test, expect } from 'bun:test';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const ID = 'extensao';
const aba = (url, extra = {}) => ({ id: ID, url, tab: { id: 1 }, frameId: 0, ...extra });

// Carrega fundo.js com uma galeria falsa que só aceita `tokenValido`.
function fundo({ local = {}, tokenValido = 'novo', fora = false } = {}) {
  const pedidos = [];
  let ouvir;
  const ctx = vm.createContext({
    URL, AbortSignal, importScripts() {},
    fetch: async (url, opcoes) => {
      pedidos.push(url);
      if (fora) throw new TypeError('sem rede');
      return { status: opcoes.headers.Authorization === `Bearer ${tokenValido}` ? 200 : 401 };
    },
    chrome: {
      storage: { local: { get: async () => ({ ...local }), set: async (v) => { Object.assign(local, v); } } },
      runtime: { id: ID, getURL: () => `chrome-extension://${ID}/`, onMessage: { addListener: (fn) => { ouvir = fn; } } },
    },
  });
  vm.runInContext(readFileSync('extension/fundo.js', 'utf8'), ctx);
  const pedir = (msg, remetente) => new Promise((ok) => { if (ouvir(msg, remetente, ok) === false) ok('recusado'); });
  return { local, pedidos, pedir };
}

test('conecta com o endereço da aba e só salva depois de testar o token', async () => {
  const f = fundo();
  const r = await f.pedir({ tipo: 'conectar', token: 'novo', base: 'https://malicioso.exemplo' }, aba('http://localhost:8420/conexoes'));
  expect(r.ok).toBe(true);
  expect(f.local).toEqual({ base: 'http://localhost:8420', token: 'novo' });
  expect(f.pedidos).toEqual(['http://localhost:8420/api/ping']);
});

test('token recusado, galeria desligada ou token vazio preservam a conexão anterior', async () => {
  for (const [opcoes, token] of [[{}, 'errado'], [{ fora: true }, 'novo'], [{}, '']]) {
    const local = { base: 'http://localhost:8420', token: 'antigo' };
    const f = fundo({ local, ...opcoes });
    const r = await f.pedir({ tipo: 'conectar', token }, aba('http://localhost:8420/conexoes'));
    expect(r.erro).toBeTruthy();
    expect(local).toEqual({ base: 'http://localhost:8420', token: 'antigo' });
  }
});

test('recusa pedidos de outros sites, caminhos, quadros e extensões', async () => {
  const f = fundo();
  for (const remetente of [
    aba('https://x.com/conexoes'), aba('http://localhost.exemplo.com/conexoes'), aba('http://localhost:8420/conexoes-falsas'),
    aba('http://localhost:8420/conexoes', { frameId: 3 }), aba('http://localhost:8420/conexoes', { id: 'outra' }),
    aba('http://localhost:8420/conexoes', { tab: undefined }),
  ]) expect(await f.pedir({ tipo: 'conectar', token: 'novo' }, remetente)).toBe('recusado');
  expect(f.local).toEqual({});
  expect(f.pedidos).toEqual([]);
});

test('informa se está conectada, a outra galeria ou com o token vencido', async () => {
  const estado = (local, url = 'http://localhost:8420/conexoes') => fundo({ local }).pedir({ tipo: 'conexao-status' }, aba(url));
  expect((await estado({})).conectada).toBe(false);
  expect((await estado({ base: 'http://localhost:8420', token: 'novo' })).conectada).toBe(true);
  expect((await estado({ base: 'http://localhost:8420', token: 'novo' }, 'http://127.0.0.1:8420/conexoes')).conectada).toBe(true);
  expect((await estado({ base: 'http://localhost:8420', token: 'vencido' })).conectada).toBe(false);
  expect((await estado({ base: 'https://casa.exemplo', token: 'novo' })).outra).toBe('https://casa.exemplo');
});
