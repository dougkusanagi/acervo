const el = (id) => document.getElementById(id);
const estado = (texto, erro) => { el('estado').textContent = texto; el('estado').className = erro ? 'erro' : ''; };

// Roda na página: lê o que a galeria precisa para montar o cartão.
function lerPagina() {
  const meta = (n) => document.querySelector(`meta[property="${n}"], meta[name="${n}"]`)?.content?.trim() || '';
  const post = location.hostname === 'x.com' && location.pathname.match(/\/status\/(\d+)/);
  if (post && typeof extrairPost === 'function') {
    for (const article of document.querySelectorAll('article')) {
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

let item; // página lida, pronta para salvar
let sugerida; // prévia devolvida pela galeria

// Ao abrir: lê a página e pede a categoria sugerida. Nada é salvo antes do clique em "Salvar".
async function prever() {
  const aba = await abaAtual();
  if (!/^https?:/.test(aba?.url || '')) { el('salvar-pagina').hidden = true; return; }
  estado('Lendo a página e escolhendo a categoria…');
  item = { url: aba.url, titulo: aba.title || '' };
  try {
    const [r] = await chrome.scripting.executeScript({ target: { tabId: aba.id }, files: ['extrair.js'] })
      .then(() => chrome.scripting.executeScript({ target: { tabId: aba.id }, func: lerPagina }));
    if (r?.result?.url) item = r.result;
  } catch (e) { /* página protegida pelo navegador: salva só endereço e título */ }
  const p = await chrome.runtime.sendMessage({ tipo: 'previa', item });
  if (!p || p.erro) return estado(p?.erro || 'A extensão não respondeu. Tente de novo.', true);
  if (p.existente) el('salvar').textContent = 'Atualizar categoria';
  sugerida = p;
  el('titulo').textContent = p.titulo || p.texto || p.url;
  el('categoria').replaceChildren(new Option('Sem categoria', ''), ...p.categorias.map((c) => new Option(c.nome, c.id)));
  el('categoria').value = p.categoria_id ?? '';
  const opcoes = (p.sugestoes || []).map((s) => {
    const b = document.createElement('button');
    b.type = 'button';
    b.textContent = s.nome;
    b.value = s.id;
    b.addEventListener('click', () => { el('categoria').value = s.id; marcarOpcao(); });
    return b;
  });
  el('opcoes-categoria').replaceChildren(...opcoes);
  el('opcoes-categoria').hidden = !opcoes.length;
  marcarOpcao();
  el('sugestao').textContent = p.existente ? 'Já está no Acervo. Você pode trocar a categoria.' : p.categoria_id
    ? `Sugestão do modelo, com ${Math.round(p.confianca * 100)}% de certeza.`
    : (p.aviso || 'O modelo não sugeriu categoria para esta página.');
  el('previa').hidden = false;
  el('salvar').disabled = false;
  estado('');
  (opcoes[0] || el('categoria')).focus();
}

function marcarOpcao() {
  for (const b of el('opcoes-categoria').children) b.setAttribute('aria-pressed', String(b.value === el('categoria').value));
}
el('categoria').addEventListener('change', marcarOpcao);

el('salvar').addEventListener('click', async () => {
  el('salvar').disabled = true;
  estado('Salvando…');
  const dados = { ...item, titulo: sugerida.titulo, texto: sugerida.texto, autor: sugerida.autor, imagem: sugerida.imagem,
    publicado_em: sugerida.publicado_em, aviso: sugerida.aviso, categoria_id: el('categoria').value, confirmado: true };
  const r = await chrome.runtime.sendMessage({ tipo: 'enviar', itens: [dados], origem: 'extensao' });
  if (!r || r.erro) { el('salvar').disabled = false; return estado(r?.erro || 'A extensão não respondeu. Tente de novo.', true); }
  if (r.invalido) return estado('Confira o endereço e a categoria escolhida.', true);
  el('previa').hidden = true;
  estado(r.atualizado ? 'Categoria atualizada.' : r.existente ? 'Esta página já está na galeria.' : 'Página salva na galeria.');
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

let atualizandoImportacao = false;
let erroImportacao = '';
async function atualizarImportacao() {
  if (atualizandoImportacao) return;
  atualizandoImportacao = true;
  try {
    const r = await chrome.runtime.sendMessage({ tipo: 'x-importacao-status' });
    if (!r || r.erro) throw new Error(r?.erro || 'Não foi possível consultar a importação. Abra a extensão novamente.');
    const mensagens = {
      novo: r.sessao
        ? 'Pronta para importar. Depois de iniciar, você pode trocar ou fechar a aba do X; mantenha o Brave aberto.'
        : 'Abra os itens salvos no X e recarregue a página uma vez para conectar sua sessão. Depois inicie aqui.',
      rodando: 'Importando em segundo plano. Você pode fechar a aba do X; mantenha o Brave aberto.',
      pausado: r.mensagem || 'Importação pausada. Seu progresso está salvo.',
      concluido: 'O X confirmou o fim da lista. Os posts foram enviados; a classificação continua no Acervo.',
    };
    const mensagem = erroImportacao || mensagens[r.status] || 'Abra a extensão novamente para conferir a importação.';
    if (el('x-estado').textContent !== mensagem) el('x-estado').textContent = mensagem;
    el('x-contagem').hidden = r.status === 'novo';
    el('x-contagem').textContent = `${r.lidos || 0} posts lidos · ${r.criado || 0} novos · ${r.existente || 0} já importados · ${r.ignorado || 0} removidos`;
    el('x-iniciar').hidden = r.status === 'rodando';
    el('x-iniciar').disabled = false;
    el('x-iniciar').textContent = r.status === 'pausado' ? 'Retomar importação' : r.status === 'concluido' ? 'Buscar novos itens salvos' : 'Importar em segundo plano';
    el('x-pausar').hidden = r.status !== 'rodando';
    el('x-reiniciar').disabled = r.status === 'rodando';
  } catch (e) {
    el('x-estado').textContent = e.message;
  } finally { atualizandoImportacao = false; }
}
for (const [id, acao] of [['x-iniciar', 'iniciar'], ['x-pausar', 'pausar'], ['x-reiniciar', 'reiniciar']]) {
  el(id).addEventListener('click', async () => {
    el(id).disabled = true;
    erroImportacao = '';
    try {
      const r = await chrome.runtime.sendMessage({ tipo: `x-importacao-${acao}` });
      if (!r || r.erro) throw new Error(r?.erro || 'A extensão não respondeu. Tente novamente.');
      await atualizarImportacao();
    } catch (e) { erroImportacao = e.message; el('x-estado').textContent = e.message; }
    finally { el(id).disabled = false; }
  });
}
atualizarImportacao();
setInterval(atualizarImportacao, 2000);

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
  if (url.hostname === 'x.com' && /^\/i\/(history|bookmarks)(\/|$)/.test(url.pathname)) {
    el('importar').hidden = false;
    el('salvar-pagina').hidden = true;
    return;
  }
  prever();
})();
