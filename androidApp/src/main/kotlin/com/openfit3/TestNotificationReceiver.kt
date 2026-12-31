package com.openfit3

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Icon
import android.util.Log
import com.openfit3.platform.getSettingsStorage
import com.openfit3.platform.initSettingsStorage

/** Debug-only adb helper: posts a real replyable notification and records the reply. */
class TestNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        initSettingsStorage(context.applicationContext)
        when (intent.action) {
            ACTION_TEST_NOTIFICATION -> postTestNotification(context, intent)
            ACTION_REPLY_RECEIVED -> {
                val reply = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(REPLY_KEY)
                    ?.toString()
                    .orEmpty()
                Log.i(TAG, "TEST_REPLY_RECEIVED=\"$reply\"")
                getSettingsStorage().putString(KEY_LAST_TEST_REPLY, reply)
                val manager = context.getSystemService(NotificationManager::class.java)
                manager.cancel(NOTIFICATION_ID)
            }
        }
    }

    private fun postTestNotification(context: Context, intent: Intent) {
        val title = intent.getStringExtra("title")?.takeIf { it.isNotBlank() } ?: "Test Message"
        val body = intent.getStringExtra("body")?.takeIf { it.isNotBlank() }
            ?: "Reply from your watch to test quick replies."
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "OpenFit3 reply test",
                NotificationManager.IMPORTANCE_HIGH,
            )
        )
        val replyIntent = Intent(context, TestNotificationReceiver::class.java).apply {
            action = ACTION_REPLY_RECEIVED
        }
        val replyPending = PendingIntent.getBroadcast(
            context,
            0,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val remoteInput = RemoteInput.Builder(REPLY_KEY)
            .setLabel("Reply")
            .build()
        val replyAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_send),
            "Reply",
            replyPending,
        ).addRemoteInput(remoteInput).build()
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .addAction(replyAction)
            .build()
        getSettingsStorage().putString(KEY_LAST_TEST_REPLY, "")
        manager.notify(NOTIFICATION_TAG, NOTIFICATION_ID, notification)
    }

    companion object {
        const val ACTION_TEST_NOTIFICATION = "com.openfit3.action.TEST_NOTIFICATION"
        const val ACTION_REPLY_RECEIVED = "com.openfit3.action.TEST_REPLY_RECEIVED"
        const val TAG = "OpenFitTestReply"
        const val NOTIFICATION_TAG = "OpenFit3ReplyTest"
        const val REPLY_KEY = "openfit3_test_reply"
        const val KEY_LAST_TEST_REPLY = "last_test_reply"
        private const val CHANNEL_ID = "openfit3_reply_test"
        private const val NOTIFICATION_ID = 4242
    }
}
