# Arquitetura

O Acervo é um servidor único, para uma pessoa, que guarda links num banco SQLite e os categoriza com um modelo local. Uma extensão do navegador envia páginas e os itens salvos do X. O servidor não entra no X em nome do usuário.

```mermaid
flowchart LR
  pessoa[Pessoa] -->|navegador ou app instalado| web[Servidor FastAPI]
  ext[Extensão do navegador] -->|"POST /api/previa, /api/links e /api/x/conhecidos (token)"| web
  web -->|prévia: categoria sugerida| laya
  x[x.com na sessão da pessoa] -.->|requisição observada localmente| ext
  ext --> coleta[Importação paginada no serviço da extensão]
  coleta -->|consulta com sessão local| x
  coleta -->|lote confirmado| web
  coleta --> progresso[(Cursor e lote pendente locais)]
  ext --> sessao[Credenciais em memória de sessão]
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
- Extensão (`extension/`): lê a página aberta, oferece salvar um post ao clicar no botão de salvar do X e mantém uma alternativa de importação por rolagem.
- Captura da sessão (`x-captura.js` e `x-ponte.js`): observa uma requisição de bookmarks do próprio X e guarda apenas os cabeçalhos necessários em `chrome.storage.session`. Cookies permanecem no navegador.
- Coleta paginada (`x-api.js` e `x-importacao.js`): busca uma página por vez no serviço da extensão, sem depender da aba. Persiste um lote antes do envio e avança o cursor somente após a confirmação do Acervo. Usa timer e alarme de recuperação; sessão inválida, limite e respostas ambíguas pausam. O popup controla e consulta o estado.
- Progresso local: cursor, lote pendente, contagens, conta do X e assinatura da conexão com o Acervo. Nenhuma credencial do X vai ao armazenamento persistente ou servidor. Reabrir o navegador exige capturar novamente a sessão; não perde o lote pendente.
- Prévia (`classificador.previa`): lê a página e sugere a categoria sem gravar; o link só é gravado quando a pessoa confirma.

## Decisões

Veja `docs/adr/`.
