package com.openfit3.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Aod
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SmartButton
import androidx.compose.material.icons.filled.TheaterComedy
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Watch
import androidx.compose.ui.graphics.vector.ImageVector
import com.openfit3.band.BandSetting

/** Compose icon mapping kept in the UI layer so [BandSetting] stays domain-only. */
val BandSetting.icon: ImageVector
    get() = when (this) {
        BandSetting.AUTO_BRIGHTNESS -> Icons.Default.BrightnessAuto
        BandSetting.ALWAYS_ON_DISPLAY -> Icons.Default.Aod
        BandSetting.RAISE_TO_WAKE -> Icons.Default.ScreenRotation
        BandSetting.SLEEP_MODE -> Icons.Default.Bedtime
        BandSetting.TOUCH_TO_WAKE -> Icons.Default.TouchApp
        BandSetting.AUTO_MEDIA_CONTROL -> Icons.Default.MusicNote
        BandSetting.VIBRATION -> Icons.Default.Vibration
        BandSetting.THEATRE_MODE -> Icons.Default.TheaterComedy
        BandSetting.RIGHT_WRIST -> Icons.Default.Watch
        BandSetting.BUTTON_ON_RIGHT -> Icons.Default.SmartButton
    }
