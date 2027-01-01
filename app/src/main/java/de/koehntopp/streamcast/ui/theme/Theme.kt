package de.koehntopp.streamcast.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import de.koehntopp.streamcast.settings.ThemeMode

// Amber accent, matching the launcher icon and the mockups.
private val AmberLight = Color(0xFF9A4D00)
private val AmberLightContainer = Color(0xFFFFDDBB)
val AmberDark = Color(0xFFFFB866)
private val AmberDarkContainer = Color(0xFF72390A)

// Warm grey ground so the white episode cards stand apart from it.
private val LightColors = lightColorScheme(
    primary = AmberLight,
    onPrimary = Color.White,
    primaryContainer = AmberLightContainer,
    onPrimaryContainer = Color(0xFF301400),
    background = Color(0xFFEEEAE4),
    onBackground = Color(0xFF1C1B1A),
    onSurface = Color(0xFF1C1B1A),
    onSurfaceVariant = Color(0xFF6B6660),
    // Warm greys for dialogs, sheets and tonal buttons instead of the
    // default lavender.
    surface = Color(0xFFF7F5F2),
    surfaceVariant = Color(0xFFE8E2DA),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F4F0),
    surfaceContainer = Color(0xFFF3EFEA),
    surfaceContainerHigh = Color(0xFFF1ECE6),
    surfaceContainerHighest = Color(0xFFEAE4DD),
    secondaryContainer = Color(0xFFF3E3D1),
    onSecondaryContainer = Color(0xFF3A2A1A),
)

private val DarkColors = darkColorScheme(
    primary = AmberDark,
    onPrimary = Color(0xFF4E2700),
    primaryContainer = AmberDarkContainer,
    onPrimaryContainer = Color(0xFFFFDDBB),
    background = Color(0xFF121110),
    onBackground = Color(0xFFF4F1EC),
    onSurface = Color(0xFFF4F1EC),
    onSurfaceVariant = Color(0xFFB8B0A6),
    surface = Color(0xFF121110),
    surfaceVariant = Color(0xFF3A3632),
    surfaceContainerLowest = Color(0xFF0C0B0A),
    surfaceContainerLow = Color(0xFF1A1816),
    surfaceContainer = Color(0xFF1F1D1B),
    surfaceContainerHigh = Color(0xFF292624),
    surfaceContainerHighest = Color(0xFF34302D),
    secondaryContainer = Color(0xFF3D2E1E),
    onSecondaryContainer = Color(0xFFF3E3D1),
)

/**
 * Colours of the episode cards and the glass player, which the Material
 * colour scheme has no slots for.
 */
@Immutable
data class StreamCastTones(
    val isDark: Boolean,
    /** An episode card. */
    val card: Color,
    /** The card of the playing episode, and the current chapter. */
    val playingCard: Color,
    /** Outline of the playing card. */
    val playingOutline: Color,
    /** Hairline around every card, so white covers and cards keep an edge. */
    val hairline: Color,
    /** Colour of the soft shadow under cards and the play button. */
    val shadow: Color,
    /** Tint laid over the blurred list in the player. */
    val glassTint: Color,
    /** Drawn instead of the blur where the device cannot blur. */
    val glassFallback: Color,
)

private val LightTones = StreamCastTones(
    isDark = false,
    card = Color.White,
    playingCard = Color(0xFFFFF4E8),
    playingOutline = AmberLight.copy(alpha = 0.55f),
    hairline = Color.Black.copy(alpha = 0.06f),
    shadow = Color(0xFF3C230A),
    glassTint = Color.White.copy(alpha = 0.7f),
    glassFallback = Color(0xFFF9F7F4).copy(alpha = 0.94f),
)

private val DarkTones = StreamCastTones(
    isDark = true,
    card = Color(0xFF1F1D1B),
    playingCard = Color(0xFF33230F),
    playingOutline = AmberDark.copy(alpha = 0.5f),
    hairline = Color.White.copy(alpha = 0.07f),
    shadow = Color.Black,
    glassTint = Color(0xFF1F1D1B).copy(alpha = 0.7f),
    glassFallback = Color(0xFF1F1D1B).copy(alpha = 0.94f),
)

val LocalStreamCastTones = staticCompositionLocalOf { LightTones }

@Composable
fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.AUTO -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** dark / light / auto, persisted by the caller (ADR 0003). */
@Composable
fun StreamCastTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit,
) {
    val dark = themeMode.isDark()
    CompositionLocalProvider(LocalStreamCastTones provides if (dark) DarkTones else LightTones) {
        MaterialTheme(
            colorScheme = if (dark) DarkColors else LightColors,
            content = content,
        )
    }
}
