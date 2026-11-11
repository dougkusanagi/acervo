import { test, expect } from 'bun:test';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

test.each([false, true, "cache"])('pausa e retoma sem voltar ao início (duplicados: %s)', async (duplicados) => {
  const esperas = [];
  let extraidos = 0;
  let enviados = 0;
  const nodes = [];
  let resets = 0;
  let attempts = 0;
  const context = {
    document: {
      createElement() {
        const node = { style: {}, setAttribute() {}, append() {}, remove() {}, addEventListener(event, fn) { this.listener = fn; } };
        nodes.push(node);
        return node;
      },
      body: { append() {} },
      querySelectorAll: () => [{ url: `https://x.com/a/status/${attempts + 1}` }],
    },
    acervoUrlPost: post => post.url,
    extrairPost: post => { extraidos++; return { ...post }; },
    chrome: { runtime: { sendMessage: async msg => {
      if (msg.tipo === 'conhecidos') return { links: duplicados === 'cache' ? [1, 2, 3].map(id => ({url: `https://x.com/a/status/${id}`, removido: id === 2})) : [] };
      enviados++;
      return duplicados ? { existente: 1 } : { criado: 1 };
    } } },
    window: { scrollTo() { resets++; }, scrollBy() {}, innerHeight: 800 },
    Math,
    setTimeout(fn, ms) { esperas.push(ms); queueMicrotask(fn); },
  };
  context.document.createElement = new Proxy(context.document.createElement, {
    apply(target, receiver, args) {
      const node = Reflect.apply(target, receiver, args);
      Object.defineProperty(node, 'onclick', { set(fn) {
        if (!fn) return;
        if (node.textContent === 'Tentar continuar') {
          queueMicrotask(() => {
            attempts++;
            if (attempts === 2) nodes[3].listener();
            fn();
          });
        }
      }});
      return node;
    },
  });
  await vm.runInNewContext(readFileSync('extension/importar.js', 'utf8'), context);
  expect(attempts).toBe(2);
  expect(esperas.includes(300)).toBe(Boolean(duplicados));
  if (duplicados === "cache") {
    expect(extraidos).toBe(0);
    expect(enviados).toBe(0);
    expect(nodes[2].textContent).toContain("1 você já tinha removido");
  }
  expect(resets).toBe(1);
  expect(nodes[2].textContent).toContain('Importação parada.');
  expect(nodes[2].textContent).not.toContain('concluída');
  expect(context.window.__acervoImportando).toBe(false);
});
