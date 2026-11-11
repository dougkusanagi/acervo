const el = (id) => document.getElementById(id);
const estado = (texto, erro) => { el('estado').textContent = texto; el('estado').className = erro ? 'erro' : ''; };

// Roda na página: lê o que a galeria precisa para montar o cartão.
function lerPagina() {
  const meta = (n) => document.querySelector(`meta[property="${n}"], meta[name="${n}"]`)?.content?.trim() || '';
  const post = location.hostname === 'x.com' && location.pathname.match(/\/status\/(\d+)/);
  if (post && typeof extrairPost === 'function') {
    for (const article of document.querySelectorAll('article[data-testid="tweet"]')) {
      const lido = extrairPost(article);
      if (lido?.url.endsWith(`/status/${post[1]}`)) return lido;
    }
  }
  return {
    url: meta('og:url').startsWith('http') && location.hostname !== 'x.com' ? meta('og:url') : location.href,
    titulo: meta('og:title') || document.title,
    texto: meta('og:description') || meta('description') || String(getSelection()).slice(0, 2000),
    autor: meta('author') || meta('og:site_name'),
    imagem: meta('og:image'),
    publicado_em: meta('article:published_time'),
  };
}

async function abaAtual() {
  const [aba] = await chrome.tabs.query({ active: true, currentWindow: true });
  return aba;
}

el('salvar').addEventListener('click', async () => {
  el('salvar').disabled = true;
  estado('Salvando…');
  const aba = await abaAtual();
  if (!/^https?:/.test(aba?.url || '')) {
    el('salvar').disabled = false;
    return estado('Esta página não tem um endereço que possa ser salvo.', true);
  }
  let item = { url: aba.url, titulo: aba.title || '' };
  try {
    const [r] = await chrome.scripting.executeScript({ target: { tabId: aba.id }, files: ['extrair.js'] })
      .then(() => chrome.scripting.executeScript({ target: { tabId: aba.id }, func: lerPagina }));
    if (r?.result?.url) item = r.result;
  } catch (e) { /* página protegida pelo navegador: salva só endereço e título */ }
  const r = await chrome.runtime.sendMessage({ tipo: 'enviar', itens: [item], origem: 'extensao' });
  el('salvar').disabled = false;
  if (!r || r.erro) return estado(r?.erro || 'A extensão não respondeu. Tente de novo.', true);
  if (r.invalido) return estado('A galeria não aceitou este endereço.', true);
  estado(r.existente ? 'Esta página já está na galeria.' : 'Página salva. A galeria vai escolher a categoria.');
});

el('importar').addEventListener('click', async () => {
  const aba = await abaAtual();
  try {
    await chrome.scripting.executeScript({ target: { tabId: aba.id }, files: ['extrair.js', 'importar.js'] });
    window.close();
  } catch (e) {
    estado('Não foi possível iniciar a importação nesta aba. Recarregue a página do X e tente de novo.', true);
  }
});

el('opcoes').addEventListener('click', (e) => { e.preventDefault(); chrome.runtime.openOptionsPage(); });
el('abrir').addEventListener('click', async (e) => {
  e.preventDefault();
  const { base } = await chrome.storage.local.get('base');
  if (base) chrome.tabs.create({ url: base }); else chrome.runtime.openOptionsPage();
});

(async () => {
  const aba = await abaAtual();
  let url;
  try { url = new URL(aba?.url || ''); } catch (e) { return; }
  if (url.hostname === 'x.com' && url.pathname.startsWith('/i/bookmarks')) {
    el('importar').hidden = false;
    el('importar').className = 'principal';
    el('salvar').hidden = true;
  }
  const { base, token } = await chrome.storage.local.get(['base', 'token']);
  if (!base || !token) estado('Falta configurar a extensão. Abra as opções.', true);
})();
