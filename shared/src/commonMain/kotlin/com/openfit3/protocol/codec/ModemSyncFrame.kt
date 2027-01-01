package com.openfit3.protocol.codec

import com.openfit3.protocol.core.readLe16
import com.openfit3.protocol.core.readLe32

/**
 * Walks the top-level parameter list of a Moden `SYNC_DATA` frame (header `0x82`).
 *
 * A frame is `[0x82][numberOfTotalParams][param]...` where each parameter starts with
 * its type byte:
 * - `0xE0` sequence number: 2 little-endian bytes
 * - `0x05` DeviceInfo: 1-byte payload length followed by that many tagged bytes
 * - any other type: a feature stream (`[hasNext][record]...`). The watch may emit more
 *   than one top-level feature parameter per frame (e.g. captured floor frames repeat
 *   type 141 for every record, followed by a DeviceInfo footer). Parsing the whole
 *   list avoids assuming the wanted feature is always the first parameter at offset 5.
 */
internal object ModemSyncFrame {
    const val HEADER = 0x82
    const val PARAM_SEQUENCE = 0xE0
    const val PARAM_DEVICE_INFO = 0x05

    private const val MAX_RECORDS = 128

    data class Feature(
        val type: Int,
        /** For data features: the record stream starting at the first `hasNext` byte. For DeviceInfo: its TLV payload. */
        val payload: ByteArray,
    )

    data class Frame(
        val sequence: Int?,
        val features: List<Feature>,
        val deviceInfo: ByteArray?,
    )

    private data class FixedSpec(val fieldCount: Int, val width: (Int) -> Int)

    private fun isBlob(width: Int) = width == Int.MIN_VALUE

    private val FIXED_SPECS: Map<Int, FixedSpec> = mapOf(
        // 7 PedometerStepCount: 12 fixed fields, tag 23 is one byte.
        7 to FixedSpec(12) { id ->
            when (id) {
                5, 1, 2, 3, 16, 17, 18, 19, 20, 21, 22 -> 4
                23 -> 1
                else -> -1
            }
        },
        // 14 Water intake: 6 fixed fields.
        14 to FixedSpec(6) { id ->
            when (id) {
                1, 3, 5, 161, 162 -> 4
                117 -> 16
                else -> -1
            }
        },
        // 17 Sleep stage: fixed 8 fields.
        17 to FixedSpec(8) { id ->
            when (id) {
                85 -> 16
                1, 2, 3, 5, 82, 151, 153 -> 4
                else -> -1
            }
        },
        // 138 Sleep goal: fixed 8 fields.
        138 to FixedSpec(8) { id ->
            when (id) {
                117 -> 16
                1, 2, 3, 5, 16, 17, 18, 19, 151, 153 -> 4
                else -> -1
            }
        },
        // 140 Sleep snoring: fixed 8 fields, tag 16 is a u64 duration.
        140 to FixedSpec(8) { id ->
            when (id) {
                16 -> 8
                117 -> 16
                1, 2, 3, 5, 151, 153 -> 4
                else -> -1
            }
        },
        // 141 Floors climbed: fixed 7 fields, tag 17 is a length-prefixed blob.
        141 to FixedSpec(7) { id ->
            when (id) {
                117 -> 16
                17 -> Int.MIN_VALUE
                1, 2, 3, 5, 16 -> 4
                else -> -1
            }
        },
    )

    fun parse(message: ByteArray): Frame? {
        if (message.size < 3 || (message[0].toInt() and 0xff) != HEADER) return null
        val count = message[1].toInt() and 0xff
        if (count == 0) return null
        var offset = 2
        var sequence: Int? = null
        var deviceInfo: ByteArray? = null
        val features = ArrayList<Feature>()
        var params = 0
        // The final DeviceInfo footer is sometimes omitted in older frames/tests; stop
        // cleanly at end-of-packet after at least the sequence and one feature.
        while (params < count && offset < message.size) {
            val type = message[offset++].toInt() and 0xff
            when (type) {
                PARAM_SEQUENCE -> {
                    if (offset + 2 > message.size) return null
                    sequence = readLe16(message, offset)
                    offset += 2
                }
                PARAM_DEVICE_INFO -> {
                    if (offset >= message.size) return null
                    val length = message[offset++].toInt() and 0xff
                    if (offset + length > message.size) return null
                    val payload = message.copyOfRange(offset, offset + length)
                    if (deviceInfo == null) deviceInfo = payload
                    features += Feature(PARAM_DEVICE_INFO, payload)
                    offset += length
                }
                else -> {
                    val start = offset
                    val end = skipFeatureStream(message, offset, type) ?: return null
                    features += Feature(type, message.copyOfRange(start, end))
                    offset = end
                }
            }
            params++
        }
        if (sequence == null && features.isEmpty()) return null
        if (offset < message.size) return null
        return Frame(sequence, features, deviceInfo)
    }

    private fun skipFeatureStream(message: ByteArray, start: Int, type: Int): Int? {
        val spec = FIXED_SPECS[type]
        return if (spec != null) skipFixedStream(message, start, spec) else skipLengthPrefixedStream(message, start)
    }

    private fun skipLengthPrefixedStream(message: ByteArray, start: Int): Int? {
        var offset = start
        repeat(MAX_RECORDS) {
            if (offset >= message.size) return null
            val more = message[offset++].toInt() and 0xff
            if (more !in 0..1) return null
            val length = readLe32(message, offset) ?: return null
            offset += 4
            if (length <= 0 || length > message.size - offset) return null
            offset += length
            if (more == 0) return offset
        }
        return null
    }

    private fun skipFixedStream(message: ByteArray, start: Int, spec: FixedSpec): Int? {
        var offset = start
        repeat(MAX_RECORDS) {
            if (offset >= message.size) return null
            val more = message[offset++].toInt() and 0xff
            if (more !in 0..1) return null
            repeat(spec.fieldCount) {
                if (offset >= message.size) return null
                val id = message[offset++].toInt() and 0xff
                val width = spec.width(id)
                if (isBlob(width)) {
                    val length = readLe32(message, offset) ?: return null
                    offset += 4
                    if (length < 0 || length > message.size - offset) return null
                    offset += length
                } else {
                    if (width <= 0 || width > message.size - offset) return null
                    offset += width
                }
            }
            if (more == 0) return offset
        }
        return null
    }
}
