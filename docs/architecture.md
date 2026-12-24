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
  sync[Sincronização automática] --> db
  sync <-->|sessão do aparelho| nuvem[Serviço na nuvem: Cloudflare Worker]
  android[App Android] <-->|sessão do aparelho| nuvem
  nuvem <--> d1[(Cloudflare D1)]
  fundo -->|metadados| sites[Sites e posts públicos do X]
  fundo -->|categoria| laya[Processo do modelo Laya]
  web -->|acorda| fundo
```

## Componentes

- Servidor (`app/main.py`): páginas, login por senha única, API da extensão por token.
- Banco (`app/db.py`): links, categorias e configuração (token, segredo de sessão). Link removido fica marcado, para não voltar numa importação.
- Fila em segundo plano (`app/classificador.py`): uma thread no processo do servidor. Estados do link: `novo` (falta ler a página) → `classificar` → `pronto`.
- Processos dos modelos (`app/processos.py`): Laya, MiniLM (busca por ideias) e RapidOCR rodam cada um no próprio processo, iniciado no primeiro pedido e encerrado após `GALERIA_DESCARGA_MINUTOS` sem uso. Atendem um pedido por vez; uma queda repete o pedido uma vez. Encerram junto com o servidor. Veja o ADR 0005.
- Metadados (`app/metadata.py`): Open Graph para sites; serviço de posts incorporados para posts públicos do X. Recusa endereços de rede interna.
- Extensão (`extension/`): lê a página aberta, oferece salvar um post ao clicar no botão de salvar do X e mantém uma alternativa de importação por rolagem.
- Conexão da extensão (`conectar.js` e `fundo.js`): na página Conexões aberta neste computador, um clique entrega o token ao serviço da extensão. O endereço vem da aba informada pelo navegador, e a conexão só é salva depois que a galeria aceita o token.
- Sincronização automática (`app/main.py` e `app/nuvem.py`): uma thread confere a cada dez segundos se links ou categorias mudaram no SQLite e os envia à nuvem. A cada cinco minutos, busca as mudanças dos outros aparelhos. A falha mais recente aparece em Conexões.
- Serviço na nuvem (`nuvem/`): Worker que confere e-mail e senha, guarda uma sessão por aparelho e entrega só os dados da conta. É o único com acesso ao D1. O aparelho calcula o PBKDF2 e não envia a senha. Veja o ADR 0006.
- Captura da sessão (`x-captura.js` e `x-ponte.js`): observa uma requisição de bookmarks do próprio X e guarda apenas os cabeçalhos necessários em `chrome.storage.session`. Cookies permanecem no navegador.
- Coleta paginada (`x-api.js` e `x-importacao.js`): busca uma página por vez no serviço da extensão, sem depender da aba. Persiste um lote antes do envio e avança o cursor somente após a confirmação do Acervo. Usa timer e alarme de recuperação; sessão inválida, limite e respostas ambíguas pausam. O popup controla e consulta o estado.
- Progresso local: cursor, lote pendente, contagens, conta do X e assinatura da conexão com o Acervo. Nenhuma credencial do X vai ao armazenamento persistente ou servidor. Reabrir o navegador exige capturar novamente a sessão; não perde o lote pendente.
- Busca inteligente (`app/semantica.py`): junta a ordem por significado (MiniLM) com a ordem por palavras (BM25), somando as posições nas duas. Entra no resultado o link com semelhança mínima ou que cobre parte suficiente das palavras da busca. Mudar o texto indexado refaz os vetores na busca seguinte.
- Prévia (`classificador.previa`): lê a página e sugere até três categorias, da mais provável para a menos, sem gravar; o link só é gravado quando a pessoa confirma.

## Decisões

Veja `docs/adr/`.
