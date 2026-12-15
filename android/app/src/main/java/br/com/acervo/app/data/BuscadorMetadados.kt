package br.com.acervo.app.data

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.net.URI
import java.text.Normalizer
import java.util.concurrent.TimeUnit

data class MetadadosLink(
    val titulo: String = "",
    val texto: String = "",
    val autor: String = "",
    val imagem: String = "",
    val publicadoEm: String? = null,
)

object BuscadorMetadados {
    private val STATUS_X = Regex("^https://(?:x|twitter)\\.com/[^/]+/status/(\\d+)", RegexOption.IGNORE_CASE)
    private val META_TAG = Regex("<meta\\s+[^>]*>", RegexOption.IGNORE_CASE)
    private val TITLE_TAG = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val ATTR_RE = Regex("([a-zA-Z0-9_:-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
    private val TAGS_RE = Regex("<[^>]+>")

    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun buscar(url: String): MetadadosLink? {
        val normalizada = Seguranca.normalizarUrl(url) ?: return null
        val matchX = STATUS_X.find(normalizada)
        if (matchX != null) {
            return buscarPostX(matchX.groupValues[1])
        }
        return buscarPaginaWeb(normalizada)
    }

    private fun buscarPostX(idPost: String): MetadadosLink? {
        val req = Request.Builder()
            .url("https://cdn.syndication.twimg.com/tweet-result?id=$idPost&token=a")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
            .header("Accept", "application/json")
            .build()

        return try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val corpo = resp.body?.string().orEmpty()
                parsearTweetSyndication(corpo)
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun parsearTweetSyndication(jsonBruto: String): MetadadosLink? {
        val obj = try {
            JSONObject(jsonBruto)
        } catch (_: Exception) {
            return null
        }
        val texto = obj.optString("text", "").trim()
        if (texto.isBlank()) return null

        val user = obj.optJSONObject("user")
        val nome = user?.optString("name", "").orEmpty().trim()
        val handle = user?.optString("screen_name", "").orEmpty().trim()
        val autor = when {
            nome.isNotBlank() && handle.isNotBlank() -> "$nome (@$handle)"
            handle.isNotBlank() -> "@$handle"
            else -> nome
        }

        val midia = obj.optJSONArray("mediaDetails")
        val imgMidia = midia?.optJSONObject(0)?.optString("media_url_https", "").orEmpty()
        val imgVideo = obj.optJSONObject("video")?.optString("poster", "").orEmpty()
        var imagem = imgMidia.ifBlank { imgVideo }
        val publicadoEm = obj.optString("created_at", "").takeIf { it.isNotBlank() }

        val partes = mutableListOf(texto)
        if (midia != null) {
            val alts = (0 until midia.length())
                .mapNotNull { midia.optJSONObject(it)?.optString("ext_alt_text", "")?.trim()?.takeIf { s -> s.isNotBlank() } }
            if (alts.isNotEmpty()) {
                partes.add("Descrição da imagem: ${alts.joinToString(" | ")}")
            }
        }
        val citado = obj.optJSONObject("quoted_tweet")
        val textoCitado = citado?.optString("text", "").orEmpty().trim()
        if (textoCitado.isNotBlank()) {
            val uCit = citado?.optJSONObject("user")
            val handleCit = uCit?.optString("screen_name", "").orEmpty().trim()
            val prefixo = if (handleCit.isNotBlank()) "Citando @$handleCit: " else "Post citado: "
            partes.add(prefixo + textoCitado)
            if (imagem.isBlank()) {
                val mCit = citado?.optJSONArray("mediaDetails")
                imagem = mCit?.optJSONObject(0)?.optString("media_url_https", "").orEmpty()
                    .ifBlank { citado?.optJSONObject("video")?.optString("poster", "").orEmpty() }
            }
        }

        return MetadadosLink(
            titulo = "",
            texto = partes.joinToString("\n\n"),
            autor = autor,
            imagem = imagem,
            publicadoEm = publicadoEm,
        )
    }

    private fun buscarPaginaWeb(url: String): MetadadosLink? {
        if (!enderecoPublico(url)) return null
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/131.0 Mobile Safari/537.36")
            .header("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8")
            .build()
        return try {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val ct = resp.header("Content-Type").orEmpty()
                if (ct.isNotBlank() && !ct.contains("html", ignoreCase = true)) return null
                // Lê no máximo 256 KB do início do HTML (suficiente para <head> e OpenGraph).
                val bytes = resp.body?.source()?.use { src ->
                    src.request(262_144)
                    src.buffer.clone().readUtf8(minOf(src.buffer.size, 262_144L))
                }.orEmpty()
                if (bytes.isBlank()) return null
                parsearHtml(bytes, resp.request.url.toString())
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun parsearHtml(html: String, baseUrl: String): MetadadosLink {
        val metas = mutableMapOf<String, String>()
        META_TAG.findAll(html).forEach { match ->
            var chave = ""
            var conteudo = ""
            ATTR_RE.findAll(match.value).forEach { a ->
                val nomeAttr = a.groupValues[1].lowercase()
                val valorAttr = a.groupValues[2].ifEmpty { a.groupValues[3] }
                when (nomeAttr) {
                    "property", "name" -> chave = valorAttr.lowercase()
                    "content" -> conteudo = decodificarEntidades(valorAttr.trim())
                }
            }
            if (chave.isNotBlank() && conteudo.isNotBlank() && !metas.containsKey(chave)) {
                metas[chave] = conteudo
            }
        }

        val titleHtml = TITLE_TAG.find(html)?.groupValues?.get(1)
            ?.replace(TAGS_RE, "")
            ?.let { decodificarEntidades(it).replace(Regex("\\s+"), " ").trim() }
            .orEmpty()

        val titulo = metas["og:title"] ?: metas["twitter:title"] ?: titleHtml
        val texto = metas["og:description"] ?: metas["twitter:description"] ?: metas["description"] ?: ""
        val autor = metas["author"] ?: metas["article:author"] ?: metas["og:site_name"] ?: ""
        val imgBruta = metas["og:image"] ?: metas["og:image:url"] ?: metas["twitter:image"] ?: ""
        val imagem = resolverUrlRelativa(baseUrl, imgBruta)
        val publicadoEm = metas["article:published_time"]

        return MetadadosLink(
            titulo = titulo.take(300),
            texto = texto.take(2000),
            autor = autor.take(200),
            imagem = imagem,
            publicadoEm = publicadoEm,
        )
    }

    private val STOPWORDS = setOf(
        "com", "sem", "para", "por", "que", "como", "mais", "mas", "foi", "ser", "sao", "sobre",
        "uma", "uns", "umas", "dos", "das", "nos", "nas", "pelo", "pela", "seu", "sua", "seus",
        "suas", "esse", "essa", "este", "esta", "isso", "aqui", "uso", "foco", "the", "and",
        "for", "with", "that", "this", "from", "are", "was", "you", "your", "have", "not", "but",
        "can", "all", "just", "out", "about", "into", "new", "how", "what", "when", "why", "who",
        "http", "https", "www", "org", "net",
    )

    private fun tokenizar(texto: String): Set<String> =
        normalizarTexto(texto)
            .split(Regex("[^a-z0-9]+"))
            .asSequence()
            .filter { it.length >= 2 && it !in STOPWORDS }
            .map { tok -> if (tok.length >= 4 && tok.endsWith("s")) tok.dropLast(1) else tok }
            .toSet()

    /**
     * Sugestão local instantânea baseada nas palavras do nome e descrição das categorias.
     * Usada como atalho no celular quando o modelo Laya do PC ainda não classificou o link.
     */
    fun sugerirCategoriaLocal(textoCompleto: String, categorias: List<Categoria>): Categoria? {
        if (textoCompleto.isBlank() || categorias.isEmpty()) return null
        val alvo = normalizarTexto(textoCompleto)
        val tokensAlvo = tokenizar(textoCompleto)
        if (tokensAlvo.isEmpty()) return null

        var melhorCat: Categoria? = null
        var melhorPontos = 0
        for (cat in categorias) {
            if (cat.nome.equals("Outros", ignoreCase = true)) continue
            val nomeNorm = normalizarTexto(cat.nome)
            var pontos = 0
            if (nomeNorm.length >= 2 && Regex("\\b${Regex.escape(nomeNorm)}\\b").containsMatchIn(alvo)) {
                pontos += 5
            }
            // "Pixel-Art" ou "UI UX" escritos juntos no post (#pixelart, uiux).
            val nomeJunto = nomeNorm.replace(Regex("[^a-z0-9]"), "")
            if (nomeJunto != nomeNorm && nomeJunto.length >= 4 && tokensAlvo.contains(nomeJunto)) {
                pontos += 5
            }
            tokenizar(cat.nome).forEach { tok ->
                if (tokensAlvo.contains(tok)) pontos += 3
            }
            tokenizar(cat.descricao).forEach { tok ->
                if (tokensAlvo.contains(tok)) pontos += 2
            }
            if (pontos > melhorPontos) {
                melhorPontos = pontos
                melhorCat = cat
            }
        }
        return if (melhorPontos >= 2) melhorCat else null
    }

    private fun normalizarTexto(s: String): String {
        val nfd = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        return nfd.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    private fun enderecoPublico(url: String): Boolean {
        return try {
            val host = URI(url).host ?: return false
            if (host.equals("localhost", ignoreCase = true) || host.endsWith(".local")) return false
            val enderecos = InetAddress.getAllByName(host)
            enderecos.isNotEmpty() && enderecos.none {
                it.isAnyLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress || it.isSiteLocalAddress || it.isMulticastAddress
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun resolverUrlRelativa(base: String, relativa: String): String {
        val limpa = relativa.trim()
        if (limpa.isBlank()) return ""
        return try {
            URI(base).resolve(limpa).toString().takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun decodificarEntidades(s: String): String = s
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&nbsp;", " ")
}
