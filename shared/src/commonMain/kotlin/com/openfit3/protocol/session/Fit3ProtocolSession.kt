package com.openfit3.protocol.session

import com.openfit3.protocol.codec.BatteryCodec
import com.openfit3.protocol.codec.CallCodec
import com.openfit3.protocol.codec.HealthCodec
import com.openfit3.protocol.codec.HealthEvent
import com.openfit3.protocol.codec.NotificationCodec
import com.openfit3.protocol.codec.OobeCodec
import com.openfit3.protocol.codec.OtaTransferCodec
import com.openfit3.protocol.codec.QuickMessageCodec
import com.openfit3.protocol.codec.SettingsCodec
import com.openfit3.protocol.codec.WatchFaceCodec
import com.openfit3.protocol.core.SapCodec
import com.openfit3.protocol.core.SapReassembler
import com.openfit3.protocol.core.hex

/**
 * Pure Fit3 protocol state machine.
 *
 * The session has no Android or timing dependencies. The BLE layer feeds characteristic
 * bytes into [handleNotification] and writes the returned [ProtocolCommand] frames in
 * order. All message framing, capability negotiation, handshake sequencing, and health
 * decoding live here and can be unit-tested deterministically.
 */
class Fit3ProtocolSession(
    private val environment: () -> ProtocolEnvironment,
) {
    private val assembler = SapReassembler()
    private val largeData = LargeDataAssembler()
    private val logEntries = ArrayDeque<ProtocolLogEntry>()

    private var transportMtu = 500
    private var healthRequestSequence = 10_000
    private var pendingHealthRequest: Int? = null
    private var pendingHealthRequestAt = 0L
    private var healthCapabilityProbePending = false
    private var sourceAddress: String? = null
    private var notificationSequence = 1
    private var quickResponses: List<String> = QuickMessageCodec.DEFAULT_QUICK_RESPONSES
    private var callRejectMessages: List<String> = QuickMessageCodec.DEFAULT_CALL_REJECT_MESSAGES
    private var notificationMutePhoneNotifications: Boolean = false
    private var notificationScreenOffOnly: Boolean = false

    /** Called when the watch sends a notification action (delete, clear all, reply, open). */
    var onNotificationCommand: ((NotificationCodec.BandCommand) -> Unit)? = null

    /** Called when the watch reports its Do Not Disturb state changed. */
    var onDndStateChanged: ((Boolean) -> Unit)? = null

    /** Called when the watch sends a call action (silence, reject, request call, etc.). */
    var onCallCommand: ((CallCodec.BandCommand) -> Unit)? = null

    /**
     * Called when the watch requests its Sleep mode state be changed so the phone can apply
     * Bedtime mode asynchronously. The watch is always sent the confirmation ACK immediately
     * so its own Sleep mode can proceed even when phone Bedtime is unavailable.
     */
    var onSleepModeChanged: ((Boolean) -> Unit)? = null

    /** Notified whenever a watch-originated setting change updates [ProtocolState.settings]. */
    var onSettingsChanged: ((SettingsCodec.State) -> Unit)? = null

    /**
     * Called after a battery-info frame is decoded by [BatteryCodec] and applied to
     * [ProtocolState.battery]. Profile triggers subscribe here because the reading is already
     * parsed once and the session state is current.
     */
    var onBatteryReading: ((BatteryCodec.Reading) -> Unit)? = null

    /** Called when the watch switches to a different watch face. */
    var onWatchFaceChanged: ((WatchFaceCodec.CurrentFaceInfo) -> Unit)? = null

    /** Called when the watch answers an install-face request (status 1 = ready for upload). */
    var onWatchFaceInstallResponse: ((WatchFaceCodec.InstallResult) -> Unit)? = null

    /** Called for service-30 file-transfer control responses. */
    var onOtaTransferResponse: ((OtaTransferCodec.Response) -> Unit)? = null

    /** Called when the watch changes its mute-phone-notifications setting. */
    var onNotificationMutePhoneNotificationsChanged: ((Boolean) -> Unit)? = null

    /** Called when the watch changes its inactive-only notification setting. */
    var onNotificationScreenOffOnlyChanged: ((Boolean) -> Unit)? = null

    /** Sequence number assigned by the most recent successful [postNotification]. */
    var lastNotificationSequence: Int = 0
        private set

    var state: ProtocolState = ProtocolState()
        private set

    val logs: List<ProtocolLogEntry> get() = logEntries.toList()

    fun clearLogs() {
        logEntries.clear()
    }

    fun setSourceAddress(address: String?) {
        sourceAddress = address
    }

    /**
     * Seeds previously persisted watch status so the UI can show data immediately on launch,
     * before the watch reconnects and responds to fresh requests.
     */
    fun restorePersistedWatchData(
        softwareVersion: String?,
        batteryPercent: Int?,
        batteryCharging: Boolean?,
        lastSyncMillis: Long?,
        currentWatchFaceId: Int? = null,
        currentWatchFaceSampler: Int? = null,
        settings: SettingsCodec.State? = null,
    ) {
        val restoreFace = state.currentWatchFaceId == null && currentWatchFaceId != null
        val restoredSettings = if (state.settings == SettingsCodec.State()) {
            settings ?: state.settings
        } else {
            state.settings
        }
        state = state.copy(
            settings = restoredSettings,
            softwareVersion = state.softwareVersion ?: softwareVersion,
            battery = state.battery ?: batteryPercent
                ?.takeIf { it in 0..100 }
                ?.let { BatteryCodec.Reading(it, batteryCharging == true) },
            lastSyncMillis = state.lastSyncMillis ?: lastSyncMillis,
            currentWatchFaceId = state.currentWatchFaceId ?: currentWatchFaceId,
            currentWatchFaceSampler = if (restoreFace) {
                currentWatchFaceSampler ?: state.currentWatchFaceSampler
            } else {
                state.currentWatchFaceSampler
            },
        )
    }

    /**
     * Seeds the last synced installed-face list/order so the Watch Faces section can still
     * display the cached band order while disconnected.
     */
    fun restoreCachedWatchFaces(faces: List<WatchFaceCodec.InstalledFace>) {
        if (faces.isEmpty() || state.watchFaces.isNotEmpty()) return
        val cachedCurrent = faces.firstOrNull { it.current }
        state = state.copy(
            watchFaces = faces,
            watchFaceOrder = faces.map { WatchFaceCodec.FaceRef(it.id, it.sampler) },
            currentWatchFaceId = state.currentWatchFaceId ?: cachedCurrent?.id,
            currentWatchFaceSampler = if (state.currentWatchFaceId == null && cachedCurrent != null) {
                cachedCurrent.sampler
            } else {
                state.currentWatchFaceSampler
            },
            watchFacesLoading = false,
            watchFacesReady = true,
        )
    }

    /** Updates the lists used when quick-message settings are synced to the watch. */
    fun configureQuickMessages(
        quickResponses: List<String>,
        callRejectMessages: List<String>,
    ) {
        this.quickResponses = quickResponses
        this.callRejectMessages = callRejectMessages
    }

    /** Seeds the phone's mute-phone-notifications preference for watch sync. */
    fun configureNotificationMutePhoneNotifications(enabled: Boolean) {
        notificationMutePhoneNotifications = enabled
    }

    /** Seeds the phone's inactive-only notification preference for watch sync. */
    fun configureNotificationScreenOffOnly(enabled: Boolean) {
        notificationScreenOffOnly = enabled
    }

    /** Sends the configured quick-response and call-reject lists over service 18. */
    fun postQuickMessages(
        quickResponses: List<String> = this.quickResponses,
        callRejectMessages: List<String> = this.callRejectMessages,
    ): List<ProtocolCommand> {
        configureQuickMessages(quickResponses, callRejectMessages)
        if (!state.sapReady ||
            state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)
        ) return emptyList()
        val env = environment()
        state = state.copy(status = "Quick replies sent to watch")
        return listOf(
            encode(
                SapCodec.SERVICE_QUICK_MESSAGES,
                QuickMessageCodec.quickResponseSwitchEnabled(true),
                "quick response switch on",
                env,
            ),
            encode(
                SapCodec.SERVICE_QUICK_MESSAGES,
                QuickMessageCodec.quickResponseList(this.quickResponses),
                "quick response list",
                env,
            ).copy(delayMillis = 80),
            encode(
                SapCodec.SERVICE_QUICK_MESSAGES,
                QuickMessageCodec.callRejectList(this.callRejectMessages),
                "call reject message list",
                env,
            ).copy(delayMillis = 160),
        )
    }

    /** Clear per-link protocol state while retaining parsed watch data. */
    fun resetConnection(reason: String = "Disconnected") {
        assembler.reset()
        largeData.reset()
        transportMtu = 500
        pendingHealthRequest = null
        healthCapabilityProbePending = false
        state = state.copy(
            sapReady = false,
            setupStage = SetupStage.IDLE,
            healthCapabilityReady = false,
            notificationCapabilityReady = false,
            refreshing = false,
            watchFaceAction = null,
            watchFacesLoading = false,
            status = reason,
        )
    }

    fun handleNotification(data: ByteArray): List<ProtocolCommand> {
        val env = environment()
        if (data.size == 105 && (data[1].toInt() and 0xff) == SapCodec.CAPABILITY_REQUEST) {
            return handleCapability(data, env)
        }
        val fragment = runCatching { SapCodec.decodeFrame(data) }.getOrNull() ?: return emptyList()
        val (serviceId, message) = assembler.push(fragment) ?: return emptyList()
        log(env, "RX", serviceId, describeReceive(serviceId, message), message)
        return when (serviceId) {
            SapCodec.SERVICE_OOBE -> handleOobe(message, env)
            SapCodec.SERVICE_HEALTH -> handleHealth(message, env)
            SapCodec.SERVICE_SETTINGS -> handleSettings(message, env)
            SapCodec.SERVICE_WATCHFACE -> handleWatchFace(message, env)
            SapCodec.SERVICE_NOTIFICATIONS -> handleNotifications(message)
            SapCodec.SERVICE_CALL -> handleCall(message)
            SapCodec.SERVICE_OTA_TRANSFER -> handleOtaTransfer(message)
            else -> {
                state = state.copy(status = "Received SAP service $serviceId")
                emptyList()
            }
        }
    }

    private fun handleCapability(request: ByteArray, env: ProtocolEnvironment): List<ProtocolCommand> {
        val mtu = SapCodec.negotiatedTransportMtu(request)
        require(mtu in 15..500) { "Invalid negotiated transport MTU: $mtu" }
        transportMtu = mtu
        log(env, "RX", null, "SAP capability request mtu=$mtu", request)
        val response = SapCodec.capabilityResponse(request)
        log(env, "TX", null, "SAP capability response mtu=$mtu", response)
        state = state.copy(sapReady = true, setupStage = SetupStage.WAIT_INFO, status = "Channel ready")
        val watchInfo = encode(SapCodec.SERVICE_OOBE, OobeCodec.watchInfoRequest, label = "OOBE watch info", env = env)
            .copy(delayMillis = 220)
        return listOf(
            ProtocolCommand(frames = listOf(response), label = "SAP capability response"),
            watchInfo,
        )
    }

    private fun handleOobe(message: ByteArray, env: ProtocolEnvironment): List<ProtocolCommand> {
        val responseId = OobeCodec.responseId(message) ?: return emptyList()
        OobeCodec.findSoftwareVersion(message)?.let { version ->
            state = state.copy(softwareVersion = version)
        }
        return when (state.setupStage) {
            SetupStage.WAIT_INFO -> if (responseId == 1) {
                state = state.copy(setupStage = SetupStage.WAIT_DEVICE, status = "Configuring watch: device status")
                listOf(encode(SapCodec.SERVICE_OOBE, OobeCodec.deviceStatusRequest, "OOBE device status", env))
            } else emptyList()
            SetupStage.WAIT_DEVICE -> if (responseId == 2) {
                state = state.copy(setupStage = SetupStage.WAIT_SETTINGS, status = "Configuring watch: time and locale")
                val request = OobeCodec.initSettingsRequest(
                    epochMillis = env.nowMillis,
                    zoneOffsetSeconds = env.zoneOffsetMillis / 1000,
                    localeId = env.localeId,
                    hour24 = env.hour24,
                )
                listOf(encode(SapCodec.SERVICE_OOBE, request, "OOBE init settings", env))
            } else emptyList()
            SetupStage.WAIT_SETTINGS -> if (responseId == 3) {
                state = state.copy(setupStage = SetupStage.WAIT_AGREEMENT, status = "Finishing watch setup")
                listOf(encode(SapCodec.SERVICE_OOBE, OobeCodec.userAgreementRequest, "OOBE user agreement", env))
            } else emptyList()
            SetupStage.WAIT_AGREEMENT -> if (responseId == 4) {
                state = state.copy(setupStage = SetupStage.COMPLETE, status = "Connected")
                val setupCommands = mutableListOf<ProtocolCommand>()
                setupCommands += watchFaceSyncCommands(env)
                setupCommands += encode(SapCodec.SERVICE_SETTINGS, BatteryCodec.request, "battery request", env)
                    .copy(delayMillis = 300)
                setupCommands += encode(SapCodec.SERVICE_SETTINGS, SettingsCodec.fullSettingsRequest,
                    "full settings request", env).copy(delayMillis = 480)
                setupCommands += encode(
                    SapCodec.SERVICE_NOTIFICATIONS,
                    NotificationCodec.iconCapabilityRequest,
                    "notification capability request",
                    env,
                ).copy(delayMillis = 650)
                setupCommands += encode(
                    SapCodec.SERVICE_NOTIFICATIONS,
                    NotificationCodec.mutePhoneNotificationsState(notificationMutePhoneNotifications),
                    "mute phone notifications setting",
                    env,
                ).copy(delayMillis = 700)
                setupCommands += encode(
                    SapCodec.SERVICE_NOTIFICATIONS,
                    NotificationCodec.screenOffOnlyState(notificationScreenOffOnly),
                    "notification inactive-only setting",
                    env,
                ).copy(delayMillis = 730)
                requestHealthSnapshot(env)?.let { setupCommands += it.copy(delayMillis = 900) }
                setupCommands += encode(
                    SapCodec.SERVICE_QUICK_MESSAGES,
                    QuickMessageCodec.quickResponseSwitchEnabled(true),
                    "quick response switch on",
                    env,
                ).copy(delayMillis = 1050)
                setupCommands += encode(
                    SapCodec.SERVICE_QUICK_MESSAGES,
                    QuickMessageCodec.quickResponseList(quickResponses),
                    "quick response list",
                    env,
                ).copy(delayMillis = 1110)
                setupCommands += encode(
                    SapCodec.SERVICE_QUICK_MESSAGES,
                    QuickMessageCodec.callRejectList(callRejectMessages),
                    "call reject message list",
                    env,
                ).copy(delayMillis = 1170)
                setupCommands
            } else emptyList()
            else -> emptyList()
        }
    }

    /** Public entry point for manual/periodic sync. */
    fun requestHealthSnapshot(): List<ProtocolCommand> {
        val command = requestHealthSnapshot(environment()) ?: return emptyList()
        return listOf(command)
    }

    private fun requestHealthSnapshot(env: ProtocolEnvironment): ProtocolCommand? {
        if (!state.sapReady || state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)) {
            state = state.copy(status = "Waiting for watch connection")
            return null
        }
        state = state.copy(refreshing = true, status = "Requesting health data")
        if (state.healthCapabilityReady) return beginHealthDataRequest(env)
        if (healthCapabilityProbePending) return null
        healthCapabilityProbePending = true
        return encode(SapCodec.SERVICE_HEALTH, HealthCodec.mobileCapabilityRequest,
            "health capability probe", env)
    }

    fun requestBattery(): List<ProtocolCommand> {
        if (!state.sapReady) return emptyList()
        return listOf(encode(SapCodec.SERVICE_SETTINGS, BatteryCodec.request, "battery request", environment()))
    }

    /** Called by the transport when a refresh does not complete in time. */
    fun onRefreshTimeout() {
        if (!state.refreshing) return
        pendingHealthRequest = null
        healthCapabilityProbePending = false
        state = state.copy(refreshing = false, status = "Watch did not respond to refresh")
    }

    /** Requests the current face and then the full installed-face list, like refresh(). */
    fun requestWatchFaces(): List<ProtocolCommand> {
        if (!state.sapReady || state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)) {
            state = state.copy(status = "Waiting for watch connection")
            return emptyList()
        }
        return watchFaceSyncCommands(environment())
    }

    fun requestInstalledWatchFaces(): List<ProtocolCommand> {
        if (!state.sapReady || state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)) {
            state = state.copy(status = "Waiting for watch connection")
            return emptyList()
        }
        return listOf(installedWatchFacesCommand(environment(), delayMillis = 0))
    }

    /** Sends SetCurrentBandFace (service 6 id 3) and reflects the selection optimistically. */
    fun setCurrentWatchFace(faceId: Int, sampler: Int): List<ProtocolCommand> {
        if (!state.sapReady ||
            state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)
        ) return emptyList()
        state = state.copy(
            currentWatchFaceId = faceId,
            currentWatchFaceSampler = sampler,
            watchFaceAction = "Setting watch face",
            status = "Setting watch face",
        )
        return listOf(
            encode(
                SapCodec.SERVICE_WATCHFACE,
                WatchFaceCodec.setCurrentFaceRequest(faceId, sampler),
                "set current face id=$faceId sampler=$sampler",
                environment(),
            ),
        )
    }

    /** Sends DeleteBandFace (service 6 id 5); removal is applied after the watch response. */
    fun deleteWatchFace(id: Int, sampler: Int): List<ProtocolCommand> {
        if (!state.sapReady ||
            state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)
        ) return emptyList()
        state = state.copy(
            watchFaceAction = "Deleting watch face",
            status = "Deleting watch face",
        )
        return listOf(
            encode(
                SapCodec.SERVICE_WATCHFACE,
                WatchFaceCodec.deleteFaceRequest(id, sampler),
                "delete face id=$id sampler=$sampler",
                environment(),
            ),
        )
    }

    /** Sends InstallBandFace (service 6 id 4); binary upload follows via file transfer. */
    fun installWatchFace(id: Int, sampler: Int): List<ProtocolCommand> {
        if (!state.sapReady ||
            state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)
        ) return emptyList()
        state = state.copy(
            watchFaceAction = "Installing watch face",
            status = "Requesting watch face install",
        )
        return listOf(
            encode(
                SapCodec.SERVICE_WATCHFACE,
                WatchFaceCodec.installFaceRequest(id, sampler),
                "install face id=$id sampler=$sampler",
                environment(),
            ),
        )
    }

    /** Sends SetCurrentOrder (service 6 id 10) with custom order for all installed faces. */
    fun reorderWatchFaces(orderedFaces: List<WatchFaceCodec.FaceRef>): List<ProtocolCommand> {
        if (!state.sapReady ||
            state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)
        ) return emptyList()
        if (state.watchFaces.isEmpty()) {
            state = state.copy(status = "No watch faces to reorder")
            return emptyList()
        }
        val normalized = WatchFaceCodec.reconcileOrder(orderedFaces, state.watchFaces)
        state = state.copy(
            watchFaceOrderType = WatchFaceCodec.ORDER_TYPE_CUSTOM,
            watchFaceOrder = normalized,
            watchFaces = WatchFaceCodec.applyOrder(state.watchFaces, normalized),
            watchFaceAction = "Reordering watch faces",
            status = "Reordering watch faces",
        )
        return listOf(
            encode(
                SapCodec.SERVICE_WATCHFACE,
                WatchFaceCodec.setOrderRequest(WatchFaceCodec.ORDER_TYPE_CUSTOM, normalized),
                "reorder watch faces",
                environment(),
            ),
        )
    }

    /** Clears a pending phone-initiated watch-face mutation once its flow completes. */
    fun finishWatchFaceAction(status: String? = null) {
        state = state.copy(
            watchFaceAction = null,
            status = status ?: state.status,
        )
    }

    /** Starts service-30 OTA negotiation for a watch-face binary. */
    fun requestWatchFaceFileTransfer(fileName: String, fileSize: Int): List<ProtocolCommand> {
        if (!state.sapReady ||
            state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)
        ) return emptyList()
        val env = environment()
        return listOf(
            encode(
                SapCodec.SERVICE_OTA_TRANSFER,
                OtaTransferCodec.sendFileInfoRequest(
                    OtaTransferCodec.APP_WATCHFACE,
                    fileName,
                    fileSize,
                ),
                "watch face file info $fileName size=$fileSize",
                env,
            ),
        )
    }

    /** Asks the watch to open its classic-Bluetooth SPP listener. */
    fun requestOtaBluetoothOpen(): List<ProtocolCommand> {
        if (!state.sapReady ||
            state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)
        ) return emptyList()
        return listOf(
            encode(
                SapCodec.SERVICE_OTA_TRANSFER,
                OtaTransferCodec.openBluetoothRequest,
                "watch face file transfer open BT",
                environment(),
            ),
        )
    }

    /** Closes the classic-Bluetooth SPP session after a transfer. */
    fun requestOtaBluetoothClose(): List<ProtocolCommand> {
        if (!state.sapReady ||
            state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)
        ) return emptyList()
        return listOf(
            encode(
                SapCodec.SERVICE_OTA_TRANSFER,
                OtaTransferCodec.closeBluetoothRequest,
                "watch face file transfer close BT",
                environment(),
            ),
        )
    }

    private fun handleOtaTransfer(message: ByteArray): List<ProtocolCommand> {
        val response = OtaTransferCodec.parseResponse(message) ?: return emptyList()
        onOtaTransferResponse?.invoke(response)
        return emptyList()
    }

    fun onWatchFacesTimeout() {
        if (!state.watchFacesLoading) return
        state = state.copy(
            watchFacesLoading = false,
            watchFacesReady = false,
            status = "Watch face request timed out",
        )
    }

    private fun watchFaceSyncCommands(env: ProtocolEnvironment): List<ProtocolCommand> {
        state = state.copy(watchFacesLoading = true, watchFacesReady = false)
        return listOf(
            encode(SapCodec.SERVICE_WATCHFACE, WatchFaceCodec.currentFaceRequest,
                "current watch face request", env),
            installedWatchFacesCommand(env, delayMillis = 120),
            encode(SapCodec.SERVICE_WATCHFACE, WatchFaceCodec.currentOrderRequest,
                "current watch face order request", env).copy(delayMillis = 240),
        )
    }

    private fun installedWatchFacesCommand(
        env: ProtocolEnvironment,
        delayMillis: Long,
    ): ProtocolCommand {
        state = state.copy(watchFacesLoading = true, watchFacesReady = false)
        return encode(SapCodec.SERVICE_WATCHFACE, WatchFaceCodec.allFacesInfoRequest,
            "installed watch faces request", env).copy(delayMillis = delayMillis)
    }

    private fun handleWatchFace(message: ByteArray, env: ProtocolEnvironment): List<ProtocolCommand> {
        val allFacesInfo = WatchFaceCodec.parseAllFacesInfo(message)
        val parsedFaces = allFacesInfo?.faces ?: WatchFaceCodec.parseInstalledFaces(message)
        if (parsedFaces != null) {
            val current = parsedFaces.firstOrNull { it.current } ?: parsedFaces.firstOrNull {
                it.id == state.currentWatchFaceId && it.sampler == state.currentWatchFaceSampler
            }
            val baseOrder = if (state.watchFaceOrder.isNotEmpty()) {
                state.watchFaceOrder
            } else {
                state.watchFaces.map { WatchFaceCodec.FaceRef(it.id, it.sampler) }
            }
            val reconciledOrder = WatchFaceCodec.reconcileOrder(baseOrder, parsedFaces)
            val orderedFaces = WatchFaceCodec.applyOrder(parsedFaces, reconciledOrder)
            state = state.copy(
                watchFaces = orderedFaces,
                watchFaceOrder = reconciledOrder,
                watchFaceMaximum = allFacesInfo?.maximum ?: state.watchFaceMaximum,
                currentWatchFaceId = current?.id ?: state.currentWatchFaceId,
                currentWatchFaceSampler = current?.sampler ?: state.currentWatchFaceSampler,
                watchFacesLoading = false,
                watchFacesReady = true,
                status = "Watch faces synced",
            )
        }
        WatchFaceCodec.parseCurrentOrderResponse(message)?.let { info ->
            state = state.copy(
                watchFaceOrderType = info.type,
                status = "Watch face order synced",
            )
            return emptyList()
        }
        WatchFaceCodec.parseSetOrderResponse(message)?.let { info ->
            val normalized = WatchFaceCodec.reconcileOrder(info.faces, state.watchFaces)
            state = state.copy(
                watchFaceOrderType = info.type,
                watchFaceOrder = normalized,
                watchFaces = WatchFaceCodec.applyOrder(state.watchFaces, normalized),
                watchFaceAction = null,
                status = "Watch face order updated",
            )
            return emptyList()
        }
        if (WatchFaceCodec.parseSetCurrentFaceResponse(message) != null &&
            state.watchFaceAction == "Setting watch face"
        ) {
            state = state.copy(watchFaceAction = null)
        }
        val currentFaceInfo = WatchFaceCodec.parseCurrentFaceInfo(message)
            ?: WatchFaceCodec.parseSetCurrentFaceResponse(message)
            ?: WatchFaceCodec.parseWatchFaceChanged(message)
        WatchFaceCodec.parseWatchFaceChanged(message)?.let { info ->
            val resolved = WatchFaceCodec.resolveCurrentFace(info, state.watchFaces)
            if (resolved != null) {
                state = state.copy(
                    currentWatchFaceId = resolved.id,
                    currentWatchFaceSampler = resolved.sampler,
                    status = "Watch face changed",
                )
                onWatchFaceChanged?.invoke(resolved)
            } else if (state.sapReady) {
                return listOf(installedWatchFacesCommand(env, delayMillis = 0))
            }
            return emptyList()
        }
        currentFaceInfo?.let { info ->
            val resolved = WatchFaceCodec.resolveCurrentFace(info, state.watchFaces)
            if (resolved == null) {
                // Ambiguous low-byte alias: fetch the full list to identify the real face.
                if (state.sapReady) return listOf(installedWatchFacesCommand(env, delayMillis = 0))
            } else {
                state = state.copy(
                    currentWatchFaceId = resolved.id,
                    currentWatchFaceSampler = resolved.sampler,
                )
            }
        }
        WatchFaceCodec.parseInstallFaceResponse(message)?.let { result ->
            onWatchFaceInstallResponse?.invoke(result)
            state = state.copy(
                watchFaceAction = if (result.status == 1) state.watchFaceAction else null,
                status = if (result.status == 1) {
                    "Watch face install accepted id=${result.id}"
                } else {
                    "Watch face install failed status=${result.status}"
                },
            )
            return emptyList()
        }
        (WatchFaceCodec.parseUninstallFaceResponse(message)
            ?: WatchFaceCodec.parseDeleteFaceRequest(message))?.let { result ->
            if (result.success) {
                state = state.copy(
                    watchFaces = state.watchFaces.filterNot {
                        it.id == result.id && it.sampler == result.sampler
                    },
                    watchFaceOrder = state.watchFaceOrder.filterNot {
                        it.id == result.id && it.sampler == result.sampler
                    },
                    watchFaceAction = null,
                    status = "Watch face deleted id=${result.id}",
                )
            } else {
                state = state.copy(
                    watchFaceAction = null,
                    status = "Watch face delete failed id=${result.id}",
                )
            }
            return emptyList()
        }
        return emptyList()
    }

    fun requestSettings(): List<ProtocolCommand> {
        if (!state.sapReady) return emptyList()
        return listOf(encode(SapCodec.SERVICE_SETTINGS, SettingsCodec.fullSettingsRequest,
            "full settings request", environment()))
    }

    /** Sends a settings write (built by [SettingsCodec]) to the watch. */
    fun applySettings(packet: ByteArray): List<ProtocolCommand> {
        val env = environment()
        if (!state.sapReady) {
            state = state.copy(status = "Waiting for watch connection")
            return emptyList()
        }
        val merged = SettingsCodec.applyRequest(state.settings, packet)
        state = state.copy(settings = merged, status = "Settings updated")
        return listOf(encode(SapCodec.SERVICE_SETTINGS, packet, "settings update", env))
    }

    /** Sends one phone notification to the watch through SAP notification service 7. */
    fun postNotification(notification: NotificationCodec.Notification): List<ProtocolCommand> {
        if (!state.sapReady ||
            state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE) ||
            !state.notificationCapabilityReady
        ) {
            return emptyList()
        }
        val sequence = notificationSequence++
        lastNotificationSequence = sequence
        val message = NotificationCodec.encode(notification, sequence)
        return listOf(
            encode(
                SapCodec.SERVICE_NOTIFICATIONS,
                message,
                "notification ${notification.packageName} seq=$sequence",
                environment(),
            )
        )
    }

    /**
     * Sends an incoming call to the watch over call service 3, matching the stock plugin
     * sequence: enable-notification, contact name, then ringing state.
     */
    fun postIncomingCall(
        phoneNumber: String,
        contactName: String,
        videoCall: Boolean = false,
        timestampMillis: Long = environment().nowMillis,
    ): List<ProtocolCommand> {
        if (!isCallServiceReady()) return emptyList()
        val env = environment()
        state = state.copy(status = "Incoming call sent to watch")
        return listOf(
            encode(
                SapCodec.SERVICE_CALL,
                CallCodec.enableNotification(true),
                "call enable notification",
                env,
            ),
            encode(
                SapCodec.SERVICE_CALL,
                CallCodec.contactName(
                    contactName = contactName,
                    phoneNumber = phoneNumber,
                    timestampMillis = timestampMillis,
                    videoCall = videoCall,
                ),
                "call contact name",
                env,
            ),
            encode(
                SapCodec.SERVICE_CALL,
                CallCodec.callState(CallCodec.CallState.RINGING),
                "call state ringing",
                env,
            ),
        )
    }

    /** Sends a call state change over call service 3. */
    fun postCallState(callState: CallCodec.CallState): List<ProtocolCommand> {
        if (!isCallServiceReady()) return emptyList()
        return listOf(
            encode(
                SapCodec.SERVICE_CALL,
                CallCodec.callState(callState),
                "call state ${callState.name.lowercase()}",
                environment(),
            )
        )
    }

    /** Sends a missed-call notification (id 6) or update (id 10) over call service 3. */
    fun postMissedCall(
        phoneNumber: String,
        contactName: String,
        timestampMillis: Long = environment().nowMillis,
        update: Boolean = false,
    ): List<ProtocolCommand> {
        if (!isCallServiceReady()) return emptyList()
        return listOf(
            encode(
                SapCodec.SERVICE_CALL,
                CallCodec.missedCall(
                    contactName = contactName,
                    phoneNumber = phoneNumber,
                    timestampMillis = timestampMillis,
                    update = update,
                ),
                if (update) "missed call update" else "missed call",
                environment(),
            )
        )
    }

    /** Sends the phone's Do Not Disturb state to the watch over service 7. */
    fun setNotificationMutePhoneNotifications(enabled: Boolean): List<ProtocolCommand> {
        notificationMutePhoneNotifications = enabled
        if (!state.sapReady ||
            state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)
        ) return emptyList()
        return listOf(
            encode(
                SapCodec.SERVICE_NOTIFICATIONS,
                NotificationCodec.mutePhoneNotificationsState(enabled),
                "mute phone notifications setting",
                environment(),
            ),
        )
    }

    fun setNotificationScreenOffOnly(enabled: Boolean): List<ProtocolCommand> {
        notificationScreenOffOnly = enabled
        if (!state.sapReady ||
            state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)
        ) return emptyList()
        return listOf(
            encode(
                SapCodec.SERVICE_NOTIFICATIONS,
                NotificationCodec.screenOffOnlyState(enabled),
                "notification inactive-only setting",
                environment(),
            ),
        )
    }

    fun postDndState(enabled: Boolean): List<ProtocolCommand> {
        if (!state.sapReady || state.setupStage !in setOf(SetupStage.IDLE, SetupStage.COMPLETE)) {
            return emptyList()
        }
        return listOf(
            encode(
                SapCodec.SERVICE_NOTIFICATIONS,
                NotificationCodec.dndState(enabled),
                "dnd state ${if (enabled) "on" else "off"}",
                environment(),
            )
        )
    }

    fun requestNotificationCapability(): List<ProtocolCommand> {
        if (!state.sapReady || state.notificationCapabilityReady) return emptyList()
        return listOf(
            encode(
                SapCodec.SERVICE_NOTIFICATIONS,
                NotificationCodec.iconCapabilityRequest,
                "notification capability request",
                environment(),
            )
        )
    }

    private fun isCallServiceReady(): Boolean =
        state.sapReady && state.setupStage in setOf(SetupStage.IDLE, SetupStage.COMPLETE)

    private fun handleCall(message: ByteArray): List<ProtocolCommand> {
        val command = CallCodec.parseBandCommand(message)
        if (command != null) {
            state = state.copy(status = "Call action from watch: ${command::class.simpleName}")
            onCallCommand?.invoke(command)
        } else {
            state = state.copy(status = "Call event from watch")
        }
        return emptyList()
    }

    private fun handleNotifications(message: ByteArray): List<ProtocolCommand> {
        val capability = NotificationCodec.parseIconCapability(message)
        if (capability != null) {
            state = state.copy(
                notificationCapabilityReady = true,
                status = "Notification capability ready (format=${capability.format})",
            )
            return emptyList()
        }
        val ack = NotificationCodec.parseAck(message)
        if (ack != null) {
            state = state.copy(
                status = if (ack.accepted) {
                    "Notification delivered seq=${ack.sequence}"
                } else {
                    "Notification rejected seq=${ack.sequence}"
                },
            )
            return emptyList()
        }
        val dndEnabled = NotificationCodec.parseDndState(message)
        if (dndEnabled != null) {
            state = state.copy(status = if (dndEnabled) "Watch DND enabled" else "Watch DND disabled")
            onDndStateChanged?.invoke(dndEnabled)
            return emptyList()
        }
        val mutePhoneNotifications = NotificationCodec.parseMutePhoneNotificationsState(message)
        if (mutePhoneNotifications != null) {
            notificationMutePhoneNotifications = mutePhoneNotifications
            state = state.copy(
                status = if (mutePhoneNotifications) {
                    "Watch mute-phone-notifications enabled"
                } else {
                    "Watch mute-phone-notifications disabled"
                },
            )
            onNotificationMutePhoneNotificationsChanged?.invoke(mutePhoneNotifications)
            return emptyList()
        }
        val screenOffOnly = NotificationCodec.parseScreenOffOnlyState(message)
        if (screenOffOnly != null) {
            notificationScreenOffOnly = screenOffOnly
            state = state.copy(
                status = if (screenOffOnly) {
                    "Watch inactive-only notifications enabled"
                } else {
                    "Watch inactive-only notifications disabled"
                },
            )
            onNotificationScreenOffOnlyChanged?.invoke(screenOffOnly)
            return emptyList()
        }
        val command = NotificationCodec.parseBandCommand(message)
        if (command != null) {
            state = state.copy(status = "Notification action from watch: ${command::class.simpleName}")
            onNotificationCommand?.invoke(command)
            return emptyList()
        }
        state = state.copy(status = "Notification event from watch")
        return emptyList()
    }

    fun syncTime(): List<ProtocolCommand> {
        val env = environment()
        if (!state.sapReady) {
            state = state.copy(status = "Waiting for watch connection")
            return emptyList()
        }
        val request = OobeCodec.initSettingsRequest(
            epochMillis = env.nowMillis,
            zoneOffsetSeconds = env.zoneOffsetMillis / 1000,
            localeId = env.localeId,
            hour24 = env.hour24,
        )
        state = state.copy(status = "Time and timezone sent to watch")
        return listOf(encode(SapCodec.SERVICE_OOBE, request, "sync time", env))
    }

    private fun beginHealthDataRequest(env: ProtocolEnvironment): ProtocolCommand? {
        if (!state.sapReady || !state.healthCapabilityReady) return null
        val now = env.nowMillis
        if (pendingHealthRequest != null && now - pendingHealthRequestAt < 45_000) return null
        val sequence = nextHealthSequence()
        pendingHealthRequest = sequence
        pendingHealthRequestAt = now
        return encode(SapCodec.SERVICE_HEALTH, HealthCodec.requestData(sequence, now),
            "health request data seq=$sequence", env)
    }

    private fun handleHealth(message: ByteArray, env: ProtocolEnvironment): List<ProtocolCommand> {
        val commands = mutableListOf<ProtocolCommand>()
        var payload = message
        var largeAck: ByteArray? = null
        val large = largeData.accept(message)
        if (large != null) {
            if (large.payload == null) {
                large.reply?.let { commands += encode(SapCodec.SERVICE_HEALTH, it, "large data ack", env) }
                return commands
            }
            largeAck = large.reply
            payload = large.payload
        }

        val previous = state.health
        val changedSource = sourceAddress != null &&
            !sourceAddress.equals(previous.stepSourceAddress, ignoreCase = true)
        val base = if (changedSource) previous.copy(
            steps = null, walkSteps = null, runSteps = null, distanceMeters = null,
            activeCalories = null, activeMinutes = null, stepHistory = emptyList(),
            stepRecords = emptyMap(), stepDay = null, stepsPartial = false,
            stepSourceAddress = sourceAddress,
        ) else previous
        val incoming = HealthCodec.handle(base, payload, env.nowMillis, env.zoneOffsetMillis)
        val accepted = incoming.reply != null && incoming.event == HealthEvent.SYNC_DATA
        val newHealth = if (accepted) {
            incoming.state.copy(lastSuccessfulSyncMillis = env.nowMillis)
        } else {
            incoming.state
        }
        state = state.copy(
            health = newHealth,
            status = incoming.status,
            lastSyncMillis = if (accepted || incoming.parsedDataTypes.isNotEmpty()) env.nowMillis
            else state.lastSyncMillis,
            lastRefreshMillis = if (accepted) env.nowMillis else state.lastRefreshMillis,
            refreshing = if (accepted) false else state.refreshing,
        )
        if (accepted || incoming.parsedDataTypes.isNotEmpty()) {
            log(env, "HEALTH", SapCodec.SERVICE_HEALTH, incoming.status, payload)
        }

        largeAck?.let { commands += encode(SapCodec.SERVICE_HEALTH, it, "large data ack", env) }
        incoming.reply?.let { reply ->
            commands += encode(SapCodec.SERVICE_HEALTH, reply, "health reply", env)
        }

        when (incoming.event) {
            HealthEvent.GM_CAPABILITY_REQUEST -> {
                if (!state.healthCapabilityReady && !healthCapabilityProbePending) {
                    healthCapabilityProbePending = true
                    commands += encode(SapCodec.SERVICE_HEALTH, HealthCodec.mobileCapabilityRequest,
                        "health capability probe", env).copy(delayMillis = 650)
                }
            }
            HealthEvent.WEARABLE_CAPABILITY_REQUEST -> {
                state = state.copy(
                    healthCapabilityReady = true,
                    status = "Health handshake ready",
                )
                healthCapabilityProbePending = false
                beginHealthDataRequest(env)?.let {
                    commands += it.copy(delayMillis = 250)
                }
            }
            HealthEvent.REQUEST_DATA -> {
                // The watch asked for phone-side data. The reply above acknowledges the
                // request with an empty successful result; watch data pull continues normally.
                pendingHealthRequest = null
            }
            HealthEvent.SYNC_DATA -> {
                if (incoming.reply != null) pendingHealthRequest = null
            }
            else -> Unit
        }
        return commands
    }

    private fun handleSettings(message: ByteArray, env: ProtocolEnvironment): List<ProtocolCommand> {
        SettingsCodec.parseSleepModeRequest(message)?.let { enabled ->
            state = state.copy(
                settings = state.settings.copy(sleepMode = enabled),
                status = if (enabled) "Watch sleep mode enabled" else "Watch sleep mode disabled",
            )
            onSleepModeChanged?.invoke(enabled)
            // Always ACK the watch's request so it enters/leaves Sleep mode even when the
            // phone cannot apply Bedtime mode (no rule, no policy access, or unsupported).
            return listOf(
                encode(
                    SapCodec.SERVICE_SETTINGS,
                    SettingsCodec.setSleepMode(enabled),
                    "sleep mode response",
                    env,
                )
            )
        }
        var changed = false
        BatteryCodec.parse(message)?.let { battery ->
            state = state.copy(battery = battery)
            changed = true
            onBatteryReading?.invoke(battery)
        }
        val merged = SettingsCodec.merge(state.settings, message)
        if (merged != state.settings) {
            state = state.copy(settings = merged)
            changed = true
            onSettingsChanged?.invoke(merged)
        }
        if (changed) {
            state = state.copy(status = "Settings updated")
        }
        return emptyList()
    }

    private fun nextHealthSequence(): Int {
        healthRequestSequence = if (healthRequestSequence >= 0xffff) 1 else healthRequestSequence + 1
        return healthRequestSequence
    }

    private fun encode(
        serviceId: Int,
        message: ByteArray,
        label: String,
        env: ProtocolEnvironment,
    ): ProtocolCommand {
        log(env, "TX", serviceId, label, message)
        val frames = SapCodec.encodeMessage(serviceId, message, transportMtu)
        return ProtocolCommand(frames = frames, label = label)
    }

    private fun describeReceive(serviceId: Int, message: ByteArray): String = when (serviceId) {
        SapCodec.SERVICE_HEALTH -> HealthCodec.describe(message) ?: "Health packet"
        SapCodec.SERVICE_OOBE -> "OOBE response ${OobeCodec.responseId(message) ?: "?"}"
        SapCodec.SERVICE_SETTINGS -> {
            val header = com.openfit3.protocol.core.SaMessageCodec.parseHeader(message)
            "Settings message ${header?.id ?: "?"}"
        }
        SapCodec.SERVICE_WATCHFACE -> WatchFaceCodec.describe(message)
        SapCodec.SERVICE_NOTIFICATIONS -> NotificationCodec.describe(message)
        SapCodec.SERVICE_CALL -> CallCodec.describe(message)
        SapCodec.SERVICE_QUICK_MESSAGES -> QuickMessageCodec.describe(message)
        SapCodec.SERVICE_OTA_TRANSFER -> OtaTransferCodec.describe(message)
        else -> "SAP service $serviceId"
    }

    private fun log(
        env: ProtocolEnvironment,
        direction: String,
        serviceId: Int?,
        summary: String,
        bytes: ByteArray,
    ) {
        val hex = if (bytes.size > MAX_LOG_BYTES) {
            bytes.copyOf(MAX_LOG_BYTES).hex() + " …(+${bytes.size - MAX_LOG_BYTES})"
        } else bytes.hex()
        logEntries.addLast(
            ProtocolLogEntry(
                timestamp = env.nowMillis,
                direction = direction,
                serviceId = serviceId,
                summary = summary,
                hex = hex,
            )
        )
        while (logEntries.size > MAX_LOG_ENTRIES) logEntries.removeFirst()
    }

    companion object {
        private const val MAX_LOG_ENTRIES = 200
        private const val MAX_LOG_BYTES = 512
    }
}
