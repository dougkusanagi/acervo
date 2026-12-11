// Lê um post do X a partir do elemento <article> da página.
// Usado na importação dos itens salvos e ao salvar a página de um post.
// O X alterna dois layouts (transição desde nov/2026): o clássico, com
// data-testid e <time>, e o novo, sem data-testid — o post fica num invólucro
// com data-href, o link definitivo aparece num enlace oculto de acessibilidade
// e o texto usa classes utilitárias. Os seletores cobrem os dois.
function acervoTexto(no) {
  if (!no) return '';
  let saida = '';
  for (const filho of no.childNodes) {
    if (filho.nodeType === Node.TEXT_NODE) saida += filho.textContent;
    else if (filho.nodeName === 'IMG') saida += filho.getAttribute('alt') || ''; // emojis são imagens
    else if (filho.nodeName === 'BR') saida += '\n';
    else saida += acervoTexto(filho);
  }
  return saida;
}

function acervoLinkPost(article) {
  // Clássico: o link fica no cabeçalho (User-Name), às vezes dentro de um <time>.
  // Novo layout de lista: o link fica no invólucro do post (data-href).
  // Novo layout de página: o enlace oculto de acessibilidade ou o link da
  // data/hora e das visualizações (marcados com aria-current="page").
  // Posts incorporados (citações/replies) trazem o próprio link simples.
  const cabecalho = article.querySelector('[data-testid="User-Name"]');
  const candidatos = [
    cabecalho?.querySelector('a[href*="/status/"]'),
    article.closest('[data-href*="/status/"]'),
    article.querySelector('a[aria-hidden="true"][href*="/status/"]'),
    article.querySelector('a[aria-current="page"][href*="/status/"]'),
    article.querySelector('a[href*="/status/"] time')?.closest('a'),
    article.querySelector('a[href*="/status/"]'),
  ];
  for (const no of candidatos) {
    if (!no) continue;
    const href = no.getAttribute('href') || no.getAttribute('data-href') || '';
    const achado = href.match(/^\/([^/]+)\/status\/(\d+)(?:[/?#]|$)/);
    if (!achado) continue;
    const [, usuario, id] = achado;
    return { url: `https://x.com/${usuario}/status/${id}`, usuario, hora: no.querySelector('time') ?? null };
  }
  return null;
}

function acervoUrlPost(article) {
  return acervoLinkPost(article)?.url ?? null;
}

function extrairPost(article) {
  const post = acervoLinkPost(article);
  if (!post) return null;
  const { url, usuario, hora } = post;
  const cabecalho = article.querySelector('[data-testid="User-Name"], .x-middot-group');
  // O primeiro enlace do autor pode ser o avatar, sem texto; prefira o que traz o nome.
  // O nome usa textContent: o texto alternativo de imagens não é nome de autor.
  const candidatosNome = [
    article.querySelector('[data-testid="User-Name"] a'),
    cabecalho?.querySelector(`a[href="/${usuario}"]`),
    ...article.querySelectorAll(`a[href="/${usuario}"]`),
  ];
  const nomeEl = candidatosNome.find((a) => a && a.textContent.trim());
  const nome = (nomeEl?.textContent || '').trim();
  const textoEl = article.querySelector('[data-testid="tweetText"]')
    ?? article.querySelector('div[dir="auto"].whitespace-pre-wrap');
  const imagem =
    article.querySelector('[data-testid="tweetPhoto"] img')?.src ||
    article.querySelector('video[poster]')?.poster ||
    article.querySelector('[data-testid="card.wrapper"] img')?.src ||
    '';
  return {
    url,
    titulo: '',
    texto: acervoTexto(textoEl).trim() || '(post sem texto)',
    autor: nome ? `${nome} (@${usuario})` : `@${usuario}`,
    imagem,
    publicado_em: hora?.getAttribute('datetime') || '',
  };
}
