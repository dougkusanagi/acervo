# Arquitetura

O Acervo é um servidor único, para uma pessoa, que guarda links num banco SQLite e os categoriza com um modelo local. Uma extensão do navegador envia páginas e os itens salvos do X. O servidor não entra no X em nome do usuário.

```mermaid
flowchart LR
  pessoa[Pessoa] -->|navegador ou app instalado| web[Servidor FastAPI]
  ext[Extensão do navegador] -->|"POST /api/previa, /api/links e /api/x/conhecidos (token)"| web
  web -->|prévia: categoria sugerida| laya
  x[x.com na sessão da pessoa] -.->|lido pela extensão| ext
  web --> db[(SQLite)]
  fundo[Fila em segundo plano] --> db
  fundo -->|metadados| sites[Sites e posts públicos do X]
  fundo -->|categoria| laya[Modelo Laya local]
  web -->|acorda| fundo
```

## Componentes

- Servidor (`app/main.py`): páginas, login por senha única, API da extensão por token.
- Banco (`app/db.py`): links, categorias e configuração (token, segredo de sessão). Link removido fica marcado, para não voltar numa importação.
- Fila em segundo plano (`app/classificador.py`): uma thread no mesmo processo. Estados do link: `novo` (falta ler a página) → `classificar` → `pronto`.
- Metadados (`app/metadata.py`): Open Graph para sites; serviço de posts incorporados para posts públicos do X. Recusa endereços de rede interna.
- Extensão (`extension/`): lê a página aberta e a lista de itens salvos do X e envia ao servidor. No x.com, percebe o clique no botão de salvar post.
- Prévia (`classificador.previa`): lê a página e sugere a categoria sem gravar; o link só é gravado quando a pessoa confirma.

## Decisões

Veja `docs/adr/`.
