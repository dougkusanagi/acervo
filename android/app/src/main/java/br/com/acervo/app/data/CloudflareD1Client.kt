package br.com.acervo.app.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class ErroD1(mensagem: String, causa: Throwable? = null) : RuntimeException(mensagem, causa)

class CloudflareD1Client(
    private val cfg: ConfigNuvem,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build(),
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun endpoint(): String =
        "https://api.cloudflare.com/client/v4/accounts/${cfg.accountId}/d1/database/${cfg.databaseId}/query"

    fun executar(sql: String, params: List<Any?> = emptyList()): List<JSONObject> {
        if (!cfg.ativo) throw ErroD1("Cloudflare D1 não está configurado.")
        val payload = JSONObject().apply {
            put("sql", sql)
            if (params.isNotEmpty()) {
                val arr = JSONArray()
                params.forEach { v -> arr.put(v ?: JSONObject.NULL) }
                put("params", arr)
            }
        }
        val req = Request.Builder()
            .url(endpoint())
            .header("Authorization", "Bearer ${cfg.apiToken}")
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMedia))
            .build()

        val resp = try {
            http.newCall(req).execute()
        } catch (e: Exception) {
            throw ErroD1("Falha de rede ao acessar o Cloudflare D1: ${e.message}", e)
        }

        resp.use { r ->
            val bodyStr = r.body?.string().orEmpty()
            val corpo = try {
                JSONObject(bodyStr)
            } catch (e: Exception) {
                throw ErroD1("Resposta inválida do Cloudflare D1 (HTTP ${r.code}).", e)
            }
            if (r.code >= 400 || !corpo.optBoolean("success", false)) {
                val erros = corpo.optJSONArray("errors")
                val detalhe = if (erros != null && erros.length() > 0) {
                    (0 until erros.length()).joinToString("; ") { i ->
                        erros.optJSONObject(i)?.optString("message") ?: erros.optString(i)
                    }
                } else {
                    "HTTP ${r.code}"
                }
                throw ErroD1("Erro no Cloudflare D1: $detalhe")
            }
            val resultados = corpo.optJSONArray("result") ?: return emptyList()
            if (resultados.length() == 0) return emptyList()
            val primeiro = resultados.getJSONObject(0)
            if (!primeiro.optBoolean("success", true)) {
                throw ErroD1("Consulta D1 falhou: ${primeiro.optString("error", "erro desconhecido")}")
            }
            val linhas = primeiro.optJSONArray("results") ?: return emptyList()
            return (0 until linhas.length()).map { linhas.getJSONObject(it) }
        }
    }

    fun buscarContaPorEmail(email: String): Conta? {
        val linhas = executar("SELECT * FROM contas WHERE email = ? LIMIT 1", listOf(Seguranca.normalizarEmail(email)))
        val row = linhas.firstOrNull() ?: return null
        return Conta(
            id = row.getString("id"),
            email = row.getString("email"),
            senhaHash = row.getString("senha_hash"),
            token = row.getString("token"),
            criadoEm = row.getString("criado_em"),
            atualizadoEm = row.getString("atualizado_em"),
        )
    }

    fun upsertConta(conta: Conta) {
        executar(
            """
            INSERT INTO contas (id, email, senha_hash, token, criado_em, atualizado_em)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                email = excluded.email,
                senha_hash = excluded.senha_hash,
                token = excluded.token,
                atualizado_em = excluded.atualizado_em
            WHERE excluded.atualizado_em >= contas.atualizado_em
            """.trimIndent(),
            listOf(conta.id, conta.email, conta.senhaHash, conta.token, conta.criadoEm, conta.atualizadoEm)
        )
    }

    fun sincronizarConta(contaId: String, banco: BancoLocal, prefs: Preferencias): ResultadoSync {
        val conta = banco.buscarContaPorId(contaId) ?: throw ErroD1("Conta local não encontrada.")
        upsertConta(conta)
        executar("SELECT * FROM contas WHERE id = ? LIMIT 1", listOf(contaId)).firstOrNull()?.let { rem ->
            val atualRem = rem.optString("atualizado_em", "")
            if (atualRem > conta.atualizadoEm) {
                banco.atualizarConta(
                    conta.copy(
                        email = rem.getString("email"),
                        senhaHash = rem.getString("senha_hash"),
                        token = rem.getString("token"),
                        atualizadoEm = atualRem,
                    )
                )
            }
        }

        var catEnv = 0
        var catRec = 0
        var linksEnv = 0
        var linksRec = 0

        // 1. Categorias
        val locaisCat = banco.listarCategorias(contaId, incluirExcluidas = true)
        val remotasCat = executar("SELECT * FROM categorias WHERE conta_id = ?", listOf(contaId))
        val mapaRemCat = remotasCat.associateBy { it.getString("uid") }
        val mapaLocCat = locaisCat.associateBy { it.uid }

        for (cat in locaisCat) {
            val rem = mapaRemCat[cat.uid]
            if (rem == null || cat.atualizadoEm > rem.optString("atualizado_em", "")) {
                executar(
                    """
                    INSERT INTO categorias (uid, conta_id, nome, descricao, atualizado_em, excluido_em)
                    VALUES (?, ?, ?, ?, ?, ?)
                    ON CONFLICT(uid) DO UPDATE SET
                        nome = excluded.nome,
                        descricao = excluded.descricao,
                        atualizado_em = excluded.atualizado_em,
                        excluido_em = excluded.excluido_em
                    """.trimIndent(),
                    listOf(cat.uid, contaId, cat.nome, cat.descricao, cat.atualizadoEm, cat.excluidoEm)
                )
                catEnv++
            }
        }

        for (rem in remotasCat) {
            val uid = rem.getString("uid")
            val loc = mapaLocCat[uid]
            val atualRem = rem.getString("atualizado_em")
            if (loc == null || atualRem > loc.atualizadoEm) {
                banco.upsertCategoriaRemota(
                    contaId = contaId,
                    uid = uid,
                    nome = rem.getString("nome"),
                    descricao = rem.optString("descricao", ""),
                    atualizadoEm = atualRem,
                    excluidoEm = rem.optStringOrNull("excluido_em"),
                )
                catRec++
            }
        }

        val catsAtual = banco.listarCategorias(contaId, incluirExcluidas = true)
        val idParaUid = catsAtual.associate { it.id to it.uid }
        val uidParaId = catsAtual.associate { it.uid to it.id }

        // 2. Links (push em lotes de 5)
        val locaisLinks = banco.listarTodosLinksParaSync(contaId)
        val remotosLinks = executar("SELECT * FROM links WHERE conta_id = ?", listOf(contaId))
        val mapaRemLinks = remotosLinks.associateBy { it.getString("url") }
        val mapaLocLinks = locaisLinks.associateBy { it.url }

        val paraEnviar = locaisLinks.filter { link ->
            val rem = mapaRemLinks[link.url]
            rem == null || link.atualizadoEm > rem.optString("atualizado_em", "")
        }

        paraEnviar.chunked(5).forEach { lote ->
            val placeholders = lote.joinToString(", ") { "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)" }
            val params = mutableListOf<Any?>()
            lote.forEach { link ->
                params.addAll(
                    listOf(
                        contaId,
                        link.url,
                        link.dominio,
                        link.titulo,
                        link.texto,
                        link.autor,
                        link.imagem,
                        link.origem,
                        link.publicadoEm,
                        link.criadoEm,
                        link.atualizadoEm,
                        link.excluidoEm,
                        link.estado,
                        link.aviso,
                        link.categoriaId?.let { idParaUid[it] },
                        link.confianca,
                        if (link.categoriaManual) 1 else 0,
                    )
                )
            }
            executar(
                """
                INSERT INTO links (conta_id, url, dominio, titulo, texto, autor, imagem, origem, publicado_em,
                    criado_em, atualizado_em, excluido_em, estado, aviso, categoria_uid, confianca, categoria_manual)
                VALUES $placeholders
                ON CONFLICT(conta_id, url) DO UPDATE SET
                    dominio = excluded.dominio,
                    titulo = excluded.titulo,
                    texto = excluded.texto,
                    autor = excluded.autor,
                    imagem = excluded.imagem,
                    origem = excluded.origem,
                    publicado_em = excluded.publicado_em,
                    atualizado_em = excluded.atualizado_em,
                    excluido_em = excluded.excluido_em,
                    estado = excluded.estado,
                    aviso = excluded.aviso,
                    categoria_uid = excluded.categoria_uid,
                    confianca = excluded.confianca,
                    categoria_manual = excluded.categoria_manual
                """.trimIndent(),
                params
            )
            linksEnv += lote.size
        }

        for (rem in remotosLinks) {
            val url = rem.getString("url")
            val loc = mapaLocLinks[url]
            val atualRem = rem.getString("atualizado_em")
            if (loc == null || atualRem > loc.atualizadoEm) {
                val catUid = rem.optStringOrNull("categoria_uid")
                val confianca = if (rem.isNull("confianca")) null else rem.optDouble("confianca")
                banco.upsertLinkRemoto(
                    LinkItem(
                        contaId = contaId,
                        url = url,
                        dominio = rem.getString("dominio"),
                        titulo = rem.optString("titulo", ""),
                        texto = rem.optString("texto", ""),
                        autor = rem.optString("autor", ""),
                        imagem = rem.optString("imagem", ""),
                        origem = rem.optString("origem", "manual"),
                        publicadoEm = rem.optStringOrNull("publicado_em"),
                        criadoEm = rem.getString("criado_em"),
                        atualizadoEm = atualRem,
                        excluidoEm = rem.optStringOrNull("excluido_em"),
                        estado = rem.optString("estado", "pronto"),
                        aviso = rem.optString("aviso", ""),
                        categoriaId = catUid?.let { uidParaId[it] },
                        confianca = confianca,
                        categoriaManual = rem.optInt("categoria_manual", 0) != 0,
                    )
                )
                linksRec++
            }
        }

        val momento = Seguranca.agoraIso()
        prefs.salvarUltimaSync(contaId, momento)
        return ResultadoSync(
            sincronizadoEm = momento,
            categoriasEnviadas = catEnv,
            categoriasRecebidas = catRec,
            linksEnviados = linksEnv,
            linksRecebidos = linksRec,
        )
    }

    fun importarContaRemota(email: String, senha: String, banco: BancoLocal, prefs: Preferencias): Conta? {
        val remota = buscarContaPorEmail(email) ?: return null
        if (!Seguranca.verificarSenha(senha, remota.senhaHash)) return null
        val conta = banco.buscarContaPorId(remota.id) ?: banco.criarConta(
            email = remota.email,
            senhaHash = remota.senhaHash,
            contaId = remota.id,
            token = remota.token,
            comCategoriasPadrao = false,
        )
        sincronizarConta(conta.id, banco, prefs)
        return conta
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
}
