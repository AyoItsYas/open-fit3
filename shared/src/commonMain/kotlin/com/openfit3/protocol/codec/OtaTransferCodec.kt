package com.openfit3.protocol.codec

import com.openfit3.protocol.core.ByteWriter
import com.openfit3.protocol.core.SaMessageCodec

/**
 * Service 30 OTA file-transfer control messages, ported from Samsung's
 * `FTMessageBuilder`, `FTMessageParser`, and `OtaFTPacketInfo`.
 *
 * The actual file bytes travel over a classic Bluetooth SPP RFCOMM socket; these SAP
 * messages only negotiate file info and open/close the SPP link.
 */
object OtaTransferCodec {
    const val APP_WATCHFACE = 6

    const val MSG_SEND_FILE_INFO = 1
    const val MSG_BT_OPEN = 2
    const val MSG_BT_CLOSE = 3

    private const val PARAM_FEATURE_ID = 3
    private const val PARAM_FILE_NAME = 4
    private const val PARAM_FILE_SIZE = 5
    private const val PARAM_STATUS = 1
    private const val PARAM_REASON = 2
    private const val PARAM_AVAILABLE_MEMORY = 6

    data class Response(
        val messageId: Int,
        val accepted: Boolean,
        val reason: Int,
        val featureId: Int? = null,
        val availableMemory: Int? = null,
    )

    val openBluetoothRequest: ByteArray = byteArrayOf(MSG_BT_OPEN.toByte())
    val closeBluetoothRequest: ByteArray = byteArrayOf(MSG_BT_CLOSE.toByte())

    /**
     * `MGR_SEND_FILE_INFO_REQ`: fixed request id 1 with params
     * feature id (u8), file name (u8 length + UTF-8), file size (le32).
     * The Samsung builder does not emit a parameter-count byte for this schema.
     */
    fun sendFileInfoRequest(featureId: Int, fileName: String, fileSize: Int): ByteArray {
        require(featureId in 0..255 && fileSize >= 0)
        val nameBytes = fileName.encodeToByteArray()
        require(nameBytes.isNotEmpty() && nameBytes.size <= 255) { "Invalid file name length" }
        // Header (1) + feature (2) + name id/len/data (2 + n) + size id/le32 (5).
        require(1 + 2 + 2 + nameBytes.size + 5 <= 255) { "File info request too large" }
        return ByteWriter()
            .u8(SaMessageCodec.header(SaMessageCodec.FORMAT_FIXED, SaMessageCodec.TYPE_REQUEST, MSG_SEND_FILE_INFO).toInt() and 0xff)
            .u8(PARAM_FEATURE_ID).u8(featureId)
            .u8(PARAM_FILE_NAME).u8(nameBytes.size).bytes(nameBytes)
            .u8(PARAM_FILE_SIZE).le32(fileSize)
            .toByteArray()
    }

    /** Parses `MGR_SEND_FILE_INFO_RES`, `MGR_BT_OPEN_RES`, and `MGR_BT_CLOSE_RES`. */
    fun parseResponse(message: ByteArray): Response? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            header.type != SaMessageCodec.TYPE_RESPONSE
        ) return null
        return when (header.id) {
            MSG_SEND_FILE_INFO -> {
                if (message.size != 12 ||
                    (message[1].toInt() and 255) != PARAM_STATUS ||
                    (message[3].toInt() and 255) != PARAM_REASON ||
                    (message[5].toInt() and 255) != PARAM_FEATURE_ID ||
                    (message[7].toInt() and 255) != PARAM_AVAILABLE_MEMORY
                ) return null
                val status = message[2].toInt() and 255
                if (status !in 0..1) return null
                Response(
                    messageId = header.id,
                    accepted = status == 1,
                    reason = message[4].toInt() and 255,
                    featureId = message[6].toInt() and 255,
                    availableMemory = readLe32(message, 8),
                )
            }
            MSG_BT_OPEN, MSG_BT_CLOSE -> {
                if (message.size != 5 ||
                    (message[1].toInt() and 255) != PARAM_STATUS ||
                    (message[3].toInt() and 255) != PARAM_REASON
                ) return null
                val status = message[2].toInt() and 255
                if (status !in 0..1) return null
                Response(
                    messageId = header.id,
                    accepted = status == 1,
                    reason = message[4].toInt() and 255,
                )
            }
            else -> null
        }
    }

    fun describe(message: ByteArray): String {
        val header = SaMessageCodec.parseHeader(message) ?: return "OTA packet"
        val response = parseResponse(message)
        return when (header.id) {
            MSG_SEND_FILE_INFO -> if (response != null) {
                "[OTA_FILE_INFO accepted=${response.accepted} reason=${response.reason}" +
                    " feature=${response.featureId} mem=${response.availableMemory}]"
            } else "[OTA_FILE_INFO]"
            MSG_BT_OPEN -> if (response != null) {
                "[OTA_BT_OPEN accepted=${response.accepted} reason=${response.reason}]"
            } else "[OTA_BT_OPEN]"
            MSG_BT_CLOSE -> if (response != null) {
                "[OTA_BT_CLOSE accepted=${response.accepted} reason=${response.reason}]"
            } else "[OTA_BT_CLOSE]"
            else -> "[OTA_MSG id=${header.id}]"
        }
    }

    private fun readLe32(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xff) or
            ((bytes[offset + 1].toInt() and 0xff) shl 8) or
            ((bytes[offset + 2].toInt() and 0xff) shl 16) or
            ((bytes[offset + 3].toInt() and 0xff) shl 24)
}
