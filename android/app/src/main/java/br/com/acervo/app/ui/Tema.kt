package br.com.acervo.app.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import br.com.acervo.app.data.TemaApp

private val ClaroColors = lightColorScheme(
    primary = Color(0xFFA83C18),
    onPrimary = Color(0xFFFFFDF8),
    primaryContainer = Color(0xFFF6DFD3),
    onPrimaryContainer = Color(0xFF5A1B08),
    secondary = Color(0xFF645F53),
    onSecondary = Color(0xFFFFFDF8),
    secondaryContainer = Color(0xFFECE7DA),
    onSecondaryContainer = Color(0xFF1D1B16),
    tertiary = Color(0xFF8A5A00),
    onTertiary = Color(0xFFFFFDF8),
    tertiaryContainer = Color(0xFFF7EBD2),
    onTertiaryContainer = Color(0xFF4B3000),
    background = Color(0xFFF4F1EA),
    onBackground = Color(0xFF1D1B16),
    surface = Color(0xFFFFFDF8),
    onSurface = Color(0xFF1D1B16),
    surfaceVariant = Color(0xFFECE7DA),
    onSurfaceVariant = Color(0xFF645F53),
    surfaceContainerLowest = Color(0xFFFFFDF8),
    surfaceContainerLow = Color(0xFFFBF8F1),
    surfaceContainer = Color(0xFFF4F1EA),
    surfaceContainerHigh = Color(0xFFECE7DA),
    surfaceContainerHighest = Color(0xFFE3DDD0),
    outline = Color(0xFFC8C0AE),
    outlineVariant = Color(0xFFDDD7C8),
    error = Color(0xFFA3231C),
    onError = Color(0xFFFFFDF8),
)

private val EscuroColors = darkColorScheme(
    primary = Color(0xFFF2946B),
    onPrimary = Color(0xFF1D1B16),
    primaryContainer = Color(0xFF4A2215),
    onPrimaryContainer = Color(0xFFFFD8C6),
    secondary = Color(0xFFA8A292),
    onSecondary = Color(0xFF14130F),
    secondaryContainer = Color(0xFF2A2720),
    onSecondaryContainer = Color(0xFFECE7DA),
    tertiary = Color(0xFFE8B85A),
    onTertiary = Color(0xFF1D1B16),
    tertiaryContainer = Color(0xFF3A2E14),
    onTertiaryContainer = Color(0xFFFFE5AF),
    background = Color(0xFF14130F),
    onBackground = Color(0xFFECE7DA),
    surface = Color(0xFF1E1C17),
    onSurface = Color(0xFFECE7DA),
    surfaceVariant = Color(0xFF2A2720),
    onSurfaceVariant = Color(0xFFA8A292),
    surfaceContainerLowest = Color(0xFF14130F),
    surfaceContainerLow = Color(0xFF1A1813),
    surfaceContainer = Color(0xFF1E1C17),
    surfaceContainerHigh = Color(0xFF26231D),
    surfaceContainerHighest = Color(0xFF2F2B24),
    outline = Color(0xFF4C463B),
    outlineVariant = Color(0xFF36322A),
    error = Color(0xFFFF8F86),
    onError = Color(0xFF2A0907),
)

private val AcervoTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 25.sp,
        lineHeight = 31.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 25.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
    ),
)

@Composable
fun AcervoTheme(
    tema: TemaApp,
    translucentWindow: Boolean = false,
    content: @Composable () -> Unit,
) {
    val escuro = when (tema) {
        TemaApp.CLARO -> false
        TemaApp.ESCURO -> true
        TemaApp.SISTEMA -> isSystemInDarkTheme()
    }
    val colors = if (escuro) EscuroColors else ClaroColors

    val view = LocalView.current
    if (!view.isInEditMode && !translucentWindow) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                @Suppress("DEPRECATION")
                window.statusBarColor = colors.background.toArgb()
                @Suppress("DEPRECATION")
                window.navigationBarColor = colors.surface.toArgb()
                val ctrl = WindowCompat.getInsetsController(window, view)
                ctrl.isAppearanceLightStatusBars = !escuro
                ctrl.isAppearanceLightNavigationBars = !escuro
            }
        }
    }

    MaterialTheme(
        colorScheme = colors,
        typography = AcervoTypography,
        content = content,
    )
}
