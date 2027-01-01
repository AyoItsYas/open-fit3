package com.openfit3.database

import com.openfit3.band.BandSetting
import com.openfit3.notifications.NotificationSyncSettings
import com.openfit3.protocol.codec.SettingsCodec

const val BAND_PROFILE_DEFAULT_ID = "default"
const val BAND_PROFILE_DEFAULT_NAME = "Default"
const val BAND_PROFILE_DEFAULT_DESCRIPTION = "Your everyday goto band settings"

/** Only quick-tile-configurable band settings are stored in a profile. */
val BAND_PROFILE_SETTINGS: List<BandSetting> = listOf(
    BandSetting.AUTO_BRIGHTNESS,
    BandSetting.ALWAYS_ON_DISPLAY,
    BandSetting.RAISE_TO_WAKE,
    BandSetting.SLEEP_MODE,
    BandSetting.TOUCH_TO_WAKE,
    BandSetting.AUTO_MEDIA_CONTROL,
    BandSetting.VIBRATION,
    BandSetting.THEATRE_MODE,
    BandSetting.RIGHT_WRIST,
    BandSetting.BUTTON_ON_RIGHT,
)

fun whitelistedBandProfileSettings(
    settings: Map<BandSetting, Boolean>,
): Map<BandSetting, Boolean> = BAND_PROFILE_SETTINGS
    .mapNotNull { setting -> settings[setting]?.let { setting to it } }
    .toMap()

fun captureBandProfileSettings(state: SettingsCodec.State): Map<BandSetting, Boolean> =
    BAND_PROFILE_SETTINGS.associateWith { setting -> setting.isEnabled(state) }

data class BandProfileNotificationSettings(
    val enabled: Boolean? = null,
    val allAppsEnabled: Boolean? = null,
    val screenOffOnly: Boolean? = null,
    val mutePhoneNotifications: Boolean? = null,
    val disabledApps: Set<String>? = null,
) {
    val presentFieldCount: Int
        get() = listOf(
            enabled,
            allAppsEnabled,
            screenOffOnly,
            mutePhoneNotifications,
            disabledApps,
        ).count { it != null }
}

fun captureBandProfileNotificationSettings(
    settings: NotificationSyncSettings,
): BandProfileNotificationSettings = BandProfileNotificationSettings(
    enabled = settings.enabled,
    allAppsEnabled = settings.allAppsEnabled,
    screenOffOnly = settings.screenOffOnly,
    mutePhoneNotifications = settings.mutePhoneNotifications,
    disabledApps = settings.disabledApps,
)

data class BandProfile(
    val profileId: String,
    val name: String,
    val description: String? = null,
    val isDefault: Boolean,
    val settings: Map<BandSetting, Boolean>,
    val notificationSettings: BandProfileNotificationSettings =
        BandProfileNotificationSettings(),
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

data class BandProfileApplyResult(
    val success: Boolean,
    val applied: List<BandSetting> = emptyList(),
    val skipped: List<BandSetting> = emptyList(),
    val failed: List<BandSetting> = emptyList(),
    val appliedNotificationSettings: List<String> = emptyList(),
    val skippedNotificationSettings: List<String> = emptyList(),
    val failedNotificationSettings: List<String> = emptyList(),
    val error: String? = null,
)
