package br.com.acervo.app

import br.com.acervo.app.data.ErroNuvem
import br.com.acervo.app.data.NuvemClient
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class NuvemClientTest {
    private val recebidos = mutableListOf<String>()
    private var entrada = 200 to """{"sessao":"s1","conta":{"id":"c1","email":"a@b.com"}}"""
    private val http = OkHttpClient.Builder().addInterceptor { cadeia ->
        val pedido = cadeia.request()
        recebidos += Buffer().also { pedido.body?.writeTo(it) }.readUtf8()
        val (codigo, corpo) = if (pedido.url.encodedPath == "/v1/sal") 200 to """{"sal":"${"ab".repeat(16)}","iteracoes":1000}""" else entrada
        if (codigo == 0) throw IOException("sem internet")
        Response.Builder().request(pedido).protocol(Protocol.HTTP_1_1).code(codigo).message("teste")
            .body(corpo.toResponseBody()).build()
    }.build()
    private val cliente = NuvemClient(url = "https://nuvem.teste", http = http)

    @Test
    fun enviaSoOResultadoDaSenha() {
        assertEquals("c1", cliente.entrar("a@b.com", "senha-forte-ç", "teste")!!.contaId)
        assertFalse(recebidos.any { "senha-forte" in it })
        // Mesmo valor calculado pelo servidor em Python (hashlib.pbkdf2_hmac).
        assertEquals("18dc68a7bb2c600eef361d04ec222731c7f0777b6a8b2ca288b21fa2917f5072", JSONObject(recebidos.last()).getString("derivada"))
    }

    @Test
    fun separaSenhaErradaDeFalhas() {
        entrada = 401 to """{"erro":"E-mail ou senha incorretos.","codigo":"credenciais"}"""
        assertNull(cliente.entrar("a@b.com", "x", "teste"))
        entrada = 429 to """{"erro":"Aguarde.","codigo":"espera"}"""
        assertEquals("Aguarde.", assertThrows(ErroNuvem::class.java) { cliente.entrar("a@b.com", "x", "teste") }.message)
        entrada = 502 to "<html>"
        assertThrows(ErroNuvem::class.java) { cliente.entrar("a@b.com", "x", "teste") }
        entrada = 0 to ""
        assertEquals("rede", assertThrows(ErroNuvem::class.java) { cliente.entrar("a@b.com", "x", "teste") }.codigo)
    }
}
