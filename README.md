# Acervo

Galeria pessoal para guardar links e posts do X, organizados por assunto por um modelo que roda na sua máquina.

## Funcionalidades

- Salvar qualquer link colando o endereço na galeria. A galeria busca título, texto e imagem.
- Ver as três categorias mais prováveis antes de salvar e escolher com um clique ou pela lista, na galeria web e na extensão.
- Importar os itens salvos do X em `https://x.com/i/history` com a extensão do navegador, usando a sua sessão.
- Salvar a página aberta pela extensão.
- Ao salvar um post no X (botão de itens salvos), a extensão oferece guardá-lo também na galeria. Ela mostra as três categorias mais prováveis: clique em uma para salvar nela. A primeira é salva sozinha em 8 segundos se você não mexer. Dá para desligar nas opções.
- Ao desfavoritar no X, a extensão cancela o salvamento pendente. Se o post já estiver na galeria, você pode mantê-lo, mudar a categoria ou removê-lo também do Acervo. Sem resposta em 8 segundos, o post fica na galeria. A remoção é sincronizada com os outros dispositivos quando este aparelho está conectado à nuvem.
- Receber links do menu Compartilhar do celular, com a galeria instalada como app (exige https).
- Categorizar cada link com o modelo aberto [Laya Multilingual](https://huggingface.co/convaiinnovations/laya-multilingual).
- Criar, editar e remover categorias (até 20) e reclassificar os links.
- Corrigir a categoria à mão. A lista "A revisar" mostra os links em que o modelo teve pouca certeza.
- Buscar por texto, autor ou endereço e filtrar por categoria.
- Remover um link, com opção de desfazer. Um item removido não volta numa nova importação.
- Tema claro, escuro ou do sistema.

## Busca inteligente local

Na galeria web ou no Android, ative **Busca inteligente** pelo ícone de brilhos no campo de busca e descreva o que procura, por exemplo “como organizar filtros em painéis”. A busca ordena os links por semelhança de significado, inclusive entre idiomas. Na web, ela também considera as palavras digitadas, sem diferenciar acentos; no Android, só o significado. Desmarque a opção para procurar palavras, autores ou endereços exatos.

Na web, pressione `/` para buscar e `N` para abrir **Novo link**. Use `Esc` para sair do campo sem apagar a consulta ou para fechar a janela. O botão × dentro da busca limpa a consulta e mantém os filtros.

Para preparar uma nova instalação no computador, execute na raiz do projeto com o mesmo usuário que roda a galeria e com o banco configurado no `.env`.

```bash
uv run --env-file .env python -m app.semantica
```

O comando baixa o MiniLM multilíngue quantizado e indexa os links ativos. As consultas rodam na CPU, sem enviar textos ao provedor do modelo. A busca reaproveita os vetores no SQLite e atualiza os itens novos ou alterados na próxima pesquisa. Sem o modelo, a galeria avisa e usa a busca por palavras.

Na web, o modelo lê os primeiros 128 tokens do conjunto de título, texto, autor e início do texto da imagem. O fim de posts longos e o restante do texto da imagem ainda são achados pelas palavras. No Android, a ordem é título, OCR, texto, autor e domínio, e trechos no fim podem ficar de fora. O índice e o texto extraído das imagens ficam em cada dispositivo, fora da sincronização.

Para processar as imagens antigas no computador, use `uv run --env-file .env python -m app.reprocessar_ocr` depois de preparar o modelo. O comando baixa imagens de links ativos ainda sem OCR, preserva as categorias e atualiza o índice. Uma nova execução tenta novamente as imagens que ficaram sem texto.

No Android, o Gradle reutiliza o modelo do cache local da Hugging Face ou baixa e verifica os arquivos durante a compilação. O APK inclui o modelo para uso offline. A primeira busca inteligente prepara o índice no aparelho e pode demorar. Para incluir texto de imagens antigas, use **Conexões → Ler imagens antigas** com o aplicativo aberto e conexão à internet.

## Limites conhecidos

- O Laya escolhe entre as categorias que você define; ele não cria categorias. Num teste com 14 textos e 9 categorias, sem treino, ele acertou 7. Use "A revisar" e a correção manual. Descrições claras das categorias ajudam.
- A importação em segundo plano é experimental: usa uma requisição interna de itens salvos observada na sua sessão do X. A captura de sessão, paginação e retomada foram testadas com respostas simuladas em uma extensão carregada no Chromium, incluindo fechar a aba do X. Ainda falta validar a consulta numa conta real. O X pode mudar ou recusar essa requisição; nesse caso, a extensão pausa sem descartar o progresso. A captura automática e a alternativa por rolagem continuam dependendo da marcação da página.
- A coleta não usa a API paga nem conta de desenvolvedor. Faz uma consulta por vez e respeita a espera informada em respostas de limite. Isso não garante ausência de restrições pelo X.
- As imagens dos cartões são carregadas do site de origem. Se o post for apagado, a imagem some.
- Posts privados do X colados como link ficam sem texto. Salve-os pela extensão, que lê a página aberta.

## Stack

Python 3.12+, FastAPI, SQLite, Jinja2, JavaScript sem framework. Classificação com `laya` (PyTorch). Extensão Chrome Manifest V3.

## Requisitos

- [uv](https://docs.astral.sh/uv/)
- GPU NVIDIA é opcional: o modelo tem 322 milhões de parâmetros e também roda em CPU. Em GPU ele ocupa cerca de 2 GB, liberados após alguns minutos sem uso.
- Cerca de 6 GB de disco para o PyTorch e 650 MB para o modelo, baixado na primeira classificação.

## Como rodar

```sh
git config core.hooksPath .githooks   # ativa a validação antes do push
uv sync
scripts/rodar.sh
```

Abra <http://localhost:8420> e entre com o e-mail e a senha da sua conta; seus links chegam da nuvem. Para usar só neste computador, clique em **Criar conta**. O arquivo `.env` é opcional (modelo em `.env.example`). A página **Conexões** mostra como instalar a extensão (pasta `extension/`) e importar os itens salvos do X.

Dados de demonstração, num banco separado:

```sh
uv run python scripts/seed.py
GALERIA_BANCO=data/dev.db GALERIA_SEM_FUNDO=1 GALERIA_SENHA=dev uv run uvicorn app.main:app --port 8421
```

### Acesso pelo celular

O menu Compartilhar e a instalação como app exigem um endereço **https** que o celular alcance. A galeria não configura isso. Duas opções comuns: uma VPN pessoal com https (por exemplo, Tailscale Serve) ou um túnel/proxy reverso com certificado. Em qualquer uma, aponte para a porta da galeria e defina `GALERIA_HTTPS=1`. A galeria tem só uma senha e limita tentativas de login; prefira não a expor à internet aberta.

## Configuração

| Variável | Obrigatória | O que faz |
|---|---|---|
| `GALERIA_SENHA` | não | Cria uma conta local em banco vazio. Deixe vazia para entrar com uma conta da nuvem. |
| `GALERIA_HOST`, `GALERIA_PORTA` | não | Endereço de escuta. Padrão `127.0.0.1:8420`. |
| `GALERIA_HTTPS` | não | `1` quando o acesso é por https: o cookie de sessão só trafega em conexão segura. |
| `GALERIA_BANCO` | não | Caminho do banco SQLite. Padrão `data/galeria.db`. |
| `GALERIA_MODELO` | não | Modelo Laya usado. Padrão `convaiinnovations/laya-multilingual`. |
| `GALERIA_MODELO_REVISAO` | não | Versão do modelo no Hugging Face. O modelo padrão já vem com uma versão fixada; outros usam a mais recente. |
| `GALERIA_DESCARGA_MINUTOS` | não | Minutos sem uso até um modelo (Laya, busca por ideias ou OCR) sair da memória. Padrão `5`; aceita frações. `0` mantém carregado. |
| `GALERIA_LIMITE_REVISAO` | não | Confiança abaixo da qual o link vai para "A revisar". Padrão `0.85`. |
| `GALERIA_FUSO` | não | Fuso das datas. Padrão `America/Sao_Paulo`. |
| `GALERIA_SEM_FUNDO` | não | `1` desliga a busca de metadados e a classificação (testes e demonstração). |
| `GALERIA_EMAIL` | não | E-mail da conta padrão criada automaticamente com `GALERIA_SENHA`. Padrão `local@acervo.local`. |
| `GALERIA_NUVEM` | não | Endereço do serviço de sincronização. Já vem preenchido; vazio desliga a sincronização. |

### Sincronização entre aparelhos

Em cada aparelho, entre com o mesmo e-mail e senha. Não há chaves para copiar. O servidor sincroniza ao iniciar, segundos depois de qualquer mudança em links ou categorias e a cada cinco minutos, para receber o que mudou nos outros aparelhos. Se a conexão falhar, os dados locais continuam disponíveis e a página **Conexões** mostra o aviso. Uma conta criada só neste computador pode ser ligada à nuvem em **Conexões**; os links dos dois lados se juntam.

Em **Conexões** também se troca o e-mail e a senha. Trocar a senha desconecta os outros aparelhos. Um aparelho 180 dias sem uso precisa entrar de novo.

O botão **Conectar extensão** aparece quando a extensão está instalada e a galeria é aberta por `localhost` ou `127.0.0.1`. Ele entrega à extensão o endereço e o token da conta. Em outros endereços, use a **Conexão manual**, na mesma página.

Cada conta tem seu próprio e-mail, senha, links e categorias. O token da extensão vale só para o servidor de cada computador.

## Como testar

```sh
scripts/validate.sh   # formato, lint e testes; o hook pre-push roda o mesmo
uv run pytest         # testes do servidor
bun test tests/extension tests/nuvem # testes da extensão e do serviço na nuvem
```

Os testes não carregam o Laya nem acessam a rede.

## Estrutura

- `app/` — servidor: rotas (`main.py`), banco (`db.py`), metadados (`metadata.py`), classificação e fila (`classificador.py`), processos dos modelos (`processos.py`), páginas e arquivos estáticos.
- `android/` — aplicativo Android nativo (Kotlin + Jetpack Compose) com dashboard, categorias, Share Intent, sincronização com a nuvem e importação automática dos itens salvos do X.
- `extension/` — extensão do navegador.
- `nuvem/` — serviço de sincronização (Cloudflare Worker com banco D1).
- `scripts/` — iniciar, validar e criar dados de demonstração.
- `tests/` — testes.

### App Android (`android/`)

Para escolher a categoria ao salvar no X, conecte a mesma conta do X na tela **X.com e itens salvos**.

- No feed integrado, toque no marcador do X ou em **+ Acervo**. Posts novos são salvos após oito segundos. Escolher uma categoria pausa o contador. Para um post existente, a categoria atual vem selecionada e só muda ao confirmar.
- No app oficial do X, ligue **Abrir categoria ao salvar no app do X**, toque em **Abrir acessibilidade** e ative **Acervo · Salvos do X** nos serviços instalados. O serviço opcional verifica rótulos em português e inglês no pacote do X. O aviso não inclui o endereço do post. Por isso, o painel consulta o último salvo da sessão conectada e exige confirmação. Confira a prévia, abra o seletor de categoria e toque em **Salvar**. Toque na prévia para ler o texto completo. Se aparecer o post anterior, toque na seta circular **Atualizar post**. Se o X mudar os rótulos ou não emitir o evento, use **Compartilhar → Acervo**.
- Para interromper a detecção, desligue a opção. Para revogar a permissão, desative o serviço nas configurações de acessibilidade do Android. A importação automática é independente e pode trazer o post depois mesmo que você cancele a modal.

Para rodar testes unitários e gerar o APK de depuração:

```sh
cd android
./gradlew testDebugUnitTest assembleDebug
```

O APK é gerado em `android/app/build/outputs/apk/debug/app-debug.apk`. Para sincronizar, entre com o e-mail e a senha da conta. A classificação automática com o modelo Laya continua rodando no computador e chega ao celular pela nuvem.

Para testar com outro serviço, use `-PnuvemUrl=<endereço>`.

### Serviço na nuvem (`nuvem/`)

Só quem mantém o Acervo precisa publicar o serviço. As contas não são abertas ao público: não há cadastro pela internet.

```sh
cd nuvem
bunx wrangler@4 login                                        # abre o navegador
bunx wrangler@4 d1 migrations apply acervo-sync --remote
openssl rand -hex 32 | bunx wrangler@4 secret put SAL_SEGREDO # só na primeira vez
bunx wrangler@4 deploy
```

## Documentação

- [Arquitetura](docs/architecture.md)
- [Decisões](docs/adr/)

## Licença

Uso privado.

## Importar itens salvos do X em segundo plano

1. Recarregue a extensão em `brave://extensions` ou `chrome://extensions`. Esta versão pede também permissões de cookies e alarmes, restritas ao X para a sessão e à execução local para a retomada.
2. Abra `https://x.com/i/history`, selecione **Itens salvos** e recarregue essa página uma vez. A extensão observa uma requisição bem-sucedida feita pelo próprio X, tanto por fetch quanto por XMLHttpRequest.
3. No popup do Acervo, clique em **Importar em segundo plano**. A importação continua com o popup e a aba do X fechados; o navegador, o computador e o servidor Acervo precisam continuar funcionando.
4. Consulte o progresso ou use **Pausar importação** no popup, a partir de qualquer aba. **Retomar importação** continua do lote ainda não confirmado.

O lote fica salvo localmente antes do envio; o cursor só avança quando o Acervo confirma o recebimento. Uma interrupção entre a confirmação e o checkpoint pode reenviar o último lote, mas o servidor elimina os duplicados. Posts conhecidos são comparados pelo ID do X, inclusive após mudança do nome do perfil; posts removidos da galeria não são restaurados. As contagens de novos e existentes refletem as confirmações recebidas e podem mudar após um reenvio.

As credenciais do X ficam somente em `chrome.storage.session`, em memória, e são apagadas quando o navegador é fechado. Nunca são enviadas à galeria. Ao reabrir o navegador, abra e recarregue os itens salvos do X novamente para conectar a sessão e retomar. O progresso permanece no armazenamento local da extensão, vinculado à conta do X e à conexão com a galeria. Alterar essa conexão exige restaurá-la ou escolher **Começar do início**. Recomeçar preserva os posts já importados.

Respostas de erro, sessão inválida, cursor repetido ou formato desconhecido pausam a importação. O limite de consultas mantém a espera informada pelo X, inclusive ao tentar recomeçar. Não há geração ou imitação de identificadores de transação do site; se o X exigir um identificador novo para cada chamada, a consulta pode ser recusada. A conclusão só é indicada quando a resposta traz um fim explícito.

Em **Outras opções de importação**, na aba dos itens salvos, permanece a alternativa **Usar importação por rolagem nesta aba**. Ela precisa da aba aberta e visível; não execute as duas formas ao mesmo tempo. Uma pausa no carregamento oferece **Tentar continuar** e não confirma o fim da lista.

### Verificação da extensão em navegador

O teste `scripts/test-extension-browser.cjs` carrega a extensão real em um perfil temporário do Chromium com conta, cookies e posts fictícios. Ele verifica se o painel do Acervo abre ao salvar um post nos dois layouts do X — o clássico e o novo, sem `data-testid` — e se a importação de duas páginas termina com a aba do X e o popup fechados. Usa uma instalação externa de `playwright-core` e um Chromium com suporte a carregar extensões por linha de comando:

```sh
ACERVO_PLAYWRIGHT_MODULE=/caminho/para/playwright-core \
ACERVO_CHROMIUM=/caminho/para/chromium \
bun scripts/test-extension-browser.cjs
```

O teste informa o diretório temporário das capturas em viewport mobile e desktop. `ACERVO_SCREENSHOTS` permite escolher um diretório existente. O perfil temporário é removido ao encerrar o teste. A validação padrão (`scripts/validate.sh`) inclui os testes unitários da extensão com Bun, além das verificações Python.
