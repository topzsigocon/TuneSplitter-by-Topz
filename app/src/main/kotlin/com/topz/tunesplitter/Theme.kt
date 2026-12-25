package com.topz.tunesplitter

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkBlue = Color(0xFF0B1F4D)
private val Gold = Color(0xFFD4AF37)

private val Light = lightColorScheme(
    primary = DarkBlue,
    onPrimary = Gold,
    secondary = Color(0xFF7A5F00),
    secondaryContainer = Color(0xFFF1E4B3),
    background = Color(0xFFFAFAFD),
    surface = Color(0xFFFAFAFD),
    onSurface = DarkBlue,
    onBackground = DarkBlue,
    surfaceContainerHighest = Color(0xFFE7EAF4),
)

private val Dark = darkColorScheme(
    primary = Gold,
    onPrimary = DarkBlue,
    secondary = Gold,
    secondaryContainer = Color(0xFF2A3A6B),
    background = Color(0xFF08112B),
    surface = Color(0xFF08112B),
    onSurface = Color(0xFFF1F2F8),
    onBackground = Color(0xFFF1F2F8),
    surfaceContainerHighest = Color(0xFF15244F),
)

@Composable
fun TuneSplitterTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}
