# 0005. Rodar os modelos em processos separados

- Status: Aceito
- Data: 2026-12-23
- Altera: 0002 (o modelo deixa de rodar dentro do processo do servidor)

## Contexto

O servidor ocupava cerca de 1,9 GB de RAM e 1,8 GB de GPU o dia todo para poucas classificações. Sem os modelos, ele usa cerca de 60 MB. Apagar o Laya dentro do mesmo processo libera a maior parte da GPU, mas não a RAM: PyTorch e CUDA continuam presos ao processo.

## Decisão

Laya, MiniLM e RapidOCR rodam cada um num processo próprio (`app/processos.py`), iniciado no primeiro pedido e encerrado após cinco minutos sem uso (`GALERIA_DESCARGA_MINUTOS`).

- O servidor decide encerrar, com a mesma trava dos pedidos. Assim, um pedido nunca chega a um processo que está saindo.
- A comunicação usa um par de sockets. Se o servidor morrer, a conexão se fecha e o processo do modelo sai, mesmo no meio de um pedido.
- As funções são puras, então uma queda repete o pedido uma vez. Na segunda, o erro segue o caminho normal.
- A versão do Laya é fixada e carregada da cópia local, sem consultar a internet. Atualizar o modelo passa a ser uma mudança explícita.

## Alternativas

- Descarregar no mesmo processo: medido, a RAM não volta.
- `multiprocessing`: `fork` não funciona com CUDA, e `spawn` mantém um processo auxiliar e reimporta o servidor.
- Reescrever o servidor em outra linguagem: pouparia cerca de 50 MB, pois o consumo vem dos modelos.

## Consequências

- O primeiro pedido após uma pausa espera o modelo carregar: cerca de 3 a 5 segundos para o Laya e 1 segundo para a busca.
- Enquanto os modelos estão em uso, o consumo é parecido com o anterior.
