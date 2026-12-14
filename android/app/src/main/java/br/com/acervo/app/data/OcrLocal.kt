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
 * Só é acionado quando o post tem imagem e pouco texto, para ajudar a sugerir a categoria na hora.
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
                val data = resp.body?.bytes() ?: return ""
                if (data.size > LIMITE_BYTES) return ""
                data
            }
        } catch (_: Exception) {
            return ""
        }

        val bitmap = try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        } ?: return ""

        return try {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val input = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine { cont ->
                recognizer.process(input)
                    .addOnSuccessListener { result ->
                        val texto = result.text.replace(Regex("\\s+"), " ").trim().take(1000)
                        if (cont.isActive) cont.resume(texto)
                    }
                    .addOnFailureListener {
                        if (cont.isActive) cont.resume("")
                    }
            }
        } catch (_: Exception) {
            ""
        } finally {
            bitmap.recycle()
        }
    }
}
