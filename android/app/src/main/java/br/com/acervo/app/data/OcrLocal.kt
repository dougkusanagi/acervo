package br.com.acervo.app.data

import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * OCR local 100% offline usando ML Kit Text Recognition.
 * Usado na sugestão de categoria e na leitura das imagens antigas.
 */
object OcrLocal {
    private const val LIMITE_BYTES = 5_000_000
    private const val LIMITE_TEXTO_CURTO = 160

    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun precisaOcr(titulo: String, texto: String, imagem: String): Boolean {
        if (imagem.isBlank()) return false
        return "$titulo $texto".trim().length < LIMITE_TEXTO_CURTO
    }

    suspend fun extrairTextoImagem(urlImagem: String): String {
        val url = urlImagem.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) return ""

        val bytes = try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return ""
                val ct = resp.header("Content-Type").orEmpty()
                if (ct.isNotBlank() && !ct.contains("image", ignoreCase = true)) return ""
                val body = resp.body ?: return ""
                if (body.contentLength() > LIMITE_BYTES) return ""
                val source = body.source()
                if (source.request(LIMITE_BYTES + 1L)) return ""
                source.readByteArray()
            }
        } catch (_: Exception) {
            return ""
        }

        val bitmap = try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 2048) opts.inSampleSize *= 2
            opts.inJustDecodeBounds = false
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Exception) {
            null
        } ?: return ""

        return try {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val input = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine { cont ->
                recognizer.process(input)
                    .addOnCompleteListener { recognizer.close(); bitmap.recycle() }
                    .addOnSuccessListener { result ->
                        val texto = result.text.replace(Regex("\\s+"), " ").trim().take(1000)
                        if (cont.isActive) cont.resume(texto)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume("")
                    }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }
    }
}
