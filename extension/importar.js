// Importa os itens salvos do X: rola a lista até o fim e envia cada post para a galeria.
(async () => {
  if (window.__acervoImportando) return;
  window.__acervoImportando = true;

  const LOTE = 40;
  const PARADAS_SEM_NOVOS = 8; // voltas sem posts novos antes de considerar que a lista acabou
  const espera = (ms) => new Promise((r) => setTimeout(r, ms));

  const painel = document.createElement('div');
  painel.setAttribute('role', 'status');
  painel.style.cssText =
    'position:fixed;right:16px;bottom:16px;z-index:99999;width:min(340px,calc(100vw - 32px));padding:14px 16px;' +
    'border-radius:14px;background:#1d1b16;color:#fffdf8;font:14px/1.45 system-ui,sans-serif;box-shadow:0 8px 30px rgba(0,0,0,.4)';
  const titulo = document.createElement('strong');
  titulo.textContent = 'Acervo';
  const texto = document.createElement('p');
  texto.style.margin = '6px 0 10px';
  const botao = document.createElement('button');
  botao.type = 'button';
  botao.textContent = 'Parar';
  botao.style.cssText = 'font:inherit;font-weight:600;padding:8px 14px;border-radius:8px;border:1px solid #fffdf8;background:none;color:inherit;cursor:pointer';
  painel.append(titulo, texto, botao);
  document.body.append(painel);

  let parar = false;
  botao.addEventListener('click', () => { parar = true; });
  const encerrar = (mensagem) => {
    texto.textContent = mensagem;
    botao.textContent = 'Fechar';
    botao.onclick = () => painel.remove();
    window.__acervoImportando = false;
  };

  const vistos = new Set();
  let fila = [];
  const soma = { criado: 0, existente: 0, ignorado: 0 };

  async function enviarFila() {
    while (fila.length) {
      const lote = fila.slice(0, LOTE);
      const r = await chrome.runtime.sendMessage({ tipo: 'enviar', itens: lote, origem: 'x_salvos' });
      if (!r || r.erro) throw new Error(r?.erro || 'A extensão não respondeu. Recarregue a página e tente de novo.');
      fila = fila.slice(lote.length);
      soma.criado += r.criado || 0;
      soma.existente += (r.existente || 0);
      soma.ignorado += r.ignorado || 0;
    }
  }

  const resumo = () =>
    `${vistos.size} posts lidos: ${soma.criado} novos na galeria, ${soma.existente} já estavam lá` +
    (soma.ignorado ? `, ${soma.ignorado} você já tinha removido` : '') + '.';

  try {
    window.scrollTo(0, 0);
    await espera(800);
    let semNovos = 0;
    while (!parar && semNovos < PARADAS_SEM_NOVOS) {
      const antes = vistos.size;
      for (const article of document.querySelectorAll('article[data-testid="tweet"]')) {
        const post = extrairPost(article);
        if (!post || vistos.has(post.url)) continue;
        post.ordem = vistos.size; // mantém na galeria a ordem da lista do X
        vistos.add(post.url);
        fila.push(post);
      }
      if (fila.length >= LOTE) await enviarFila();
      semNovos = vistos.size === antes ? semNovos + 1 : 0;
      texto.textContent = `Lendo seus itens salvos… ${resumo()} Deixe esta aba aberta e visível.`;
      window.scrollBy(0, window.innerHeight * 1.5);
      await espera(1200 + Math.random() * 800); // ritmo de leitura humana, sem sobrecarregar o X
    }
    await enviarFila();
    if (!vistos.size) encerrar('Nenhum post encontrado nesta página. Confira se você entrou no X e se a lista de itens salvos aparece.');
    else encerrar(`${parar ? 'Importação parada.' : 'Importação concluída.'} ${resumo()} A galeria está escolhendo as categorias.`);
  } catch (e) {
    encerrar(`A importação parou. ${e.message} ${resumo()} Você pode importar de novo: nada é duplicado.`);
  }
})();
