package br.com.acervo.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.com.acervo.app.data.Categoria
import br.com.acervo.app.data.LinkItem
import coil.compose.AsyncImage

@Composable
fun TelaGaleria(
    estado: EstadoUi,
    onBuscar: (String) -> Unit,
    onFiltrarCategoria: (Long?, Boolean, Boolean) -> Unit,
    onSalvarLink: (String, String, Long?) -> Unit,
    onMudarCategoria: (Long, Long?) -> Unit,
    onExcluirLink: (Long) -> Unit,
    onSincronizar: () -> Unit,
) {
    val context = LocalContext.current
    var abrirNovoLink by remember { mutableStateOf(false) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { abrirNovoLink = true }) {
                Icon(Icons.Default.Add, contentDescription = "Salvar link")
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (estado.carregando) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                // Dashboard compacto
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("Dashboard", style = MaterialTheme.typography.headlineSmall)
                            Text(
                                text = estado.conta?.email.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = onSincronizar, enabled = !estado.carregando) {
                            Icon(Icons.Default.Refresh, contentDescription = "Sincronizar com Cloudflare D1")
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CartaoMetrica("Salvos", estado.resumo.totalLinks, Modifier.weight(1f))
                        CartaoMetrica("A revisar", estado.resumo.aRevisar, Modifier.weight(1f))
                        CartaoMetrica("Pendentes", estado.resumo.pendentes, Modifier.weight(1f))
                        CartaoMetrica("Categorias", estado.resumo.totalCategorias, Modifier.weight(1f))
                    }
                }

                // Busca
                item {
                    OutlinedTextField(
                        value = estado.busca,
                        onValueChange = onBuscar,
                        label = { Text("Buscar por título, texto, autor ou endereço") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Chips de filtro
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = estado.filtroCategoriaId == null && !estado.filtroSemCategoria && !estado.filtroRevisar,
                            onClick = { onFiltrarCategoria(null, false, false) },
                            label = { Text("Todos (${estado.resumo.totalLinks})") },
                        )
                        FilterChip(
                            selected = estado.filtroRevisar,
                            onClick = { onFiltrarCategoria(null, false, !estado.filtroRevisar) },
                            label = { Text("A revisar (${estado.resumo.aRevisar})") },
                        )
                        FilterChip(
                            selected = estado.filtroSemCategoria,
                            onClick = { onFiltrarCategoria(null, !estado.filtroSemCategoria, false) },
                            label = { Text("Sem categoria (${estado.resumo.semCategoria})") },
                        )
                        estado.categorias.forEach { cat ->
                            FilterChip(
                                selected = estado.filtroCategoriaId == cat.id,
                                onClick = {
                                    if (estado.filtroCategoriaId == cat.id) onFiltrarCategoria(null, false, false)
                                    else onFiltrarCategoria(cat.id, false, false)
                                },
                                label = { Text("${cat.nome} (${cat.totalLinks})") },
                            )
                        }
                    }
                }

                if (estado.links.isEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(20.dp)) {
                                Text("Nenhum link encontrado", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "Toque em + para salvar um link, compartilhe a partir de outro app ou sincronize seus itens do X.",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                } else {
                    items(estado.links, key = { it.id }) { link ->
                        CartaoLink(
                            link = link,
                            categorias = estado.categorias,
                            onAbrir = {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link.url))
                                context.startActivity(intent)
                            },
                            onMudarCategoria = { novaCatId -> onMudarCategoria(link.id, novaCatId) },
                            onExcluir = { onExcluirLink(link.id) },
                        )
                    }
                }
            }
        }
    }

    if (abrirNovoLink) {
        DialogSalvarLink(
            urlInicial = "",
            categorias = estado.categorias,
            onDismiss = { abrirNovoLink = false },
            onSalvar = { url, titulo, catId ->
                onSalvarLink(url, titulo, catId)
                abrirNovoLink = false
            },
        )
    }
}

@Composable
private fun CartaoMetrica(rotulo: String, valor: Int, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(valor.toString(), style = MaterialTheme.typography.titleLarge)
            Text(
                rotulo,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CartaoLink(
    link: LinkItem,
    categorias: List<Categoria>,
    onAbrir: () -> Unit,
    onMudarCategoria: (Long?) -> Unit,
    onExcluir: () -> Unit,
) {
    var menuAberto by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onAbrir),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (link.imagem.isNotBlank()) {
                AsyncImage(
                    model = link.imagem,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp),
                )
            }
            Text(
                text = link.titulo.ifBlank { link.autor.ifBlank { link.url } },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (link.texto.isNotBlank()) {
                Text(
                    text = link.texto,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = listOf(link.dominio, link.autor.takeIf { it.isNotBlank() })
                    .filterNotNull()
                    .joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    AssistChip(
                        onClick = { menuAberto = true },
                        label = {
                            Text(
                                link.categoriaNome
                                    ?: if (link.estado != "pronto") "Aguardando classificação" else "Sem categoria"
                            )
                        },
                    )
                    DropdownMenu(expanded = menuAberto, onDismissRequest = { menuAberto = false }) {
                        DropdownMenuItem(
                            text = { Text("Sem categoria") },
                            onClick = {
                                menuAberto = false
                                onMudarCategoria(null)
                            },
                        )
                        categorias.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat.nome) },
                                onClick = {
                                    menuAberto = false
                                    onMudarCategoria(cat.id)
                                },
                            )
                        }
                    }
                }
                Row {
                    IconButton(onClick = onAbrir) {
                        Icon(Icons.Default.OpenInNew, contentDescription = "Abrir link")
                    }
                    IconButton(onClick = onExcluir) {
                        Icon(Icons.Default.Delete, contentDescription = "Remover link")
                    }
                }
            }
        }
    }
}

@Composable
fun DialogSalvarLink(
    urlInicial: String,
    categorias: List<Categoria>,
    onDismiss: () -> Unit,
    onSalvar: (String, String, Long?) -> Unit,
) {
    var url by remember(urlInicial) { mutableStateOf(urlInicial) }
    var titulo by remember { mutableStateOf("") }
    var catSelecionada by remember { mutableStateOf<Long?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Salvar link no Acervo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("Endereço (URL)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = titulo,
                    onValueChange = { titulo = it },
                    label = { Text("Título ou nota (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = catSelecionada == null,
                        onClick = { catSelecionada = null },
                        label = { Text("Auto (PC)") },
                    )
                    categorias.forEach { cat ->
                        FilterChip(
                            selected = catSelecionada == cat.id,
                            onClick = { catSelecionada = cat.id },
                            label = { Text(cat.nome) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSalvar(url, titulo, catSelecionada) }) {
                Text("Salvar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        },
    )
}
