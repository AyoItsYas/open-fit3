package com.openfit3.protocol.codec

import com.openfit3.protocol.core.readLe32
import com.openfit3.protocol.core.readLe32Long
import com.openfit3.protocol.core.toSamsungUuid

/**
 * Fit3 `FOOD_GOAL` (feature type 134) decoder.
 *
 * Layout from the stock Fit3 plugin (`parseFoodGoalDataBytes` / FoodGoalConstants):
 * type 134, continuation byte, 4-byte record length, then tags:
 * 3 time offset, 5 update time, 6 set time, 7 goal type, 8 goal value (f32),
 * 9 goal by, 16 comment (u32 length + UTF-8), 117 data-uuid (16 bytes).
 */
object FoodGoalCodec {
    private const val SYNC_HEADER = 0x82
    private const val PARAM_SEQUENCE = 0xE0
    private const val FEATURE_TYPE = HealthConstants.DATA_FOOD_GOAL

    data class Goal(
        val dataUuid: String? = null,
        val updateTime: Long? = null,
        val setTime: Long? = null,
        val timeOffsetMillis: Int? = null,
        val goalType: Int? = null,
        val goalValue: Double? = null,
        val goalBy: Int? = null,
        val comment: String? = null,
    )

    fun parse(message: ByteArray): List<Goal>? {
        val frame = ModenSyncFrame.parse(message) ?: return null
        val blocks = frame.features.filter { it.type == FEATURE_TYPE }
        if (blocks.isEmpty()) return null
        val goals = ArrayList<Goal>()
        for (block in blocks) {
            val bytes = block.payload
            var offset = 0
            var records = 0
            while (true) {
                if (records++ >= 128 || offset >= bytes.size) return null
                val more = bytes[offset++].toInt() and 0xff
                if (more !in 0..1) return null
                val length = readLe32(bytes, offset) ?: return null
                offset += 4
                if (length <= 0 || length > bytes.size - offset) return null
                val goal = parseRecord(bytes, offset, offset + length) ?: return null
                goals += goal
                offset += length
                if (more == 0) {
                    if (offset != bytes.size) return null
                    break
                }
            }
        }
        return goals
    }

    private fun parseRecord(message: ByteArray, start: Int, end: Int): Goal? {
        var offset = start
        var goal = Goal()
        while (offset < end) {
            val tag = message[offset++].toInt() and 0xff
            when (tag) {
                3 -> {
                    if (offset + 4 > end) return null
                    goal = goal.copy(timeOffsetMillis = readLe32(message, offset))
                    offset += 4
                }
                5, 6 -> {
                    val time = readTime(message, offset, end) ?: return null
                    goal = if (tag == 5) goal.copy(updateTime = time) else goal.copy(setTime = time)
                    offset += 4
                }
                7 -> {
                    if (offset + 4 > end) return null
                    goal = goal.copy(goalType = readLe32(message, offset))
                    offset += 4
                }
                8 -> {
                    if (offset + 4 > end) return null
                    val value = readLe32(message, offset)?.let(Float::fromBits)?.toDouble()
                    if (value == null || !value.isFinite() || value < 0.0 || value > 100_000.0) return null
                    goal = goal.copy(goalValue = value)
                    offset += 4
                }
                9 -> {
                    if (offset + 4 > end) return null
                    goal = goal.copy(goalBy = readLe32(message, offset))
                    offset += 4
                }
                16 -> {
                    val length = readLe32(message, offset) ?: return null
                    offset += 4
                    if (length < 0 || offset + length > end) return null
                    goal = goal.copy(comment = message.copyOfRange(offset, offset + length).decodeToString())
                    offset += length
                }
                117 -> {
                    if (offset + 16 > end) return null
                    goal = goal.copy(dataUuid = message.copyOfRange(offset, offset + 16).toSamsungUuid())
                    offset += 16
                }
                else -> return null
            }
        }
        return goal.takeIf { it.goalValue != null || it.goalType != null || it.dataUuid != null }
    }

    private fun readTime(message: ByteArray, offset: Int, end: Int): Long? {
        if (offset + 4 > end) return null
        val raw = readLe32Long(message, offset) ?: return null
        return if (raw == 0L) 0L else (raw + 631_152_000L) * 1000L
    }
}
