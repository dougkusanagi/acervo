package br.com.acervo.app.data

data class Conta(
    val id: String,
    val email: String,
    val senhaHash: String,
    val token: String,
    val criadoEm: String,
    val atualizadoEm: String,
)

data class Categoria(
    val id: Long = 0L,
    val contaId: String,
    val uid: String,
    val nome: String,
    val descricao: String = "",
    val atualizadoEm: String,
    val excluidoEm: String? = null,
    val totalLinks: Int = 0,
)

data class LinkItem(
    val id: Long = 0L,
    val contaId: String,
    val url: String,
    val dominio: String,
    val titulo: String = "",
    val texto: String = "",
    val autor: String = "",
    val imagem: String = "",
    val origem: String = "manual",
    val publicadoEm: String? = null,
    val criadoEm: String,
    val atualizadoEm: String,
    val excluidoEm: String? = null,
    val estado: String = "novo",
    val aviso: String = "",
    val categoriaId: Long? = null,
    val categoriaNome: String? = null,
    val confianca: Double? = null,
    val categoriaManual: Boolean = false,
)

data class ResumoDashboard(
    val totalLinks: Int = 0,
    val aRevisar: Int = 0,
    val pendentes: Int = 0,
    val totalCategorias: Int = 0,
    val semCategoria: Int = 0,
)

data class ResultadoSync(
    val sincronizadoEm: String,
    val categoriasEnviadas: Int,
    val categoriasRecebidas: Int,
    val linksEnviados: Int,
    val linksRecebidos: Int,
)

data class ConfigNuvem(
    val accountId: String,
    val databaseId: String,
    val apiToken: String,
) {
    val ativo: Boolean
        get() = accountId.isNotBlank() && databaseId.isNotBlank() && apiToken.isNotBlank()
}

data class SessaoXCapturada(
    val urlTemplate: String,
    val headers: Map<String, String>,
    val capturadoEm: String,
)

enum class TemaApp(val chave: String, val rotulo: String) {
    SISTEMA("system", "Sistema"),
    CLARO("light", "Claro"),
    ESCURO("dark", "Escuro");

    companion object {
        fun deChave(chave: String?): TemaApp =
            entries.firstOrNull { it.chave == chave } ?: SISTEMA
    }
}

val CATEGORIAS_PADRAO: List<Pair<String, String>> = listOf(
    "Inteligência artificial" to "modelos de linguagem, LLMs, agentes, prompts, aprendizado de máquina",
    "Programação" to "código, bibliotecas, frameworks, ferramentas de desenvolvimento, servidores",
    "Design" to "interface, tipografia, UI, UX, inspiração visual",
    "Negócios" to "startups, marketing, vendas, finanças, carreira, economia",
    "Ciência" to "pesquisa científica, saúde, espaço, física, biologia",
    "Humor" to "memes, piadas, situações engraçadas, animais de estimação",
    "Notícias" to "política, governo, acontecimentos do mundo",
    "Outros" to "assunto que não combina com nenhuma outra categoria",
)
