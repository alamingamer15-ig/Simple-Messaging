package io.github.alamingamer15_ig.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val VoiceDarkScheme = darkColorScheme(
    primary = Color(0xFF38BDF8),
    onPrimary = Color(0xFF082F49),
    primaryContainer = Color(0xFF1E3A5F),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFF22C55E),
    onSecondary = Color(0xFF052E16),
    background = Color(0xFF0F172A),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF1E293B),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF283548),
    onSurfaceVariant = Color(0xFF94A3B8),
    error = Color(0xFFEF4444),
    onError = Color(0xFFFFFFFF)
)

@Composable
fun P2PVoiceChatTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = VoiceDarkScheme,
        content = content
    )
}
