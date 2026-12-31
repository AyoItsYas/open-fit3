package com.openfit3.notifications

import com.openfit3.platform.SettingsStorage

/**
 * Persisted notification sync preferences shared by the settings UI and sync pipeline.
 *
 * Apps and channels are enabled by default; only explicitly disabled entries are stored.
 */
data class NotificationSyncSettings(
    val enabled: Boolean = false,
    val allAppsEnabled: Boolean = true,
    val screenOffOnly: Boolean = false,
    val mutePhoneNotifications: Boolean = false,
    val disabledApps: Set<String> = emptySet(),
    val disabledChannels: Set<String> = emptySet(),
) {
    fun isAppEnabled(packageName: String): Boolean =
        allAppsEnabled || packageName !in disabledApps

    /**
     * Returns whether a notification should be forwarded to the band.
     *
     * With "push all app notifications" enabled every app passes. Otherwise only apps
     * explicitly marked disabled in the app selection are filtered out.
     */
    fun shouldSync(packageName: String, @Suppress("UNUSED_PARAMETER") channelId: String? = null): Boolean =
        when {
            !enabled -> false
            allAppsEnabled -> true
            else -> packageName !in disabledApps
        }

    fun withAppEnabled(packageName: String, enabled: Boolean): NotificationSyncSettings =
        copy(
            disabledApps = if (enabled) {
                disabledApps - packageName
            } else {
                disabledApps + packageName
            },
        )

    companion object {
        const val KEY_ENABLED = "notification_sync_enabled"
        const val KEY_ALL_APPS_ENABLED = "notification_sync_all_apps"
        const val KEY_SCREEN_OFF_ONLY = "notification_sync_screen_off_only"
        const val KEY_MUTE_PHONE_NOTIFICATIONS = "notification_mute_phone_notifications"
        const val KEY_DISABLED_APPS = "notification_sync_disabled_apps"
        const val KEY_DISABLED_CHANNELS = "notification_sync_disabled_channels"

        fun load(storage: SettingsStorage): NotificationSyncSettings =
            NotificationSyncSettings(
                enabled = storage.getString(KEY_ENABLED).toBoolean(),
                allAppsEnabled = storage.getString(KEY_ALL_APPS_ENABLED)?.toBoolean() ?: true,
                screenOffOnly = storage.getString(KEY_SCREEN_OFF_ONLY).toBoolean(),
                mutePhoneNotifications = storage.getString(KEY_MUTE_PHONE_NOTIFICATIONS).toBoolean(),
                disabledApps = parseStoredSet(storage.getString(KEY_DISABLED_APPS)),
                disabledChannels = parseStoredSet(storage.getString(KEY_DISABLED_CHANNELS)),
            )

        fun save(storage: SettingsStorage, settings: NotificationSyncSettings) {
            storage.putString(KEY_ENABLED, settings.enabled.toString())
            storage.putString(KEY_ALL_APPS_ENABLED, settings.allAppsEnabled.toString())
            storage.putString(KEY_SCREEN_OFF_ONLY, settings.screenOffOnly.toString())
            storage.putString(
                KEY_MUTE_PHONE_NOTIFICATIONS,
                settings.mutePhoneNotifications.toString(),
            )
            storage.putString(KEY_DISABLED_APPS, serializeStoredSet(settings.disabledApps))
            storage.putString(
                KEY_DISABLED_CHANNELS,
                serializeStoredSet(settings.disabledChannels),
            )
        }

        private fun parseStoredSet(value: String?): Set<String> =
            value?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()
                .orEmpty()

        private fun serializeStoredSet(values: Set<String>): String =
            values.sorted().joinToString(",")
    }
}
