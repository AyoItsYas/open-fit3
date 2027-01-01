package com.openfit3.protocol.codec

import com.openfit3.protocol.core.localEpochDay
import com.openfit3.protocol.core.localMillisOfDay
import com.openfit3.protocol.core.readLe16
import com.openfit3.protocol.core.readLe32
import com.openfit3.protocol.core.readLe32Long
import com.openfit3.protocol.core.toSamsungUuid

/**
 * Samsung sleep feature codecs. Field ids and widths follow the stock Fit3 plugin's
 * `ModenByteToJsonDataParser` (`parseSleepByteData`, `parseSleepStageByteData`,
 * `parseSleepCombinedDataByte`, `parseSleepRawDataByteData`, `parseSleepSnoringByteData`,
 * `parseSleepGoalByteData`, `parseSleepDataByteData`).
 *
 * Feature types (see `ModenParameterConstants.FeatureDataType`):
 * - 16 SLEEP: one length-prefixed record per episode (start/end, score, efficiency, …).
 * - 17 SLEEP_STAGE: fixed 8-field records (sleep-id, start, end, time-offset, update,
 *   stage, create/modify versions). Continues with a non-zero continuation byte.
 * - 18 SLEEP_DATA: sleep-status binning referenced by a shared `sleep_uuid`.
 * - 137 SLEEP_COMBINED: the Fit3 combined night summary (score, efficiency, recovery,
 *   sleep cycle, awakening, factors, …).
 * - 138 SLEEP_GOAL / 139 SLEEP_RAW_DATA / 140 SLEEP_SNORING: goal, raw acc/RRI binning,
 *   and snoring duration respectively.
 *
 * Stage `kind` values match HealthConstants.SleepStage (40001 awake, 40002 light,
 * 40003 deep, 40004 rem). All 16-byte identity fields (117 data-uuid, 82 combined-id,
 * 85 sleep-id, 83 sleep-uuid) are decoded with [toSamsungUuid] so episodes, stages, and
 * combined summaries correlate by id.
 */
object SleepCodec {
    data class Episode(
        val id: String,
        val start: Long,
        val end: Long,
        val score: Int? = null,
        val efficiency: Double? = null,
        val hasSleepData: Int? = null,
        val combinedId: String? = null,
        val extraData: SleepResultType? = null,
        val totalRemDurationMin: Int? = null,
        val timeOffsetMillis: Long? = null,
    )

    data class Stage(
        val sleepId: String,
        val start: Long,
        val end: Long,
        val kind: Int,
        val timeOffsetMillis: Long? = null,
    )

    data class Combined(
        val dataUuid: String,
        val start: Long,
        val end: Long,
        val quality: Int? = null,
        val efficiency: Double? = null,
        val hasSleepData: Int? = null,
        val originalBedTime: Long? = null,
        val originalWakeUpTime: Long? = null,
        val originalEfficiency: Double? = null,
        val sleepScore: Int? = null,
        val sleepDurationMin: Int? = null,
        val sleepCycle: Int? = null,
        val movementAwakening: Double? = null,
        val physicalRecovery: Double? = null,
        val mentalRecovery: Double? = null,
        val factors: List<Int?> = List(10) { null },
        val dataVersion: Int? = null,
        val totalRemDurationMin: Int? = null,
        val timeOffsetMillis: Long? = null,
    )

    data class Snoring(
        val dataUuid: String,
        val start: Long,
        val end: Long,
        val durationSec: Long?,
    )

    data class SleepGoal(
        val dataUuid: String,
        val setTime: Long?,
        val bedTime: Long?,
        val wakeUpTime: Long?,
        val sleepTime: Long?,
    )

    /** Raw accelerometer and R-R-interval binning for one sleep session (feature 139). */
    data class RawBin(val acc: List<Int>, val rri: List<List<Int>>)

    data class RawData(
        val sleepUuid: String,
        val dataUuid: String?,
        val start: Long?,
        val bins: List<RawBin>,
    )

    /** Per-bin sleep status (feature 18). */
    data class StatusBin(val status: Double, val start: Long)

    data class SleepStatus(
        val sleepUuid: String,
        val start: Long?,
        val bins: List<StatusBin>,
    )

    data class Records(val episodes: List<Episode>, val stages: List<Stage>)

    const val AWAKE = 40001
    const val LIGHT = 40002
    const val DEEP = 40003
    const val REM = 40004

    private const val MAX_RECORDS = 128
    private const val MAX_BLOB = 1 shl 20

    /** 1 start, 2 end, 3 time-offset, 5 update, 40 rem-duration, 151/153 versions. */
    private val COMMON_INT_FIELDS = setOf(1, 2, 3, 5, 40, 151, 153)

    enum class SleepResultType { STATE, STAGE, STATE_NOT_ENOUGH_HR, STATE_CONT_HR_OFF }

    private fun resultType(value: Int): SleepResultType? = when (value) {
        1 -> SleepResultType.STATE
        2 -> SleepResultType.STATE_NOT_ENOUGH_HR
        3 -> SleepResultType.STATE_CONT_HR_OFF
        4 -> SleepResultType.STAGE
        else -> null
    }

    /** Merge a captured frame's sleep episodes (16) and stages (17) into the running set. */
    fun merge(episodes: List<Episode>, stages: List<Stage>, packet: ByteArray, now: Long): Records {
        val incoming = VitalCodec.parse(packet)?.filter { it.type == 16 }?.mapNotNull { sample ->
            val start = sample.startMillis ?: return@mapNotNull null
            val end = sample.endMillis ?: return@mapNotNull null
            if (!valid(start, end, now)) return@mapNotNull null
            Episode(
                id = sample.uuid ?: "$start:$end",
                start = start,
                end = end,
                score = sample.score?.takeIf { it in 0..100 },
                efficiency = sample.efficiency?.takeIf { it.isFinite() && it.inRange(0.0, 100.0) },
                hasSleepData = sample.hasSleepData,
                combinedId = sample.combinedUuid,
                extraData = sample.extraData?.let(::resultType),
                totalRemDurationMin = sample.totalRemDuration,
                timeOffsetMillis = sample.timeOffset,
            )
        }.orEmpty()
        val incomingStages = parseStages(packet)?.filter { valid(it.start, it.end, now) }.orEmpty()
        return Records(
            (episodes + incoming).associateBy { it.id }.values.sortedBy { it.start },
            (stages + incomingStages).associateBy { Triple(it.sleepId, it.start, it.end) }
                .values.sortedBy { it.start },
        )
    }

    private fun valid(start: Long, end: Long, now: Long) =
        start >= 946_684_800_000L && end > start && end - start <= 36 * 3_600_000L && end <= now + 300_000L

    /** Fixed 8-field sleep-stage records (feature 17), no length prefix. */
    fun parseStages(packet: ByteArray): List<Stage>? = fixedFieldRecords(
        packet,
        HealthConstants.DATA_SLEEP_STAGE,
        fieldCount = 8,
        width = { id -> if (id == 85) 16 else if (id in COMMON_INT_FIELDS || id == 82) 4 else -1 },
    ) { fields ->
        val start = fields[1]?.let(::time) ?: return@fixedFieldRecords null
        val end = fields[2]?.let(::time) ?: return@fixedFieldRecords null
        val kind = fields[82]?.let(::int) ?: return@fixedFieldRecords null
        val id = fields[85]?.toSamsungUuid() ?: return@fixedFieldRecords null
        Stage(id, start, end, kind, fields[3]?.let(::timeOffset))
    }

    /** Length-prefixed Fit3 combined-sleep summary (feature 137). */
    fun parseCombined(packet: ByteArray): List<Combined>? =
        parseCombinedWith(packet, slotScalars = false) ?: parseCombinedWith(packet, slotScalars = true)

    private fun parseCombinedWith(packet: ByteArray, slotScalars: Boolean): List<Combined>? =
        lengthPrefixedRecords(
            packet,
            HealthConstants.DATA_SLEEP_COMBINED,
            width = { id -> combinedWidth(id, slotScalars) },
        ) { fields ->
            val start = fields[1]?.let(::time) ?: return@lengthPrefixedRecords null
            val end = fields[2]?.let(::time) ?: return@lengthPrefixedRecords null
            val uuid = fields[117]?.toSamsungUuid() ?: return@lengthPrefixedRecords null
            Combined(
                dataUuid = uuid,
                start = start,
                end = end,
                quality = fields[16]?.let(::int),
                efficiency = fields[17]?.let(::float)?.finite(),
                hasSleepData = fields[18]?.let(::byte)?.orMinusOne(),
                originalBedTime = fields[19]?.let(::time),
                originalWakeUpTime = fields[20]?.let(::time),
                originalEfficiency = fields[21]?.let(::float)?.finite(),
                sleepScore = fields[22]?.let(::byte),
                sleepDurationMin = fields[23]?.let(::uShort),
                sleepCycle = fields[24]?.let(::byte),
                movementAwakening = fields[25]?.let(::float)?.finite(),
                physicalRecovery = fields[26]?.let(::float)?.finite(),
                mentalRecovery = fields[27]?.let(::float)?.finite(),
                factors = (28..37).map { fields[it]?.let { f -> uShort(f) } },
                dataVersion = fields[38]?.let(::int),
                totalRemDurationMin = fields[40]?.let(::int),
                timeOffsetMillis = fields[3]?.let(::timeOffset),
            )
        }

    /** Fixed 8-field snoring records (feature 140). */
    fun parseSnoring(packet: ByteArray): List<Snoring>? = fixedFieldRecords(
        packet,
        HealthConstants.DATA_SLEEP_SNORING,
        fieldCount = 8,
        width = { id ->
            when (id) {
                16 -> 8
                117 -> 16
                in COMMON_INT_FIELDS -> 4
                else -> -1
            }
        },
    ) { fields ->
        val start = fields[1]?.let(::time) ?: return@fixedFieldRecords null
        val end = fields[2]?.let(::time) ?: return@fixedFieldRecords null
        val uuid = fields[117]?.toSamsungUuid() ?: return@fixedFieldRecords null
        Snoring(uuid, start, end, fields[16]?.let(::long64))
    }

    /** Fixed 8-field sleep-goal records (feature 138, typically one active goal). */
    fun parseGoal(packet: ByteArray): List<SleepGoal>? = fixedFieldRecords(
        packet,
        HealthConstants.DATA_SLEEP_GOAL,
        fieldCount = 8,
        width = { id -> if (id == 117) 16 else if (id in COMMON_INT_FIELDS || id in 16..19) 4 else -1 },
    ) { fields ->
        val uuid = fields[117]?.toSamsungUuid() ?: return@fixedFieldRecords null
        SleepGoal(
            dataUuid = uuid,
            setTime = fields[16]?.let(::time),
            bedTime = fields[17]?.let(::long),
            wakeUpTime = fields[18]?.let(::long),
            sleepTime = fields[19]?.let(::long),
        )
    }

    /** Length-prefixed raw sleep binning (feature 139). */
    fun parseRawData(packet: ByteArray): List<RawData>? = lengthPrefixedRecords(
        packet,
        HealthConstants.DATA_SLEEP_RAW_DATA,
        width = { id ->
            when (id) {
                83, 117 -> 16
                173 -> Int.MIN_VALUE
                in COMMON_INT_FIELDS -> 4
                else -> -1
            }
        },
    ) { fields ->
        val uuid = fields[83]?.toSamsungUuid() ?: return@lengthPrefixedRecords null
        val start = fields[1]?.let(::time)
        val bins = fields[173]?.let(::parseRawBins).orEmpty()
        RawData(uuid, fields[117]?.toSamsungUuid(), start, bins)
    }

    /** Length-prefixed sleep-status binning (feature 18). */
    fun parseSleepData(packet: ByteArray): List<SleepStatus>? = lengthPrefixedRecords(
        packet,
        HealthConstants.DATA_SLEEP_DATA,
        width = { id ->
            when (id) {
                83, 117 -> 16
                84 -> Int.MIN_VALUE
                in COMMON_INT_FIELDS -> 4
                else -> -1
            }
        },
    ) { fields ->
        val uuid = fields[83]?.toSamsungUuid() ?: return@lengthPrefixedRecords null
        SleepStatus(uuid, fields[1]?.let(::time), fields[84]?.let(::parseStatusBins).orEmpty())
    }

    private fun parseRawBins(bytes: ByteArray): List<RawBin> {
        val result = ArrayList<RawBin>()
        var offset = 0
        while (offset + 18 <= bytes.size) {
            val acc = ArrayList<Int>(7)
            repeat(7) {
                acc += readLe16(bytes, offset) ?: 0
                offset += 2
            }
            val count = readLe32(bytes, offset) ?: break
            offset += 4
            if (count < 0 || count > bytes.size || offset + count * 4 > bytes.size) break
            val rri = ArrayList<List<Int>>(count)
            repeat(count) {
                val a = bytes[offset].toInt() and 0xff
                val b = bytes[offset + 1].toInt() and 0xff
                val c = readLe16(bytes, offset + 2) ?: 0
                offset += 4
                rri += listOf(a, b, c)
            }
            result += RawBin(acc, rri)
        }
        return result
    }

    private fun parseStatusBins(bytes: ByteArray): List<StatusBin> {
        val result = ArrayList<StatusBin>()
        var offset = 0
        while (offset + 8 <= bytes.size) {
            val status = readLe32(bytes, offset)?.let(Float::fromBits)?.toDouble() ?: break
            val at = time(bytes.copyOfRange(offset + 4, offset + 8))
            offset += 8
            result += StatusBin(status, at)
        }
        return result
    }

    // --- Shared record walkers ---------------------------------------------------------

    private inline fun <T> lengthPrefixedRecords(
        packet: ByteArray,
        type: Int,
        noinline width: (Int) -> Int,
        build: (Map<Int, ByteArray>) -> T?,
    ): List<T>? {
        val frame = ModemSyncFrame.parse(packet) ?: return null
        val blocks = frame.features.filter { it.type == type }
        if (blocks.isEmpty()) return null
        val result = ArrayList<T>()
        for (block in blocks) {
            var offset = 0
            var records = 0
            val bytes = block.payload
            while (true) {
                if (records++ >= MAX_RECORDS || offset >= bytes.size) return null
                val more = bytes[offset++].toInt() and 0xff
                if (more !in 0..1) return null
                val length = readLe32(bytes, offset) ?: return null
                offset += 4
                if (length <= 0 || length > MAX_BLOB || length > bytes.size - offset) return null
                val fields = fieldsIn(bytes, offset, offset + length, width) ?: return null
                offset += length
                build(fields)?.let(result::add)
                if (more == 0) {
                    if (offset != bytes.size) return null
                    break
                }
            }
        }
        return result
    }

    private inline fun <T> fixedFieldRecords(
        packet: ByteArray,
        type: Int,
        fieldCount: Int,
        width: (Int) -> Int,
        build: (Map<Int, ByteArray>) -> T?,
    ): List<T>? {
        val frame = ModemSyncFrame.parse(packet) ?: return null
        val blocks = frame.features.filter { it.type == type }
        if (blocks.isEmpty()) return null
        val result = ArrayList<T>()
        for (block in blocks) {
            val bytes = block.payload
            var offset = 0
            var records = 0
            while (true) {
                if (records++ >= MAX_RECORDS || offset >= bytes.size) return null
                val more = bytes[offset++].toInt() and 0xff
                if (more !in 0..1) return null
                val fields = HashMap<Int, ByteArray>()
                repeat(fieldCount) {
                    if (offset >= bytes.size) return null
                    val id = bytes[offset++].toInt() and 0xff
                    val w = width(id)
                    if (w <= 0 || offset + w > bytes.size) return null
                    if (fields.containsKey(id)) return null
                    fields[id] = bytes.copyOfRange(offset, offset + w)
                    offset += w
                }
                build(fields)?.let(result::add)
                if (more == 0) {
                    if (offset != bytes.size) return null
                    break
                }
            }
        }
        return result
    }

    private fun fieldsIn(bytes: ByteArray, start: Int, end: Int, width: (Int) -> Int): Map<Int, ByteArray>? {
        val fields = HashMap<Int, ByteArray>()
        var offset = start
        while (offset < end) {
            if (offset >= bytes.size) return null
            val id = bytes[offset++].toInt() and 0xff
            val w = width(id)
            if (w == Int.MIN_VALUE) {
                // length-prefixed blob: 4-byte length then payload
                val length = readLe32(bytes, offset) ?: return null
                offset += 4
                if (length < 0 || length > MAX_BLOB || offset + length > end) return null
                if (fields.containsKey(id)) return null
                fields[id] = bytes.copyOfRange(offset, offset + length)
                offset += length
            } else {
                if (w <= 0 || offset + w > end) return null
                if (fields.containsKey(id)) return null
                fields[id] = bytes.copyOfRange(offset, offset + w)
                offset += w
            }
        }
        return fields
    }

    // --- Width + scalar helpers --------------------------------------------------------

    private fun combinedWidth(id: Int, slotScalars: Boolean): Int = when (id) {
        117 -> 16
        16, 17, 19, 20, 21, 25, 26, 27, 38 -> 4
        18, 22, 24, 39 -> if (slotScalars) 4 else 1
        23 -> if (slotScalars) 4 else 2
        in 28..37 -> if (slotScalars) 4 else 2
        in COMMON_INT_FIELDS -> 4
        else -> -1
    }

    private fun int(bytes: ByteArray): Int = readLe32(bytes, 0) ?: 0
    private fun long(bytes: ByteArray): Long = readLe32Long(bytes, 0) ?: 0L
    private fun long64(bytes: ByteArray): Long {
        var value = 0L
        for (index in minOf(8, bytes.size) - 1 downTo 0) {
            value = (value shl 8) or (bytes[index].toLong() and 0xffL)
        }
        return value
    }
    private fun byte(bytes: ByteArray): Int = bytes[0].toInt() and 0xff
    private fun uShort(bytes: ByteArray): Int = ((bytes[0].toInt() and 0xff) or ((bytes[1].toInt() and 0xff) shl 8))
    private fun float(bytes: ByteArray): Double = (readLe32(bytes, 0) ?: 0).let(Float::fromBits).toDouble()
    private fun Double.finite(): Double? = takeIf { isFinite() }
    private fun Double.inRange(min: Double, max: Double): Boolean = this >= min && this <= max
    private fun Int.orMinusOne(): Int = if (this == 255) -1 else this
    private fun time(bytes: ByteArray): Long {
        val seconds = readLe32Long(bytes, 0) ?: return 0L
        if (seconds == 0L) return 0L
        return (seconds + 631_152_000L) * 1000L
    }
    private fun timeOffset(bytes: ByteArray): Long = readLe32(bytes, 0)?.toLong() ?: 0L

    // --- Day math / aggregation -------------------------------------------------------

    fun forDay(episodes: List<Episode>, epochDay: Long, zoneOffsetMillis: Int): List<Episode> =
        episodes.filter { localEpochDay(it.end, zoneOffsetMillis) == epochDay }

    /** Label by the midpoint of the episode, not by when the user synced the bracelet. */
    fun isNight(episode: Episode, zoneOffsetMillis: Int): Boolean {
        val midpoint = episode.start + (episode.end - episode.start) / 2
        val hour = localMillisOfDay(midpoint, zoneOffsetMillis) / 3_600_000L
        return hour < 10 || hour >= 20
    }

    /** Stages belonging to an episode, clipped to the episode bounds. */
    fun stagesFor(episode: Episode, stages: List<Stage>): List<Stage> = stages.filter {
        (it.sleepId == episode.id || it.sleepId == episode.combinedId) &&
            it.start < episode.end && it.end > episode.start
    }.map { it.copy(start = maxOf(it.start, episode.start), end = minOf(it.end, episode.end)) }

    fun unionMillis(intervals: List<Pair<Long, Long>>): Long {
        var end = Long.MIN_VALUE
        var total = 0L
        intervals.filter { it.second > it.first }.sortedBy { it.first }.forEach { (a, b) ->
            total += (b - maxOf(a, end)).coerceAtLeast(0)
            end = maxOf(end, b)
        }
        return total
    }

    fun completeStages(episode: Episode, stages: List<Stage>): Boolean {
        val rows = stagesFor(episode, stages)
        val latestEnds = mutableMapOf<Int, Long>()
        val contradictory = rows.sortedBy { it.start }.any { row ->
            val conflict = latestEnds.any { (kind, end) -> kind != row.kind && end > row.start }
            latestEnds[row.kind] = maxOf(latestEnds[row.kind] ?: Long.MIN_VALUE, row.end)
            conflict
        }
        return !contradictory && rows.isNotEmpty() && rows.all { it.kind in AWAKE..REM } &&
            unionMillis(rows.map { it.start to it.end }) == episode.end - episode.start
    }

    fun awakenings(episode: Episode, stages: List<Stage>): Int {
        val awake = stagesFor(episode, stages).filter { it.kind == AWAKE }.sortedBy { it.start }
        var end = Long.MIN_VALUE
        var count = 0
        awake.forEach { if (it.start > end) count++; end = maxOf(end, it.end) }
        return count
    }

    fun durationMillis(episodes: List<Episode>, stages: List<Stage>): Long = unionMillis(episodes.flatMap { episode ->
        if (completeStages(episode, stages)) {
            stagesFor(episode, stages).filter { it.kind != AWAKE }.map { it.start to it.end }
        } else {
            listOf(episode.start to episode.end)
        }
    })

    fun todayMinutes(
        episodes: List<Episode>,
        stages: List<Stage>,
        now: Long,
        zoneOffsetMillis: Int,
    ): Int? {
        val today = localEpochDay(now, zoneOffsetMillis)
        val todayEpisodes = forDay(episodes, today, zoneOffsetMillis)
        return todayEpisodes.takeIf { it.isNotEmpty() }?.let {
            (durationMillis(it, stages) / 60_000L).toInt()
        }
    }
}
