package com.openfit3.platform

import android.content.ContentResolver
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

private const val NAVIGATION_MODE = "navigation_mode"
private const val NAVIGATION_MODE_GESTURE = 2

@Composable
actual fun rememberIsGestureNavigation(): Boolean {
    val resolver = LocalContext.current.contentResolver
    var isGestureNavigation by remember {
        mutableStateOf(resolver.isGestureNavigationEnabled())
    }

    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                isGestureNavigation = resolver.isGestureNavigationEnabled()
            }
        }
        resolver.registerContentObserver(
            Settings.Secure.getUriFor(NAVIGATION_MODE),
            false,
            observer,
        )
        isGestureNavigation = resolver.isGestureNavigationEnabled()

        onDispose {
            resolver.unregisterContentObserver(observer)
        }
    }

    return isGestureNavigation
}

private fun ContentResolver.isGestureNavigationEnabled(): Boolean = runCatching {
    Settings.Secure.getInt(this, NAVIGATION_MODE, 0) == NAVIGATION_MODE_GESTURE
}.getOrDefault(false)
