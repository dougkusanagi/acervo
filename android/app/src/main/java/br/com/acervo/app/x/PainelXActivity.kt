package br.com.acervo.app.x

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.database.sqlite.transaction
import br.com.acervo.app.data.*
import br.com.acervo.app.ui.AcervoTheme
import kotlinx.coroutines.*

class PainelXActivity : ComponentActivity() {
    private val banco by lazy { BancoLocal(applicationContext) }
    private val prefs by lazy { Preferencias(applicationContext) }

    override fun onResume() {
        super.onResume()
        diagnosticoX("Painel em primeiro plano")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val conta = prefs.contaAtivaId ?: return finish()
        val direto = intent.getStringExtra("url")?.let {
            PostX(it.substringAfterLast('/'), it, intent.getStringExtra("autor").orEmpty(),
                intent.getStringExtra("texto").orEmpty(), intent.getStringExtra("imagem").orEmpty(), null)
        }
        setContent {
            AcervoTheme(tema = prefs.tema, translucentWindow = true) {
                Painel(conta, direto)
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Painel(conta: String, direto: PostX?) {
        var tentativa by remember { mutableIntStateOf(0) }
        var post by remember { mutableStateOf<PostX?>(null) }
        var categorias by remember { mutableStateOf<List<Categoria>>(emptyList()) }
        var existente by remember { mutableStateOf(false) }
        var categoria by remember { mutableStateOf<Long?>(null) }
        var ordem by remember { mutableStateOf<List<Long>>(emptyList()) }
        var erro by remember { mutableStateOf<String?>(null) }
        var gravando by remember { mutableStateOf(false) }
        var pausado by remember { mutableStateOf(false) }
        var segundos by remember { mutableIntStateOf(8) }
        val scope = rememberCoroutineScope()

        LaunchedEffect(tentativa) {
            erro = null
            post = null
            try {
                withContext(Dispatchers.IO) {
                    val item = direto ?: ImportadorX.ultimoSalvo(prefs) ?: error("Sem post")
                    val cats = banco.listarCategorias(conta)
                    val atual = banco.buscarLinkPorUrl(conta, item.url)
                    val sugestao = if (atual?.categoriaId == null) BuscadorMetadados.sugerirCategoriaLocal(
                        listOf(item.autor, item.texto, item.url).joinToString(" "), cats
                    )?.id else null
                    Triple(item, cats, atual to sugestao)
                }.let { (item, cats, dados) ->
                    categorias = cats
                    existente = dados.first != null
                    categoria = dados.first?.categoriaId ?: dados.second
                    post = item
                    diagnosticoX("Post carregado")
                    if (dados.first?.categoriaId == null) {
                        val (rank, confiavel) = withContext(Dispatchers.IO) {
                            runCatching {
                                (application as br.com.acervo.app.AcervoApp).buscaSemantica.ranquearCategorias(
                                    banco, conta, listOf(item.autor, item.texto).joinToString("\n"), cats
                                )
                            }.getOrDefault(emptyList<Long>() to null)
                        }
                        ordem = rank
                        if (categoria == null && !pausado && confiavel != null) categoria = confiavel
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                diagnosticoX("Falha ao consultar o post")
                erro = "Não foi possível ler o último post salvo. Confira a conexão e a sessão do X no Acervo."
            }
        }

        fun salvar() {
            val item = post ?: return
            if (gravando) return
            gravando = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        check(conta == prefs.contaAtivaId)
                        banco.writableDatabase.transaction {
                            check(categoria == null || banco.listarCategorias(conta).any { it.id == categoria })
                            val (id, resultado) = banco.salvarLink(conta, item.url, "x_salvos", true,
                                item.autor, item.texto, item.autor, item.imagem, item.publicadoEm)
                            checkNotNull(id)
                            if (pausado || direto == null || existente || (resultado == "criado" && categoria != null)) {
                                banco.mudarCategoriaLink(conta, id, categoria)
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    gravando = false
                    erro = "Não foi possível salvar. Atualize as categorias e tente de novo."
                    return@launch
                }
                val cfg = prefs.lerConfigNuvem()
                if (cfg.ativo) {
                    CoroutineScope(Dispatchers.IO).launch {
                        runCatching { CloudflareD1Client(cfg).sincronizarConta(conta, banco, prefs) }
                    }
                }
                finish()
            }
        }

        val automatico = direto != null && post != null && !existente && !pausado && erro == null
        LaunchedEffect(automatico) {
            if (automatico) {
                while (segundos > 0) { delay(1000); segundos-- }
                salvar()
            }
        }
        var aberto by remember { mutableStateOf(false) }
        var expandido by remember(post) { mutableStateOf(false) }
        BackHandler(enabled = gravando) {}
        Spacer(Modifier.fillMaxSize().pointerInput(gravando) {
            detectTapGestures { if (!gravando) finish() }
        })
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp), contentAlignment = Alignment.BottomCenter) {
            Surface(shape = MaterialTheme.shapes.large, tonalElevation = 4.dp, shadowElevation = 8.dp) {
                Column(Modifier.widthIn(max = 400.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)) {
                    val item = post
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (existente) "Atualizar categoria" else "Salvar no Acervo",
                            Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        if (direto == null && item != null) {
                            IconButton(onClick = { tentativa++ }, enabled = !gravando) {
                                Icon(Icons.Default.Refresh, contentDescription = "Atualizar post")
                            }
                        }
                    }
                    if (erro != null) Text(erro!!, color = MaterialTheme.colorScheme.error)
                    else if (item == null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
                    else {
                        if (direto == null) {
                            Text(listOf(item.autor, item.texto.ifBlank { item.url }).filter { it.isNotBlank() }.joinToString(" · "),
                                Modifier.clickable(onClickLabel = if (expandido) "Recolher post" else "Ver post completo") {
                                    expandido = !expandido
                                }, maxLines = if (expandido) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (automatico) Text("Salva em $segundos s. Abra a lista para pausar.", style = MaterialTheme.typography.bodySmall)
                        ExposedDropdownMenuBox(expanded = aberto, onExpandedChange = {
                            pausado = true
                            aberto = it
                        }) {
                            OutlinedTextField(
                                value = categorias.find { it.id == categoria }?.nome ?: "Sem categoria",
                                onValueChange = {}, readOnly = true, enabled = !gravando,
                                label = { Text("Categoria") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(aberto) },
                                modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = !gravando)
                            )
                            ExposedDropdownMenu(modifier = Modifier.heightIn(max = 280.dp), expanded = aberto, onDismissRequest = { aberto = false }) {
                                val provaveis = ordem.take(3).mapNotNull { id -> categorias.find { it.id == id } }
                                (provaveis + listOf(null) + (categorias - provaveis.toSet())).forEach { cat ->
                                    DropdownMenuItem(text = { Text(cat?.nome ?: "Sem categoria") },
                                        onClick = { categoria = cat?.id; aberto = false })
                                }
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(enabled = !gravando, onClick = { finish() }) { Text("Cancelar") }
                        if (erro != null) TextButton(onClick = { tentativa++ }) { Text("Tentar de novo") }
                        else Button(enabled = item != null && !gravando, onClick = { pausado = true; salvar() }) {
                            Text(if (gravando) "Salvando…" else "Salvar")
                        }
                    }
                }
            }
        }
    }
}
