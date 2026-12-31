package com.openfit3.protocol

import com.openfit3.protocol.codec.BatteryCodec
import com.openfit3.protocol.codec.OobeCodec
import com.openfit3.protocol.codec.OtaTransferCodec
import com.openfit3.protocol.codec.SettingsCodec
import com.openfit3.protocol.codec.WatchFaceCodec
import com.openfit3.protocol.codec.WatchFaceTransferCodec
import com.openfit3.protocol.codec.WaterCodec
import com.openfit3.protocol.core.SaMessageCodec
import com.openfit3.protocol.core.SapCodec
import com.openfit3.protocol.core.SapReassembler
import com.openfit3.protocol.core.ByteWriter
import com.openfit3.protocol.core.hexToBytes
import com.openfit3.protocol.core.toLowerHex
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OtaTransferCodecTest {
    @Test
    fun sendFileInfoMatchesSamsungBuilderLayout() {
        val message = OtaTransferCodec.sendFileInfoRequest(
            featureId = 6,
            fileName = "SM-R390_00110_256x402.bin",
            fileSize = 1_778_545,
        )
        val name = "SM-R390_00110_256x402.bin".encodeToByteArray()
        val expected = ByteWriter()
            .u8(0x01)
            .u8(3).u8(6)
            .u8(4).u8(name.size).bytes(name)
            .u8(5).le32(1_778_545)
            .toByteArray()
        assertContentEquals(expected, message)
        assertContentEquals(byteArrayOf(2), OtaTransferCodec.openBluetoothRequest)
        assertContentEquals(byteArrayOf(3), OtaTransferCodec.closeBluetoothRequest)
    }

    @Test
    fun parsesStrictOtaResponses() {
        val fileInfo = byteArrayOf(
            0x41,
            1, 1,
            2, 0,
            3, 6,
            6, 0x11, 0x22, 0x33, 0x44,
        )
        val parsed = requireNotNull(OtaTransferCodec.parseResponse(fileInfo))
        assertEquals(OtaTransferCodec.MSG_SEND_FILE_INFO, parsed.messageId)
        assertTrue(parsed.accepted)
        assertEquals(0, parsed.reason)
        assertEquals(6, parsed.featureId)
        assertEquals(0x44332211, parsed.availableMemory)

        val open = byteArrayOf(0x42, 1, 0, 2, 2)
        val openResult = requireNotNull(OtaTransferCodec.parseResponse(open))
        assertEquals(OtaTransferCodec.MSG_BT_OPEN, openResult.messageId)
        assertEquals(false, openResult.accepted)
        assertEquals(2, openResult.reason)
        assertNull(OtaTransferCodec.parseResponse(byteArrayOf(0x42, 1, 1, 2)))
        assertNull(OtaTransferCodec.parseResponse(byteArrayOf(0x01)))
    }
}

class WatchFaceTransferCodecTest {
    @Test
    fun crc32MatchesStandardVector() {
        assertEquals(0xCBF43926.toInt(), WatchFaceTransferCodec.crc32("123456789".encodeToByteArray()))
    }

    @Test
    fun fileMessageMatchesSppPathGrammar() {
        assertEquals(
            "33bin,/user/wf/SM-R390_00110_256x402.bin,1778545",
            WatchFaceTransferCodec.fileMessage(
                WatchFaceTransferCodec.WATCHFACE_DESTINATION,
                "SM-R390_00110_256x402.bin",
                1_778_545,
            ),
        )
    }

    @Test
    fun packetsSplitBlocksAndAppendBlockCrc() {
        // One full 960-byte block plus a short final block with CRC on each block end.
        val data = ByteArray(960 + 100) { (it * 13 and 0xff).toByte() }
        val packets = WatchFaceTransferCodec.packets(data, packetSize = 960, blockSize = 960 * 2)
        // Only one block (because 1060 < 1920), 2 full/partial chunks + CRC on the last.
        assertEquals(2, packets.size)
        assertEquals(960, packets[0].bytes.size)
        assertEquals(false, packets[0].blockEnd)
        assertEquals(104, packets[1].bytes.size)
        assertTrue(packets[1].blockEnd)
        assertTrue(packets[1].final)
        val crc = WatchFaceTransferCodec.crc32(data)
        assertEquals((crc and 0xff).toByte(), packets[1].bytes[100])
        assertEquals(((crc ushr 24) and 0xff).toByte(), packets[1].bytes[103])

        val twoBlocks = WatchFaceTransferCodec.packets(
            ByteArray(1920 + 1),
            packetSize = 960,
            blockSize = 1920,
        )
        // Block 1: two 960 chunks then zero-byte remainder + CRC; block 2: one byte + CRC.
        assertEquals(4, twoBlocks.size)
        assertTrue(twoBlocks[2].blockEnd && !twoBlocks[2].final)
        assertEquals(4, twoBlocks[2].bytes.size)
        assertTrue(twoBlocks[3].blockEnd && twoBlocks[3].final)
        assertEquals(5, twoBlocks[3].bytes.size)

        // Default Samsung sizing: 39,600-byte blocks are not a multiple of 960.
        // Each block still has 41 full packets plus a 240-byte remainder and 4-byte CRC.
        val samsungSized = WatchFaceTransferCodec.packets(ByteArray(39_600 + 240))
        assertEquals(43, samsungSized.size)
        assertTrue(samsungSized[41].blockEnd && !samsungSized[41].final)
        assertEquals(244, samsungSized[41].bytes.size)
        assertTrue(samsungSized[42].blockEnd && samsungSized[42].final)
        assertEquals(244, samsungSized[42].bytes.size)
    }
}

class SapCodecTest {
    @Test
    fun watchInfoFrameMatchesLivePcVector() {
        val encoded = SapCodec.encodeSingle(SapCodec.SERVICE_OOBE, OobeCodec.watchInfoRequest, 500)
        assertContentEquals(
            "000dc5c10040010101040200000005000e60ea".hexToBytes(),
            encoded,
        )
        val decoded = SapCodec.decodeFrame(encoded)
        assertEquals(1, decoded.serviceId)
        assertContentEquals(OobeCodec.watchInfoRequest, decoded.payload)
    }

    @Test
    fun capabilityReplyOnlyChangesOpcode() {
        val request = ByteArray(105)
        request[0] = 104
        request[1] = SapCodec.CAPABILITY_REQUEST.toByte()
        request[0x2c] = 1
        request[0x2d] = 0xf4.toByte()
        assertEquals(500, SapCodec.negotiatedTransportMtu(request))
        val response = SapCodec.capabilityResponse(request)
        assertEquals(SapCodec.CAPABILITY_RESPONSE, response[1].toInt() and 0xff)
        assertTrue(request.indices.filter { it != 1 }.all { request[it] == response[it] })
    }

    @Test
    fun fragmentedMessageRoundTripsThroughReassembler() {
        val payload = ByteArray(1000) { (it * 7 and 0xff).toByte() }
        val frames = SapCodec.encodeMessage(SapCodec.SERVICE_HEALTH, payload, 500)
        assertTrue(frames.size >= 3)
        val reassembler = SapReassembler()
        var result: Pair<Int, ByteArray>? = null
        frames.forEach { frame ->
            result = reassembler.push(SapCodec.decodeFrame(frame)) ?: result
        }
        val (service, decoded) = requireNotNull(result)
        assertEquals(SapCodec.SERVICE_HEALTH, service)
        assertContentEquals(payload, decoded)
    }

    @Test
    fun badCrcIsRejected() {
        val frame = SapCodec.encodeSingle(SapCodec.SERVICE_WATCHFACE, byteArrayOf(2), 500)
        frame[frame.lastIndex] = (frame.last().toInt() xor 1).toByte()
        assertFailsWith<IllegalArgumentException> { SapCodec.decodeFrame(frame) }
    }

    @Test
    fun saMessageHeaderAndParams() {
        val header = SaMessageCodec.header(SaMessageCodec.FORMAT_VARIABLE, SaMessageCodec.TYPE_RESPONSE, 34)
        assertEquals(0xe2, header.toInt() and 0xff)
        val parsed = requireNotNull(SaMessageCodec.parseHeader(byteArrayOf(header)))
        assertEquals(SaMessageCodec.FORMAT_VARIABLE, parsed.format)
        assertEquals(SaMessageCodec.TYPE_RESPONSE, parsed.type)
        assertEquals(34, parsed.id)
        val message = SaMessageCodec.fixedRequest(3, SaMessageCodec.byteParam(1, 7), SaMessageCodec.shortParam(2, 0x1234))
        assertContentEquals(byteArrayOf(0x03, 1, 7, 2, 0x34, 0x12), message)
    }

    @Test
    fun capabilityHeaderRoundTrip() {
        assertContentEquals(
            byteArrayOf(0x42, 5, 58, 6, 0),
            SaMessageCodec.fixedResponse(2, SaMessageCodec.byteParam(5, 58), SaMessageCodec.byteParam(6, 0)),
        )
        assertEquals(BatteryCodec.Reading(58, false), BatteryCodec.parse(byteArrayOf(0x42, 5, 58, 6, 0)))
        assertEquals(BatteryCodec.Reading(58, false), BatteryCodec.parse(byteArrayOf(0x42, 6, 0, 9, 77, 5, 58)))
        assertNull(BatteryCodec.parse(byteArrayOf(0x42, 5, 101, 6, 0)))
    }

    @Test
    fun oobeInitSettingsMatchesCapture() {
        val request = OobeCodec.initSettingsRequest(
            epochMillis = 1_700_000_000_000L,
            zoneOffsetSeconds = 3 * 3600,
            localeId = 57,
        )
        assertEquals(
            "830139000200030a313730303030303030300400302a0501",
            request.toLowerHex(),
        )
    }

    @Test
    fun waterRecordParsing() {
        // One water record: continuation 0, UUID 117 (16 bytes), start 1,
        // update 5, offset 3, total 161, unit 162.
        val start = (1_500_000_000L - 631_152_000L).toInt()
        val writer = ByteWriter()
            .u8(0x82).u8(3).u8(0xe0).u8(1).u8(0).u8(14)
            .u8(0) // no more records
            .u8(117).bytes(ByteArray(16) { 0x11 })
            .bytes(field(1, le32(start)))
            .bytes(field(5, le32(start)))
            .bytes(field(3, le32(10_800)))
            .bytes(field(161, leFloor(250f)))
            .bytes(field(162, leFloor(250f)))
        val intake = requireNotNull(WaterCodec.parse(writer.toByteArray())).single()
        assertEquals(1_500_000_000_000L, intake.start)
        assertEquals(250.0, intake.amountMl)
    }

    @Test
    fun settingsFullPacketParsing() {
        val packet = byteArrayOf(
            0x60, // response full settings, id 32
            2,
            SettingsCodec.P_BRIGHTNESS.toByte(), 7,
            SettingsCodec.P_TIMEOUT.toByte(), 0x3c, 0x00,
        )
        val state = SettingsCodec.merge(SettingsCodec.State(), packet)
        assertEquals(7, state.brightness)
        assertEquals(60, state.timeoutSeconds)
    }

    @Test
    fun watchBroadcastSettingsRequestsMergeIntoState() {
        // Captured from the watch: service 11 fixed request id 6, param 8, 1/0.
        val autoBrightnessOn = SettingsCodec.merge(
            SettingsCodec.State(),
            byteArrayOf(0x06, 0x08, 0x01),
        )
        assertEquals(true, autoBrightnessOn.autoBrightness)
        val autoBrightnessOff = SettingsCodec.merge(
            autoBrightnessOn,
            byteArrayOf(0x06, 0x08, 0x00),
        )
        assertEquals(false, autoBrightnessOff.autoBrightness)
        val theatreOn = SettingsCodec.merge(
            autoBrightnessOff,
            byteArrayOf(0x0d, 0x1b, 0x01),
        )
        assertEquals(true, theatreOn.theatreMode)
        val wristOn = SettingsCodec.merge(theatreOn, SettingsCodec.setRightWrist(true))
        assertEquals(true, wristOn.rightWrist)
        // Captured vibration broadcast uses message id 3, parameter 0, inverted semantics:
        // 0 means vibration enabled, 1 means vibration muted/off.
        val vibrationOn = SettingsCodec.merge(wristOn, byteArrayOf(0x03, 0x00, 0x00))
        assertEquals(1, vibrationOn.vibrationIntensity)
        val vibrationOff = SettingsCodec.merge(vibrationOn, byteArrayOf(0x03, 0x00, 0x01))
        assertEquals(0, vibrationOff.vibrationIntensity)
    }

    @Test
    fun settingsRequestAppliesOptimistically() {
        val display = SettingsCodec.setAlwaysOnDisplay(true)
        val state = SettingsCodec.applyRequest(SettingsCodec.State(), display)
        assertEquals(true, state.alwaysOnDisplay)
        val sleep = SettingsCodec.applyRequest(state, SettingsCodec.setSleepMode(true))
        assertEquals(true, sleep.sleepMode)
        val wrist = SettingsCodec.applyRequest(sleep, SettingsCodec.setRightWrist(true))
        assertEquals(true, wrist.rightWrist)
    }

    @Test
    fun watchFaceInstallAndSwitchPacketsMatchPluginBuilders() {
        // Captured watch-originated face switch: service 6 fixed request id 3.
        val capturedSwitch = byteArrayOf(0x03, 0x04, 0xfe.toByte(), 0x1d, 0x00)
        assertEquals(
            WatchFaceCodec.CurrentFaceInfo(254, 0),
            WatchFaceCodec.parseWatchFaceChanged(capturedSwitch),
        )
        assertNull(WatchFaceCodec.parseWatchFaceChanged(
            byteArrayOf(0x43, 0x04, 0x16, 0x1d, 0x00)
        ))
        // InstallBandFaceRequestBuilder: fixed request id 4, WF_ID(4), WF_SAMPLER_ID(29).
        assertContentEquals(
            byteArrayOf(0x04, 0x04, 0x16, 0x1d, 0x00),
            WatchFaceCodec.installFaceRequest(22, 0),
        )
        assertContentEquals(
            byteArrayOf(0x05, 0x04, 0x16, 0x1d, 0x00),
            WatchFaceCodec.deleteFaceRequest(22, 0),
        )
        // InstallBandFaceResponseParser: [22, status, 4, id, 29, sampler].
        assertEquals(
            WatchFaceCodec.InstallResult(22, 0, 1),
            WatchFaceCodec.parseInstallFaceResponse(
                byteArrayOf(0x44, 0x16, 0x01, 0x04, 0x16, 0x1d, 0x00)
            ),
        )
        assertEquals(
            WatchFaceCodec.UninstallResult(22, 0, true),
            WatchFaceCodec.parseUninstallFaceResponse(
                byteArrayOf(0x45, 0x04, 0x16, 0x1d, 0x00, 0x1a, 0x01)
            ),
        )
    }

    @Test
    fun watchFaceRequestsAndParsers() {
        assertContentEquals(byteArrayOf(0), WatchFaceCodec.allFacesInfoRequest)
        assertContentEquals(byteArrayOf(1), WatchFaceCodec.installedFacesRequest)
        assertContentEquals(byteArrayOf(2), WatchFaceCodec.currentFaceRequest)
        assertContentEquals(byteArrayOf(9), WatchFaceCodec.currentOrderRequest)

        // SetCurrentOrderRequestBuilder: fixed request id 10, type(25), count, pairs.
        assertContentEquals(
            byteArrayOf(0x0a, 25, 2, 2, 4, 22, 29, 0, 4, 110, 29, 0),
            WatchFaceCodec.setOrderRequest(
                WatchFaceCodec.ORDER_TYPE_CUSTOM,
                listOf(WatchFaceCodec.FaceRef(22, 0), WatchFaceCodec.FaceRef(110, 0)),
            ),
        )
        assertEquals(
            WatchFaceCodec.OrderTypeInfo(WatchFaceCodec.ORDER_TYPE_RECENT),
            WatchFaceCodec.parseCurrentOrderResponse(byteArrayOf(0x49, 25, 1)),
        )
        assertEquals(
            WatchFaceCodec.OrderInfo(
                WatchFaceCodec.ORDER_TYPE_CUSTOM,
                listOf(WatchFaceCodec.FaceRef(22, 0), WatchFaceCodec.FaceRef(110, 0)),
            ),
            WatchFaceCodec.parseSetOrderResponse(
                byteArrayOf(0x4a, 25, 2, 2, 4, 22, 29, 0, 4, 110, 29, 0),
            ),
        )
        assertNull(WatchFaceCodec.parseCurrentOrderResponse(byteArrayOf(0x49, 25, 9)))
        assertNull(WatchFaceCodec.parseSetOrderResponse(byteArrayOf(0x4a, 25, 2, 1, 4, 22)))

        val name = "wf_name-00007".encodeToByteArray()
        val version = "1.0.0".encodeToByteArray()
        val currentEntry = byteArrayOf(24, 3, 4, 5, 8, 2, 11, 1)
        val namedEntry = byteArrayOf(
            24, 5,
            4, 7,
            8, 0,
            11, 0,
            6, name.size.toByte(),
        ) + name + byteArrayOf(5, version.size.toByte()) + version
        val allFaces = byteArrayOf(0x40, 0, 5, 1, 20, 2, 2, 3, 2) + currentEntry + namedEntry

        val info = requireNotNull(WatchFaceCodec.parseAllFacesInfo(allFaces))
        assertEquals(5, info.currentId)
        assertEquals(20, info.maximum)
        assertEquals(2, info.faces.size)
        assertEquals(WatchFaceCodec.InstalledFace(5, 2, null, true), info.faces[0])
        assertEquals(7, info.faces[1].id)
        assertEquals("wf_name-00007", info.faces[1].name)
        assertEquals("1.0.0", info.faces[1].version)
        assertTrue(info.faces[1].remotelyAddressable)

        val list = byteArrayOf(0x41, 3, 1) + currentEntry
        assertEquals(info.faces.take(1), WatchFaceCodec.parseInstalledFaces(list))

        val current = requireNotNull(WatchFaceCodec.parseCurrentFaceInfo(byteArrayOf(0x42, 4, 7, 29, 0)))
        assertEquals(WatchFaceCodec.CurrentFaceInfo(7, 0), current)
        assertEquals(WatchFaceCodec.CurrentFaceInfo(7, 0),
            WatchFaceCodec.resolveCurrentFace(current, info.faces))

        // Unknown field widths fail closed instead of being scanned for IDs.
        assertNull(WatchFaceCodec.parseInstalledFaces(byteArrayOf(0x41, 3, 1, 24, 1, 99, 1)))
        assertNull(WatchFaceCodec.parseAllFacesInfo(allFaces.copyOf().also { it[3] = 0 }))
        assertNull(WatchFaceCodec.parseCurrentFaceInfo(byteArrayOf(0x42, 4, 7, 29, 0, 0)))
    }

    private fun field(id: Int, value: ByteArray) = byteArrayOf(id.toByte()) + value

    private fun le32(value: Int) = byteArrayOf(
        value.toByte(), (value ushr 8).toByte(), (value ushr 16).toByte(), (value ushr 24).toByte(),
    )

    private fun leFloor(value: Float): ByteArray = le32(value.toRawBits())
}
