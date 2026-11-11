// Envia itens para a galeria. Só este arquivo lê o token.
async function enviar(itens, origem) {
  const { base, token } = await chrome.storage.local.get(['base', 'token']);
  if (!base || !token) return { erro: 'Falta configurar a extensão. Abra as opções e informe o endereço da galeria e o token.', configurar: true };
  let r;
  try {
    r = await fetch(`${base}/api/links`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
      body: JSON.stringify({ itens, origem }),
    });
  } catch (e) {
    return { erro: `Não foi possível falar com a galeria em ${base}. Confira se ela está ligada e se o endereço está certo.` };
  }
  const corpo = await r.json().catch(() => ({}));
  if (r.status === 401) return { erro: 'A galeria recusou o token. Copie o token atual na página Conexões e cole nas opções.', configurar: true };
  if (!r.ok) return { erro: corpo.erro || `A galeria respondeu com erro (${r.status}). Tente de novo.` };
  return corpo;
}

chrome.runtime.onMessage.addListener((msg, _remetente, responder) => {
  if (msg?.tipo !== 'enviar') return false;
  enviar(msg.itens, msg.origem).then(responder);
  return true; // resposta assíncrona
});
