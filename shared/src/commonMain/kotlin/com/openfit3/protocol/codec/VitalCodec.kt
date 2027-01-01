package com.openfit3.protocol.codec

import com.openfit3.protocol.core.readLe32
import com.openfit3.protocol.core.readLe32Long
import com.openfit3.protocol.core.toSamsungUuid

/**
 * Strict decoder for the length-prefixed Health records used by Fit3.
 * Field widths and feature ids follow the stock plugin's parsers; unknown layouts are
 * rejected rather than guessed from byte windows.
 */
object VitalCodec {
    data class Sample(
        val type: Int,
        val startMillis: Long?,
        val endMillis: Long?,
        val value: Int?,
        val min: Int?,
        val max: Int?,
        val score: Int?,
        val uuid: String? = null,
        val efficiency: Double? = null,
        val hasSleepData: Int? = null,
        val combinedUuid: String? = null,
        val extraData: Int? = null,
        val totalRemDuration: Int? = null,
        val timeOffset: Long? = null,
    ) {
        val measuredAt: Long? get() = endMillis ?: startMillis
    }

    fun parse(message: ByteArray): List<Sample>? {
        val frame = ModenSyncFrame.parse(message) ?: return null
        val blocks = frame.features.filter { it.type in VITAL_TYPES }
        if (blocks.isEmpty()) return null
        val samples = ArrayList<Sample>()
        for (block in blocks) {
            val type = block.type
            val bytes = block.payload
            var offset = 0
            var records = 0
            while (true) {
                if (records++ >= 128 || offset + 5 > bytes.size) return null
                val more = bytes[offset++].toInt() and 0xff
                if (more !in 0..1) return null
                val length = readLe32(bytes, offset) ?: return null
                offset += 4
                if (length <= 0 || length > 65_536 || length > bytes.size - offset) return null
                val start = offset
                val end = offset + length
                val sample = parseRecord(type, bytes, start, end, false)
                    ?: (if (type == 16) parseRecord(type, bytes, start, end, true) else null)
                    ?: return null
                samples += sample
                offset += length
                if (more == 0) {
                    if (offset != bytes.size) return null
                    break
                }
            }
        }
        return samples
    }

    private val VITAL_TYPES = setOf(10, 16, 19, 112)

    private fun parseRecord(
        type: Int,
        bytes: ByteArray,
        start: Int,
        end: Int,
        slotScalars: Boolean,
    ): Sample? {
        val fields = HashMap<Int, ByteArray>()
        var offset = start
        while (offset < end) {
            val id = bytes[offset++].toInt() and 0xff
            val width = fieldWidth(type, id, slotScalars)
            if (width == 0) return null
            if (width < 0) {
                if (offset + 4 > end) return null
                val blobLength = readLe32(bytes, offset) ?: return null
                offset += 4
                if (blobLength < 0 || blobLength > 65_536 || offset + blobLength > end) return null
                offset += blobLength
            } else {
                if (offset + width > end) return null
                fields[id] = bytes.copyOfRange(offset, offset + width)
                offset += width
            }
        }
        val startTime = fields[1]?.let(::healthTime)
        val endTime = fields[2]?.let(::healthTime)
        val value = when (type) {
            10 -> fields[32]?.unsignedByte()
            19 -> fields[96]?.unsignedByte()
            112 -> fields[169]?.unsignedByte()
            else -> null
        }
        val min = when (type) {
            10 -> fields[33]?.unsignedByte()
            19 -> fields[102]?.unsignedByte()
            112 -> fields[171]?.unsignedByte()
            else -> null
        }
        val max = when (type) {
            10 -> fields[34]?.unsignedByte()
            19 -> fields[103]?.unsignedByte()
            112 -> fields[172]?.unsignedByte()
            else -> null
        }
        return Sample(
            type, startTime, endTime, value, min, max,
            if (type == 16) fields[83]?.unsignedByte() else null,
            fields[117]?.toSamsungUuid(),
            efficiency = if (type == 16) fields[80]?.let { readLe32(it, 0)?.let(Float::fromBits)?.toDouble() } else null,
            hasSleepData = if (type == 16) fields[81]?.unsignedByte()?.let { if (it == 255) -1 else it } else null,
            combinedUuid = if (type == 16) fields[82]?.toSamsungUuid() else null,
            extraData = if (type == 16) fields[86]?.unsignedByte() else null,
            totalRemDuration = if (type == 16) fields[40]?.let { readLe32(it, 0) } else null,
            timeOffset = fields[3]?.let { readLe32Long(it, 0) },
        )
    }

    private fun fieldWidth(type: Int, id: Int, slotScalars: Boolean): Int {
        if (id in setOf(1, 2, 3, 5, 151, 153)) return 4
        return when (type) {
            10 -> when (id) {
                32, 33, 34, 35 -> 1
                36 -> -1 // minute bins: 4-byte length, then packed entries
                37 -> 2
                else -> 0
            }
            19 -> when (id) {
                96, 102, 103 -> 1
                97 -> 4
                98 -> -1
                else -> 0
            }
            112 -> when (id) {
                117 -> 16
                169, 170, 171, 172 -> 1
                173 -> 2
                174 -> 4
                175 -> -1
                else -> 0
            }
            16 -> when (id) {
                in 28..37 -> if (slotScalars) 4 else 2
                40, 80 -> 4
                81, 83, 86 -> if (slotScalars) 4 else 1
                82, 117 -> 16
                else -> 0
            }
            else -> 0
        }
    }

    private fun ByteArray.unsignedByte(): Int = this[0].toInt() and 0xff

    private fun healthTime(raw: ByteArray): Long =
        ((readLe32Long(raw, 0) ?: 0L) + 631_152_000L) * 1000L

    // Sequence echo helper kept for diagnostics.
}
