package br.com.acervo.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.com.acervo.app.AcervoApp
import br.com.acervo.app.data.OcrLocal
import br.com.acervo.app.data.BancoLocal
import br.com.acervo.app.data.BuscadorMetadados
import br.com.acervo.app.data.Categoria
import br.com.acervo.app.data.CloudflareD1Client
import br.com.acervo.app.data.ConfigNuvem
import br.com.acervo.app.data.Conta
import br.com.acervo.app.data.ErroD1
import br.com.acervo.app.data.LinkItem
import br.com.acervo.app.data.Preferencias
import br.com.acervo.app.data.ResumoDashboard
import br.com.acervo.app.data.Seguranca
import br.com.acervo.app.data.SessaoXCapturada
import br.com.acervo.app.data.TemaApp
import br.com.acervo.app.x.ImportadorX
import br.com.acervo.app.x.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class EstadoUi(
    val conta: Conta? = null,
    val links: List<LinkItem> = emptyList(),
    val linksParaTriagem: List<LinkItem> = emptyList(),
    val categorias: List<Categoria> = emptyList(),
    val resumo: ResumoDashboard = ResumoDashboard(),
    val busca: String = "",
    val porIdeia: Boolean = false,
    val buscandoIdeias: Boolean = false,
    val progressoOcr: String? = null,
    val filtroCategoriaId: Long? = null,
    val filtroSemCategoria: Boolean = false,
    val filtroRevisar: Boolean = false,
    val tema: TemaApp = TemaApp.SISTEMA,
    val configNuvem: ConfigNuvem = ConfigNuvem("", "", ""),
    val ultimaSync: String = "",
    val carregando: Boolean = false,
    val atualizando: Boolean = false,
    val mensagem: String? = null,
    val erro: String? = null,
    val linkExcluidoRecenteId: Long? = null,
    val linkCompartilhadoPendente: String? = null,
    val sessaoXConectada: Boolean = false,
    val sessaoXCapturadaEm: String = "",
    val syncAutomaticaX: Boolean = true,
    val ultimoResumoX: String = "",
)

class AcervoViewModel(application: Application) : AndroidViewModel(application) {
    private val banco = BancoLocal(application)
    private val modelo get() = getApplication<AcervoApp>().buscaSemantica
    private var tarefaBusca: kotlinx.coroutines.Job? = null
    private var tarefaOcr: kotlinx.coroutines.Job? = null
    private val prefs = Preferencias(application)

    private val _estado = MutableStateFlow(EstadoUi())
    val estado: StateFlow<EstadoUi> = _estado.asStateFlow()

    init {
        carregarInicial()
    }

    private fun carregarInicial() {
        viewModelScope.launch(Dispatchers.IO) {
            val conta = prefs.contaAtivaId?.let { banco.buscarContaPorId(it) }
            val cfg = prefs.lerConfigNuvem()
            val sessaoX = prefs.lerSessaoX()
            _estado.update {
                it.copy(
                    conta = conta,
                    tema = prefs.tema,
                    configNuvem = cfg,
                    ultimaSync = conta?.let { c -> prefs.ultimaSync(c.id) }.orEmpty(),
                    sessaoXConectada = sessaoX != null,
                    sessaoXCapturadaEm = sessaoX?.capturadoEm.orEmpty(),
                    syncAutomaticaX = prefs.syncAutomaticaX,
                    ultimoResumoX = prefs.ultimoResumoX(),
                )
            }
            if (conta != null) {
                recarregarDados(conta.id)
                SyncWorker.agendar(getApplication(), prefs.syncAutomaticaX)
                sincronizarSilencioso()
            }
        }
    }

    fun recarregarAoRetomar() {
        val cid = _estado.value.conta?.id ?: return
        viewModelScope.launch(Dispatchers.IO) {
            recarregarDados(cid)
        }
    }

    fun consumirMensagem() {
        _estado.update { it.copy(mensagem = null, erro = null, linkExcluidoRecenteId = null) }
    }

    fun receberLinkCompartilhado(textoBruto: String) {
        val url = Seguranca.extrairPrimeiraUrl(textoBruto)
        if (url.isNotBlank()) {
            _estado.update { it.copy(linkCompartilhadoPendente = url) }
        }
    }

    fun limparLinkCompartilhado() {
        _estado.update { it.copy(linkCompartilhadoPendente = null) }
    }

    fun alterarTema(tema: TemaApp) {
        prefs.tema = tema
        _estado.update { it.copy(tema = tema) }
    }

    fun alterarSyncAutomaticaX(ativo: Boolean) {
        prefs.syncAutomaticaX = ativo
        SyncWorker.agendar(getApplication(), ativo)
        _estado.update { it.copy(syncAutomaticaX = ativo) }
    }

    fun salvarConfigNuvem(accountId: String, databaseId: String, apiToken: String) {
        val cfg = ConfigNuvem(accountId.trim(), databaseId.trim(), apiToken.trim())
        prefs.salvarConfigNuvem(cfg)
        _estado.update {
            it.copy(configNuvem = cfg, mensagem = "Configuração do Cloudflare D1 salva.")
        }
    }

    fun entrar(email: String, senha: String) {
        val emailNorm = Seguranca.normalizarEmail(email)
        if (emailNorm.isBlank() || senha.isBlank()) {
            _estado.update { it.copy(erro = "Informe e-mail e senha.") }
            return
        }
        viewModelScope.launch {
            _estado.update { it.copy(carregando = true, erro = null) }
            val resultado = withContext(Dispatchers.IO) {
                val local = banco.buscarContaPorEmail(emailNorm)
                if (local != null) {
                    if (Seguranca.verificarSenha(senha, local.senhaHash)) {
                        Result.success(local)
                    } else {
                        Result.failure(IllegalArgumentException("E-mail ou senha incorretos."))
                    }
                } else {
                    val cfg = prefs.lerConfigNuvem()
                    if (!cfg.ativo) {
                        Result.failure(IllegalArgumentException("Conta não encontrada neste aparelho e Cloudflare D1 não configurado."))
                    } else {
                        try {
                            val importada = CloudflareD1Client(cfg).importarContaRemota(emailNorm, senha, banco, prefs)
                            if (importada != null) Result.success(importada)
                            else Result.failure(IllegalArgumentException("E-mail ou senha incorretos."))
                        } catch (e: ErroD1) {
                            Result.failure(e)
                        }
                    }
                }
            }
            resultado.onSuccess { conta ->
                prefs.contaAtivaId = conta.id
                SyncWorker.agendar(getApplication(), prefs.syncAutomaticaX)
                _estado.update {
                    it.copy(
                        conta = conta,
                        carregando = false,
                        ultimaSync = prefs.ultimaSync(conta.id),
                        mensagem = "Bem-vindo de volta!",
                    )
                }
                withContext(Dispatchers.IO) { recarregarDados(conta.id) }
            }.onFailure { err ->
                _estado.update { it.copy(carregando = false, erro = err.message ?: "Não foi possível entrar.") }
            }
        }
    }

    fun criarConta(email: String, senha: String, confirmar: String) {
        val emailNorm = Seguranca.normalizarEmail(email)
        val erroValidacao = when {
            !emailNorm.contains("@") || !emailNorm.contains(".") -> "Informe um endereço de e-mail válido."
            senha.length < 8 -> "A senha precisa ter pelo menos 8 caracteres."
            senha != confirmar -> "As duas senhas não conferem."
            else -> null
        }
        if (erroValidacao != null) {
            _estado.update { it.copy(erro = erroValidacao) }
            return
        }
        viewModelScope.launch {
            _estado.update { it.copy(carregando = true, erro = null) }
            val res = withContext(Dispatchers.IO) {
                if (banco.buscarContaPorEmail(emailNorm) != null) {
                    return@withContext Result.failure<Conta>(IllegalArgumentException("Já existe uma conta com este e-mail."))
                }
                val cfg = prefs.lerConfigNuvem()
                if (cfg.ativo) {
                    try {
                        if (CloudflareD1Client(cfg).buscarContaPorEmail(emailNorm) != null) {
                            return@withContext Result.failure<Conta>(
                                IllegalArgumentException("Já existe uma conta com este e-mail na nuvem. Use Entrar para sincronizar.")
                            )
                        }
                    } catch (_: ErroD1) {
                    }
                }
                val nova = banco.criarConta(emailNorm, senha)
                if (cfg.ativo) {
                    try {
                        CloudflareD1Client(cfg).sincronizarConta(nova.id, banco, prefs)
                    } catch (_: ErroD1) {
                    }
                }
                Result.success(nova)
            }
            res.onSuccess { conta ->
                prefs.contaAtivaId = conta.id
                SyncWorker.agendar(getApplication(), prefs.syncAutomaticaX)
                _estado.update {
                    it.copy(
                        conta = conta,
                        carregando = false,
                        ultimaSync = prefs.ultimaSync(conta.id),
                        mensagem = "Conta criada com sucesso.",
                    )
                }
                withContext(Dispatchers.IO) { recarregarDados(conta.id) }
            }.onFailure { err ->
                _estado.update { it.copy(carregando = false, erro = err.message ?: "Erro ao criar conta.") }
            }
        }
    }

    fun sair() {
        tarefaBusca?.cancel()
        tarefaOcr?.cancel()
        prefs.contaAtivaId = null
        SyncWorker.agendar(getApplication(), false)
        _estado.update {
            it.copy(
                conta = null,
                busca = "", porIdeia = false, buscandoIdeias = false, progressoOcr = null,
                links = emptyList(),
                linksParaTriagem = emptyList(),
                categorias = emptyList(),
                resumo = ResumoDashboard(),
            )
        }
    }

    fun lerImagens() {
        val cid = _estado.value.conta?.id ?: return
        if (tarefaOcr?.isActive == true) return
        tarefaOcr = viewModelScope.launch(Dispatchers.IO) {
            try {
                val links = banco.listarLinks(cid, limite = -1).filter { it.imagem.isNotBlank() && banco.lerOcr(it).isBlank() }
                var lidos = 0
                for ((i, link) in links.withIndex()) {
                    if (_estado.value.conta?.id != cid) return@launch
                    _estado.update { it.copy(progressoOcr = "Lendo imagem ${i + 1} de ${links.size}") }
                    val texto = OcrLocal.extrairTextoImagem(link.imagem)
                    if (texto.isNotBlank()) {
                        banco.salvarOcr(cid, link.id, link.imagem, texto)
                        lidos++
                    }
                }
                _estado.update { it.copy(mensagem = "Texto encontrado em $lidos de ${links.size} imagens.") }
                recarregarDados(cid)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _estado.update { if (it.conta?.id == cid) it.copy(erro = "Não foi possível concluir a leitura das imagens.") else it }
            } finally {
                _estado.update { if (it.conta?.id == cid) it.copy(progressoOcr = null) else it }
            }
        }
    }

    fun alternarIdeias() {
        _estado.update { it.copy(porIdeia = !it.porIdeia) }
        atualizarBusca(_estado.value.busca)
    }

    fun atualizarBusca(texto: String) {
        tarefaBusca?.cancel()
        _estado.update { it.copy(busca = texto, buscandoIdeias = it.porIdeia && texto.isNotBlank()) }
        val cid = _estado.value.conta?.id ?: return
        tarefaBusca = viewModelScope.launch(Dispatchers.IO) {
            if (_estado.value.buscandoIdeias) kotlinx.coroutines.delay(350)
            recarregarDados(cid)
        }
    }

    fun filtrarCategoria(categoriaId: Long?, semCategoria: Boolean = false, revisar: Boolean = false) {
        _estado.update {
            it.copy(
                filtroCategoriaId = categoriaId,
                filtroSemCategoria = semCategoria,
                filtroRevisar = revisar,
            )
        }
        val cid = _estado.value.conta?.id ?: return
        viewModelScope.launch(Dispatchers.IO) { recarregarDados(cid) }
    }

    fun salvarLinkManual(url: String, titulo: String = "", categoriaId: Long? = null, origem: String = "manual") {
        val cid = _estado.value.conta?.id ?: return
        viewModelScope.launch {
            val (savedId, resultado) = withContext(Dispatchers.IO) {
                banco.salvarLink(
                    contaId = cid,
                    urlBruta = url,
                    origem = origem,
                    restaurar = true,
                    titulo = titulo,
                    categoriaId = categoriaId,
                ).also { recarregarDados(cid) }
            }
            val msg = when (resultado) {
                "criado" -> "Link salvo no Acervo."
                "restaurado" -> "Link restaurado para a galeria."
                "existente" -> "Este link já está salvo."
                else -> null
            }
            val err = if (resultado == "invalido") "Isso não parece um link válido." else null
            _estado.update { it.copy(mensagem = msg, erro = err, linkCompartilhadoPendente = null) }

            if (savedId != null && (resultado == "criado" || resultado == "restaurado")) {
                launch(Dispatchers.IO) {
                    val meta = BuscadorMetadados.buscar(url)
                    if (meta != null) {
                        banco.atualizarMetadadosLink(cid, savedId, meta)
                        recarregarDados(cid)
                    }
                    sincronizarSilenciosoInterno(cid)
                }
            }
        }
    }

    fun salvarPostDaWebView(url: String, autor: String, texto: String, imagem: String) {
        val cid = _estado.value.conta?.id ?: return
        viewModelScope.launch {
            val (_, resultado) = withContext(Dispatchers.IO) {
                banco.salvarLink(
                    contaId = cid,
                    urlBruta = url,
                    origem = "x_salvos",
                    restaurar = true,
                    titulo = autor,
                    texto = texto,
                    autor = autor,
                    imagem = imagem,
                ).also { recarregarDados(cid) }
            }
            val msg = when (resultado) {
                "criado", "restaurado" -> "Post salvo no Acervo."
                "existente" -> "Este post já está no Acervo."
                else -> null
            }
            if (msg != null) {
                _estado.update { it.copy(mensagem = msg) }
            }
            if (resultado == "criado" || resultado == "restaurado") {
                sincronizarSilencioso()
            }
        }
    }

    fun mudarCategoriaLink(linkId: Long, categoriaId: Long?) {
        val cid = _estado.value.conta?.id ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                banco.mudarCategoriaLink(cid, linkId, categoriaId)
                recarregarDados(cid)
            }
            val nomeCat = _estado.value.categorias.firstOrNull { it.id == categoriaId }?.nome
            _estado.update {
                it.copy(mensagem = if (nomeCat != null) "Movido para $nomeCat." else "Categoria removida.")
            }
            sincronizarSilencioso()
        }
    }

    fun excluirLink(linkId: Long) {
        val cid = _estado.value.conta?.id ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                banco.excluirLink(cid, linkId)
                recarregarDados(cid)
            }
            _estado.update { it.copy(mensagem = "Link removido.", linkExcluidoRecenteId = linkId) }
            sincronizarSilencioso()
        }
    }

    fun restaurarLink(linkId: Long) {
        val cid = _estado.value.conta?.id ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                banco.restaurarLink(cid, linkId)
                recarregarDados(cid)
            }
            _estado.update { it.copy(mensagem = "Link restaurado.", linkExcluidoRecenteId = null) }
            sincronizarSilencioso()
        }
    }

    fun criarCategoria(nome: String, descricao: String) {
        val cid = _estado.value.conta?.id ?: return
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                banco.criarCategoria(cid, nome, descricao).also { if (it.isSuccess) recarregarDados(cid) }
            }
            res.onSuccess {
                _estado.update { it.copy(mensagem = "Categoria criada.") }
                sincronizarSilencioso()
            }.onFailure { err ->
                _estado.update { it.copy(erro = err.message) }
            }
        }
    }

    fun editarCategoria(catId: Long, nome: String, descricao: String) {
        val cid = _estado.value.conta?.id ?: return
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                banco.editarCategoria(cid, catId, nome, descricao).also { if (it.isSuccess) recarregarDados(cid) }
            }
            res.onSuccess {
                _estado.update { it.copy(mensagem = "Categoria atualizada.") }
                sincronizarSilencioso()
            }.onFailure { err ->
                _estado.update { it.copy(erro = err.message) }
            }
        }
    }

    fun excluirCategoria(catId: Long) {
        val cid = _estado.value.conta?.id ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                banco.excluirCategoria(cid, catId)
                recarregarDados(cid)
            }
            _estado.update { it.copy(mensagem = "Categoria removida.") }
            sincronizarSilencioso()
        }
    }

    /**
     * Atualização unificada (Pull-to-Refresh ou botão Sincronizar na Galeria):
     * 1) Se o X estiver conectado, importa novos itens salvos;
     * 2) Se o Cloudflare D1 estiver configurado, sincroniza bidirecionalmente.
     */
    fun atualizarTudo() {
        val cid = _estado.value.conta?.id ?: return
        viewModelScope.launch {
            _estado.update { it.copy(atualizando = true, carregando = true, erro = null) }
            val partes = mutableListOf<String>()
            var erroEncontrado: String? = null

            withContext(Dispatchers.IO) {
                if (prefs.lerSessaoX() != null) {
                    val resX = ImportadorX.importar(cid, banco, prefs, maxPaginas = 3)
                    if (resX.erro != null) {
                        erroEncontrado = resX.erro
                    } else if (resX.criados > 0) {
                        partes.add("${resX.criados} novos do X")
                    }
                }

                val cfg = prefs.lerConfigNuvem()
                if (cfg.ativo) {
                    try {
                        val r = CloudflareD1Client(cfg).sincronizarConta(cid, banco, prefs)
                        if (r.linksEnviados > 0 || r.linksRecebidos > 0) {
                            partes.add("${r.linksEnviados} enviados, ${r.linksRecebidos} recebidos")
                        }
                    } catch (e: ErroD1) {
                        erroEncontrado = e.message ?: "Falha ao sincronizar com D1."
                    }
                } else if (prefs.lerSessaoX() == null) {
                    erroEncontrado = "Configure o Cloudflare D1 ou conecte sua sessão do X."
                }
                recarregarDados(cid)
            }

            _estado.update {
                it.copy(
                    atualizando = false,
                    carregando = false,
                    ultimaSync = prefs.ultimaSync(cid),
                    ultimoResumoX = prefs.ultimoResumoX(),
                    erro = erroEncontrado,
                    mensagem = if (erroEncontrado == null) {
                        if (partes.isEmpty()) "Tudo atualizado." else "Atualizado: ${partes.joinToString(" · ")}."
                    } else null,
                )
            }
        }
    }

    fun sincronizarAgora() {
        val cid = _estado.value.conta?.id ?: return
        val cfg = prefs.lerConfigNuvem()
        if (!cfg.ativo) {
            _estado.update { it.copy(erro = "Configure Account ID, Database ID e API Token do Cloudflare D1.") }
            return
        }
        viewModelScope.launch {
            _estado.update { it.copy(carregando = true, erro = null) }
            val res = withContext(Dispatchers.IO) {
                try {
                    val r = CloudflareD1Client(cfg).sincronizarConta(cid, banco, prefs)
                    recarregarDados(cid)
                    Result.success(r)
                } catch (e: ErroD1) {
                    Result.failure(e)
                }
            }
            res.onSuccess { r ->
                _estado.update {
                    it.copy(
                        carregando = false,
                        ultimaSync = r.sincronizadoEm,
                        mensagem = "Sincronizado: ${r.linksEnviados} enviados, ${r.linksRecebidos} recebidos.",
                    )
                }
            }.onFailure { err ->
                _estado.update { it.copy(carregando = false, erro = err.message ?: "Falha ao sincronizar.") }
            }
        }
    }

    private fun sincronizarSilencioso() {
        val cid = _estado.value.conta?.id ?: return
        viewModelScope.launch(Dispatchers.IO) {
            sincronizarSilenciosoInterno(cid)
        }
    }

    private fun sincronizarSilenciosoInterno(cid: String) {
        val cfg = prefs.lerConfigNuvem()
        if (!cfg.ativo) return
        try {
            val r = CloudflareD1Client(cfg).sincronizarConta(cid, banco, prefs)
            recarregarDados(cid)
            _estado.update { it.copy(ultimaSync = r.sincronizadoEm) }
        } catch (_: Exception) {
        }
    }

    fun registrarSessaoX(urlTemplate: String, headers: Map<String, String>, importarAutomaticamente: Boolean = true) {
        val sessao = SessaoXCapturada(urlTemplate, headers, Seguranca.agoraIso())
        prefs.salvarSessaoX(sessao)
        _estado.update {
            it.copy(
                sessaoXConectada = true,
                sessaoXCapturadaEm = sessao.capturadoEm,
                mensagem = if (importarAutomaticamente) "Sessão conectada! Importando seus itens salvos…"
                else "Sessão do X conectada!",
            )
        }
        if (importarAutomaticamente) {
            importarItensSalvosX()
        }
    }

    fun desconectarSessaoX() {
        prefs.limparSessaoX()
        _estado.update {
            it.copy(
                sessaoXConectada = false,
                sessaoXCapturadaEm = "",
                mensagem = "Sessão do X desconectada.",
            )
        }
    }

    fun importarItensSalvosX() {
        val cid = _estado.value.conta?.id ?: return
        viewModelScope.launch {
            _estado.update { it.copy(carregando = true, erro = null) }
            val res = withContext(Dispatchers.IO) {
                ImportadorX.importar(cid, banco, prefs, maxPaginas = 5).also { recarregarDados(cid) }
            }
            _estado.update {
                it.copy(
                    carregando = false,
                    ultimoResumoX = prefs.ultimoResumoX(),
                    erro = res.erro,
                    mensagem = if (res.erro == null) {
                        "Importação do X concluída: ${res.criados} novos, ${res.existentes} já salvos."
                    } else null,
                )
            }
            if (res.criados > 0) sincronizarSilencioso()
        }
    }

    private fun recarregarDados(contaId: String) {
        val st = _estado.value
        fun mesmaBusca(atual: EstadoUi) = atual.conta?.id == contaId && atual.busca == st.busca &&
            atual.porIdeia == st.porIdeia && atual.filtroCategoriaId == st.filtroCategoriaId &&
            atual.filtroSemCategoria == st.filtroSemCategoria && atual.filtroRevisar == st.filtroRevisar
        if (!mesmaBusca(st)) return
        fun listar(ideias: Boolean) = banco.listarLinks(
            contaId, if (ideias) "" else st.busca, st.filtroCategoriaId,
            st.filtroSemCategoria, st.filtroRevisar, limite = if (ideias) -1 else 200,
        )
        var falha = false
        val links = if (st.porIdeia && st.busca.isNotBlank()) {
            try {
                modelo.buscar(banco, listar(true), st.busca) { mesmaBusca(_estado.value) }
            } catch (e: Exception) {
                android.util.Log.e("Acervo", "Busca local indisponível", e)
                falha = true
                listar(false)
            }
        } else listar(false)
        val revisar = banco.listarLinks(contaId = contaId, apenasRevisar = true, limite = 50)
        val semCat = banco.listarLinks(contaId = contaId, semCategoria = true, limite = 50)
        val vistos = HashSet<Long>()
        val triagem = (revisar + semCat).filter { vistos.add(it.id) }
        val cats = banco.listarCategorias(contaId)
        val resumo = banco.resumoDashboard(contaId)
        _estado.update {
            if (!mesmaBusca(it)) return@update it
            it.copy(
                buscandoIdeias = false,
                mensagem = if (falha) "Busca inteligente indisponível. Mostrando resultados por palavras." else it.mensagem,
                links = links,
                linksParaTriagem = triagem,
                categorias = cats,
                resumo = resumo,
            )
        }
    }
}
