package pt.felipe.compras.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import pt.felipe.compras.R

/** "Aisle sign" palette: porcelain ground, navy ink, shelf-label yellow for prices. */
@Immutable
data class Palette(
    val bg: Color, val surface: Color, val ink: Color, val muted: Color, val line: Color,
    val tag: Color, val tagInk: Color, val act: Color, val actInk: Color, val ok: Color, val danger: Color, val warn: Color,
)

val Light = Palette(
    bg = Color(0xFFF2F4F6), surface = Color.White, ink = Color(0xFF13202E), muted = Color(0xFF5B6977),
    line = Color(0xFFDDE3E9), tag = Color(0xFFFFD43B), tagInk = Color(0xFF13202E), act = Color(0xFF1E4FD8),
    actInk = Color.White, ok = Color(0xFF128A5C), danger = Color(0xFFC3283A), warn = Color(0xFFB45A00),
)
val Dark = Palette(
    bg = Color(0xFF0D1218), surface = Color(0xFF161E28), ink = Color(0xFFE7EDF3), muted = Color(0xFF8E9BA8),
    line = Color(0xFF253140), tag = Color(0xFFF6CB2F), tagInk = Color(0xFF13202E), act = Color(0xFF6E8FFF),
    actInk = Color(0xFF0D1218), ok = Color(0xFF3CC48A), danger = Color(0xFFFF6B7A), warn = Color(0xFFF0A040),
)

val LocalPalette = staticCompositionLocalOf { Light }

@OptIn(ExperimentalTextApi::class)
private fun body(weight: Int) = Font(
    R.font.schibsted_grotesk, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

@OptIn(ExperimentalTextApi::class)
val Body = FontFamily(body(400), body(500), body(700))
val Display = FontFamily(
    Font(R.font.barlow_condensed_semibold, FontWeight.SemiBold),
    Font(R.font.barlow_condensed_extrabold, FontWeight.ExtraBold),
)

@Composable
fun ComprasTheme(content: @Composable () -> Unit) {
    val p = if (isSystemInDarkTheme()) Dark else Light
    val scheme = if (p == Dark) darkColorScheme(
        primary = p.act, onPrimary = p.actInk, background = p.bg, surface = p.surface, onSurface = p.ink,
        onBackground = p.ink, surfaceVariant = p.bg, onSurfaceVariant = p.muted, outline = p.line, error = p.danger,
        surfaceContainerLow = p.surface, surfaceContainer = p.surface, surfaceContainerHigh = p.surface,
    ) else lightColorScheme(
        primary = p.act, onPrimary = p.actInk, background = p.bg, surface = p.surface, onSurface = p.ink,
        onBackground = p.ink, surfaceVariant = p.bg, onSurfaceVariant = p.muted, outline = p.line, error = p.danger,
        surfaceContainerLow = p.surface, surfaceContainer = p.surface, surfaceContainerHigh = p.surface,
    )
    val base = MaterialTheme.typography
    val typography = base.copy(
        bodyLarge = base.bodyLarge.copy(fontFamily = Body), bodyMedium = base.bodyMedium.copy(fontFamily = Body),
        bodySmall = base.bodySmall.copy(fontFamily = Body), labelLarge = base.labelLarge.copy(fontFamily = Body),
        labelMedium = base.labelMedium.copy(fontFamily = Body), titleMedium = base.titleMedium.copy(fontFamily = Body),
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = typography, content = content)
    }
}
