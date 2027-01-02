package com.signalbox.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.signalbox.app.ui.components.LocalTapOrigin
import com.signalbox.app.ui.components.TapOrigin
import com.signalbox.app.ui.components.rememberReducedMotion

/**
 * Shared design tokens for SignalBox's light, breathable modern surface hierarchy.
 */
object SignalBoxPalette {
    val CanvasBackground = Color(0xFFF1F5FA)
    val CardSurface = Color(0xFFFFFFFF)
    val GlassSurface = Color(0xCCFFFFFF)
    val GlassMutedSurface = Color(0xDDF7FAFF)
    val CardMutedSurface = Color(0xFFF6F8FC)
    val CardBorder = Color(0xFFE3E8F2)
    val GlassBorderBottom = Color(0x80CBD5E1)
    val SoftShadowTint = Color(0xFF9AA7BE)

    val AmbientTopStart = Color(0xFFFFF0DE)
    val AmbientTopEnd = Color(0xFFACD7FF)
    val AmbientBottom = Color(0xFFD4E9FF)

    val InkPrimary = Color(0xFF102449)
    val InkSecondary = Color(0xFF3A506E)
    val InkMuted = Color(0xFF546581)

    val SignalOrange = Color(0xFFF65D22)
    val Ocean = Color(0xFF164EAD)

    val StatusConnected = Color(0xFF007665)
    val StatusConnectedSoft = Color(0xFFE3F7F2)
}

private val SignalBoxLightColorScheme = lightColorScheme(
    primary = Color(0xFF154FA9),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE6EEFF),
    onPrimaryContainer = Color(0xFF1E3784),
    secondary = Color(0xFF0E7C7B),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDEF5F2),
    onSecondaryContainer = Color(0xFF0F4C4B),
    tertiary = Color(0xFFB45309),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFEF1D6),
    onTertiaryContainer = Color(0xFF78350F),
    error = Color(0xFFB83326),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE9E2),
    onErrorContainer = Color(0xFF8C1D35),
    background = SignalBoxPalette.CanvasBackground,
    onBackground = SignalBoxPalette.InkPrimary,
    surface = SignalBoxPalette.CardSurface,
    onSurface = SignalBoxPalette.InkPrimary,
    surfaceVariant = Color(0xFFE5EAF2),
    onSurfaceVariant = SignalBoxPalette.InkSecondary,
    surfaceContainerLowest = SignalBoxPalette.CardSurface,
    surfaceContainerLow = SignalBoxPalette.CardMutedSurface,
    surfaceContainer = SignalBoxPalette.CanvasBackground,
    surfaceContainerHigh = Color(0xFFE5EAF2),
    surfaceContainerHighest = Color(0xFFDCE3EE),
    outline = Color(0xFFCBD4E1),
    outlineVariant = SignalBoxPalette.CardBorder
)

private val SignalBoxShapes = Shapes(
    extraSmall = RoundedCornerShape(14.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

internal val LocalReducedMotion = staticCompositionLocalOf { false }

@Composable
fun SignalBoxTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalReducedMotion provides rememberReducedMotion(),
        LocalTapOrigin provides remember { TapOrigin() }
    ) {
        MaterialTheme(colorScheme = SignalBoxLightColorScheme, shapes = SignalBoxShapes, content = content)
    }
}
