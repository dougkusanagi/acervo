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
      focus() { this.focado = true; },
      attachShadow: () => criarNo('shadow'),
      addEventListener(tipo, fn) { (this.oids ??= {})[tipo] = fn; },
      get selectedOptions() { return this.children.filter(o => String(o.value) === String(this.value)); },
    };
    nodes.push(no);
    return no;
  };
  const article = {};
  const alvo = { matches: () => false, closest: sel => sel === 'article' ? article : alvo };
  class Element {}
  const alvoClique = Object.assign(new Element(), {
    closest: sel => sel.includes('article') ? article : alvo,
  });
  const context = {
    window: {},
    Element,
    CSSStyleSheet: class { replaceSync() {} },
    getComputedStyle: () => ({ backgroundColor: 'rgb(0, 0, 0)' }),
    Option: class { constructor(texto, valor) { this.text = texto; this.value = valor; } },
    document: {
      createElement: criarNo,
      createElementNS: (_, tag) => criarNo(tag),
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
    clearTimeout: () => {},
    setTimeout: () => 0,
  };
  vm.runInNewContext(readFileSync('extension/capturar.js', 'utf8'), context);
  return { alvo, context, enviados, noBody, nodes, clique: () => context.document.listener({ target: alvoClique }) };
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

for (const escolha of ['Manter no Acervo', 'Remover do Acervo', 'ignorar', 'refavoritar']) {
  test('ao desfavoritar um post salvo permite ' + escolha, async () => {
    const { context, alvo, clique, nodes, enviados } = simular({ capturar: true });
    alvo.matches = () => true;
    let expirar;
    context.setTimeout = (fn, ms) => { if (ms === 8000) expirar = fn; };
    context.chrome.runtime.sendMessage = async msg => {
      enviados.push(msg.tipo);
      return { existente: true, categorias: [], removido: true };
    };
    await clique();
    const painel = nodes.find(n => n.role === 'status');
    if (escolha === 'ignorar') expirar();
    else if (escolha === 'refavoritar') {
      alvo.matches = () => false;
      await clique();
      expect(nodes.some(n => n.textContent === 'Atualizar categoria')).toBe(true);
    } else await nodes.find(n => n.textContent === escolha).oids.click();
    if (escolha !== 'Remover do Acervo') expect(painel.removido).toBe(true);
    expect(enviados).toEqual(['consultar', ...(
      escolha === 'Remover do Acervo' ? ['remover'] : escolha === 'refavoritar' ? ['previa'] : []
    )]);
  });
}

test('desfavoritar cancela a contagem e aguarda um envio já iniciado', async () => {
  const { context, alvo, clique, enviados, nodes } = simular({ capturar: true });
  let contando = false;
  context.setInterval = () => { contando = true; return 1; };
  context.clearInterval = id => { if (id === 1) contando = false; };
  await clique();
  expect(contando).toBe(true);
  alvo.matches = () => true;
  await clique();
  expect(contando).toBe(false);
  expect(enviados.map(m => m.tipo)).toEqual(['previa', 'consultar']);
  expect(nodes.filter(n => n.role === 'status' && !n.removido)).toHaveLength(0);
  alvo.matches = () => false;
  await clique();
  let concluir;
  context.chrome.runtime.sendMessage = msg => msg.tipo === 'enviar'
    ? new Promise(resolve => { concluir = resolve; }) : { existente: true };
  nodes.filter(n => n.textContent === 'Salvar').at(-1).oids.click();
  alvo.matches = () => true;
  const consulta = clique();
  await Bun.sleep(0);
  expect(nodes.some(n => n.textContent === 'Remover do Acervo')).toBe(false);
  concluir({ criado: 1 });
  await consulta;
  expect(nodes.some(n => n.textContent === 'Remover do Acervo')).toBe(true);
});

test('prévia atrasada não inicia salvamento após desfavoritar', async () => {
  const { context, alvo, clique, nodes } = simular({ capturar: true });
  let concluir;
  context.chrome.runtime.sendMessage = msg => msg.tipo === 'previa'
    ? new Promise(resolve => { concluir = resolve; }) : { existente: false };
  const previa = clique();
  await Bun.sleep(0);
  alvo.matches = () => true;
  await clique();
  concluir({ categorias: [] });
  await previa;
  expect(nodes.some(n => n.tag === 'select')).toBe(false);
});

test('ao desfavoritar um post salvo permite só mudar a categoria', async () => {
  const { context, alvo, clique, nodes } = simular({ capturar: true });
  alvo.matches = () => true;
  const mensagens = [];
  let prazoAtivo = false;
  context.setTimeout = () => { prazoAtivo = true; return 1; };
  context.clearTimeout = () => { prazoAtivo = false; };
  context.setInterval = () => { throw new Error('Mudar a categoria não deve iniciar contagem'); };
  context.chrome.runtime.sendMessage = async msg => {
    mensagens.push(msg);
    return msg.tipo === 'enviar' ? { atualizado: 1 }
      : { existente: true, categoria_id: 7, categorias: [{ id: 7, nome: 'Design' }, { id: 8, nome: 'IA' }] };
  };
  await clique();
  await nodes.find(n => n.textContent === 'Mudar categoria').oids.click();
  expect(prazoAtivo).toBe(false);
  const seletor = nodes.find(n => n.tag === 'select');
  expect(seletor).toMatchObject({ value: 7, focado: true });
  seletor.value = 8;
  await nodes.find(n => n.textContent === 'Atualizar categoria').oids.click();
  expect(mensagens.map(m => m.tipo)).toEqual(['consultar', 'previa', 'enviar']);
  expect(mensagens[2].itens[0]).toMatchObject({ categoria_id: 8, confirmado: true });
});

test('mudar a categoria não salva de novo um post removido em outro aparelho', async () => {
  const { context, alvo, clique, nodes } = simular({ capturar: true });
  alvo.matches = () => true;
  context.chrome.runtime.sendMessage = async msg => ({ existente: msg.tipo === 'consultar', categorias: [] });
  await clique();
  await nodes.find(n => n.textContent === 'Mudar categoria').oids.click();
  expect(nodes.some(n => n.tag === 'select')).toBe(false);
  expect(nodes.some(n => n.textContent === 'O post já estava fora do Acervo.')).toBe(true);
});
