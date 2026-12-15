package br.com.acervo.app.x

import android.webkit.CookieManager
import br.com.acervo.app.data.BancoLocal
import br.com.acervo.app.data.Preferencias
import br.com.acervo.app.data.SessaoXCapturada
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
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
              var consulta = new URL(url, location.origin);
              if (consulta.origin !== 'https://x.com' ||
                  !['Bookmarks', 'BookmarksTimeline', 'BookmarkSearchTimeline'].includes(consulta.pathname.split('/').pop())) return;
              var vars = JSON.parse(consulta.searchParams.get('variables'));
              if (!vars || vars.query || vars.folderId || vars.folder_id) return;
              url = consulta.href;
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

    /**
     * Injeta um botão compacto "Salvar no Acervo" na barra de ações de cada post no feed da WebView do X,
     * já que o layout mobile do X costuma esconder o botão de bookmark no feed principal.
     */
    val SCRIPT_BOTAO_FEED_JS: String = """
        (function() {
          if (window.__acervoFeedBtnInstalled) return;
          window.__acervoFeedBtnInstalled = true;

          function extrairPostDoArtigo(art) {
            var linkStatus = art.querySelector('[data-testid="User-Name"] a[href*="/status/"]') ||
              art.closest('[data-href*="/status/"]') ||
              art.querySelector('a[aria-current="page"][href*="/status/"], a[href*="/status/"]');
            if (!linkStatus) return null;
            var href = linkStatus.getAttribute('href') || linkStatus.getAttribute('data-href') || '';
            var m = href.match(/\/([^\/]+)\/status\/(\d+)/);
            if (!m) return null;
            var handle = m[1];
            var id = m[2];
            var url = 'https://x.com/' + handle + '/status/' + id;
            var nomeEl = art.querySelector('[data-testid="User-Name"] span');
            var nome = nomeEl ? (nomeEl.textContent || '').trim() : '';
            var autor = nome && nome !== '@' + handle ? nome + ' (@' + handle + ')' : '@' + handle;
            var textoEl = art.querySelector('[data-testid="tweetText"]');
            var texto = textoEl ? (textoEl.innerText || '').trim() : '';
            var imgEl = art.querySelector('[data-testid="tweetPhoto"] img, video[poster]');
            var imagem = imgEl ? (imgEl.getAttribute('src') || imgEl.getAttribute('poster') || '') : '';
            return { url: url, autor: autor, texto: texto, imagem: imagem };
          }

          document.addEventListener('click', function(e) {
            var alvo = e.target.closest('[data-testid="bookmark"], [data-engagement-action="bookmark"]');
            var art = alvo && alvo.closest('article');
            var dados = art && extrairPostDoArtigo(art);
            if (dados && window.AcervoXBridge) {
              window.AcervoXBridge.onSalvarPostFeed(dados.url, dados.autor, dados.texto, dados.imagem);
            }
          }, true);

          function adicionarBotoes() {
            var artigos = document.querySelectorAll('article[data-testid="tweet"]');
            artigos.forEach(function(art) {
              if (art.dataset.acervoBtn) return;
              var barra = art.querySelector('[role="group"]');
              if (!barra) return;
              art.dataset.acervoBtn = '1';

              var btn = document.createElement('button');
              btn.type = 'button';
              btn.setAttribute('aria-label', 'Salvar no Acervo');
              btn.style.cssText = 'display:inline-flex;align-items:center;justify-content:center;gap:4px;margin-left:6px;padding:4px 9px;border-radius:999px;border:1px solid rgba(168,60,24,0.38);background:rgba(168,60,24,0.10);color:#a83c18;font:600 12px/1 system-ui,sans-serif;cursor:pointer;min-height:28px;flex:none;';
              btn.textContent = '+ Acervo';

              btn.addEventListener('click', function(e) {
                e.preventDefault();
                e.stopPropagation();
                var dados = extrairPostDoArtigo(art);
                if (!dados || !window.AcervoXBridge || !window.AcervoXBridge.onSalvarPostFeed) return;
                window.AcervoXBridge.onSalvarPostFeed(dados.url, dados.autor, dados.texto, dados.imagem);
              }, true);

              barra.appendChild(btn);
            });
          }

          var obs = new MutationObserver(function() { adicionarBotoes(); });
          if (document.body) {
            obs.observe(document.body, { childList: true, subtree: true });
            adicionarBotoes();
          }
          setInterval(adicionarBotoes, 1200);
        })();
    """.trimIndent()

    private val STATUS_X_ID = Regex("^https://(?:x|twitter)\\.com/[^/]+/status/(\\d+)", RegexOption.IGNORE_CASE)
    private const val CREATE_BOOKMARK_QUERY_ID = "aoDbu3RHznuiSkQ9aNM67Q"

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    /**
     * Tenta marcar o post como favorito (bookmark) na conta do X usando a sessão conectada no aparelho.
     * Falha silenciosamente se a sessão não estiver conectada ou se o X recusar a requisição interna.
     */
    fun favoritarPost(url: String, prefs: Preferencias): Boolean {
        val id = STATUS_X_ID.find(url)?.groupValues?.getOrNull(1) ?: return false
        val sessao = prefs.lerSessaoX() ?: return false
        val cookies = try {
            CookieManager.getInstance().getCookie("https://x.com").orEmpty()
        } catch (_: Exception) {
            ""
        }
        if (cookies.isBlank()) return false

        val payload = JSONObject().apply {
            put("variables", JSONObject().put("tweet_id", id))
            put("queryId", CREATE_BOOKMARK_QUERY_ID)
        }.toString()

        val reqBuilder = Request.Builder()
            .url("https://x.com/i/api/graphql/$CREATE_BOOKMARK_QUERY_ID/CreateBookmark")
            .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Cookie", cookies)
            .header("Accept", "*/*")
            .header("Content-Type", "application/json")
            .header("Origin", "https://x.com")
            .header("Referer", url)
        sessao.headers.forEach { (k, v) ->
            if (v.isNotBlank()) reqBuilder.header(k, v)
        }

        return try {
            http.newCall(reqBuilder.build()).execute().use { resp -> resp.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    private fun consultarPagina(url: String, cookies: String, sessao: SessaoXCapturada): okhttp3.Response {
        val uri = java.net.URI(url)
        require(uri.scheme == "https" && uri.host == "x.com" && uri.path.contains("/graphql/"))
        val req = Request.Builder().url(url)
            .header("Cookie", cookies)
            .header("Accept", "*/*")
            .header("Referer", "https://x.com/i/bookmarks")
        sessao.headers.forEach { (k, v) -> if (v.isNotBlank()) req.header(k, v) }
        return http.newCall(req.build()).execute()
    }

    fun ultimoSalvo(prefs: Preferencias): PostX? {
        val sessao = prefs.lerSessaoX() ?: return null
        val cookies = CookieManager.getInstance().getCookie("https://x.com").orEmpty()
        if (cookies.isBlank()) return null
        return consultarPagina(montarUrlPagina(sessao.urlTemplate, ""), cookies, sessao).use {
            if (!it.isSuccessful) return null
            parsearRespostaBookmarks(it.body?.string().orEmpty()).first.firstOrNull()
        }
    }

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
            val corpo = try {
                consultarPagina(url, cookies, sessao).use { resp ->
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
        if (cursor == null) return template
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
                if (cursor.isEmpty()) json.remove("cursor") else json.put("cursor", cursor)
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

        val data = root.optJSONObject("data") ?: return posts to null
        val chave = data.keys().asSequence().firstOrNull { it.contains("bookmark", ignoreCase = true) }
            ?: return posts to null
        val lista = data.optJSONObject(chave) ?: return posts to null
        val instructions = (lista.optJSONObject("timeline") ?: lista).optJSONArray("instructions")
            ?: return posts to null

        fun visitar(content: JSONObject) {
            if (content.optString("cursorType") == "Bottom") {
                proximoCursor = content.optString("value", "").takeIf { it.isNotBlank() }
                return
            }
            val item = content.optJSONObject("itemContent") ?: content
            item.optJSONObject("tweet_results")?.optJSONObject("result")?.let { resultado ->
                extrairPost(resultado)?.let { posts.add(it) }
            }
            val filhos = content.optJSONArray("items") ?: content.optJSONArray("moduleItems") ?: return
            for (i in 0 until filhos.length()) {
                val filho = filhos.optJSONObject(i) ?: continue
                visitar(filho.optJSONObject("item") ?: filho)
            }
        }
        for (i in 0 until instructions.length()) {
            val inst = instructions.optJSONObject(i) ?: continue
            inst.optJSONObject("entry")?.optJSONObject("content")?.let(::visitar)
            if (inst.has("moduleItems")) visitar(inst)
            val entries = inst.optJSONArray("entries") ?: continue
            for (j in 0 until entries.length()) {
                entries.optJSONObject(j)?.optJSONObject("content")?.let(::visitar)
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
        val textoBase = result.optJSONObject("note_tweet")
            ?.optJSONObject("note_tweet_results")
            ?.optJSONObject("result")
            ?.optString("text").orEmpty()
            .ifBlank { legacy.optString("full_text", "") }
            .trim()

        val media: JSONArray? = legacy.optJSONObject("extended_entities")?.optJSONArray("media")
            ?: legacy.optJSONObject("entities")?.optJSONArray("media")
        var imagem = media?.optJSONObject(0)?.optString("media_url_https").orEmpty()
        val publicadoEm = legacy.optString("created_at", "").takeIf { it.isNotBlank() }

        val partes = mutableListOf<String>()
        if (textoBase.isNotBlank()) partes.add(textoBase)
        if (media != null) {
            val alts = (0 until media.length())
                .mapNotNull { media.optJSONObject(it)?.optString("ext_alt_text", "")?.trim()?.takeIf { s -> s.isNotBlank() } }
            if (alts.isNotEmpty()) partes.add("Descrição da imagem: ${alts.joinToString(" | ")}")
        }
        val quotedRaw = result.optJSONObject("quoted_status_result")?.optJSONObject("result")
        val quoted = if (quotedRaw?.optString("__typename") == "TweetWithVisibilityResults") {
            quotedRaw.optJSONObject("tweet")
        } else {
            quotedRaw
        }
        val quotedLegacy = quoted?.optJSONObject("legacy")
        val quotedText = quoted?.optJSONObject("note_tweet")
            ?.optJSONObject("note_tweet_results")
            ?.optJSONObject("result")
            ?.optString("text").orEmpty()
            .ifBlank { quotedLegacy?.optString("full_text", "").orEmpty() }
            .trim()
        if (quotedText.isNotBlank()) {
            val qHandle = quoted?.optJSONObject("core")
                ?.optJSONObject("user_results")
                ?.optJSONObject("result")
                ?.optJSONObject("legacy")
                ?.optString("screen_name").orEmpty()
            val prefixo = if (qHandle.isNotBlank()) "Citando @$qHandle: " else "Post citado: "
            partes.add(prefixo + quotedText)
            if (imagem.isBlank()) {
                val qMedia = quotedLegacy?.optJSONObject("extended_entities")?.optJSONArray("media")
                    ?: quotedLegacy?.optJSONObject("entities")?.optJSONArray("media")
                imagem = qMedia?.optJSONObject(0)?.optString("media_url_https").orEmpty()
            }
        }

        return PostX(id = id, url = url, autor = autor, texto = partes.joinToString("\n\n"), imagem = imagem, publicadoEm = publicadoEm)
    }
}
