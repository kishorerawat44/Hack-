package com.wifisentinel.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val SentinelColors = darkColorScheme(
    primary = Color(0xFF4DE0B2),
    onPrimary = Color(0xFF06251C),
    secondary = Color(0xFF92D8C4),
    onSecondary = Color(0xFF0C2B23),
    background = Color(0xFF101B21),
    onBackground = Color(0xFFEAF4F2),
    surface = Color(0xFF18262D),
    onSurface = Color(0xFFEAF4F2),
    surfaceVariant = Color(0xFF20343B),
    onSurfaceVariant = Color(0xFFA9BCBC),
    error = Color(0xFFFF8585),
    outline = Color(0xFF3A5056)
)

@Composable
fun SentinelTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = SentinelColors, content = content)
}
