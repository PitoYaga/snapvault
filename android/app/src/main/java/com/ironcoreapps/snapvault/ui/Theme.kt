package com.ironcoreapps.snapvault.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Dark palette. */
object Palette {
    val background = Color(0xFF12141C)
    val card = Color(0xFF1D2130)
    val accent = Color(0xFF7C9CFF)
    val amber = Color(0xFFF2A541)
    val green = Color(0xFF7BD389)
    val red = Color(0xFFFF6B6B)
    val text = Color(0xFFEDEFF7)
    val muted = Color(0xFF9AA3B8)
}

@Composable
fun SnapvaultTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.accent,
            onPrimary = Palette.background,
            secondary = Palette.amber,
            background = Palette.background,
            surface = Palette.card,
            onBackground = Palette.text,
            onSurface = Palette.text,
        ),
        content = content,
    )
}
