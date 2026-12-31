package com.openfit3.band

import android.content.Context

private object AndroidBandPhoneModeSync : BandPhoneModeSync {
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun context(): Context? = appContext

    override fun hasDndAccess(): Boolean = context()?.let(PhoneDnd::hasAccess) ?: false

    override fun requestDndAccess() {
        context()?.let(PhoneDnd::openAccessSettings)
    }

    override fun isDndEnabled(): Boolean = context()?.let(PhoneDnd::isEnabled) ?: false

    override fun setDndEnabled(enabled: Boolean): Boolean =
        context()?.let { PhoneDnd.setEnabled(it, enabled) } ?: false

    override fun isBedtimeEnabled(): Boolean = context()?.let(PhoneBedtime::isEnabled) ?: false

    override fun setBedtimeEnabled(enabled: Boolean): Boolean =
        context()?.let { PhoneBedtime.setEnabled(it, enabled) } ?: false
}

/** Must be called from an Android entry point before phone mode sync bindings are used. */
fun initBandPhoneModeSync(context: Context) {
    AndroidBandPhoneModeSync.init(context)
}

actual fun getBandPhoneModeSync(): BandPhoneModeSync = AndroidBandPhoneModeSync
