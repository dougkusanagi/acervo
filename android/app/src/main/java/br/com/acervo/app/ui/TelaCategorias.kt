package br.com.acervo.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.unit.dp
import br.com.acervo.app.data.Categoria

@Composable
fun TelaCategorias(
    estado: EstadoUi,
    onCriar: (String, String) -> Unit,
    onEditar: (Long, String, String) -> Unit,
    onExcluir: (Long) -> Unit,
) {
    var criando by remember { mutableStateOf(false) }
    var editando by remember { mutableStateOf<Categoria?>(null) }

    Scaffold(
        floatingActionButton = {
            if (estado.categorias.size < 20) {
                FloatingActionButton(onClick = { criando = true }) {
                    Icon(Icons.Default.Add, contentDescription = "Nova categoria")
                }
            }
        }
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            item {
                Text("Categorias (${estado.categorias.size}/20)", style = MaterialTheme.typography.headlineSmall)
            }
            items(estado.categorias, key = { it.id }) { cat ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("${cat.nome} (${cat.totalLinks})", style = MaterialTheme.typography.titleMedium)
                            if (cat.descricao.isNotBlank()) {
                                Text(
                                    cat.descricao,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Row {
                            IconButton(onClick = { editando = cat }) {
                                Icon(Icons.Default.Edit, contentDescription = "Editar categoria")
                            }
                            IconButton(onClick = { onExcluir(cat.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Excluir categoria")
                            }
                        }
                    }
                }
            }
        }
    }

    if (criando) {
        DialogCategoria(
            tituloDialog = "Nova categoria",
            nomeInicial = "",
            descInicial = "",
            onDismiss = { criando = false },
            onConfirmar = { n, d ->
                onCriar(n, d)
                criando = false
            },
        )
    }

    editando?.let { cat ->
        DialogCategoria(
            tituloDialog = "Editar categoria",
            nomeInicial = cat.nome,
            descInicial = cat.descricao,
            onDismiss = { editando = null },
            onConfirmar = { n, d ->
                onEditar(cat.id, n, d)
                editando = null
            },
        )
    }
}

@Composable
private fun DialogCategoria(
    tituloDialog: String,
    nomeInicial: String,
    descInicial: String,
    onDismiss: () -> Unit,
    onConfirmar: (String, String) -> Unit,
) {
    var nome by remember(nomeInicial) { mutableStateOf(nomeInicial) }
    var desc by remember(descInicial) { mutableStateOf(descInicial) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tituloDialog) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = nome,
                    onValueChange = { nome = it },
                    label = { Text("Nome") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Descrição (ajuda o Laya no PC)") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirmar(nome, desc) }) { Text("Salvar") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        },
    )
}
