package com.openfit3.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
fun OpenFitTheme(
    themeMode: ThemeMode,
    amoledDark: Boolean,
    followSystemPalette: Boolean = false,
    content: @Composable () -> Unit,
) {
    val systemInDarkTheme = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        ThemeMode.Auto -> systemInDarkTheme
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }

    val dynamicScheme = if (followSystemPalette) {
        dynamicColorScheme(darkTheme = isDark)
    } else {
        null
    }
    val baseScheme = dynamicScheme ?: if (isDark) darkColorScheme() else lightColorScheme()
    val colorScheme = if (isDark && amoledDark) {
        baseScheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceDim = Color.Black,
            surfaceBright = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color.Black,
            surfaceContainer = Color.Black,
            surfaceContainerHigh = Color.Black,
            surfaceContainerHighest = Color.Black,
        )
    } else {
        baseScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
