package br.com.acervo.app.x

import android.webkit.CookieManager
import br.com.acervo.app.data.BancoLocal
import br.com.acervo.app.data.Preferencias
import br.com.acervo.app.data.SessaoXCapturada
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class PostX(
    val id: String,
    val url: String,
    val autor: String,
    val texto: String,
    val imagem: String,
    val publicadoEm: String?,
)

data class ResultadoImportacaoX(
    val criados: Int,
    val existentes: Int,
    val ignorados: Int,
    val paginasLidas: Int,
    val erro: String? = null,
)

object ImportadorX {
    /** Script injetado na WebView de x.com/i/bookmarks para capturar a consulta de itens salvos da sessão. */
    val SCRIPT_CAPTURA_JS: String = """
        (function() {
          if (window.__acervoXHooked) return;
          window.__acervoXHooked = true;
          function enviar(url, headersObj) {
            try {
              if (!url || !url.includes('/Bookmarks')) return;
              var limpos = {};
              for (var k in headersObj) {
                var lk = k.toLowerCase();
                if (lk === 'authorization' || lk === 'x-csrf-token' || lk === 'x-twitter-active-user' || lk === 'x-twitter-auth-type' || lk === 'x-twitter-client-language') {
                  limpos[lk] = String(headersObj[k]);
                }
              }
              if (limpos['authorization'] && limpos['x-csrf-token'] && window.AcervoXBridge) {
                window.AcervoXBridge.onSessaoCapturada(String(url), JSON.stringify(limpos));
              }
            } catch (e) {}
          }
          var origFetch = window.fetch;
          window.fetch = function(input, init) {
            try {
              var url = typeof input === 'string' ? input : (input && input.url) || '';
              var hdrs = {};
              var src = (init && init.headers) || (input && input.headers);
              if (src && typeof src.forEach === 'function') {
                src.forEach(function(v, k) { hdrs[k] = v; });
              } else if (src && typeof src === 'object') {
                Object.keys(src).forEach(function(k) { hdrs[k] = src[k]; });
              }
              enviar(url, hdrs);
            } catch (e) {}
            return origFetch.apply(this, arguments);
          };
          var origOpen = XMLHttpRequest.prototype.open;
          var origSetHeader = XMLHttpRequest.prototype.setRequestHeader;
          var origSend = XMLHttpRequest.prototype.send;
          XMLHttpRequest.prototype.open = function(m, url) {
            this.__acervoUrl = url;
            this.__acervoHeaders = {};
            return origOpen.apply(this, arguments);
          };
          XMLHttpRequest.prototype.setRequestHeader = function(k, v) {
            if (this.__acervoHeaders) this.__acervoHeaders[k] = v;
            return origSetHeader.apply(this, arguments);
          };
          XMLHttpRequest.prototype.send = function() {
            if (this.__acervoUrl && this.__acervoHeaders) {
              enviar(this.__acervoUrl, this.__acervoHeaders);
            }
            return origSend.apply(this, arguments);
          };
        })();
    """.trimIndent()

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    fun importar(
        contaId: String,
        banco: BancoLocal,
        prefs: Preferencias,
        maxPaginas: Int = 5,
    ): ResultadoImportacaoX {
        val sessao = prefs.lerSessaoX()
            ?: return ResultadoImportacaoX(0, 0, 0, 0, "Sessão do X não conectada. Abra o X nesta aba primeiro.")

        val cookies = try {
            CookieManager.getInstance().getCookie("https://x.com").orEmpty()
        } catch (_: Exception) {
            ""
        }
        if (cookies.isBlank()) {
            return ResultadoImportacaoX(0, 0, 0, 0, "Cookies do X ausentes. Entre na sua conta do X nesta aba.")
        }

        var cursor: String? = null
        var criados = 0
        var existentes = 0
        var ignorados = 0
        var paginas = 0
        val cursoresVistos = mutableSetOf<String>()

        while (paginas < maxPaginas) {
            val url = montarUrlPagina(sessao.urlTemplate, cursor)
            val reqBuilder = Request.Builder()
                .url(url)
                .header("Cookie", cookies)
                .header("Accept", "*/*")
                .header("Referer", "https://x.com/i/bookmarks")
            sessao.headers.forEach { (k, v) ->
                if (v.isNotBlank()) reqBuilder.header(k, v)
            }

            val corpo = try {
                http.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) {
                        return ResultadoImportacaoX(
                            criados, existentes, ignorados, paginas,
                            "Sessão do X expirou (HTTP ${resp.code}). Abra o X novamente para reconectar."
                        )
                    }
                    if (resp.code == 429) {
                        return ResultadoImportacaoX(
                            criados, existentes, ignorados, paginas,
                            "O X limitou as consultas temporariamente. Tente de novo em alguns minutos."
                        )
                    }
                    if (!resp.isSuccessful) {
                        return ResultadoImportacaoX(
                            criados, existentes, ignorados, paginas,
                            "O X respondeu com erro HTTP ${resp.code}."
                        )
                    }
                    resp.body?.string().orEmpty()
                }
            } catch (e: Exception) {
                return ResultadoImportacaoX(
                    criados, existentes, ignorados, paginas,
                    "Falha de rede ao consultar o X: ${e.message}"
                )
            }

            val (posts, proximoCursor) = parsearRespostaBookmarks(corpo)
            paginas++
            var novosNaPagina = 0
            posts.forEachIndexed { idx, post ->
                val (_, res) = banco.salvarLink(
                    contaId = contaId,
                    urlBruta = post.url,
                    origem = "x_salvos",
                    restaurar = false,
                    titulo = post.autor,
                    texto = post.texto,
                    autor = post.autor,
                    imagem = post.imagem,
                    publicadoEm = post.publicadoEm,
                    ordemSegundos = (paginas * 100L + idx),
                )
                when (res) {
                    "criado" -> {
                        criados++
                        novosNaPagina++
                    }
                    "existente" -> existentes++
                    "ignorado" -> ignorados++
                }
            }

            // Se todos os itens da página já existem no Acervo, para cedo para economizar chamadas ao X.
            if (posts.isEmpty() || novosNaPagina == 0) break
            if (proximoCursor.isNullOrBlank() || !cursoresVistos.add(proximoCursor)) break
            cursor = proximoCursor
        }

        val resumo = "Última importação: $criados novos, $existentes já salvos ($paginas páginas)."
        prefs.salvarUltimoResumoX(resumo)
        return ResultadoImportacaoX(criados, existentes, ignorados, paginas, null)
    }

    internal fun montarUrlPagina(template: String, cursor: String?): String {
        if (cursor.isNullOrBlank()) return template
        val idxQ = template.indexOf('?')
        if (idxQ < 0) return template
        val base = template.substring(0, idxQ)
        val query = template.substring(idxQ + 1)
        val novosPares = query.split("&").map { par ->
            val idxEq = par.indexOf('=')
            if (idxEq < 0) return@map par
            val k = par.substring(0, idxEq)
            val v = par.substring(idxEq + 1)
            if (k == "variables") {
                val json = JSONObject(URLDecoder.decode(v, "UTF-8"))
                json.put("cursor", cursor)
                "variables=${URLEncoder.encode(json.toString(), "UTF-8")}"
            } else {
                par
            }
        }
        return "$base?${novosPares.joinToString("&")}"
    }

    internal fun parsearRespostaBookmarks(jsonBruto: String): Pair<List<PostX>, String?> {
        val posts = mutableListOf<PostX>()
        var proximoCursor: String? = null
        val root = try {
            JSONObject(jsonBruto)
        } catch (_: Exception) {
            return posts to null
        }

        val instructions = root.optJSONObject("data")
            ?.optJSONObject("bookmark_timeline_v2")
            ?.optJSONObject("timeline")
            ?.optJSONArray("instructions")
            ?: return posts to null

        for (i in 0 until instructions.length()) {
            val inst = instructions.optJSONObject(i) ?: continue
            val entries = inst.optJSONArray("entries") ?: continue
            for (j in 0 until entries.length()) {
                val entry = entries.optJSONObject(j) ?: continue
                val content = entry.optJSONObject("content") ?: continue
                val cursorType = content.optString("cursorType", "")
                if (cursorType == "Bottom") {
                    proximoCursor = content.optString("value", "").takeIf { it.isNotBlank() }
                    continue
                }
                val tweetResult = content.optJSONObject("itemContent")
                    ?.optJSONObject("tweet_results")
                    ?.optJSONObject("result")
                    ?: continue
                extrairPost(tweetResult)?.let { posts.add(it) }
            }
        }
        return posts to proximoCursor
    }

    private fun extrairPost(rawResult: JSONObject): PostX? {
        val result = if (rawResult.optString("__typename") == "TweetWithVisibilityResults") {
            rawResult.optJSONObject("tweet") ?: return null
        } else {
            rawResult
        }
        val legacy = result.optJSONObject("legacy") ?: return null
        val id = result.optString("rest_id").ifBlank { legacy.optString("id_str") }
        if (id.isBlank()) return null

        val userCore = result.optJSONObject("core")
            ?.optJSONObject("user_results")
            ?.optJSONObject("result")
        val userLegacy = userCore?.optJSONObject("legacy")
        val handle = userLegacy?.optString("screen_name").orEmpty()
            .ifBlank { userCore?.optJSONObject("core")?.optString("screen_name").orEmpty() }
        val nome = userLegacy?.optString("name").orEmpty()
            .ifBlank { userCore?.optJSONObject("core")?.optString("name").orEmpty() }
        val autor = when {
            nome.isNotBlank() && handle.isNotBlank() -> "$nome (@$handle)"
            handle.isNotBlank() -> "@$handle"
            else -> nome
        }
        val url = if (handle.isNotBlank()) "https://x.com/$handle/status/$id" else "https://x.com/i/status/$id"
        val texto = result.optJSONObject("note_tweet")
            ?.optJSONObject("note_tweet_results")
            ?.optJSONObject("result")
            ?.optString("text").orEmpty()
            .ifBlank { legacy.optString("full_text", "") }

        val media: JSONArray? = legacy.optJSONObject("extended_entities")?.optJSONArray("media")
            ?: legacy.optJSONObject("entities")?.optJSONArray("media")
        val imagem = media?.optJSONObject(0)?.optString("media_url_https").orEmpty()
        val publicadoEm = legacy.optString("created_at", "").takeIf { it.isNotBlank() }

        return PostX(id = id, url = url, autor = autor, texto = texto, imagem = imagem, publicadoEm = publicadoEm)
    }
}
