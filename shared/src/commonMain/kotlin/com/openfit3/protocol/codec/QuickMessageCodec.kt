package com.openfit3.protocol.codec

import com.openfit3.protocol.core.ByteWriter
import com.openfit3.protocol.core.SaMessageCodec

/**
 * Fit3 quick-message / call-reject service 18 packets (`SAMessageDataPacketConstructor`).
 *
 * All packets are fixed-format requests with no separate param-count byte:
 * - id 0 quick response list: param 0 count byte, then repeated `[1][len][utf8]` strings.
 * - id 1 call reject message list: same layout.
 * - id 2 quick response switch: `[0x02][3][0|1]`.
 */
object QuickMessageCodec {
    const val MSG_QUICK_RESPONSE_LIST = 0
    const val MSG_CALL_REJECT_LIST = 1
    const val MSG_QUICK_RESPONSE_SWITCH = 2

    const val PARAM_COUNT = 0
    const val PARAM_MESSAGE = 1
    const val PARAM_SWITCH = 3

    val DEFAULT_CALL_REJECT_MESSAGES: List<String> = listOf(
        "Please text me.",
        "Can you call back?",
        "I'll call you back.",
    )

    val DEFAULT_QUICK_RESPONSES: List<String> = listOf(
        "Yes",
        "No",
        "Can't talk right now",
    )

    fun quickResponseList(messages: List<String>): ByteArray =
        stringList(MSG_QUICK_RESPONSE_LIST, messages)

    fun callRejectList(messages: List<String>): ByteArray =
        stringList(MSG_CALL_REJECT_LIST, messages)

    fun quickResponseSwitchEnabled(enabled: Boolean): ByteArray =
        byteArrayOf(
            SaMessageCodec.header(
                SaMessageCodec.FORMAT_FIXED,
                SaMessageCodec.TYPE_REQUEST,
                MSG_QUICK_RESPONSE_SWITCH,
            ),
            PARAM_SWITCH.toByte(),
            if (enabled) 1 else 0,
        )

    fun parseQuickResponseList(message: ByteArray): List<String>? =
        parseStringList(message, MSG_QUICK_RESPONSE_LIST)

    fun parseCallRejectList(message: ByteArray): List<String>? =
        parseStringList(message, MSG_CALL_REJECT_LIST)

    fun parseQuickResponseSwitch(message: ByteArray): Boolean? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            header.type != SaMessageCodec.TYPE_REQUEST ||
            header.id != MSG_QUICK_RESPONSE_SWITCH ||
            message.size != 3 ||
            (message[1].toInt() and 0xff) != PARAM_SWITCH
        ) return null
        return when (message[2].toInt() and 0xff) {
            0 -> false
            1 -> true
            else -> null
        }
    }

    fun describe(message: ByteArray): String {
        val header = SaMessageCodec.parseHeader(message) ?: return "[QUICK_MSG]"
        return when (header.id) {
            MSG_QUICK_RESPONSE_LIST -> "[QUICK_RESPONSES count=${message.getOrNull(2)?.toInt()?.and(0xff) ?: "?"}]"
            MSG_CALL_REJECT_LIST -> "[CALL_REJECT_MESSAGES count=${message.getOrNull(2)?.toInt()?.and(0xff) ?: "?"}]"
            MSG_QUICK_RESPONSE_SWITCH -> "[QUICK_RESPONSE_SWITCH]"
            else -> "[QUICK_MSG id=${header.id}]"
        }
    }

    private fun stringList(messageId: Int, messages: List<String>): ByteArray {
        require(messages.size <= 0xff) { "Too many quick messages: ${messages.size}" }
        val writer = ByteWriter()
        writer.u8(
            SaMessageCodec.header(
                SaMessageCodec.FORMAT_FIXED,
                SaMessageCodec.TYPE_REQUEST,
                messageId,
            ).toInt() and 0xff,
        )
        writer.u8(PARAM_COUNT).u8(messages.size)
        messages.forEach { message ->
            val bytes = utf8Prefix(message, 255)
            writer.u8(PARAM_MESSAGE).u8(bytes.size).bytes(bytes)
        }
        return writer.toByteArray()
    }

    private fun parseStringList(message: ByteArray, messageId: Int): List<String>? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            header.type != SaMessageCodec.TYPE_REQUEST ||
            header.id != messageId ||
            message.size < 3 ||
            (message[1].toInt() and 0xff) != PARAM_COUNT
        ) return null
        val count = message[2].toInt() and 0xff
        var offset = 3
        val result = ArrayList<String>(count)
        repeat(count) {
            if (offset + 2 > message.size) return null
            if ((message[offset].toInt() and 0xff) != PARAM_MESSAGE) return null
            val length = message[offset + 1].toInt() and 0xff
            offset += 2
            if (offset + length > message.size) return null
            result += message.copyOfRange(offset, offset + length).decodeToString()
            offset += length
        }
        if (offset != message.size) return null
        return result
    }

    private fun utf8Prefix(value: String, maxBytes: Int): ByteArray {
        val out = ByteWriter(maxBytes.coerceAtMost(16))
        var used = 0
        var index = 0
        while (index < value.length) {
            val char = value[index]
            val charCount = if (char.isHighSurrogate() &&
                index + 1 < value.length &&
                value[index + 1].isLowSurrogate()
            ) 2 else 1
            val encoded = value.substring(index, index + charCount).encodeToByteArray()
            if (used + encoded.size > maxBytes) break
            out.bytes(encoded)
            used += encoded.size
            index += charCount
        }
        return out.toByteArray()
    }
}
