package br.com.acervo.app

import br.com.acervo.app.data.Seguranca
import br.com.acervo.app.x.ImportadorX
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SegurancaEImportadorTest {

    @Test
    fun senhaHashCompatibilidadePbkdf2() {
        val hash = Seguranca.hashSenha("minha-senha-forte")
        assertTrue(hash.startsWith("pbkdf2_sha256\$200000\$"))
        assertTrue(Seguranca.verificarSenha("minha-senha-forte", hash))
        assertFalse(Seguranca.verificarSenha("outra-senha", hash))
    }

    @Test
    fun normalizarUrlLimpaRastreioEPostDoX() {
        assertEquals(
            "https://x.com/alice/status/123456789",
            Seguranca.normalizarUrl("https://mobile.twitter.com/alice/status/123456789/photo/1?s=20&utm_source=x")
        )
        assertEquals(
            "https://exemplo.com/artigo?id=42",
            Seguranca.normalizarUrl("exemplo.com/artigo?id=42&utm_medium=social&fbclid=abc")
        )
        assertNull(Seguranca.normalizarUrl("nao eh link"))
    }

    @Test
    fun parsearBookmarksDoXExtraiPostsECursor() {
        val json = """
            {
              "data": {
                "bookmark_timeline_v2": {
                  "timeline": {
                    "instructions": [
                      {
                        "entries": [
                          {
                            "content": {
                              "itemContent": {
                                "tweet_results": {
                                  "result": {
                                    "rest_id": "987654321",
                                    "core": {
                                      "user_results": {
                                        "result": {
                                          "legacy": {
                                            "name": "Doug",
                                            "screen_name": "dougdev"
                                          }
                                        }
                                      }
                                    },
                                    "legacy": {
                                      "full_text": "Post salvo de teste",
                                      "created_at": "Tue Dec 01 12:00:00 +0000 2026",
                                      "entities": {
                                        "media": [{"media_url_https": "https://pbs.twimg.com/media/abc.jpg"}]
                                      }
                                    }
                                  }
                                }
                              }
                            }
                          },
                          {
                            "content": {
                              "cursorType": "Bottom",
                              "value": "CURSOR_PAGINA_2"
                            }
                          }
                        ]
                      }
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val (posts, cursor) = ImportadorX.parsearRespostaBookmarks(json)
        assertEquals(1, posts.size)
        assertEquals("https://x.com/dougdev/status/987654321", posts[0].url)
        assertEquals("Doug (@dougdev)", posts[0].autor)
        assertEquals("Post salvo de teste", posts[0].texto)
        assertEquals("https://pbs.twimg.com/media/abc.jpg", posts[0].imagem)
        assertEquals("CURSOR_PAGINA_2", cursor)
    }

    @Test
    fun montarUrlPaginaAtualizaCursorNasVariables() {
        val template = "https://x.com/i/api/graphql/abc/Bookmarks?variables=%7B%22count%22%3A20%7D&features=%7B%7D"
        val proxima = ImportadorX.montarUrlPagina(template, "CUR123")
        assertTrue(proxima.contains("CUR123"))
        assertTrue(proxima.contains("features=%7B%7D"))
    }
}
