package com.openfit3.platform

import android.content.Context
import android.os.PowerManager

private var appContext: Context? = null

/** Initializes scoped partial wake locks used by background BLE and trigger work. */
fun initBackgroundWakeLock(context: Context) {
    appContext = context.applicationContext
}

/**
 * Scoped partial wake locks keyed by purpose tag. Callers must use short timeouts and
 * release explicitly when the operation finishes; timeouts guarantee the device sleeps
 * again even if a callback path fails.
 */
object BackgroundWakeLock {
    private val locks = linkedMapOf<String, PowerManager.WakeLock>()

    @Synchronized
    fun acquire(tag: String, timeoutMillis: Long) {
        val context = appContext ?: return
        val powerManager = context.getSystemService(PowerManager::class.java) ?: return
        locks.remove(tag)?.let { previous ->
            if (previous.isHeld) previous.release()
        }
        val wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "OpenFit3:$tag",
        ).apply {
            setReferenceCounted(false)
            acquire(timeoutMillis.coerceAtLeast(1_000L))
        }
        locks[tag] = wakeLock
    }

    @Synchronized
    fun release(tag: String) {
        val wakeLock = locks.remove(tag) ?: return
        if (wakeLock.isHeld) wakeLock.release()
    }

    @Synchronized
    fun releaseAll() {
        locks.values.forEach { wakeLock ->
            if (wakeLock.isHeld) wakeLock.release()
        }
        locks.clear()
    }

    @Synchronized
    fun isHeld(tag: String? = null): Boolean =
        if (tag == null) locks.values.any { it.isHeld } else locks[tag]?.isHeld == true
}
