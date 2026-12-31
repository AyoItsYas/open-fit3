package com.openfit3.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.util.Log
import com.openfit3.calls.CallCoordinator
import com.openfit3.database.getOpenFitDatabase
import com.openfit3.health.now.HealthSyncCoordinator
import com.openfit3.health.HealthPacketCollector
import com.openfit3.health.HealthRepository
import com.openfit3.health.HealthWidgetRefresh
import com.openfit3.band.BandSettingsMapper
import com.openfit3.band.WatchDataPersister
import com.openfit3.band.getBandPhoneModeSync
import com.openfit3.band.profile.trigger.BandProfileTriggerEvent
import com.openfit3.band.profile.trigger.notifyBandProfileTriggerEvent
import com.openfit3.notifications.NotificationSyncSettingsStore
import com.openfit3.band.WatchDeviceSnapshot
import com.openfit3.notifications.OpenFitNotificationListenerService
import com.openfit3.platform.BackgroundWakeLock
import com.openfit3.protocol.codec.NotificationCodec
import com.openfit3.protocol.codec.OtaTransferCodec
import com.openfit3.band.QuickMessageSettings
import com.openfit3.watchface.SppWatchFaceUploader
import com.openfit3.protocol.core.toLowerHex
import com.openfit3.protocol.session.Fit3ProtocolSession
import com.openfit3.protocol.session.ProtocolCommand
import com.openfit3.protocol.session.ProtocolEnvironment
import com.openfit3.protocol.session.SetupStage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.TimeZone
import java.util.UUID
import java.util.ArrayDeque

/**
 * Android BLE transport for the Fit3. It owns scanning, GATT connection setup, MTU
 * negotiation, notification subscription, GATT write flow control, and reconnection.
 * All protocol semantics are delegated to [Fit3ProtocolSession].
 */
@SuppressLint("MissingPermission")
class Fit3BleClient(
    private val context: Context,
) {
    companion object {
        private const val TAG = "OpenFitNotify"
        val SERVICE: UUID = UUID.fromString("00001a1a-0000-1000-8000-00805f9b34fb")
        val NOTIFY: UUID = UUID.fromString("797ae4e9-2e58-4fe8-b48d-b5c79599fb9b")
        val WRITE: UUID = UUID.fromString("63e30bad-4206-4596-839f-e47cbf7a4b5d")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val KEY_CACHED_WATCH_FACES = "cached_watch_faces_json"
        private const val WAKE_CONNECT = "ble-connect"
        private const val WAKE_RECONNECT = "ble-reconnect"
    }

    private val main = Handler(Looper.getMainLooper())
    private val adapter: BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter
    private val discovered = linkedMapOf<String, Fit3Device>()
    private val recorder = RawStreamRecorder(context)

    private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val healthSamples = HealthPacketCollector(nowMillis = System::currentTimeMillis)
    private val persister = WatchDataPersister(
        store = getOpenFitDatabase(),
        scope = persistenceScope,
        onPersisted = {
            HealthSyncCoordinator.requestSync()
            HealthRepository.notifyDataChanged()
            HealthWidgetRefresh.request(context)
        },
    )
    private val persistedOverview = runCatching {
        getOpenFitDatabase().readWatchOverview()
    }.getOrNull()
    private val persistedWatchFacesJson = runCatching {
        com.openfit3.platform.getSettingsStorage().getString(KEY_CACHED_WATCH_FACES)
    }.getOrNull()
    private var lastPersistedWatchFacesJson: String? = null

    private val protocol = Fit3ProtocolSession(
        environment = { currentEnvironment() },
    ).also { session ->
        runCatching {
            val storage = com.openfit3.platform.getSettingsStorage()
            session.configureQuickMessages(
                QuickMessageSettings.loadQuickResponses(storage),
                QuickMessageSettings.loadCallRejectMessages(storage),
            )
            val notificationSettings = NotificationSyncSettingsStore.current(storage)
            session.configureNotificationMutePhoneNotifications(notificationSettings.mutePhoneNotifications)
            session.configureNotificationScreenOffOnly(notificationSettings.screenOffOnly)
        }
        persistedOverview?.let { overview ->
            session.restorePersistedWatchData(
                softwareVersion = overview.softwareVersion,
                batteryPercent = overview.batteryPercent,
                batteryCharging = overview.batteryCharging,
                lastSyncMillis = overview.lastSyncMs,
                currentWatchFaceId = overview.currentWatchFaceId,
                currentWatchFaceSampler = overview.currentWatchFaceSampler,
                settings = overview.watchSettings?.let(BandSettingsMapper::toState),
            )
        }
        decodeCachedWatchFaces(persistedWatchFacesJson)?.let { cached ->
            session.restoreCachedWatchFaces(cached)
            lastPersistedWatchFacesJson = persistedWatchFacesJson
        }
    }

    init {
        protocol.onNotificationCommand = { command -> handleWatchNotificationCommand(command) }
        protocol.onCallCommand = { command ->
            Log.i(TAG, "watch call command: $command")
            CallCoordinator.handleWatchCommand(command)
        }
        protocol.onDndStateChanged = { enabled ->
            Log.i(TAG, "watch DND state changed enabled=$enabled")
            val applied = getBandPhoneModeSync().setDndEnabled(enabled)
            if (applied) {
                main.post { onPhoneDndApplied?.invoke(enabled) }
            }
        }
        protocol.onSleepModeChanged = { enabled ->
            Log.i(TAG, "watch sleep mode changed enabled=$enabled")
            persistenceScope.launch {
                val applied = getBandPhoneModeSync().setBedtimeEnabled(enabled)
                Log.i(TAG, "watch sleep mode enabled=$enabled phone Bedtime applied=$applied")
                if (applied) {
                    main.post { onPhoneSleepModeApplied?.invoke(enabled) }
                }
            }
        }
        protocol.onNotificationMutePhoneNotificationsChanged = { enabled ->
            Log.i(TAG, "watch mute-phone-notifications changed enabled=$enabled")
            runCatching {
                val storage = com.openfit3.platform.getSettingsStorage()
                NotificationSyncSettingsStore.update(storage) { current ->
                    current.copy(mutePhoneNotifications = enabled)
                }
            }
        }
        protocol.onNotificationScreenOffOnlyChanged = { enabled ->
            Log.i(TAG, "watch inactive-only notifications changed enabled=$enabled")
            runCatching {
                val storage = com.openfit3.platform.getSettingsStorage()
                NotificationSyncSettingsStore.update(storage) { current ->
                    current.copy(screenOffOnly = enabled)
                }
            }
        }
        protocol.onWatchFaceInstallResponse = { result ->
            main.post { handleWatchFaceInstallResponse(result) }
        }
        protocol.onOtaTransferResponse = { response ->
            main.post { handleOtaTransferResponse(response) }
        }
        protocol.onBatteryReading = { reading ->
            Log.i(TAG, "battery reading ${reading.percent}% charging=${reading.charging}")
            runCatching {
                notifyBandProfileTriggerEvent(BandProfileTriggerEvent.Battery(reading))
            }.onFailure { error ->
                Log.w(TAG, "profile trigger evaluation failed", error)
            }
        }
    }

    /** Notifies the connection service when a watch-driven phone DND change was applied. */
    var onPhoneDndApplied: ((Boolean) -> Unit)? = null

    /** Notifies the connection service when a watch-driven phone Bedtime change was applied. */
    var onPhoneSleepModeApplied: ((Boolean) -> Unit)? = null

    private val _state = MutableStateFlow(
        Fit3ControllerState(
            softwareVersion = protocol.state.softwareVersion,
            battery = protocol.state.battery,
            lastSyncMillis = protocol.state.lastSyncMillis,
            rssi = persistedOverview?.rssi,
            currentWatchFaceId = protocol.state.currentWatchFaceId,
            currentWatchFaceSampler = protocol.state.currentWatchFaceSampler,
            watchFaces = protocol.state.watchFaces,
            watchFaceOrderType = protocol.state.watchFaceOrderType,
            watchFaceOrder = protocol.state.watchFaceOrder,
            watchFacesReady = protocol.state.watchFacesReady,
            settings = protocol.state.settings,
        ),
    )
    val state: StateFlow<Fit3ControllerState> = _state.asStateFlow()

    private var gatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null
    private var actualMtu = 23
    private var acknowledgedWrites = false
    private var scanActive = false
    private var connected = false
    private var generation = 0
    private var gotSapReply = false
    private var lastAddress: String? = null
    private var currentDevice: Fit3Device? = null
    private var reconnectAttempt = 0
    private var reconnectScheduled = false
    private var currentStatus = "Not connected"
    private var writeBusy = false
    private var writeToken = 0
    private var refreshTimeoutToken = 0
    private var watchFaceTimeoutToken = 0
    private var watchFaceActionTimeoutToken = 0
    private var notificationCapabilityRetryToken = 0
    private var notificationCapabilityRetryScheduled = false
    private var notificationCapabilityRetryAttempt = 0
    private val notificationKeyBySequence = LinkedHashMap<Int, String>()
    private val notificationSequenceByKey = LinkedHashMap<String, Int>()
    private var currentWrite: QueuedWrite? = null
    private val writeQueue = ArrayDeque<QueuedWrite>()

    private data class QueuedWrite(val bytes: ByteArray, val onSent: (() -> Unit)? = null)
    private enum class WatchFaceUploadStage {
        AWAITING_INSTALL_ACCEPT,
        AWAITING_FILE_INFO_RESPONSE,
        AWAITING_BT_OPEN_RESPONSE,
        UPLOADING,
    }

    private class PendingWatchFaceUpload(
        val faceId: Int,
        val sampler: Int,
        val file: java.io.File,
        var stage: WatchFaceUploadStage = WatchFaceUploadStage.AWAITING_INSTALL_ACCEPT,
    )

    private var pendingWatchFaceUpload: PendingWatchFaceUpload? = null

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            main.post {
                val name = result.scanRecord?.deviceName ?: result.device.name ?: return@post
                if (!isFit3Name(name)) return@post
                val device = Fit3Device(
                    name = name,
                    address = result.device.address,
                    paired = result.device.bondState == BluetoothDevice.BOND_BONDED,
                    rssi = result.rssi,
                )
                discovered[result.device.address] = device
                if (currentDevice?.address == device.address) currentDevice = device
                publish()
            }
        }

        override fun onScanFailed(errorCode: Int) {
            main.post {
                scanActive = false
                publish("Bluetooth scan failed: $errorCode")
            }
        }
    }

    private fun isFit3Name(name: String): Boolean =
        name.contains("Fit3", ignoreCase = true) || name.contains("R390", ignoreCase = true)

    private fun currentEnvironment(): ProtocolEnvironment {
        val now = System.currentTimeMillis()
        return ProtocolEnvironment(
            nowMillis = now,
            zoneOffsetMillis = TimeZone.getDefault().getOffset(now),
            localeId = bandLocaleId(),
            hour24 = DateFormat.is24HourFormat(context),
        )
    }

    private fun bandLocaleId(): Int = when (java.util.Locale.getDefault().language) {
        "ru" -> 57
        "de" -> 11
        "fr" -> 20
        "es" -> 14
        "it" -> 30
        "pt" -> 55
        "pl" -> 54
        "uk" -> 71
        "tr" -> 69
        "nl" -> 51
        "sv" -> 63
        "da" -> 10
        "cs" -> 9
        "ja" -> 32
        "ko" -> 37
        "zh" -> 96
        else -> 13
    }

    private fun publish(status: String? = null) {
        if (status != null) currentStatus = status
        val protocolState = protocol.state
        if (protocolState.sapReady && protocolState.setupStage == SetupStage.COMPLETE) {
            BackgroundWakeLock.release(WAKE_CONNECT)
            BackgroundWakeLock.release(WAKE_RECONNECT)
        }
        _state.update { previous ->
            Fit3ControllerState(
                scanning = scanActive,
                devices = discovered.values.toList(),
                connected = connected,
                sapReady = protocolState.sapReady,
                setupStage = protocolState.setupStage,
                status = currentStatus,
                softwareVersion = protocolState.softwareVersion,
                battery = protocolState.battery,
                health = protocolState.health,
                settings = protocolState.settings,
                refreshing = protocolState.refreshing,
                permissionRequired = previous.permissionRequired,
                lastSyncMillis = protocolState.lastSyncMillis
                    ?: protocolState.health.lastSuccessfulSyncMillis
                    ?: persistedOverview?.lastSyncMs,
                rssi = currentDevice?.rssi ?: persistedOverview?.rssi,
                watchFaces = protocolState.watchFaces,
                currentWatchFaceId = protocolState.currentWatchFaceId,
                currentWatchFaceSampler = protocolState.currentWatchFaceSampler,
                watchFaceMaximum = protocolState.watchFaceMaximum,
                watchFaceOrderType = protocolState.watchFaceOrderType,
                watchFaceOrder = protocolState.watchFaceOrder,
                watchFaceAction = protocolState.watchFaceAction,
                watchFacesLoading = protocolState.watchFacesLoading,
                watchFacesReady = protocolState.watchFacesReady,
                logs = protocol.logs,
            )
        }
        persistCachedWatchFaces(protocolState.watchFaces)
        persistSnapshot()
    }

    private fun persistCachedWatchFaces(faces: List<com.openfit3.protocol.codec.WatchFaceCodec.InstalledFace>) {
        if (faces.isEmpty()) return
        val json = encodeCachedWatchFaces(faces)
        if (json == lastPersistedWatchFacesJson) return
        lastPersistedWatchFacesJson = json
        runCatching {
            com.openfit3.platform.getSettingsStorage().putString(KEY_CACHED_WATCH_FACES, json)
        }
    }

    private fun persistSnapshot() {
        val address = lastAddress ?: return
        val device = currentDevice?.copy(address = address)
            ?: Fit3Device(name = "Galaxy Fit3", address = address)
        persister.submit(
            device = WatchDeviceSnapshot(
                address = address,
                name = device.name,
                paired = device.paired,
                rssi = device.rssi,
            ),
            protocolState = protocol.state,
            healthSamples = healthSamples.snapshot(),
            logs = protocol.logs,
        )
    }

    fun startScan() {
        val bluetooth = adapter ?: run { publish("Bluetooth unavailable"); return }
        if (!bluetooth.isEnabled) { publish("Enable Bluetooth"); return }
        stopScan()
        discovered.clear()
        try {
            bluetooth.bondedDevices.orEmpty().forEach { device ->
                val name = device.name ?: return@forEach
                if (isFit3Name(name)) {
                    discovered[device.address] = Fit3Device(name, device.address, paired = true)
                }
            }
            val scanner = bluetooth.bluetoothLeScanner ?: run {
                publish("BLE scanner unavailable")
                return
            }
            scanner.startScan(
                null,
                ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
                scanCallback,
            )
            scanActive = true
            publish("Scanning for Galaxy Fit3…")
            main.postDelayed({ if (scanActive) stopScan() }, 12_000)
        } catch (error: SecurityException) {
            publish("Bluetooth permission required")
        }
    }

    fun stopScan() {
        if (!scanActive) return
        try {
            adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: SecurityException) {
        }
        scanActive = false
        publish("Select your watch")
    }

    @Suppress("DEPRECATION")
    fun connect(address: String) {
        stopScan()
        resetConnection(updateStatus = false, status = "Connecting…")
        lastAddress = address
        protocol.setSourceAddress(address)
        val bluetooth = adapter ?: run { publish("Bluetooth unavailable"); return }
        val device = try {
            bluetooth.getRemoteDevice(address)
        } catch (_: IllegalArgumentException) {
            publish("Invalid device address")
            return
        }
        val thisGeneration = ++generation
        recorder.event("connect $address")
        val deviceName = try {
            device.name
        } catch (_: SecurityException) {
            null
        } ?: "Galaxy Fit3"
        currentDevice = discovered[address]?.copy(
            name = deviceName,
            paired = device.bondState == BluetoothDevice.BOND_BONDED,
        ) ?: Fit3Device(
            name = deviceName,
            address = address,
            paired = device.bondState == BluetoothDevice.BOND_BONDED,
        )
        publish("Connecting to $deviceName…")
        BackgroundWakeLock.acquire(WAKE_RECONNECT, 60_000L)
        BackgroundWakeLock.acquire(WAKE_CONNECT, 60_000L)
        try {
            gatt = device.connectGatt(context, false, callback(thisGeneration), BluetoothDevice.TRANSPORT_LE)
        } catch (_: SecurityException) {
            BackgroundWakeLock.release(WAKE_CONNECT)
            publish("Bluetooth permission required")
        }
    }

    private fun callback(thisGeneration: Int) = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(link: BluetoothGatt, status: Int, newState: Int) {
            main.post {
                if (thisGeneration != generation) return@post
                if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                    reconnectScheduled = false
                    connected = true
                    recorder.event("GATT connected")
                    publish("Negotiating Bluetooth…")
                    if (!link.requestMtu(517)) fail("Could not request MTU")
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    val message = if (status == BluetoothGatt.GATT_SUCCESS) "Disconnected"
                    else "Connection error: $status"
                    tearDown(message)
                    scheduleReconnect()
                } else if (status != BluetoothGatt.GATT_SUCCESS) {
                    fail("Connection error: $status")
                }
            }
        }

        override fun onMtuChanged(link: BluetoothGatt, mtu: Int, status: Int) {
            main.post {
                if (thisGeneration != generation) return@post
                if (status != BluetoothGatt.GATT_SUCCESS || mtu < 108) {
                    fail("Insufficient BLE MTU: $mtu")
                } else {
                    actualMtu = mtu
                    publish("Discovering watch service…")
                    if (!link.discoverServices()) fail("Watch service not found")
                }
            }
        }

        override fun onServicesDiscovered(link: BluetoothGatt, status: Int) {
            main.post {
                if (thisGeneration != generation) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    fail("Service discovery failed: $status")
                    return@post
                }
                val service = link.getService(SERVICE)
                val notify = service?.getCharacteristic(NOTIFY)
                val write = service?.getCharacteristic(WRITE)
                val descriptor = notify?.getDescriptor(CCCD)
                if (notify == null || write == null || descriptor == null) {
                    fail("SAP service not found on watch")
                    return@post
                }
                writeCharacteristic = write
                acknowledgedWrites =
                    (write.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                if (!link.setCharacteristicNotification(notify, true)) {
                    fail("Could not enable notifications")
                    return@post
                }
                val ok = link.writeDescriptor(
                    descriptor,
                    BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE,
                ) == BluetoothStatusCodes.SUCCESS
                if (!ok) fail("Could not subscribe to watch responses")
            }
        }

        override fun onDescriptorWrite(
            link: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            main.post {
                if (thisGeneration != generation) return@post
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    publish("Waiting for watch response…")
                    main.postDelayed({
                        if (thisGeneration == generation && !gotSapReply && gatt != null) {
                            fail("No response from watch during negotiation")
                        }
                    }, 15_000)
                } else fail("Subscription failed: $status")
            }
        }

        override fun onCharacteristicWrite(
            link: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            main.post {
                if (thisGeneration != generation) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    fail("Bluetooth write failed: $status")
                } else if (acknowledgedWrites && writeBusy) {
                    val completed = currentWrite
                    currentWrite = null
                    writeBusy = false
                    completed?.onSent?.invoke()
                    pumpWrites()
                }
            }
        }

        override fun onCharacteristicChanged(
            link: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            received(thisGeneration, value.copyOf())
        }
    }

    private fun received(thisGeneration: Int, data: ByteArray) {
        main.post {
            if (thisGeneration != generation) return@post
            recorder.record("RX", data)
            gotSapReply = true
            try {
                healthSamples.handleNotification(data)
            } catch (_: Exception) {
                // Malformed frames are ignored here; the protocol session reports them.
            }
            val wasNotificationCapabilityReady = protocol.state.notificationCapabilityReady
            val commands = try {
                protocol.handleNotification(data)
            } catch (error: Exception) {
                fail("Protocol error: ${error.message}")
                return@post
            }
            if (protocol.state.sapReady) {
                currentStatus = protocol.state.status
                reconnectAttempt = 0
            }
            if (!wasNotificationCapabilityReady && protocol.state.notificationCapabilityReady) {
                notificationCapabilityRetryToken++
                notificationCapabilityRetryScheduled = false
                Log.i(TAG, "notification capability ready: ${protocol.state.status}")
            }
            if (protocol.state.status.startsWith("Notification")) {
                Log.i(TAG, "protocol notification status: ${protocol.state.status}")
            }
            dispatch(commands, thisGeneration)
            if (protocol.state.refreshing) armRefreshTimeout(thisGeneration)
            if (protocol.state.watchFacesLoading) armWatchFacesTimeout(thisGeneration)
            if (protocol.state.sapReady &&
                protocol.state.setupStage in setOf(SetupStage.IDLE, SetupStage.COMPLETE) &&
                !protocol.state.notificationCapabilityReady
            ) {
                scheduleNotificationCapabilityRetry(thisGeneration)
            }
            publish()
        }
    }

    private fun armRefreshTimeout(thisGeneration: Int) {
        val token = ++refreshTimeoutToken
        main.postDelayed({
            if (thisGeneration == generation && token == refreshTimeoutToken && protocol.state.refreshing) {
                protocol.onRefreshTimeout()
                currentStatus = protocol.state.status
                publish()
            }
        }, 45_000)
    }

    private fun armWatchFacesTimeout(thisGeneration: Int) {
        val token = ++watchFaceTimeoutToken
        main.postDelayed({
            if (thisGeneration == generation && token == watchFaceTimeoutToken &&
                protocol.state.watchFacesLoading) {
                protocol.onWatchFacesTimeout()
                currentStatus = protocol.state.status
                publish()
            }
        }, 8_000)
    }

    private fun scheduleNotificationCapabilityRetry(thisGeneration: Int) {
        if (protocol.state.notificationCapabilityReady ||
            notificationCapabilityRetryScheduled ||
            notificationCapabilityRetryAttempt >= 3
        ) return
        notificationCapabilityRetryScheduled = true
        val token = ++notificationCapabilityRetryToken
        notificationCapabilityRetryAttempt++
        main.postDelayed({
            if (token != notificationCapabilityRetryToken) return@postDelayed
            notificationCapabilityRetryScheduled = false
            if (thisGeneration != generation ||
                !protocol.state.sapReady ||
                protocol.state.notificationCapabilityReady ||
                protocol.state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)
            ) return@postDelayed
            Log.i(TAG, "requesting notification capability attempt=$notificationCapabilityRetryAttempt")
            dispatch(protocol.requestNotificationCapability(), thisGeneration)
            publish()
            if (!protocol.state.notificationCapabilityReady) {
                scheduleNotificationCapabilityRetry(thisGeneration)
            }
        }, 3_000)
    }

    private fun dispatch(commands: List<ProtocolCommand>, thisGeneration: Int) {
        commands.forEach { command ->
            if (command.label.startsWith("notification") ||
                command.label.startsWith("dnd") ||
                command.label.startsWith("sleep mode") ||
                command.label.startsWith("call ") ||
                command.label.startsWith("quick ")
            ) {
                Log.i(
                    TAG,
                    "dispatch ${command.label} frames=${command.frames.size} " +
                        command.frames.joinToString(" ") { it.toLowerHex() },
                )
            }
            if (command.delayMillis > 0) {
                main.postDelayed({
                    if (thisGeneration == generation && gatt != null) enqueue(command)
                }, command.delayMillis)
            } else {
                enqueue(command)
            }
        }
    }

    private fun enqueue(command: ProtocolCommand) {
        command.frames.forEach { frame ->
            try {
                writeRaw(frame)
            } catch (error: Exception) {
                fail(error.message ?: "Write queue failure")
                return
            }
        }
    }

    private fun writeRaw(bytes: ByteArray, onSent: (() -> Unit)? = null) {
        require(bytes.size <= actualMtu - 3) { "Packet larger than negotiated BLE MTU" }
        require(writeQueue.size < 256) { "Bluetooth write queue overflow" }
        writeQueue.addLast(QueuedWrite(bytes.copyOf(), onSent))
        pumpWrites()
    }

    private fun pumpWrites() {
        if (writeBusy || writeQueue.isEmpty()) return
        val link = gatt ?: run { writeQueue.clear(); return }
        val write = writeCharacteristic ?: run { writeQueue.clear(); return }
        val queued = writeQueue.removeFirst()
        writeBusy = true
        currentWrite = queued
        val token = ++writeToken
        val writeType = if (acknowledgedWrites) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        recorder.record("TX", queued.bytes)
        val ok = link.writeCharacteristic(write, queued.bytes, writeType) == BluetoothStatusCodes.SUCCESS
        if (!ok) {
            writeBusy = false
            currentWrite = null
            fail("Android rejected GATT write")
            return
        }
        val thisGeneration = generation
        main.postDelayed({
            if (thisGeneration == generation && writeBusy && writeToken == token) {
                if (acknowledgedWrites) {
                    fail("Bluetooth write was not acknowledged")
                } else {
                    currentWrite = null
                    writeBusy = false
                    queued.onSent?.invoke()
                    pumpWrites()
                }
            }
        }, if (acknowledgedWrites) 8_000 else 250)
    }

    fun refresh() {
        val protocolState = protocol.state
        if (!connected || !protocolState.sapReady ||
            protocolState.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)) {
            publish("Waiting for watch connection")
            return
        }
        val thisGeneration = generation
        currentStatus = "Refreshing watch data…"
        dispatch(protocol.requestWatchFaces(), thisGeneration)
        armWatchFacesTimeout(thisGeneration)
        main.postDelayed({
            if (thisGeneration == generation) {
                dispatch(protocol.requestBattery(), thisGeneration)
                publish()
            }
        }, 300)
        main.postDelayed({
            if (thisGeneration == generation) {
                dispatch(protocol.requestSettings(), thisGeneration)
                publish()
            }
        }, 480)
        main.postDelayed({
            if (thisGeneration == generation) {
                dispatch(protocol.requestHealthSnapshot(), thisGeneration)
                if (protocol.state.refreshing) armRefreshTimeout(thisGeneration)
                publish()
            }
        }, 900)
        publish()
    }

    fun syncWatchFaces() {
        val protocolState = protocol.state
        if (!connected || !protocolState.sapReady ||
            protocolState.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)) {
            publish("Waiting for watch connection")
            return
        }
        val thisGeneration = generation
        dispatch(protocol.requestWatchFaces(), thisGeneration)
        armWatchFacesTimeout(thisGeneration)
        publish()
    }

    fun setCurrentWatchFace(faceId: Int, sampler: Int) {
        if (!connected) {
            publish("Waiting for watch connection")
            return
        }
        if (rejectIfWatchFaceActionPending()) return
        dispatch(protocol.setCurrentWatchFace(faceId, sampler), generation)
        armWatchFaceActionTimeout(generation, 12_000L)
        publish()
    }

    fun deleteWatchFace(faceId: Int, sampler: Int) {
        if (!connected) {
            publish("Waiting for watch connection")
            return
        }
        if (rejectIfWatchFaceActionPending()) return
        dispatch(protocol.deleteWatchFace(faceId, sampler), generation)
        armWatchFaceActionTimeout(generation, 12_000L)
        publish()
    }

    fun reorderWatchFaces(orderedFaces: List<com.openfit3.protocol.codec.WatchFaceCodec.FaceRef>) {
        if (!connected) {
            publish("Waiting for watch connection")
            return
        }
        if (rejectIfWatchFaceActionPending()) return
        val commands = protocol.reorderWatchFaces(orderedFaces)
        if (commands.isEmpty()) {
            publish(protocol.state.status)
            return
        }
        dispatch(commands, generation)
        armWatchFaceActionTimeout(generation, 12_000L)
        publish()
    }

    private fun rejectIfWatchFaceActionPending(): Boolean {
        val action = protocol.state.watchFaceAction ?: return false
        publish("$action in progress…")
        return true
    }

    private fun armWatchFaceActionTimeout(thisGeneration: Int, timeoutMs: Long) {
        val token = ++watchFaceActionTimeoutToken
        main.postDelayed({
            if (thisGeneration == generation && token == watchFaceActionTimeoutToken &&
                protocol.state.watchFaceAction != null
            ) {
                val uploadPending = pendingWatchFaceUpload != null
                pendingWatchFaceUpload = null
                val message = if (uploadPending) {
                    "Watch face upload timed out"
                } else {
                    "Watch face action timed out"
                }
                protocol.finishWatchFaceAction(message)
                currentStatus = message
                publish()
            }
        }, timeoutMs)
    }

    /**
     * Installs a watch face from a binary in app storage (relative names resolve under
     * `filesDir/watchface`). Runs the full Samsung sequence: service-6 install request,
     * service-30 file info/open, SPP upload, then close and face-list refresh.
     */
    fun installWatchFaceFromFile(faceId: Int, sampler: Int, filePath: String) {
        val protocolState = protocol.state
        if (!connected || !protocolState.sapReady ||
            protocolState.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)) {
            publish("Waiting for watch connection")
            return
        }
        if (rejectIfWatchFaceActionPending()) return
        val file = resolveWatchFaceFile(filePath)
        if (file == null) {
            publish("Watch face file not found: $filePath")
            return
        }
        pendingWatchFaceUpload = PendingWatchFaceUpload(faceId, sampler, file)
        currentStatus = "Requesting watch face install id=$faceId sampler=$sampler"
        dispatch(protocol.installWatchFace(faceId, sampler), generation)
        armWatchFaceActionTimeout(generation, 120_000L)
        publish()
    }

    private fun resolveWatchFaceFile(filePath: String): java.io.File? {
        val direct = java.io.File(filePath)
        if (direct.isAbsolute) return direct.takeIf { it.isFile }
        val storage = java.io.File(java.io.File(context.filesDir, "watchface"), filePath)
        if (storage.isFile) return storage
        return direct.takeIf { it.isFile }
    }

    private fun handleWatchFaceInstallResponse(result: com.openfit3.protocol.codec.WatchFaceCodec.InstallResult) {
        val pending = pendingWatchFaceUpload ?: return
        if (result.id != pending.faceId || result.sampler != pending.sampler) return
        if (pending.stage != WatchFaceUploadStage.AWAITING_INSTALL_ACCEPT) {
            // The watch sends a second install response when it finishes installing the
            // uploaded binary; never restart the OTA handshake on that completion event.
            Log.i(TAG, "ignoring follow-up install response id=${result.id} status=${result.status}")
            return
        }
        if (result.status != 1) {
            pendingWatchFaceUpload = null
            protocol.finishWatchFaceAction("Watch face install failed status=${result.status}")
            currentStatus = protocol.state.status
            publish()
            return
        }
        pending.stage = WatchFaceUploadStage.AWAITING_FILE_INFO_RESPONSE
        currentStatus = "Watch accepted install; negotiating file transfer…"
        publish()
        dispatch(
            protocol.requestWatchFaceFileTransfer(pending.file.name, pending.file.length().toInt()),
            generation,
        )
    }

    private fun handleOtaTransferResponse(response: OtaTransferCodec.Response) {
        when (response.messageId) {
            OtaTransferCodec.MSG_SEND_FILE_INFO -> {
                val pending = pendingWatchFaceUpload ?: return
                if (pending.stage != WatchFaceUploadStage.AWAITING_FILE_INFO_RESPONSE) return
                if (!response.accepted || response.featureId != OtaTransferCodec.APP_WATCHFACE) {
                    pendingWatchFaceUpload = null
                    protocol.finishWatchFaceAction(
                        "Watch rejected file transfer reason=${response.reason}",
                    )
                    currentStatus = protocol.state.status
                    publish()
                    return
                }
                pending.stage = WatchFaceUploadStage.AWAITING_BT_OPEN_RESPONSE
                currentStatus = "Watch accepted file info; opening SPP channel…"
                publish()
                val thisGeneration = generation
                main.postDelayed({
                    if (thisGeneration == generation && pendingWatchFaceUpload === pending &&
                        pending.stage == WatchFaceUploadStage.AWAITING_BT_OPEN_RESPONSE
                    ) {
                        dispatch(protocol.requestOtaBluetoothOpen(), thisGeneration)
                    }
                }, 1_000)
            }
            OtaTransferCodec.MSG_BT_OPEN -> {
                val pending = pendingWatchFaceUpload ?: return
                if (pending.stage != WatchFaceUploadStage.AWAITING_BT_OPEN_RESPONSE) return
                if (!response.accepted) {
                    pendingWatchFaceUpload = null
                    protocol.finishWatchFaceAction(
                        "Watch refused SPP channel reason=${response.reason}",
                    )
                    currentStatus = protocol.state.status
                    publish()
                    return
                }
                pending.stage = WatchFaceUploadStage.UPLOADING
                startWatchFaceUpload(pending)
            }
            OtaTransferCodec.MSG_BT_CLOSE -> {
                Log.i(TAG, "watch face SPP close response accepted=${response.accepted}")
            }
        }
    }

    private fun startWatchFaceUpload(pending: PendingWatchFaceUpload) {
        val address = lastAddress ?: currentDevice?.address
        val bluetooth = adapter
        if (address.isNullOrBlank() || bluetooth == null) {
            pendingWatchFaceUpload = null
            protocol.finishWatchFaceAction("Watch face upload failed: no Bluetooth device")
            currentStatus = protocol.state.status
            publish()
            return
        }
        val thisGeneration = generation
        currentStatus = "Uploading watch face 0%"
        publish()
        Thread({
            try {
                SppWatchFaceUploader.upload(bluetooth, address, pending.file) { progress ->
                    main.post {
                        if (thisGeneration == generation && pendingWatchFaceUpload === pending) {
                            currentStatus = "Uploading watch face $progress%"
                            publish()
                        }
                    }
                }
                main.post {
                    if (thisGeneration != generation || pendingWatchFaceUpload !== pending) return@post
                    pendingWatchFaceUpload = null
                    dispatch(protocol.requestOtaBluetoothClose(), thisGeneration)
                    protocol.finishWatchFaceAction("Watch face uploaded; refreshing face list…")
                    currentStatus = protocol.state.status
                    publish()
                    main.postDelayed({
                        if (thisGeneration == generation && connected && protocol.state.sapReady) {
                            dispatch(protocol.requestInstalledWatchFaces(), thisGeneration)
                            armWatchFacesTimeout(thisGeneration)
                        }
                    }, 1_500)
                }
            } catch (error: Throwable) {
                Log.e(TAG, "watch face SPP upload failed", error)
                main.post {
                    if (thisGeneration == generation && pendingWatchFaceUpload === pending) {
                        pendingWatchFaceUpload = null
                        protocol.finishWatchFaceAction(
                            "Watch face upload failed: ${error.message ?: "unknown error"}",
                        )
                        currentStatus = protocol.state.status
                        publish()
                    }
                }
            }
        }, "OpenFit3-WatchFaceUpload").start()
    }

    fun syncTime() {
        val thisGeneration = generation
        dispatch(protocol.syncTime(), thisGeneration)
        publish()
    }

    fun sendSettings(packet: ByteArray) {
        if (!connected) {
            publish("Waiting for watch connection")
            return
        }
        dispatch(protocol.applySettings(packet), generation)
        publish()
    }

    fun postNotification(notification: com.openfit3.protocol.codec.NotificationCodec.Notification) {
        val protocolState = protocol.state
        Log.d(
            TAG,
            "postNotification pkg=${notification.packageName} connected=$connected " +
                "sapReady=${protocolState.sapReady} stage=${protocolState.setupStage} " +
                "capabilityReady=${protocolState.notificationCapabilityReady}",
        )
        if (!connected) {
            publish("Waiting for watch connection")
            return
        }
        val commands = protocol.postNotification(notification)
        if (commands.isEmpty()) {
            Log.w(TAG, "notification dropped: protocol not ready")
            publish()
            return
        }
        notification.statusBarKey?.let { key ->
            notificationSequenceByKey.remove(key)?.let { oldSequence ->
                notificationKeyBySequence.remove(oldSequence)
            }
            val sequence = protocol.lastNotificationSequence
            notificationKeyBySequence[sequence] = key
            notificationSequenceByKey[key] = sequence
        }
        dispatch(commands, generation)
        publish()
    }

    fun postIncomingCall(contactName: String, phoneNumber: String) {
        if (!connected) {
            publish("Waiting for watch connection")
            return
        }
        val commands = protocol.postIncomingCall(phoneNumber = phoneNumber, contactName = contactName)
        if (commands.isEmpty()) {
            Log.w(TAG, "incoming call dropped: protocol not ready")
            publish()
            return
        }
        dispatch(commands, generation)
        publish()
    }

    fun postCallState(callState: com.openfit3.protocol.codec.CallCodec.CallState) {
        if (!connected) {
            publish("Waiting for watch connection")
            return
        }
        val commands = protocol.postCallState(callState)
        if (commands.isEmpty()) {
            Log.w(TAG, "call state dropped: protocol not ready")
            publish()
            return
        }
        dispatch(commands, generation)
        publish()
    }

    fun postMissedCall(contactName: String, phoneNumber: String) {
        if (!connected) {
            publish("Waiting for watch connection")
            return
        }
        val commands = protocol.postMissedCall(phoneNumber = phoneNumber, contactName = contactName)
        if (commands.isEmpty()) {
            Log.w(TAG, "missed call dropped: protocol not ready")
            publish()
            return
        }
        dispatch(commands, generation)
        publish()
    }

    fun syncQuickMessages(quickResponses: List<String>, callRejectMessages: List<String>) {
        // Always update the session config so the next OOBE setup uses the saved lists.
        val commands = protocol.postQuickMessages(quickResponses, callRejectMessages)
        if (!connected) {
            publish("Waiting for watch connection")
            return
        }
        if (commands.isEmpty()) {
            Log.w(TAG, "quick messages dropped: protocol not ready")
            publish()
            return
        }
        dispatch(commands, generation)
        publish()
    }

    fun sendNotificationScreenOffOnly(enabled: Boolean) {
        if (!connected) return
        val commands = protocol.setNotificationScreenOffOnly(enabled)
        if (commands.isEmpty()) return
        dispatch(commands, generation)
        publish()
    }

    fun sendNotificationMutePhoneNotifications(enabled: Boolean) {
        if (!connected) return
        val commands = protocol.setNotificationMutePhoneNotifications(enabled)
        if (commands.isEmpty()) return
        dispatch(commands, generation)
        publish()
    }

    fun sendDndState(enabled: Boolean) {
        Log.i(
            TAG,
            "sendDndState enabled=$enabled connected=$connected sapReady=${protocol.state.sapReady} " +
                "stage=${protocol.state.setupStage}",
        )
        if (!connected) return
        val commands = protocol.postDndState(enabled)
        if (commands.isEmpty()) return
        dispatch(commands, generation)
        publish()
    }

    private fun handleWatchNotificationCommand(command: NotificationCodec.BandCommand) {
        Log.i(TAG, "watch notification command: $command")
        when (command) {
            is NotificationCodec.BandCommand.Delete -> dismissSequence(command.sequence)
            is NotificationCodec.BandCommand.ClearAll -> {
                val keys = notificationKeyBySequence.values.toList()
                notificationKeyBySequence.clear()
                notificationSequenceByKey.clear()
                keys.forEach { key ->
                    OpenFitNotificationListenerService.dismissPhoneNotification(key)
                }
            }
            is NotificationCodec.BandCommand.ShowOnPhone ->
                Log.i(TAG, "show-on-phone requested for seq=${command.sequence}")
            is NotificationCodec.BandCommand.Reply -> {
                val key = notificationKeyBySequence[command.sequence]
                Log.i(
                    TAG,
                    "watch reply seq=${command.sequence} key=$key text=\"${command.text}\"",
                )
                if (key != null) {
                    OpenFitNotificationListenerService.sendReplyToPhoneNotification(
                        key,
                        command.text,
                    )
                } else {
                    Log.w(TAG, "watch reply has no mapped phone notification key")
                }
            }
        }
    }

    private fun dismissSequence(sequence: Int) {
        val key = notificationKeyBySequence.remove(sequence) ?: return
        notificationSequenceByKey.remove(key)
        OpenFitNotificationListenerService.dismissPhoneNotification(key)
    }

    private fun encodeCachedWatchFaces(
        faces: List<com.openfit3.protocol.codec.WatchFaceCodec.InstalledFace>,
    ): String {
        val array = org.json.JSONArray()
        faces.forEach { face ->
            array.put(
                org.json.JSONObject()
                    .put("id", face.id)
                    .put("sampler", face.sampler)
                    .put("name", face.name ?: org.json.JSONObject.NULL)
                    .put("current", face.current)
                    .put("version", face.version ?: org.json.JSONObject.NULL),
            )
        }
        return array.toString()
    }

    private fun decodeCachedWatchFaces(
        json: String?,
    ): List<com.openfit3.protocol.codec.WatchFaceCodec.InstalledFace>? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val array = org.json.JSONArray(json)
            val faces = mutableListOf<com.openfit3.protocol.codec.WatchFaceCodec.InstalledFace>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optInt("id", 0)
                val sampler = item.optInt("sampler", -1)
                if (id <= 0 || sampler !in 0..9) continue
                faces += com.openfit3.protocol.codec.WatchFaceCodec.InstalledFace(
                    id = id,
                    sampler = sampler,
                    name = if (item.isNull("name")) null else item.optString("name"),
                    current = item.optBoolean("current", false),
                    version = if (item.isNull("version")) null else item.optString("version"),
                )
            }
            faces.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    fun clearLogs() {
        protocol.clearLogs()
        publish()
    }

    fun setRawRecording(enabled: Boolean) {
        if (enabled) {
            recorder.setEnabled(true)
            recorder.event("raw recording enabled")
        } else {
            recorder.event("raw recording disabled")
            recorder.setEnabled(false)
        }
    }

    private fun fail(message: String) {
        tearDown(message)
        scheduleReconnect()
    }

    private fun tearDown(status: String) {
        BackgroundWakeLock.release(WAKE_CONNECT)
        BackgroundWakeLock.release(WAKE_RECONNECT)
        generation++
        pendingWatchFaceUpload = null
        protocol.resetConnection(status)
        healthSamples.reset()
        recorder.event("disconnect: $status")
        recorder.endSession()
        writeCharacteristic = null
        writeQueue.clear()
        writeBusy = false
        currentWrite = null
        writeToken++
        refreshTimeoutToken++
        watchFaceTimeoutToken++
        watchFaceActionTimeoutToken++
        notificationCapabilityRetryToken++
        notificationCapabilityRetryScheduled = false
        notificationCapabilityRetryAttempt = 0
        gatt?.let { link ->
            try {
                link.disconnect()
            } catch (_: SecurityException) {
            }
            try {
                link.close()
            } catch (_: SecurityException) {
            }
        }
        gatt = null
        connected = false
        gotSapReply = false
        actualMtu = 23
        publish(status)
    }

    private fun resetConnection(updateStatus: Boolean, status: String) {
        tearDown(status)
        if (updateStatus) {
            lastAddress = null
            reconnectScheduled = false
            reconnectAttempt = 0
        }
    }

    private fun scheduleReconnect() {
        val address = lastAddress ?: return
        if (reconnectScheduled) return
        reconnectScheduled = true
        val delay = (2_000L shl reconnectAttempt.coerceAtMost(5)).coerceAtMost(60_000L)
        reconnectAttempt++
        val scheduledGeneration = generation
        publish("Reconnecting in ${delay / 1000}s…")
        // Keep the CPU awake through the reconnect delay and the following connection
        // handshake; the timeout guarantees sleep resumes if the watch stays unavailable.
        BackgroundWakeLock.acquire(WAKE_RECONNECT, delay + 60_000L)
        main.postDelayed({
            if (scheduledGeneration == generation && lastAddress == address && gatt == null) {
                reconnectScheduled = false
                connect(address)
            }
        }, delay)
    }

    fun disconnect() {
        reconnectScheduled = false
        reconnectAttempt = 0
        protocol.setSourceAddress(null)
        tearDown("Disconnected")
        lastAddress = null
        main.removeCallbacksAndMessages(null)
        // tearDown already advanced the generation, so always publish the final state.
        publish("Disconnected")
    }

    fun close() {
        stopScan()
        disconnect()
        persister.close()
        persistenceScope.cancel()
        recorder.close()
    }
}
