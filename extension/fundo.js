importScripts('x-api.js', 'x-importacao.js');

// Fala com a galeria. Só este arquivo lê o token.
async function chamar(caminho, corpo, limiteMs) {
  const { base, token } = await chrome.storage.local.get(['base', 'token']);
  if (!base || !token) return { erro: 'Falta configurar a extensão. Abra as opções e informe o endereço da galeria e o token.', configurar: true };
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
  if (r.status === 401) return { erro: 'A galeria recusou o token. Copie o token atual na página Conexões e cole nas opções.', configurar: true };
  if (!r.ok) return { erro: resposta.erro || `A galeria respondeu com erro (${r.status}). Tente de novo.` };
  return resposta;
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
  if (msg?.tipo === 'enviar') chamar('/api/links', { itens: msg.itens, origem: msg.origem }).then(responder);
  else if (msg?.tipo === 'conhecidos') chamar('/api/x/conhecidos', {}).then(responder);
  else if (msg?.tipo === 'previa') chamar('/api/previa', msg.item).then(responder); // lê e sugere categoria, sem salvar
  else return false;
  return true; // resposta assíncrona
});
