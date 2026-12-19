package com.scoped.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Scoped's palette: graphite surfaces with a single amber accent, like an instrument panel. */
internal object Ink {
    val Bg = Color(0xFF0C1015)
    val Surface = Color(0xFF141A21)
    val SurfaceHigh = Color(0xFF1B232C)
    val SurfaceTop = Color(0xFF242E3A)
    val Outline = Color(0xFF2A3541)
    val Text = Color(0xFFEBF0F6)
    val Muted = Color(0xFF8E9BAB)
    val Accent = Color(0xFFFFB020)
    val AccentDim = Color(0x33FFB020)
    val OnAccent = Color(0xFF1A1200)
    val Danger = Color(0xFFFF6B6B)
    val Ok = Color(0xFF5BD68A)
}

@Composable
fun ScopedTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Ink.Accent,
            onPrimary = Ink.OnAccent,
            background = Ink.Bg,
            onBackground = Ink.Text,
            surface = Ink.Surface,
            onSurface = Ink.Text,
            surfaceVariant = Ink.SurfaceHigh,
            onSurfaceVariant = Ink.Muted,
            secondary = Ink.Muted,
            outline = Ink.Outline,
            error = Ink.Danger
        ),
        content = content
    )
}
