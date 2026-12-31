package com.openfit3.protocol

import com.openfit3.protocol.codec.HealthCodec
import com.openfit3.protocol.codec.NotificationCodec
import com.openfit3.protocol.codec.OobeCodec
import com.openfit3.protocol.codec.OtaTransferCodec
import com.openfit3.protocol.codec.QuickMessageCodec
import com.openfit3.protocol.codec.SettingsCodec
import com.openfit3.protocol.codec.WatchFaceCodec
import com.openfit3.protocol.core.SapCodec
import com.openfit3.protocol.core.SapReassembler
import com.openfit3.protocol.session.Fit3ProtocolSession
import com.openfit3.protocol.session.ProtocolCommand
import com.openfit3.protocol.session.ProtocolEnvironment
import com.openfit3.protocol.session.SetupStage
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ProtocolSessionTest {
    private var now = 1_792_000_000_000L
    private var offsetMillis = 0
    private val session = Fit3ProtocolSession(environment = {
        ProtocolEnvironment(nowMillis = now, zoneOffsetMillis = offsetMillis)
    })

    private fun capabilityRequest(): ByteArray = ByteArray(105).also {
        it[0] = 104
        it[1] = SapCodec.CAPABILITY_REQUEST.toByte()
        it[0x2c] = 1
        it[0x2d] = 0xf4.toByte()
    }

    private fun sapFrames(serviceId: Int, payload: ByteArray): List<ByteArray> =
        SapCodec.encodeMessage(serviceId, payload, 500)

    private fun receive(serviceId: Int, payload: ByteArray): List<ProtocolCommand> {
        val commands = mutableListOf<ProtocolCommand>()
        sapFrames(serviceId, payload).forEach { frame ->
            commands += session.handleNotification(frame)
        }
        return commands
    }

    private fun decodeMessage(commands: List<ProtocolCommand>, serviceId: Int): ByteArray {
        val reassembler = SapReassembler()
        var result: ByteArray? = null
        commands.flatMap { it.frames }.forEach { frame ->
            val assembled = reassembler.push(SapCodec.decodeFrame(frame))
            if (assembled != null && assembled.first == serviceId) result = assembled.second
        }
        return requireNotNull(result)
    }

    @Test
    fun capabilityStartsSapAndOobeHandshake() {
        val commands = session.handleNotification(capabilityRequest())
        assertEquals(2, commands.size)
        assertTrue(session.state.sapReady)
        assertEquals(SetupStage.WAIT_INFO, session.state.setupStage)
        val rawResponse = commands[0].frames.single()
        assertEquals(105, rawResponse.size)
        assertEquals(SapCodec.CAPABILITY_RESPONSE, rawResponse[1].toInt() and 0xff)
        val watchInfoFrame = commands[1].frames.single()
        val fragment = SapCodec.decodeFrame(watchInfoFrame)
        assertEquals(SapCodec.SERVICE_OOBE, fragment.serviceId)
        assertContentEquals(OobeCodec.watchInfoRequest, fragment.payload)
    }

    @Test
    fun fullOobeSetupThenHealthHandshakeAndDataPull() {
        session.handleNotification(capabilityRequest())

        val deviceStatus = session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x41)).single())
        assertEquals(SetupStage.WAIT_DEVICE, session.state.setupStage)
        assertContentEquals(OobeCodec.deviceStatusRequest, decodeMessage(deviceStatus, SapCodec.SERVICE_OOBE))

        val initSettings = session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x42)).single())
        assertEquals(SetupStage.WAIT_SETTINGS, session.state.setupStage)
        assertContentEquals(
            OobeCodec.initSettingsRequest(now, offsetMillis / 1000, SettingsCodec.DEFAULT_LOCALE_ID, true),
            decodeMessage(initSettings, SapCodec.SERVICE_OOBE),
        )

        val agreement = session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x43)).single())
        assertEquals(SetupStage.WAIT_AGREEMENT, session.state.setupStage)
        assertContentEquals(OobeCodec.userAgreementRequest, decodeMessage(agreement, SapCodec.SERVICE_OOBE))

        val completed = session.handleNotification(
            sapFrames(
                SapCodec.SERVICE_OOBE,
                byteArrayOf(0x44) + "R390XXU1AZA3".encodeToByteArray(),
            ).single()
        )
        assertEquals(SetupStage.COMPLETE, session.state.setupStage)
        assertEquals("R390XXU1AZA3", session.state.softwareVersion)
        assertEquals(12, completed.size)
        assertContentEquals(WatchFaceCodec.currentFaceRequest,
            decodeMessage(listOf(completed[0]), SapCodec.SERVICE_WATCHFACE))
        assertEquals(120, completed[1].delayMillis)
        assertContentEquals(WatchFaceCodec.allFacesInfoRequest,
            decodeMessage(listOf(completed[1]), SapCodec.SERVICE_WATCHFACE))
        assertEquals(240, completed[2].delayMillis)
        assertContentEquals(WatchFaceCodec.currentOrderRequest,
            decodeMessage(listOf(completed[2]), SapCodec.SERVICE_WATCHFACE))
        assertEquals(300, completed[3].delayMillis)
        assertContentEquals(com.openfit3.protocol.codec.BatteryCodec.request,
            decodeMessage(listOf(completed[3]), SapCodec.SERVICE_SETTINGS))
        assertEquals(480, completed[4].delayMillis)
        assertContentEquals(SettingsCodec.fullSettingsRequest,
            decodeMessage(listOf(completed[4]), SapCodec.SERVICE_SETTINGS))
        assertEquals(650, completed[5].delayMillis)
        assertContentEquals(NotificationCodec.iconCapabilityRequest,
            decodeMessage(listOf(completed[5]), SapCodec.SERVICE_NOTIFICATIONS))
        assertEquals(700, completed[6].delayMillis)
        assertContentEquals(
            NotificationCodec.mutePhoneNotificationsState(false),
            decodeMessage(listOf(completed[6]), SapCodec.SERVICE_NOTIFICATIONS),
        )
        assertEquals(730, completed[7].delayMillis)
        assertContentEquals(
            NotificationCodec.screenOffOnlyState(false),
            decodeMessage(listOf(completed[7]), SapCodec.SERVICE_NOTIFICATIONS),
        )
        assertEquals(900, completed[8].delayMillis)
        assertContentEquals(HealthCodec.mobileCapabilityRequest,
            decodeMessage(listOf(completed[8]), SapCodec.SERVICE_HEALTH))
        assertEquals(1050, completed[9].delayMillis)
        assertContentEquals(
            QuickMessageCodec.quickResponseSwitchEnabled(true),
            decodeMessage(listOf(completed[9]), SapCodec.SERVICE_QUICK_MESSAGES),
        )
        assertEquals(1110, completed[10].delayMillis)
        assertContentEquals(
            QuickMessageCodec.quickResponseList(QuickMessageCodec.DEFAULT_QUICK_RESPONSES),
            decodeMessage(listOf(completed[10]), SapCodec.SERVICE_QUICK_MESSAGES),
        )
        assertEquals(1170, completed[11].delayMillis)
        assertContentEquals(
            QuickMessageCodec.callRejectList(QuickMessageCodec.DEFAULT_CALL_REJECT_MESSAGES),
            decodeMessage(listOf(completed[11]), SapCodec.SERVICE_QUICK_MESSAGES),
        )

        // Health GM capability handshake.
        val gmRequest = byteArrayOf(
            0xa2.toByte(), 0x02,
            0xe0.toByte(), 0x17, 0x27,
            0xe1.toByte(), 0x2d, 0x01,
        )
        val gmCommands = receive(SapCodec.SERVICE_HEALTH, gmRequest)
        val gmReply = decodeMessage(gmCommands, SapCodec.SERVICE_HEALTH)
        assertEquals(0xe2, gmReply[0].toInt() and 0xff)
        assertEquals(6, gmReply[1].toInt() and 0xff)

        // Wearable capability request -> fragmented capability response + REQUEST_DATA.
        val wearableRequest = byteArrayOf(
            0xa0.toByte(), 0x17,
            0xe0.toByte(), 0x3a, 0x27,
            0xa0.toByte(), 0x01,
            0xa1.toByte(), 0x04, 0x33,
            0xa3.toByte(), 0x11,
        )
        val capabilityCommands = receive(SapCodec.SERVICE_HEALTH, wearableRequest)
        assertTrue(session.state.healthCapabilityReady)
        val capabilityReply = decodeMessage(listOf(capabilityCommands.first()), SapCodec.SERVICE_HEALTH)
        assertEquals(0xe0, capabilityReply[0].toInt() and 0xff)
        assertTrue(capabilityReply.size > 40)
        assertTrue(capabilityReply.any { (it.toInt() and 0xff) == 0xc3 })
        val requestDataCommand = capabilityCommands.first { it.label.startsWith("health request data") }
        assertEquals(250, requestDataCommand.delayMillis)
        val requestData = decodeMessage(listOf(requestDataCommand), SapCodec.SERVICE_HEALTH)
        assertEquals(3, requestData[0].toInt() and 0xff)
        assertEquals(10001, HealthCodec.sequence(requestData))

        // Sync data: heart rate record updates HealthState and emits sequence ACK.
        val start = now - 120_000L
        val end = now - 60_000L
        fun le4(value: Int) = byteArrayOf(
            value.toByte(), (value ushr 8).toByte(), (value ushr 16).toByte(), (value ushr 24).toByte(),
        )
        fun time(millis: Long) = le4((millis / 1000L - 631_152_000L).toInt())
        val record = byteArrayOf(1) + time(start) + byteArrayOf(2) + time(end) + byteArrayOf(32, 75)
        val syncPacket = byteArrayOf(0x82.toByte(), 3, 0xe0.toByte(), 0x6d, 0x28, 10, 0) +
            le4(record.size) + record
        val syncCommands = receive(SapCodec.SERVICE_HEALTH, syncPacket)
        assertEquals(75, session.state.health.heartRate)
        assertEquals(end, session.state.health.heartRateAt)
        val ack = decodeMessage(syncCommands, SapCodec.SERVICE_HEALTH)
        assertContentEquals(
            byteArrayOf(0x42, 0x02, 0xe0.toByte(), 0x6d, 0x28, 0x04, 0x02, 0x01, 0x01),
            ack,
        )
    }

    @Test
    fun batteryResponseUpdatesState() {
        session.handleNotification(capabilityRequest())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x41)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x42)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x43)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x44)).single())
        val batteryReadings = mutableListOf<com.openfit3.protocol.codec.BatteryCodec.Reading>()
        session.onBatteryReading = { batteryReadings += it }
        val battery = byteArrayOf(0x42, 5, 58, 6, 0)
        session.handleNotification(sapFrames(SapCodec.SERVICE_SETTINGS, battery).single())
        assertNotNull(session.state.battery)
        assertEquals(58, session.state.battery?.percent)
        assertEquals(false, session.state.battery?.charging)
        assertEquals(
            listOf(com.openfit3.protocol.codec.BatteryCodec.Reading(58, false)),
            batteryReadings,
        )
        session.handleNotification(
            sapFrames(SapCodec.SERVICE_SETTINGS, byteArrayOf(0x42, 5, 101, 6, 0)).single(),
        )
        assertEquals(1, batteryReadings.size)
    }

    @Test
    fun applySettingsSendsPacketAndUpdatesState() {
        assertTrue(session.applySettings(SettingsCodec.setAlwaysOnDisplay(true)).isEmpty())
        session.handleNotification(capabilityRequest())
        val packet = SettingsCodec.setAlwaysOnDisplay(true)
        val commands = session.applySettings(packet)
        assertEquals(1, commands.size)
        assertEquals("settings update", commands.single().label)
        assertContentEquals(packet, decodeMessage(commands, SapCodec.SERVICE_SETTINGS))
        assertEquals(true, session.state.settings.alwaysOnDisplay)
    }

    @Test
    fun watchInitiatedDisplaySettingUpdatesState() {
        session.handleNotification(capabilityRequest())
        var observed: SettingsCodec.State? = null
        session.onSettingsChanged = { observed = it }
        val commands = receive(SapCodec.SERVICE_SETTINGS, byteArrayOf(0x06, 0x08, 0x01))
        assertTrue(commands.isEmpty())
        assertEquals(true, session.state.settings.autoBrightness)
        assertEquals(true, observed?.autoBrightness)
        receive(SapCodec.SERVICE_SETTINGS, byteArrayOf(0x06, 0x08, 0x00))
        assertEquals(false, session.state.settings.autoBrightness)
    }

    @Test
    fun watchMutePhoneNotificationsSettingUpdatesCallback() {
        session.handleNotification(capabilityRequest())
        val events = mutableListOf<Boolean>()
        session.onNotificationMutePhoneNotificationsChanged = { events += it }
        val commands = receive(SapCodec.SERVICE_NOTIFICATIONS, byteArrayOf(0x17, 0x14, 0x01))
        assertTrue(commands.isEmpty())
        receive(SapCodec.SERVICE_NOTIFICATIONS, byteArrayOf(0x17, 0x14, 0x00))
        assertEquals(listOf(true, false), events)
    }

    @Test
    fun watchInactiveOnlyNotificationSettingUpdatesCallback() {
        session.handleNotification(capabilityRequest())
        val events = mutableListOf<Boolean>()
        session.onNotificationScreenOffOnlyChanged = { events += it }
        receive(SapCodec.SERVICE_NOTIFICATIONS, byteArrayOf(0x18, 0x14, 0x00))
        receive(SapCodec.SERVICE_NOTIFICATIONS, byteArrayOf(0x18, 0x14, 0x01))
        assertEquals(listOf(true, false), events)
    }

    @Test
    fun watchInitiatedFaceSwitchUpdatesCurrentFace() {
        session.handleNotification(capabilityRequest())
        val events = mutableListOf<WatchFaceCodec.CurrentFaceInfo>()
        session.onWatchFaceChanged = { events += it }
        val commands = receive(SapCodec.SERVICE_WATCHFACE, byteArrayOf(0x03, 0x04, 0xfe.toByte(), 0x1d, 0x00))
        assertTrue(commands.isEmpty())
        assertEquals(254, session.state.currentWatchFaceId)
        assertEquals(0, session.state.currentWatchFaceSampler)
        assertEquals(listOf(WatchFaceCodec.CurrentFaceInfo(254, 0)), events)
    }

    @Test
    fun setAndDeleteWatchFaceSendService6Requests() {
        session.handleNotification(capabilityRequest())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x41)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x42)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x43)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x44)).single())
        val setCommands = session.setCurrentWatchFace(22, 0)
        assertEquals(1, setCommands.size)
        assertContentEquals(
            WatchFaceCodec.setCurrentFaceRequest(22, 0),
            decodeMessage(setCommands, SapCodec.SERVICE_WATCHFACE),
        )
        assertEquals(22, session.state.currentWatchFaceId)
        val deleteCommands = session.deleteWatchFace(22, 0)
        assertEquals(1, deleteCommands.size)
        assertContentEquals(
            WatchFaceCodec.deleteFaceRequest(22, 0),
            decodeMessage(deleteCommands, SapCodec.SERVICE_WATCHFACE),
        )
    }

    @Test
    fun watchFaceFetchUpdatesStateAndResolvesCurrentFace() {
        session.handleNotification(capabilityRequest())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x41)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x42)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x43)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x44)).single())
        assertTrue(session.state.watchFacesLoading)

        val entryCurrent = byteArrayOf(24, 3, 4, 5, 8, 2, 11, 1)
        val entryOther = byteArrayOf(24, 3, 4, 7, 8, 1, 11, 0)
        val allFaces = byteArrayOf(0x40, 0, 5, 1, 20, 2, 2, 3, 2) + entryCurrent + entryOther
        val commands = receive(SapCodec.SERVICE_WATCHFACE, allFaces)
        assertTrue(commands.isEmpty())
        assertEquals(2, session.state.watchFaces.size)
        assertEquals(5, session.state.currentWatchFaceId)
        assertEquals(2, session.state.currentWatchFaceSampler)
        assertEquals(20, session.state.watchFaceMaximum)
        assertTrue(session.state.watchFacesReady)
        assertTrue(!session.state.watchFacesLoading)

        receive(SapCodec.SERVICE_WATCHFACE, byteArrayOf(0x42, 4, 7, 29, 1))
        assertEquals(7, session.state.currentWatchFaceId)
        assertEquals(1, session.state.currentWatchFaceSampler)
    }

    @Test
    fun ambiguousCurrentFaceRequestsFullFaceList() {
        session.handleNotification(capabilityRequest())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x41)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x42)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x43)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x44)).single())

        val entryShort = byteArrayOf(24, 3, 4, 5, 8, 2, 11, 0)
        val name = "wf_name-00261".encodeToByteArray()
        val entryLong = byteArrayOf(24, 4, 4, 5, 8, 2, 11, 0, 6, name.size.toByte()) + name
        val installed = byteArrayOf(0x41, 3, 2) + entryShort + entryLong
        receive(SapCodec.SERVICE_WATCHFACE, installed)
        assertEquals(2, session.state.watchFaces.size)
        assertEquals(261, session.state.watchFaces.last().id)

        val commands = receive(SapCodec.SERVICE_WATCHFACE, byteArrayOf(0x42, 4, 5, 29, 2))
        assertEquals(1, commands.size)
        assertContentEquals(
            WatchFaceCodec.allFacesInfoRequest,
            decodeMessage(commands, SapCodec.SERVICE_WATCHFACE),
        )
    }

    @Test
    fun watchFaceInstallCallbackAndOtaControlRoundTrip() {
        session.handleNotification(capabilityRequest())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x41)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x42)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x43)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x44)).single())

        var installResult: WatchFaceCodec.InstallResult? = null
        var otaResponse: OtaTransferCodec.Response? = null
        session.onWatchFaceInstallResponse = { installResult = it }
        session.onOtaTransferResponse = { otaResponse = it }

        val installCommands = session.installWatchFace(110, 0)
        assertEquals("Installing watch face", session.state.watchFaceAction)
        assertContentEquals(
            WatchFaceCodec.installFaceRequest(110, 0),
            decodeMessage(installCommands, SapCodec.SERVICE_WATCHFACE),
        )
        val installResponse = byteArrayOf(0x44, 22, 1, 4, 110, 29, 0)
        receive(SapCodec.SERVICE_WATCHFACE, installResponse)
        assertEquals(WatchFaceCodec.InstallResult(110, 0, 1), installResult)
        assertEquals("Installing watch face", session.state.watchFaceAction)
        session.finishWatchFaceAction("Done")
        assertTrue(session.state.watchFaceAction == null)

        val fileInfoCommands = session.requestWatchFaceFileTransfer("SM-R390_00110_256x402.bin", 1_778_545)
        assertContentEquals(
            OtaTransferCodec.sendFileInfoRequest(6, "SM-R390_00110_256x402.bin", 1_778_545),
            decodeMessage(fileInfoCommands, SapCodec.SERVICE_OTA_TRANSFER),
        )
        assertContentEquals(
            OtaTransferCodec.openBluetoothRequest,
            decodeMessage(session.requestOtaBluetoothOpen(), SapCodec.SERVICE_OTA_TRANSFER),
        )
        assertContentEquals(
            OtaTransferCodec.closeBluetoothRequest,
            decodeMessage(session.requestOtaBluetoothClose(), SapCodec.SERVICE_OTA_TRANSFER),
        )

        val otaReply = byteArrayOf(0x41, 1, 1, 2, 0, 3, 6, 6, 0x11, 0x22, 0x33, 0x44)
        receive(SapCodec.SERVICE_OTA_TRANSFER, otaReply)
        assertEquals(6, otaResponse?.featureId)
        assertTrue(otaResponse?.accepted == true)
    }

    @Test
    fun watchFaceOrderSyncAndReorder() {
        session.handleNotification(capabilityRequest())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x41)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x42)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x43)).single())
        session.handleNotification(sapFrames(SapCodec.SERVICE_OOBE, byteArrayOf(0x44)).single())

        val currentEntry = byteArrayOf(24, 3, 4, 5, 8, 2, 11, 1)
        val entryA = byteArrayOf(24, 3, 4, 22, 8, 0, 11, 0)
        val entryB = byteArrayOf(24, 3, 4, 110, 8, 0, 11, 0)
        val allFaces = byteArrayOf(0x40, 0, 5, 1, 20, 2, 3, 3, 3) + currentEntry + entryA + entryB
        receive(SapCodec.SERVICE_WATCHFACE, allFaces)
        assertEquals(listOf(5, 22, 110), session.state.watchFaces.map { it.id })

        receive(SapCodec.SERVICE_WATCHFACE, byteArrayOf(0x49, 25, 1))
        assertEquals(WatchFaceCodec.ORDER_TYPE_RECENT, session.state.watchFaceOrderType)

        val reorderCommands = session.reorderWatchFaces(
            listOf(WatchFaceCodec.FaceRef(110, 0), WatchFaceCodec.FaceRef(5, 2)),
        )
        assertContentEquals(
            WatchFaceCodec.setOrderRequest(
                WatchFaceCodec.ORDER_TYPE_CUSTOM,
                listOf(
                    WatchFaceCodec.FaceRef(110, 0),
                    WatchFaceCodec.FaceRef(5, 2),
                    WatchFaceCodec.FaceRef(22, 0),
                ),
            ),
            decodeMessage(reorderCommands, SapCodec.SERVICE_WATCHFACE),
        )
        assertEquals(listOf(110, 5, 22), session.state.watchFaces.map { it.id })
        assertEquals(WatchFaceCodec.ORDER_TYPE_CUSTOM, session.state.watchFaceOrderType)

        receive(
            SapCodec.SERVICE_WATCHFACE,
            byteArrayOf(0x4a, 25, 2, 3, 4, 110, 29, 0, 4, 5, 29, 2, 4, 22, 29, 0),
        )
        assertEquals(listOf(110, 5, 22), session.state.watchFaces.map { it.id })
        assertEquals(WatchFaceCodec.ORDER_TYPE_CUSTOM, session.state.watchFaceOrderType)

        receive(SapCodec.SERVICE_WATCHFACE, byteArrayOf(0x45, 4, 22, 29, 0, 26, 1))
        assertEquals(listOf(110, 5), session.state.watchFaces.map { it.id })
        assertEquals(listOf(110, 5), session.state.watchFaceOrder.map { it.id })

        // A newly installed face discovered by a later list refresh is appended at the end.
        val entryNew = byteArrayOf(24, 3, 4, 200.toByte(), 8, 0, 11, 0)
        val updatedList = byteArrayOf(0x40, 0, 5, 1, 20, 2, 4, 3, 4) +
            byteArrayOf(24, 3, 4, 5, 8, 2, 11, 1) + entryA + entryNew + entryB
        receive(SapCodec.SERVICE_WATCHFACE, updatedList)
        assertEquals(listOf(110, 5, 22, 200), session.state.watchFaces.map { it.id })
        assertEquals(listOf(110, 5, 22, 200), session.state.watchFaceOrder.map { it.id })
    }

    @Test
    fun cachedWatchFacesRestoreForDisconnectedCarousel() {
        val fresh = Fit3ProtocolSession(environment = {
            ProtocolEnvironment(nowMillis = now, zoneOffsetMillis = offsetMillis)
        })
        val cached = listOf(
            WatchFaceCodec.InstalledFace(110, 0, "Big hours", true),
            WatchFaceCodec.InstalledFace(254, 0, "My photo", false),
        )
        fresh.restoreCachedWatchFaces(cached)
        assertEquals(listOf(110, 254), fresh.state.watchFaces.map { it.id })
        assertEquals(listOf(110, 254), fresh.state.watchFaceOrder.map { it.id })
        assertEquals(110, fresh.state.currentWatchFaceId)
        assertTrue(fresh.state.watchFacesReady)
        assertEquals(false, fresh.state.watchFacesLoading)
    }

    @Test
    fun persistedWatchDataRestoresBeforeSync() {
        val fresh = Fit3ProtocolSession(environment = {
            ProtocolEnvironment(nowMillis = now, zoneOffsetMillis = offsetMillis)
        })
        fresh.restorePersistedWatchData(
            softwareVersion = "R390XXU1AZA3",
            batteryPercent = 78,
            batteryCharging = false,
            lastSyncMillis = now - 60_000L,
            currentWatchFaceId = 106,
            currentWatchFaceSampler = 2,
            settings = SettingsCodec.State(autoBrightness = true, rightWrist = true),
        )
        assertEquals("R390XXU1AZA3", fresh.state.softwareVersion)
        assertEquals(true, fresh.state.settings.autoBrightness)
        assertEquals(true, fresh.state.settings.rightWrist)
        assertEquals(78, fresh.state.battery?.percent)
        assertEquals(false, fresh.state.battery?.charging)
        assertEquals(now - 60_000L, fresh.state.lastSyncMillis)
        assertEquals(106, fresh.state.currentWatchFaceId)
        assertEquals(2, fresh.state.currentWatchFaceSampler)

        fresh.restorePersistedWatchData(
            softwareVersion = "OTHER",
            batteryPercent = 10,
            batteryCharging = true,
            lastSyncMillis = now,
            currentWatchFaceId = 28,
            currentWatchFaceSampler = 1,
        )
        assertEquals("R390XXU1AZA3", fresh.state.softwareVersion)
        assertEquals(78, fresh.state.battery?.percent)
        assertEquals(now - 60_000L, fresh.state.lastSyncMillis)
        assertEquals(106, fresh.state.currentWatchFaceId)
        assertEquals(2, fresh.state.currentWatchFaceSampler)
    }

    @Test
    fun invalidFramesAreIgnored() {
        assertTrue(session.handleNotification(byteArrayOf(1, 2, 3)).isEmpty())
        assertTrue(session.handleNotification(ByteArray(105)).isEmpty())
        assertEquals("Not connected", session.state.status)
    }
}
