# 0002. Categorizar com o modelo Laya e categorias fixas

- Status: Aceito
- Data: 2026-11-11

## Contexto

O pedido era categorizar com uma versão aberta do modelo Jev. O Jev não tem pesos públicos. O dono do projeto escolheu o `convaiinnovations/laya-multilingual` (Apache-2.0), um modelo de decisão que escolhe entre opções dadas e não gera texto.

## Decisão

Cada link é classificado com uma pergunta do tipo `choice`, cujas opções são as categorias cadastradas (nome e descrição). O modelo roda dentro do processo do servidor. A escolha manual do usuário prevalece e não é refeita.

## Alternativas

- LLM generativo local: criaria categorias sozinho, mas não foi o modelo escolhido.
- Outras alternativas abertas ao Jev (Kev-9B, openjev): não escolhidas pelo dono do projeto.

## Consequências

- O modelo é pequeno (322 milhões de parâmetros, cerca de 2 GB de GPU) e classifica em milissegundos.
- As categorias são fixas e limitadas a 20, limite indicado no cartão do modelo.
- Sem treino, a precisão é baixa: 7 acertos em 14 textos num teste local com 9 categorias. O cartão do modelo confirma que ele precisa de ajuste fino e que a confiança vem sem calibração. Por isso existem a lista "A revisar" e a correção manual.
- Um ajuste fino com as correções do usuário é possível (`laya.train`), mas não foi feito.
