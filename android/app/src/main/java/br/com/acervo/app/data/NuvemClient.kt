package br.com.acervo.app.data

import android.os.Build
import br.com.acervo.app.BuildConfig
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Falha ao falar com a nuvem. A mensagem pode ser mostrada à pessoa. */
class ErroNuvem(mensagem: String, val codigo: String = "", causa: Throwable? = null) :
    RuntimeException(mensagem, causa)

/**
 * Cliente do serviço de sincronização (pasta nuvem/ do projeto). O aparelho entra com e-mail e
 * senha e guarda uma sessão; nenhuma chave da Cloudflare fica no app.
 */
class NuvemClient(
    private var sessao: String = "",
    private val url: String = BuildConfig.NUVEM_URL,
    private val http: OkHttpClient = clientePadrao,
) {
    private fun pedir(metodo: String, caminho: String, corpo: JSONObject? = null): JSONObject {
        val req = Request.Builder().url(url + caminho)
            .apply { if (sessao.isNotEmpty()) header("Authorization", "Bearer $sessao") }
            .method(metodo, corpo?.toString()?.toRequestBody(JSON))
            .build()
        val (codigoHttp, texto) = try {
            http.newCall(req).execute().use { it.code to it.body?.string().orEmpty() }
        } catch (e: IOException) {
            throw ErroNuvem("Não foi possível falar com a nuvem. Confira a internet e tente de novo.", "rede", e)
        }
        val dados = try {
            JSONObject(texto)
        } catch (e: Exception) {
            throw ErroNuvem("A nuvem respondeu de forma inesperada (código $codigoHttp). Tente de novo.", causa = e)
        }
        if (codigoHttp >= 400) {
            throw ErroNuvem(dados.optString("erro", "A nuvem não conseguiu concluir o pedido."), dados.optString("codigo"))
        }
        return dados
    }

    /** Abre uma sessão. Devolve o id e o e-mail da conta, ou nulo se e-mail ou senha não conferem. */
    fun entrar(email: String, senha: String, aparelho: String = "${Build.MANUFACTURER} ${Build.MODEL}"): SessaoNuvem? {
        val sal = pedir("POST", "/v1/sal", JSONObject().put("email", email))
        val iteracoes = sal.getInt("iteracoes")
        if (iteracoes !in 1..ITERACOES_MAX) throw ErroNuvem("A nuvem respondeu de forma inesperada. Tente de novo mais tarde.")
        // A senha não sai do aparelho: vai só o resultado do PBKDF2.
        val corpo = JSONObject()
            .put("email", email)
            .put("derivada", Seguranca.pbkdf2(senha, sal.getString("sal"), iteracoes))
            .put("aparelho", aparelho)
        val r = try {
            pedir("POST", "/v1/entrar", corpo)
        } catch (e: ErroNuvem) {
            if (e.codigo == "credenciais") return null
            throw e
        }
        sessao = r.getString("sessao")
        val conta = r.getJSONObject("conta")
        return SessaoNuvem(sessao, conta.getString("id"), conta.getString("email"))
    }

    fun sair() {
        pedir("POST", "/v1/sair", JSONObject())
    }

    private fun enviar(caminho: String, itens: List<JSONObject>) =
        itens.chunked(LOTE_ENVIO).forEach { pedir("POST", caminho, JSONObject().put("itens", JSONArray(it))) }

    private fun sincronizar(contaId: String, banco: BancoLocal, prefs: Preferencias): ResultadoSync {
        banco.buscarContaPorId(contaId) ?: throw ErroNuvem("Conta local não encontrada.")
        // Compara só endereço e data; o conteúdo vem apenas dos links novos ou mais recentes na nuvem.
        val estado = pedir("GET", "/v1/estado")
        val conta = estado.getJSONObject("conta")
        if (conta.getString("id") != contaId) throw ErroNuvem("A sessão é de outra conta. Entre de novo.", "sessao")
        banco.atualizarEmail(contaId, conta.getString("email"))

        // 1. Categorias. Recebe antes de enviar: uma categoria local com o mesmo nome adota o uid da
        //    nuvem, em vez de criar lá uma repetida.
        val remotasCat = estado.getJSONArray("categorias").objetos()
        val antes = banco.listarCategorias(contaId, incluirExcluidas = true).associateBy { it.uid }
        var catRec = 0
        for (rem in remotasCat) {
            val data = rem.getString("atualizado_em")
            val loc = antes[rem.getString("uid")]
            if (loc != null && data <= loc.atualizadoEm) continue
            banco.upsertCategoriaRemota(
                contaId = contaId,
                uid = rem.getString("uid"),
                nome = rem.getString("nome"),
                descricao = rem.optString("descricao", ""),
                atualizadoEm = data,
                excluidoEm = rem.textoOuNulo("excluido_em"),
            )
            catRec++
        }
        val categorias = banco.listarCategorias(contaId, incluirExcluidas = true)
        val dataCat = remotasCat.associate { it.getString("uid") to it.getString("atualizado_em") }
        val enviarCat = categorias.filter { c -> dataCat[c.uid].let { it == null || c.atualizadoEm > it } }
        enviar("/v1/categorias", enviarCat.map {
            JSONObject().put("uid", it.uid).put("nome", it.nome).put("descricao", it.descricao)
                .put("atualizado_em", it.atualizadoEm).put("excluido_em", it.excluidoEm ?: JSONObject.NULL)
        })
        val idParaUid = categorias.associate { it.id to it.uid }
        val uidParaId = categorias.associate { it.uid to it.id }

        // 2. Links, identificados pelo endereço.
        val locais = banco.listarTodosLinksParaSync(contaId).associateBy { it.url }
        val remotos = estado.getJSONArray("links").objetos().associate { it.getString("url") to it.getString("atualizado_em") }
        val enviarLinks = locais.values.filter { l -> remotos[l.url].let { it == null || l.atualizadoEm > it } }
        enviar("/v1/links", enviarLinks.map { it.paraJson(idParaUid) })
        val baixar = remotos.filter { (u, data) -> locais[u].let { it == null || data > it.atualizadoEm } }.keys
        baixar.chunked(LOTE_BUSCA).forEach { urls ->
            pedir("POST", "/v1/links/buscar", JSONObject().put("urls", JSONArray(urls)))
                .getJSONArray("links").objetos().forEach { banco.upsertLinkRemoto(it.paraLink(contaId, uidParaId)) }
        }

        val momento = Seguranca.agoraIso()
        prefs.salvarUltimaSync(contaId, momento)
        return ResultadoSync(momento, enviarCat.size, catRec, enviarLinks.size, baixar.size)
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private const val ITERACOES_MAX = 2_000_000
        private const val LOTE_ENVIO = 50
        private const val LOTE_BUSCA = 200
        private val trava = Any()
        private val clientePadrao by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(25, TimeUnit.SECONDS)
                .build()
        }

        /** Sincroniza a conta se este aparelho estiver conectado; senão, lança [ErroNuvem]. */
        fun sincronizarConta(contaId: String, banco: BancoLocal, prefs: Preferencias): ResultadoSync = synchronized(trava) {
            val sessao = prefs.sessaoNuvem(contaId)
            if (sessao.isEmpty()) throw ErroNuvem("Este aparelho não está conectado à nuvem. Entre em Conexões.", "sessao")
            try {
                NuvemClient(sessao).sincronizar(contaId, banco, prefs)
            } catch (e: ErroNuvem) {
                // Só esquece a sessão recusada: outra pode ter acabado de entrar no lugar.
                if (e.codigo == "sessao" && prefs.sessaoNuvem(contaId) == sessao) prefs.salvarSessaoNuvem(contaId, "")
                throw e
            }
        }

        /** Entra na nuvem e liga a conta a este aparelho. [contaAberta] é a conta em uso, se houver. */
        fun conectar(email: String, senha: String, contaAberta: String?, banco: BancoLocal, prefs: Preferencias): Conta? {
            val s = NuvemClient().entrar(email, senha) ?: return null
            val conta = banco.ligarConta(s.contaId, s.email, senha, contaAberta)
            prefs.salvarSessaoNuvem(conta.id, s.codigo)
            return conta
        }
    }
}

private fun JSONArray.objetos(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

private fun JSONObject.textoOuNulo(campo: String): String? =
    if (isNull(campo)) null else optString(campo).takeIf { it.isNotEmpty() }

private fun LinkItem.paraJson(idParaUid: Map<Long, String>) = JSONObject()
    .put("url", url).put("dominio", dominio).put("titulo", titulo).put("texto", texto).put("autor", autor)
    .put("imagem", imagem).put("origem", origem).put("publicado_em", publicadoEm ?: JSONObject.NULL)
    .put("criado_em", criadoEm).put("atualizado_em", atualizadoEm).put("excluido_em", excluidoEm ?: JSONObject.NULL)
    .put("estado", estado).put("aviso", aviso)
    .put("categoria_uid", categoriaId?.let { idParaUid[it] } ?: JSONObject.NULL)
    .put("confianca", confianca ?: JSONObject.NULL)
    .put("categoria_manual", if (categoriaManual) 1 else 0)

private fun JSONObject.paraLink(contaId: String, uidParaId: Map<String, Long>) = LinkItem(
    contaId = contaId,
    url = getString("url"),
    dominio = getString("dominio"),
    titulo = optString("titulo", ""),
    texto = optString("texto", ""),
    autor = optString("autor", ""),
    imagem = optString("imagem", ""),
    origem = optString("origem", "manual"),
    publicadoEm = textoOuNulo("publicado_em"),
    criadoEm = getString("criado_em"),
    atualizadoEm = getString("atualizado_em"),
    excluidoEm = textoOuNulo("excluido_em"),
    estado = optString("estado", "pronto"),
    aviso = optString("aviso", ""),
    categoriaId = textoOuNulo("categoria_uid")?.let { uidParaId[it] },
    confianca = if (isNull("confianca")) null else optDouble("confianca"),
    categoriaManual = optInt("categoria_manual", 0) != 0,
)
