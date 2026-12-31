package com.openfit3.protocol

import com.openfit3.protocol.codec.NotificationCodec
import com.openfit3.protocol.core.SaMessageCodec
import com.openfit3.protocol.core.SapCodec
import com.openfit3.protocol.core.SapReassembler
import com.openfit3.protocol.session.Fit3ProtocolSession
import com.openfit3.protocol.session.ProtocolEnvironment
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotificationCodecTest {
    private val notification = NotificationCodec.Notification(
        packageName = "com.example.chat",
        appName = "Chat",
        title = "Alice",
        body = "Hello from the phone",
        timestampMillis = 1_792_000_123_456L,
    )

    @Test
    fun notificationRoundTripsThroughFit3Codec() {
        val encoded = NotificationCodec.encode(notification, sequence = 42)
        val decoded = assertNotNull(NotificationCodec.decode(encoded))
        assertEquals(42, decoded.sequence)
        assertEquals(NotificationCodec.appIdForPackage("com.example.chat"), decoded.appId)
        assertEquals(notification, decoded.notification)
        assertEquals("[NEW_NOTIFICATION popup]", NotificationCodec.describe(encoded))

        val silent = NotificationCodec.encode(notification.copy(popup = false), sequence = 7)
        assertEquals(NotificationCodec.NEW_WITH_NO_POPUP, NotificationCodec.decode(silent)?.let {
            if (it.notification.popup) NotificationCodec.NEW_WITH_POPUP else NotificationCodec.NEW_WITH_NO_POPUP
        })
        assertEquals("[NEW_NOTIFICATION silent]", NotificationCodec.describe(silent))
    }

    @Test
    fun telegramAppIdMatchesFit3Table() {
        assertEquals(226, NotificationCodec.appIdForPackage("org.telegram.messenger"))
        assertEquals(226, NotificationCodec.appIdForPackage("org.telegram.messenger.web"))
        assertTrue(NotificationCodec.appIdForPackage("com.example") in 33017..65533)
    }

    @Test
    fun longStringsAreTruncatedAtUtf8Boundary() {
        val longTitle = "😀".repeat(30)
        val encoded = NotificationCodec.encode(notification.copy(title = longTitle), sequence = 1)
        val decoded = assertNotNull(NotificationCodec.decode(encoded))
        assertTrue(decoded.notification.title.encodeToByteArray().size <= NotificationCodec.MAX_SHORT_TEXT_BYTES)
        assertTrue(longTitle.startsWith(decoded.notification.title))
        assertTrue(decoded.notification.title.isNotEmpty())
    }

    @Test
    fun capabilityAndAckParsing() {
        val capability = byteArrayOf(0x8d.toByte(), 2, 5, 1, 6, 1, 35)
        assertEquals(
            NotificationCodec.IconCapability(1, listOf(35)),
            NotificationCodec.parseIconCapability(capability),
        )
        val ack = byteArrayOf(0x40, 1, 42, 0, 0, 0, 11, 1)
        assertEquals(NotificationCodec.Ack(42, true), NotificationCodec.parseAck(ack))
        assertEquals(NotificationCodec.Ack(42, false), NotificationCodec.parseAck(ack.copyOf().also { it[7] = 0 }))
    }

    @Test
    fun bandCommandsParseDeleteShowClearAllAndReply() {
        val delete = SaMessageCodec.fixedRequest(
            NotificationCodec.DELETE_FROM_BAND,
            SaMessageCodec.intParam(1, 42),
        )
        assertEquals(
            NotificationCodec.BandCommand.Delete(42),
            NotificationCodec.parseBandCommand(delete),
        )
        val show = SaMessageCodec.fixedRequest(
            NotificationCodec.SHOW_ON_DEVICE,
            SaMessageCodec.intParam(1, 7),
        )
        assertEquals(
            NotificationCodec.BandCommand.ShowOnPhone(7),
            NotificationCodec.parseBandCommand(show),
        )
        assertEquals(
            NotificationCodec.BandCommand.ClearAll,
            NotificationCodec.parseBandCommand(SaMessageCodec.fixedRequest(NotificationCodec.CLEAR_ALL_FROM_BAND)),
        )
        val reply = SaMessageCodec.fixedRequest(
            NotificationCodec.NOTIFICATION_ACTION,
            SaMessageCodec.intParam(1, 9),
            SaMessageCodec.stringParam(10, "Thanks"),
        )
        assertEquals(
            NotificationCodec.BandCommand.Reply(9, "Thanks"),
            NotificationCodec.parseBandCommand(reply),
        )
    }

    @Test
    fun dndStateCapturedPacketRoundTripsAndNotifiesSession() {
        val on = byteArrayOf(0x15, 0x14, 0x01)
        val off = byteArrayOf(0x15, 0x14, 0x00)
        assertEquals(true, NotificationCodec.parseDndState(on))
        assertEquals(false, NotificationCodec.parseDndState(off))
        assertContentEquals(on, NotificationCodec.dndState(true))
        assertContentEquals(off, NotificationCodec.dndState(false))
        assertNull(NotificationCodec.parseDndState(byteArrayOf(0x15, 0x14, 0x02)))
        assertNull(NotificationCodec.parseDndState(byteArrayOf(0x15, 0x13, 0x01)))

        val session = Fit3ProtocolSession(environment = {
            ProtocolEnvironment(nowMillis = 1_792_000_000_000L)
        })
        val states = mutableListOf<Boolean>()
        session.onDndStateChanged = { states += it }
        session.handleNotification(capabilityRequest())
        listOf(0x41, 0x42, 0x43, 0x44).forEach { response ->
            session.handleNotification(
                SapCodec.encodeMessage(
                    SapCodec.SERVICE_OOBE,
                    byteArrayOf(response.toByte()),
                    500,
                ).single()
            )
        }
        SapCodec.encodeMessage(SapCodec.SERVICE_NOTIFICATIONS, on, 500).forEach {
            session.handleNotification(it)
        }
        SapCodec.encodeMessage(SapCodec.SERVICE_NOTIFICATIONS, off, 500).forEach {
            session.handleNotification(it)
        }
        assertEquals(listOf(true, false), states)
    }

    @Test
    fun watchSleepModeRequestGetsSettingsAckResponse() {
        val onRequest = byteArrayOf(0x0b, 0x16, 0x01)
        val offRequest = byteArrayOf(0x0b, 0x16, 0x00)
        assertEquals(true, com.openfit3.protocol.codec.SettingsCodec.parseSleepModeRequest(onRequest))
        assertEquals(false, com.openfit3.protocol.codec.SettingsCodec.parseSleepModeRequest(offRequest))
        assertNull(com.openfit3.protocol.codec.SettingsCodec.parseSleepModeRequest(byteArrayOf(0x0b, 0x16, 0x02)))
        assertEquals(
            true,
            com.openfit3.protocol.codec.SettingsCodec.parseSleepModeSetting(
                com.openfit3.protocol.codec.SettingsCodec.setSleepMode(true),
            ),
        )
        assertEquals(
            false,
            com.openfit3.protocol.codec.SettingsCodec.parseSleepModeSetting(
                com.openfit3.protocol.codec.SettingsCodec.setSleepMode(false),
            ),
        )

        val session = Fit3ProtocolSession(environment = {
            ProtocolEnvironment(nowMillis = 1_792_000_000_000L)
        })
        session.handleNotification(capabilityRequest())
        val events = mutableListOf<Boolean>()
        session.onSleepModeChanged = { enabled ->
            events += enabled
        }
        val commands = mutableListOf<com.openfit3.protocol.session.ProtocolCommand>()
        SapCodec.encodeMessage(SapCodec.SERVICE_SETTINGS, onRequest, 500).forEach {
            commands += session.handleNotification(it)
        }
        assertTrue(session.state.settings.sleepMode == true)
        assertEquals(listOf(true), events)
        val reply = commands.flatMap { it.frames }.single()
        val payload = SapCodec.decodeFrame(reply).payload
        assertContentEquals(byteArrayOf(0x4b, 0x16, 0x01), payload)

        val phoneUnavailable = Fit3ProtocolSession(environment = {
            ProtocolEnvironment(nowMillis = 1_792_000_000_000L)
        })
        phoneUnavailable.handleNotification(capabilityRequest())
        phoneUnavailable.onSleepModeChanged = { }
        val fallbackCommands = mutableListOf<com.openfit3.protocol.session.ProtocolCommand>()
        SapCodec.encodeMessage(SapCodec.SERVICE_SETTINGS, onRequest, 500).forEach {
            fallbackCommands += phoneUnavailable.handleNotification(it)
        }
        // The watch is still ACKed so it enters Sleep mode even when phone Bedtime fails.
        assertEquals(true, phoneUnavailable.state.settings.sleepMode)
        val fallbackReply = fallbackCommands.flatMap { it.frames }.single()
        assertContentEquals(
            byteArrayOf(0x4b, 0x16, 0x01),
            SapCodec.decodeFrame(fallbackReply).payload,
        )
    }

    @Test
    fun watchMutePhoneNotificationsSettingUsesCapturedFrame() {
        val capturedOn = byteArrayOf(0x17, 0x14, 0x01)
        val capturedOff = byteArrayOf(0x17, 0x14, 0x00)
        assertEquals(true, NotificationCodec.parseMutePhoneNotificationsState(capturedOn))
        assertEquals(false, NotificationCodec.parseMutePhoneNotificationsState(capturedOff))
        assertNull(NotificationCodec.parseMutePhoneNotificationsState(byteArrayOf(0x17, 0x14, 0x02)))
        assertContentEquals(capturedOn, NotificationCodec.mutePhoneNotificationsState(true))
        assertContentEquals(capturedOff, NotificationCodec.mutePhoneNotificationsState(false))
    }

    @Test
    fun watchInactiveOnlySettingUsesCapturedFrame() {
        // Captured wire polarity is inverted: 00 = enabled/on, 01 = disabled/off.
        val wireEnabled = byteArrayOf(0x18, 0x14, 0x00)
        val wireDisabled = byteArrayOf(0x18, 0x14, 0x01)
        assertEquals(true, NotificationCodec.parseScreenOffOnlyState(wireEnabled))
        assertEquals(false, NotificationCodec.parseScreenOffOnlyState(wireDisabled))
        assertContentEquals(wireEnabled, NotificationCodec.screenOffOnlyState(true))
        assertContentEquals(wireDisabled, NotificationCodec.screenOffOnlyState(false))
    }

    @Test
    fun unknownFieldOrMalformedPacketIsRejected() {
        val encoded = NotificationCodec.encode(notification, sequence = 1)
        assertNull(NotificationCodec.decode(byteArrayOf(encoded[0], 99.toByte(), 0.toByte())))
        assertNull(NotificationCodec.decode(encoded.copyOf(encoded.size - 1)))
        assertNull(NotificationCodec.decode(ByteArray(0)))
        assertNull(NotificationCodec.decode(byteArrayOf(0x40)))
    }

    @Test
    fun sessionRequiresCapabilityAndSendsNotificationOnServiceSeven() {
        val session = Fit3ProtocolSession(environment = {
            ProtocolEnvironment(nowMillis = 1_792_000_000_000L)
        })
        assertTrue(session.postNotification(notification).isEmpty())

        session.handleNotification(capabilityRequest())
        listOf(0x41, 0x42, 0x43, 0x44).forEach { response ->
            session.handleNotification(
                SapCodec.encodeMessage(
                    SapCodec.SERVICE_OOBE,
                    byteArrayOf(response.toByte()),
                    500,
                ).single()
            )
        }
        assertTrue(session.postNotification(notification).isEmpty())

        val capabilityResponse = byteArrayOf(0x8d.toByte(), 2, 5, 1, 6, 1, 35)
        session.handleNotification(
            SapCodec.encodeMessage(SapCodec.SERVICE_NOTIFICATIONS, capabilityResponse, 500).single(),
        )
        assertTrue(session.state.notificationCapabilityReady)

        val commands = session.postNotification(notification)
        assertEquals(1, commands.size)
        assertEquals("notification com.example.chat seq=1", commands.single().label)

        val reassembler = SapReassembler()
        var assembled: Pair<Int, ByteArray>? = null
        commands.single().frames.forEach { frame ->
            assembled = reassembler.push(SapCodec.decodeFrame(frame)) ?: assembled
        }
        val (serviceId, payload) = assertNotNull(assembled)
        assertEquals(SapCodec.SERVICE_NOTIFICATIONS, serviceId)
        assertContentEquals(NotificationCodec.encode(notification, sequence = 1), payload)
        assertEquals(notification, NotificationCodec.decode(payload)?.notification)
    }

    private fun capabilityRequest(): ByteArray = ByteArray(105).also {
        it[0] = 104
        it[1] = SapCodec.CAPABILITY_REQUEST.toByte()
        it[0x2c] = 1
        it[0x2d] = 0xf4.toByte()
    }
}
