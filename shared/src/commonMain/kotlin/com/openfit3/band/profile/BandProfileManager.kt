package com.openfit3.band.profile

import com.openfit3.band.BandCommandBindings
import com.openfit3.band.BandSetting
import com.openfit3.database.BAND_PROFILE_DEFAULT_DESCRIPTION
import com.openfit3.database.BAND_PROFILE_DEFAULT_ID
import com.openfit3.database.BAND_PROFILE_DEFAULT_NAME
import com.openfit3.database.BAND_PROFILE_SETTINGS
import com.openfit3.database.BandProfile
import com.openfit3.database.BandProfileApplyResult
import com.openfit3.database.BandProfileNotificationSettings
import com.openfit3.database.BandProfileRow
import com.openfit3.database.BandProfileStore
import com.openfit3.database.BandProfileSummary
import com.openfit3.database.captureBandProfileNotificationSettings
import com.openfit3.database.captureBandProfileSettings
import com.openfit3.database.whitelistedBandProfileSettings
import com.openfit3.health.currentEpochMillis
import com.openfit3.notifications.NotificationSyncSettings
import com.openfit3.protocol.codec.SettingsCodec
import kotlin.random.Random

/**
 * Host-side band profile orchestration. Profiles are global for the app's single watch, store
 * only whitelisted quick-tile band settings, and apply settings one by one through the existing
 * band command handlers.
 */
class BandProfileManager(
    private val profiles: BandProfileStore,
    private val commands: BandCommandBindings,
    private val currentSettings: () -> SettingsCodec.State,
    private val currentNotificationSettings: () -> NotificationSyncSettings = { NotificationSyncSettings() },
    private val applyNotificationSettings: (NotificationSyncSettings) -> Unit = {},
    private val canApply: () -> Boolean = { true },
    private val activeProfileId: () -> String? = { null },
    private val setActiveProfileId: (String?) -> Unit = {},
    private val nowMillis: () -> Long = { currentEpochMillis() },
) {
    fun listProfiles(): List<BandProfileSummary> {
        ensureDefaultProfile()
        return profiles.listBandProfiles().map { row ->
            BandProfileSummary(
                profileId = row.profileId,
                name = row.name,
                description = row.description,
                isDefault = row.isDefault,
                settingCount = row.settingsMap().size + row.notificationSettings().presentFieldCount,
                updatedAtMs = row.updatedAtMs,
            )
        }
    }

    fun getProfile(profileId: String): BandProfile? {
        if (profileId == BAND_PROFILE_DEFAULT_ID) ensureDefaultProfile()
        return profiles.readBandProfile(profileId)?.toProfile()
    }

    fun ensureDefaultProfile(
        seedSettings: Map<BandSetting, Boolean>? = null,
        seedNotificationSettings: BandProfileNotificationSettings? = null,
    ): BandProfile? {
        val existing = profiles.readBandProfile(BAND_PROFILE_DEFAULT_ID)
        if (existing != null) {
            val needsDescription = existing.isDefault && existing.description.isNullOrBlank()
            val existingNotifications = existing.notificationSettings()
            val needsNotifications = existing.isDefault && existingNotifications.presentFieldCount == 0
            if (needsDescription || needsNotifications) {
                val updated = existing.copy(
                    description = if (needsDescription) {
                        BAND_PROFILE_DEFAULT_DESCRIPTION
                    } else {
                        existing.description
                    },
                    notificationEnabled = if (needsNotifications) {
                        currentNotificationSettings().enabled
                    } else {
                        existing.notificationEnabled
                    },
                    notificationAllAppsEnabled = if (needsNotifications) {
                        currentNotificationSettings().allAppsEnabled
                    } else {
                        existing.notificationAllAppsEnabled
                    },
                    notificationScreenOffOnly = if (needsNotifications) {
                        currentNotificationSettings().screenOffOnly
                    } else {
                        existing.notificationScreenOffOnly
                    },
                    notificationMutePhoneNotifications = if (needsNotifications) {
                        currentNotificationSettings().mutePhoneNotifications
                    } else {
                        existing.notificationMutePhoneNotifications
                    },
                    notificationDisabledApps = if (needsNotifications) {
                        serializeDisabledApps(currentNotificationSettings().disabledApps)
                    } else {
                        existing.notificationDisabledApps
                    },
                )
                profiles.upsertBandProfile(updated)
                return updated.toProfile()
            }
            return existing.toProfile()
        }
        val now = nowMillis()
        val settings = whitelistedBandProfileSettings(
            seedSettings ?: captureBandProfileSettings(currentSettings()),
        )
        val notificationSettings = seedNotificationSettings
            ?: captureBandProfileNotificationSettings(currentNotificationSettings())
        val row = profileRow(
            profileId = BAND_PROFILE_DEFAULT_ID,
            name = BAND_PROFILE_DEFAULT_NAME,
            description = BAND_PROFILE_DEFAULT_DESCRIPTION,
            isDefault = true,
            settings = settings,
            notificationSettings = notificationSettings,
            createdAtMs = now,
            updatedAtMs = now,
        )
        profiles.upsertBandProfile(row)
        return row.toProfile()
    }

    fun createProfile(
        name: String,
        description: String? = null,
        settings: Map<BandSetting, Boolean> = captureBandProfileSettings(currentSettings()),
        notificationSettings: BandProfileNotificationSettings =
            captureBandProfileNotificationSettings(currentNotificationSettings()),
    ): BandProfile? {
        ensureDefaultProfile()
        val cleanedName = name.trim().ifBlank { return null }
        val cleanedDescription = description?.trim()?.takeIf { it.isNotBlank() }
        val now = nowMillis()
        val profileId = generateProfileId()
        val row = profileRow(
            profileId = profileId,
            name = cleanedName,
            description = cleanedDescription,
            isDefault = false,
            settings = whitelistedBandProfileSettings(settings),
            notificationSettings = notificationSettings,
            createdAtMs = now,
            updatedAtMs = now,
        )
        profiles.upsertBandProfile(row)
        return row.toProfile()
    }

    fun captureCurrentProfile(
        name: String,
        description: String? = null,
    ): BandProfile? = createProfile(
        name = name,
        description = description,
        settings = captureBandProfileSettings(currentSettings()),
        notificationSettings = captureBandProfileNotificationSettings(currentNotificationSettings()),
    )

    fun updateProfileSettings(
        profileId: String,
        settings: Map<BandSetting, Boolean>,
        notificationSettings: BandProfileNotificationSettings? = null,
    ): BandProfile? {
        val existing = profiles.readBandProfile(profileId) ?: return null
        val updated = copyProfileRow(
            existing = existing,
            settings = whitelistedBandProfileSettings(settings),
            notificationSettings = notificationSettings ?: existing.notificationSettings(),
            updatedAtMs = nowMillis(),
        )
        profiles.upsertBandProfile(updated)
        return updated.toProfile()
    }

    fun renameProfile(profileId: String, newName: String): BandProfile? {
        val cleanedName = newName.trim().ifBlank { return null }
        val existing = profiles.readBandProfile(profileId) ?: return null
        val updated = existing.copy(name = cleanedName, updatedAtMs = nowMillis())
        profiles.upsertBandProfile(updated)
        return updated.toProfile()
    }

    fun deleteProfile(profileId: String): Boolean {
        if (profileId == BAND_PROFILE_DEFAULT_ID) return false
        val existing = profiles.readBandProfile(profileId) ?: return false
        if (existing.isDefault) return false
        val deleted = profiles.deleteBandProfile(profileId)
        if (deleted && activeProfileId() == profileId) {
            setActiveProfileId(null)
        }
        return deleted
    }

    fun applyProfile(profileId: String): BandProfileApplyResult {
        val profile = getProfile(profileId)
            ?: return BandProfileApplyResult(success = false, error = "Profile not found")
        if (!canApply()) {
            return BandProfileApplyResult(success = false, error = "Watch not connected")
        }
        val applied = mutableListOf<BandSetting>()
        val skipped = mutableListOf<BandSetting>()
        val failed = mutableListOf<BandSetting>()
        val appliedNotifications = mutableListOf<String>()
        val skippedNotifications = mutableListOf<String>()
        val failedNotifications = mutableListOf<String>()
        var error: String? = null
        val currentState = currentSettings()
        BAND_PROFILE_SETTINGS.forEach { setting ->
            val enabled = profile.settings[setting]
            if (enabled == null) {
                skipped += setting
                return@forEach
            }
            if (setting.isEnabled(currentState) == enabled) {
                skipped += setting
                return@forEach
            }
            try {
                commands.applySetting(setting, enabled)
                applied += setting
            } catch (throwable: Throwable) {
                failed += setting
                if (error == null) error = throwable.message ?: "Failed to apply ${setting.name}"
            }
        }

        val currentNotifications = currentNotificationSettings()
        var targetNotifications = currentNotifications
        val changedNotifications = mutableListOf<String>()
        val profileNotifications = profile.notificationSettings
        fun considerNotification(name: String, profileValue: Boolean?, currentValue: Boolean, apply: (Boolean) -> Unit) {
            if (profileValue == null || profileValue == currentValue) {
                skippedNotifications += name
                return
            }
            changedNotifications += name
            apply(profileValue)
        }
        considerNotification("enabled", profileNotifications.enabled, currentNotifications.enabled) {
            targetNotifications = targetNotifications.copy(enabled = it)
        }
        considerNotification("allAppsEnabled", profileNotifications.allAppsEnabled, currentNotifications.allAppsEnabled) {
            targetNotifications = targetNotifications.copy(allAppsEnabled = it)
        }
        considerNotification("screenOffOnly", profileNotifications.screenOffOnly, currentNotifications.screenOffOnly) {
            targetNotifications = targetNotifications.copy(screenOffOnly = it)
        }
        considerNotification(
            "mutePhoneNotifications",
            profileNotifications.mutePhoneNotifications,
            currentNotifications.mutePhoneNotifications,
        ) {
            targetNotifications = targetNotifications.copy(mutePhoneNotifications = it)
        }
        val profileDisabledApps = profileNotifications.disabledApps
        if (profileDisabledApps == null || profileDisabledApps == currentNotifications.disabledApps) {
            skippedNotifications += "disabledApps"
        } else {
            changedNotifications += "disabledApps"
            targetNotifications = targetNotifications.copy(disabledApps = profileDisabledApps)
        }
        if (changedNotifications.isNotEmpty()) {
            try {
                applyNotificationSettings(targetNotifications)
                appliedNotifications += changedNotifications
            } catch (throwable: Throwable) {
                failedNotifications += changedNotifications
                if (error == null) {
                    error = throwable.message ?: "Failed to apply notification settings"
                }
            }
        }

        val success = failed.isEmpty() && failedNotifications.isEmpty() && error == null
        if (success) {
            setActiveProfileId(profileId)
        }
        return BandProfileApplyResult(
            success = success,
            applied = applied,
            skipped = skipped,
            failed = failed,
            appliedNotificationSettings = appliedNotifications,
            skippedNotificationSettings = skippedNotifications,
            failedNotificationSettings = failedNotifications,
            error = error,
        )
    }

    private fun generateProfileId(): String {
        while (true) {
            val candidate = "profile_${nowMillis()}_${Random.nextInt(100_000, 999_999)}"
            if (profiles.readBandProfile(candidate) == null) return candidate
        }
    }

    private fun BandProfileRow.toProfile(): BandProfile? {
        val settings = settingsMap()
        return BandProfile(
            profileId = profileId,
            name = name,
            description = description,
            isDefault = isDefault,
            settings = settings,
            notificationSettings = notificationSettings(),
            createdAtMs = createdAtMs,
            updatedAtMs = updatedAtMs,
        )
    }

    private fun BandProfileRow.notificationSettings(): BandProfileNotificationSettings =
        BandProfileNotificationSettings(
            enabled = notificationEnabled,
            allAppsEnabled = notificationAllAppsEnabled,
            screenOffOnly = notificationScreenOffOnly,
            mutePhoneNotifications = notificationMutePhoneNotifications,
            disabledApps = notificationDisabledApps?.let(::parseDisabledApps),
        )

    private fun parseDisabledApps(value: String): Set<String> =
        value.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    private fun serializeDisabledApps(apps: Set<String>): String =
        apps.sorted().joinToString(",")

    private fun BandProfileRow.settingsMap(): Map<BandSetting, Boolean> = buildMap {
        autoBrightness?.let { put(BandSetting.AUTO_BRIGHTNESS, it) }
        alwaysOnDisplay?.let { put(BandSetting.ALWAYS_ON_DISPLAY, it) }
        raiseToWake?.let { put(BandSetting.RAISE_TO_WAKE, it) }
        sleepMode?.let { put(BandSetting.SLEEP_MODE, it) }
        touchToWake?.let { put(BandSetting.TOUCH_TO_WAKE, it) }
        autoMediaControl?.let { put(BandSetting.AUTO_MEDIA_CONTROL, it) }
        vibration?.let { put(BandSetting.VIBRATION, it) }
        theatreMode?.let { put(BandSetting.THEATRE_MODE, it) }
        rightWrist?.let { put(BandSetting.RIGHT_WRIST, it) }
        buttonOnRight?.let { put(BandSetting.BUTTON_ON_RIGHT, it) }
    }

    private fun profileRow(
        profileId: String,
        name: String,
        description: String?,
        isDefault: Boolean,
        settings: Map<BandSetting, Boolean>,
        notificationSettings: BandProfileNotificationSettings,
        createdAtMs: Long,
        updatedAtMs: Long,
    ): BandProfileRow = BandProfileRow(
        profileId = profileId,
        name = name,
        description = description,
        isDefault = isDefault,
        autoBrightness = settings[BandSetting.AUTO_BRIGHTNESS],
        alwaysOnDisplay = settings[BandSetting.ALWAYS_ON_DISPLAY],
        raiseToWake = settings[BandSetting.RAISE_TO_WAKE],
        sleepMode = settings[BandSetting.SLEEP_MODE],
        touchToWake = settings[BandSetting.TOUCH_TO_WAKE],
        autoMediaControl = settings[BandSetting.AUTO_MEDIA_CONTROL],
        vibration = settings[BandSetting.VIBRATION],
        theatreMode = settings[BandSetting.THEATRE_MODE],
        rightWrist = settings[BandSetting.RIGHT_WRIST],
        buttonOnRight = settings[BandSetting.BUTTON_ON_RIGHT],
        notificationEnabled = notificationSettings.enabled,
        notificationAllAppsEnabled = notificationSettings.allAppsEnabled,
        notificationScreenOffOnly = notificationSettings.screenOffOnly,
        notificationMutePhoneNotifications = notificationSettings.mutePhoneNotifications,
        notificationDisabledApps = notificationSettings.disabledApps?.let(::serializeDisabledApps),
        createdAtMs = createdAtMs,
        updatedAtMs = updatedAtMs,
    )

    private fun copyProfileRow(
        existing: BandProfileRow,
        settings: Map<BandSetting, Boolean>,
        notificationSettings: BandProfileNotificationSettings,
        updatedAtMs: Long,
    ): BandProfileRow = profileRow(
        profileId = existing.profileId,
        name = existing.name,
        description = existing.description,
        isDefault = existing.isDefault,
        settings = settings,
        notificationSettings = notificationSettings,
        createdAtMs = existing.createdAtMs,
        updatedAtMs = updatedAtMs,
    )
}
