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
document.querySelector('[data-abrir-adicionar]')?.addEventListener('click', () => {
  drawerAdicionar?.showModal();
  inputMobileUrl?.focus();
});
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
document.querySelector('[data-fechar-busca]')?.addEventListener('click', () => definirBuscaAberta(false));
campoBusca?.addEventListener('input', () => filtrarCartoesLocal(campoBusca.value));
if (new URLSearchParams(location.search).get('buscar') === '1' && barraTopo && campoBusca) {
  definirBuscaAberta(true);
} else if (barraTopo?.dataset.buscaAberta === '1') {
  btnAbrirBusca?.setAttribute('aria-expanded', 'true');
  btnAbrirBusca?.setAttribute('aria-label', 'Fechar busca');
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

// Cartões: categoria, confirmação em 1 clique, remoção com desfazer e texto completo.
const modoRevisar = Boolean(document.querySelector('[data-modo-revisar]'));
document.querySelectorAll('[data-link]').forEach((cartao) => {
  const id = cartao.dataset.link;
  const sel = cartao.querySelector('[data-categoria]');
  const btnConfirmar = cartao.querySelector('[data-confirmar-cat]');
  const concluirRevisao = () => {
    sel?.classList.remove('incerto');
    sel?.removeAttribute('title');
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
        if (!cartao.hidden) sel.focus();
      }
    });
  }
  btnConfirmar?.addEventListener('click', async () => {
    if (!sel) return;
    btnConfirmar.disabled = true;
    sel.disabled = true;
    try {
      await enviar(`/links/${id}/categoria`, { categoria_id: sel.value });
      concluirRevisao();
      avisar('Categoria confirmada.');
    } catch (e) {
      avisar(e.message);
      btnConfirmar.disabled = false;
    } finally {
      sel.disabled = false;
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
  if (e.ctrlKey || e.metaKey || e.altKey) return;
  if (document.activeElement?.matches('input, textarea, select, [contenteditable]')) return;
  if (e.key === '/') {
    const q = document.getElementById('q');
    if (q) { e.preventDefault(); q.focus(); q.select(); }
  } else if (e.key === 'n' || e.key === 'N') {
    const u = document.getElementById('novo-url');
    if (u) { e.preventDefault(); u.focus(); }
  }
});

// Fila de classificação: recarrega quando algo fica pronto, sem interromper quem está usando a página.
const fila = document.getElementById('fila');
if (fila && Number(fila.dataset.pendentes) > 0) {
  let ultimo = Number(fila.dataset.pendentes);
  const ocupado = () => document.activeElement?.matches('input, select') || !toast.hidden || menu?.open;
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
    parte('sugestao').textContent = p.categoria_id
      ? `Sugestão do modelo, com ${Math.round(p.confianca * 100)}% de certeza. Troque se não combinar.`
      : 'O modelo não sugeriu categoria para este link. Escolha uma, se quiser.';
    parte('cartao').hidden = false;
    parte('categoria').hidden = false;
    sel.focus();
  };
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
