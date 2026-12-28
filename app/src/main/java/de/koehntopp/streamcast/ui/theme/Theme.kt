package de.koehntopp.streamcast.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import de.koehntopp.streamcast.settings.ThemeMode

// Amber accent, matching the launcher icon and the mockups.
private val AmberLight = Color(0xFF9A4D00)
private val AmberLightContainer = Color(0xFFFFDDBB)
private val AmberDark = Color(0xFFFFB866)
private val AmberDarkContainer = Color(0xFF72390A)

private val LightColors = lightColorScheme(
    primary = AmberLight,
    onPrimary = Color.White,
    primaryContainer = AmberLightContainer,
    onPrimaryContainer = Color(0xFF301400),
)

private val DarkColors = darkColorScheme(
    primary = AmberDark,
    onPrimary = Color(0xFF4E2700),
    primaryContainer = AmberDarkContainer,
    onPrimaryContainer = Color(0xFFFFDDBB),
)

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
    MaterialTheme(
        colorScheme = if (themeMode.isDark()) DarkColors else LightColors,
        content = content,
    )
}