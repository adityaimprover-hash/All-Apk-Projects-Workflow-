package com.offline.musicplayer.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val MinimalDarkColors = darkColorScheme(
    primary = Color(0xFF90CAF9),
    onPrimary = Color(0xFF0A1929),
    surface = Color(0xFF121417),
    background = Color(0xFF121417),
    surfaceVariant = Color(0xFF1E2228),
    onSurface = Color(0xFFF1F3F5),
    onSurfaceVariant = Color(0xFFA0A8B2)
)

private val MinimalLightColors = lightColorScheme(
    primary = Color(0xFF1565C0),
    onPrimary = Color.White,
    surface = Color(0xFFFAFAFA),
    background = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFFECEFF3),
    onSurface = Color(0xFF1A1D21),
    onSurfaceVariant = Color(0xFF5A626E)
)

@Composable
fun MinimalTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
    val colors = if (useDark) MinimalDarkColors else MinimalLightColors
    MaterialTheme(
        colorScheme = colors,
        content = content
    )
}
