package com.openfit3

import android.app.Application
import android.app.UiModeManager
import com.openfit3.ui.theme.ThemeMode
import com.openfit3.band.watchface.initWatchFacePhoneStore
import com.openfit3.platform.getSettingsStorage
import com.openfit3.platform.initBackgroundWakeLock
import com.openfit3.platform.initSettingsStorage

/**
 * Applies the stored theme to the application's resource night mode before the splash
 * screen and activity are created so the launch splash follows the app theme.
 */
class OpenFitApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        initSettingsStorage(applicationContext)
        initBackgroundWakeLock(applicationContext)
        initWatchFacePhoneStore(applicationContext)
        val themeMode = ThemeMode.fromStorage(
            getSettingsStorage().getString(KEY_THEME_MODE),
        )
        val nightMode = when (themeMode) {
            ThemeMode.Auto -> UiModeManager.MODE_NIGHT_AUTO
            ThemeMode.Light -> UiModeManager.MODE_NIGHT_NO
            ThemeMode.Dark -> UiModeManager.MODE_NIGHT_YES
        }
        getSystemService(UiModeManager::class.java)?.setApplicationNightMode(nightMode)
    }
}
