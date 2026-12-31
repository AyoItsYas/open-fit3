package com.openfit3.notifications

import androidx.compose.ui.graphics.ImageBitmap

/** A notification channel that can be mirrored to the band. */
data class NotificationChannelOption(
    val id: String,
    val name: String,
)

/** An installed application and its notification channels. */
data class NotificationAppOption(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap?,
    val channels: List<NotificationChannelOption>,
)

/** Loads installed apps and their notification channels off the main thread. */
expect suspend fun loadNotificationApps(): List<NotificationAppOption>

/** Whether the app currently has permission to post notifications. */
expect fun hasNotificationPermission(): Boolean

/** Requests the system notification permission from the current activity. */
expect fun requestNotificationPermission()

/** Whether the app has been granted system notification listener (reading) access. */
expect fun hasNotificationAccess(): Boolean

/** Opens the system screen where the user can grant notification listener access. */
expect fun requestNotificationAccess()

/** Whether the phone display is on and the device is actively in use. */
expect fun isPhoneInUse(): Boolean

/**
 * Enables or disables the Android notification listener component so the system does not
 * bind/wake the app for notification callbacks while the master toggle is off.
 */
expect fun setNotificationSyncActive(active: Boolean)
