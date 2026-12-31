package com.openfit3.band

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Android broadcast adapter for the bidirectional phone DND/Bedtime sync feature. It observes
 * system mode changes through [BandModeSyncAdapter] and publishes only real changes to the
 * watch via the supplied callbacks.
 */
class BandModeSyncReceiver(
    private val context: Context,
    private val scope: CoroutineScope,
    private val sendDndState: (Boolean) -> Unit,
    private val sendSettings: (ByteArray) -> Unit,
) {
    private val adapter = BandModeSyncAdapter(getBandPhoneModeSync())

    private val dndReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED) return
            adapter.consumePhoneDndChange()?.let { enabled ->
                Log.i(TAG, "phone DND changed enabled=$enabled")
                sendDndState(enabled)
            }
        }
    }

    private val bedtimeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action != NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED &&
                action != NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED
            ) return
            scope.launch {
                val enabled = withContext(Dispatchers.IO) {
                    adapter.consumePhoneBedtimeChange()
                } ?: return@launch
                Log.i(TAG, "phone Bedtime changed enabled=$enabled action=$action")
                sendSettings(adapter.bedtimePacket(enabled))
            }
        }
    }

    fun register() {
        ContextCompat.registerReceiver(
            context,
            dndReceiver,
            IntentFilter(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val bedtimeFilter = IntentFilter().apply {
            addAction(NotificationManager.ACTION_AUTOMATIC_ZEN_RULE_STATUS_CHANGED)
            addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
        }
        ContextCompat.registerReceiver(
            context,
            bedtimeReceiver,
            bedtimeFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        scope.launch(Dispatchers.IO) { adapter.seedPhoneBedtime() }
    }

    fun unregister() {
        runCatching { context.unregisterReceiver(dndReceiver) }
        runCatching { context.unregisterReceiver(bedtimeReceiver) }
    }

    fun onPhoneDndApplied(enabled: Boolean) = adapter.markWatchDndApplied(enabled)

    fun onPhoneBedtimeApplied(enabled: Boolean) = adapter.markWatchBedtimeApplied(enabled)

    companion object {
        private const val TAG = "OpenFitNotify"
    }
}
