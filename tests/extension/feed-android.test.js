import { test, expect } from 'bun:test';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

const fonte = readFileSync('android/app/src/main/java/br/com/acervo/app/x/ImportadorX.kt', 'utf8');
const script = fonte.split('val SCRIPT_BOTAO_FEED_JS: String = """')[1].split('"""')[0];

test('feed Android abre uma modal por salvamento nos dois layouts e ignora remoções', () => {
  const posts = [];
  const listeners = [];
  const context = vm.createContext({
    window: { AcervoXBridge: { onSalvarPostFeed: url => posts.push(url) } },
    document: { addEventListener: (_, fn) => listeners.push(fn) },
    MutationObserver: class {},
    setInterval() {},
  });
  vm.runInContext(script, context);
  vm.runInContext(script, context);
  expect(listeners.length).toBe(1);
  for (const [atributo, acao, id] of [
    ['data-testid', 'bookmark', 1], ['data-testid', 'removeBookmark', 1],
    ['data-engagement-action', 'bookmark', 2], ['data-engagement-action', 'unbookmark', 2],
    ['data-testid', 'bookmark', 1],
  ]) {
    const link = { getAttribute: k => k === (id === 1 ? 'href' : 'data-href') ? '/a/status/' + id : null };
    const art = {
      querySelector: s => id === 1 && s.includes('a[href') ? link : null,
      closest: () => id === 2 ? link : null,
    };
    const target = { closest: s => s.includes(`[${atributo}="${acao}"]`) ? { closest: () => art } : null };
    listeners[0]({ target });
  }
  expect(posts).toEqual([1, 2, 1].map(id => 'https://x.com/a/status/' + id));
});
