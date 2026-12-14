"""Busca multilíngue local com MiniLM quantizado e similaridade de cosseno."""

import hashlib
import threading
from functools import cache
from itertools import batched

from . import db

MODELO = "Xenova/paraphrase-multilingual-MiniLM-L12-v2"
REVISAO = "2c4055b12046f11709e9df2c122e59ffbdc2f900"
LIMIAR = 0.35
_trava = threading.Lock()


@cache
def _modelo():
    import onnxruntime as ort
    from huggingface_hub import hf_hub_download
    from tokenizers import Tokenizer

    def arquivo(nome):
        return hf_hub_download(MODELO, nome, revision=REVISAO, local_files_only=True)

    tokenizer = Tokenizer.from_file(arquivo("tokenizer.json"))
    tokenizer.enable_truncation(max_length=128)
    tokenizer.enable_padding(pad_id=tokenizer.token_to_id("<pad>") or 0, pad_token="<pad>")
    opcoes = ort.SessionOptions()
    opcoes.intra_op_num_threads = 4
    sessao = ort.InferenceSession(arquivo("onnx/model_quantized.onnx"), opcoes, providers=["CPUExecutionProvider"])
    return tokenizer, sessao


def _vetores(textos):
    import numpy as np

    tokenizer, sessao = _modelo()
    tokens = tokenizer.encode_batch(textos)
    mascara = np.array([t.attention_mask for t in tokens], dtype=np.int64)
    entradas = {
        "input_ids": np.array([t.ids for t in tokens], dtype=np.int64),
        "attention_mask": mascara,
        "token_type_ids": np.zeros_like(mascara),
    }
    estados = sessao.run(None, entradas)[0]
    soma = (estados * mascara[:, :, None].astype(np.float32)).sum(axis=1)
    return soma / np.maximum(np.linalg.norm(soma, axis=1, keepdims=True), 1e-9)


def _indice(con, onde, args):
    import numpy as np

    linhas = con.execute(
        f"""SELECT l.id, l.url, l.titulo, l.texto, l.autor, l.dominio, o.texto AS ocr, v.chave, v.vetor
            FROM links l LEFT JOIN busca_ocr o ON o.link_id = l.id AND o.imagem = l.imagem
            LEFT JOIN busca_vetores v ON v.link_id = l.id
            WHERE {onde} ORDER BY l.criado_em DESC, l.id DESC""",
        args,
    ).fetchall()
    indice = {}
    pendentes = []
    for l in linhas:
        texto = "\n".join(p for p in (l["titulo"], l["ocr"], l["texto"], l["autor"], l["dominio"]) if p)
        chave = hashlib.sha256((REVISAO + texto).encode()).digest()
        if chave == l["chave"] and len(l["vetor"]) == 384 * 4:
            indice[l["id"]] = np.frombuffer(l["vetor"], dtype=np.float32)
        else:
            pendentes.append((l["id"], l["url"], chave, texto))
    for lote in batched(pendentes, 16):
        vetores = _vetores([item[3] for item in lote])
        with con:
            for (lid, url, chave, _), vetor in zip(lote, vetores, strict=True):
                indice[lid] = vetor
                con.execute(
                    """INSERT OR REPLACE INTO busca_vetores(link_id, chave, vetor)
                       SELECT id, ?, ? FROM links WHERE id = ? AND url = ? AND conta_id = ? AND excluido_em IS NULL""",
                    (chave, vetor.tobytes(), lid, url, args[0]),
                )
    return [l["id"] for l in linhas], indice


def buscar(con, q, onde, args):
    import numpy as np

    with _trava:
        consulta = _vetores([q])[0]
        ids, indice = _indice(con, onde, args)
        if not ids:
            return []
        pontos = np.stack([indice[i] for i in ids]) @ consulta
        return [ids[i] for i in np.argsort(-pontos, kind="stable") if pontos[i] >= LIMIAR]


if __name__ == "__main__":
    from huggingface_hub import hf_hub_download

    for nome in ("tokenizer.json", "onnx/model_quantized.onnx"):
        hf_hub_download(MODELO, nome, revision=REVISAO)
    _modelo()
    db.iniciar()
    with db.conectar() as con:
        for conta in con.execute("SELECT id FROM contas").fetchall():
            ids, _ = _indice(con, *db.filtro_sql(conta["id"], "", "", False))
            print(f"{len(ids)} links indexados.")
