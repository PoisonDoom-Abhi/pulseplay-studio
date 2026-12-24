package com.pulseplay.studio.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.pulseplay.studio.data.ThemeAccent

val BgDark = Color(0xFF09090D)
val SurfaceDark = Color(0xFF141420)
val SurfaceVariantDark = Color(0xFF1E1E2E)
val TextPrimary = Color(0xFFF6F6FB)
val TextMuted = Color(0xFF9898B4)

// Dynamic accent colors updated by PulsePlayTheme
var AccentPink = Color(0xFFFF2D55)
    private set
var AccentPurple = Color(0xFF9B5CFF)
    private set

@Composable
fun PulsePlayTheme(
    accent: ThemeAccent = ThemeAccent.ROSE,
    content: @Composable () -> Unit
) {
    AccentPink = Color(accent.primaryHex)
    AccentPurple = Color(accent.secondaryHex)

    val scheme = darkColorScheme(
        primary = AccentPink,
        secondary = AccentPurple,
        background = BgDark,
        surface = SurfaceDark,
        surfaceVariant = SurfaceVariantDark,
        onPrimary = Color.White,
        onSecondary = Color.White,
        onBackground = TextPrimary,
        onSurface = TextPrimary,
        onSurfaceVariant = TextMuted
    )

    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalContentColor provides TextPrimary) {
            content()
        }
    }
}
