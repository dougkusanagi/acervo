importScripts('x-api.js', 'x-importacao.js');

// Fala com a galeria. Só este arquivo lê o token.
async function chamar(caminho, corpo, limiteMs) {
  const { base, token } = await chrome.storage.local.get(['base', 'token']);
  if (!base || !token) return { erro: 'A extensão ainda não está conectada. Abra a página Conexões da galeria e clique em Conectar extensão.', configurar: true };
  let r;
  try {
    r = await fetch(`${base}${caminho}`, {
      method: 'POST',
      ...(limiteMs ? { signal: AbortSignal.timeout(limiteMs) } : {}),
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify(corpo),
    });
  } catch (e) {
    return { erro: `Não foi possível falar com a galeria em ${base}. Confira se ela está ligada e se o endereço está certo.` };
  }
  const resposta = await r.json().catch(() => ({}));
  if (r.status === 401) return { erro: 'A conexão com a galeria não vale mais. Abra a página Conexões da galeria e clique em Conectar extensão.', configurar: true };
  if (!r.ok) return { erro: resposta.erro || `A galeria respondeu com erro (${r.status}). Tente de novo.` };
  return resposta;
}

// A página Conexões entrega o token; o endereço vem do navegador, e não da página.
function galeriaDe(remetente) {
  if (remetente.id !== chrome.runtime.id || !remetente.tab || remetente.frameId !== 0) return null;
  try {
    const url = new URL(remetente.url);
    return ['localhost', '127.0.0.1'].includes(url.hostname) && url.pathname === '/conexoes' ? url.origin : null;
  } catch (e) { return null; }
}

async function testar(base, token) {
  const r = await fetch(`${base}/api/ping`, { headers: { Authorization: `Bearer ${token}` }, signal: AbortSignal.timeout(10000) });
  return r.status;
}

async function conectar(origem, token) {
  if (typeof token !== 'string' || !token) return { erro: 'A galeria não informou o token. Recarregue esta página e tente de novo.' };
  let status;
  try { status = await testar(origem, token); }
  catch (e) { return { erro: 'Não foi possível falar com a galeria. Confira se ela está ligada e tente de novo.' }; }
  if (status === 401) return { erro: 'O token desta página não vale mais. Recarregue a página e tente de novo.' };
  if (status !== 200) return { erro: `A galeria respondeu com erro (${status}). Tente de novo.` };
  await chrome.storage.local.set({ base: origem, token });
  return { ok: true };
}

async function estadoConexao(origem) {
  const { base, token } = await chrome.storage.local.get(['base', 'token']);
  if (!base || !token) return { conectada: false };
  // localhost e 127.0.0.1 são o mesmo computador: testa o endereço salvo e não pede para conectar de novo.
  const local = (u) => u.replace('//127.0.0.1', '//localhost');
  if (local(base) !== local(origem)) return { conectada: false, outra: base };
  try { return { conectada: await testar(base, token) === 200 }; } catch (e) { return { conectada: false }; }
}

chrome.runtime.onMessage.addListener((msg, remetente, responder) => {
  if (msg?.tipo === 'x-captura') {
    AcervoImportacao.capturar(msg, remetente).then(() => responder({ ok: true }), () => responder({ ok: false }));
    return true;
  }
  if (msg?.tipo?.startsWith('x-importacao-')) {
    // Só páginas da própria extensão podem controlar o processamento ou consultar seu estado.
    if (remetente.id !== chrome.runtime.id || !remetente.url?.startsWith(chrome.runtime.getURL(''))) return false;
    const acoes = {
      'x-importacao-status': () => AcervoImportacao.status(),
      'x-importacao-iniciar': () => AcervoImportacao.iniciar(),
      'x-importacao-reiniciar': () => AcervoImportacao.iniciar(true),
      'x-importacao-pausar': async () => { await AcervoImportacao.pausar(); return AcervoImportacao.status(); },
    };
    const acao = acoes[msg.tipo];
    if (!acao) return false;
    acao().then(responder, () => responder({ erro: 'Não foi possível atualizar a importação. Abra a extensão novamente.' }));
    return true;
  }
  if (msg?.tipo === 'conectar' || msg?.tipo === 'conexao-status') {
    const origem = galeriaDe(remetente);
    if (!origem) return false;
    const feito = msg.tipo === 'conectar' ? conectar(origem, msg.token) : estadoConexao(origem);
    feito.then(responder, () => responder({ erro: 'A extensão não conseguiu concluir a conexão. Tente de novo.' }));
    return true;
  }
  if (msg?.tipo === 'enviar') chamar('/api/links', { itens: msg.itens, origem: msg.origem }).then(responder);
  else if (msg?.tipo === 'consultar' || msg?.tipo === 'remover') chamar('/api/x/' + msg.tipo, { url: msg.url }).then(responder);
  else if (msg?.tipo === 'conhecidos') chamar('/api/x/conhecidos', {}).then(responder);
  else if (msg?.tipo === 'previa') chamar('/api/previa', msg.item).then(responder); // lê e sugere categoria, sem salvar
  else return false;
  return true; // resposta assíncrona
});
