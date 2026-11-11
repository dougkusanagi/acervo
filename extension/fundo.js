// Fala com a galeria. Só este arquivo lê o token.
async function chamar(caminho, corpo) {
  const { base, token } = await chrome.storage.local.get(['base', 'token']);
  if (!base || !token) return { erro: 'Falta configurar a extensão. Abra as opções e informe o endereço da galeria e o token.', configurar: true };
  let r;
  try {
    r = await fetch(`${base}${caminho}`, {
      method: 'POST',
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

chrome.runtime.onMessage.addListener((msg, _remetente, responder) => {
  if (msg?.tipo === 'enviar') chamar('/api/links', { itens: msg.itens, origem: msg.origem }).then(responder);
  else if (msg?.tipo === 'conhecidos') chamar('/api/x/conhecidos', {}).then(responder);
  else if (msg?.tipo === 'previa') chamar('/api/previa', msg.item).then(responder); // lê e sugere categoria, sem salvar
  else return false;
  return true; // resposta assíncrona
});
