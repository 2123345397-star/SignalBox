package com.signalbox.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Shared design tokens for SignalBox's light, breathable modern surface hierarchy.
 */
object SignalBoxPalette {
    val CanvasBackground = Color(0xFFEEF1F6)
    val CardSurface = Color(0xFFFFFFFF)
    val GlassSurface = Color(0xC7FFFFFF) // ~78% translucent Apple frosted glass
    val GlassMutedSurface = Color(0x99F8FAFF) // ~60% muted glass
    val CardMutedSurface = Color(0xFFF6F8FC)
    val CardBorder = Color(0xFFE3E8F2)
    val CardHighlightBorder = Color(0xFFFFFFFF)
    val GlassBorderBottom = Color(0x80CBD5E1)
    val SoftShadowTint = Color(0xFF9AA7BE)

    val AmbientTopStart = Color(0xFFDCEBFF)
    val AmbientTopEnd = Color(0xFFEDE2FF)
    val AmbientBottom = Color(0xFFE0F4F2)

    val InkPrimary = Color(0xFF182032)
    val InkSecondary = Color(0xFF4A5568)
    val InkMuted = Color(0xFF6B778D)

    val MeshBase = Color(0xFFF7F8FD)
    val MeshPink = Color(0xFFFAD1E6)
    val MeshLavender = Color(0xFFDCCBFF)
    val MeshBlue = Color(0xFFC2E0FF)

    val NeumorphicLightShadow = Color(0xFFFFFFFF)
    val NeumorphicDarkShadow = Color(0xFFCDD5E2)
    val NeumorphicInnerDark = Color(0xFFBFC9D9)
    val NeumorphicPressedTint = Color(0xFFE5EAF2)

    val StatusConnected = Color(0xFF0E9F7F)
    val StatusConnectedSoft = Color(0xFFE3F7F2)
    val StatusIdle = Color(0xFF94A3B8)
}

private val SignalBoxLightColorScheme = lightColorScheme(
    primary = Color(0xFF3154D1),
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
    error = Color(0xFFD9304E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFDE9ED),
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

@Composable
fun SignalBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SignalBoxLightColorScheme,
        content = content
    )
}
