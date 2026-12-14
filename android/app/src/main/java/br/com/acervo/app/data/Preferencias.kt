package br.com.acervo.app.data

import android.content.Context
import br.com.acervo.app.BuildConfig
import org.json.JSONObject

class Preferencias(context: Context) {
    private val prefs = context.getSharedPreferences("acervo_prefs", Context.MODE_PRIVATE)

    var contaAtivaId: String?
        get() = prefs.getString("conta_ativa_id", null)
        set(value) = prefs.edit().putString("conta_ativa_id", value).apply()

    var tema: TemaApp
        get() = TemaApp.deChave(prefs.getString("tema", TemaApp.SISTEMA.chave))
        set(value) = prefs.edit().putString("tema", value.chave).apply()

    var syncAutomaticaX: Boolean
        get() = prefs.getBoolean("sync_auto_x", true)
        set(value) = prefs.edit().putBoolean("sync_auto_x", value).apply()

    fun lerConfigNuvem(): ConfigNuvem {
        return ConfigNuvem(
            accountId = prefs.getString("cf_account_id", null)?.takeIf { it.isNotBlank() }
                ?: BuildConfig.DEFAULT_CF_ACCOUNT_ID,
            databaseId = prefs.getString("cf_d1_id", null)?.takeIf { it.isNotBlank() }
                ?: BuildConfig.DEFAULT_CF_D1_ID,
            apiToken = prefs.getString("cf_api_token", null)?.takeIf { it.isNotBlank() }
                ?: BuildConfig.DEFAULT_CF_API_TOKEN,
        )
    }

    fun salvarConfigNuvem(cfg: ConfigNuvem) {
        prefs.edit()
            .putString("cf_account_id", cfg.accountId.trim())
            .putString("cf_d1_id", cfg.databaseId.trim())
            .putString("cf_api_token", cfg.apiToken.trim())
            .apply()
    }

    fun ultimaSync(contaId: String): String =
        prefs.getString("ultima_sync:$contaId", "") ?: ""

    fun salvarUltimaSync(contaId: String, iso: String) {
        prefs.edit().putString("ultima_sync:$contaId", iso).apply()
    }

    fun lerSessaoX(): SessaoXCapturada? {
        val raw = prefs.getString("x_sessao", null) ?: return null
        return try {
            val obj = JSONObject(raw)
            val headersObj = obj.optJSONObject("headers") ?: JSONObject()
            val headers = mutableMapOf<String, String>()
            headersObj.keys().forEach { k -> headers[k] = headersObj.optString(k, "") }
            SessaoXCapturada(
                urlTemplate = obj.getString("urlTemplate"),
                headers = headers,
                capturadoEm = obj.optString("capturadoEm", ""),
            )
        } catch (_: Exception) {
            null
        }
    }

    fun salvarSessaoX(sessao: SessaoXCapturada) {
        val obj = JSONObject().apply {
            put("urlTemplate", sessao.urlTemplate)
            put("capturadoEm", sessao.capturadoEm)
            put("headers", JSONObject(sessao.headers))
        }
        prefs.edit().putString("x_sessao", obj.toString()).apply()
    }

    fun limparSessaoX() {
        prefs.edit().remove("x_sessao").apply()
    }

    fun ultimoResumoX(): String = prefs.getString("x_ultimo_resumo", "") ?: ""

    fun salvarUltimoResumoX(texto: String) {
        prefs.edit().putString("x_ultimo_resumo", texto).apply()
    }
}
