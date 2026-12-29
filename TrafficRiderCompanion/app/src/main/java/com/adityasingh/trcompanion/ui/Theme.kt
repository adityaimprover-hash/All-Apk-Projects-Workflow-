package com.adityasingh.trcompanion.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val TrColors = darkColorScheme(
    primary = Color(0xFFFFB300),
    onPrimary = Color(0xFF231800),
    primaryContainer = Color(0xFF3A2C00),
    onPrimaryContainer = Color(0xFFFFE0A3),
    secondary = Color(0xFF7FD1FF),
    onSecondary = Color(0xFF00344A),
    background = Color(0xFF0E1116),
    onBackground = Color(0xFFE6EAF0),
    surface = Color(0xFF151A22),
    onSurface = Color(0xFFE6EAF0),
    surfaceVariant = Color(0xFF1E2530),
    onSurfaceVariant = Color(0xFF9AA6B8),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF3A0000),
    outline = Color(0xFF33404F)
)

@Composable
fun TrTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = TrColors, typography = Typography(), content = content)
}
