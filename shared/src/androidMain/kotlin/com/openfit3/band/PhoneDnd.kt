package com.openfit3.band

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log

/** Controls the phone Do Not Disturb interruption filter for watch-driven DND sync. */
object PhoneDnd {
    private const val TAG = "OpenFitNotify"

    fun hasAccess(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java)
            ?.isNotificationPolicyAccessGranted == true

    fun openAccessSettings(context: Context) {
        val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun isEnabled(context: Context): Boolean {
        val filter = context.getSystemService(NotificationManager::class.java)
            ?.currentInterruptionFilter
            ?: return false
        return filter != NotificationManager.INTERRUPTION_FILTER_ALL
    }

    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        if (!manager.isNotificationPolicyAccessGranted) {
            Log.w(TAG, "cannot set DND enabled=$enabled: notification policy access not granted")
            return false
        }
        val filter = if (enabled) {
            NotificationManager.INTERRUPTION_FILTER_NONE
        } else {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }
        return runCatching {
            manager.setInterruptionFilter(filter)
            Log.i(TAG, "phone DND set enabled=$enabled filter=$filter")
            true
        }.getOrElse { error ->
            Log.w(TAG, "failed to set phone DND enabled=$enabled", error)
            false
        }
    }
}
