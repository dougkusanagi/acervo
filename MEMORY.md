# Memória do projeto

- x.com recusa navegadores automatizados sem sessão (erro HTTP no carregamento): não dá para validar `extension/extrair.js` com Playwright headless.
- O X alterna entre o layout clássico e o novo (transição desde nov/2026, por país e A/B): o novo não tem `data-testid` nem `<time>` — usa `data-engagement-action` nos botões (sempre `bookmark`; o estado salvo está em `aria-pressed="true"` no `<button>` interno) e `data-href` no invólucro do post. Seletores da extensão cobrem os dois layouts.
- O serviço `cdn.syndication.twimg.com/tweet-result` responde com qualquer valor em `token`; só lê posts públicos.
- Elementos `position:absolute` dentro da grade em colunas (`.grade`) causam rolagem horizontal se o cartão não for `position:relative`.
- No PC com Windows, o servidor sobe por `%LOCALAPPDATA%\Acervo\Inicializacao\Acervo - Servidor local.exe` (atalho na pasta Inicializar), fora do repositório, e roda o que estiver em checkout nesta pasta. Erros de início ficam em `erro.log`, ao lado.
