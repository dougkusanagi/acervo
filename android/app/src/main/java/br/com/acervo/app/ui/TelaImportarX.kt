package br.com.acervo.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import br.com.acervo.app.data.Preferencias
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import br.com.acervo.app.x.ImportadorX
import org.json.JSONObject

private enum class ModoWebViewX {
    FECHADA,
    CONECTAR_SESSAO,
    NAVEGAR_FEED,
}

@Composable
fun TelaImportarX(
    estado: EstadoUi,
    onSessaoCapturada: (String, Map<String, String>, Boolean) -> Unit,
    onSalvarPostFeed: (String, String, String, String) -> Unit,
    onDesconectar: () -> Unit,
    onImportarAgora: () -> Unit,
    onAlterarAuto: (Boolean) -> Unit,
    onModoTelaCheia: (Boolean) -> Unit,
) {
    var modoWebView by remember { mutableStateOf(ModoWebViewX.FECHADA) }

    DisposableEffect(modoWebView) {
        onModoTelaCheia(modoWebView != ModoWebViewX.FECHADA)
        onDispose { onModoTelaCheia(false) }
    }

    if (modoWebView != ModoWebViewX.FECHADA) {
        var progresso by remember { mutableIntStateOf(0) }
        var erroPagina by remember { mutableStateOf<String?>(null) }
        var webViewRef by remember { mutableStateOf<WebView?>(null) }
        var sessaoJaCapturadaNestaSessao by remember { mutableStateOf(false) }

        val urlInicial = if (modoWebView == ModoWebViewX.CONECTAR_SESSAO) {
            "https://x.com/i/bookmarks"
        } else {
            "https://x.com/home"
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            // Barra superior compacta (46dp) deixando quase 100% da altura para o feed do X
            Surface(color = MaterialTheme.colorScheme.surface) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { modoWebView = ModoWebViewX.FECHADA }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar ao Acervo")
                    }
                    Text(
                        text = when {
                            sessaoJaCapturadaNestaSessao -> "Sessão conectada"
                            modoWebView == ModoWebViewX.CONECTAR_SESSAO -> "Entre no X para conectar"
                            else -> "X.com · botão + Acervo ativo"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                    )
                    TextButton(onClick = {
                        erroPagina = null
                        webViewRef?.loadUrl("https://x.com/i/bookmarks")
                    }) {
                        Icon(Icons.Default.BookmarkBorder, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text(" Salvos")
                    }
                    IconButton(onClick = {
                        erroPagina = null
                        webViewRef?.reload()
                    }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Recarregar")
                    }
                }
            }
            if (progresso in 1..99) {
                LinearProgressIndicator(
                    progress = { progresso / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                )
            } else {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            erroPagina?.let { msg ->
                Text(
                    text = "Erro ao carregar: $msg",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            WebViewX(
                urlInicial = urlInicial,
                autoIrParaBookmarks = modoWebView == ModoWebViewX.CONECTAR_SESSAO,
                onSessaoCapturada = { url, headers ->
                    if (!sessaoJaCapturadaNestaSessao) {
                        sessaoJaCapturadaNestaSessao = true
                        val fecharEImportar = modoWebView == ModoWebViewX.CONECTAR_SESSAO
                        onSessaoCapturada(url, headers, fecharEImportar)
                        if (fecharEImportar) {
                            modoWebView = ModoWebViewX.FECHADA
                        }
                    }
                },
                onSalvarPostFeed = onSalvarPostFeed,
                onProgresso = { progresso = it },
                onErro = { erroPagina = it },
                onWebViewPronta = { webViewRef = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("X.com e itens salvos", style = MaterialTheme.typography.headlineSmall)
        if (estado.carregando) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        val contexto = LocalContext.current
        val prefs = remember { Preferencias(contexto) }
        var captura by remember { mutableStateOf(prefs.capturaXAtiva) }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Abrir categoria ao salvar no app do X", Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium)
                    Switch(checked = captura, enabled = estado.sessaoXConectada || captura,
                        onCheckedChange = {
                            captura = it
                            prefs.capturaXAtiva = it
                        })
                }
                Text("Conecte a mesma conta do X abaixo. Com sua autorização, o serviço de acessibilidade " +
                    "verifica localmente os rótulos dos botões e avisos do X. Ao detectar um salvamento, " +
                    "o Acervo consulta os itens salvos e mostra o último post para você confirmar.",
                    style = MaterialTheme.typography.bodySmall)
                if (captura) {
                    Text("Em Serviços instalados, ative Acervo · Salvos do X. Você pode revogar o acesso no mesmo lugar.",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = { contexto.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                        Text("Abrir acessibilidade")
                    }
                }
                Text("No feed integrado, toque em Salvar no X ou em + Acervo. Também dá para usar Compartilhar → Acervo.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (estado.sessaoXConectada) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = if (estado.sessaoXConectada) "Sessão do X conectada" else "Conectar favoritos do X",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                Text(
                    text = if (estado.sessaoXConectada) {
                        "Os cookies ficam só neste aparelho. Puxe a Galeria para baixo ou aguarde a sincronização automática para trazer novos itens salvos."
                    } else {
                        "Entre uma vez na sua conta do X. Assim que os Itens salvos carregarem, o Acervo captura a sessão, fecha a tela sozinho e já importa tudo."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (estado.ultimoResumoX.isNotBlank()) {
                    Text(
                        estado.ultimoResumoX,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (estado.sessaoXConectada) {
                        Button(
                            onClick = onImportarAgora,
                            enabled = !estado.carregando,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Importar agora")
                        }
                        OutlinedButton(
                            onClick = { modoWebView = ModoWebViewX.NAVEGAR_FEED },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Abrir feed do X")
                        }
                    } else {
                        Button(
                            onClick = { modoWebView = ModoWebViewX.CONECTAR_SESSAO },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Conectar conta do X")
                        }
                    }
                }

                if (estado.sessaoXConectada) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(
                            onClick = { modoWebView = ModoWebViewX.CONECTAR_SESSAO },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Reconectar sessão")
                        }
                        TextButton(
                            onClick = onDesconectar,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Desconectar", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Importação automática", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Busca novos itens salvos no X e sincroniza com o Cloudflare D1 a cada hora quando houver rede.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = estado.syncAutomaticaX,
                    onCheckedChange = onAlterarAuto,
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebViewX(
    urlInicial: String,
    autoIrParaBookmarks: Boolean,
    onSessaoCapturada: (String, Map<String, String>) -> Unit,
    onSalvarPostFeed: (String, String, String, String) -> Unit,
    onProgresso: (Int) -> Unit,
    onErro: (String?) -> Unit,
    onWebViewPronta: (WebView) -> Unit,
    modifier: Modifier = Modifier,
) {
    val oferecerPost = onSalvarPostFeed
    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                cm.setAcceptThirdPartyCookies(this, true)

                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // Viewport móvel padrão para renderizar o X sem cortes e com espaço vertical adequado
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.textZoom = 100
                settings.javaScriptCanOpenWindowsAutomatically = true
                settings.setSupportMultipleWindows(false)
                settings.cacheMode = WebSettings.LOAD_DEFAULT
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.userAgentString = settings.userAgentString
                    .replace("; wv)", ")")
                    .replace("Version/4.0 ", "")

                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onSessaoCapturada(url: String, headersJson: String) {
                            try {
                                val obj = JSONObject(headersJson)
                                val map = mutableMapOf<String, String>()
                                obj.keys().forEach { k -> map[k] = obj.optString(k, "") }
                                cm.flush()
                                post { onSessaoCapturada(url, map) }
                            } catch (_: Exception) {
                            }
                        }

                        @JavascriptInterface
                        fun onSalvarPostFeed(url: String, autor: String, texto: String, imagem: String) {
                            post {
                                if (android.net.Uri.parse(this@apply.url.orEmpty()).host == "x.com" &&
                                    url.matches(Regex("https://x[.]com/[A-Za-z0-9_]+/status/[0-9]+"))) {
                                    oferecerPost(url, autor, texto, imagem)
                                }
                            }
                        }
                    },
                    "AcervoXBridge",
                )

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        onProgresso(newProgress)
                    }
                }

                var redirecionouParaBookmarks = false

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val scheme = request?.url?.scheme?.lowercase().orEmpty()
                        return scheme != "http" && scheme != "https"
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        onErro(null)
                        if (url != null && android.net.Uri.parse(url).host == "x.com") {
                            view?.evaluateJavascript(ImportadorX.SCRIPT_CAPTURA_JS, null)
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        if (url != null && android.net.Uri.parse(url).host == "x.com") {
                            view?.evaluateJavascript(ImportadorX.SCRIPT_CAPTURA_JS, null)
                            view?.evaluateJavascript(ImportadorX.SCRIPT_BOTAO_FEED_JS, null)
                            // Se acabou de fazer login e caiu na home, vai automaticamente para /i/bookmarks
                            if (autoIrParaBookmarks && !redirecionouParaBookmarks && url.contains("/home")) {
                                redirecionouParaBookmarks = true
                                view?.loadUrl("https://x.com/i/bookmarks")
                            }
                        }
                        cm.flush()
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?,
                    ) {
                        super.onReceivedError(view, request, error)
                        if (request?.isForMainFrame == true) {
                            onErro(error?.description?.toString() ?: "Falha ao carregar a página")
                        }
                    }
                }

                onWebViewPronta(this)
                loadUrl(urlInicial, mapOf("X-Requested-With" to ""))
            }
        },
    )
}
