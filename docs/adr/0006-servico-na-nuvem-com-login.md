# 0006 — Serviço na nuvem com login por e-mail e senha

- **Status:** Aceito
- **Data:** 2026-12-24

## Contexto

O ADR 0004 fez cada aparelho falar direto com a API do Cloudflare D1. Por isso, cada computador e celular precisava do ID da conta, do ID do banco e de uma chave da Cloudflare. Copiar esses valores era trabalhoso e arriscado: a chave abre todos os bancos D1 da conta, e quem a tem lê e altera os dados de qualquer pessoa.

## Decisão

1. **Um Cloudflare Worker (`nuvem/`) é o único com acesso ao D1.** Os aparelhos entram com e-mail e senha e recebem uma sessão própria. O serviço entrega só os dados da conta da sessão.
2. **O aparelho calcula o PBKDF2** (SHA-256, 200 mil iterações) e envia só o resultado. O plano gratuito limita cada pedido a 10 ms de processamento, o que não comporta esse cálculo no Worker. A nuvem guarda o SHA-256 do resultado; os hashes antigos continuam aceitos e mudam de formato na troca de senha.
3. **Sessões por aparelho**, guardadas na nuvem só como hash. Vencem após 180 dias sem uso. Trocar a senha encerra as dos outros aparelhos.
4. **Sem cadastro pela internet.** "Criar conta" cria uma conta só no aparelho. Há limite de tentativas por endereço e por conta, e o serviço não revela se um e-mail existe.
5. **O token da extensão deixa de ser sincronizado**: vale para o servidor de cada computador.

## Alternativas consideradas

- **Manter o acesso direto ao D1**: descartado pelos motivos do contexto.
- **Calcular o PBKDF2 no Worker**: exige plano pago ou menos iterações.
- **Hospedar o servidor Python inteiro**: exigiria também tirar os modelos do computador, assunto separado em `docs/plans/laya-fora-do-pc.md`.

## Consequências

- Há um segundo componente para publicar. O endereço dele fica no código do servidor e do app.
- Versões antigas usam a chave da Cloudflare e param de sincronizar quando ela for revogada. É preciso atualizar todos os aparelhos antes.
- Os hashes antigos contêm o próprio valor que o aparelho envia para entrar. Quem copiou o banco antes desta mudança pode usá-lo até a troca da senha.
- A regra "vence a mudança mais recente" do ADR 0004 não muda.
