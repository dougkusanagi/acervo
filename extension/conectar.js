// Na página Conexões da galeria: mostra o estado da extensão e a conecta com um clique.
(() => {
  const estado = document.getElementById('ext-estado');
  const botao = document.getElementById('ext-conectar');
  const token = document.getElementById('c-token');
  if (!estado || !botao || !token) return; // outra página, ou uma galeria de versão anterior

  const mostrar = (texto, tipo) => { estado.textContent = texto; estado.className = `aviso aviso-${tipo}`; };
  // Depois de atualizar a extensão, este script antigo perde o contato com ela e a chamada lança.
  const pedir = async (tipo, dados) => {
    try { return (await chrome.runtime.sendMessage({ tipo, ...dados })) || {}; }
    catch (e) { return { erro: 'A extensão foi atualizada. Recarregue esta página e tente de novo.' }; }
  };

  const conectada = () => {
    mostrar('A extensão está conectada a esta galeria.', 'ok');
    botao.hidden = true;
  };

  botao.addEventListener('click', async (e) => {
    if (!e.isTrusted || botao.disabled) return; // só um clique de verdade troca a conexão
    botao.disabled = true;
    mostrar('Conectando a extensão…', 'info');
    const r = await pedir('conectar', { token: token.value });
    botao.disabled = false;
    if (r.ok) conectada();
    else mostrar(r.erro || 'A extensão não respondeu. Recarregue esta página e tente de novo.', 'erro');
  });

  pedir('conexao-status').then((r) => {
    document.getElementById('ext-instalar')?.removeAttribute('open');
    if (r.conectada) return conectada();
    botao.hidden = Boolean(r.erro);
    if (r.erro) mostrar(r.erro, 'erro');
    else if (r.outra) mostrar(`A extensão está conectada a outra galeria (${r.outra}). Clique abaixo para usar esta.`, 'info');
    else mostrar('A extensão está instalada, mas ainda não está conectada a esta conta.', 'info');
  });
})();
