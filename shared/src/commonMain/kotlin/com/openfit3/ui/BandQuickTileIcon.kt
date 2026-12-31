package com.openfit3.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.ui.graphics.vector.ImageVector
import com.openfit3.band.BandNotificationPreference
import com.openfit3.band.BandQuickTile

/** Compose icon mapping for home-screen quick tiles; domain stays icon-free. */
val BandQuickTile.icon: ImageVector
    get() = when (this) {
        is BandQuickTile.Control -> setting.icon
        is BandQuickTile.NotificationPreference -> when (preference) {
            BandNotificationPreference.MUTE_PHONE_NOTIFICATIONS -> Icons.Default.NotificationsOff
            BandNotificationPreference.SCREEN_OFF_ONLY -> Icons.Default.PhoneAndroid
        }
    }
