package com.openfit3.band

import com.openfit3.notifications.NotificationSyncSettings
import com.openfit3.protocol.codec.SettingsCodec

/** Notification-sync preferences that can be pinned as home-screen quick tiles. */
enum class BandNotificationPreference(
    val label: String,
    val description: String,
) {
    MUTE_PHONE_NOTIFICATIONS(
        "Mute notifications on the phone",
        "Silence phone notifications when delivered to the watch",
    ),
    SCREEN_OFF_ONLY(
        "Only when phone is not in use",
        "Only mirror notifications while the phone is not in use",
    );

    fun isEnabled(settings: NotificationSyncSettings): Boolean = when (this) {
        MUTE_PHONE_NOTIFICATIONS -> settings.mutePhoneNotifications
        SCREEN_OFF_ONLY -> settings.screenOffOnly
    }

    fun withEnabled(
        settings: NotificationSyncSettings,
        enabled: Boolean,
    ): NotificationSyncSettings = when (this) {
        MUTE_PHONE_NOTIFICATIONS -> settings.copy(mutePhoneNotifications = enabled)
        SCREEN_OFF_ONLY -> settings.copy(screenOffOnly = enabled)
    }
}

/** A tile shown in the home-screen quick-settings grid. */
sealed interface BandQuickTile {
    val label: String
    val description: String
    val storageKey: String

    data class Control(val setting: BandSetting) : BandQuickTile {
        override val label: String get() = setting.label
        override val description: String get() = setting.description
        override val storageKey: String get() = setting.name
    }

    data class NotificationPreference(val preference: BandNotificationPreference) : BandQuickTile {
        override val label: String get() = preference.label
        override val description: String get() = preference.description
        override val storageKey: String get() = "notification:${preference.name}"
    }

    companion object {
        val DEFAULT_QUICK_TILES: List<BandQuickTile> =
            BandSetting.DEFAULT_QUICK_SETTINGS.map(::Control)

        fun all(): List<BandQuickTile> =
            BandSetting.entries.map(::Control) +
                BandNotificationPreference.entries.map(::NotificationPreference)

        fun parseStorageKey(key: String): BandQuickTile? {
            BandSetting.entries.firstOrNull { it.name == key }?.let { return Control(it) }
            if (!key.startsWith(NOTIFICATION_PREFIX)) return null
            val name = key.removePrefix(NOTIFICATION_PREFIX)
            return BandNotificationPreference.entries.firstOrNull { it.name == name }
                ?.let(::NotificationPreference)
        }

        fun parseStored(value: String?): List<BandQuickTile> {
            if (value == null) return DEFAULT_QUICK_TILES
            return value.split(',')
                .mapNotNull(::parseStorageKey)
                .distinct()
        }

        fun serialize(tiles: List<BandQuickTile>): String =
            tiles.joinToString(",") { it.storageKey }

        private const val NOTIFICATION_PREFIX = "notification:"
    }
}

fun BandQuickTile.isEnabled(
    watchSettings: SettingsCodec.State,
    notificationSettings: NotificationSyncSettings,
): Boolean = when (this) {
    is BandQuickTile.Control -> setting.isEnabled(watchSettings)
    is BandQuickTile.NotificationPreference -> preference.isEnabled(notificationSettings)
}

fun BandCommandBindings.setNotificationPreference(
    preference: BandNotificationPreference,
    enabled: Boolean,
) {
    when (preference) {
        BandNotificationPreference.MUTE_PHONE_NOTIFICATIONS ->
            setNotificationMutePhoneNotifications(enabled)
        BandNotificationPreference.SCREEN_OFF_ONLY ->
            setNotificationScreenOffOnly(enabled)
    }
}
