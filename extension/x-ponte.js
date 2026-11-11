// Ponte entre a requisição observada na página e o serviço da extensão.
window.addEventListener('message', event => {
  if (event.source !== window || event.origin !== 'https://x.com' || event.data?.tipo !== 'acervo-x-requisicao') return;
  chrome.runtime.sendMessage({ tipo: 'x-captura', url: event.data.url, headers: event.data.headers }).catch(() => {});
});
