package com.willian.nextdownload.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.willian.nextdownload.data.Prefs

val Coral = Color(0xFFB8341F)

private val Light = lightColorScheme(
    primary = Coral, onPrimary = Color.White,
    primaryContainer = Color(0xFFF9DDD7), onPrimaryContainer = Color(0xFF3D0D05),
    secondaryContainer = Color(0xFFF9DDD7), onSecondaryContainer = Color(0xFF3D0D05),
    background = Color(0xFFFBF6F4), onBackground = Color(0xFF231A19),
    surface = Color(0xFFFBF6F4), onSurface = Color(0xFF231A19),
    surfaceVariant = Color(0xFFFFFFFF), onSurfaceVariant = Color(0xFF6B5B58),
    surfaceContainer = Color(0xFFFFFFFF), surfaceContainerHigh = Color(0xFFFFFFFF),
    outline = Color(0xFFCDBDB8), outlineVariant = Color(0xFFE6DAD6),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFFF7A63), onPrimary = Color(0xFF220B06),
    primaryContainer = Color(0xFF52211A), onPrimaryContainer = Color(0xFFFFDAD3),
    secondaryContainer = Color(0xFF52211A), onSecondaryContainer = Color(0xFFFFDAD3),
    background = Color(0xFF0E0B0C), onBackground = Color(0xFFF4ECEA),
    surface = Color(0xFF0E0B0C), onSurface = Color(0xFFF4ECEA),
    surfaceVariant = Color(0xFF1B1617), onSurfaceVariant = Color(0xFFAC9E9B),
    surfaceContainer = Color(0xFF1B1617), surfaceContainerHigh = Color(0xFF241D1E),
    outline = Color(0xFF4A3D40), outlineVariant = Color(0xFF332A2C),
    error = Color(0xFFFF8A80),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = when (Prefs.theme) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val view = LocalView.current
    SideEffect {
        val window = (view.context as Activity).window
        val colors = if (dark) Dark else Light
        @Suppress("DEPRECATION")
        window.statusBarColor = colors.background.toArgb()
        @Suppress("DEPRECATION")
        window.navigationBarColor = colors.surfaceContainer.toArgb()
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
