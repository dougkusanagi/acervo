"""Busca local que combina significado (MiniLM multilíngue quantizado) e palavras (BM25)."""

import hashlib
import math
import re
import threading
import unicodedata
from collections import Counter
from functools import cache
from itertools import batched

from . import db, processos

MODELO = "Xenova/paraphrase-multilingual-MiniLM-L12-v2"
REVISAO = "2c4055b12046f11709e9df2c122e59ffbdc2f900"
LIMIAR = 0.35  # semelhança mínima para um link entrar só pelo significado
COBERTURA = 0.34  # parte da busca, pesada pela raridade das palavras, para entrar só por elas
OCR_NO_VETOR = 300  # o modelo lê 128 tokens; o texto da imagem não pode tomar o lugar do texto do post
_VAZIAS = re.compile(
    r"as?|os?|um|umas?|uns|d[eoa]s?|em|n[oa]s?|aos?|e|ou|que|se|com|sem|por|para|pr[ao]|como|m(eu|inha)s?|ess[ea]|isso"
    r"|est[ea]|isto|the|an|of|in|on|to|for|and|or|with|from|is|are|how|my|this|that"
)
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


def _vetores_local(textos):
    """Roda no processo do modelo."""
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


_trabalhador = processos.Trabalhador("app.semantica", "_vetores_local")


def _vetores(textos):
    return _trabalhador.pedir(list(textos))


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
        partes = (l["titulo"], l["texto"], l["autor"], (l["ocr"] or "")[:OCR_NO_VETOR])
        texto = "\n".join(p for p in partes if p)
        chave = hashlib.sha256((REVISAO + texto).encode()).digest()
        if chave == l["chave"] and len(l["vetor"]) == 384 * 4:
            indice[l["id"]] = np.frombuffer(l["vetor"], dtype=np.float32)
        else:
            pendentes.append((l["id"], l["url"], chave, texto))
    for lote in batched(pendentes, 16):
        vetores = _vetores([item[3] for item in lote])
        for (lid, url, chave, _), vetor in zip(lote, vetores, strict=True):
            indice[lid] = vetor
            con.execute(
                """INSERT OR REPLACE INTO busca_vetores(link_id, chave, vetor)
                   SELECT id, ?, ? FROM links WHERE id = ? AND url = ? AND conta_id = ? AND excluido_em IS NULL""",
                (chave, vetor.tobytes(), lid, url, args[0]),
            )
        con.commit()  # sem `with con`, que fecharia a conexão de quem chamou
    return linhas, indice


def _palavras(texto):
    sem_acento = "".join(c for c in unicodedata.normalize("NFD", texto.lower()) if not unicodedata.combining(c))
    return [p for p in re.findall(r"[^\W_]+", sem_acento) if not _VAZIAS.fullmatch(p)]


def _por_palavras(q, linhas):
    """Para cada link, a nota BM25 e a parte da busca que ele cobre (0 a 1)."""
    busca = set(_palavras(q))
    textos = [
        _palavras("\n".join(l[c] or "" for c in ("titulo", "texto", "autor", "ocr", "dominio"))) if busca else []
        for l in linhas
    ]
    contagens = [Counter(p for p in t if p in busca) for t in textos]
    em_quantos = Counter(p for c in contagens for p in c)
    n = len(linhas)
    peso = {p: math.log(1 + (n - em_quantos[p] + 0.5) / (em_quantos[p] + 0.5)) for p in busca}
    total = sum(peso.values()) or 1
    media = sum(map(len, textos)) / n or 1
    notas = [
        sum(peso[p] * v * 2.2 / (v + 1.2 * (0.25 + 0.75 * len(t) / media)) for p, v in c.items())
        for c, t in zip(contagens, textos, strict=True)
    ]
    return notas, [sum(peso[p] for p in c) / total for c in contagens]


def _posicoes(notas):
    """Posição de cada nota na ordem decrescente; empate mantém o link mais recente antes."""
    posicoes = [0] * len(notas)
    for posicao, i in enumerate(sorted(range(len(notas)), key=lambda i: -notas[i])):
        posicoes[i] = posicao
    return posicoes


def buscar(con, q, onde, args):
    """Ids em ordem de relevância. Quem vai bem nas duas listas, significado e palavras, fica no topo."""
    import numpy as np

    with _trava:
        consulta = _vetores([q])[0]
        linhas, indice = _indice(con, onde, args)
    if not linhas:
        return []
    semelhanca = (np.stack([indice[l["id"]] for l in linhas]) @ consulta).tolist()
    notas, cobertura = _por_palavras(q, linhas)
    por_ideia, por_palavra = _posicoes(semelhanca), _posicoes(notas)
    pontos = {
        i: 1 / (10 + por_ideia[i]) + (1 / (10 + por_palavra[i]) if notas[i] else 0)
        for i in range(len(linhas))
        if semelhanca[i] >= LIMIAR or cobertura[i] >= COBERTURA
    }
    return [linhas[i]["id"] for i in sorted(pontos, key=lambda i: -pontos[i])]


if __name__ == "__main__":
    from huggingface_hub import hf_hub_download

    for nome in ("tokenizer.json", "onnx/model_quantized.onnx"):
        hf_hub_download(MODELO, nome, revision=REVISAO)
    db.iniciar()
    with db.conectar() as con:
        for conta in con.execute("SELECT id FROM contas").fetchall():
            linhas, _ = _indice(con, *db.filtro_sql(conta["id"], "", "", False))
            print(f"{len(linhas)} links indexados.")
