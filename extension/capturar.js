// Quando você salva um post no X (botão de itens salvos), oferece guardá-lo também no Acervo.
// Mostra a categoria sugerida pelo modelo; você pode trocar ou desistir antes de salvar.
(() => {
  if (window.__acervoCaptura) return;
  window.__acervoCaptura = true;
  const ESPERA = 8; // segundos até salvar sozinho com a categoria sugerida

  let pilha;
  function criarPainel() {
    if (!pilha?.isConnected) {
      pilha = document.createElement('div');
      pilha.style.cssText = 'position:fixed;right:16px;bottom:16px;z-index:99999;display:grid;gap:8px;width:min(340px,calc(100vw - 32px))';
      document.body.append(pilha);
    }
    const painel = document.createElement('div');
    painel.setAttribute('role', 'status');
    painel.style.cssText = 'padding:14px 16px;border-radius:14px;background:#1d1b16;color:#fffdf8;font:14px/1.45 system-ui,sans-serif;box-shadow:0 8px 30px rgba(0,0,0,.4)';
    pilha.append(painel);
    return painel;
  }
  const botao = (rotulo, cheio) => {
    const b = document.createElement('button');
    b.type = 'button';
    b.textContent = rotulo;
    b.style.cssText = `font:inherit;font-weight:600;min-height:36px;padding:0 12px;border-radius:8px;border:1px solid #fffdf8;cursor:pointer;background:${cheio ? '#fffdf8' : 'none'};color:${cheio ? '#1d1b16' : 'inherit'}`;
    return b;
  };
  const pedir = async (msg) => {
    try { return (await chrome.runtime.sendMessage(msg)) || { erro: 'A extensão não respondeu. Recarregue a página.' }; }
    catch (e) { return { erro: 'A extensão foi atualizada. Recarregue esta página para voltar a salvar no Acervo.' }; }
  };

  const abertos = new Set();
  async function oferecer(post) {
    // Reserve o post antes da prévia para evitar também duas contagens de salvamento.
    const id = post.url.split('/').pop();
    if (abertos.has(id)) return;
    abertos.add(id);
    const painel = criarPainel();
    const remover = () => {
      abertos.delete(id);
      painel.remove();
    };
    const titulo = document.createElement('strong');
    titulo.textContent = 'Acervo';
    const texto = document.createElement('p');
    texto.style.margin = '4px 0 0';
    texto.textContent = 'Lendo o post e escolhendo a categoria…';
    painel.append(titulo, texto);
    const fechar = (mensagem, ms = 3500) => {
      painel.replaceChildren(titulo, texto);
      texto.textContent = mensagem;
      setTimeout(remover, ms);
    };

    const p = await pedir({ tipo: 'previa', item: post });
    if (p.erro) return fechar(p.erro, 8000);

    const sel = document.createElement('select');
    sel.setAttribute('aria-label', 'Categoria');
    sel.style.cssText = 'width:100%;min-height:36px;margin:8px 0;border-radius:8px;font:inherit;padding:0 8px;background:#fffdf8;color:#1d1b16';
    sel.append(new Option('Sem categoria', ''), ...p.categorias.map((c) => new Option(c.nome, c.id)));
    sel.value = p.categoria_id ?? '';
    // Um clique numa das mais prováveis já salva; as demais ficam na lista.
    const rapidas = document.createElement('div');
    rapidas.setAttribute('role', 'group');
    rapidas.setAttribute('aria-label', 'Salvar em');
    rapidas.style.cssText = 'display:flex;flex-wrap:wrap;gap:8px;margin-top:10px';
    const opcoes = (p.sugestoes || []).map((s) => {
      const b = botao(s.nome);
      b.title = `Salvar em “${s.nome}” (${Math.round(s.confianca * 100)}% de certeza)`;
      b.addEventListener('click', () => { sel.value = s.id; confirmado = true; salvar(); });
      rapidas.append(b);
      return b;
    });
    const salvarAgora = botao(p.existente ? 'Atualizar categoria' : 'Salvar', true);
    const desistir = botao(p.existente ? 'Cancelar' : 'Não salvar');
    const linha = document.createElement('div');
    linha.style.cssText = 'display:flex;gap:8px';
    linha.append(salvarAgora, desistir);
    painel.append(...(opcoes.length ? [rapidas] : []), sel, linha);

    let confirmado = !!p.existente;
    let resta = ESPERA;
    const sugestao = p.categoria_id ? `Sugestão: ${sel.selectedOptions[0].text} (${Math.round(p.confianca * 100)}% de certeza).` : (p.aviso || 'O modelo não sugeriu categoria.');
    const mostrar = () => { texto.textContent = p.existente ? 'Já está no Acervo. Você pode trocar a categoria.' : confirmado ? 'Escolha a categoria e salve.' : `${sugestao} Salva sozinho em ${resta} s.${opcoes.length ? ' Ou salve com um clique em:' : ''}`; };
    mostrar();
    const relogio = p.existente ? null : setInterval(() => { resta -= 1; if (resta <= 0) salvar(); else mostrar(); }, 1000);
    const assumir = () => { confirmado = true; clearInterval(relogio); mostrar(); };
    opcoes.forEach((b) => b.addEventListener('focus', assumir));
    sel.addEventListener('pointerdown', assumir);
    sel.addEventListener('focus', assumir);
    sel.addEventListener('change', assumir);

    async function salvar() {
      clearInterval(relogio);
      const item = { ...post };
      // Sem confirmação e sem sugestão, a galeria tenta classificar de novo depois.
      if (confirmado || p.categoria_id) Object.assign(item, { categoria_id: sel.value, confianca: p.confianca, confirmado });
      painel.replaceChildren(titulo, texto);
      texto.textContent = 'Salvando…';
      const r = await pedir({ tipo: 'enviar', itens: [item], origem: 'extensao' });
      if (r.atualizado) return fechar('Categoria atualizada.');
      if (r.invalido) return fechar('Não foi possível salvar. Confira se a categoria ainda existe.', 8000);
      fechar(r.erro || (r.criado || r.restaurado ? `Salvo no Acervo${sel.value ? ` em “${sel.selectedOptions[0].text}”` : ''}.` : 'Este post já está na galeria.'), r.erro ? 8000 : 3500);
    }
    salvarAgora.addEventListener('click', () => { confirmado = true; salvar(); });
    desistir.addEventListener('click', () => { clearInterval(relogio); remover(); });
  }

  document.addEventListener('click', async (e) => {
    // "bookmark" é o botão de salvar; os estados de remover (removeBookmark no
    // clássico e unbookmark no novo layout) não disparam nada.
    const alvo = e.target instanceof Element &&
      e.target.closest('[data-testid="bookmark"], [data-engagement-action="bookmark"]');
    const article = alvo && alvo.closest('article');
    if (!article) return;
    const post = extrairPost(article);
    if (!post) return;
    let capturar;
    try {
      capturar = (await chrome.storage.local.get('capturar')).capturar;
    } catch {
      // Recarreguei/atualizei a extensão com a aba aberta: o contexto morreu.
      // Ofereço mesmo assim para o painel avisar a recarregar a página.
      capturar = true;
    }
    if (capturar !== false) oferecer(post);
  }, true);
})();
