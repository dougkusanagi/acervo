package br.com.acervo.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.com.acervo.app.data.BancoLocal
import br.com.acervo.app.data.BuscadorMetadados
import br.com.acervo.app.data.Categoria
import br.com.acervo.app.data.CloudflareD1Client
import br.com.acervo.app.data.MetadadosLink
import br.com.acervo.app.data.OcrLocal
import br.com.acervo.app.data.Preferencias
import br.com.acervo.app.data.Seguranca
import br.com.acervo.app.ui.AcervoTheme
import br.com.acervo.app.x.ImportadorX
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Painel flutuante de salvamento instantâneo ao compartilhar do app nativo do X (ou de qualquer app).
 * Salva imediatamente em segundo plano, busca prévia do post, permite trocar a categoria com 1 toque
 * e fecha sozinho em poucos segundos devolvendo o usuário exatamente onde estava.
 */
class ShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val textoBruto = intent?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val urlExtraida = Seguranca.extrairPrimeiraUrl(textoBruto)
        val prefs = Preferencias(applicationContext)
        val contaId = prefs.contaAtivaId

        if (contaId == null) {
            val abrirMain = Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_SEND
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, textoBruto)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            startActivity(abrirMain)
            finish()
            return
        }

        if (urlExtraida.isBlank()) {
            finish()
            return
        }

        val banco = BancoLocal(applicationContext)

        setContent {
            AcervoTheme(tema = prefs.tema, translucentWindow = true) {
                PainelCompartilhamentoRapido(
                    url = urlExtraida,
                    contaId = contaId,
                    banco = banco,
                    prefs = prefs,
                    onAbrirAcervo = {
                        val i = Intent(this, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        }
                        startActivity(i)
                        finish()
                    },
                    onFechar = { finish() },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PainelCompartilhamentoRapido(
    url: String,
    contaId: String,
    banco: BancoLocal,
    prefs: Preferencias,
    onAbrirAcervo: () -> Unit,
    onFechar: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var linkId by remember { mutableStateOf<Long?>(null) }
    var statusTexto by remember { mutableStateOf("Salvando no Acervo…") }
    var categorias by remember { mutableStateOf<List<Categoria>>(emptyList()) }
    var categoriaSelecionadaId by remember { mutableStateOf<Long?>(null) }
    var sugestaoLocalId by remember { mutableStateOf<Long?>(null) }
    var metadados by remember { mutableStateOf<MetadadosLink?>(null) }
    var pausado by remember { mutableStateOf(false) }
    var progressoTempo by remember { mutableFloatStateOf(1f) }
    var desfeito by remember { mutableStateOf(false) }

    fun dispararSyncSilencioso() {
        val cfg = prefs.lerConfigNuvem()
        if (!cfg.ativo) return
        scope.launch(Dispatchers.IO) {
            try {
                CloudflareD1Client(cfg).sincronizarConta(contaId, banco, prefs)
            } catch (_: Exception) {
            }
        }
    }

    // 1. Salva imediatamente e busca prévia em paralelo
    LaunchedEffect(url) {
        val (id, res, cats) = withContext(Dispatchers.IO) {
            val cs = banco.listarCategorias(contaId)
            val (savedId, result) = banco.salvarLink(
                contaId = contaId,
                urlBruta = url,
                origem = "compartilhado",
                restaurar = true,
            )
            Triple(savedId, result, cs)
        }
        linkId = id
        categorias = cats
        statusTexto = when (res) {
            "criado" -> "Salvo no Acervo"
            "restaurado" -> "Restaurado para o Acervo"
            "existente" -> "Já está no seu Acervo"
            else -> "Link inválido"
        }

        if (id != null) {
            val existente = withContext(Dispatchers.IO) { banco.buscarLinkPorId(contaId, id) }
            categoriaSelecionadaId = existente?.categoriaId
            if (existente != null && (existente.texto.isNotBlank() || existente.titulo.isNotBlank())) {
                metadados = MetadadosLink(
                    titulo = existente.titulo,
                    texto = existente.texto,
                    autor = existente.autor,
                    imagem = existente.imagem,
                    publicadoEm = existente.publicadoEm,
                )
            }

            // Busca metadados públicos em segundo plano (tweets públicos e páginas web)
            val meta = withContext(Dispatchers.IO) { BuscadorMetadados.buscar(url) }
            if (meta != null) {
                metadados = meta
                withContext(Dispatchers.IO) { banco.atualizarMetadadosLink(contaId, id, meta) }
                if (categoriaSelecionadaId == null) {
                    val textoOcr = if (OcrLocal.precisaOcr(meta.titulo, meta.texto, meta.imagem)) {
                        withContext(Dispatchers.IO) {
                            OcrLocal.extrairTextoImagem(meta.imagem).also {
                                banco.salvarOcr(contaId, id, meta.imagem, it)
                            }
                        }
                    } else ""
                    val textoParaPalpite = listOf(meta.titulo, meta.texto, textoOcr, meta.autor, url).joinToString(" ")
                    sugestaoLocalId = BuscadorMetadados.sugerirCategoriaLocal(textoParaPalpite, cats)?.id
                }
            }
            // Se a sessão do X estiver conectada, também tenta salvar nos favoritos do X em paralelo
            scope.launch(Dispatchers.IO) { ImportadorX.favoritarPost(url, prefs) }
            dispararSyncSilencioso()
        }
    }

    // 2. Contagem regressiva automática (5s) que pausa se o usuário interagir
    LaunchedEffect(pausado, desfeito) {
        if (pausado || desfeito) return@LaunchedEffect
        val passos = 50
        for (i in passos downTo 0) {
            if (pausado || desfeito) return@LaunchedEffect
            progressoTempo = i / passos.toFloat()
            delay(100)
        }
        onFechar()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onFechar,
            ),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = { pausado = true },
                ),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 4.dp,
            shadowElevation = 16.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(fromHorizontal = 18.dp, top = 14.dp, bottom = 14.dp),
            ) {
                // Alça discreta
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
                Spacer(Modifier.height(12.dp))

                // Cabeçalho com logo + status + fechar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_acervo_logo),
                        contentDescription = null,
                        modifier = Modifier.size(30.dp),
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = statusTexto,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (pausado) "Escolha a categoria ou feche"
                            else "Fecha sozinho em instantes · toque para ajustar",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (linkId != null && !desfeito) {
                        TextButton(onClick = {
                            pausado = true
                            desfeito = true
                            val id = linkId ?: return@TextButton
                            scope.launch(Dispatchers.IO) {
                                banco.excluirLink(contaId, id)
                                dispararSyncSilencioso()
                            }
                            statusTexto = "Removido do Acervo"
                            scope.launch {
                                delay(700)
                                onFechar()
                            }
                        }) {
                            Text("Desfazer")
                        }
                    }
                    IconButton(onClick = onFechar, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "Fechar",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Barra sutil de contagem automática
                if (!pausado && !desfeito) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { progressoTempo },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                }

                Spacer(Modifier.height(12.dp))

                // Prévia compacta do post ou link
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.background,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val m = metadados
                        if (m != null && m.imagem.isNotBlank()) {
                            AsyncImage(
                                model = m.imagem,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = m?.autor?.takeIf { it.isNotBlank() }
                                    ?: m?.titulo?.takeIf { it.isNotBlank() }
                                    ?: Seguranca.dominio(url),
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = m?.texto?.takeIf { it.isNotBlank() }
                                    ?: m?.titulo?.takeIf { it.isNotBlank() }
                                    ?: url,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Chips de categoria em 1 toque
                if (!desfeito && categorias.isNotEmpty() && linkId != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = if (sugestaoLocalId != null && categoriaSelecionadaId == null) {
                            "Toque para categorizar (sugestão destacada) ou deixe no automático:"
                        } else {
                            "Categoria (opcional · automático no PC se não escolher):"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        categorias.forEach { cat ->
                            val selecionada = categoriaSelecionadaId == cat.id
                            val sugerida = !selecionada && sugestaoLocalId == cat.id
                            FilterChip(
                                selected = selecionada,
                                onClick = {
                                    pausado = true
                                    categoriaSelecionadaId = cat.id
                                    statusTexto = "Salvo em ${cat.nome}"
                                    val id = linkId ?: return@FilterChip
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            banco.mudarCategoriaLink(contaId, id, cat.id)
                                        }
                                        dispararSyncSilencioso()
                                        delay(550)
                                        onFechar()
                                    }
                                },
                                label = { Text(cat.nome) },
                                leadingIcon = when {
                                    selecionada -> {
                                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                    }
                                    sugerida -> {
                                        { Icon(Icons.Default.AutoAwesome, contentDescription = "Sugestão", modifier = Modifier.size(15.dp)) }
                                    }
                                    else -> null
                                },
                                border = if (sugerida) {
                                    BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
                                } else {
                                    FilterChipDefaults.filterChipBorder(enabled = true, selected = selecionada)
                                },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onAbrirAcervo) {
                        Text("Abrir Acervo")
                    }
                    TextButton(onClick = onFechar) {
                        Text("Voltar")
                    }
                }
            }
        }
    }
}

private fun Modifier.padding(fromHorizontal: androidx.compose.ui.unit.Dp, top: androidx.compose.ui.unit.Dp, bottom: androidx.compose.ui.unit.Dp) =
    this.padding(start = fromHorizontal, end = fromHorizontal, top = top, bottom = bottom)
