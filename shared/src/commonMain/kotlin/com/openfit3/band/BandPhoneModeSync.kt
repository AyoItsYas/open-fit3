package com.openfit3.band

/**
 * Portable bindings for the bidirectional phone DND/Bedtime sync feature. UI components,
 * widgets, notifications, and the connection service call this contract instead of touching
 * Android NotificationManager/Shizuku APIs directly.
 */
interface BandPhoneModeSync {
    fun hasDndAccess(): Boolean
    fun requestDndAccess()
    fun isDndEnabled(): Boolean
    fun setDndEnabled(enabled: Boolean): Boolean
    fun isBedtimeEnabled(): Boolean
    fun setBedtimeEnabled(enabled: Boolean): Boolean
}

/** Returns the platform-backed phone DND/Bedtime bindings. */
expect fun getBandPhoneModeSync(): BandPhoneModeSync
