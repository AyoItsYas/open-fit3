package com.openfit3.band.profile.trigger

import com.openfit3.band.profile.applyBandProfile
import com.openfit3.band.profile.getActiveBandProfileId
import com.openfit3.database.getOpenFitDatabase
import com.openfit3.health.currentEpochMillis
import com.openfit3.platform.BackgroundWakeLock

private val triggerManager: BandProfileTriggerManager by lazy {
    BandProfileTriggerManager(
        store = getOpenFitDatabase(),
        applyProfile = { profileId ->
            // Hold the CPU briefly while profile settings are written over GATT and watch
            // acknowledgements are processed, especially when the screen is off.
            BackgroundWakeLock.acquire("profile-apply", 20_000L)
            applyBandProfile(profileId)
        },
        activeProfileId = ::getActiveBandProfileId,
        triggerTypes = DEFAULT_BAND_PROFILE_TRIGGER_TYPES,
        nowMillis = { currentEpochMillis() },
    )
}

actual fun listAvailableBandProfileTriggers(): List<BandProfileTriggerDefinition> =
    triggerManager.listAvailableTriggers()

actual fun listBandProfileTriggers(): List<BandProfileTriggerRegistration> =
    triggerManager.listTriggers()

actual fun registerBandProfileTrigger(
    typeId: String,
    profileId: String,
    config: Map<String, String>,
    enabled: Boolean,
): BandProfileTriggerRegistration? = triggerManager.registerTrigger(
    typeId = typeId,
    profileId = profileId,
    config = config,
    enabled = enabled,
)

actual fun unregisterBandProfileTrigger(triggerId: String): Boolean =
    triggerManager.unregisterTrigger(triggerId)

actual fun notifyBandProfileTriggerEvent(event: BandProfileTriggerEvent) {
    triggerManager.onEvent(event)
}
