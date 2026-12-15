package br.com.acervo.app

import br.com.acervo.app.data.BuscadorMetadados
import br.com.acervo.app.data.Categoria
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BuscadorMetadadosTest {

    @Test
    fun parseiaTweetSyndication() {
        val json = """
            {
              "text": "Ferramentas locais com SQLite são muito rápidas.",
              "created_at": "2026-11-10T12:00:00.000Z",
              "user": { "name": "Maria Silva", "screen_name": "mariasilva" },
              "mediaDetails": [
                { "media_url_https": "https://pbs.twimg.com/media/abc.jpg" }
              ]
            }
        """.trimIndent()
        val meta = BuscadorMetadados.parsearTweetSyndication(json)
        assertNotNull(meta)
        assertEquals("Maria Silva (@mariasilva)", meta!!.autor)
        assertEquals("Ferramentas locais com SQLite são muito rápidas.", meta.texto)
        assertEquals("https://pbs.twimg.com/media/abc.jpg", meta.imagem)
    }

    @Test
    fun parseiaHtmlOpenGraph() {
        val html = """
            <html>
              <head>
                <title>Fallback</title>
                <meta property="og:title" content="Guia de Tipografia &amp; UI" />
                <meta name="description" content="Boas práticas de design editorial." />
                <meta property="og:image" content="/capa.png" />
              </head>
            </html>
        """.trimIndent()
        val meta = BuscadorMetadados.parsearHtml(html, "https://exemplo.com/artigos/1")
        assertEquals("Guia de Tipografia & UI", meta.titulo)
        assertEquals("Boas práticas de design editorial.", meta.texto)
        assertEquals("https://exemplo.com/capa.png", meta.imagem)
    }

    @Test
    fun sugereCategoriaLocalPorPalavrasChave() {
        val cats = listOf(
            Categoria(id = 1, contaId = "c", uid = "u1", nome = "Programação", descricao = "código, bibliotecas, sqlite, servidores", atualizadoEm = ""),
            Categoria(id = 2, contaId = "c", uid = "u2", nome = "Design", descricao = "tipografia, interface, cores, layout", atualizadoEm = ""),
            Categoria(id = 3, contaId = "c", uid = "u3", nome = "Outros", descricao = "assunto geral", atualizadoEm = ""),
        )
        val cat1 = BuscadorMetadados.sugerirCategoriaLocal("Novo artigo sobre tipografia e layout moderno", cats)
        assertEquals(2L, cat1?.id)

        val cat2 = BuscadorMetadados.sugerirCategoriaLocal("Como otimizar bancos SQLite em servidores Linux", cats)
        assertEquals(1L, cat2?.id)

        val semMatch = BuscadorMetadados.sugerirCategoriaLocal("Receita de bolo de cenoura", cats)
        assertNull(semMatch)
    }

    @Test
    fun sugereCategoriaLocalIgnoraStopwordsETrataPlural() {
        val cats = listOf(
            Categoria(id = 1, contaId = "c", uid = "u1", nome = "Jogos", descricao = "lançamentos e análises com foco em consoles", atualizadoEm = ""),
            Categoria(id = 2, contaId = "c", uid = "u2", nome = "IA", descricao = "inteligência artificial e agentes", atualizadoEm = ""),
        )
        val catPlural = BuscadorMetadados.sugerirCategoriaLocal("Novo jogo retrô para console portátil", cats)
        assertEquals(1L, catPlural?.id)

        val soStopwords = BuscadorMetadados.sugerirCategoriaLocal("Texto sobre isso com foco para mais uso", cats)
        assertNull(soStopwords)
    }

    @Test
    fun sugereCategoriaComNomeCompostoEscritoJunto() {
        val cats = listOf(
            Categoria(id = 1, contaId = "c", uid = "u1", nome = "Pixel-Art", descricao = "sprites e tilesets", atualizadoEm = ""),
            Categoria(id = 2, contaId = "c", uid = "u2", nome = "Design", descricao = "tipografia", atualizadoEm = ""),
        )
        val cat = BuscadorMetadados.sugerirCategoriaLocal("The nexus interior sketch/mockup WIP #pixelart", cats)
        assertEquals(1L, cat?.id)
    }
}
