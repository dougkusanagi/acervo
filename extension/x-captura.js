// Observa a requisição feita pelo próprio X, sem alterar conteúdo ou ler suas respostas.
(() => {
  function publicar(raw, method, headers, ok) {
    try {
      const url = new URL(raw, location.origin);
      if (!ok || method.toUpperCase() !== 'GET' || url.origin !== 'https://x.com' ||
          !/^\/(i\/api|api)\/graphql\//.test(url.pathname) ||
          !['Bookmarks', 'BookmarksTimeline', 'BookmarkSearchTimeline'].includes(url.pathname.split('/').at(-1))) return;
      const permitidos = ['authorization', 'x-csrf-token', 'x-twitter-active-user', 'x-twitter-auth-type', 'x-twitter-client-language'];
      window.postMessage({ tipo: 'acervo-x-requisicao', url: url.href,
        headers: Object.fromEntries(permitidos.filter(k => headers.has(k)).map(k => [k, headers.get(k)])) }, location.origin);
    } catch { /* a captura nunca deve impedir o X de funcionar */ }
  }
  const original = window.fetch;
  window.fetch = async function(input, init) {
    const resposta = await original.apply(this, arguments);
    try {
      const headers = new Headers(input instanceof Request ? input.headers : undefined);
      new Headers(init?.headers).forEach((v, k) => headers.set(k, v));
      publicar(typeof input === 'string' || input instanceof URL ? input : input.url,
        init?.method || (input instanceof Request ? input.method : 'GET'), headers, resposta.ok);
    } catch { /* mantém a resposta original */ }
    return resposta;
  };
  const chamadas = new WeakMap();
  const { open, setRequestHeader, send } = XMLHttpRequest.prototype;
  XMLHttpRequest.prototype.open = function(method, url) {
    const result = open.apply(this, arguments);
    chamadas.set(this, { method, url, headers: new Headers() });
    return result;
  };
  XMLHttpRequest.prototype.setRequestHeader = function(name, value) {
    const result = setRequestHeader.apply(this, arguments);
    try { chamadas.get(this)?.headers.append(name, value); } catch { /* mantém o comportamento nativo */ }
    return result;
  };
  XMLHttpRequest.prototype.send = function() {
    const request = chamadas.get(this);
    if (request) this.addEventListener('load', () => publicar(request.url, request.method, request.headers, this.status >= 200 && this.status < 300), { once: true });
    return send.apply(this, arguments);
  };
})();
