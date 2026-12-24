package br.com.acervo.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class BancoLocal(context: Context) : SQLiteOpenHelper(context, "acervo.db", null, 1) {

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        db.execSQL("CREATE TABLE IF NOT EXISTS busca_vetores(link_id INTEGER PRIMARY KEY REFERENCES links(id) ON DELETE CASCADE, chave TEXT NOT NULL, vetor BLOB NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS busca_ocr(link_id INTEGER PRIMARY KEY REFERENCES links(id) ON DELETE CASCADE, imagem TEXT NOT NULL, texto TEXT NOT NULL)")
    }

    fun lerOcr(link: LinkItem): String = readableDatabase.rawQuery(
        "SELECT texto FROM busca_ocr WHERE link_id=? AND imagem=?",
        arrayOf(link.id.toString(), link.imagem)
    ).use { if (it.moveToFirst()) it.getString(0) else "" }

    fun salvarOcr(contaId: String, id: Long, imagem: String, texto: String) {
        if (texto.isBlank()) return
        writableDatabase.execSQL(
            "INSERT OR REPLACE INTO busca_ocr SELECT id, imagem, ? FROM links WHERE conta_id=? AND id=? AND imagem=? AND excluido_em IS NULL",
            arrayOf(texto, contaId, id, imagem)
        )
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS contas (
                id TEXT PRIMARY KEY,
                email TEXT NOT NULL UNIQUE COLLATE NOCASE,
                senha_hash TEXT NOT NULL,
                token TEXT NOT NULL UNIQUE,
                criado_em TEXT NOT NULL,
                atualizado_em TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS categorias (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                conta_id TEXT NOT NULL REFERENCES contas(id) ON DELETE CASCADE,
                uid TEXT NOT NULL,
                nome TEXT NOT NULL COLLATE NOCASE,
                descricao TEXT NOT NULL DEFAULT '',
                atualizado_em TEXT NOT NULL,
                excluido_em TEXT,
                UNIQUE(conta_id, uid)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE UNIQUE INDEX IF NOT EXISTS categorias_conta_nome_ativas
                ON categorias(conta_id, nome) WHERE excluido_em IS NULL
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS categorias_conta ON categorias(conta_id)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS links (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                conta_id TEXT NOT NULL REFERENCES contas(id) ON DELETE CASCADE,
                url TEXT NOT NULL,
                dominio TEXT NOT NULL,
                titulo TEXT NOT NULL DEFAULT '',
                texto TEXT NOT NULL DEFAULT '',
                autor TEXT NOT NULL DEFAULT '',
                imagem TEXT NOT NULL DEFAULT '',
                origem TEXT NOT NULL,
                publicado_em TEXT,
                criado_em TEXT NOT NULL,
                atualizado_em TEXT NOT NULL,
                excluido_em TEXT,
                estado TEXT NOT NULL DEFAULT 'novo',
                aviso TEXT NOT NULL DEFAULT '',
                categoria_id INTEGER REFERENCES categorias(id) ON DELETE SET NULL,
                confianca REAL,
                categoria_manual INTEGER NOT NULL DEFAULT 0,
                UNIQUE(conta_id, url)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS links_conta ON links(conta_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS links_categoria ON links(categoria_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    // ---------- Contas ----------

    fun criarConta(
        email: String,
        senha: String? = null,
        senhaHash: String? = null,
        contaId: String? = null,
        token: String? = null,
        comCategoriasPadrao: Boolean = true,
    ): Conta {
        val agora = Seguranca.agoraIso()
        val conta = Conta(
            id = contaId ?: Seguranca.novoUid(),
            email = Seguranca.normalizarEmail(email),
            senhaHash = senhaHash ?: Seguranca.hashSenha(senha ?: ""),
            token = token ?: Seguranca.novoToken(),
            criadoEm = agora,
            atualizadoEm = agora,
        )
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("id", conta.id)
            put("email", conta.email)
            put("senha_hash", conta.senhaHash)
            put("token", conta.token)
            put("criado_em", conta.criadoEm)
            put("atualizado_em", conta.atualizadoEm)
        }
        db.insertOrThrow("contas", null, cv)
        if (comCategoriasPadrao) {
            CATEGORIAS_PADRAO.forEach { (nome, desc) ->
                val catCv = ContentValues().apply {
                    put("conta_id", conta.id)
                    put("uid", Seguranca.novoUid())
                    put("nome", nome)
                    put("descricao", desc)
                    put("atualizado_em", agora)
                    putNull("excluido_em")
                }
                db.insert("categorias", null, catCv)
            }
        }
        return conta
    }

    fun buscarContaPorId(id: String): Conta? {
        readableDatabase.rawQuery("SELECT * FROM contas WHERE id = ? LIMIT 1", arrayOf(id)).use { c ->
            return if (c.moveToFirst()) c.toConta() else null
        }
    }

    fun buscarContaPorEmail(email: String): Conta? {
        val norm = Seguranca.normalizarEmail(email)
        readableDatabase.rawQuery("SELECT * FROM contas WHERE email = ? LIMIT 1", arrayOf(norm)).use { c ->
            return if (c.moveToFirst()) c.toConta() else null
        }
    }

    fun atualizarConta(conta: Conta) {
        val cv = ContentValues().apply {
            put("email", conta.email)
            put("senha_hash", conta.senhaHash)
            put("token", conta.token)
            put("atualizado_em", conta.atualizadoEm)
        }
        writableDatabase.update("contas", cv, "id = ?", arrayOf(conta.id))
    }

    fun atualizarEmail(contaId: String, email: String) {
        val dono = buscarContaPorEmail(email)
        if (dono != null) return // já é o e-mail desta conta, ou é de outra conta deste aparelho
        writableDatabase.update("contas", ContentValues().apply { put("email", email) }, "id = ?", arrayOf(contaId))
    }

    /**
     * Acha ou cria a conta local da conta da nuvem. Uma conta que só existia aqui assume o id da
     * nuvem, e os links dos dois lados se juntam na sincronização.
     */
    fun ligarConta(id: String, email: String, senha: String, contaAberta: String?): Conta {
        val hash = Seguranca.hashSenha(senha)
        val local = buscarContaPorId(id) ?: contaAberta?.let { buscarContaPorId(it) } ?: buscarContaPorEmail(email)
            ?: return criarConta(email, senhaHash = hash, contaId = id, comCategoriasPadrao = false)
        val db = writableDatabase
        val temLinks = db.rawQuery("SELECT 1 FROM links WHERE conta_id = ? LIMIT 1", arrayOf(local.id)).use { it.moveToFirst() }
        if (local.id != id && local.id != contaAberta && temLinks && !Seguranca.verificarSenha(senha, local.senhaHash)) {
            throw ErroNuvem("Já existe neste aparelho uma conta com este e-mail e outra senha. Entre nela e ligue-a em Conexões.")
        }
        val dono = buscarContaPorEmail(email)
        if (dono != null && dono.id != local.id) throw ErroNuvem("Já existe neste aparelho outra conta com o e-mail da conta da nuvem.")
        db.beginTransaction()
        try {
            if (local.id != id) {
                db.execSQL("PRAGMA defer_foreign_keys = ON")
                db.execSQL("UPDATE contas SET id = ? WHERE id = ?", arrayOf(id, local.id))
                db.execSQL("UPDATE categorias SET conta_id = ? WHERE conta_id = ?", arrayOf(id, local.id))
                db.execSQL("UPDATE links SET conta_id = ? WHERE conta_id = ?", arrayOf(id, local.id))
                if (!temLinks) db.execSQL("DELETE FROM categorias WHERE conta_id = ?", arrayOf(id))
            }
            db.execSQL("UPDATE contas SET email = ?, senha_hash = ? WHERE id = ?", arrayOf(email, hash, id))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return local.copy(id = id, email = email, senhaHash = hash)
    }

    // ---------- Categorias ----------

    fun listarCategorias(contaId: String, incluirExcluidas: Boolean = false): List<Categoria> {
        val sql = if (incluirExcluidas) {
            "SELECT c.*, 0 AS total_links FROM categorias c WHERE c.conta_id = ? ORDER BY c.nome"
        } else {
            """
            SELECT c.*, COUNT(l.id) AS total_links
            FROM categorias c
            LEFT JOIN links l ON l.categoria_id = c.id AND l.conta_id = c.conta_id AND l.excluido_em IS NULL
            WHERE c.conta_id = ? AND c.excluido_em IS NULL
            GROUP BY c.id
            ORDER BY c.nome
            """.trimIndent()
        }
        val lista = mutableListOf<Categoria>()
        readableDatabase.rawQuery(sql, arrayOf(contaId)).use { c ->
            while (c.moveToNext()) lista.add(c.toCategoria())
        }
        return lista
    }

    fun criarCategoria(contaId: String, nome: String, descricao: String): Result<Long> {
        val nomeLimpo = nome.trim().replace(Regex("\\s+"), " ")
        val descLimpa = descricao.trim().replace(Regex("\\s+"), " ")
        if (nomeLimpo.isEmpty()) return Result.failure(IllegalArgumentException("Informe o nome da categoria."))
        if (nomeLimpo.length > 40) return Result.failure(IllegalArgumentException("O nome pode ter até 40 caracteres."))
        if (descLimpa.length > 200) return Result.failure(IllegalArgumentException("A descrição pode ter até 200 caracteres."))

        val ativas = listarCategorias(contaId)
        if (ativas.size >= 20) return Result.failure(IllegalArgumentException("O limite é de 20 categorias."))
        if (ativas.any { it.nome.equals(nomeLimpo, ignoreCase = true) }) {
            return Result.failure(IllegalArgumentException("Já existe uma categoria chamada “$nomeLimpo”."))
        }
        val cv = ContentValues().apply {
            put("conta_id", contaId)
            put("uid", Seguranca.novoUid())
            put("nome", nomeLimpo)
            put("descricao", descLimpa)
            put("atualizado_em", Seguranca.agoraIso())
            putNull("excluido_em")
        }
        val id = writableDatabase.insertOrThrow("categorias", null, cv)
        return Result.success(id)
    }

    fun editarCategoria(contaId: String, catId: Long, nome: String, descricao: String): Result<Unit> {
        val nomeLimpo = nome.trim().replace(Regex("\\s+"), " ")
        val descLimpa = descricao.trim().replace(Regex("\\s+"), " ")
        if (nomeLimpo.isEmpty()) return Result.failure(IllegalArgumentException("Informe o nome da categoria."))
        if (nomeLimpo.length > 40) return Result.failure(IllegalArgumentException("O nome pode ter até 40 caracteres."))
        if (descLimpa.length > 200) return Result.failure(IllegalArgumentException("A descrição pode ter até 200 caracteres."))
        val ativas = listarCategorias(contaId)
        if (ativas.any { it.id != catId && it.nome.equals(nomeLimpo, ignoreCase = true) }) {
            return Result.failure(IllegalArgumentException("Já existe uma categoria chamada “$nomeLimpo”."))
        }
        val cv = ContentValues().apply {
            put("nome", nomeLimpo)
            put("descricao", descLimpa)
            put("atualizado_em", Seguranca.agoraIso())
        }
        writableDatabase.update("categorias", cv, "id = ? AND conta_id = ?", arrayOf(catId.toString(), contaId))
        return Result.success(Unit)
    }

    fun excluirCategoria(contaId: String, catId: Long) {
        val agora = Seguranca.agoraIso()
        val db = writableDatabase
        db.execSQL(
            "UPDATE links SET estado = 'classificar', categoria_id = NULL, atualizado_em = ? WHERE conta_id = ? AND categoria_id = ? AND categoria_manual = 0",
            arrayOf(agora, contaId, catId)
        )
        db.execSQL(
            "UPDATE links SET categoria_id = NULL, atualizado_em = ? WHERE conta_id = ? AND categoria_id = ? AND categoria_manual = 1",
            arrayOf(agora, contaId, catId)
        )
        db.execSQL(
            "UPDATE categorias SET excluido_em = ?, atualizado_em = ? WHERE id = ? AND conta_id = ?",
            arrayOf(agora, agora, catId, contaId)
        )
    }

    fun upsertCategoriaRemota(
        contaId: String,
        uid: String,
        nome: String,
        descricao: String,
        atualizadoEm: String,
        excluidoEm: String?,
    ) {
        val db = writableDatabase
        val existente = readableDatabase.rawQuery(
            "SELECT id, atualizado_em FROM categorias WHERE conta_id = ? AND uid = ? LIMIT 1",
            arrayOf(contaId, uid)
        ).use { c -> if (c.moveToFirst()) c.getLong(0) to c.getString(1) else null }

        if (existente != null) {
            if (atualizadoEm > existente.second) {
                val cv = ContentValues().apply {
                    put("nome", nome)
                    put("descricao", descricao)
                    put("atualizado_em", atualizadoEm)
                    if (excluidoEm == null) putNull("excluido_em") else put("excluido_em", excluidoEm)
                }
                db.update("categorias", cv, "id = ?", arrayOf(existente.first.toString()))
            }
            return
        }

        if (excluidoEm == null) {
            val conflitoId = readableDatabase.rawQuery(
                "SELECT id FROM categorias WHERE conta_id = ? AND nome = ? AND excluido_em IS NULL LIMIT 1",
                arrayOf(contaId, nome)
            ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
            if (conflitoId != null) {
                val cv = ContentValues().apply {
                    put("uid", uid)
                    put("descricao", descricao)
                    put("atualizado_em", atualizadoEm)
                }
                db.update("categorias", cv, "id = ?", arrayOf(conflitoId.toString()))
                return
            }
        }

        val cv = ContentValues().apply {
            put("conta_id", contaId)
            put("uid", uid)
            put("nome", nome)
            put("descricao", descricao)
            put("atualizado_em", atualizadoEm)
            if (excluidoEm == null) putNull("excluido_em") else put("excluido_em", excluidoEm)
        }
        db.insert("categorias", null, cv)
    }

    // ---------- Links ----------

    fun salvarLink(
        contaId: String,
        urlBruta: String,
        origem: String,
        restaurar: Boolean,
        titulo: String = "",
        texto: String = "",
        autor: String = "",
        imagem: String = "",
        publicadoEm: String? = null,
        categoriaId: Long? = null,
        ordemSegundos: Long = 0L,
    ): Pair<Long?, String> {
        val url = Seguranca.normalizarUrl(urlBruta) ?: return null to "invalido"
        val db = writableDatabase
        val atual = readableDatabase.rawQuery(
            "SELECT id, excluido_em FROM links WHERE conta_id = ? AND url = ? LIMIT 1",
            arrayOf(contaId, url)
        ).use { c ->
            if (c.moveToFirst()) c.getLong(0) to c.getString(1) else null
        }

        if (atual != null) {
            val (id, excluidoEm) = atual
            if (excluidoEm == null) return id to "existente"
            if (!restaurar) return id to "ignorado"
            val cv = ContentValues().apply {
                putNull("excluido_em")
                put("atualizado_em", Seguranca.agoraIso())
            }
            db.update("links", cv, "id = ?", arrayOf(id.toString()))
            return id to "restaurado"
        }

        val agora = Seguranca.agoraIso()
        val criadoEm = Seguranca.agoraIso(ordemSegundos.coerceIn(0, 10_000_000))
        val imgLimpa = imagem.trim().take(2000).takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: ""
        val estado = when {
            categoriaId != null -> "pronto"
            titulo.isNotBlank() || texto.isNotBlank() -> "classificar"
            else -> "novo"
        }
        val cv = ContentValues().apply {
            put("conta_id", contaId)
            put("url", url)
            put("dominio", Seguranca.dominio(url))
            put("titulo", titulo.trim().take(300))
            put("texto", texto.trim().take(8000))
            put("autor", autor.trim().take(200))
            put("imagem", imgLimpa)
            put("origem", origem)
            if (publicadoEm.isNullOrBlank()) putNull("publicado_em") else put("publicado_em", publicadoEm.take(40))
            put("criado_em", criadoEm)
            put("atualizado_em", agora)
            putNull("excluido_em")
            put("estado", estado)
            put("aviso", "")
            if (categoriaId == null) putNull("categoria_id") else put("categoria_id", categoriaId)
            putNull("confianca")
            put("categoria_manual", if (categoriaId != null) 1 else 0)
        }
        val id = db.insertOrThrow("links", null, cv)
        return id to "criado"
    }

    fun listarLinks(
        contaId: String,
        busca: String = "",
        categoriaId: Long? = null,
        semCategoria: Boolean = false,
        apenasRevisar: Boolean = false,
        limite: Int = 200,
    ): List<LinkItem> {
        val where = mutableListOf("l.conta_id = ?", "l.excluido_em IS NULL")
        val args = mutableListOf(contaId)
        val q = busca.trim()
        if (q.isNotEmpty()) {
            where.add("(l.titulo LIKE ? OR l.texto LIKE ? OR l.autor LIKE ? OR l.url LIKE ?)")
            repeat(4) { args.add("%$q%") }
        }
        if (semCategoria) {
            where.add("l.categoria_id IS NULL AND l.estado = 'pronto'")
        } else if (categoriaId != null) {
            where.add("l.categoria_id = ?")
            args.add(categoriaId.toString())
        }
        if (apenasRevisar) {
            where.add("l.estado = 'pronto' AND l.categoria_manual = 0 AND (l.confianca IS NULL OR l.confianca < 0.85)")
        }
        args.add(limite.toString())

        val sql = """
            SELECT l.*, c.nome AS categoria_nome
            FROM links l
            LEFT JOIN categorias c ON c.id = l.categoria_id AND c.excluido_em IS NULL
            WHERE ${where.joinToString(" AND ")}
            ORDER BY l.criado_em DESC, l.id DESC
            LIMIT ?
        """.trimIndent()
        val lista = mutableListOf<LinkItem>()
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) lista.add(c.toLinkItem())
        }
        return lista
    }

    /** Links com categoria escolhida pela pessoa: base da sugestão por exemplos parecidos. */
    fun listarLinksCategorizadosManual(contaId: String, limite: Int): List<LinkItem> {
        val lista = mutableListOf<LinkItem>()
        readableDatabase.rawQuery(
            """SELECT l.*, NULL AS categoria_nome FROM links l
               WHERE l.conta_id = ? AND l.excluido_em IS NULL AND l.categoria_manual = 1 AND l.categoria_id IS NOT NULL
               ORDER BY l.atualizado_em DESC LIMIT ?""",
            arrayOf(contaId, limite.toString())
        ).use { c ->
            while (c.moveToNext()) lista.add(c.toLinkItem())
        }
        return lista
    }

    fun listarTodosLinksParaSync(contaId: String): List<LinkItem> {
        val lista = mutableListOf<LinkItem>()
        readableDatabase.rawQuery(
            "SELECT l.*, NULL AS categoria_nome FROM links l WHERE l.conta_id = ?",
            arrayOf(contaId)
        ).use { c ->
            while (c.moveToNext()) lista.add(c.toLinkItem())
        }
        return lista
    }

    fun resumoDashboard(contaId: String): ResumoDashboard {
        val db = readableDatabase
        fun contar(sql: String, vararg args: String): Int =
            db.rawQuery(sql, args).use { if (it.moveToFirst()) it.getInt(0) else 0 }

        return ResumoDashboard(
            totalLinks = contar("SELECT COUNT(*) FROM links WHERE conta_id = ? AND excluido_em IS NULL", contaId),
            aRevisar = contar(
                "SELECT COUNT(*) FROM links WHERE conta_id = ? AND excluido_em IS NULL AND estado = 'pronto' AND categoria_manual = 0 AND (confianca IS NULL OR confianca < 0.85)",
                contaId
            ),
            pendentes = contar(
                "SELECT COUNT(*) FROM links WHERE conta_id = ? AND excluido_em IS NULL AND estado != 'pronto'",
                contaId
            ),
            totalCategorias = contar(
                "SELECT COUNT(*) FROM categorias WHERE conta_id = ? AND excluido_em IS NULL",
                contaId
            ),
            semCategoria = contar(
                "SELECT COUNT(*) FROM links WHERE conta_id = ? AND excluido_em IS NULL AND categoria_id IS NULL AND estado = 'pronto'",
                contaId
            ),
        )
    }

    fun mudarCategoriaLink(contaId: String, linkId: Long, categoriaId: Long?) {
        val cv = ContentValues().apply {
            if (categoriaId == null) putNull("categoria_id") else put("categoria_id", categoriaId)
            put("categoria_manual", 1)
            put("estado", "pronto")
            put("atualizado_em", Seguranca.agoraIso())
        }
        writableDatabase.update("links", cv, "id = ? AND conta_id = ?", arrayOf(linkId.toString(), contaId))
    }

    fun buscarLinkPorUrl(contaId: String, url: String): LinkItem? {
        val normalizada = Seguranca.normalizarUrl(url) ?: return null
        val id = readableDatabase.rawQuery(
            "SELECT id FROM links WHERE conta_id = ? AND url = ?", arrayOf(contaId, normalizada)
        ).use { if (it.moveToFirst()) it.getLong(0) else return null }
        return buscarLinkPorId(contaId, id)
    }

    fun buscarLinkPorId(contaId: String, linkId: Long): LinkItem? {
        val sql = """
            SELECT l.*, c.nome AS categoria_nome
            FROM links l
            LEFT JOIN categorias c ON c.id = l.categoria_id AND c.excluido_em IS NULL
            WHERE l.conta_id = ? AND l.id = ?
            LIMIT 1
        """.trimIndent()
        return readableDatabase.rawQuery(sql, arrayOf(contaId, linkId.toString())).use { c ->
            if (c.moveToFirst()) c.toLinkItem() else null
        }
    }

    fun atualizarMetadadosLink(
        contaId: String,
        linkId: Long,
        meta: MetadadosLink,
    ) {
        val atual = buscarLinkPorId(contaId, linkId) ?: return
        val novoTitulo = atual.titulo.ifBlank { meta.titulo }.trim().take(300)
        val novoTexto = atual.texto.ifBlank { meta.texto }.trim().take(8000)
        val novoAutor = atual.autor.ifBlank { meta.autor }.trim().take(200)
        val imgLimpa = meta.imagem.trim().take(2000).takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: ""
        val novaImagem = atual.imagem.ifBlank { imgLimpa }
        val novoEstado = when {
            atual.estado == "pronto" -> "pronto"
            novoTitulo.isNotBlank() || novoTexto.isNotBlank() -> "classificar"
            else -> atual.estado
        }
        val cv = ContentValues().apply {
            put("titulo", novoTitulo)
            put("texto", novoTexto)
            put("autor", novoAutor)
            put("imagem", novaImagem)
            if (atual.publicadoEm.isNullOrBlank() && !meta.publicadoEm.isNullOrBlank()) {
                put("publicado_em", meta.publicadoEm.take(40))
            }
            put("estado", novoEstado)
            put("atualizado_em", Seguranca.agoraIso())
        }
        writableDatabase.update("links", cv, "id = ? AND conta_id = ?", arrayOf(linkId.toString(), contaId))
    }

    fun excluirLink(contaId: String, linkId: Long) {
        val agora = Seguranca.agoraIso()
        val cv = ContentValues().apply {
            put("excluido_em", agora)
            put("atualizado_em", agora)
        }
        writableDatabase.update("links", cv, "id = ? AND conta_id = ?", arrayOf(linkId.toString(), contaId))
    }

    fun restaurarLink(contaId: String, linkId: Long) {
        val cv = ContentValues().apply {
            putNull("excluido_em")
            put("atualizado_em", Seguranca.agoraIso())
        }
        writableDatabase.update("links", cv, "id = ? AND conta_id = ?", arrayOf(linkId.toString(), contaId))
    }

    fun upsertLinkRemoto(link: LinkItem) {
        val db = writableDatabase
        val existente = readableDatabase.rawQuery(
            "SELECT id, atualizado_em FROM links WHERE conta_id = ? AND url = ? LIMIT 1",
            arrayOf(link.contaId, link.url)
        ).use { c -> if (c.moveToFirst()) c.getLong(0) to c.getString(1) else null }

        val cv = ContentValues().apply {
            put("dominio", link.dominio)
            put("titulo", link.titulo)
            put("texto", link.texto)
            put("autor", link.autor)
            put("imagem", link.imagem)
            put("origem", link.origem)
            if (link.publicadoEm == null) putNull("publicado_em") else put("publicado_em", link.publicadoEm)
            put("atualizado_em", link.atualizadoEm)
            if (link.excluidoEm == null) putNull("excluido_em") else put("excluido_em", link.excluidoEm)
            put("estado", link.estado)
            put("aviso", link.aviso)
            if (link.categoriaId == null) putNull("categoria_id") else put("categoria_id", link.categoriaId)
            if (link.confianca == null) putNull("confianca") else put("confianca", link.confianca)
            put("categoria_manual", if (link.categoriaManual) 1 else 0)
        }

        if (existente == null) {
            cv.put("conta_id", link.contaId)
            cv.put("url", link.url)
            cv.put("criado_em", link.criadoEm)
            db.insert("links", null, cv)
        } else if (link.atualizadoEm > existente.second) {
            db.update("links", cv, "id = ?", arrayOf(existente.first.toString()))
        }
    }

    // ---------- Mappers ----------

    private fun Cursor.toConta() = Conta(
        id = getString(getColumnIndexOrThrow("id")),
        email = getString(getColumnIndexOrThrow("email")),
        senhaHash = getString(getColumnIndexOrThrow("senha_hash")),
        token = getString(getColumnIndexOrThrow("token")),
        criadoEm = getString(getColumnIndexOrThrow("criado_em")),
        atualizadoEm = getString(getColumnIndexOrThrow("atualizado_em")),
    )

    private fun Cursor.toCategoria() = Categoria(
        id = getLong(getColumnIndexOrThrow("id")),
        contaId = getString(getColumnIndexOrThrow("conta_id")),
        uid = getString(getColumnIndexOrThrow("uid")),
        nome = getString(getColumnIndexOrThrow("nome")),
        descricao = getString(getColumnIndexOrThrow("descricao")),
        atualizadoEm = getString(getColumnIndexOrThrow("atualizado_em")),
        excluidoEm = getStringOrNull("excluido_em"),
        totalLinks = getColumnIndex("total_links").takeIf { it >= 0 }?.let { getInt(it) } ?: 0,
    )

    private fun Cursor.toLinkItem() = LinkItem(
        id = getLong(getColumnIndexOrThrow("id")),
        contaId = getString(getColumnIndexOrThrow("conta_id")),
        url = getString(getColumnIndexOrThrow("url")),
        dominio = getString(getColumnIndexOrThrow("dominio")),
        titulo = getString(getColumnIndexOrThrow("titulo")),
        texto = getString(getColumnIndexOrThrow("texto")),
        autor = getString(getColumnIndexOrThrow("autor")),
        imagem = getString(getColumnIndexOrThrow("imagem")),
        origem = getString(getColumnIndexOrThrow("origem")),
        publicadoEm = getStringOrNull("publicado_em"),
        criadoEm = getString(getColumnIndexOrThrow("criado_em")),
        atualizadoEm = getString(getColumnIndexOrThrow("atualizado_em")),
        excluidoEm = getStringOrNull("excluido_em"),
        estado = getString(getColumnIndexOrThrow("estado")),
        aviso = getString(getColumnIndexOrThrow("aviso")),
        categoriaId = getLongOrNull("categoria_id"),
        categoriaNome = getColumnIndex("categoria_nome").takeIf { it >= 0 }?.let {
            if (isNull(it)) null else getString(it)
        },
        confianca = getDoubleOrNull("confianca"),
        categoriaManual = getInt(getColumnIndexOrThrow("categoria_manual")) != 0,
    )

    private fun Cursor.getStringOrNull(col: String): String? {
        val idx = getColumnIndexOrThrow(col)
        return if (isNull(idx)) null else getString(idx)
    }

    private fun Cursor.getLongOrNull(col: String): Long? {
        val idx = getColumnIndexOrThrow(col)
        return if (isNull(idx)) null else getLong(idx)
    }

    private fun Cursor.getDoubleOrNull(col: String): Double? {
        val idx = getColumnIndexOrThrow(col)
        return if (isNull(idx)) null else getDouble(idx)
    }
}
