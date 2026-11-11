// Lê um post do X a partir do elemento <article> da página.
// Usado na importação dos itens salvos e ao salvar a página de um post.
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

function acervoUrlPost(article) {
  const href = article.querySelector('a[href*="/status/"] time')?.closest('a')?.getAttribute('href');
  const achado = href?.match(/^\/([^/]+)\/status\/(\d+)/);
  return achado ? `https://x.com/${achado[1]}/status/${achado[2]}` : null;
}

function extrairPost(article) {
  const hora = article.querySelector('a[href*="/status/"] time');
  const achado = hora?.closest('a')?.getAttribute('href')?.match(/^\/([^/]+)\/status\/(\d+)/);
  if (!achado) return null;
  const [, usuario, id] = achado;
  const nome = acervoTexto(article.querySelector('[data-testid="User-Name"] a')).trim();
  const imagem =
    article.querySelector('[data-testid="tweetPhoto"] img')?.src ||
    article.querySelector('video[poster]')?.poster ||
    article.querySelector('[data-testid="card.wrapper"] img')?.src ||
    '';
  return {
    url: `https://x.com/${usuario}/status/${id}`,
    titulo: '',
    texto: acervoTexto(article.querySelector('[data-testid="tweetText"]')).trim() || '(post sem texto)',
    autor: nome ? `${nome} (@${usuario})` : `@${usuario}`,
    imagem,
    publicado_em: hora.getAttribute('datetime') || '',
  };
}
