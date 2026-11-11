# Acervo

Galeria pessoal para guardar links e posts do X, organizados por assunto por um modelo que roda na sua máquina.

## Funcionalidades

- Salvar qualquer link colando o endereço na galeria. A galeria busca título, texto e imagem.
- Ver a categoria sugerida pelo modelo antes de salvar e trocá-la, na galeria, no celular e na extensão.
- Importar os itens salvos do X em `https://x.com/i/history` com a extensão do navegador, usando a sua sessão.
- Salvar a página aberta pela extensão.
- Ao salvar um post no X (botão de itens salvos), a extensão oferece guardá-lo também na galeria. Ela mostra a categoria sugerida e salva sozinha em 8 segundos se você não mexer. Dá para desligar nas opções.
- Receber links do menu Compartilhar do celular, com a galeria instalada como app (exige https).
- Categorizar cada link com o modelo aberto [Laya Multilingual](https://huggingface.co/convaiinnovations/laya-multilingual).
- Criar, editar e remover categorias (até 20) e reclassificar os links.
- Corrigir a categoria à mão. A lista "A revisar" mostra os links em que o modelo teve pouca certeza.
- Buscar por texto, autor ou endereço e filtrar por categoria.
- Remover um link, com opção de desfazer. Um item removido não volta numa nova importação.
- Tema claro, escuro ou do sistema.

## Limites conhecidos

- O Laya escolhe entre as categorias que você define; ele não cria categorias. Num teste com 14 textos e 9 categorias, sem treino, ele acertou 7. Use "A revisar" e a correção manual. Descrições claras das categorias ajudam.
- A importação e a captura automática leem a página do X. Elas foram testadas numa página com a mesma marcação do X, não numa conta real. Se o X mudar a página, os arquivos `extension/extrair.js` e `extension/capturar.js` precisam de ajuste.
- O X proíbe automação nos termos de uso. A extensão rola a lista devagar e só lê; o risco de usar é seu.
- As imagens dos cartões são carregadas do site de origem. Se o post for apagado, a imagem some.
- Posts privados do X colados como link ficam sem texto. Salve-os pela extensão, que lê a página aberta.

## Stack

Python 3.12+, FastAPI, SQLite, Jinja2, JavaScript sem framework. Classificação com `laya` (PyTorch). Extensão Chrome Manifest V3.

## Requisitos

- [uv](https://docs.astral.sh/uv/)
- GPU NVIDIA é opcional: o modelo tem 322 milhões de parâmetros e também roda em CPU. Em GPU ele ocupa cerca de 2 GB.
- Cerca de 6 GB de disco para o PyTorch e 650 MB para o modelo, baixado na primeira classificação.

## Como rodar

```sh
git config core.hooksPath .githooks   # ativa a validação antes do push
cp .env.example .env                  # defina GALERIA_SENHA
uv sync
scripts/rodar.sh
```

Abra <http://localhost:8420> e entre com a senha do `.env`. A página **Conexões** mostra como instalar a extensão (pasta `extension/`) e importar os itens salvos do X.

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
| `GALERIA_SENHA` | sim | Senha de entrada. Sem ela ninguém entra. |
| `GALERIA_HOST`, `GALERIA_PORTA` | não | Endereço de escuta. Padrão `127.0.0.1:8420`. |
| `GALERIA_HTTPS` | não | `1` quando o acesso é por https: o cookie de sessão só trafega em conexão segura. |
| `GALERIA_BANCO` | não | Caminho do banco SQLite. Padrão `data/galeria.db`. |
| `GALERIA_MODELO` | não | Modelo Laya usado. Padrão `convaiinnovations/laya-multilingual`. |
| `GALERIA_LIMITE_REVISAO` | não | Confiança abaixo da qual o link vai para "A revisar". Padrão `0.85`. |
| `GALERIA_FUSO` | não | Fuso das datas. Padrão `America/Sao_Paulo`. |
| `GALERIA_SEM_FUNDO` | não | `1` desliga a busca de metadados e a classificação (testes e demonstração). |

Não há cadastro de usuários. O token da extensão é gerado na primeira execução e fica na página Conexões.

## Como testar

```sh
scripts/validate.sh   # formato, lint e testes; o hook pre-push roda o mesmo
uv run pytest         # só os testes
```

Os testes não carregam o modelo nem acessam a rede.

## Estrutura

- `app/` — servidor: rotas (`main.py`), banco (`db.py`), metadados (`metadata.py`), classificação e fila (`classificador.py`), páginas e arquivos estáticos.
- `extension/` — extensão do navegador.
- `scripts/` — iniciar, validar e criar dados de demonstração.
- `tests/` — testes.

## Documentação

- [Arquitetura](docs/architecture.md)
- [Decisões](docs/adr/)

## Licença

Uso privado.

Se o X parar de carregar posts durante a importação, a extensão oferece **Tentar continuar**, sem voltar ao início. Uma pausa no carregamento não confirma que todos os itens foram importados. Mantenha a aba aberta; ela pode ficar em segundo plano.

Ao reencontrar lotes inteiros de posts já importados ou removidos, a extensão reduz a espera entre as rolagens. Ela mantém a sobreposição da leitura e volta ao ritmo normal quando encontra posts novos ou aguarda o X carregar.

Antes de importar, a extensão consulta os endereços do X já conhecidos pelo Acervo e dispensa extrair e reenviar esses posts. Itens removidos continuam ignorados. Se a consulta falhar, a verificação de duplicados continua no envio normal.
