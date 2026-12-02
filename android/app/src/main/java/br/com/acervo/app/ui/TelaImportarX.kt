package br.com.acervo.app.ui

import android.annotation.SuppressLint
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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

@Composable
fun TelaImportarX(
    estado: EstadoUi,
    onSessaoCapturada: (String, Map<String, String>) -> Unit,
    onDesconectar: () -> Unit,
    onImportarAgora: () -> Unit,
    onAlterarAuto: (Boolean) -> Unit,
) {
    var mostrarWebView by remember { mutableStateOf(false) }

    if (mostrarWebView) {
        var progresso by remember { mutableIntStateOf(0) }
        var erroPagina by remember { mutableStateOf<String?>(null) }
        var webViewRef by remember { mutableStateOf<WebView?>(null) }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (estado.sessaoXConectada) "Sessão capturada!"
                    else "Entre no X e abra Itens salvos",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    erroPagina = null
                    webViewRef?.loadUrl("https://x.com/i/bookmarks")
                }) {
                    Text("Salvos")
                }
                TextButton(onClick = {
                    erroPagina = null
                    webViewRef?.reload()
                }) {
                    Text("Recarregar")
                }
                OutlinedButton(onClick = { mostrarWebView = false }) {
                    Text("Fechar")
                }
            }
            if (progresso in 1..99) {
                LinearProgressIndicator(
                    progress = { progresso / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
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
                onSessaoCapturada = { url, headers ->
                    onSessaoCapturada(url, headers)
                },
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
        Text("Itens salvos do X", style = MaterialTheme.typography.headlineSmall)
        if (estado.carregando) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (estado.sessaoXConectada) "Sessão do X conectada" else "Sessão do X não conectada",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = if (estado.sessaoXConectada) {
                        "Os cookies permanecem somente neste aparelho. O Acervo usa a sua sessão para buscar os itens salvos sem API paga."
                    } else {
                        "Toque em “Abrir X.com” abaixo, faça login na sua conta e aguarde a lista de Itens salvos carregar uma vez."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (estado.ultimoResumoX.isNotBlank()) {
                    Text(estado.ultimoResumoX, style = MaterialTheme.typography.bodySmall)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { mostrarWebView = true },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (estado.sessaoXConectada) "Reconectar X.com" else "Abrir X.com")
                    }
                    if (estado.sessaoXConectada) {
                        Button(
                            onClick = onImportarAgora,
                            enabled = !estado.carregando,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Importar agora")
                        }
                    }
                }

                if (estado.sessaoXConectada) {
                    OutlinedButton(
                        onClick = onDesconectar,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Desconectar sessão do X")
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Importação automática em segundo plano", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Busca novos itens salvos no X e sincroniza com o Cloudflare D1 a cada 6 horas quando conectado.",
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
    onSessaoCapturada: (String, Map<String, String>) -> Unit,
    onProgresso: (Int) -> Unit,
    onErro: (String?) -> Unit,
    onWebViewPronta: (WebView) -> Unit,
    modifier: Modifier = Modifier,
) {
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
                settings.useWideViewPort = false
                settings.loadWithOverviewMode = false
                settings.javaScriptCanOpenWindowsAutomatically = true
                settings.setSupportMultipleWindows(false)
                settings.cacheMode = WebSettings.LOAD_DEFAULT
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                // Mantém a versão real do Chromium do aparelho, removendo apenas o marcador "; wv".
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
                    },
                    "AcervoXBridge",
                )

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        onProgresso(newProgress)
                    }
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val scheme = request?.url?.scheme?.lowercase().orEmpty()
                        // Bloqueia deep links (twitter://, intent://) para manter a navegação dentro da WebView.
                        return scheme != "http" && scheme != "https"
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        onErro(null)
                        if (url != null && url.contains("/bookmarks")) {
                            view?.evaluateJavascript(ImportadorX.SCRIPT_CAPTURA_JS, null)
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        if (url != null && url.contains("/bookmarks")) {
                            view?.evaluateJavascript(ImportadorX.SCRIPT_CAPTURA_JS, null)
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
                loadUrl("https://x.com/", mapOf("X-Requested-With" to ""))
            }
        },
    )
}
