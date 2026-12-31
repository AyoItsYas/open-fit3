package com.openfit3.band.profile

import com.openfit3.band.getBandCommandBindings
import com.openfit3.band.BandSetting
import com.openfit3.bluetooth.getFit3Controller
import com.openfit3.database.getOpenFitDatabase
import com.openfit3.database.BandProfile
import com.openfit3.database.BandProfileApplyResult
import com.openfit3.database.BandProfileNotificationSettings
import com.openfit3.database.BandProfileSummary
import com.openfit3.health.currentEpochMillis
import com.openfit3.notifications.NotificationSyncSettings
import com.openfit3.notifications.NotificationSyncSettingsStore
import com.openfit3.notifications.setNotificationSyncActive
import com.openfit3.platform.getSettingsStorage

private const val KEY_ACTIVE_PROFILE_ID = "band_active_profile_id"

actual fun ensureDefaultBandProfile(
    seedSettings: Map<BandSetting, Boolean>?,
): BandProfile? = defaultProfileManager.ensureDefaultProfile(seedSettings)

actual fun listBandProfiles(): List<BandProfileSummary> =
    defaultProfileManager.listProfiles()

actual fun getBandProfile(profileId: String): BandProfile? =
    defaultProfileManager.getProfile(profileId)

actual fun createBandProfile(
    name: String,
    description: String?,
    settings: Map<BandSetting, Boolean>?,
    notificationSettings: BandProfileNotificationSettings?,
): BandProfile? = when {
    settings == null && notificationSettings == null ->
        defaultProfileManager.createProfile(name, description)
    settings == null ->
        defaultProfileManager.createProfile(
            name,
            description,
            notificationSettings = notificationSettings!!,
        )
    notificationSettings == null ->
        defaultProfileManager.createProfile(name, description, settings)
    else ->
        defaultProfileManager.createProfile(
            name,
            description,
            settings,
            notificationSettings,
        )
}

actual fun captureCurrentBandProfile(
    name: String,
    description: String?,
): BandProfile? = defaultProfileManager.captureCurrentProfile(name, description)

actual fun updateBandProfileSettings(
    profileId: String,
    settings: Map<BandSetting, Boolean>,
    notificationSettings: BandProfileNotificationSettings?,
): BandProfile? = defaultProfileManager.updateProfileSettings(
    profileId,
    settings,
    notificationSettings,
)

actual fun renameBandProfile(profileId: String, newName: String): BandProfile? =
    defaultProfileManager.renameProfile(profileId, newName)

actual fun deleteBandProfile(profileId: String): Boolean =
    defaultProfileManager.deleteProfile(profileId)

actual fun applyBandProfile(profileId: String): BandProfileApplyResult =
    defaultProfileManager.applyProfile(profileId)

actual fun getActiveBandProfileId(): String? =
    getSettingsStorage().getString(KEY_ACTIVE_PROFILE_ID)?.takeIf { it.isNotBlank() }

private val defaultProfileManager: BandProfileManager by lazy {
    BandProfileManager(
        profiles = getOpenFitDatabase(),
        commands = getBandCommandBindings(),
        currentSettings = { getFit3Controller().state.value.settings },
        currentNotificationSettings = {
            NotificationSyncSettingsStore.current(getSettingsStorage())
        },
        applyNotificationSettings = { target ->
            val storage = getSettingsStorage()
            val current = NotificationSyncSettingsStore.current(storage)
            val merged = NotificationSyncSettings(
                enabled = target.enabled,
                allAppsEnabled = target.allAppsEnabled,
                screenOffOnly = target.screenOffOnly,
                mutePhoneNotifications = target.mutePhoneNotifications,
                disabledApps = target.disabledApps,
                disabledChannels = current.disabledChannels,
            )
            NotificationSyncSettingsStore.save(storage, merged)
            if (merged.enabled != current.enabled) {
                setNotificationSyncActive(merged.enabled)
            }
            if (merged.screenOffOnly != current.screenOffOnly) {
                getBandCommandBindings().setNotificationScreenOffOnly(merged.screenOffOnly)
            }
            if (merged.mutePhoneNotifications != current.mutePhoneNotifications) {
                getBandCommandBindings().setNotificationMutePhoneNotifications(
                    merged.mutePhoneNotifications,
                )
            }
        },
        canApply = {
            val state = getFit3Controller().state.value
            state.connected && state.sapReady
        },
        activeProfileId = ::getActiveBandProfileId,
        setActiveProfileId = { profileId ->
            val cleaned = profileId?.takeIf { it.isNotBlank() }
            getSettingsStorage().putString(KEY_ACTIVE_PROFILE_ID, cleaned.orEmpty())
            BandProfileState.publishActiveProfileId(cleaned)
        },
        nowMillis = { currentEpochMillis() },
    )
}
