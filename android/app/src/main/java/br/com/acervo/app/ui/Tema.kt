package br.com.acervo.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import br.com.acervo.app.data.TemaApp

private val ClaroColors = lightColorScheme(
    primary = Color(0xFF1F5EFF),
    onPrimary = Color.White,
    secondary = Color(0xFF475569),
    background = Color(0xFFF8FAFC),
    surface = Color.White,
    surfaceVariant = Color(0xFFEEF2F7),
)

private val EscuroColors = darkColorScheme(
    primary = Color(0xFF6B9BFF),
    onPrimary = Color(0xFF0A1428),
    secondary = Color(0xFF94A3B8),
    background = Color(0xFF0F172A),
    surface = Color(0xFF1E293B),
    surfaceVariant = Color(0xFF283548),
)

@Composable
fun AcervoTheme(tema: TemaApp, content: @Composable () -> Unit) {
    val escuro = when (tema) {
        TemaApp.CLARO -> false
        TemaApp.ESCURO -> true
        TemaApp.SISTEMA -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (escuro) EscuroColors else ClaroColors,
        content = content,
    )
}
