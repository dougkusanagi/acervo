// Quando você salva um post no X (botão de itens salvos), oferece guardá-lo também no Acervo.
// Mostra a categoria sugerida pelo modelo; você pode trocar ou desistir antes de salvar.
(() => {
  if (window.__acervoCaptura) return;
  window.__acervoCaptura = true;
  const ESPERA = 8; // segundos até salvar sozinho com a categoria sugerida

  // Mesmas cores do dashboard. O shadow DOM impede que o CSS do X e o do painel se misturem.
  const CSS = `
    :host { all: initial; position: fixed; right: 16px; bottom: 16px; z-index: 99999; width: min(348px, calc(100vw - 32px));
      --superficie: #fffdf8; --tinta: #1d1b16; --apagado: #645f53; --linha: #ddd7c8; --suave: #f1ecdf;
      --destaque: #a83c18; --destaque-hover: #8f3112; --sobre-destaque: #fffdf8; --perigo: #a3231c; color-scheme: light; }
    :host([data-tema="escuro"]) { --superficie: #1e1c17; --tinta: #ece7da; --apagado: #a8a292; --linha: #5a5346; --suave: #2a2720;
      --destaque: #f2946b; --destaque-hover: #f7aa87; --sobre-destaque: #1d1b16; --perigo: #ff8f86; color-scheme: dark; }
    * { box-sizing: border-box; }
    .pilha { display: grid; gap: 12px; }
    .painel { position: relative; overflow: hidden; padding: 16px; border: 1px solid var(--linha); border-radius: 18px; background: var(--superficie); color: var(--tinta);
      font: 14px/1.45 system-ui, sans-serif; box-shadow: 0 16px 44px rgb(0 0 0 / .28); animation: entrar .24s cubic-bezier(.2, .8, .3, 1); }
    .topo { display: flex; align-items: center; gap: 8px; font: 600 17px/1.2 ui-serif, "Iowan Old Style", Palatino, Georgia, serif; }
    .marca { width: 24px; height: 24px; padding: 3px; border-radius: 7px; background: #a83c18; color: #fffdf8; flex: none; }
    p { margin: 0; overflow-wrap: anywhere; }
    .post { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 2; overflow: hidden; margin-top: 12px; padding-left: 12px; border-left: 3px solid var(--destaque); color: var(--apagado); font-size: 13px; }
    .post b { color: var(--tinta); font-weight: 600; }
    .texto { margin-top: 12px; }
    .painel[data-tom="ok"] .texto { font-weight: 600; }
    .painel[data-tom="erro"] .texto { color: var(--perigo); }
    button, select { min-height: 40px; border: 1px solid var(--linha); border-radius: 11px; background: none; color: inherit; font: inherit; }
    button { display: inline-flex; align-items: center; justify-content: center; gap: 8px; padding: 0 14px; font-weight: 600; cursor: pointer; transition: background-color .15s, border-color .15s; }
    button:hover { background: var(--suave); border-color: var(--apagado); }
    button svg { order: -1; width: 18px; height: 18px; flex: none; }
    button.cheio { background: var(--destaque); border-color: var(--destaque); color: var(--sobre-destaque); }
    button.cheio:hover { background: var(--destaque-hover); border-color: var(--destaque-hover); }
    button.discreto { border-color: transparent; color: var(--apagado); }
    button.discreto:hover { color: var(--tinta); background: var(--suave); }
    button.perigo { color: var(--perigo); }
    button:focus-visible, select:focus-visible { outline: 2px solid var(--destaque); outline-offset: 2px; }
    .acoes { display: grid; gap: 8px; margin-top: 16px; }
    .acoes button { justify-content: flex-start; }
    .rapidas { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 12px; }
    .rapidas button { min-height: 36px; border-radius: 999px; }
    select { display: block; width: 100%; margin-top: 12px; padding: 0 10px; background: var(--superficie); cursor: pointer; }
    .linha { display: flex; gap: 8px; margin-top: 12px; }
    .linha button { padding: 0 10px; white-space: nowrap; }
    .linha .cheio { flex: 1; }
    .barra { position: absolute; left: 0; bottom: 0; width: 100%; height: 3px; background: var(--destaque); transform-origin: left; }
    .barra.prazo { animation: esvaziar ${ESPERA}s linear forwards; }
    .barra.espera { width: 35%; animation: correr 1.1s ease-in-out infinite alternate; }
    @keyframes entrar { from { opacity: 0; transform: translateY(12px); } }
    @keyframes esvaziar { to { transform: scaleX(0); } }
    @keyframes correr { to { left: 65%; } }
    @media (prefers-reduced-motion: reduce) { .painel { animation: none; } .barra.espera { width: 100%; animation: none; opacity: .5; } .barra.prazo { animation-timing-function: steps(${ESPERA}); } }
  `;
  const ICONES = {
    marca: 'M6 3h12a1 1 0 0 1 1 1v16.5l-7-5-7 5V4a1 1 0 0 1 1-1Z',
    manter: 'm5 12.5 4.5 4.5L19 7.5',
    mudar: 'M3 12V4h8l9.5 9.5-7 7L3 12ZM7.5 8.5h.01',
    remover: 'M4 7h16M9 7V4h6v3M6.5 7l1 13h9l1-13',
  };
  function icone(nome) {
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    const traco = document.createElementNS('http://www.w3.org/2000/svg', 'path');
    for (const [k, v] of Object.entries({ viewBox: '0 0 24 24', fill: nome === 'marca' ? 'currentColor' : 'none', stroke: 'currentColor', 'stroke-width': '1.8', 'stroke-linecap': 'round', 'stroke-linejoin': 'round', 'aria-hidden': 'true' })) svg.setAttribute(k, v);
    traco.setAttribute('d', ICONES[nome]);
    svg.append(traco);
    return svg;
  }
  const no = (tag, classe, texto = '') => {
    const el = document.createElement(tag);
    el.className = classe;
    el.textContent = texto;
    return el;
  };

  // O X tem tema próprio, independente do sistema: siga o fundo da página.
  function paginaEscura() {
    const [r, g, b, a = 1] = (getComputedStyle(document.body).backgroundColor.match(/[\d.]+/g) || []).map(Number);
    return a && r !== undefined ? (r + g + b) / 3 < 128 : matchMedia('(prefers-color-scheme: dark)').matches;
  }

  let base, pilha;
  function criarPainel() {
    if (!base?.isConnected) {
      base = document.createElement('div');
      const raiz = base.attachShadow({ mode: 'open' });
      const folha = new CSSStyleSheet(); // não depende da política de estilos da página
      folha.replaceSync(CSS);
      raiz.adoptedStyleSheets = [folha];
      pilha = no('div', 'pilha');
      raiz.append(pilha);
      document.body.append(base);
    }
    base.setAttribute('data-tema', paginaEscura() ? 'escuro' : 'claro');
    const painel = no('div', 'painel');
    painel.setAttribute('role', 'status');
    pilha.append(painel);
    return painel;
  }
  const botao = (rotulo, classe = '', desenho) => {
    const b = no('button', classe, rotulo);
    b.type = 'button';
    if (desenho) b.append(icone(desenho));
    return b;
  };
  const pedir = async (msg) => {
    try { return (await chrome.runtime.sendMessage(msg)) || { erro: 'A extensão não respondeu. Recarregue a página.' }; }
    catch (e) { return { erro: 'A extensão foi atualizada. Recarregue esta página para voltar a salvar no Acervo.' }; }
  };

  const abertos = new Map();
  async function oferecer(post, desfavoritou) {
    const id = post.url.split('/').pop();
    const anterior = abertos.get(id);
    if (anterior?.desfavoritou === desfavoritou) return;
    anterior?.remover();
    let painel, relogio, prazo;
    const atual = () => abertos.get(id) === estado;
    const remover = () => {
      clearInterval(relogio);
      clearTimeout(prazo);
      painel?.remove();
      if (atual()) abertos.delete(id);
    };
    // Espere gravações já enviadas, mas descarte prévias e contagens antigas.
    const estado = { desfavoritou, remover, gravacao: anterior?.gravacao };
    abertos.set(id, estado);
    try {
      if ((await chrome.storage.local.get('capturar')).capturar === false) return remover();
    } catch {
      // pedir() avisa quando a extensão foi recarregada com a aba aberta.
    }
    if (estado.gravacao) await estado.gravacao;
    if (!atual()) return;
    painel = criarPainel();
    const topo = no('div', 'topo');
    const marca = icone('marca');
    marca.setAttribute('class', 'marca');
    topo.append(marca, no('span', '', 'Acervo'));
    const resumo = no('p', 'post');
    resumo.append(no('b', '', post.autor), ` ${post.texto}`);
    const texto = no('p', 'texto');
    const barra = no('div', 'barra');
    const montar = (mensagem, estadoBarra, ...conteudo) => {
      texto.textContent = mensagem;
      barra.className = `barra ${estadoBarra}`;
      painel.replaceChildren(topo, resumo, texto, ...conteudo, ...(estadoBarra ? [barra] : []));
    };
    montar(desfavoritou ? 'Consultando o Acervo…' : 'Lendo o post e escolhendo a categoria…', 'espera');
    const fechar = (mensagem, tom = 'ok') => {
      painel.setAttribute('data-tom', tom);
      montar(mensagem, '');
      prazo = setTimeout(remover, tom === 'erro' ? 8000 : 3500);
    };

    if (desfavoritou) {
      const r = await pedir({ tipo: 'consultar', url: post.url });
      if (!atual()) return;
      if (r.erro) return fechar(r.erro, 'erro');
      if (!r.existente) return remover();
      const manter = botao('Manter no Acervo', 'cheio', 'manter');
      const mudar = botao('Mudar categoria', '', 'mudar');
      const excluir = botao('Remover do Acervo', 'perigo', 'remover');
      const acoes = no('div', 'acoes');
      acoes.append(manter, mudar, excluir);
      const lugar = r.categoria ? `em “${r.categoria}”` : 'sem categoria';
      montar(`Você desfavoritou este post no X. No Acervo, ele está ${lugar} e continua lá se você não escolher nada.`, 'prazo', acoes);
      prazo = setTimeout(remover, ESPERA * 1000);
      manter.addEventListener('click', remover);
      mudar.addEventListener('click', () => {
        clearTimeout(prazo);
        montar('Carregando as categorias…', 'espera');
        return categorizar();
      });
      excluir.addEventListener('click', async () => {
        clearTimeout(prazo);
        montar('Removendo do Acervo…', 'espera');
        estado.gravacao = pedir({ tipo: 'remover', url: post.url });
        const resposta = await estado.gravacao;
        if (!atual()) return;
        if (resposta.erro) return fechar(resposta.erro, 'erro');
        fechar(resposta.removido ? 'Post removido do Acervo.' : 'O post já estava fora do Acervo.');
      });
      return;
    }

    return categorizar();

    async function categorizar() {
      const p = await pedir({ tipo: 'previa', item: post });
      if (!atual()) return;
      if (p.erro) return fechar(p.erro, 'erro');
      // Removido por outro aparelho enquanto a pergunta estava aberta: não salve de novo sozinho.
      if (desfavoritou && !p.existente) return fechar('O post já estava fora do Acervo.');

      const sel = document.createElement('select');
      sel.setAttribute('aria-label', 'Categoria');
      sel.append(new Option('Sem categoria', ''), ...p.categorias.map((c) => new Option(c.nome, c.id)));
      sel.value = p.categoria_id ?? '';
      // Um clique numa das mais prováveis já salva; as demais ficam na lista.
      const rapidas = no('div', 'rapidas');
      rapidas.setAttribute('role', 'group');
      rapidas.setAttribute('aria-label', 'Salvar em');
      const opcoes = (p.sugestoes || []).map((s) => {
        const b = botao(s.nome);
        b.title = `Salvar em “${s.nome}” (${Math.round(s.confianca * 100)}% de certeza)`;
        b.addEventListener('click', () => { sel.value = s.id; confirmado = true; salvar(); });
        rapidas.append(b);
        return b;
      });
      const salvarAgora = botao(p.existente ? 'Atualizar categoria' : 'Salvar', 'cheio');
      const desistir = botao(p.existente ? 'Cancelar' : 'Não salvar', 'discreto');
      const linha = no('div', 'linha');
      linha.append(salvarAgora, desistir);
      montar('', p.existente ? '' : 'prazo', ...(opcoes.length ? [rapidas] : []), sel, linha);

      let confirmado = !!p.existente;
      let resta = ESPERA;
      const sugestao = p.categoria_id ? `Sugestão: ${sel.selectedOptions[0].text} (${Math.round(p.confianca * 100)}% de certeza).` : (p.aviso || 'O modelo não sugeriu categoria.');
      const mostrar = () => { texto.textContent = p.existente ? 'Já está no Acervo. Você pode trocar a categoria.' : confirmado ? 'Escolha a categoria e salve.' : `${sugestao} Salva sozinho em ${resta} s.${opcoes.length ? ' Ou salve com um clique em:' : ''}`; };
      mostrar();
      relogio = p.existente ? null : setInterval(() => { resta -= 1; if (resta <= 0) salvar(); else mostrar(); }, 1000);
      const assumir = () => { confirmado = true; clearInterval(relogio); barra.remove(); mostrar(); };
      opcoes.forEach((b) => b.addEventListener('focus', assumir));
      sel.addEventListener('pointerdown', assumir);
      sel.addEventListener('focus', assumir);
      sel.addEventListener('change', assumir);

      async function salvar() {
        clearInterval(relogio);
        const item = { ...post };
        // Sem confirmação e sem sugestão, a galeria tenta classificar de novo depois.
        if (confirmado || p.categoria_id) Object.assign(item, { categoria_id: sel.value, confianca: p.confianca, confirmado });
        montar('Salvando…', 'espera');
        estado.gravacao = pedir({ tipo: 'enviar', itens: [item], origem: 'extensao' });
        const r = await estado.gravacao;
        if (!atual()) return;
        if (r.atualizado) return fechar('Categoria atualizada.');
        if (r.invalido) return fechar('Não foi possível salvar. Confira se a categoria ainda existe.', 'erro');
        fechar(r.erro || (r.criado || r.restaurado ? `Salvo no Acervo${sel.value ? ` em “${sel.selectedOptions[0].text}”` : ''}.` : 'Este post já está na galeria.'), r.erro ? 'erro' : 'ok');
      }
      salvarAgora.addEventListener('click', () => { confirmado = true; salvar(); });
      desistir.addEventListener('click', () => { clearInterval(relogio); remover(); });
      if (desfavoritou) sel.focus(); // o botão clicado saiu da tela
    }
  }

  document.addEventListener('click', (e) => {
    // No layout novo a ação é sempre "bookmark"; o botão interno diz se o post já estava salvo.
    // A captura lê esse estado antes de o X processar o clique.
    const retirar = '[data-testid="removeBookmark"], [data-engagement-action="unbookmark"], ' +
      '[data-engagement-action="bookmark"]:is([aria-pressed="true"], :has([aria-pressed="true"]))';
    const alvo = e.target instanceof Element &&
      e.target.closest(`[data-testid="bookmark"], [data-engagement-action="bookmark"], ${retirar}`);
    const article = alvo && alvo.closest('article');
    if (!article) return;
    const post = extrairPost(article);
    if (post) return oferecer(post, alvo.matches(retirar));
  }, true);
})();
