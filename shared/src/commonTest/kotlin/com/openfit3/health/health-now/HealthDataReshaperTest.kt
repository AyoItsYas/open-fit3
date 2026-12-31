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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class HealthDataReshaperTest {
    private val address = "AA:BB"
    private val start = 1_700_000_000_000L

    @Test
    fun mapsSupportedWatchRowsToNeutralRecords() {
        val day = start / 86_400_000L
        val dayStart = day * 86_400_000L - 3_600_000L
        val data = WatchHealthData(
            stepRecords = listOf(
                StepRecordRow(
                    deviceAddress = address,
                    recordedAtMs = start,
                    count = 120,
                    walk = 100,
                    run = 20,
                    distanceMeters = 95.0,
                    calories = 7.5,
                    durationMs = 60_000,
                    updatedAtMs = start + 10,
                ),
                StepRecordRow(
                    deviceAddress = address,
                    recordedAtMs = start + 60_000,
                    count = 0,
                    walk = 0,
                    run = 0,
                    distanceMeters = 0.0,
                    calories = 0.0,
                    durationMs = 60_000,
                    updatedAtMs = start + 20,
                ),
            ),
            heartRateSamples = listOf(
                HeartRateSampleRow(address, start, 72, 60, 90, start + 30),
                HeartRateSampleRow(address, start + 1_000, 500, null, null, null),
            ),
            spo2Samples = listOf(
                Spo2SampleRow(address, start, 98, start + 30),
                Spo2SampleRow(address, start + 1_000, 150, null),
            ),
            sleepEpisodes = listOf(
                SleepEpisodeRow(address, "sleep-1", start, start + 60_000, start + 40),
            ),
            sleepStages = listOf(
                SleepStageRow(address, "sleep-1", start, start + 30_000, SleepCodec.LIGHT, start + 40),
                SleepStageRow(address, "sleep-1", start + 30_000, start + 60_000, SleepCodec.DEEP, start + 50),
            ),
            waterIntakes = listOf(
                WaterIntakeRow(address, "water-1", start, start + 5, 3600, 250.0, 200.0, start + 60),
                WaterIntakeRow(address, "water-bad", start, null, null, -1.0, null, null),
            ),
            healthSnapshots = listOf(
                HealthSnapshotRow(
                    deviceAddress = address,
                    floors = 12.0,
                    stepDay = day,
                    lastSyncMs = dayStart + 6 * 3_600_000L,
                    updatedAtMs = dayStart + 7 * 3_600_000L,
                ),
            ),
        )

        val records = HealthDataReshaper.toHealthRecords(data) { 3_600_000 }

        val stepsRecords = records.filterIsInstance<HealthRecord.Steps>()
        assertEquals(1, stepsRecords.size)
        val steps = stepsRecords.single()
        assertEquals(start, steps.start)
        assertEquals(start + 60_000, steps.end)
        assertEquals(120L, steps.count)
        assertEquals("steps:$address:$start", steps.stableId)

        val distance = assertIs<HealthRecord.Distance>(
            records.single { it.dataType == HealthDataType.DISTANCE },
        )
        assertEquals(95.0, distance.meters)
        assertEquals("distance:$address:$start", distance.stableId)

        val calories = assertIs<HealthRecord.ActiveCalories>(
            records.single { it.dataType == HealthDataType.ACTIVE_CALORIES },
        )
        assertEquals(7.5, calories.kilocalories)

        val heartRate = assertIs<HealthRecord.HeartRate>(
            records.single { it.dataType == HealthDataType.HEART_RATE },
        )
        assertEquals(start, heartRate.time)
        assertEquals(72, heartRate.beatsPerMinute)
        assertEquals("heart-rate:$address:$start", heartRate.stableId)

        val spo2 = assertIs<HealthRecord.OxygenSaturation>(
            records.single { it.dataType == HealthDataType.OXYGEN_SATURATION },
        )
        assertEquals(98.0, spo2.percent)

        val sleep = assertIs<HealthRecord.Sleep>(
            records.single { it.dataType == HealthDataType.SLEEP },
        )
        assertEquals(listOf(SleepStageKind.LIGHT, SleepStageKind.DEEP), sleep.stages.map { it.kind })
        assertEquals(start, sleep.stages.first().start)
        assertEquals(start + 60_000, sleep.stages.last().end)

        val hydration = assertIs<HealthRecord.Hydration>(
            records.single { it.dataType == HealthDataType.HYDRATION },
        )
        assertEquals(250.0, hydration.milliliters)
        assertEquals(start, hydration.start)
        assertEquals(start + 1L, hydration.end)
        assertEquals(3600, hydration.zoneOffsetSeconds)

        val floors = assertIs<HealthRecord.FloorsClimbed>(
            records.single { it.dataType == HealthDataType.FLOORS_CLIMBED },
        )
        assertEquals(12.0, floors.floors)
        assertEquals(dayStart, floors.start)
        assertEquals(dayStart + 6 * 3_600_000L, floors.end)
        assertEquals("floors:$address:$day", floors.stableId)

        assertEquals(8, records.size)
        assertEquals(records.size, records.map { it.stableId }.toSet().size)
    }

    @Test
    fun incompleteSleepStagesAreNotExported() {
        val data = WatchHealthData(
            sleepEpisodes = listOf(
                SleepEpisodeRow(address, "sleep-1", start, start + 60_000, start),
            ),
            sleepStages = listOf(
                SleepStageRow(address, "sleep-1", start, start + 30_000, SleepCodec.LIGHT, start),
            ),
        )
        val sleep = assertIs<HealthRecord.Sleep>(
            HealthDataReshaper.toHealthRecords(data).single(),
        )
        assertTrue(sleep.stages.isEmpty())
    }

    @Test
    fun invalidValuesAreSkippedWithoutLosingDatabaseRows() {
        val data = WatchHealthData(
            stepRecords = listOf(
                StepRecordRow("AA", start, null, null, null, null, null, null, null),
                StepRecordRow("AA", start + 1000, 5, 5, 0, Double.NaN, 0.0, 1000, 5),
            ),
            heartRateSamples = listOf(HeartRateSampleRow("AA", start, 500, null, null, null)),
            spo2Samples = listOf(Spo2SampleRow("AA", start, 150, null)),
            sleepEpisodes = listOf(SleepEpisodeRow("AA", "bad", start + 2000, start, null)),
            waterIntakes = listOf(
                WaterIntakeRow("AA", "w", start, null, 1_000_000, -1.0, null, null),
            ),
            healthSnapshots = listOf(HealthSnapshotRow("AA", floors = -1.0, updatedAtMs = start)),
        )
        val records = HealthDataReshaper.toHealthRecords(data)
        assertEquals(1, records.size)
        assertIs<HealthRecord.Steps>(records.single())
    }
}
