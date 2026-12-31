package com.openfit3.protocol

import com.openfit3.protocol.codec.CallCodec
import com.openfit3.protocol.core.SapCodec
import com.openfit3.protocol.core.SapReassembler
import com.openfit3.protocol.core.hexToBytes
import com.openfit3.protocol.session.Fit3ProtocolSession
import com.openfit3.protocol.session.ProtocolEnvironment
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CallCodecTest {
    @Test
    fun fixedPacketsMatchCallPacketConstructor() {
        assertContentEquals("08 01".hexToBytes(), CallCodec.enableNotification(true))
        assertContentEquals("08 00".hexToBytes(), CallCodec.enableNotification(false))
        assertContentEquals("03 01".hexToBytes(), CallCodec.callState(CallCodec.CallState.RINGING))
        assertContentEquals("03 02".hexToBytes(), CallCodec.callState(CallCodec.CallState.OFFHOOK))
        assertContentEquals("03 00".hexToBytes(), CallCodec.callState(CallCodec.CallState.IDLE))
        assertContentEquals("00".hexToBytes(), CallCodec.silenceRingerToGear())
        assertContentEquals("07".hexToBytes(), CallCodec.missedCallDeleteFromMobile())
        assertContentEquals("0c".hexToBytes(), CallCodec.voiceMailDeleteFromMobile())
    }

    @Test
    fun contactNamePacketMatchesStockFieldOrderAndWidths() {
        val timestamp = 0x0102_0304_0506_0708L
        val appId = CallCodec.APP_ID.encodeToByteArray()
        val expected = buildList {
            add(0x82.toByte()) // variable request, message id 2
            add(7) // param count
            add(0) // call type voice
            add(1)
            add(7) // sequence id int = 1
            addAll(listOf(1, 0, 0, 0))
            add(5) // app id string
            add(appId.size.toByte())
            addAll(appId.toList())
            add(6) // timestamp long little-endian
            addAll(listOf(8, 7, 6, 5, 4, 3, 2, 1))
            add(4) // contact name
            add(5)
            addAll("Alice".encodeToByteArray().toList())
            add(3) // phone number
            add(5)
            addAll("12345".encodeToByteArray().toList())
            add(9) // dnd flag
            add(0)
        }.toByteArray()
        assertContentEquals(
            expected,
            CallCodec.contactName("Alice", "12345", timestamp, videoCall = false, dndFlag = false),
        )
        assertContentEquals(
            byteArrayOf(0x82.toByte(), 7, 0, 0),
            CallCodec.contactName("", "", 0L, videoCall = true).copyOfRange(0, 4),
        )
    }

    @Test
    fun missedCallAndVoiceMailPacketsMatchLayout() {
        val timestamp = 0x0102_0304_0506_0708L
        val missed = CallCodec.missedCall("Bob", "555", timestamp)
        assertEquals(0x86.toByte(), missed[0])
        assertEquals(3, missed[1].toInt() and 0xff)
        assertEquals(4, missed[2].toInt() and 0xff)
        assertEquals(3, missed[3].toInt() and 0xff)
        assertEquals('B'.code.toByte(), missed[4])
        val update = CallCodec.missedCall("Bob", "555", timestamp, update = true)
        assertEquals(0x8a.toByte(), update[0])
        val voiceMail = CallCodec.voiceMail("555", timestamp)
        assertEquals(0x8b.toByte(), voiceMail[0])
        assertEquals(2, voiceMail[1].toInt() and 0xff)
    }

    @Test
    fun watchCommandsParseStrictly() {
        assertEquals(CallCodec.BandCommand.SilenceRinger, CallCodec.parseBandCommand(byteArrayOf(0x01)))
        assertEquals(CallCodec.BandCommand.ShowCallLog, CallCodec.parseBandCommand(byteArrayOf(0x04)))
        assertEquals(CallCodec.BandCommand.RejectCall, CallCodec.parseBandCommand(byteArrayOf(0x05)))
        assertEquals(CallCodec.BandCommand.MissedCallSync, CallCodec.parseBandCommand(byteArrayOf(0x09)))
        assertEquals(CallCodec.BandCommand.ClearMissedCalls, CallCodec.parseBandCommand(byteArrayOf(0x0f)))
        assertNull(CallCodec.parseBandCommand(byteArrayOf(0x05, 0x00)))

        val requestCall = byteArrayOf(0x0d, 0x03, 0x03) + "123".encodeToByteArray()
        assertEquals(CallCodec.BandCommand.RequestCall("123"), CallCodec.parseBandCommand(requestCall))
        assertNull(CallCodec.parseBandCommand(requestCall.copyOf(requestCall.size - 1)))
        assertNull(CallCodec.parseBandCommand(byteArrayOf(0x0d, 0x04, 0x01, 0x31)))

        val reject = byteArrayOf(0x8e.toByte(), 0x01, 0x08, 0x03) + "Bye".encodeToByteArray()
        assertEquals(CallCodec.BandCommand.RejectWithMessage("Bye"), CallCodec.parseBandCommand(reject))
        assertNull(CallCodec.parseBandCommand(byteArrayOf(0x8e.toByte(), 0x02, 0x08, 0x03, 0x42, 0x79, 0x65)))
        assertNull(CallCodec.parseBandCommand(byteArrayOf(0x40, 0x01)))
    }

    @Test
    fun sessionSendsIncomingCallOnServiceThreeAndForwardsWatchActions() {
        val session = Fit3ProtocolSession(environment = {
            ProtocolEnvironment(nowMillis = 1_792_000_000_000L)
        })
        assertTrue(session.postIncomingCall("12345", "Alice").isEmpty())

        session.handleNotification(capabilityRequest())
        listOf(0x41, 0x42, 0x43, 0x44).forEach { response ->
            session.handleNotification(
                SapCodec.encodeMessage(
                    SapCodec.SERVICE_OOBE,
                    byteArrayOf(response.toByte()),
                    500,
                ).single(),
            )
        }

        val commands = session.postIncomingCall(phoneNumber = "12345", contactName = "Alice")
        assertEquals(3, commands.size)
        val payloads = commands.map { command ->
            val reassembler = SapReassembler()
            var assembled: Pair<Int, ByteArray>? = null
            command.frames.forEach { frame ->
                assembled = reassembler.push(SapCodec.decodeFrame(frame)) ?: assembled
            }
            val (serviceId, payload) = assertNotNull(assembled)
            assertEquals(SapCodec.SERVICE_CALL, serviceId)
            payload
        }
        assertContentEquals(CallCodec.enableNotification(true), payloads[0])
        assertContentEquals(
            CallCodec.contactName("Alice", "12345", 1_792_000_000_000L),
            payloads[1],
        )
        assertContentEquals(CallCodec.callState(CallCodec.CallState.RINGING), payloads[2])

        val stateCommand = session.postCallState(CallCodec.CallState.IDLE)
        assertEquals(1, stateCommand.size)
        assertContentEquals(CallCodec.callState(CallCodec.CallState.IDLE), decodeSingle(stateCommand.single()))

        val watchCommands = mutableListOf<CallCodec.BandCommand>()
        session.onCallCommand = { watchCommands += it }
        SapCodec.encodeMessage(SapCodec.SERVICE_CALL, byteArrayOf(0x05), 500).forEach {
            session.handleNotification(it)
        }
        SapCodec.encodeMessage(
            SapCodec.SERVICE_CALL,
            byteArrayOf(0x0d, 0x03, 0x03) + "999".encodeToByteArray(),
            500,
        ).forEach {
            session.handleNotification(it)
        }
        assertEquals(
            listOf(CallCodec.BandCommand.RejectCall, CallCodec.BandCommand.RequestCall("999")),
            watchCommands,
        )
        assertTrue(session.logs.any { it.serviceId == SapCodec.SERVICE_CALL })
    }

    private fun decodeSingle(command: com.openfit3.protocol.session.ProtocolCommand): ByteArray {
        val reassembler = SapReassembler()
        var assembled: Pair<Int, ByteArray>? = null
        command.frames.forEach { frame ->
            assembled = reassembler.push(SapCodec.decodeFrame(frame)) ?: assembled
        }
        return assertNotNull(assembled).second
    }

    private fun capabilityRequest(): ByteArray = ByteArray(105).also {
        it[0] = 104
        it[1] = SapCodec.CAPABILITY_REQUEST.toByte()
        it[0x2c] = 1
        it[0x2d] = 0xf4.toByte()
    }
}
