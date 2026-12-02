package br.com.acervo.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import br.com.acervo.app.R

@Composable
fun TelaAuth(
    estado: EstadoUi,
    onEntrar: (String, String) -> Unit,
    onCriarConta: (String, String, String) -> Unit,
    onSalvarNuvem: (String, String, String) -> Unit,
) {
    var modoCriar by remember { mutableStateOf(false) }
    var mostrarNuvem by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("local@acervo.local") }
    var senha by remember { mutableStateOf("") }
    var confirmar by remember { mutableStateOf("") }

    var cfAccount by remember(estado.configNuvem) { mutableStateOf(estado.configNuvem.accountId) }
    var cfDb by remember(estado.configNuvem) { mutableStateOf(estado.configNuvem.databaseId) }
    var cfToken by remember(estado.configNuvem) { mutableStateOf(estado.configNuvem.apiToken) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_acervo_logo),
            contentDescription = "Logo do Acervo",
            modifier = Modifier.size(72.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Acervo",
            style = MaterialTheme.typography.headlineLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (modoCriar) "Crie sua conta para sincronizar seus links."
            else "Entre com sua conta para sincronizar com o Cloudflare D1.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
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
                if (modoCriar) {
                    OutlinedTextField(
                        value = confirmar,
                        onValueChange = { confirmar = it },
                        label = { Text("Confirmar senha") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (!estado.erro.isNullOrBlank()) {
                    Text(
                        text = estado.erro,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }

                Button(
                    onClick = {
                        if (modoCriar) onCriarConta(email, senha, confirmar)
                        else onEntrar(email, senha)
                    },
                    enabled = !estado.carregando,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (estado.carregando) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.height(20.dp))
                    } else {
                        Text(if (modoCriar) "Criar conta" else "Entrar")
                    }
                }

                TextButton(
                    onClick = { modoCriar = !modoCriar },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(if (modoCriar) "Já tenho conta · Entrar" else "Criar nova conta")
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        OutlinedButton(onClick = { mostrarNuvem = !mostrarNuvem }) {
            Text(
                if (estado.configNuvem.ativo) "Cloudflare D1 configurado · Editar"
                else "Configurar Cloudflare D1"
            )
        }

        if (mostrarNuvem) {
            Spacer(Modifier.height(12.dp))
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Credenciais Cloudflare D1", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = cfAccount,
                        onValueChange = { cfAccount = it },
                        label = { Text("Account ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = cfDb,
                        onValueChange = { cfDb = it },
                        label = { Text("D1 Database ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = cfToken,
                        onValueChange = { cfToken = it },
                        label = { Text("API Token (D1:Edit)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            onSalvarNuvem(cfAccount, cfDb, cfToken)
                            mostrarNuvem = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Salvar credenciais")
                    }
                }
            }
        }
    }
}
