package com.openfit3.protocol.codec

import com.openfit3.protocol.core.ByteWriter
import com.openfit3.protocol.core.SaMessageCodec
import com.openfit3.protocol.core.readLe16
import com.openfit3.protocol.core.readLe32
import com.openfit3.protocol.core.readLe32Long

/**
 * Fit3 notification service 7 packets.
 *
 * Layout follows the Fit3 notification codec: a variable-format Samsung header with message
 * id 0 (popup) or 5 (silent), an attribute count, then TLV attributes. Text attributes
 * (3 title, 6 app id, 9 icon url, 12 category, 14 app name, 18 package name) are one-byte
 * length prefixed; body (4) uses a two-byte little-endian length; fixed attributes carry
 * inline values (0, 1, 2, 13, 15, 16, 19); binary attributes (7) use a four-byte length.
 */
object NotificationCodec {
    const val NEW_WITH_POPUP = 0
    const val DELETE_FROM_MOBILE = 1
    const val DELETE_FROM_BAND = 2
    const val APP_ICON_REQUEST = 3
    const val SHOW_ON_DEVICE = 4
    const val NEW_WITH_NO_POPUP = 5
    const val CLEAR_ALL_FROM_MOBILE = 8
    const val CLEAR_ALL_FROM_BAND = 9
    const val NOTIFICATION_ACTION = 10
    const val SYNC_DATA_AFTER_CONNECT = 14
    const val SYNC_APP_ICON = 19

    const val ICON_CAPABILITY_MESSAGE_ID = 13
    const val DND_STATE_MESSAGE_ID = 21
    const val DND_ENABLED_PARAM = 20
    /** Watch setting: mute phone notifications once delivered to the watch (`17 14 <0|1>`). */
    const val MUTE_PHONE_NOTIFICATIONS_MESSAGE_ID = 23
    const val MUTE_PHONE_NOTIFICATIONS_PARAM = 20
    /** Watch setting: only mirror notifications when the phone is not in use (`18 14 <0|1>`). */
    const val SCREEN_OFF_ONLY_MESSAGE_ID = 24
    const val SCREEN_OFF_ONLY_PARAM = 20

    const val MAX_SHORT_TEXT_BYTES = 60
    const val MAX_BODY_BYTES = 100

    data class Notification(
        val packageName: String,
        val appName: String,
        val title: String,
        val body: String,
        val timestampMillis: Long,
        val category: String? = null,
        val canReply: Boolean = false,
        val popup: Boolean = true,
        /** Local Android StatusBarNotification key; never sent on the wire. */
        val statusBarKey: String? = null,
    )

    data class Decoded(
        val sequence: Int,
        val appId: Int,
        val notification: Notification,
    )

    data class IconCapability(
        val format: Int,
        val sizes: List<Int>,
    )

    data class Ack(
        val sequence: Int,
        val accepted: Boolean,
    )

    sealed interface BandCommand {
        data class Delete(val sequence: Int) : BandCommand
        data class ShowOnPhone(val sequence: Int) : BandCommand
        data class Reply(val sequence: Int, val text: String) : BandCommand
        data object ClearAll : BandCommand
    }

    /** Fit3 notification app ids are stable per package, with Telegram special-cased. */
    fun appIdForPackage(packageName: String): Int {
        if (packageName == "org.telegram.messenger" ||
            packageName == "org.telegram.messenger.web"
        ) return 226
        val hash = packageName.hashCode()
        return ((hash % 32517) + 32517) % 32517 + 33017
    }

    fun encode(notification: Notification, sequence: Int): ByteArray {
        require(sequence > 0) { "Notification sequence must be positive" }
        require(notification.packageName.isNotBlank()) { "Notification package name is empty" }
        require(notification.timestampMillis >= 0) { "Invalid notification timestamp" }
        val category = notification.category?.takeIf { it.isNotBlank() }
        val appId = appIdForPackage(notification.packageName)
        val iconUrl: String? = null
        val iconBinary: ByteArray? = null
        val iconNewlyAdded = false
        val attributeCount = 10 +
            (if (category != null) 1 else 0) +
            (if (notification.canReply) 1 else 0) +
            (if (iconUrl != null) 1 else 0) +
            (if (iconUrl != null && iconNewlyAdded) 1 else 0) +
            (if (iconBinary != null) 1 else 0)

        val writer = ByteWriter()
        val headerId = if (notification.popup) NEW_WITH_POPUP else NEW_WITH_NO_POPUP
        writer.u8(
            SaMessageCodec.header(
                SaMessageCodec.FORMAT_VARIABLE,
                SaMessageCodec.TYPE_REQUEST,
                headerId,
            ).toInt() and 0xff,
        )
        writer.u8(attributeCount)
        fixed(writer, 0, byteArrayOf(1))
        fixed(writer, 1, le32(sequence))
        shortText(writer, 6, appId.toString())
        fixed(writer, 2, le64(notification.timestampMillis))
        shortText(writer, 3, notification.title)
        body(writer, notification.body)
        shortText(writer, 14, notification.appName)
        fixed(writer, 15, byteArrayOf(1))
        fixed(writer, 16, byteArrayOf(0))
        category?.let { shortText(writer, 12, it) }
        if (notification.canReply) fixed(writer, 13, byteArrayOf(1))
        iconBinary?.let { binary(writer, 7, it) }
        iconUrl?.let { shortText(writer, 9, it) }
        if (iconUrl != null && iconNewlyAdded) fixed(writer, 19, byteArrayOf(1))
        shortText(writer, 18, notification.packageName)
        return writer.toByteArray()
    }

    /** Strict decoder for tests and protocol diagnostics. */
    fun decode(message: ByteArray): Decoded? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_VARIABLE ||
            header.type != SaMessageCodec.TYPE_REQUEST ||
            header.id !in setOf(NEW_WITH_POPUP, NEW_WITH_NO_POPUP)) return null
        if (message.size < 2) return null
        val count = message[1].toInt() and 0xff
        var offset = 2
        var sequence: Int? = null
        var appId: Int? = null
        var timestamp: Long? = null
        var title: String? = null
        var body: String? = null
        var appName: String? = null
        var packageName: String? = null
        var category: String? = null
        var canReply = false
        repeat(count) {
            if (offset >= message.size) return null
            val id = message[offset++].toInt() and 0xff
            when (id) {
                0, 15, 16 -> {
                    if (offset >= message.size) return null
                    offset++
                }
                13 -> {
                    if (offset >= message.size) return null
                    canReply = (message[offset++].toInt() and 0xff) != 0
                }
                19 -> {
                    if (offset >= message.size) return null
                    offset++
                }
                1 -> {
                    if (offset + 4 > message.size) return null
                    sequence = readLe32(message, offset) ?: return null
                    offset += 4
                }
                2 -> {
                    if (offset + 8 > message.size) return null
                    val low = readLe32Long(message, offset) ?: return null
                    val high = readLe32Long(message, offset + 4) ?: return null
                    timestamp = low or (high shl 32)
                    offset += 8
                }
                3, 6, 9, 12, 14, 18 -> {
                    if (offset >= message.size) return null
                    val length = message[offset++].toInt() and 0xff
                    if (offset + length > message.size) return null
                    val text = message.copyOfRange(offset, offset + length).decodeToString()
                    offset += length
                    when (id) {
                        3 -> title = text
                        6 -> appId = text.toIntOrNull() ?: return null
                        12 -> category = text
                        14 -> appName = text
                        18 -> packageName = text
                    }
                }
                4 -> {
                    if (offset + 2 > message.size) return null
                    val length = readLe16(message, offset) ?: return null
                    offset += 2
                    if (offset + length > message.size) return null
                    body = message.copyOfRange(offset, offset + length).decodeToString()
                    offset += length
                }
                7 -> {
                    if (offset + 4 > message.size) return null
                    val length = readLe32(message, offset) ?: return null
                    offset += 4
                    if (length < 0 || offset + length > message.size) return null
                    offset += length
                }
                else -> return null
            }
        }
        if (offset != message.size) return null
        val decodedSequence = sequence ?: return null
        val decodedAppId = appId ?: return null
        val decodedTimestamp = timestamp ?: return null
        val destination = packageName ?: return null
        if (destination.isBlank()) return null
        return Decoded(
            sequence = decodedSequence,
            appId = decodedAppId,
            notification = Notification(
                packageName = destination,
                appName = appName ?: "",
                title = title ?: "",
                body = body ?: "",
                timestampMillis = decodedTimestamp,
                category = category,
                canReply = canReply,
                popup = header.id == NEW_WITH_POPUP,
            ),
        )
    }

    val iconCapabilityRequest: ByteArray = byteArrayOf(ICON_CAPABILITY_MESSAGE_ID.toByte())

    fun parseIconCapability(message: ByteArray): IconCapability? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.id != ICON_CAPABILITY_MESSAGE_ID || message.size < 2) return null
        val count = message[1].toInt() and 0xff
        var offset = 2
        var format = 0
        var sizes: List<Int> = emptyList()
        repeat(count) {
            if (offset + 1 >= message.size) return IconCapability(format, sizes)
            val id = message[offset].toInt() and 0xff
            val value = message[offset + 1].toInt() and 0xff
            offset += 2
            when (id) {
                5 -> format = value
                6 -> {
                    val end = minOf(offset + value, message.size)
                    if (end > offset) {
                        sizes = (offset until end).map { message[it].toInt() and 0xff }
                    }
                    offset = end
                }
            }
        }
        return IconCapability(format, sizes)
    }

    fun parseAck(message: ByteArray): Ack? {
        if (message.size != 8) return null
        if ((message[0].toInt() and 0xff) != 0x40 ||
            (message[1].toInt() and 0xff) != 1 ||
            (message[6].toInt() and 0xff) != 11
        ) return null
        val sequence = readLe32(message, 2) ?: return null
        return Ack(sequence, (message[7].toInt() and 0xff) == 1)
    }

    /** Encodes a DND toggle packet in the same form the watch sends: `15 14 <0|1>`. */
    fun dndState(enabled: Boolean): ByteArray =
        SaMessageCodec.fixedRequest(
            DND_STATE_MESSAGE_ID,
            SaMessageCodec.byteParam(DND_ENABLED_PARAM, if (enabled) 1 else 0),
        )

    /** Parses the watch DND notification-service message: `15 14 <0|1>`. */
    fun parseDndState(message: ByteArray): Boolean? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            header.type != SaMessageCodec.TYPE_REQUEST ||
            header.id != DND_STATE_MESSAGE_ID ||
            message.size != 3 ||
            (message[1].toInt() and 0xff) != DND_ENABLED_PARAM
        ) return null
        return when (message[2].toInt() and 0xff) {
            0 -> false
            1 -> true
            else -> null
        }
    }

    /** Encodes the phone-side mute-phone-notifications setting: `17 14 <0|1>`. */
    fun mutePhoneNotificationsState(enabled: Boolean): ByteArray =
        SaMessageCodec.fixedRequest(
            MUTE_PHONE_NOTIFICATIONS_MESSAGE_ID,
            SaMessageCodec.byteParam(MUTE_PHONE_NOTIFICATIONS_PARAM, if (enabled) 1 else 0),
        )

    /** Parses the watch mute-phone-notifications setting: `17 14 <0|1>`. */
    fun parseMutePhoneNotificationsState(message: ByteArray): Boolean? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            header.type != SaMessageCodec.TYPE_REQUEST ||
            header.id != MUTE_PHONE_NOTIFICATIONS_MESSAGE_ID ||
            message.size != 3 ||
            (message[1].toInt() and 0xff) != MUTE_PHONE_NOTIFICATIONS_PARAM
        ) return null
        return when (message[2].toInt() and 0xff) {
            0 -> false
            1 -> true
            else -> null
        }
    }

    /**
     * Encodes the phone-side inactive-only notification setting: `18 14 <0|1>`.
     * The watch wire polarity is inverted: 0 = enabled/on, 1 = disabled/off.
     */
    fun screenOffOnlyState(enabled: Boolean): ByteArray =
        SaMessageCodec.fixedRequest(
            SCREEN_OFF_ONLY_MESSAGE_ID,
            SaMessageCodec.byteParam(SCREEN_OFF_ONLY_PARAM, if (enabled) 0 else 1),
        )

    /** Parses the watch inactive-only notification setting: `18 14 <0|1>` (inverted wire polarity). */
    fun parseScreenOffOnlyState(message: ByteArray): Boolean? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            header.type != SaMessageCodec.TYPE_REQUEST ||
            header.id != SCREEN_OFF_ONLY_MESSAGE_ID ||
            message.size != 3 ||
            (message[1].toInt() and 0xff) != SCREEN_OFF_ONLY_PARAM
        ) return null
        return when (message[2].toInt() and 0xff) {
            0 -> true
            1 -> false
            else -> null
        }
    }

    fun deleteFromMobile(sequence: Int): ByteArray =
        SaMessageCodec.fixedRequest(DELETE_FROM_MOBILE, SaMessageCodec.intParam(1, sequence))

    fun clearAllFromMobile(): ByteArray =
        SaMessageCodec.fixedRequest(CLEAR_ALL_FROM_MOBILE)

    /** Parses commands initiated on the watch (delete, show on phone, clear all, reply). */
    fun parseBandCommand(message: ByteArray): BandCommand? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.type != SaMessageCodec.TYPE_REQUEST) return null
        return when (header.id) {
            DELETE_FROM_BAND -> findSequence(message)?.let(BandCommand::Delete)
            SHOW_ON_DEVICE -> findSequence(message)?.let(BandCommand::ShowOnPhone)
            CLEAR_ALL_FROM_BAND -> BandCommand.ClearAll
            NOTIFICATION_ACTION -> {
                val sequence = findSequence(message) ?: return null
                val start = if (header.format == SaMessageCodec.FORMAT_VARIABLE && message.size > 1) 2 else 1
                var offset = start
                while (offset + 1 < message.size) {
                    val id = message[offset].toInt() and 0xff
                    if (id == 10) {
                        val length = message[offset + 1].toInt() and 0xff
                        if (offset + 2 + length <= message.size) {
                            val text = message.copyOfRange(offset + 2, offset + 2 + length).decodeToString()
                            if (text.isNotBlank()) return BandCommand.Reply(sequence, text)
                        }
                    }
                    offset++
                }
                null
            }
            else -> null
        }
    }

    private fun findSequence(message: ByteArray): Int? {
        var offset = 1
        while (offset + 4 < message.size) {
            if ((message[offset].toInt() and 0xff) == 1) {
                val sequence = readLe32(message, offset + 1)
                if (sequence != null && sequence > 0) return sequence
            }
            offset++
        }
        return null
    }

    fun describe(message: ByteArray): String {
        val header = SaMessageCodec.parseHeader(message) ?: return "[NOTIFICATION]"
        return when (header.id) {
            NEW_WITH_POPUP -> "[NEW_NOTIFICATION popup]"
            NEW_WITH_NO_POPUP -> "[NEW_NOTIFICATION silent]"
            DELETE_FROM_MOBILE -> "[DELETE_FROM_MOBILE]"
            DELETE_FROM_BAND -> "[DELETE_FROM_BAND]"
            APP_ICON_REQUEST -> "[APP_ICON_REQUEST bytes=${message.size}]"
            CLEAR_ALL_FROM_MOBILE -> "[CLEAR_ALL_FROM_MOBILE]"
            CLEAR_ALL_FROM_BAND -> "[CLEAR_ALL_FROM_BAND]"
            NOTIFICATION_ACTION -> "[NOTIFICATION_ACTION]"
            SYNC_DATA_AFTER_CONNECT -> "[SYNC_AFTER_CONNECT]"
            ICON_CAPABILITY_MESSAGE_ID -> "[NOTIFICATION_CAPABILITY]"
            SYNC_APP_ICON -> "[APP_ICON_SYNC bytes=${message.size}]"
            else -> "[NOTIF id=${header.id} type=${header.type} fmt=${header.format}]"
        }
    }

    private fun fixed(writer: ByteWriter, id: Int, value: ByteArray) {
        writer.u8(id).bytes(value)
    }

    private fun shortText(writer: ByteWriter, id: Int, value: String) {
        val bytes = utf8Prefix(value, MAX_SHORT_TEXT_BYTES)
        writer.u8(id).u8(bytes.size).bytes(bytes)
    }

    private fun body(writer: ByteWriter, value: String) {
        val bytes = utf8Prefix(value, MAX_BODY_BYTES)
        writer.u8(4).u8(bytes.size and 0xff).u8((bytes.size ushr 8) and 0xff).bytes(bytes)
    }

    private fun binary(writer: ByteWriter, id: Int, value: ByteArray) {
        require(value.size <= 0xffff)
        writer.u8(id)
            .u8(value.size and 0xff)
            .u8((value.size ushr 8) and 0xff)
            .u8((value.size ushr 16) and 0xff)
            .u8((value.size ushr 24) and 0xff)
            .bytes(value)
    }

    private fun le32(value: Int): ByteArray = byteArrayOf(
        value.toByte(),
        (value ushr 8).toByte(),
        (value ushr 16).toByte(),
        (value ushr 24).toByte(),
    )

    private fun le64(value: Long): ByteArray = ByteArray(8) { index ->
        (value ushr (index * 8)).toByte()
    }

    private fun utf8Prefix(value: String, maxBytes: Int): ByteArray {
        val out = StringBuilder()
        var used = 0
        var index = 0
        while (index < value.length) {
            val char = value[index]
            val charCount = if (char.isHighSurrogate() &&
                index + 1 < value.length &&
                value[index + 1].isLowSurrogate()
            ) 2 else 1
            val piece = value.substring(index, index + charCount)
            val encoded = piece.encodeToByteArray()
            if (used + encoded.size > maxBytes) break
            out.append(piece)
            used += encoded.size
            index += charCount
        }
        return out.toString().encodeToByteArray()
    }
}
