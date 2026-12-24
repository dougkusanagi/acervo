package br.com.acervo.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import br.com.acervo.app.data.TemaApp
import br.com.acervo.app.ui.AcervoTheme
import br.com.acervo.app.ui.AcervoViewModel
import br.com.acervo.app.ui.DrawerAdicionarLink
import br.com.acervo.app.ui.TelaAuth
import br.com.acervo.app.ui.TelaCategorias
import br.com.acervo.app.ui.TelaConexoes
import br.com.acervo.app.ui.TelaGaleria
import br.com.acervo.app.ui.TelaImportarX

class MainActivity : ComponentActivity() {
    private val vm: AcervoViewModel by viewModels()

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        processarIntentCompartilhado(intent)

        setContent {
            val estado by vm.estado.collectAsState()
            val snackbarHostState = remember { SnackbarHostState() }
            // 0 = Galeria, 1 = Categorias (via drawer), 2 = X.com, 3 = Conexões (via drawer)
            var abaSelecionada by remember { mutableIntStateOf(0) }
            var telaCheiaWebView by remember { mutableStateOf(false) }
            var buscaAberta by remember { mutableStateOf(false) }
            var drawerAdicionarAberto by remember { mutableStateOf(false) }
            var drawerMenuAberto by remember { mutableStateOf(false) }

            LaunchedEffect(estado.mensagem, estado.erro, estado.linkExcluidoRecenteId) {
                val texto = estado.erro ?: estado.mensagem ?: return@LaunchedEffect
                val excluidoId = estado.linkExcluidoRecenteId
                val resultado = snackbarHostState.showSnackbar(
                    message = texto,
                    actionLabel = if (excluidoId != null) "Desfazer" else null,
                    duration = SnackbarDuration.Short,
                )
                if (resultado == SnackbarResult.ActionPerformed && excluidoId != null) {
                    vm.restaurarLink(excluidoId)
                } else {
                    vm.consumirMensagem()
                }
            }

            AcervoTheme(tema = estado.tema) {
                if (estado.conta == null) {
                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.background,
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                    ) { padding ->
                        Box(modifier = Modifier.padding(padding)) {
                            TelaAuth(
                                estado = estado,
                                onEntrar = vm::entrar,
                                onCriarConta = vm::criarConta,
                            )
                        }
                    }
                } else {
                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.background,
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        bottomBar = {
                            if (!telaCheiaWebView) {
                                BarraInferiorCompacta(
                                    abaSelecionada = abaSelecionada,
                                    buscaAberta = buscaAberta,
                                    onGaleria = {
                                        abaSelecionada = 0
                                        buscaAberta = false
                                    },
                                    onBuscar = {
                                        if (abaSelecionada == 0 && buscaAberta) {
                                            buscaAberta = false
                                            vm.atualizarBusca("")
                                        } else {
                                            abaSelecionada = 0
                                            buscaAberta = true
                                        }
                                    },
                                    onAdicionar = { drawerAdicionarAberto = true },
                                    onX = {
                                        abaSelecionada = 2
                                        buscaAberta = false
                                    },
                                    onMenu = { drawerMenuAberto = true },
                                )
                            }
                        },
                    ) { padding ->
                        Box(modifier = Modifier.padding(padding)) {
                            when (abaSelecionada) {
                                0 -> TelaGaleria(
                                    estado = estado,
                                    buscaAberta = buscaAberta,
                                    onFecharBusca = { buscaAberta = false },
                                    onBuscar = vm::atualizarBusca,
                                    onAlternarIdeias = vm::alternarIdeias,
                                    onFiltrarCategoria = vm::filtrarCategoria,
                                    onMudarCategoria = vm::mudarCategoriaLink,
                                    onExcluirLink = vm::excluirLink,
                                    onAtualizarTudo = vm::atualizarTudo,
                                )
                                1 -> TelaCategorias(
                                    estado = estado,
                                    onCriar = vm::criarCategoria,
                                    onEditar = vm::editarCategoria,
                                    onExcluir = vm::excluirCategoria,
                                )
                                2 -> TelaImportarX(
                                    estado = estado,
                                    onSessaoCapturada = vm::registrarSessaoX,
                                    onSalvarPostFeed = { url, autor, texto, imagem ->
                                        startActivity(Intent(this@MainActivity, br.com.acervo.app.x.PainelXActivity::class.java)
                                            .putExtra("url", url).putExtra("autor", autor.take(200))
                                            .putExtra("texto", texto.take(8000)).putExtra("imagem", imagem.take(2000)))
                                    },
                                    onDesconectar = vm::desconectarSessaoX,
                                    onImportarAgora = vm::importarItensSalvosX,
                                    onAlterarAuto = vm::alterarSyncAutomaticaX,
                                    onModoTelaCheia = { telaCheiaWebView = it },
                                )
                                3 -> TelaConexoes(
                                    estado = estado,
                                    onSincronizarAgora = vm::sincronizarAgora,
                                    onLerImagens = vm::lerImagens,
                                    onConectarNuvem = vm::conectarNuvem,
                                    onDesconectarNuvem = vm::desconectarNuvem,
                                    onAlterarTema = vm::alterarTema,
                                    onSair = vm::sair,
                                )
                            }
                        }
                    }

                    if (drawerAdicionarAberto) {
                        DrawerAdicionarLink(
                            urlInicial = "",
                            categorias = estado.categorias,
                            onDismiss = { drawerAdicionarAberto = false },
                            onSalvar = { url, titulo, catId ->
                                vm.salvarLinkManual(url, titulo, catId, origem = "manual")
                                drawerAdicionarAberto = false
                            },
                        )
                    }

                    estado.linkCompartilhadoPendente?.let { urlCompartilhada ->
                        DrawerAdicionarLink(
                            urlInicial = urlCompartilhada,
                            categorias = estado.categorias,
                            onDismiss = vm::limparLinkCompartilhado,
                            onSalvar = { url, titulo, catId ->
                                vm.salvarLinkManual(url, titulo, catId, origem = "compartilhado")
                            },
                        )
                    }

                    if (drawerMenuAberto) {
                        ModalBottomSheet(
                            onDismissRequest = { drawerMenuAberto = false },
                            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                            containerColor = MaterialTheme.colorScheme.surface,
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("Menu", style = MaterialTheme.typography.titleLarge)
                                Spacer(Modifier.height(4.dp))
                                ItemMenuDrawer(
                                    rotulo = "Categorias (${estado.categorias.size})",
                                    selecionado = abaSelecionada == 1,
                                    icone = { Icon(Icons.AutoMirrored.Filled.Label, contentDescription = null) },
                                    onClick = {
                                        abaSelecionada = 1
                                        drawerMenuAberto = false
                                    },
                                )
                                ItemMenuDrawer(
                                    rotulo = "Conexões e conta",
                                    selecionado = abaSelecionada == 3,
                                    icone = { Icon(Icons.Default.Settings, contentDescription = null) },
                                    onClick = {
                                        abaSelecionada = 3
                                        drawerMenuAberto = false
                                    },
                                )
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 8.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                )
                                Text(
                                    "Tema",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TemaApp.entries.forEach { opcao ->
                                        FilterChip(
                                            selected = estado.tema == opcao,
                                            onClick = { vm.alterarTema(opcao) },
                                            label = { Text(opcao.rotulo) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.recarregarAoRetomar()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        processarIntentCompartilhado(intent)
    }

    private fun processarIntentCompartilhado(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val texto = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            if (texto.isNotBlank()) {
                vm.receberLinkCompartilhado(texto)
            }
        }
    }
}

@Composable
private fun BarraInferiorCompacta(
    abaSelecionada: Int,
    buscaAberta: Boolean,
    onGaleria: () -> Unit,
    onBuscar: () -> Unit,
    onAdicionar: () -> Unit,
    onX: () -> Unit,
    onMenu: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onGaleria) {
                    Icon(
                        Icons.Default.Home,
                        contentDescription = "Galeria",
                        tint = if (abaSelecionada == 0 && !buscaAberta) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(25.dp),
                    )
                }
                IconButton(onClick = onBuscar) {
                    val buscaAtiva = abaSelecionada == 0 && buscaAberta
                    Icon(
                        if (buscaAtiva) Icons.Default.Close else Icons.Default.Search,
                        contentDescription = if (buscaAtiva) "Fechar busca" else "Buscar",
                        tint = if (buscaAtiva) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(25.dp),
                    )
                }
                Surface(
                    onClick = onAdicionar,
                    shape = RoundedCornerShape(11.dp),
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(width = 44.dp, height = 34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = "Adicionar link",
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                IconButton(onClick = onX) {
                    Icon(
                        Icons.Default.BookmarkBorder,
                        contentDescription = "X.com",
                        tint = if (abaSelecionada == 2) MaterialTheme.colorScheme.onSurface
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(24.dp),
                    )
                }
                IconButton(onClick = onMenu) {
                    Icon(
                        Icons.Default.Menu,
                        contentDescription = "Menu",
                        tint = if (abaSelecionada == 1 || abaSelecionada == 3) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(25.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ItemMenuDrawer(
    rotulo: String,
    selecionado: Boolean,
    icone: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selecionado) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icone()
            Spacer(Modifier.width(12.dp))
            Text(
                text = rotulo,
                style = MaterialTheme.typography.titleSmall,
                color = if (selecionado) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
