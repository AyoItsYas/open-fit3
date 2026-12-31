package com.openfit3.protocol.session

import com.openfit3.protocol.codec.BatteryCodec
import com.openfit3.protocol.codec.HealthState
import com.openfit3.protocol.codec.SettingsCodec
import com.openfit3.protocol.codec.WatchFaceCodec

/** Host-provided facts the protocol needs; injected so the session is testable without Android. */
data class ProtocolEnvironment(
    val nowMillis: Long,
    val zoneOffsetMillis: Int = 0,
    val localeId: Int = SettingsCodec.DEFAULT_LOCALE_ID,
    val hour24: Boolean = true,
)

/** One or more raw GATT writes to enqueue, optionally delayed to pace the watch. */
data class ProtocolCommand(
    val frames: List<ByteArray>,
    val label: String,
    val delayMillis: Long = 0,
)

data class ProtocolLogEntry(
    val timestamp: Long,
    val direction: String,
    val serviceId: Int?,
    val summary: String,
    val hex: String,
)

enum class SetupStage { IDLE, WAIT_INFO, WAIT_DEVICE, WAIT_SETTINGS, WAIT_AGREEMENT, COMPLETE }

data class ProtocolState(
    val sapReady: Boolean = false,
    val setupStage: SetupStage = SetupStage.IDLE,
    val softwareVersion: String? = null,
    val health: HealthState = HealthState(),
    val healthCapabilityReady: Boolean = false,
    val notificationCapabilityReady: Boolean = false,
    val battery: BatteryCodec.Reading? = null,
    val settings: SettingsCodec.State = SettingsCodec.State(),
    val refreshing: Boolean = false,
    val status: String = "Not connected",
    val lastSyncMillis: Long? = null,
    val lastRefreshMillis: Long? = null,
    val watchFaces: List<WatchFaceCodec.InstalledFace> = emptyList(),
    val currentWatchFaceId: Int? = null,
    val currentWatchFaceSampler: Int = 0,
    val watchFaceMaximum: Int? = null,
    val watchFaceOrderType: Int? = null,
    val watchFaceOrder: List<WatchFaceCodec.FaceRef> = emptyList(),
    val watchFaceAction: String? = null,
    val watchFacesLoading: Boolean = false,
    val watchFacesReady: Boolean = false,
)
