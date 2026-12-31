package com.openfit3.bluetooth

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private object AndroidFit3Controller : Fit3Controller {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var appContext: Context? = null
    private var service: Fit3ConnectionService? = null
    private var bound = false
    private var collectJob: Job? = null
    private val pendingActions = mutableListOf<(Fit3ConnectionService) -> Unit>()
    private var permissionRequester: (() -> Unit)? = null

    private val _state = MutableStateFlow(Fit3ControllerState())
    override val state: StateFlow<Fit3ControllerState> = _state.asStateFlow()

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val localBinder = binder as? Fit3ConnectionService.LocalBinder ?: return
            val connectedService = localBinder.service
            service = connectedService
            collectJob?.cancel()
            collectJob = scope.launch {
                connectedService.state.collect { snapshot ->
                    _state.update { previous ->
                        snapshot.copy(permissionRequired = previous.permissionRequired)
                    }
                }
            }
            pendingActions.forEach { it(connectedService) }
            pendingActions.clear()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            collectJob?.cancel()
            collectJob = null
            markDisconnected()
        }

        override fun onBindingDied(name: ComponentName?) {
            service = null
            collectJob?.cancel()
            collectJob = null
            bound = false
            markDisconnected()
            bindService()
        }

        override fun onNullBinding(name: ComponentName?) {
            service = null
            bound = false
            markDisconnected()
        }
    }

    private fun markDisconnected() {
        _state.update {
            it.copy(
                connected = false,
                sapReady = false,
                setupStage = com.openfit3.protocol.session.SetupStage.IDLE,
                scanning = false,
                devices = emptyList(),
                refreshing = false,
                status = "Disconnected",
            )
        }
    }

    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        val overview = runCatching {
            com.openfit3.database.getOpenFitDatabase().readWatchOverview()
        }.getOrNull()
        if (overview != null) {
            _state.update { current ->
                current.copy(
                    softwareVersion = current.softwareVersion ?: overview.softwareVersion,
                    battery = current.battery ?: overview.batteryPercent
                        ?.takeIf { it in 0..100 }
                        ?.let { com.openfit3.protocol.codec.BatteryCodec.Reading(it, overview.batteryCharging == true) },
                    lastSyncMillis = current.lastSyncMillis ?: overview.lastSyncMs,
                    rssi = current.rssi ?: overview.rssi,
                    currentWatchFaceId = current.currentWatchFaceId ?: overview.currentWatchFaceId,
                    currentWatchFaceSampler = if (current.currentWatchFaceId == null &&
                        overview.currentWatchFaceId != null
                    ) {
                        overview.currentWatchFaceSampler ?: current.currentWatchFaceSampler
                    } else {
                        current.currentWatchFaceSampler
                    },
                )
            }
        }
        bindService()
    }

    private fun bindService() {
        val context = appContext ?: return
        if (bound) return
        val intent = Intent(context, Fit3ConnectionService::class.java)
        bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        if (!bound) {
            _state.update { it.copy(status = "Connection service unavailable") }
        }
    }

    fun setPermissionRequester(requester: () -> Unit) {
        permissionRequester = requester
    }

    private fun withService(action: (Fit3ConnectionService) -> Unit) {
        val current = service
        if (current != null) action(current)
        else pendingActions += action
    }

    private fun hasBluetoothPermissions(): Boolean {
        val context = appContext ?: return false
        val scan = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN)
        val connect = ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
        return scan == PackageManager.PERMISSION_GRANTED && connect == PackageManager.PERMISSION_GRANTED
    }

    private fun requirePermissions(): Boolean {
        if (hasBluetoothPermissions()) {
            _state.update { it.copy(permissionRequired = false) }
            return true
        }
        _state.update {
            it.copy(
                permissionRequired = true,
                status = "Bluetooth permissions required",
            )
        }
        return false
    }

    override fun startScan() {
        if (!requirePermissions()) return
        withService { it.startScan() }
    }

    override fun stopScan() {
        withService { it.stopScan() }
    }

    override fun connect(address: String) {
        if (!requirePermissions()) return
        val context = appContext ?: return
        val intent = Intent(context, Fit3ConnectionService::class.java)
            .setAction(Fit3ConnectionService.ACTION_CONNECT)
            .putExtra(Fit3ConnectionService.EXTRA_ADDRESS, address)
        ContextCompat.startForegroundService(context, intent)
    }

    override fun disconnect() {
        withService { it.disconnect() }
    }

    override fun refresh() {
        withService { it.refresh() }
    }

    override fun syncWatchFaces() {
        withService { it.syncWatchFaces() }
    }

    override fun setCurrentWatchFace(faceId: Int, sampler: Int) {
        withService { it.setCurrentWatchFace(faceId, sampler) }
    }

    override fun deleteWatchFace(faceId: Int, sampler: Int) {
        withService { it.deleteWatchFace(faceId, sampler) }
    }

    override fun installWatchFaceFromFile(faceId: Int, sampler: Int, filePath: String) {
        withService { it.installWatchFaceFromFile(faceId, sampler, filePath) }
    }

    override fun reorderWatchFaces(orderedFaces: List<com.openfit3.protocol.codec.WatchFaceCodec.FaceRef>) {
        withService { it.reorderWatchFaces(orderedFaces) }
    }

    override fun syncTime() {
        withService { it.syncTime() }
    }

    override fun clearLogs() {
        withService { it.clearLogs() }
    }

    override fun requestPermissions() {
        permissionRequester?.invoke()
    }

    override fun setRawRecording(enabled: Boolean) {
        withService { it.setRawRecording(enabled) }
    }

    override fun sendSettings(packet: ByteArray) {
        withService { it.sendSettings(packet) }
    }

    override fun postNotification(notification: com.openfit3.protocol.codec.NotificationCodec.Notification) {
        android.util.Log.d(
            "OpenFitNotify",
            "controller postNotification pkg=${notification.packageName} " +
                "serviceBound=${service != null} pending=${pendingActions.size}",
        )
        withService { it.postNotification(notification) }
    }

    override fun postDndState(enabled: Boolean) {
        android.util.Log.i("OpenFitNotify", "controller postDndState enabled=$enabled")
        withService { it.postDndState(enabled) }
    }

    override fun postNotificationMutePhoneNotifications(enabled: Boolean) {
        withService { it.postNotificationMutePhoneNotifications(enabled) }
    }

    override fun postNotificationScreenOffOnly(enabled: Boolean) {
        withService { it.postNotificationScreenOffOnly(enabled) }
    }

    override fun postIncomingCall(contactName: String, phoneNumber: String) {
        android.util.Log.i("OpenFitCall", "controller postIncomingCall name=$contactName number=$phoneNumber")
        withService { it.postIncomingCall(contactName, phoneNumber) }
    }

    override fun postCallState(callState: com.openfit3.protocol.codec.CallCodec.CallState) {
        android.util.Log.i("OpenFitCall", "controller postCallState state=$callState")
        withService { it.postCallState(callState) }
    }

    override fun postMissedCall(contactName: String, phoneNumber: String) {
        android.util.Log.i("OpenFitCall", "controller postMissedCall name=$contactName number=$phoneNumber")
        withService { it.postMissedCall(contactName, phoneNumber) }
    }

    override fun syncQuickMessages(
        quickResponses: List<String>,
        callRejectMessages: List<String>,
    ) {
        withService { it.syncQuickMessages(quickResponses, callRejectMessages) }
    }

    override fun reconnect() {
        withService { it.reconnectSaved() }
    }
}

fun initFit3Controller(context: Context) {
    AndroidFit3Controller.init(context)
}

fun setFit3PermissionRequester(requester: () -> Unit) {
    AndroidFit3Controller.setPermissionRequester(requester)
}

actual fun getFit3Controller(): Fit3Controller = AndroidFit3Controller
