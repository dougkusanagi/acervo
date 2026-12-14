package br.com.acervo.app.data

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object Seguranca {
    private const val PBKDF2_ITERACOES = 200_000
    private val random = SecureRandom()
    private val RASTREIO = listOf("utm_", "fbclid", "gclid", "igshid", "mc_cid", "mc_eid", "ref_src", "ref_url")
    private val HOSTS_X = setOf(
        "twitter.com", "www.twitter.com", "mobile.twitter.com", "www.x.com", "mobile.x.com"
    )
    private val URL_REGEX = Regex("""https?://\S+""")

    fun agoraIso(menosSegundos: Long = 0L): String =
        Instant.now().minusSeconds(menosSegundos)
            .atOffset(ZoneOffset.UTC)
            .withNano(0)
            .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    fun novoUid(): String = UUID.randomUUID().toString()

    fun novoToken(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun normalizarEmail(email: String): String = email.trim().lowercase()

    fun hashSenha(senha: String): String {
        val saltBytes = ByteArray(16)
        random.nextBytes(saltBytes)
        val salt = saltBytes.toHex()
        val derivada = pbkdf2(senha, salt, PBKDF2_ITERACOES)
        return "pbkdf2_sha256\$$PBKDF2_ITERACOES\$$salt\$$derivada"
    }

    fun verificarSenha(senha: String, armazenado: String): Boolean {
        val partes = armazenado.split("$", limit = 4)
        if (partes.size != 4 || partes[0] != "pbkdf2_sha256") return false
        val iteracoes = partes[1].toIntOrNull() ?: return false
        val atual = pbkdf2(senha, partes[2], iteracoes)
        return MessageDigest.isEqual(atual.toByteArray(Charsets.UTF_8), partes[3].toByteArray(Charsets.UTF_8))
    }

    private fun pbkdf2(senha: String, salt: String, iteracoes: Int): String {
        val spec = PBEKeySpec(senha.toCharArray(), salt.toByteArray(Charsets.US_ASCII), iteracoes, 256)
        val skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return skf.generateSecret(spec).encoded.toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    fun extrairPrimeiraUrl(texto: String): String {
        return URL_REGEX.find(texto)?.value?.trimEnd('.', ',', ';', ')', ']') ?: texto.trim()
    }

    fun normalizarUrl(bruta: String?): String? {
        var s = (bruta ?: "").trim()
        if (s.isEmpty() || s.contains(" ")) return null
        if (!s.contains("://")) s = "https://$s"
        val uri = try {
            URI(s)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase() ?: return null
        var host = uri.host?.lowercase() ?: return null
        if (scheme !in setOf("http", "https") || !host.contains(".")) return null
        if (host in HOSTS_X) host = "x.com"

        var caminho = uri.rawPath.takeUnless { it.isNullOrEmpty() } ?: "/"
        var queryLimpa = filtrarQuery(uri.rawQuery)

        if (host == "x.com" && caminho.contains("/status/")) {
            val partes = caminho.split("/")
            val idx = partes.indexOf("status")
            if (idx >= 0 && partes.size > idx + 1 && partes[idx + 1].all { it.isDigit() } && partes[idx + 1].isNotEmpty()) {
                caminho = partes.subList(0, idx + 2).joinToString("/")
                queryLimpa = ""
            }
        }
        val porta = if (uri.port != -1) ":${uri.port}" else ""
        val q = if (queryLimpa.isNotEmpty()) "?$queryLimpa" else ""
        return "$scheme://$host$porta$caminho$q"
    }

    fun dominio(url: String): String {
        val host = try {
            URI(url).host?.lowercase() ?: ""
        } catch (_: Exception) {
            ""
        }
        return host.removePrefix("www.")
    }

    private fun filtrarQuery(rawQuery: String?): String {
        if (rawQuery.isNullOrEmpty()) return ""
        return rawQuery.split("&")
            .filter { it.isNotEmpty() }
            .map { par ->
                val idx = par.indexOf('=')
                val k = if (idx >= 0) par.substring(0, idx) else par
                val v = if (idx >= 0) par.substring(idx + 1) else ""
                URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
            }
            .filter { (k, _) -> RASTREIO.none { k.lowercase().startsWith(it) } }
            .joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }
    }
}
