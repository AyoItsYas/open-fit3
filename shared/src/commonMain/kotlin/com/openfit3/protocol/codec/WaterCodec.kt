package com.openfit3.protocol.codec

import com.openfit3.protocol.core.readLe32
import com.openfit3.protocol.core.readLeFloat

/**
 * Decoder for Samsung Health water-intake tracker records (feature type 14).
 * Each record starts with a continuation byte (1 = more follows, 0 = last) and then
 * six tagged fields: 117 UUID, 1 start, 5 update, 3 timezone offset, 161 total ml,
 * 162 unit ml.
 */
object WaterCodec {
    const val DATA_TYPE = 14
    const val MIN_TIME = 946_684_800_000L // 2000-01-01T00:00:00Z
    const val MAX_TIME = 4_102_444_800_000L // 2100-01-01T00:00:00Z
    const val MAX_AMOUNT_ML = 100_000.0
    const val MAX_UNIT_ML = 10_000.0
    const val MAX_STORED_RECORDS = 10_000
    const val MAX_ID_LENGTH = 100
    private const val MAX_RECORDS = 128
    private const val FIELD_COUNT = 6
    private const val ZERO_UUID = "00000000-0000-0000-0000-000000000000"
    private const val MAX_FUTURE_SKEW_MS = 5 * 60_000L

    data class Intake(
        val id: String,
        val start: Long,
        val updateAt: Long? = null,
        val timeOffsetSeconds: Int? = null,
        val amountMl: Double,
        val unitAmountMl: Double? = null,
    )

    fun parse(message: ByteArray): List<Intake>? {
        val frame = ModemSyncFrame.parse(message) ?: return null
        val blocks = frame.features.filter { it.type == DATA_TYPE }
        if (blocks.isEmpty()) return null
        val result = ArrayList<Intake>()
        for (block in blocks) {
            result += parseFeature(block.payload, 0)?.intakes ?: return null
        }
        return result.takeIf { it.isNotEmpty() }
    }

    private data class ParsedFeature(val intakes: List<Intake>, val end: Int)

    private fun parseFeature(message: ByteArray, start: Int): ParsedFeature? {
        var offset = start
        val result = ArrayList<Intake>()
        repeat(MAX_RECORDS) {
            if (offset >= message.size) return null
            val more = message[offset++].toInt() and 0xff
            if (more !in 0..1) return null

            val fields = HashMap<Int, ByteArray>()
            repeat(FIELD_COUNT) {
                if (offset >= message.size) return null
                val id = message[offset++].toInt() and 0xff
                val width = when (id) {
                    1, 3, 5, 161, 162 -> 4
                    117 -> 16
                    else -> return null
                }
                if (fields.containsKey(id) || offset + width > message.size) return null
                fields[id] = message.copyOfRange(offset, offset + width)
                offset += width
            }

            decodeRecord(fields)?.let(result::add)
            if (more == 0) {
                return if (offset == message.size) ParsedFeature(result, offset) else null
            }
        }
        return null
    }

    /** Invalid records are skipped; structural errors reject the whole feature. */
    private fun decodeRecord(fields: Map<Int, ByteArray>): Intake? {
        val start = fields[1]?.let(::healthTime) ?: return null
        val updateAt = fields[5]?.let(::healthTime)?.takeIf { it != 0L }
        val timeOffset = fields[3]?.let { readLe32(it, 0) }
        val amount = fields[161]?.let { readLeFloat(it, 0) } ?: return null
        val unitAmount = fields[162]?.let { readLeFloat(it, 0) } ?: return null
        if (!amount.isFinite() || amount !in 0f..MAX_AMOUNT_ML.toFloat()) return null
        if (!unitAmount.isFinite() || unitAmount !in 0f..MAX_UNIT_ML.toFloat()) return null

        val uuid = fields[117]?.let(::uuidString)
        val id = uuid?.takeIf { it != ZERO_UUID } ?: start.toString()
        return Intake(
            id = id,
            start = start,
            updateAt = updateAt,
            timeOffsetSeconds = timeOffset,
            amountMl = amount.toDouble(),
            unitAmountMl = unitAmount.toDouble(),
        )
    }

    fun isValid(record: Intake, maxStart: Long = MAX_TIME): Boolean {
        if (record.id.length !in 1..MAX_ID_LENGTH) return false
        if (record.start !in MIN_TIME..maxStart) return false
        val updated = record.updateAt
        if (updated != null && updated !in MIN_TIME..MAX_TIME) return false
        if (!record.amountMl.isFinite() || record.amountMl !in 0.0..MAX_AMOUNT_ML) return false
        val unit = record.unitAmountMl
        if (unit != null && (!unit.isFinite() || unit !in 0.0..MAX_UNIT_ML)) return false
        return true
    }

    fun sanitize(records: List<Intake>): List<Intake> = collect(records, MAX_TIME)

    fun merge(existing: List<Intake>, incoming: List<Intake>, now: Long): List<Intake> {
        val latestStart = if (now > MAX_TIME - MAX_FUTURE_SKEW_MS) MAX_TIME
        else (now + MAX_FUTURE_SKEW_MS).coerceAtLeast(MIN_TIME)
        return collect(existing + incoming, latestStart)
    }

    private fun collect(records: List<Intake>, maxStart: Long): List<Intake> {
        val merged = LinkedHashMap<String, Intake>()
        records.forEach { record ->
            if (!isValid(record, maxStart)) return@forEach
            val previous = merged[record.id]
            if (previous != null && (previous.updateAt ?: 0L) > (record.updateAt ?: 0L)) {
                return@forEach
            }
            merged[record.id] = record
        }
        return merged.values
            .sortedWith(compareBy({ it.start }, { it.id }))
            .takeLast(MAX_STORED_RECORDS)
    }

    private fun healthTime(raw: ByteArray): Long {
        val seconds = readLe32(raw, 0)?.toLong()?.and(0xffff_ffffL) ?: return 0L
        if (seconds == 0L) return 0L
        return (seconds + 631_152_000L) * 1000L
    }

    private fun uuidString(raw: ByteArray): String {
        val hex = buildString(32) {
            for (index in 15 downTo 0) {
                val byte = raw[index].toInt() and 0xff
                append(HEX[(byte ushr 4) and 0x0f])
                append(HEX[byte and 0x0f])
            }
        }
        return buildString(36) {
            append(hex, 0, 8).append('-')
            append(hex, 8, 12).append('-')
            append(hex, 12, 16).append('-')
            append(hex, 16, 20).append('-')
            append(hex, 20, 32)
        }
    }

    private const val HEX = "0123456789abcdef"
}
