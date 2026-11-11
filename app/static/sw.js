// A galeria precisa de rede: este service worker existe para o app ser instalável
// e aparecer no menu Compartilhar. Ele não guarda páginas.
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', (e) => e.waitUntil(self.clients.claim()));
self.addEventListener('fetch', () => {});
