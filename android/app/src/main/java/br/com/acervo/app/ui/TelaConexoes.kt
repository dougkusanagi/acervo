package br.com.acervo.app.ui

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import br.com.acervo.app.BuildConfig
import br.com.acervo.app.R
import br.com.acervo.app.data.TemaApp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

@Composable
fun TelaConexoes(
    estado: EstadoUi,
    onLerImagens: () -> Unit,
    onSincronizarAgora: () -> Unit,
    onConectarNuvem: (String, String) -> Unit,
    onDesconectarNuvem: () -> Unit,
    onAlterarTema: (TemaApp) -> Unit,
    onSair: () -> Unit,
) {
    var email by remember(estado.conta?.email) { mutableStateOf(estado.conta?.email.orEmpty()) }
    var senha by remember(estado.nuvemConectada) { mutableStateOf("") }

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
                Text("Sincronização entre aparelhos", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (estado.nuvemConectada) "Conectado como ${estado.conta?.email.orEmpty()}"
                    else "Este aparelho não está conectado à nuvem. Entre com o e-mail e a senha dos seus outros aparelhos. Os links daqui e de lá se juntam.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (estado.ultimaSync.isNotBlank()) {
                    Text(
                        text = "Última sincronização: ${dataLegivel(estado.ultimaSync)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (estado.nuvemConectada) {
                    Button(
                        onClick = onSincronizarAgora,
                        enabled = !estado.carregando,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Sincronizar agora")
                    }
                    OutlinedButton(onClick = onDesconectarNuvem, modifier = Modifier.fillMaxWidth()) {
                        Text("Desconectar este aparelho")
                    }
                } else {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("E-mail") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = senha,
                        onValueChange = { senha = it },
                        label = { Text("Senha") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { onConectarNuvem(email, senha) },
                        enabled = !estado.carregando && email.isNotBlank() && senha.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (estado.carregando) "Conectando…" else "Conectar à nuvem")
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
                    "Seus links e categorias são sincronizados entre os seus aparelhos. A classificação completa com o modelo Laya ocorre no Acervo para computador.",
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

private fun dataLegivel(iso: String): String = try {
    DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm").withZone(ZoneId.systemDefault()).format(Instant.parse(iso))
} catch (_: DateTimeParseException) {
    iso
}
