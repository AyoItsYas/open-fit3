package com.openfit3.notifications

import android.app.Notification
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.openfit3.bluetooth.getFit3Controller
import com.openfit3.band.initBandPhoneModeSync
import com.openfit3.calls.CallCoordinator
import com.openfit3.bluetooth.initFit3Controller
import com.openfit3.platform.getSettingsStorage
import com.openfit3.platform.initSettingsStorage
import com.openfit3.protocol.codec.NotificationCodec

/**
 * Receives Android notifications and forwards permitted ones to the connected Fit3.
 */
class OpenFitNotificationListenerService : NotificationListenerService() {

    override fun onCreate() {
        super.onCreate()
        active = this
        initSettingsStorage(applicationContext)
        initFit3Controller(applicationContext)
        initBandPhoneModeSync(applicationContext)
        CallCoordinator.init(applicationContext)
        Log.i(TAG, "notification listener created")
    }

    override fun onDestroy() {
        if (active === this) active = null
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (CallCoordinator.isVoipCallNotification(sbn)) {
            CallCoordinator.onVoipCallNotificationPosted(sbn)
            return
        }
        val settings = NotificationSyncSettingsStore.current(getSettingsStorage())
        if (!settings.enabled) {
            Log.d(TAG, "skip: notification master toggle is off")
            return
        }
        val packageName = sbn.packageName ?: return
        if (packageName == this.packageName && sbn.tag != TEST_NOTIFICATION_TAG) return
        val notification = sbn.notification ?: return
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (sbn.isOngoing) {
            Log.d(TAG, "skip ongoing notification pkg=$packageName")
            return
        }

        val channelId = notification.channelId ?: DEFAULT_CHANNEL_ID
        if (!settings.shouldSync(packageName, channelId)) {
            Log.d(
                TAG,
                "filtered out pkg=$packageName channel=$channelId enabled=${settings.enabled} " +
                    "allApps=${settings.allAppsEnabled}",
            )
            return
        }
        if (settings.screenOffOnly && isPhoneInUse()) {
            Log.d(TAG, "filtered out pkg=$packageName while phone is in use")
            return
        }

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val body = (
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            )?.toString().orEmpty()
        if (title.isBlank() && body.isBlank()) {
            Log.d(TAG, "skip empty notification pkg=$packageName")
            return
        }

        val appName = runCatching {
            val appInfo = packageManager.getApplicationInfo(
                packageName,
                PackageManager.ApplicationInfoFlags.of(0),
            )
            packageManager.getApplicationLabel(appInfo).toString()
        }.getOrNull().orEmpty().ifBlank { packageName }

        val canReply = notification.actions?.any { action ->
            action.remoteInputs?.isNotEmpty() == true
        } == true
        val timestamp = sbn.postTime.takeIf { it > 0 } ?: System.currentTimeMillis()
        val payload = NotificationCodec.Notification(
            packageName = packageName,
            appName = appName,
            title = title,
            body = body,
            timestampMillis = timestamp,
            category = notification.category,
            canReply = canReply,
            popup = true,
            statusBarKey = sbn.key,
        )
        Log.i(TAG, "forwarding pkg=$packageName title=\"$title\" body=\"$body\"")
        val controller = getFit3Controller()
        controller.postNotification(payload)
        if (settings.mutePhoneNotifications &&
            controller.state.value.connected &&
            controller.state.value.sapReady
        ) {
            mutePhoneNotification(sbn.key)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        CallCoordinator.onVoipCallNotificationRemoved(sbn)
    }

    companion object {
        private const val TAG = "OpenFitNotify"
        private const val DEFAULT_CHANNEL_ID = "default"
        private const val TEST_NOTIFICATION_TAG = "OpenFit3ReplyTest"

        @Volatile
        private var active: OpenFitNotificationListenerService? = null

        /** Silences/mutes a phone notification after it has been forwarded to the watch. */
        fun mutePhoneNotification(key: String): Boolean {
            val service = active ?: return false
            return runCatching {
                service.cancelNotification(key)
                true
            }.getOrDefault(false).also { muted ->
                Log.i("OpenFitNotify", "mutePhoneNotification key=$key muted=$muted")
            }
        }

        /** Dismisses a phone notification after the watch sends a delete/clear command. */
        fun dismissPhoneNotification(key: String): Boolean {
            val service = active ?: return false
            return runCatching {
                service.cancelNotification(key)
                true
            }.getOrDefault(false).also { dismissed ->
                Log.i("OpenFitNotify", "dismissPhoneNotification key=$key dismissed=$dismissed")
            }
        }

        /** Delivers a watch quick reply to the source notification's RemoteInput action. */
        fun sendReplyToPhoneNotification(key: String, text: String): Boolean {
            val service = active ?: return false
            val notification = runCatching {
                service.activeNotifications.firstOrNull { it.key == key }?.notification
            }.getOrNull() ?: return false.also {
                Log.w("OpenFitNotify", "reply failed: notification not found key=$key")
            }
            val action = notification.actions?.firstOrNull { action ->
                action.remoteInputs?.isNotEmpty() == true
            } ?: return false.also {
                Log.w("OpenFitNotify", "reply failed: no RemoteInput action key=$key")
            }
            val remoteInputs = action.remoteInputs ?: return false
            val results = Bundle().apply {
                remoteInputs.forEach { input ->
                    putCharSequence(input.resultKey, text)
                }
            }
            val intent = Intent()
            RemoteInput.addResultsToIntent(remoteInputs, intent, results)
            return runCatching {
                action.actionIntent.send(service, 0, intent)
                true
            }.onFailure { error ->
                Log.w("OpenFitNotify", "reply failed for key=$key", error)
            }.getOrDefault(false).also { sent ->
                Log.i("OpenFitNotify", "sendReplyToPhoneNotification key=$key sent=$sent")
            }
        }
    }
}
