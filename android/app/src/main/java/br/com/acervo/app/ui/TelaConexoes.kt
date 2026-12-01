package br.com.acervo.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import br.com.acervo.app.BuildConfig
import br.com.acervo.app.data.TemaApp

@Composable
fun TelaConexoes(
    estado: EstadoUi,
    onSincronizarAgora: () -> Unit,
    onSalvarNuvem: (String, String, String) -> Unit,
    onAlterarTema: (TemaApp) -> Unit,
    onSair: () -> Unit,
) {
    var accountId by remember(estado.configNuvem) { mutableStateOf(estado.configNuvem.accountId) }
    var databaseId by remember(estado.configNuvem) { mutableStateOf(estado.configNuvem.databaseId) }
    var apiToken by remember(estado.configNuvem) { mutableStateOf(estado.configNuvem.apiToken) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Conexões e conta", style = MaterialTheme.typography.headlineSmall)
        if (estado.carregando) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Sincronização Cloudflare D1", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Conta ativa: ${estado.conta?.email.orEmpty()}",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (estado.ultimaSync.isNotBlank()) {
                    Text(
                        text = "Última sincronização: ${estado.ultimaSync}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    onClick = onSincronizarAgora,
                    enabled = !estado.carregando && estado.configNuvem.ativo,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Sincronizar agora")
                }

                OutlinedTextField(
                    value = accountId,
                    onValueChange = { accountId = it },
                    label = { Text("Cloudflare Account ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = databaseId,
                    onValueChange = { databaseId = it },
                    label = { Text("Cloudflare D1 Database ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiToken,
                    onValueChange = { apiToken = it },
                    label = { Text("Cloudflare API Token (D1:Edit)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = { onSalvarNuvem(accountId, databaseId, apiToken) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Salvar credenciais D1")
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Aparência", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TemaApp.entries.forEach { opcao ->
                        FilterChip(
                            selected = estado.tema == opcao,
                            onClick = { onAlterarTema(opcao) },
                            label = { Text(opcao.rotulo) },
                        )
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Sobre", style = MaterialTheme.typography.titleMedium)
                Text("Acervo Android", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Versão ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "Sincronização de links e categorias com o Cloudflare D1. A categorização automática por modelo local ocorre no Acervo para computador.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        OutlinedButton(
            onClick = onSair,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Sair da conta")
        }
    }
}
