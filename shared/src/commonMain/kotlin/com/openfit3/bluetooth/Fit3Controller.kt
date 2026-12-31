package com.openfit3.bluetooth

import com.openfit3.protocol.codec.BatteryCodec
import com.openfit3.protocol.codec.CallCodec
import com.openfit3.protocol.codec.HealthState
import com.openfit3.protocol.codec.NotificationCodec
import com.openfit3.protocol.codec.SettingsCodec
import com.openfit3.protocol.codec.WatchFaceCodec
import com.openfit3.protocol.session.ProtocolLogEntry
import com.openfit3.protocol.session.SetupStage
import kotlinx.coroutines.flow.StateFlow

data class Fit3Device(
    val name: String,
    val address: String,
    val paired: Boolean = false,
    val rssi: Int? = null,
)

data class Fit3ControllerState(
    val scanning: Boolean = false,
    val devices: List<Fit3Device> = emptyList(),
    val connected: Boolean = false,
    val sapReady: Boolean = false,
    val setupStage: SetupStage = SetupStage.IDLE,
    val status: String = "Not connected",
    val softwareVersion: String? = null,
    val battery: BatteryCodec.Reading? = null,
    val health: HealthState = HealthState(),
    val settings: SettingsCodec.State = SettingsCodec.State(),
    val refreshing: Boolean = false,
    val permissionRequired: Boolean = false,
    val lastSyncMillis: Long? = null,
    val rssi: Int? = null,
    val watchFaces: List<WatchFaceCodec.InstalledFace> = emptyList(),
    val currentWatchFaceId: Int? = null,
    val currentWatchFaceSampler: Int = 0,
    val watchFaceMaximum: Int? = null,
    val watchFaceOrderType: Int? = null,
    val watchFaceOrder: List<WatchFaceCodec.FaceRef> = emptyList(),
    val watchFaceAction: String? = null,
    val watchFacesLoading: Boolean = false,
    val watchFacesReady: Boolean = false,
    val logs: List<ProtocolLogEntry> = emptyList(),
)

interface Fit3Controller {
    val state: StateFlow<Fit3ControllerState>

    fun startScan()
    fun stopScan()
    fun connect(address: String)
    fun disconnect()
    fun refresh()
    fun syncWatchFaces()
    fun setCurrentWatchFace(faceId: Int, sampler: Int)
    fun deleteWatchFace(faceId: Int, sampler: Int)
    fun installWatchFaceFromFile(faceId: Int, sampler: Int, filePath: String)
    fun reorderWatchFaces(orderedFaces: List<WatchFaceCodec.FaceRef>)
    fun syncTime()
    fun clearLogs()
    fun requestPermissions()
    fun setRawRecording(enabled: Boolean)
    fun sendSettings(packet: ByteArray)
    fun postNotification(notification: NotificationCodec.Notification)
    fun postDndState(enabled: Boolean)
    fun postNotificationMutePhoneNotifications(enabled: Boolean)
    fun postNotificationScreenOffOnly(enabled: Boolean)
    fun postIncomingCall(contactName: String, phoneNumber: String)
    fun postCallState(callState: CallCodec.CallState)
    fun postMissedCall(contactName: String, phoneNumber: String)
    fun syncQuickMessages(quickResponses: List<String>, callRejectMessages: List<String>)
    fun reconnect()
}

expect fun getFit3Controller(): Fit3Controller
