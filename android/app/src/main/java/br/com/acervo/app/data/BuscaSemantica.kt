package br.com.acervo.app.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import com.google.gson.stream.JsonReader
import java.io.FileInputStream
import java.io.Reader
import java.nio.ByteBuffer
import java.nio.LongBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.text.Normalizer
import kotlin.math.sqrt

// Segmentação Unigram do MiniLM multilíngue. Escolhe o caminho de maior soma de
// log-probabilidades por palavra e reserva duas posições para <s> e </s>.
internal class Tokenizador(reader: Reader) {
    private data class Peca(val id: Long, val peso: Double)
    private val vocab = HashMap<String, Peca>()
    private var maior = 0
    private var minimo = 0.0

    init {
        JsonReader(reader).use { json ->
            json.beginObject()
            while (json.nextName() != "model") json.skipValue()
            json.beginObject()
            while (json.nextName() != "vocab") json.skipValue()
            json.beginArray()
            var id = 0L
            while (json.hasNext()) {
                json.beginArray()
                val p = json.nextString()
                val peso = json.nextDouble()
                vocab[p] = Peca(id++, peso)
                maior = maxOf(maior, p.length)
                minimo = minOf(minimo, peso)
                json.endArray()
            }
        }
    }

    fun tokens(texto: String): LongArray {
        val ids = mutableListOf(0L)
        val normal = Normalizer.normalize(texto.take(4096), Normalizer.Form.NFKC)
        for (parte in Regex("\\S+").findAll(normal)) {
            val palavra = "▁" + parte.value
            val n = palavra.length
            val pontos = DoubleArray(n + 1) { Double.NEGATIVE_INFINITY }
            val anterior = IntArray(n + 1)
            val caminho = LongArray(n + 1)
            pontos[0] = 0.0
            for (i in 0 until n) {
                if (!pontos[i].isFinite()) continue
                val proximo = i + Character.charCount(palavra.codePointAt(i))
                for (j in proximo..minOf(n, i + maior)) {
                    val p = vocab[palavra.substring(i, j)]
                        ?: if (j == proximo) Peca(3L, minimo - 10) else continue
                    if (pontos[i] + p.peso > pontos[j]) {
                        pontos[j] = pontos[i] + p.peso
                        anterior[j] = i
                        caminho[j] = p.id
                    }
                }
            }
            val pedacos = mutableListOf<Long>()
            var i = n
            while (i > 0) {
                pedacos.add(caminho[i])
                i = anterior[i]
            }
            for (id in pedacos.asReversed()) {
                if (id != 3L || ids.last() != 3L) ids.add(id)
                if (ids.size == 127) break
            }
            if (ids.size == 127) break
        }
        ids.add(2L)
        return ids.toLongArray()
    }
}

class BuscaSemantica(context: Context) {
    private val assets = context.applicationContext.assets
    private val tokenizer by lazy { Tokenizador(assets.open("tokenizer.json").bufferedReader()) }
    private val env by lazy { OrtEnvironment.getEnvironment() }
    private val sessao by lazy {
        assets.openFd("model_quantized.onnx").use { fd ->
            FileInputStream(fd.fileDescriptor).channel.use { canal ->
                val modelo = canal.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.length)
                OrtSession.SessionOptions().use { op ->
                    op.setIntraOpNumThreads(2)
                    env.createSession(modelo, op)
                }
            }
        }
    }

    internal fun vetor(texto: String): FloatArray {
        val ids = tokenizer.tokens(texto)
        val forma = longArrayOf(1, ids.size.toLong())
        fun tensor(valores: LongArray) = OnnxTensor.createTensor(env, LongBuffer.wrap(valores), forma)
        tensor(ids).use { entrada ->
            tensor(LongArray(ids.size) { 1L }).use { mascara ->
                tensor(LongArray(ids.size)).use { tipos ->
                    val dados = mapOf("input_ids" to entrada, "attention_mask" to mascara, "token_type_ids" to tipos)
                    sessao.run(dados).use { saida ->
                        val buffer = (saida[0] as OnnxTensor).floatBuffer
                        val soma = FloatArray(384)
                        repeat(ids.size) { for (i in soma.indices) soma[i] += buffer.get() }
                        val norma = sqrt(soma.sumOf { it.toDouble() * it }).coerceAtLeast(1e-9)
                        return FloatArray(384) { (soma[it] / norma).toFloat() }
                    }
                }
            }
        }
    }

    @Synchronized
    fun buscar(banco: BancoLocal, links: List<LinkItem>, q: String, ativo: () -> Boolean): List<LinkItem> {
        if (!ativo() || links.isEmpty()) return emptyList()
        val consulta = vetor(q.take(200))
        val resultados = mutableListOf<Pair<LinkItem, Double>>()
        val sha = MessageDigest.getInstance("SHA-256")
        for (l in links) {
            if (!ativo()) return emptyList()
            val ocr = banco.lerOcr(l)
            val texto = listOf(l.titulo, ocr, l.texto, l.autor, l.dominio).filter { it.isNotBlank() }.joinToString("\n")
            val chave = android.util.Base64.encodeToString(sha.digest(("minilm-v1:" + texto).toByteArray()), android.util.Base64.NO_WRAP)
            val blob = banco.readableDatabase.rawQuery(
                "SELECT vetor FROM busca_vetores WHERE link_id=? AND chave=?", arrayOf(l.id.toString(), chave)
            ).use { if (it.moveToFirst()) it.getBlob(0) else null }
            val v = if (blob?.size == 384 * 4) {
                FloatArray(384).also { ByteBuffer.wrap(blob).asFloatBuffer().get(it) }
            } else {
                val novo = vetor(texto)
                val bytes = ByteBuffer.allocate(384 * 4)
                bytes.asFloatBuffer().put(novo)
                banco.writableDatabase.execSQL(
                    "INSERT OR REPLACE INTO busca_vetores SELECT id, ?, ? FROM links WHERE id=? AND conta_id=? AND excluido_em IS NULL",
                    arrayOf(chave, bytes.array(), l.id, l.contaId)
                )
                novo
            }
            val score = v.indices.sumOf { v[it].toDouble() * consulta[it] }
            if (score >= 0.35) resultados.add(l to score)
        }
        return resultados.sortedByDescending { it.second }.map { it.first }
    }
}
