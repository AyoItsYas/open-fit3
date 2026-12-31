package com.openfit3.band.profile.trigger

/** Lists trigger types that can be registered with a profile. */
expect fun listAvailableBandProfileTriggers(): List<BandProfileTriggerDefinition>

/** Lists triggers currently registered with profiles. */
expect fun listBandProfileTriggers(): List<BandProfileTriggerRegistration>

/** Registers a trigger with a target profile and its generic config values. */
expect fun registerBandProfileTrigger(
    typeId: String,
    profileId: String,
    config: Map<String, String> = emptyMap(),
    enabled: Boolean = true,
): BandProfileTriggerRegistration?

/** Removes a registered trigger. */
expect fun unregisterBandProfileTrigger(triggerId: String): Boolean

/** Delivers a typed trigger event from the BLE, health, time or location source. */
expect fun notifyBandProfileTriggerEvent(event: BandProfileTriggerEvent)
