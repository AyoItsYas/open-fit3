package com.openfit3.bluetooth

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import com.openfit3.calls.CallCoordinator
import com.openfit3.platform.getSettingsStorage
import com.openfit3.health.now.HealthSyncCoordinator
import com.openfit3.health.HealthRepository
import com.openfit3.health.now.initOpenFit
import com.openfit3.band.BandModeSyncReceiver
import com.openfit3.band.ShizukuBedtime
import com.openfit3.band.initBandPhoneModeSync
import com.openfit3.band.watchface.initWatchFacePhoneStore
import com.openfit3.ui.format.formatTimeOfDay
import com.openfit3.platform.BackgroundWakeLock
import com.openfit3.platform.initSettingsStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * Foreground service that owns the single Fit3 BLE session independently of Activity
 * recreation. Keeping the process alive also lets the connection survive screen-off and
 * perform periodic health syncs.
 */
class Fit3ConnectionService : Service() {
    companion object {
        const val ACTION_CONNECT = "com.openfit3.action.CONNECT"
        const val ACTION_DISCONNECT = "com.openfit3.action.DISCONNECT"
        const val EXTRA_ADDRESS = "watch_address"

        private const val CHANNEL_ID = "openfit3_connection"
        private const val NOTIFICATION_ID = 1
        private const val PERIODIC_REFRESH_MILLIS = 5 * 60_000L
        private const val KEY_WATCH_ADDRESS = "last_watch_address"

        /**
         * Starts the foreground connection service for the last watch the user connected.
         * Returns false when no watch has been remembered yet.
         */
        fun connectSavedWatch(context: Context): Boolean {
            initSettingsStorage(context)
            val address = getSettingsStorage()
                .getString(KEY_WATCH_ADDRESS)
                ?.takeIf { it.isNotBlank() }
                ?: return false
            val intent = Intent(context, Fit3ConnectionService::class.java).apply {
                action = ACTION_CONNECT
                putExtra(EXTRA_ADDRESS, address)
            }
            ContextCompat.startForegroundService(context, intent)
            return true
        }
    }

    inner class LocalBinder : Binder() {
        val service: Fit3ConnectionService get() = this@Fit3ConnectionService
    }

    private val binder = LocalBinder()
    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var ble: Fit3BleClient
    private var foreground = false
    private var lastPeriodicRefresh = 0L
    private var watchAddress: String? = null
    private var periodicRefreshScheduled = false
    private var lastKnownSyncMillis: Long? = null
    private lateinit var modeSync: BandModeSyncReceiver

    val state: StateFlow<Fit3ControllerState> get() = ble.state

    private val clockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (state.value.sapReady) ble.syncTime()
        }
    }

    private val periodicRefresh = object : Runnable {
        override fun run() {
            periodicRefreshScheduled = false
            val now = System.currentTimeMillis()
            val snapshot = state.value
            if (snapshot.sapReady && !snapshot.refreshing &&
                now - lastPeriodicRefresh >= PERIODIC_REFRESH_MILLIS) {
                lastPeriodicRefresh = now
                ble.refresh()
            }
            schedulePeriodicRefresh()
        }
    }

    /** Re-arms the 60 s refresh tick only while there is an active watch connection. */
    private fun schedulePeriodicRefresh() {
        if (state.value.connected && !periodicRefreshScheduled) {
            periodicRefreshScheduled = true
            handler.postDelayed(periodicRefresh, 60_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        initSettingsStorage(applicationContext)
        initWatchFacePhoneStore(applicationContext)
        initOpenFit(applicationContext)
        CallCoordinator.init(applicationContext)
        CallCoordinator.ensureTelephonyListener()
        initBandPhoneModeSync(applicationContext)
        ShizukuBedtime.init(applicationContext)
        ble = Fit3BleClient(applicationContext)
        modeSync = BandModeSyncReceiver(
            context = applicationContext,
            scope = serviceScope,
            sendDndState = ble::sendDndState,
            sendSettings = ble::sendSettings,
        )
        ble.onPhoneDndApplied = { enabled -> modeSync.onPhoneDndApplied(enabled) }
        ble.onPhoneSleepModeApplied = { enabled -> modeSync.onPhoneBedtimeApplied(enabled) }
        createNotificationChannel()
        registerClockReceiver()
        modeSync.register()
        HealthSyncCoordinator.requestSync()
        serviceScope.launch {
            lastKnownSyncMillis = runCatching { HealthRepository.loadToday(timeFormatter = ::formatTimeOfDay).lastSyncMs }
                .getOrNull()
            if (foreground) updateNotification(ble.state.value)
        }
        serviceScope.launch {
            ble.state.collect { snapshot ->
                snapshot.lastSyncMillis?.let { lastKnownSyncMillis = it }
                if (foreground) updateNotification(snapshot)
                schedulePeriodicRefresh()
            }
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Galaxy Fit3 connection",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Connection and last sync status for Galaxy Fit3"
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
        )
    }

    private fun registerClockReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_LOCALE_CHANGED)
        }
        ContextCompat.registerReceiver(this, clockReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        CallCoordinator.init(applicationContext)
        CallCoordinator.ensureTelephonyListener()
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                disconnect()
                return START_NOT_STICKY
            }
            ACTION_CONNECT -> {
                val address = intent.getStringExtra(EXTRA_ADDRESS) ?: watchAddress
                if (address.isNullOrBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                watchAddress = address
                rememberWatchAddress(address)
                promoteToForeground()
                if (!ble.state.value.connected) ble.connect(address)
                return START_STICKY
            }
            else -> {
                // System restart with a sticky intent that has no action: reconnect to the
                // last watch that was started from the app.
                val address = watchAddress ?: savedWatchAddress()
                if (address.isNullOrBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                watchAddress = address
                promoteToForeground()
                if (!ble.state.value.connected) ble.connect(address)
                return START_STICKY
            }
        }
    }

    private fun savedWatchAddress(): String? = getSettingsStorage()
        .getString(KEY_WATCH_ADDRESS)
        ?.takeIf { it.isNotBlank() }

    fun reconnectSaved() {
        val address = watchAddress ?: savedWatchAddress() ?: return
        watchAddress = address
        promoteToForeground()
        if (!ble.state.value.connected) ble.connect(address)
    }

    private fun rememberWatchAddress(address: String) {
        getSettingsStorage().putString(KEY_WATCH_ADDRESS, address)
    }

    private fun promoteToForeground() {
        if (!foreground) {
            startForeground(
                NOTIFICATION_ID,
                notification(ble.state.value.connected, lastKnownSyncMillis),
            )
            foreground = true
        } else {
            updateNotification(ble.state.value)
        }
    }

    private fun updateNotification(snapshot: Fit3ControllerState) {
        getSystemService(NotificationManager::class.java).notify(
            NOTIFICATION_ID,
            notification(
                connected = snapshot.connected,
                lastSyncMillis = snapshot.lastSyncMillis ?: lastKnownSyncMillis,
            ),
        )
    }

    private fun notification(connected: Boolean, lastSyncMillis: Long?): Notification {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val contentIntent = launchIntent?.let {
            PendingIntent.getActivity(
                this,
                0,
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        val title = if (connected) "Connected" else "Disconnected"
        val details = lastSyncTimestamp(lastSyncMillis)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(title)
            .setContentText(details)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun lastSyncTimestamp(lastSyncMillis: Long?): String =
        if (lastSyncMillis == null) {
            "Never"
        } else {
            DateFormat.getDateTimeInstance(
                DateFormat.MEDIUM,
                DateFormat.SHORT,
            ).format(Date(lastSyncMillis))
        }

    fun startScan() = ble.startScan()
    fun stopScan() = ble.stopScan()
    fun refresh() = ble.refresh()
    fun syncWatchFaces() = ble.syncWatchFaces()
    fun setCurrentWatchFace(faceId: Int, sampler: Int) = ble.setCurrentWatchFace(faceId, sampler)
    fun deleteWatchFace(faceId: Int, sampler: Int) = ble.deleteWatchFace(faceId, sampler)
    fun installWatchFaceFromFile(faceId: Int, sampler: Int, filePath: String) =
        ble.installWatchFaceFromFile(faceId, sampler, filePath)
    fun reorderWatchFaces(orderedFaces: List<com.openfit3.protocol.codec.WatchFaceCodec.FaceRef>) =
        ble.reorderWatchFaces(orderedFaces)
    fun syncTime() = ble.syncTime()
    fun clearLogs() = ble.clearLogs()
    fun setRawRecording(enabled: Boolean) = ble.setRawRecording(enabled)
    fun sendSettings(packet: ByteArray) = ble.sendSettings(packet)
    fun postNotification(
        notification: com.openfit3.protocol.codec.NotificationCodec.Notification,
    ) {
        android.util.Log.d(
            "OpenFitNotify",
            "connection service postNotification pkg=${notification.packageName}",
        )
        ble.postNotification(notification)
    }

    fun postDndState(enabled: Boolean) = ble.sendDndState(enabled)

    fun postNotificationMutePhoneNotifications(enabled: Boolean) =
        ble.sendNotificationMutePhoneNotifications(enabled)

    fun postNotificationScreenOffOnly(enabled: Boolean) =
        ble.sendNotificationScreenOffOnly(enabled)

    fun postIncomingCall(contactName: String, phoneNumber: String) =
        ble.postIncomingCall(contactName, phoneNumber)

    fun postCallState(callState: com.openfit3.protocol.codec.CallCodec.CallState) =
        ble.postCallState(callState)

    fun postMissedCall(contactName: String, phoneNumber: String) =
        ble.postMissedCall(contactName, phoneNumber)

    fun syncQuickMessages(quickResponses: List<String>, callRejectMessages: List<String>) =
        ble.syncQuickMessages(quickResponses, callRejectMessages)

    fun disconnect() {
        watchAddress = null
        ble.disconnect()
        foreground = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(clockReceiver)
        } catch (_: IllegalArgumentException) {
        }
        modeSync.unregister()
        ble.close()
        BackgroundWakeLock.releaseAll()
        CallCoordinator.stop()
        serviceScope.cancel()
        super.onDestroy()
    }
}
