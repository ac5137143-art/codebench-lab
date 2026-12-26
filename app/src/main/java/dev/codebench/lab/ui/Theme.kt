package dev.codebench.lab.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF5CC8FF),
    onPrimary = Color(0xFF00243A),
    secondary = Color(0xFFFFC857),
    onSecondary = Color(0xFF3A2A00),
    tertiary = Color(0xFF9BE7A8),
    background = Color(0xFF0B1220),
    onBackground = Color(0xFFE3E8F0),
    surface = Color(0xFF111A2B),
    onSurface = Color(0xFFE3E8F0),
    surfaceVariant = Color(0xFF1B2638),
    onSurfaceVariant = Color(0xFFB6C2D6),
    outline = Color(0xFF3A4A62),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF00668C),
    secondary = Color(0xFF7A5600),
    tertiary = Color(0xFF006B3C),
)

@Composable
fun CodeBenchTheme(useDark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (useDark) DarkColors else LightColors, content = content)
}
