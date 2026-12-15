package br.com.acervo.app

import br.com.acervo.app.x.ImportadorX
import br.com.acervo.app.x.SinalX
import br.com.acervo.app.x.sinalBotaoX
import br.com.acervo.app.x.sinalX
import org.junit.Assert.*
import org.junit.Test

class CapturaXTest {
    @Test fun distingueSalvamentoDeRemocaoENavegacao() {
        assertEquals(SinalX.TOQUE, sinalX("Salvar post"))
        assertEquals(SinalX.SALVO, sinalX("Publicação adicionada aos Itens salvos"))
        assertEquals(SinalX.SALVO, sinalX("Post added to your Bookmarks."))
        assertEquals(SinalX.REMOVIDO, sinalX("Post removido dos Itens Salvos"))
        listOf("Excluir item salvo", "Itens salvos", "Remove bookmark", "Salvar imagem").forEach {
            assertNull(sinalX(it))
        }
    }

    @Test fun trocaDoBotaoDoAppDoXIndicaSalvamento() {
        assertEquals(SinalX.SALVO, sinalBotaoX("Excluir item salvo"))
        assertEquals(SinalX.REMOVIDO, sinalBotaoX("Salvar post"))
        assertNull(sinalBotaoX("Curtir"))
    }

    @Test fun ultimoSalvoSempreConsultaPrimeiraPagina() {
        val template = "https://x.com/i/api/graphql/id/Bookmarks?variables=%7B%22cursor%22%3A%22antigo%22%7D"
        assertEquals(template.substringBefore('=') + "=%7B%7D", ImportadorX.montarUrlPagina(template, ""))
    }
}
