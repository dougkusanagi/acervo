package br.com.acervo.app.x

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import br.com.acervo.app.BuildConfig
import br.com.acervo.app.data.Preferencias

internal fun diagnosticoX(etapa: String) {
    if (BuildConfig.DEBUG) Log.d("AcervoCapturaX", etapa)
}

internal enum class SinalX { TOQUE, SALVO, REMOVIDO }

/** O app do X (Compose) só avisa a troca da descrição do botão de salvar. */
internal fun sinalBotaoX(descricao: String): SinalX? = when (descricao.trim().lowercase()) {
    "excluir item salvo", "remover dos itens salvos", "remove bookmark", "remove from bookmarks" -> SinalX.SALVO
    "salvar post", "bookmark", "bookmark post", "add to bookmarks" -> SinalX.REMOVIDO
    else -> null
}

internal fun sinalX(rotulo: String): SinalX? = when (rotulo.trim().trimEnd('.', '!').lowercase()) {
    "salvar post", "adicionar aos itens salvos", "bookmark", "bookmark post", "add to bookmarks" -> SinalX.TOQUE
    "publicação adicionada aos itens salvos", "post adicionado aos itens salvos",
    "post adicionado aos seus itens salvos", "post added to your bookmarks",
    "tweet added to your bookmarks", "added to bookmarks", "post bookmarked" -> SinalX.SALVO
    "post removido dos itens salvos", "post removed from your bookmarks",
    "tweet removed from your bookmarks", "removed from bookmarks" -> SinalX.REMOVIDO
    else -> null
}

class CapturaXService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { Preferencias(this) }
    private var ultimaAbertura = -5000L
    private var ultimaBusca = -5000L
    override fun onServiceConnected() {
        diagnosticoX("Serviço conectado")
    }

    private val abrir = Runnable {
        if (rootInActiveWindow?.packageName != PACOTE) {
            diagnosticoX("Janela do X indisponível")
            return@Runnable
        }
        if (!prefs.capturaXAtiva || prefs.contaAtivaId == null || prefs.lerSessaoX() == null) {
            diagnosticoX("Captura desativada ou sessão ausente")
            return@Runnable
        }
        ultimaAbertura = SystemClock.elapsedRealtime()
        diagnosticoX("Abertura solicitada")
        startActivity(Intent(this, PainelXActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.packageName != PACOTE || !prefs.capturaXAtiva) return
        val agora = SystemClock.elapsedRealtime()
        val toque = event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
        val trocaBotao = event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            event.contentChangeTypes and AccessibilityEvent.CONTENT_CHANGE_TYPE_CONTENT_DESCRIPTION != 0
        val sinalBotao = if (trocaBotao) sinalBotaoX(event.contentDescription?.toString().orEmpty()) else null
        val sinais = listOfNotNull(sinalBotao) + (event.text + listOfNotNull(event.contentDescription)).mapNotNull { sinalX(it.toString()) }
        val sinal = sinais.firstOrNull() ?: if (toque) {
            val fonte = event.source
            sinalX(fonte?.contentDescription?.toString().orEmpty()) ?: sinalX(fonte?.text?.toString().orEmpty())
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && agora - ultimaBusca > 400) {
            // Os avisos internos do X nem sempre disparam TYPE_ANNOUNCEMENT.
            ultimaBusca = agora
            val raiz = rootInActiveWindow?.takeIf { it.packageName == PACOTE } ?: return
            listOf("itens salvos", "bookmarks").firstNotNullOfOrNull { termo ->
                raiz.findAccessibilityNodeInfosByText(termo).firstNotNullOfOrNull {
                    sinalX(it.text?.toString().orEmpty())?.takeUnless { s -> s == SinalX.TOQUE }
                }
            }
        } else null
        if (sinal == null || (sinal == SinalX.TOQUE && !toque)) return
        diagnosticoX("Sinal recebido: $sinal")
        handler.removeCallbacks(abrir)
        if (sinal == SinalX.REMOVIDO) {
            ultimaAbertura = -5000L
        } else if (agora - ultimaAbertura > 3000) {
            handler.postDelayed(abrir, if (sinal == SinalX.TOQUE) 900 else 180)
        }
    }

    override fun onInterrupt() = handler.removeCallbacks(abrir)
    override fun onDestroy() {
        onInterrupt()
        super.onDestroy()
    }

    private companion object { const val PACOTE = "com.twitter.android" }
}
