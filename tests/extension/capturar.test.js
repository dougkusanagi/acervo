import { test, expect } from 'bun:test';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

// Simula a página do X com o script capturar.js carregado.
// `storageFalha` imita o contexto da extensão morto (recarregada com a aba aberta),
// quando chrome.storage.local.get lança de forma síncrona.
function simular({ capturar, storageFalha = false }) {
  const enviados = [];
  const noBody = [];
  const nodes = [];
  const criarNo = tag => {
    const no = {
      tag, style: {}, children: [], textContent: '', isConnected: false,
      setAttribute(k, v) { this[k] = v; },
      append(...filhos) { this.children.push(...filhos); },
      replaceChildren(...filhos) { this.children = filhos; },
      remove() { this.removido = true; },
      addEventListener(tipo, fn) { (this.oids ??= {})[tipo] = fn; },
      get selectedOptions() { return this.children.filter(o => String(o.value) === String(this.value)); },
    };
    nodes.push(no);
    return no;
  };
  const article = {};
  const alvo = { closest: sel => sel === 'article' ? article : alvo };
  class Element {}
  const alvoClique = Object.assign(new Element(), {
    closest: sel => sel.includes('article') ? article : alvo,
  });
  const context = {
    window: {},
    Element,
    Option: class { constructor(texto, valor) { this.text = texto; this.value = valor; } },
    document: {
      createElement: criarNo,
      body: { append: no => noBody.push(no) },
      addEventListener(tipo, fn) { this.listener = fn; },
    },
    extrairPost: () => ({ url: 'https://x.com/a/status/1', texto: 'post de teste', autor: '@a' }),
    chrome: {
      storage: {
        local: {
          get: storageFalha
            ? () => { throw new Error('Extension context invalidated'); }
            : async () => ({ capturar }),
        },
      },
      runtime: {
        sendMessage: async msg => {
          if (storageFalha) throw new Error('Extension context invalidated');
          enviados.push(msg);
          if (msg.tipo === 'previa') return { categorias: [{ id: 1, nome: 'Teste' }], categoria_id: null, confianca: 0, aviso: '' };
          return { criado: 1 };
        },
      },
    },
    setInterval: () => 1,
    clearInterval: () => {},
    setTimeout: () => 0,
  };
  vm.runInNewContext(readFileSync('extension/capturar.js', 'utf8'), context);
  return { context, enviados, noBody, nodes, clique: () => context.document.listener({ target: alvoClique }) };
}

test('abre o painel ao salvar quando a opção capturar está ligada', async () => {
  const { enviados, nodes, clique } = simular({ capturar: true });
  await clique();
  await new Promise(r => setTimeout(r, 20));
  expect(enviados.some(m => m.tipo === 'previa')).toBe(true);
  expect(nodes.some(n => n['aria-label'] === 'Categoria')).toBe(true);
});

test('não abre o painel quando a opção capturar está desligada', async () => {
  const { enviados, noBody, clique } = simular({ capturar: false });
  await clique();
  await new Promise(r => setTimeout(r, 20));
  expect(enviados.length).toBe(0);
  expect(noBody.length).toBe(0);
});

test('com o contexto da extensão morto, avisa a recarregar a página em vez de falhar em silêncio', async () => {
  const { nodes, clique } = simular({ capturar: true, storageFalha: true });
  await clique();
  await new Promise(r => setTimeout(r, 20));
  // O painel abre e mostra o aviso de recarregar, em vez de morrer sem resposta.
  expect(nodes.some(n => (n.textContent || '').includes('Recarregue'))).toBe(true);
});
test('ao salvar de novo permite trocar ou limpar a categoria sem envio automático', async () => {
  const { context, nodes, clique } = simular({ capturar: true });
  const mensagens = [];
  context.setInterval = () => { throw new Error('Post existente não deve iniciar contagem'); };
  context.chrome.runtime.sendMessage = async msg => {
    mensagens.push(msg);
    return msg.tipo === 'previa'
      ? { existente: true, categoria_id: 7, categorias: [{ id: 7, nome: 'Design' }] }
      : { atualizado: 1 };
  };
  await clique();
  await new Promise(r => setTimeout(r, 0));
  const seletor = nodes.find(n => n.tag === 'select');
  expect(seletor.value).toBe(7);
  expect(mensagens.length).toBe(1);
  seletor.value = '';
  nodes.find(n => n.textContent === 'Atualizar categoria').oids.click();
  expect(mensagens[1].itens[0]).toMatchObject({ categoria_id: '', confirmado: true });
});

test('um clique numa categoria provável salva nela como escolha confirmada', async () => {
  const { context, nodes, clique } = simular({ capturar: true });
  const mensagens = [];
  context.chrome.runtime.sendMessage = async msg => {
    mensagens.push(msg);
    return msg.tipo === 'previa'
      ? { categoria_id: 7, confianca: 0.4, categorias: [{ id: 7, nome: 'Design' }, { id: 8, nome: 'IA' }],
        sugestoes: [{ id: 7, nome: 'Design', confianca: 0.4 }, { id: 8, nome: 'IA', confianca: 0.3 }] }
      : { criado: 1 };
  };
  await clique();
  await new Promise(r => setTimeout(r, 0));
  nodes.find(n => n.tag === 'button' && n.textContent === 'IA').oids.click();
  expect(mensagens[1].itens[0]).toMatchObject({ categoria_id: 8, confirmado: true });
});

test('refavoritar mantém uma única prévia por post até fechar o painel', async () => {
  const { context, clique, enviados, nodes } = simular({ capturar: true });
  await Promise.all([clique(), clique()]);
  await Bun.sleep(0);
  expect(enviados).toHaveLength(1);
  expect(nodes.filter(n => n.role === 'status')).toHaveLength(1);
  await clique();
  expect(enviados).toHaveLength(1);
  context.extrairPost = () => ({ url: 'https://x.com/a/status/2' });
  await clique();
  expect(enviados).toHaveLength(2);
  nodes.find(n => n.textContent === 'Não salvar').oids.click();
  context.extrairPost = () => ({ url: 'https://x.com/a/status/1' });
  await clique();
  expect(enviados).toHaveLength(3);
});
