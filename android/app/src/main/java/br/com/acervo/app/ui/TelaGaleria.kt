package br.com.acervo.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.com.acervo.app.R
import br.com.acervo.app.data.Categoria
import br.com.acervo.app.data.LinkItem
import coil.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TelaGaleria(
    estado: EstadoUi,
    buscaAberta: Boolean,
    onFecharBusca: () -> Unit,
    onAlternarIdeias: () -> Unit,
    onBuscar: (String) -> Unit,
    onFiltrarCategoria: (Long?, Boolean, Boolean) -> Unit,
    onMudarCategoria: (Long, Long?) -> Unit,
    onExcluirLink: (Long) -> Unit,
    onAtualizarTudo: () -> Unit,
) {
    val context = LocalContext.current
    var linkEditandoCategoria by remember { mutableStateOf<LinkItem?>(null) }
    var abrirTriagem by remember { mutableStateOf(false) }
    val focusBusca = remember { FocusRequester() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
            // Topo editorial limpo, espelhando a barra superior da versão desktop
            Surface(
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_acervo_logo),
                            contentDescription = null,
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(Modifier.width(9.dp))
                        Text(
                            text = "Acervo",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f),
                        )

                        if (estado.linksParaTriagem.isNotEmpty()) {
                            Surface(
                                onClick = { abrirTriagem = true },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Icon(
                                        Icons.Default.DoneAll,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "Triagem (${estado.linksParaTriagem.size})",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            Spacer(Modifier.width(4.dp))
                        }

                        IconButton(onClick = onAtualizarTudo, enabled = !estado.carregando) {
                            Icon(Icons.Default.Refresh, contentDescription = "Importar do X e sincronizar")
                        }
                    }

                    AnimatedVisibility(visible = buscaAberta || estado.busca.isNotBlank()) {
                        LaunchedEffect(Unit) {
                            try { focusBusca.requestFocus() } catch (_: Exception) {}
                        }
                        OutlinedTextField(
                            value = estado.busca,
                            onValueChange = onBuscar,
                            placeholder = { Text(if (estado.porIdeia) "Descreva o que procura…" else "Buscar") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TooltipBox(
                                        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                                        tooltip = {
                                            PlainTooltip { Text("Busca inteligente — encontre pelo significado, mesmo em outro idioma") }
                                        },
                                        state = rememberTooltipState(),
                                    ) {
                                        val cor = MaterialTheme.colorScheme.primary
                                        IconToggleButton(
                                            checked = estado.porIdeia,
                                            onCheckedChange = { onAlternarIdeias() },
                                            colors = IconButtonDefaults.iconToggleButtonColors(
                                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                                checkedContentColor = cor,
                                                checkedContainerColor = cor.copy(alpha = 0.14f),
                                            ),
                                        ) {
                                            Icon(Icons.Default.AutoAwesome, contentDescription = "Busca inteligente")
                                        }
                                    }
                                    IconButton(onClick = {
                                        if (estado.busca.isBlank()) onFecharBusca() else onBuscar("")
                                    }) {
                                        Icon(Icons.Default.Close, contentDescription = if (estado.busca.isBlank()) "Fechar busca" else "Limpar busca")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusBusca)
                                .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                        )
                    }

                    if (estado.buscandoIdeias) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    // Pílulas de filtro (com "A revisar" em destaque logo após "Todos")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ChipFiltroEditorial(
                            rotulo = "Todos",
                            contagem = estado.resumo.totalLinks,
                            selecionado = estado.filtroCategoriaId == null && !estado.filtroSemCategoria && !estado.filtroRevisar,
                            onClick = { onFiltrarCategoria(null, false, false) },
                        )
                        if (estado.resumo.aRevisar > 0 || estado.filtroRevisar) {
                            ChipFiltroEditorial(
                                rotulo = "A revisar",
                                contagem = estado.resumo.aRevisar,
                                selecionado = estado.filtroRevisar,
                                destaqueAlerta = true,
                                onClick = { onFiltrarCategoria(null, false, !estado.filtroRevisar) },
                            )
                        }
                        if (estado.resumo.semCategoria > 0 || estado.filtroSemCategoria) {
                            ChipFiltroEditorial(
                                rotulo = "Sem categoria",
                                contagem = estado.resumo.semCategoria,
                                selecionado = estado.filtroSemCategoria,
                                onClick = { onFiltrarCategoria(null, !estado.filtroSemCategoria, false) },
                            )
                        }
                        estado.categorias.forEach { cat ->
                            val selecionado = estado.filtroCategoriaId == cat.id
                            ChipFiltroEditorial(
                                rotulo = cat.nome,
                                contagem = cat.totalLinks,
                                selecionado = selecionado,
                                apagado = cat.totalLinks == 0 && !selecionado,
                                onClick = {
                                    if (selecionado) onFiltrarCategoria(null, false, false)
                                    else onFiltrarCategoria(cat.id, false, false)
                                },
                            )
                        }
                    }

                    if (estado.carregando && !estado.atualizando) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = estado.atualizando,
                onRefresh = onAtualizarTudo,
                modifier = Modifier.fillMaxSize(),
            ) {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (estado.resumo.pendentes > 0) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                    )
                                    Text(
                                        text = "${estado.resumo.pendentes} ${if (estado.resumo.pendentes == 1) "link aguarda" else "links aguardam"} classificação no PC. Você pode categorizar aqui mesmo com 1 toque.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }

                    if (estado.links.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text("Nenhum link por aqui", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = if (estado.busca.isNotBlank() || estado.filtroCategoriaId != null || estado.filtroRevisar || estado.filtroSemCategoria) {
                                            "Limpe a busca ou troque o filtro acima para ver o resto da sua galeria."
                                        } else {
                                            "Compartilhe posts direto do app do X para o Acervo, puxe para baixo para sincronizar ou toque em + na barra inferior."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    } else {
                        items(estado.links, key = { it.id }) { link ->
                            CartaoLinkEditorial(
                                link = link,
                                onAbrir = {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link.url))
                                    context.startActivity(intent)
                                },
                                onEscolherCategoria = { linkEditandoCategoria = link },
                                onConfirmarSugestao = {
                                    link.categoriaId?.let { catId -> onMudarCategoria(link.id, catId) }
                                },
                                onExcluir = { onExcluirLink(link.id) },
                            )
                        }
                    }
                }
            }
    }

    // Bottom Sheet confortável para o polegar escolher a categoria de um cartão
    linkEditandoCategoria?.let { link ->
        ModalBottomSheet(
            onDismissRequest = { linkEditandoCategoria = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Escolher categoria", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = link.titulo.ifBlank { link.texto.ifBlank { link.autor.ifBlank { link.url } } },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    FilterChip(
                        selected = link.categoriaId == null,
                        onClick = {
                            onMudarCategoria(link.id, null)
                            linkEditandoCategoria = null
                        },
                        label = { Text("Sem categoria") },
                        leadingIcon = if (link.categoriaId == null) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                    )
                    estado.categorias.forEach { cat ->
                        val atual = link.categoriaId == cat.id
                        FilterChip(
                            selected = atual,
                            onClick = {
                                onMudarCategoria(link.id, cat.id)
                                linkEditandoCategoria = null
                            },
                            label = { Text(cat.nome) },
                            leadingIcon = if (atual) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                        )
                    }
                }
            }
        }
    }

    // Modo Triagem Rápida (1 post por vez, categorização em 1 toque com o polegar)
    if (abrirTriagem) {
        SheetTriagemRapida(
            itens = estado.linksParaTriagem,
            categorias = estado.categorias,
            onEscolherCategoria = { linkId, catId -> onMudarCategoria(linkId, catId) },
            onExcluir = onExcluirLink,
            onAbrirLink = { url ->
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            },
            onFechar = { abrirTriagem = false },
        )
    }
}

@Composable
private fun ChipFiltroEditorial(
    rotulo: String,
    contagem: Int,
    selecionado: Boolean,
    destaqueAlerta: Boolean = false,
    apagado: Boolean = false,
    onClick: () -> Unit,
) {
    val container = when {
        selecionado -> MaterialTheme.colorScheme.onBackground
        destaqueAlerta -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surface
    }
    val content = when {
        selecionado -> MaterialTheme.colorScheme.background
        destaqueAlerta -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val border = when {
        selecionado -> BorderStroke(1.dp, MaterialTheme.colorScheme.onBackground)
        destaqueAlerta -> BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f))
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = container,
        border = border,
        modifier = Modifier.alpha(if (apagado) 0.55f else 1f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = rotulo,
                style = MaterialTheme.typography.labelLarge,
                color = content,
                fontWeight = if (selecionado) FontWeight.SemiBold else FontWeight.Medium,
            )
            Text(
                text = contagem.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = content.copy(alpha = 0.72f),
            )
        }
    }
}

@Composable
private fun CartaoLinkEditorial(
    link: LinkItem,
    onAbrir: () -> Unit,
    onEscolherCategoria: () -> Unit,
    onConfirmarSugestao: () -> Unit,
    onExcluir: () -> Unit,
) {
    var expandido by remember(link.id) { mutableStateOf(false) }
    val incerto = link.estado == "pronto" && !link.categoriaManual && (link.confianca == null || link.confianca < 0.85)
    val mostrarTitulo = link.titulo.isNotBlank() && link.titulo != link.autor

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            if (link.imagem.isNotBlank()) {
                AsyncImage(
                    model = link.imagem,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(185.dp)
                        .clickable(onClick = onAbrir),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onAbrir)
                    .padding(start = 15.dp, end = 15.dp, top = 13.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = link.autor.ifBlank { link.dominio },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (link.autor.isNotBlank() && link.dominio.isNotBlank()) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = link.dominio,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            maxLines = 1,
                        )
                    }
                }

                if (mostrarTitulo) {
                    Text(
                        text = link.titulo,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (link.texto.isNotBlank()) {
                    Text(
                        text = link.texto,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = if (expandido) Int.MAX_VALUE else 5,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (link.texto.length > 220) {
                        Text(
                            text = if (expandido) "Mostrar menos" else "Mostrar tudo",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clickable { expandido = !expandido }
                                .padding(vertical = 2.dp),
                        )
                    }
                } else if (!mostrarTitulo) {
                    Text(
                        text = link.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val rotuloCat = link.categoriaNome
                    ?: if (link.estado != "pronto") "Classificando…" else "Sem categoria"

                Surface(
                    onClick = onEscolherCategoria,
                    shape = CircleShape,
                    color = if (incerto) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                    border = if (incerto) BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)) else null,
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = rotuloCat,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (incerto) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            Icons.Default.ExpandMore,
                            contentDescription = "Trocar categoria",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // Confirmação em 1 toque quando o modelo sugeriu com pouca certeza
                if (incerto && link.categoriaId != null) {
                    Surface(
                        onClick = onConfirmarSugestao,
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = "Confirmar categoria",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = "Confirmar",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                Spacer(Modifier.weight(1f))

                IconButton(onClick = onAbrir, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Default.OpenInNew,
                        contentDescription = "Abrir link",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(19.dp),
                    )
                }
                IconButton(onClick = onExcluir, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = "Remover link",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SheetTriagemRapida(
    itens: List<LinkItem>,
    categorias: List<Categoria>,
    onEscolherCategoria: (Long, Long?) -> Unit,
    onExcluir: (Long) -> Unit,
    onAbrirLink: (String) -> Unit,
    onFechar: () -> Unit,
) {
    var pulados by remember { mutableStateOf(setOf<Long>()) }
    val pendentes = itens.filterNot { it.id in pulados }
    val atual = pendentes.firstOrNull()

    ModalBottomSheet(
        onDismissRequest = onFechar,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Triagem rápida", style = MaterialTheme.typography.titleLarge)
                if (pendentes.isNotEmpty()) {
                    Text(
                        text = "${pendentes.size} restante${if (pendentes.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (atual == null) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.background,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Default.DoneAll,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp),
                        )
                        Text("Tudo organizado!", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Não há mais links aguardando revisão.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                OutlinedButton(onClick = onFechar, modifier = Modifier.fillMaxWidth()) {
                    Text("Voltar para a galeria")
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.background,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (atual.imagem.isNotBlank()) {
                            AsyncImage(
                                model = atual.imagem,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp)
                                    .clip(RoundedCornerShape(12.dp)),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = atual.autor.ifBlank { atual.dominio },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(onClick = { onAbrirLink(atual.url) }) {
                                Text("Abrir")
                            }
                        }
                        if (atual.titulo.isNotBlank() && atual.titulo != atual.autor) {
                            Text(atual.titulo, style = MaterialTheme.typography.titleMedium)
                        }
                        if (atual.texto.isNotBlank()) {
                            Text(
                                atual.texto,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 6,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (atual.categoriaNome != null) {
                            Text(
                                text = "Sugestão atual: ${atual.categoriaNome}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }
                }

                Text(
                    "Toque na categoria correta:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    categorias.forEach { cat ->
                        val sugerida = atual.categoriaId == cat.id
                        FilterChip(
                            selected = sugerida,
                            onClick = { onEscolherCategoria(atual.id, cat.id) },
                            label = { Text(cat.nome) },
                            border = if (sugerida) {
                                BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                FilterChipDefaults.filterChipBorder(enabled = true, selected = false)
                            },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(onClick = { onExcluir(atual.id) }) {
                        Text("Remover", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { pulados = pulados + atual.id }) {
                        Text("Pular por agora")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DrawerAdicionarLink(
    urlInicial: String,
    categorias: List<Categoria>,
    onDismiss: () -> Unit,
    onSalvar: (String, String, Long?) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    var url by remember(urlInicial) { mutableStateOf(urlInicial) }
    var titulo by remember { mutableStateOf("") }
    var catSelecionada by remember { mutableStateOf<Long?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Adicionar link", style = MaterialTheme.typography.titleLarge)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    placeholder = { Text("https://x.com/… ou qualquer link") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(
                    onClick = {
                        val colado = clipboard.getText()?.text?.trim().orEmpty()
                        if (colado.isNotBlank()) url = colado
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                ) {
                    Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Colar")
                }
            }
            OutlinedTextField(
                value = titulo,
                onValueChange = { titulo = it },
                placeholder = { Text("Nota ou título (opcional)") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FilterChip(
                    selected = catSelecionada == null,
                    onClick = { catSelecionada = null },
                    label = { Text("Automático") },
                )
                categorias.forEach { cat ->
                    FilterChip(
                        selected = catSelecionada == cat.id,
                        onClick = { catSelecionada = cat.id },
                        label = { Text(cat.nome) },
                    )
                }
            }
            Button(
                onClick = { onSalvar(url, titulo, catSelecionada) },
                enabled = url.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("Salvar link")
            }
        }
    }
}
