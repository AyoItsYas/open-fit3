package com.openfit3.protocol.codec

import com.openfit3.protocol.core.ByteWriter
import com.openfit3.protocol.core.SaMessageCodec

/**
 * Fit3 call service 3 packets, following the stock plugin's `CallPacketConstructor` and
 * `CallPacketInfo`.
 *
 * Phone -> watch messages use Samsung `SAMessageData` framing:
 * - Fixed-format packets are `[header][raw value bytes]` (enable notification id 8,
 *   call state id 3, missed-call delete id 7, voicemail delete id 12, silence ringer id 0).
 * - Variable-format packets are `[header][param count]` followed by ordered
 *   `[param id][value]` entries. Strings carry a one-byte length; ints/longs are
 *   little-endian.
 *
 * Watch -> phone commands are fixed-format requests with no body (silence ringer id 1,
 * show call log id 4, reject call id 5, missed-call sync id 9, clear missed calls id 15),
 * fixed-format request-call id 13 carrying string param 3, and variable-format
 * reject-with-message id 14 carrying string param 8.
 */
object CallCodec {
    const val MAX_TEXT_BYTES = 127
    const val APP_ID = "com.samsung.android.providers.sacall.SACallHandlerService"

    const val CALL_TYPE_VIDEO = 0
    const val CALL_TYPE_VOICE = 1

    const val MSG_SILENCE_RINGER_TO_GEAR = 0
    const val MSG_SILENCE_RINGER = 1
    const val MSG_PHONE_CONTACT_NAME = 2
    const val MSG_CALL_STATE = 3
    const val MSG_SHOW_ON_PHONE = 4
    const val MSG_REJECT_CALL = 5
    const val MSG_MISSED_CALL = 6
    const val MSG_MISSED_CALL_DELETE = 7
    const val MSG_ENABLE_NOTIFICATION = 8
    const val MSG_MISSED_CALL_SYNC = 9
    const val MSG_MISSED_CALL_UPDATE = 10
    const val MSG_VOICE_MAIL = 11
    const val MSG_VOICE_MAIL_DELETE = 12
    const val MSG_REQUEST_CALL = 13
    const val MSG_REJECT_WITH_MESSAGE = 14
    const val MSG_CLEAR_MISSED_CALLS = 15

    const val PARAM_CALL_TYPE = 0
    const val PARAM_CALL_STATE = 1
    const val PARAM_ENABLE_NOTIFICATION = 2
    const val PARAM_PHONE_NUMBER = 3
    const val PARAM_CONTACT_NAME = 4
    const val PARAM_APP_ID = 5
    const val PARAM_TIME = 6
    const val PARAM_SEQUENCE_ID = 7
    const val PARAM_REJECT_MESSAGE = 8
    const val PARAM_DND_FLAG = 9

    enum class CallState(val wireValue: Int) {
        IDLE(0),
        RINGING(1),
        OFFHOOK(2),
    }

    sealed interface BandCommand {
        data object SilenceRinger : BandCommand
        data object ShowCallLog : BandCommand
        data object RejectCall : BandCommand
        data class RequestCall(val phoneNumber: String) : BandCommand
        data object MissedCallSync : BandCommand
        data class RejectWithMessage(val message: String) : BandCommand
        data object ClearMissedCalls : BandCommand
    }

    fun enableNotification(enabled: Boolean): ByteArray =
        SaMessageCodec.fixedRequest(
            MSG_ENABLE_NOTIFICATION,
            byteArrayOf(if (enabled) 1 else 0),
        )

    fun callState(state: CallState): ByteArray =
        SaMessageCodec.fixedRequest(MSG_CALL_STATE, byteArrayOf(state.wireValue.toByte()))

    fun silenceRingerToGear(): ByteArray =
        SaMessageCodec.fixedRequest(MSG_SILENCE_RINGER_TO_GEAR)

    fun missedCallDeleteFromMobile(): ByteArray =
        SaMessageCodec.fixedRequest(MSG_MISSED_CALL_DELETE)

    fun voiceMailDeleteFromMobile(): ByteArray =
        SaMessageCodec.fixedRequest(MSG_VOICE_MAIL_DELETE)

    fun contactName(
        contactName: String,
        phoneNumber: String,
        timestampMillis: Long,
        videoCall: Boolean = false,
        dndFlag: Boolean = false,
        sequenceId: Int = 1,
    ): ByteArray {
        val writer = ByteWriter()
        writer.u8(SaMessageCodec.header(SaMessageCodec.FORMAT_VARIABLE, SaMessageCodec.TYPE_REQUEST, MSG_PHONE_CONTACT_NAME).toInt() and 0xff)
        writer.u8(7)
        writer.u8(PARAM_CALL_TYPE).u8(if (videoCall) CALL_TYPE_VIDEO else CALL_TYPE_VOICE)
        writer.u8(PARAM_SEQUENCE_ID).le32(sequenceId)
        textParam(writer, PARAM_APP_ID, APP_ID)
        writer.u8(PARAM_TIME).bytes(le64(timestampMillis))
        textParam(writer, PARAM_CONTACT_NAME, contactName)
        textParam(writer, PARAM_PHONE_NUMBER, phoneNumber)
        writer.u8(PARAM_DND_FLAG).u8(if (dndFlag) 1 else 0)
        return writer.toByteArray()
    }

    fun missedCall(
        contactName: String,
        phoneNumber: String,
        timestampMillis: Long,
        update: Boolean = false,
    ): ByteArray {
        val writer = ByteWriter()
        val messageId = if (update) MSG_MISSED_CALL_UPDATE else MSG_MISSED_CALL
        writer.u8(SaMessageCodec.header(SaMessageCodec.FORMAT_VARIABLE, SaMessageCodec.TYPE_REQUEST, messageId).toInt() and 0xff)
        writer.u8(3)
        textParam(writer, PARAM_CONTACT_NAME, contactName)
        textParam(writer, PARAM_PHONE_NUMBER, phoneNumber)
        writer.u8(PARAM_TIME).bytes(le64(timestampMillis))
        return writer.toByteArray()
    }

    fun voiceMail(phoneNumber: String, timestampMillis: Long): ByteArray {
        val writer = ByteWriter()
        writer.u8(SaMessageCodec.header(SaMessageCodec.FORMAT_VARIABLE, SaMessageCodec.TYPE_REQUEST, MSG_VOICE_MAIL).toInt() and 0xff)
        writer.u8(2)
        textParam(writer, PARAM_PHONE_NUMBER, phoneNumber)
        writer.u8(PARAM_TIME).bytes(le64(timestampMillis))
        return writer.toByteArray()
    }

    /** Strict decoder for commands initiated on the watch over call service 3. */
    fun parseBandCommand(message: ByteArray): BandCommand? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.type != SaMessageCodec.TYPE_REQUEST) return null
        if (header.format == SaMessageCodec.FORMAT_FIXED) {
            return when (header.id) {
                MSG_SILENCE_RINGER -> if (message.size == 1) BandCommand.SilenceRinger else null
                MSG_SHOW_ON_PHONE -> if (message.size == 1) BandCommand.ShowCallLog else null
                MSG_REJECT_CALL -> if (message.size == 1) BandCommand.RejectCall else null
                MSG_MISSED_CALL_SYNC -> if (message.size == 1) BandCommand.MissedCallSync else null
                MSG_REQUEST_CALL -> parseStringParam(message, offset = 1, expectedId = PARAM_PHONE_NUMBER)
                    ?.let(BandCommand::RequestCall)
                MSG_CLEAR_MISSED_CALLS -> if (message.size == 1) BandCommand.ClearMissedCalls else null
                else -> null
            }
        }
        if (header.format == SaMessageCodec.FORMAT_VARIABLE && header.id == MSG_REJECT_WITH_MESSAGE) {
            if (message.size < 4 || (message[1].toInt() and 0xff) != 1) return null
            return parseStringParam(message, offset = 2, expectedId = PARAM_REJECT_MESSAGE)
                ?.let(BandCommand::RejectWithMessage)
        }
        return null
    }

    fun describe(message: ByteArray): String {
        val header = SaMessageCodec.parseHeader(message) ?: return "[CALL]"
        val name = when (header.id) {
            MSG_SILENCE_RINGER_TO_GEAR -> "SILENCE_RINGER"
            MSG_SILENCE_RINGER -> "SILENCE_RINGER_REQ"
            MSG_PHONE_CONTACT_NAME -> "PHONE_CONTACT_NAME"
            MSG_CALL_STATE -> "CALL_STATE"
            MSG_SHOW_ON_PHONE -> "SHOW_ON_PHONE"
            MSG_REJECT_CALL -> "REJECT_CALL"
            MSG_MISSED_CALL -> "MISSED_CALL"
            MSG_MISSED_CALL_DELETE -> "MISSED_CALL_DELETE"
            MSG_ENABLE_NOTIFICATION -> "ENABLE_NOTIFICATION"
            MSG_MISSED_CALL_SYNC -> "MISSED_CALL_SYNC"
            MSG_MISSED_CALL_UPDATE -> "MISSED_CALL_UPDATE"
            MSG_VOICE_MAIL -> "VOICE_MAIL"
            MSG_VOICE_MAIL_DELETE -> "VOICE_MAIL_DELETE"
            MSG_REQUEST_CALL -> "REQUEST_CALL"
            MSG_REJECT_WITH_MESSAGE -> "REJECT_WITH_MESSAGE"
            MSG_CLEAR_MISSED_CALLS -> "CLEAR_MISSED_CALLS"
            else -> "id=${header.id}"
        }
        return "[CALL $name]"
    }

    private fun parseStringParam(message: ByteArray, offset: Int, expectedId: Int): String? {
        if (offset + 2 > message.size) return null
        if ((message[offset].toInt() and 0xff) != expectedId) return null
        val length = message[offset + 1].toInt() and 0xff
        if (message.size != offset + 2 + length) return null
        return message.copyOfRange(offset + 2, offset + 2 + length).decodeToString()
    }

    private fun textParam(writer: ByteWriter, id: Int, value: String) {
        val bytes = utf8Prefix(value, MAX_TEXT_BYTES)
        writer.u8(id).u8(bytes.size).bytes(bytes)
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

    private fun le64(value: Long): ByteArray = ByteArray(8) { index ->
        (value ushr (index * 8)).toByte()
    }
}
