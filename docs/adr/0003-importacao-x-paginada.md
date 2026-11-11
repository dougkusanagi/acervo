# 0003. Importar itens salvos por consultas paginadas no navegador

- Status: Aceito
- Data: 2026-11-11
- Substitui: 0001

## Contexto

A importação por rolagem depende do carregamento da página. O usuário relatou interrupções em segundo plano e pediu uma alternativa sem API paga, em branch separada. O navegador autenticado não está disponível para automação nesta sessão. Não foi possível confirmar uma consulta numa conta real.

## Decisão

A extensão observa uma requisição GET bem-sucedida de bookmarks feita pelo X em fetch ou XMLHttpRequest e valida host, operação, ausência de pasta/busca, cabeçalhos e conta local. Não fixa query IDs nem copia cookies para o servidor. Reproduz a consulta no serviço da extensão com credenciais do navegador e paginação pelo cursor retornado.

Cabeçalhos de autenticação capturados ficam somente em `chrome.storage.session`, em memória. A permissão `cookies`, restrita ao host X, permite conferir conta e CSRF antes de consultar e enviar. O armazenamento local guarda lote pendente, cursor, histórico de cursores, contagens, conta e assinatura SHA-256 do token de destino; não duplica o token do Acervo. O popup pode iniciar, pausar e retomar de qualquer aba. Alarmes recuperam a execução quando o serviço é suspenso.

O cursor só avança depois da confirmação de todos os posts do lote. Um reenvio após interrupção é esperado e passa pela deduplicação existente do servidor. Posts conhecidos são comparados pelo ID, sem restaurar removidos. O limite informado pelo X pausa e impede reinício antecipado. Fim ambíguo, sessão recusada e formato desconhecido pausam. Não são gerados ou reutilizados identificadores de transação para contornar verificações do X.

## Alternativas

- Rolagem da página: preservada como alternativa manual, mas não resolve a suspensão da aba.
- API oficial paga: excluída pelo orçamento informado pelo usuário.
- Navegador headless auxiliar: exigiria outro programa e continuaria dependendo de carregamento da página.
- Sessão no servidor: exigiria transmitir credenciais do X para a VPS, sem necessidade para este fluxo.

## Consequências

- O fluxo implementado não depende de aba visível, API paga ou conta de desenvolvedor. Foi validado com extensão real e respostas simuladas, inclusive ao fechar a aba e o popup.
- A compatibilidade com a conta real ainda precisa ser validada. O X pode mudar o endpoint, o formato ou exigir cabeçalhos por requisição; nesses casos a consulta pode ser recusada. Não há garantia de ausência de bloqueios.
- O navegador e o Acervo precisam funcionar durante a coleta. Após fechar o navegador, é necessário reconectar a sessão do X para retomar; o progresso permanece.
- Permissões de cookies e alarmes são novas. Cookies e cabeçalhos do X nunca são enviados à API do Acervo.
- A persistência local contém o conteúdo de um lote pendente. O servidor continua sendo a fonte dos posts importados e de sua classificação; não há mudança no esquema do banco.

## Referências

- https://developer.chrome.com/docs/extensions/develop/concepts/network-requests
- https://developer.chrome.com/docs/extensions/develop/concepts/service-workers/lifecycle
- https://developer.chrome.com/docs/extensions/reference/api/storage
