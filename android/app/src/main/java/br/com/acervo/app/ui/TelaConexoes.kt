package br.com.acervo.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import br.com.acervo.app.BuildConfig
import br.com.acervo.app.R
import br.com.acervo.app.data.TemaApp

@Composable
fun TelaConexoes(
    estado: EstadoUi,
    onLerImagens: () -> Unit,
    onSincronizarAgora: () -> Unit,
    onSalvarNuvem: (String, String, String) -> Unit,
    onAlterarTema: (TemaApp) -> Unit,
    onSair: () -> Unit,
) {
    var accountId by remember(estado.configNuvem) { mutableStateOf(estado.configNuvem.accountId) }
    var databaseId by remember(estado.configNuvem) { mutableStateOf(estado.configNuvem.databaseId) }
    var apiToken by remember(estado.configNuvem) { mutableStateOf(estado.configNuvem.apiToken) }
    var mostrarCredenciais by remember(estado.configNuvem.ativo) { mutableStateOf(!estado.configNuvem.ativo) }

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

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Sincronização Cloudflare D1", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = estado.conta?.email.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (estado.configNuvem.ativo) {
                        TextButton(onClick = { mostrarCredenciais = !mostrarCredenciais }) {
                            Text(if (mostrarCredenciais) "Ocultar" else "Editar")
                        }
                    }
                }
                if (estado.ultimaSync.isNotBlank()) {
                    Text(
                        text = "Última sincronização: ${estado.ultimaSync}",
                        style = MaterialTheme.typography.labelMedium,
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

                AnimatedVisibility(visible = mostrarCredenciais) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            onClick = {
                                onSalvarNuvem(accountId, databaseId, apiToken)
                                mostrarCredenciais = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Salvar credenciais D1")
                        }
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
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

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Busca inteligente", style = MaterialTheme.typography.titleMedium)
                Text("Baixe as imagens antigas para reconhecer o texto no aparelho. Prefira uma rede Wi-Fi e mantenha o app aberto.")
                OutlinedButton(onClick = onLerImagens, enabled = estado.progressoOcr == null) {
                    Text(estado.progressoOcr ?: "Ler imagens antigas")
                }
                Text("Sobre", style = MaterialTheme.typography.titleMedium)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_acervo_logo),
                        contentDescription = "Logo do Acervo",
                        modifier = Modifier.size(44.dp),
                    )
                    Column {
                        Text("Acervo Android", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Versão ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    "Sincronização de links e categorias com o Cloudflare D1. A classificação completa com o modelo Laya ocorre no Acervo para computador.",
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
