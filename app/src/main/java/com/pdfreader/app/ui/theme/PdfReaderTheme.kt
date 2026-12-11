package com.pdfreader.app.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    primary = Color(0xFF1B4965),
    secondary = Color(0xFF62929E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF9FC6D6),
    secondary = Color(0xFF62929E),
)

@Composable
fun PdfReaderTheme(
    useDarkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (useDarkTheme) DarkColors else LightColors
    // Status-bar-contrast fix: the status bar overlaps this app's own top bar (edge-to-edge
    // on targetSdk 35+), whose background follows this same theme switch — a light top bar
    // needs dark icons/clock for contrast, a dark one needs light icons. Unset, the system
    // default left them light-on-light in the (far more common) light theme. Re-applied via
    // SideEffect whenever the theme flips so it tracks both orientations and a live
    // light/dark switch, not just the value at first composition.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !useDarkTheme
            }
        }
    }
    MaterialTheme(colorScheme = colors, content = content)
}
