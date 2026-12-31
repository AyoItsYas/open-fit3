package com.openfit3.band

import com.openfit3.protocol.codec.SettingsCodec

/**
 * Pure state adapter for bidirectional phone DND/Bedtime synchronization. It reads phone
 * state through [BandPhoneModeSync], tracks the last published values to avoid echo loops,
 * and produces the watch-bound packets/commands when state actually changes.
 */
class BandModeSyncAdapter(
    private val phoneModes: BandPhoneModeSync,
) {
    private var lastPhoneDnd: Boolean? = null
    private var lastPhoneBedtime: Boolean? = null

    /** Seeds the bedtime baseline so the first broadcast is only sent on a real change. */
    fun seedPhoneBedtime(): Boolean {
        val enabled = phoneModes.isBedtimeEnabled()
        lastPhoneBedtime = enabled
        return enabled
    }

    /** Returns the new phone DND state, or null when it matches the last value sent. */
    fun consumePhoneDndChange(): Boolean? {
        val enabled = phoneModes.isDndEnabled()
        if (lastPhoneDnd == enabled) return null
        lastPhoneDnd = enabled
        return enabled
    }

    /** Returns the new phone bedtime state, or null when it matches the last value sent. */
    fun consumePhoneBedtimeChange(): Boolean? {
        val enabled = phoneModes.isBedtimeEnabled()
        if (lastPhoneBedtime == enabled) return null
        lastPhoneBedtime = enabled
        return enabled
    }

    /** Records a watch-driven DND change applied to the phone. */
    fun markWatchDndApplied(enabled: Boolean) {
        lastPhoneDnd = enabled
    }

    /** Records a watch-driven sleep-mode change applied to phone Bedtime. */
    fun markWatchBedtimeApplied(enabled: Boolean) {
        lastPhoneBedtime = enabled
    }

    fun bedtimePacket(enabled: Boolean): ByteArray = SettingsCodec.setSleepMode(enabled)

    /** Applies a watch DND request to the phone and updates dedupe state when applied. */
    fun applyWatchDnd(enabled: Boolean): Boolean {
        val applied = phoneModes.setDndEnabled(enabled)
        if (applied) markWatchDndApplied(enabled)
        return applied
    }

    /** Applies a watch sleep-mode request to phone Bedtime and updates dedupe state. */
    fun applyWatchBedtime(enabled: Boolean): Boolean {
        val applied = phoneModes.setBedtimeEnabled(enabled)
        if (applied) markWatchBedtimeApplied(enabled)
        return applied
    }
}
