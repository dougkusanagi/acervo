const el = (id) => document.getElementById(id);
const estado = (texto, erro) => { el('estado').textContent = texto; el('estado').className = erro ? 'erro' : ''; };

chrome.storage.local.get(['base', 'token', 'capturar']).then(({ base, token, capturar }) => {
  el('capturar').checked = capturar !== false;
  el('base').value = base || '';
  el('token').value = token || '';
  if (base) el('conexoes').href = `${base}/conexoes`;
});

el('form').addEventListener('submit', async (e) => {
  e.preventDefault();
  let base;
  try { base = new URL(el('base').value.trim()).origin; } catch (err) { return estado('O endereço da galeria não é válido.', true); }
  const token = el('token').value.trim();
  el('salvar').disabled = true;
  estado('Testando a conexão…');
  try {
    const r = await fetch(`${base}/api/ping`, { headers: { Authorization: `Bearer ${token}` } });
    if (r.status === 401) estado('A galeria respondeu, mas recusou o token. Ele não é a sua senha: abra a página Conexões da galeria e clique em Conectar extensão.', true);
    else if (!r.ok) estado(`A galeria respondeu com erro (${r.status}). Confira o endereço.`, true);
    else {
      await chrome.storage.local.set({ base, token, capturar: el('capturar').checked });
      el('base').value = base;
      estado('Conexão confirmada. As opções foram salvas.');
    }
  } catch (err) {
    estado(`Não foi possível falar com a galeria em ${base}. Confira se ela está ligada e se o endereço está certo.`, true);
  }
  el('salvar').disabled = false;
});
