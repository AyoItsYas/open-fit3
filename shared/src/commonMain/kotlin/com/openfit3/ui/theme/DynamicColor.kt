package com.openfit3.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable

/**
 * Whether the current platform supports wallpaper-based (Material You) colors.
 */
expect fun isDynamicColorSupported(): Boolean

/**
 * Returns the system dynamic color scheme for the given brightness,
 * or null if the platform does not support it.
 */
@Composable
expect fun dynamicColorScheme(darkTheme: Boolean): ColorScheme?
