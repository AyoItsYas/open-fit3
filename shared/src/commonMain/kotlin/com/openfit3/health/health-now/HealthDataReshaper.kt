package com.openfit3.health.now

import com.openfit3.database.HealthSnapshotRow
import com.openfit3.database.HeartRateSampleRow
import com.openfit3.database.SleepEpisodeRow
import com.openfit3.database.SleepStageRow
import com.openfit3.database.Spo2SampleRow
import com.openfit3.database.StepRecordRow
import com.openfit3.database.WatchHealthData
import com.openfit3.database.WaterIntakeRow
import com.openfit3.protocol.codec.SleepCodec
import com.openfit3.protocol.core.localEpochDay

/**
 * Pure translation from persisted watch rows into platform-neutral health records.
 * Unsupported watch details (stress, walk/run split, min/max heart rate, sleep score,
 * water metadata, etc.) stay in the database tables and are never touched.
 */
object HealthDataReshaper {
    private const val MIN_TIME = 946_684_800_000L // 2000-01-01T00:00:00Z
    private const val DAY_MILLIS = 86_400_000L
    private const val MAX_RECORD_VALUE = 1_000_000.0
    private const val MAX_SLEEP_MS = 36 * 60 * 60_000L
    private const val MAX_ZONE_OFFSET_SECONDS = 64_800

    fun toHealthRecords(
        data: WatchHealthData,
        zoneOffsetMillis: (Long) -> Int = { 0 },
    ): List<HealthRecord> {
        val records = ArrayList<HealthRecord>()

        data.stepRecords.forEach { row -> addStepRecords(row, records) }
        data.heartRateSamples.forEach { row -> addHeartRate(row, records) }
        data.spo2Samples.forEach { row -> addSpo2(row, records) }
        addSleep(data.sleepEpisodes, data.sleepStages, records)
        addHydration(data.waterIntakes, records)
        data.healthSnapshots.forEach { row -> addFloors(row, zoneOffsetMillis, records) }
        return records
    }

    private fun addStepRecords(row: StepRecordRow, records: MutableList<HealthRecord>) {
        val start = row.recordedAtMs
        val duration = row.durationMs?.takeIf { it in 1..60_000 } ?: 60_000
        val end = start + duration
        if (start < MIN_TIME || end <= start) return
        val prefix = "${row.deviceAddress}:$start"
        val count = row.count
        if (count != null && count in 1..MAX_RECORD_VALUE.toInt()) {
            records += HealthRecord.Steps(start, end, count.toLong(), "steps:$prefix")
        }
        val distance = row.distanceMeters
        if (distance != null && distance.isFinite() && distance > 0.0 &&
            distance <= MAX_RECORD_VALUE
        ) {
            records += HealthRecord.Distance(start, end, distance, "distance:$prefix")
        }
        val calories = row.calories
        if (calories != null && calories.isFinite() && calories > 0.0 &&
            calories <= MAX_RECORD_VALUE
        ) {
            records += HealthRecord.ActiveCalories(start, end, calories, "calories:$prefix")
        }
    }

    private fun addHeartRate(row: HeartRateSampleRow, records: MutableList<HealthRecord>) {
        val bpm = row.bpm?.takeIf { it in 25..250 } ?: return
        val at = row.recordedAtMs
        if (at < MIN_TIME) return
        records += HealthRecord.HeartRate(
            time = at,
            beatsPerMinute = bpm,
            stableId = "heart-rate:${row.deviceAddress}:$at",
        )
    }

    private fun addSpo2(row: Spo2SampleRow, records: MutableList<HealthRecord>) {
        val percent = row.percent?.takeIf { it in 50..100 } ?: return
        val at = row.recordedAtMs
        if (at < MIN_TIME) return
        records += HealthRecord.OxygenSaturation(
            time = at,
            percent = percent.toDouble(),
            stableId = "spo2:${row.deviceAddress}:$at",
        )
    }

    private fun addSleep(
        episodes: List<SleepEpisodeRow>,
        stages: List<SleepStageRow>,
        records: MutableList<HealthRecord>,
    ) {
        val stagesBySleep = stages.groupBy { it.deviceAddress to it.sleepId }
        episodes.forEach { episode -> addSleepEpisode(episode, stagesBySleep, records) }
    }

    private fun addSleepEpisode(
        episode: SleepEpisodeRow,
        stagesBySleep: Map<Pair<String, String>, List<SleepStageRow>>,
        records: MutableList<HealthRecord>,
    ) {
        val start = episode.startMs ?: return
        val end = episode.endMs ?: return
        if (start < MIN_TIME || end <= start || end - start > MAX_SLEEP_MS) return
        val id = episode.id.ifBlank { "$start:$end" }
        val sleepEpisode = SleepCodec.Episode(id, start, end)
        val rawStages = stagesBySleep[episode.deviceAddress to episode.id].orEmpty().map { row ->
            SleepCodec.Stage(row.sleepId, row.startMs, row.endMs, row.kind ?: -1)
        }
        val mappedStages = if (SleepCodec.completeStages(sleepEpisode, rawStages)) {
            val sorted = SleepCodec.stagesFor(sleepEpisode, rawStages).mapNotNull { stage ->
                val kind = when (stage.kind) {
                    SleepCodec.AWAKE -> SleepStageKind.AWAKE
                    SleepCodec.LIGHT -> SleepStageKind.LIGHT
                    SleepCodec.DEEP -> SleepStageKind.DEEP
                    SleepCodec.REM -> SleepStageKind.REM
                    else -> null
                } ?: return@mapNotNull null
                SleepStage(stage.start, stage.end, kind)
            }.filter { it.end > it.start }.sortedBy { it.start }
            mergeAdjacent(sorted)
        } else {
            emptyList()
        }
        records += HealthRecord.Sleep(
            start = start,
            end = end,
            stages = mappedStages,
            stableId = "sleep:${episode.deviceAddress}:$id",
        )
    }

    private fun mergeAdjacent(stages: List<SleepStage>): List<SleepStage> {
        val result = ArrayList<SleepStage>()
        for (stage in stages) {
            val last = result.lastOrNull()
            if (last != null && last.kind == stage.kind && stage.start <= last.end) {
                result[result.lastIndex] = last.copy(end = maxOf(last.end, stage.end))
            } else if (last == null || stage.start >= last.end) {
                result += stage
            }
        }
        return result
    }

    private fun addHydration(intakes: List<WaterIntakeRow>, records: MutableList<HealthRecord>) {
        val byId = LinkedHashMap<String, WaterIntakeRow>()
        intakes.forEach { row ->
            val start = row.startMs ?: return@forEach
            val amount = row.amountMl ?: return@forEach
            if (start < MIN_TIME || !amount.isFinite() || amount <= 0.0 || amount > 100_000.0) {
                return@forEach
            }
            byId["${row.deviceAddress}:${row.id}"] = row
        }
        byId.forEach { (key, row) ->
            val start = row.startMs ?: return@forEach
            val amount = row.amountMl ?: return@forEach
            records += HealthRecord.Hydration(
                start = start,
                // Health Connect requires start < end; watch records a point in time.
                end = start + 1L,
                milliliters = amount,
                zoneOffsetSeconds = row.timeOffsetSeconds?.takeIf {
                    it in -MAX_ZONE_OFFSET_SECONDS..MAX_ZONE_OFFSET_SECONDS
                },
                stableId = "hydration:$key",
            )
        }
    }

    private fun addFloors(
        snapshot: HealthSnapshotRow,
        zoneOffsetMillis: (Long) -> Int,
        records: MutableList<HealthRecord>,
    ) {
        val floors = snapshot.floors?.takeIf {
            it.isFinite() && it > 0.0 && it <= MAX_RECORD_VALUE
        } ?: return
        val at = snapshot.lastSyncMs ?: snapshot.lastSuccessfulSyncMs ?: return
        if (at < MIN_TIME) return
        val offsetMillis = zoneOffsetMillis(at)
        val day = snapshot.stepDay ?: localEpochDay(at, offsetMillis)
        val dayStart = day * DAY_MILLIS - zoneOffsetMillis(day * DAY_MILLIS)
        val dayEnd = dayStart + DAY_MILLIS
        val end = minOf(dayEnd, at)
        if (dayStart < MIN_TIME || end <= dayStart) return
        records += HealthRecord.FloorsClimbed(
            start = dayStart,
            end = end,
            floors = floors,
            stableId = "floors:${snapshot.deviceAddress}:$day",
        )
    }
}
