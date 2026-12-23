// Tema: Claro, Escuro ou Sistema. A escolha fica guardada neste navegador.
const raiz = document.documentElement;
const midiaEscura = matchMedia('(prefers-color-scheme: dark)');
const temaResolvido = (t) => (t === 'dark' || (t === 'system' && midiaEscura.matches) ? 'dark' : 'light');

function marcarTema(escolha) {
  document.querySelectorAll('[data-tema] input').forEach((i) => { i.checked = i.value === escolha; });
  const cor = getComputedStyle(raiz).getPropertyValue('--fundo').trim();
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', cor);
}

function aplicarTema(escolha, origem) {
  try { localStorage.setItem('tema', escolha); } catch (e) { /* sem armazenamento: vale só nesta página */ }
  raiz.dataset.temaEscolhido = escolha;
  const novo = temaResolvido(escolha);
  const trocar = () => { raiz.dataset.theme = novo; marcarTema(escolha); };
  const semAnimacao = matchMedia('(prefers-reduced-motion: reduce)').matches;
  if (novo === raiz.dataset.theme || !document.startViewTransition || semAnimacao || !origem) return trocar();
  const r = origem.getBoundingClientRect();
  const x = r.left + r.width / 2, y = r.top + r.height / 2;
  raiz.style.setProperty('--tx', `${x}px`);
  raiz.style.setProperty('--ty', `${y}px`);
  raiz.style.setProperty('--tr', `${Math.hypot(Math.max(x, innerWidth - x), Math.max(y, innerHeight - y))}px`);
  document.startViewTransition(trocar);
}

marcarTema(raiz.dataset.temaEscolhido || 'system');
document.querySelectorAll('[data-tema] input').forEach((i) =>
  i.addEventListener('change', () => aplicarTema(i.value, i.closest('label'))));
midiaEscura.addEventListener('change', () => {
  if ((raiz.dataset.temaEscolhido || 'system') === 'system') { raiz.dataset.theme = temaResolvido('system'); marcarTema('system'); }
});

// Menu lateral (drawer) e drawer de adicionar link no celular.
const menu = document.getElementById('menu');
document.querySelector('[data-abrir-menu]')?.addEventListener('click', () => menu.showModal());
menu?.addEventListener('click', (e) => { if (e.target === menu) menu.close(); });

const drawerAdicionar = document.getElementById('drawer-adicionar');
const inputMobileUrl = document.getElementById('mobile-novo-url');
function abrirAdicionar() {
  drawerAdicionar?.showModal();
  inputMobileUrl?.focus();
}
document.querySelectorAll('[data-abrir-adicionar]').forEach(btn => btn.addEventListener('click', abrirAdicionar));
drawerAdicionar?.addEventListener('click', (e) => { if (e.target === drawerAdicionar) drawerAdicionar.close(); });
document.querySelector('[data-colar-link]')?.addEventListener('click', async () => {
  if (!inputMobileUrl) return;
  try {
    const texto = (await navigator.clipboard.readText()).trim();
    if (!texto) { avisar('A área de transferência está vazia.'); return; }
    inputMobileUrl.value = texto;
    inputMobileUrl.focus();
  } catch (e) {
    inputMobileUrl.focus();
    avisar('Toque e segure no campo para colar.');
  }
});

// Busca estilo Twitter/X no mobile: revela o campo no topo e filtra os cartões exibidos em tempo real.
const barraTopo = document.querySelector('[data-barra-topo]');
const campoBusca = document.getElementById('q');
const btnAbrirBusca = document.querySelector('[data-abrir-busca]');
const filtrarCartoesLocal = (termo) => {
  const q = termo.trim().toLowerCase();
  document.querySelectorAll('[data-link]').forEach((cartao) => {
    if (!q) { cartao.hidden = false; return; }
    const texto = (cartao.textContent || '').toLowerCase();
    cartao.hidden = !texto.includes(q);
  });
};
const definirBuscaAberta = (aberta) => {
  if (!barraTopo || !campoBusca) return;
  if (aberta) {
    barraTopo.dataset.buscaAberta = '1';
    btnAbrirBusca?.setAttribute('aria-expanded', 'true');
    btnAbrirBusca?.setAttribute('aria-label', 'Fechar busca');
    window.scrollTo({ top: 0, behavior: 'smooth' });
    campoBusca.focus({ preventScroll: true });
  } else {
    if (new URLSearchParams(location.search).has('q')) {
      campoBusca.value = '';
      barraTopo.requestSubmit();
      return;
    }
    campoBusca.value = '';
    filtrarCartoesLocal('');
    delete barraTopo.dataset.buscaAberta;
    btnAbrirBusca?.setAttribute('aria-expanded', 'false');
    btnAbrirBusca?.setAttribute('aria-label', 'Buscar');
  }
};
btnAbrirBusca?.addEventListener('click', () => {
  if (!barraTopo || !campoBusca) {
    location.href = '/?buscar=1';
    return;
  }
  definirBuscaAberta(barraTopo.dataset.buscaAberta !== '1');
});
const modoIdeia = barraTopo?.querySelector('[name=ideias]');
const filtrarBusca = () => filtrarCartoesLocal(modoIdeia.checked ? '' : campoBusca.value);
campoBusca?.addEventListener('input', filtrarBusca);
modoIdeia?.addEventListener('change', () => {
  campoBusca.placeholder = modoIdeia.checked ? 'Descreva o que procura…' : 'Buscar';
  filtrarBusca();
  if (campoBusca.value.trim()) barraTopo.requestSubmit();
  else campoBusca.focus();
});
document.querySelector('[data-limpar-busca]')?.addEventListener('click', () => {
  campoBusca.value = '';
  filtrarCartoesLocal('');
  campoBusca.focus();
  if (new URLSearchParams(location.search).has('q')) barraTopo.requestSubmit();
});
if (new URLSearchParams(location.search).get('buscar') === '1' && barraTopo && campoBusca) {
  definirBuscaAberta(true);
} else if (barraTopo?.dataset.buscaAberta === '1') {
  btnAbrirBusca?.setAttribute('aria-expanded', 'true');
  btnAbrirBusca?.setAttribute('aria-label', 'Fechar busca');
}

// No toque e no trackpad, a rolagem horizontal é nativa.
const filtros = document.querySelector('.filtros');
if (filtros) {
  const bordas = () => {
    filtros.classList.toggle('com-anterior', filtros.scrollLeft > 1);
    filtros.classList.toggle('com-proxima', filtros.scrollLeft + filtros.clientWidth < filtros.scrollWidth - 1);
  };
  filtros.addEventListener('scroll', bordas, { passive: true });
  new ResizeObserver(bordas).observe(filtros);
  filtros.querySelector('[aria-current]')?.scrollIntoView({ inline: 'nearest', block: 'nearest' });

  filtros.addEventListener('wheel', (e) => {
    if (e.ctrlKey || e.shiftKey || e.deltaX || !e.deltaY) return;
    const antes = filtros.scrollLeft;
    filtros.scrollLeft += e.deltaY * (e.deltaMode === 1 ? 16 : 1);
    if (antes !== filtros.scrollLeft) e.preventDefault();
  }, { passive: false });

  let inicio;
  filtros.addEventListener('dragstart', (e) => e.preventDefault());
  filtros.addEventListener('pointerdown', (e) => {
    if (e.pointerType !== 'mouse' || e.button !== 0 || filtros.scrollWidth <= filtros.clientWidth) return;
    inicio = { id: e.pointerId, x: e.clientX, esquerda: filtros.scrollLeft };
  });
  filtros.addEventListener('pointermove', (e) => {
    if (inicio?.id !== e.pointerId || !(e.buttons & 1)) return;
    const dx = e.clientX - inicio.x;
    if (!filtros.hasPointerCapture(e.pointerId)) {
      if (Math.abs(dx) < 5) return;
      filtros.setPointerCapture(e.pointerId);
      filtros.classList.add('arrastando');
    }
    filtros.scrollLeft = inicio.esquerda - dx;
  });
  const soltar = () => {
    inicio = null;
    filtros.classList.remove('arrastando');
  };
  filtros.addEventListener('pointerup', soltar);
  filtros.addEventListener('pointercancel', soltar);
  filtros.addEventListener('lostpointercapture', soltar);
}

// Aviso temporário, com ação opcional.
const toast = document.getElementById('toast');
let toastFim;
function avisar(texto, acao, aoAgir) {
  clearTimeout(toastFim);
  toast.textContent = texto;
  if (acao) {
    const b = document.createElement('button');
    b.type = 'button';
    b.textContent = acao;
    b.addEventListener('click', () => { toast.hidden = true; aoAgir(); });
    toast.append(b);
  }
  toast.hidden = false;
  toastFim = setTimeout(() => { toast.hidden = true; }, acao ? 8000 : 4000);
}

async function enviar(caminho, dados) {
  let r;
  try {
    r = await fetch(caminho, { method: 'POST', body: new URLSearchParams(dados || {}) });
  } catch (e) {
    throw new Error('Sem conexão com a galeria. Confira a rede e tente de novo.');
  }
  if (r.status === 401) { location.reload(); throw new Error('Sua sessão expirou. Entre de novo.'); }
  const corpo = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(corpo.erro || 'A galeria não conseguiu concluir a ação. Tente de novo.');
  return corpo;
}

// Formulários: bloqueia envio duplo e mostra o andamento no botão.
document.querySelectorAll('form[data-envio]').forEach((f) => f.addEventListener('submit', (e) => {
  const b = e.submitter;
  if (b?.dataset.confirmar && !confirm(b.dataset.confirmar)) return e.preventDefault();
  if (f.dataset.enviando) return e.preventDefault();
  f.dataset.enviando = '1';
  if (b?.dataset.rotuloEnvio) b.textContent = b.dataset.rotuloEnvio;
  // Desabilita depois do envio, para o navegador incluir o botão nos dados.
  setTimeout(() => f.querySelectorAll('button').forEach((x) => { x.disabled = true; }));
}));
addEventListener('pageshow', (e) => { if (e.persisted) location.reload(); });

// Seletor de categoria próprio: abre no clique (nunca no mousedown) e nunca cobre o botão/cursor.
const menuCat = document.createElement('div');
menuCat.className = 'cat-menu';
menuCat.id = 'menu-categoria';
menuCat.setAttribute('role', 'listbox');
menuCat.setAttribute('aria-label', 'Categoria');
menuCat.hidden = true;
document.body.append(menuCat);

let catAtivo = null;
let buscaTecla = '';
let buscaTeclaFim;
const normalizarTexto = (s) => s.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase();

function fecharMenuCat(devolverFoco = false) {
  if (!catAtivo) return;
  const { btn } = catAtivo;
  catAtivo = null;
  menuCat.hidden = true;
  menuCat.replaceChildren();
  btn.setAttribute('aria-expanded', 'false');
  btn.removeAttribute('aria-controls');
  if (devolverFoco && !btn.disabled) btn.focus();
}

function posicionarMenuCat(btn) {
  const r = btn.getBoundingClientRect();
  const margem = 8;
  const folga = 6;
  const topoFixo = document.querySelector('.topo');
  const navInf = document.querySelector('.nav-inferior');
  const margemSup = topoFixo ? Math.max(margem, topoFixo.getBoundingClientRect().bottom + 4) : margem;
  const margemInf = navInf && getComputedStyle(navInf).display !== 'none'
    ? navInf.getBoundingClientRect().height + margem
    : margem;
  const largura = Math.min(Math.max(r.width, 190), innerWidth - margem * 2);
  const esquerda = Math.min(Math.max(margem, r.left), innerWidth - largura - margem);
  const abaixo = innerHeight - r.bottom - margemInf - folga;
  const acima = r.top - margemSup - folga;
  const alturaConteudo = menuCat.scrollHeight;
  const abrirAbaixo = abaixo >= Math.min(240, alturaConteudo) || abaixo >= acima;
  menuCat.style.width = `${largura}px`;
  menuCat.style.left = `${esquerda}px`;
  if (abrirAbaixo) {
    menuCat.style.top = `${r.bottom + folga}px`;
    menuCat.style.bottom = 'auto';
    menuCat.style.maxHeight = `${Math.max(120, Math.min(320, abaixo))}px`;
  } else {
    menuCat.style.top = 'auto';
    menuCat.style.bottom = `${innerHeight - r.top + folga}px`;
    menuCat.style.maxHeight = `${Math.max(120, Math.min(320, acima))}px`;
  }
}

function abrirMenuCat(sel, btn, focar = false) {
  if (sel.disabled || !sel.options.length) return;
  if (catAtivo && catAtivo.btn !== btn) fecharMenuCat(false);
  catAtivo = { sel, btn };
  menuCat.replaceChildren();
  let selecionada = null;
  [...sel.options].forEach((opt) => {
    const item = document.createElement('button');
    item.type = 'button';
    item.className = 'cat-opcao';
    item.setAttribute('role', 'option');
    const atual = opt.value === sel.value;
    item.setAttribute('aria-selected', String(atual));
    const txt = document.createElement('span');
    txt.textContent = opt.textContent;
    item.append(txt);
    if (atual) {
      item.insertAdjacentHTML('beforeend', '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 13l4 4L19 7"/></svg>');
      selecionada = item;
    }
    item.addEventListener('click', () => {
      const mudou = sel.value !== opt.value;
      if (mudou) sel.value = opt.value;
      sel._sincronizar?.();
      fecharMenuCat(true);
      if (mudou) sel.dispatchEvent(new Event('change', { bubbles: true }));
    });
    menuCat.append(item);
  });
  menuCat.hidden = false;
  posicionarMenuCat(btn);
  btn.setAttribute('aria-expanded', 'true');
  btn.setAttribute('aria-controls', menuCat.id);
  const alvo = selecionada || menuCat.firstElementChild;
  if (alvo) {
    const topo = alvo.offsetTop;
    const fim = topo + alvo.offsetHeight;
    if (topo < menuCat.scrollTop) menuCat.scrollTop = topo;
    else if (fim > menuCat.scrollTop + menuCat.clientHeight) menuCat.scrollTop = fim - menuCat.clientHeight;
  }
  if (focar) alvo?.focus({ preventScroll: true });
}

document.addEventListener('pointerdown', (e) => {
  if (!catAtivo) return;
  if (menuCat.contains(e.target) || catAtivo.btn.contains(e.target)) return;
  fecharMenuCat(false);
});
addEventListener('resize', () => fecharMenuCat(false));
document.addEventListener('scroll', (e) => {
  if (!catAtivo || e.target === menuCat || menuCat.contains(e.target)) return;
  const r = catAtivo.btn.getBoundingClientRect();
  if (r.bottom < 0 || r.top > innerHeight) fecharMenuCat(false);
  else posicionarMenuCat(catAtivo.btn);
}, true);
menuCat.addEventListener('keydown', (e) => {
  const itens = [...menuCat.querySelectorAll('.cat-opcao')];
  if (!itens.length) return;
  const idx = itens.indexOf(document.activeElement);
  if (e.key === 'Escape') { e.preventDefault(); fecharMenuCat(true); return; }
  if (e.key === 'Tab') { fecharMenuCat(false); return; }
  if (e.key === 'ArrowDown') { e.preventDefault(); itens[(idx + 1) % itens.length].focus(); return; }
  if (e.key === 'ArrowUp') { e.preventDefault(); itens[(idx - 1 + itens.length) % itens.length].focus(); return; }
  if (e.key === 'Home') { e.preventDefault(); itens[0].focus(); return; }
  if (e.key === 'End') { e.preventDefault(); itens[itens.length - 1].focus(); return; }
  if (e.key.length === 1 && !e.ctrlKey && !e.metaKey && !e.altKey) {
    clearTimeout(buscaTeclaFim);
    buscaTecla += normalizarTexto(e.key);
    buscaTeclaFim = setTimeout(() => { buscaTecla = ''; }, 500);
    const achado = itens.find((it) => normalizarTexto(it.textContent).startsWith(buscaTecla));
    if (achado) { e.preventDefault(); achado.focus(); }
  }
});

function melhorarSelectCategoria(sel) {
  if (!sel || sel._gatilho) return;
  const btn = document.createElement('button');
  btn.type = 'button';
  btn.className = 'cat-gatilho';
  btn.setAttribute('aria-haspopup', 'listbox');
  btn.setAttribute('aria-expanded', 'false');
  const texto = document.createElement('span');
  btn.append(texto);
  const label = sel.id ? document.querySelector(`label[for="${CSS.escape(sel.id)}"]`) : null;
  if (label) {
    if (!label.id) label.id = `${sel.id}-rotulo`;
    btn.id = `${sel.id}-gatilho`;
    btn.setAttribute('aria-labelledby', `${label.id} ${btn.id}`);
    label.addEventListener('click', (e) => { e.preventDefault(); btn.focus(); });
  } else {
    btn.setAttribute('aria-label', 'Categoria');
  }
  const sincronizar = () => {
    texto.textContent = sel.selectedOptions[0]?.textContent || 'Sem categoria';
    btn.disabled = sel.disabled;
    btn.classList.toggle('incerto', sel.classList.contains('incerto'));
    if (sel.title) btn.title = sel.title; else btn.removeAttribute('title');
  };
  sel._gatilho = btn;
  sel._sincronizar = sincronizar;
  sel.hidden = true;
  sel.tabIndex = -1;
  sel.setAttribute('aria-hidden', 'true');
  sel.after(btn);
  sincronizar();
  btn.addEventListener('click', () => {
    if (catAtivo?.btn === btn) fecharMenuCat(false);
    else abrirMenuCat(sel, btn, false);
  });
  btn.addEventListener('keydown', (e) => {
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      e.preventDefault();
      abrirMenuCat(sel, btn, true);
    }
  });
}

document.querySelectorAll('select[data-categoria]').forEach(melhorarSelectCategoria);

// Cartões: categoria, confirmação em 1 clique, remoção com desfazer e texto completo.
const modoRevisar = Boolean(document.querySelector('[data-modo-revisar]'));
document.querySelectorAll('[data-link]').forEach((cartao) => {
  const id = cartao.dataset.link;
  const sel = cartao.querySelector('[data-categoria]');
  const btnConfirmar = cartao.querySelector('[data-confirmar-cat]');
  const concluirRevisao = () => {
    sel?.classList.remove('incerto');
    sel?.removeAttribute('title');
    sel?._sincronizar?.();
    btnConfirmar?.remove();
    if (modoRevisar) {
      cartao.classList.add('saindo');
      setTimeout(() => { cartao.hidden = true; }, 180);
    }
  };
  if (sel) {
    let anterior = sel.value;
    sel.addEventListener('change', async () => {
      sel.disabled = true;
      sel._sincronizar?.();
      try {
        await enviar(`/links/${id}/categoria`, { categoria_id: sel.value });
        anterior = sel.value;
        concluirRevisao();
        avisar('Categoria alterada.');
      } catch (e) {
        sel.value = anterior;
        avisar(e.message);
      } finally {
        sel.disabled = false;
        sel._sincronizar?.();
        if (!cartao.hidden) (sel._gatilho || sel).focus();
      }
    });
  }
  btnConfirmar?.addEventListener('click', async () => {
    if (!sel) return;
    btnConfirmar.disabled = true;
    sel.disabled = true;
    sel._sincronizar?.();
    try {
      await enviar(`/links/${id}/categoria`, { categoria_id: sel.value });
      concluirRevisao();
      avisar('Categoria confirmada.');
    } catch (e) {
      avisar(e.message);
      btnConfirmar.disabled = false;
    } finally {
      sel.disabled = false;
      sel._sincronizar?.();
    }
  });
  cartao.querySelector('[data-excluir]')?.addEventListener('click', async () => {
    cartao.classList.add('saindo');
    try {
      await enviar(`/links/${id}/excluir`);
      cartao.hidden = true;
      avisar('Link removido.', 'Desfazer', async () => {
        try {
          await enviar(`/links/${id}/restaurar`);
          cartao.hidden = false;
          cartao.querySelector('[data-excluir]').focus();
        } catch (e) { avisar(e.message); }
      });
    } catch (e) {
      avisar(e.message);
    } finally {
      cartao.classList.remove('saindo');
    }
  });
  const texto = cartao.querySelector('[data-texto]');
  const mais = cartao.querySelector('[data-mais]');
  if (texto && mais && texto.scrollHeight > texto.clientHeight + 2) {
    mais.hidden = false;
    mais.addEventListener('click', () => {
      const aberto = texto.classList.toggle('aberto');
      mais.setAttribute('aria-expanded', aberto);
      mais.textContent = aberto ? 'Mostrar menos' : 'Mostrar tudo';
    });
  }
});

// Atalhos rápidos no teclado (desktop): "/" foca a busca, "n" foca o campo de novo link.
document.addEventListener('keydown', (e) => {
  if (e.ctrlKey || e.metaKey || e.altKey || !menuCat.hidden) return;
  if (e.defaultPrevented || e.isComposing || document.querySelector('dialog[open]')) return;
  if (e.target.matches('input, textarea, select, [contenteditable]')) {
    if (e.key === 'Escape') { e.preventDefault(); e.target.blur(); }
    return;
  }
  if (e.key === '/' && campoBusca) {
    e.preventDefault();
    definirBuscaAberta(true);
    campoBusca.select();
  } else if (e.key.toLowerCase() === 'n' && drawerAdicionar) {
    e.preventDefault();
    abrirAdicionar();
  }
});

// Fila de classificação: recarrega quando algo fica pronto, sem interromper quem está usando a página.
const fila = document.getElementById('fila');
if (fila && Number(fila.dataset.pendentes) > 0) {
  let ultimo = Number(fila.dataset.pendentes);
  const ocupado = () => document.activeElement?.matches('input, select') || !toast.hidden || menu?.open || drawerAdicionar?.open || !menuCat.hidden;
  const timer = setInterval(async () => {
    if (document.hidden) return;
    try {
      const r = await fetch('/status');
      if (!r.ok) return;
      const s = await r.json();
      if (s.pendentes !== ultimo && !ocupado()) { clearInterval(timer); location.reload(); }
    } catch (e) { /* tenta de novo no próximo ciclo */ }
  }, 3000);
}

// Prévia antes de salvar: lê a página, mostra a categoria sugerida e deixa trocar.
const formPrevia = document.querySelector('form[data-previa]');
if (formPrevia) {
  const parte = (n) => formPrevia.querySelector(`[data-previa-${n}]`);
  const campo = (n) => formPrevia.elements[n];
  const botao = formPrevia.querySelector('button[type=submit]');
  let pedido = 0;
  const limpar = () => {
    ['cartao', 'categoria', 'erro'].forEach((n) => { parte(n).hidden = true; });
    ['titulo', 'texto', 'autor', 'imagem', 'publicado_em', 'aviso', 'com_previa'].forEach((n) => { campo(n).value = ''; });
  };
  const prever = async () => {
    const url = campo('url').value.trim();
    const meu = ++pedido;
    limpar();
    if (!url) return;
    parte('andamento').hidden = false;
    botao.disabled = true;
    let p;
    try { p = await enviar('/previa', { url }); } catch (e) { p = { erro: e.message, semRede: true }; }
    if (meu !== pedido) return;
    parte('andamento').hidden = true;
    botao.disabled = false;
    if (p.erro || p.existente) {
      parte('erro').textContent = p.existente ? 'Este link já está na galeria.' : p.erro + (p.semRede ? ' Você ainda pode salvar: a galeria escolhe a categoria depois.' : '');
      parte('erro').hidden = false;
      botao.disabled = Boolean(p.existente) || !p.semRede;
      return;
    }
    ['titulo', 'texto', 'autor', 'imagem', 'publicado_em', 'aviso'].forEach((n) => { campo(n).value = p[n] || ''; });
    campo('com_previa').value = '1';
    parte('autor').textContent = p.autor || p.dominio;
    parte('titulo').textContent = p.titulo;
    parte('texto').textContent = p.texto || p.aviso || 'A página não informou título nem descrição.';
    const img = parte('imagem');
    img.hidden = !p.imagem;
    if (p.imagem) { img.onerror = () => { img.hidden = true; }; img.src = p.imagem; }
    const sel = campo('categoria_id');
    sel.replaceChildren(new Option('Sem categoria', ''), ...p.categorias.map((c) => new Option(c.nome, c.id)));
    sel.value = p.categoria_id ?? '';
    sel._sincronizar?.();
    const opcoes = (p.sugestoes || []).map((s) => {
      const b = document.createElement('button');
      b.type = 'button';
      b.className = 'botao';
      b.textContent = s.nome;
      b.value = s.id;
      b.addEventListener('click', () => { sel.value = s.id; sel._sincronizar?.(); marcarOpcao(); });
      return b;
    });
    parte('opcoes').replaceChildren(...opcoes);
    parte('opcoes').hidden = !opcoes.length;
    marcarOpcao();
    parte('sugestao').textContent = p.categoria_id
      ? `Sugestão do modelo, com ${Math.round(p.confianca * 100)}% de certeza. Troque se não combinar.`
      : 'O modelo não sugeriu categoria para este link. Escolha uma, se quiser.';
    parte('cartao').hidden = false;
    parte('categoria').hidden = false;
    (opcoes[0] || sel._gatilho || sel).focus();
  };
  const marcarOpcao = () => {
    for (const b of parte('opcoes').children) b.setAttribute('aria-pressed', String(b.value === campo('categoria_id').value));
  };
  campo('categoria_id').addEventListener('change', marcarOpcao);
  campo('url').addEventListener('change', prever);
  prever();
}

// Conexões: copiar e mostrar valores.
document.querySelectorAll('[data-copiar]').forEach((b) => b.addEventListener('click', async () => {
  const campo = document.getElementById(b.dataset.copiar);
  try { await navigator.clipboard.writeText(campo.value); avisar('Copiado.'); }
  catch (e) { campo.type = 'text'; campo.select(); avisar('Não foi possível copiar sozinho. O texto está selecionado: copie com Ctrl+C.'); }
}));
document.querySelectorAll('[data-mostrar]').forEach((b) => b.addEventListener('click', () => {
  const campo = document.getElementById(b.dataset.mostrar);
  const visivel = campo.type === 'password';
  campo.type = visivel ? 'text' : 'password';
  b.textContent = visivel ? 'Ocultar' : 'Mostrar';
  b.setAttribute('aria-pressed', visivel);
}));

if ('serviceWorker' in navigator) navigator.serviceWorker.register('/sw.js').catch(() => {});

// Categorias: editar no lugar, com foco devolvido ao botão.
document.querySelectorAll('[data-cat]').forEach((item) => {
  const ver = item.querySelector('.ver-cat');
  const form = item.querySelector('form');
  const editar = item.querySelector('[data-editar]');
  const abrir = (sim) => {
    ver.hidden = sim; form.hidden = !sim; editar.setAttribute('aria-expanded', String(sim));
    if (sim) form.querySelector('input').focus(); else { form.reset(); editar.focus(); }
  };
  editar.addEventListener('click', () => abrir(true));
  item.querySelector('[data-cancelar]').addEventListener('click', () => abrir(false));
  form.addEventListener('keydown', (e) => { if (e.key === 'Escape') abrir(false); });
});

// Contador de caracteres para campos com limite.
document.querySelectorAll('[data-contador]').forEach((campo) => {
  const nota = document.createElement('span');
  nota.className = 'contador';
  nota.setAttribute('aria-live', 'polite');
  campo.after(nota);
  const atualizar = () => {
    const resta = campo.maxLength - campo.value.length;
    nota.textContent = resta <= 40 ? `Restam ${resta} caracteres` : '';
  };
  campo.addEventListener('input', atualizar);
  campo.form?.addEventListener('reset', () => setTimeout(atualizar));
  atualizar();
});
