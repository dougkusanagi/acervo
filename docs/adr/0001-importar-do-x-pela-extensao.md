# 0001. Importar os itens salvos do X pela extensão do navegador

- Status: Substituído por 0003
- Data: 2026-11-11

## Contexto

O X não exporta os itens salvos. A API oficial lê os itens, mas é paga por uso e exige conta de desenvolvedor. O dono do projeto escolheu usar o navegador em que já está logado.

## Decisão

Uma extensão do navegador lê os posts da página `x.com/i/bookmarks`, rolando a lista, e envia os dados ao servidor. O servidor nunca recebe senha nem cookies do X.

## Alternativas

- API oficial do X: permitida pelos termos e estável, mas tem custo e exige cadastro de desenvolvedor. Não escolhida pelo dono do projeto.
- Importar um arquivo exportado por outra extensão: depende de ferramenta de terceiros e de sincronização manual.
- Automação no servidor com os cookies da sessão: exigiria guardar credenciais do X no servidor.

## Consequências

- Sem custo e sem credenciais do X no servidor.
- Automação contraria os termos de uso do X; o risco é do dono da conta.
- A leitura depende da marcação da página do X (`extension/extrair.js`) e quebra se ela mudar.
- A mesma extensão serve para salvar qualquer página, inclusive posts privados que o servidor não consegue ler.
