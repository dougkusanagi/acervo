# Plano de implementação — Laya fora do PC

Tipo: contínuo

## Objetivo

Permitir que a categorização automática com o modelo System 1 **Laya** funcione sem depender do PC ligado, mantendo privacidade, boa latência e o mesmo contrato de decisão calibrada com a fila **A revisar**.

## Possibilidades avaliadas

### Opção 1 — Hugging Face Spaces privado (Docker + Laya)

- **Como funciona:** subir um Space privado com container Docker (plano gratuito CPU com 16 GB de RAM) expondo uma rota autenticada por token que recebe `{texto, categorias}` e devolve `{choice, answer_confidence}`.
- **Prós:**
  - Não ocupa espaço nem RAM no celular;
  - Reaproveita o mesmo código Python do Laya já usado no PC;
  - Gratuito no tier básico de CPU.
- **Pontos de atenção:**
  - Depende de internet e pode sofrer *cold start* quando o Space hiberna por inatividade;
  - Exige configurar token de autenticação do Space no app Android.
- **Passos previstos:**
  - [ ] Criar Dockerfile minimalista com FastAPI + `laya` + token Bearer.
  - [ ] Adicionar configuração opcional de endpoint remoto do Laya nas conexões do app Android.
  - [ ] Usar o endpoint no `ShareActivity` e no `SyncWorker` com fallback silencioso para a fila do PC.

### Opção 3 — Laya offline direto no Android (ONNX Runtime)

- **Como funciona:** exportar `convaiinnovations/laya-multilingual` para **ONNX quantizado (INT8, ~320 MB)** e executá-lo localmente no Android com `onnxruntime-android` + tokenizador compatível, baixando o arquivo do modelo sob demanda na primeira ativação (fora do APK).
- **Prós:**
  - 100% offline, privado e sem *cold start* de nuvem;
  - Roda com folga em aparelhos modernos (ex.: Galaxy S24) junto com o OCR local via ML Kit;
  - Zero dependência de servidor externo ou do PC ligado.
- **Pontos de atenção:**
  - Requer pipeline de exportação e validação de paridade entre o Laya PyTorch e o ONNX quantizado;
  - Consome ~320 MB de armazenamento local no aparelho (baixados uma única vez).
- **Passos previstos:**
  - [ ] Exportar e validar `laya-multilingual` em ONNX INT8 comparando previsões e confiança com o modelo PyTorch.
  - [ ] Integrar `onnxruntime-android` e download sob demanda com barra de progresso em **Conexões**.
  - [ ] Acionar o classificador local no `ShareActivity`, na importação do X e no `SyncWorker`, combinado ao `OcrLocal` (ML Kit).

## Próximo passo

Decidir qual das duas opções priorizar (ou combinar: Opção 3 como padrão offline no celular e Opção 1 como fallback opcional).
