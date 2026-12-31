package com.openfit3.protocol.codec

import com.openfit3.protocol.core.readLe32
import com.openfit3.protocol.core.readLe32Long
import com.openfit3.protocol.core.toSamsungUuid

/**
 * Fit3 `FLOORS_CLIMBED` (feature type 141) decoder.
 *
 * Wire layout (from the Fit3 plugin `ConsolidatedSyncDataParser` /
 * `ModenByteToJsonDataParser.parseFloorsClimbedByteData`):
 * - S10 frame header `0x82`, parameter count, then parameters starting at byte 2.
 * - `0xE0` sequence parameter: 2 bytes.
 * - `0x05` DeviceInfo parameter: 1-byte length followed by that many bytes.
 * - `0x8D` (141) floors parameter: repeated `[more u8]` + 7 tagged fields.
 *   Field ids: 1 start time, 2 end time, 3 time offset, 5 update time,
 *   16 floor count (f32), 17 raw list (le32 byte length + 8-byte
 *   `{ f32 floor, time32 endTime }` entries), 117 16-byte data-uuid.
 */
object FloorCodec {
    private const val SYNC_HEADER = 0x82
    private const val PARAM_SEQUENCE = 0xE0
    private const val PARAM_DEVICE_INFO = 0x05
    private const val TAG_DATA_UUID = 117

    data class RawSegment(
        val floors: Double,
        val endTime: Long,
    )

    data class Record(
        val dataUuid: String?,
        val start: Long?,
        val end: Long?,
        val updateAt: Long?,
        val timeOffsetMillis: Int?,
        val floors: Double,
        val rawSegments: List<RawSegment> = emptyList(),
    ) {
        /** Timestamp used for day bucketing; start/end/update are all within the same event. */
        val timestamp: Long get() = start ?: end ?: updateAt ?: 0L

        val key: String
            get() = dataUuid ?: "${start ?: 0L}:${end ?: 0L}:${updateAt ?: 0L}"
    }

    /** Returns all floor records in [message], or null if this is not a valid floors packet. */
    fun parse(message: ByteArray): List<Record>? {
        if (message.size < 3 || (message[0].toInt() and 0xff) != SYNC_HEADER) return null
        val count = message[1].toInt() and 0xff
        var offset = 2
        val records = mutableListOf<Record>()
        repeat(count) {
            if (offset >= message.size) return null
            val type = message[offset++].toInt() and 0xff
            when (type) {
                PARAM_SEQUENCE -> {
                    if (offset + 2 > message.size) return null
                    offset += 2
                }
                PARAM_DEVICE_INFO -> {
                    if (offset >= message.size) return null
                    val length = message[offset++].toInt() and 0xff
                    if (offset + length > message.size) return null
                    offset += length
                }
                HealthConstants.DATA_FLOORS_CLIMBED -> {
                    while (true) {
                        if (offset >= message.size) return null
                        val more = message[offset++].toInt() and 0xff
                        val parsed = parseRecord(message, offset) ?: return null
                        records += parsed.first
                        offset = parsed.second
                        if (more == 0) break
                    }
                }
                else -> return null
            }
        }
        return records.takeIf { it.isNotEmpty() }
    }

    private fun parseRecord(message: ByteArray, startOffset: Int): Pair<Record, Int>? {
        var offset = startOffset
        var uuid: String? = null
        var start: Long? = null
        var end: Long? = null
        var update: Long? = null
        var timeOffset: Int? = null
        var floors: Double? = null
        var rawSegments: List<RawSegment> = emptyList()

        repeat(7) {
            if (offset >= message.size) return null
            val tag = message[offset++].toInt() and 0xff
            when (tag) {
                1 -> {
                    start = readTime(message, offset) ?: return null
                    offset += 4
                }
                2 -> {
                    end = readTime(message, offset) ?: return null
                    offset += 4
                }
                3 -> {
                    timeOffset = readLe32(message, offset) ?: return null
                    offset += 4
                }
                5 -> {
                    update = readTime(message, offset) ?: return null
                    offset += 4
                }
                16 -> {
                    val bits = readLe32(message, offset) ?: return null
                    val value = Float.fromBits(bits).toDouble()
                    if (!value.isFinite() || value !in 0.0..1_000.0) return null
                    floors = value
                    offset += 4
                }
                17 -> {
                    val byteLength = readLe32(message, offset) ?: return null
                    offset += 4
                    if (byteLength < 0 || byteLength % 8 != 0 ||
                        offset + byteLength > message.size
                    ) return null
                    val segments = ArrayList<RawSegment>(byteLength / 8)
                    var cursor = offset
                    repeat(byteLength / 8) {
                        val bits = readLe32(message, cursor) ?: return null
                        val value = Float.fromBits(bits).toDouble()
                        if (!value.isFinite() || value !in 0.0..1_000.0) return null
                        val segmentEnd = readTime(message, cursor + 4) ?: return null
                        segments += RawSegment(value, segmentEnd)
                        cursor += 8
                    }
                    rawSegments = segments
                    offset += byteLength
                }
                TAG_DATA_UUID -> {
                    if (offset + 16 > message.size) return null
                    uuid = message.copyOfRange(offset, offset + 16).toSamsungUuid()
                    offset += 16
                }
                else -> return null
            }
        }
        val floorValue = floors ?: return null
        return Record(
            dataUuid = uuid,
            start = start,
            end = end,
            updateAt = update,
            timeOffsetMillis = timeOffset,
            floors = floorValue,
            rawSegments = rawSegments,
        ) to offset
    }

    private fun readTime(message: ByteArray, offset: Int): Long? {
        val raw = readLe32Long(message, offset) ?: return null
        return if (raw == 0L) 0L else (raw + 631_152_000L) * 1000L
    }
}
