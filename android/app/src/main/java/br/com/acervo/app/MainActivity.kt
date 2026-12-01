package br.com.acervo.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import br.com.acervo.app.ui.AcervoTheme
import br.com.acervo.app.ui.AcervoViewModel
import br.com.acervo.app.ui.DialogSalvarLink
import br.com.acervo.app.ui.TelaAuth
import br.com.acervo.app.ui.TelaCategorias
import br.com.acervo.app.ui.TelaConexoes
import br.com.acervo.app.ui.TelaGaleria
import br.com.acervo.app.ui.TelaImportarX

class MainActivity : ComponentActivity() {
    private val vm: AcervoViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        processarIntentCompartilhado(intent)

        setContent {
            val estado by vm.estado.collectAsState()
            val snackbarHostState = remember { SnackbarHostState() }
            var abaSelecionada by remember { mutableIntStateOf(0) }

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
                    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
                        Box(modifier = Modifier.padding(padding)) {
                            TelaAuth(
                                estado = estado,
                                onEntrar = vm::entrar,
                                onCriarConta = vm::criarConta,
                                onSalvarNuvem = vm::salvarConfigNuvem,
                            )
                        }
                    }
                } else {
                    Scaffold(
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        bottomBar = {
                            NavigationBar {
                                NavigationBarItem(
                                    selected = abaSelecionada == 0,
                                    onClick = { abaSelecionada = 0 },
                                    icon = { Icon(Icons.Default.Dashboard, contentDescription = null) },
                                    label = { Text("Galeria") },
                                )
                                NavigationBarItem(
                                    selected = abaSelecionada == 1,
                                    onClick = { abaSelecionada = 1 },
                                    icon = { Icon(Icons.Default.Label, contentDescription = null) },
                                    label = { Text("Categorias") },
                                )
                                NavigationBarItem(
                                    selected = abaSelecionada == 2,
                                    onClick = { abaSelecionada = 2 },
                                    icon = { Icon(Icons.Default.CloudDownload, contentDescription = null) },
                                    label = { Text("X.com") },
                                )
                                NavigationBarItem(
                                    selected = abaSelecionada == 3,
                                    onClick = { abaSelecionada = 3 },
                                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                                    label = { Text("Conexões") },
                                )
                            }
                        },
                    ) { padding ->
                        Box(modifier = Modifier.padding(padding)) {
                            when (abaSelecionada) {
                                0 -> TelaGaleria(
                                    estado = estado,
                                    onBuscar = vm::atualizarBusca,
                                    onFiltrarCategoria = vm::filtrarCategoria,
                                    onSalvarLink = { url, titulo, catId ->
                                        vm.salvarLinkManual(url, titulo, catId, origem = "manual")
                                    },
                                    onMudarCategoria = vm::mudarCategoriaLink,
                                    onExcluirLink = vm::excluirLink,
                                    onSincronizar = vm::sincronizarAgora,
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
                                    onDesconectar = vm::desconectarSessaoX,
                                    onImportarAgora = vm::importarItensSalvosX,
                                    onAlterarAuto = vm::alterarSyncAutomaticaX,
                                )
                                3 -> TelaConexoes(
                                    estado = estado,
                                    onSincronizarAgora = vm::sincronizarAgora,
                                    onSalvarNuvem = vm::salvarConfigNuvem,
                                    onAlterarTema = vm::alterarTema,
                                    onSair = vm::sair,
                                )
                            }
                        }
                    }

                    estado.linkCompartilhadoPendente?.let { urlCompartilhada ->
                        DialogSalvarLink(
                            urlInicial = urlCompartilhada,
                            categorias = estado.categorias,
                            onDismiss = vm::limparLinkCompartilhado,
                            onSalvar = { url, titulo, catId ->
                                vm.salvarLinkManual(url, titulo, catId, origem = "compartilhado")
                            },
                        )
                    }
                }
            }
        }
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
