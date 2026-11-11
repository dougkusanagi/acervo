// Importa os itens salvos do X: rola a lista até o fim e envia cada post para a galeria.
(async () => {
  if (window.__acervoImportando) return;
  window.__acervoImportando = true;

  const LOTE = 40;
  const PARADAS_SEM_NOVOS = 8; // voltas sem posts novos antes de oferecer uma nova tentativa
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
  let somenteConhecidos = false;
  const soma = { criado: 0, existente: 0, ignorado: 0 };

  async function enviarFila() {
    while (fila.length) {
      const lote = fila.slice(0, LOTE);
      const r = await chrome.runtime.sendMessage({ tipo: 'enviar', itens: lote, origem: 'x_salvos' });
      if (!r || r.erro) throw new Error(r?.erro || 'A extensão não respondeu. Recarregue a página e tente de novo.');
      fila = fila.slice(lote.length);
      somenteConhecidos = (r.existente || 0) + (r.ignorado || 0) === lote.length;
      soma.criado += r.criado || 0;
      soma.existente += (r.existente || 0);
      soma.ignorado += r.ignorado || 0;
    }
  }

  const resumo = () =>
    `${vistos.size} posts lidos: ${soma.criado} novos na galeria, ${soma.existente} já estavam lá` +
    (soma.ignorado ? `, ${soma.ignorado} você já tinha removido` : '') + '.';

  try {
    texto.textContent = 'Consultando os posts já importados…';
    const resposta = await chrome.runtime.sendMessage({ tipo: 'conhecidos' }).catch(() => null);
    // Servidores antigos ou indisponíveis mantêm a deduplicação normal no envio.
    const conhecidos = new Map((Array.isArray(resposta?.links) ? resposta.links : []).map(p => [p.url, p.removido]));
    window.scrollTo(0, 0);
    await espera(800);
    let semNovos = 0;
    while (!parar) {
      const antes = vistos.size;
      let novos = false;
      for (const article of document.querySelectorAll('article[data-testid="tweet"]')) {
        const url = acervoUrlPost(article);
        if (!url || vistos.has(url)) continue;
        if (conhecidos.has(url)) {
          vistos.add(url);
          soma[conhecidos.get(url) ? 'ignorado' : 'existente']++;
          continue;
        }
        const post = extrairPost(article);
        if (!post || vistos.has(post.url)) continue;
        post.ordem = vistos.size; // mantém na galeria a ordem da lista do X
        vistos.add(post.url);
        fila.push(post);
        novos = true;
      }
      if (fila.length >= LOTE || (somenteConhecidos && fila.length)) await enviarFila();
      if (novos) somenteConhecidos = false;
      else if (vistos.size > antes && !fila.length) somenteConhecidos = true;
      semNovos = vistos.size === antes ? semNovos + 1 : 0;
      texto.textContent = `${somenteConhecidos ? 'Avançando pelos posts já importados…' : 'Lendo seus itens salvos…'} ${resumo()} Mantenha a aba aberta.`;
      if (semNovos >= PARADAS_SEM_NOVOS) {
        await enviarFila();
        texto.textContent = `O X não carregou novos posts. ${resumo()} Isso não confirma o fim da lista. Role a página ou tente continuar.`;
        const continuar = document.createElement('button');
        continuar.type = 'button';
        continuar.textContent = 'Tentar continuar';
        continuar.style.cssText = botao.style.cssText;
        painel.append(continuar);
        await new Promise((resolve) => {
          continuar.onclick = resolve;
          botao.onclick = resolve;
        });
        continuar.remove();
        botao.onclick = null;
        semNovos = 0;
        if (parar) break;
        window.scrollBy(0, -window.innerHeight * 0.5);
        await espera(800);
      }
      // Passos menores mantêm sobreposição entre os posts lidos.
      window.scrollBy(0, window.innerHeight * 0.75);
      // Acelera apenas quando a galeria confirmou que todos os posts do lote já eram conhecidos.
      // Sem posts novos na página, volta a esperar o carregamento normal do X.
      await espera(somenteConhecidos && semNovos === 0 ? 300 : 1200 + Math.random() * 800);
    }
    await enviarFila();
    if (!vistos.size) encerrar('Nenhum post encontrado nesta página. Confira se você entrou no X e se a lista de itens salvos aparece.');
    else encerrar(`Importação parada. ${resumo()} A galeria está escolhendo as categorias.`);
  } catch (e) {
    encerrar(`A importação parou. ${e.message} ${resumo()} Você pode importar de novo: nada é duplicado.`);
  }
})();
