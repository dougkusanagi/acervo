package br.com.acervo.app

import androidx.test.platform.app.InstrumentationRegistry
import br.com.acervo.app.data.BancoLocal
import org.junit.Assert.assertTrue
import org.junit.Test

class BuscaSemanticaTest {
    @Test fun buscaEntreIdiomas() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as AcervoApp
        val modelo = app.buscaSemantica
        val q = modelo.vetor("como organizar filtros em painéis")
        fun score(texto: String): Double {
            val v = modelo.vetor(texto)
            return v.indices.sumOf { v[it].toDouble() * q[it] }
        }
        assertTrue(score("Dashboard filter layout best practices") > 0.5)
        assertTrue(score("Carrot cake recipe") < 0.35)
    }

    @Test fun indexaOcrEAtualizaCache() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as AcervoApp
        BancoLocal(app).use { banco ->
            val db = banco.writableDatabase
            db.beginTransaction()
            try {
                val cid = banco.criarConta("teste-minilm@example.org", senhaHash = "teste").id
                val lid = banco.salvarLink(cid, "https://example.org/post", "manual", true, imagem = "https://example.org/foto.jpg").first!!
                fun resultados() = app.buscaSemantica.buscar(
                    banco, banco.listarLinks(cid, limite = -1), "como organizar filtros em painéis"
                ) { true }.map { it.id }
                banco.salvarOcr(cid, lid, "https://example.org/foto.jpg", "Dashboard filter layout best practices")
                assertTrue(lid in resultados())
                assertTrue(lid in resultados())
                banco.salvarOcr(cid, lid, "https://example.org/foto.jpg", "Carrot cake recipe")
                assertTrue(lid !in resultados())
            } finally {
                db.endTransaction()
            }
        }
    }
}
