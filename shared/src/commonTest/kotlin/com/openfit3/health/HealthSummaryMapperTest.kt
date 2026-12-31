package com.openfit3.health

import com.openfit3.database.HealthSnapshotRow
import com.openfit3.database.HeartRateSampleRow
import com.openfit3.database.SleepEpisodeRow
import com.openfit3.database.SleepStageRow
import com.openfit3.database.Spo2SampleRow
import com.openfit3.database.StepRecordRow
import com.openfit3.database.StressSampleRow
import com.openfit3.database.WatchHealthData
import com.openfit3.database.WaterIntakeRow
import com.openfit3.protocol.codec.SleepCodec
import com.openfit3.health.metrics.HealthMetrics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HealthSummaryMapperTest {
    private val device = "AA:BB:CC:DD:EE:FF"
    private val dayStart = 20_000L * 86_400_000L
    private val now = dayStart + 18 * 3_600_000L
    private val testTimeFormatter: (Int) -> String = { minutes ->
        val normalized = ((minutes % 1440) + 1440) % 1440
        val hour24 = normalized / 60
        val minute = normalized % 60
        val suffix = if (hour24 < 12) "am" else "pm"
        val hour12 = (hour24 % 12).let { if (it == 0) 12 else it }
        if (minute == 0) {
            "$hour12$suffix"
        } else {
            "$hour12:${minute.toString().padStart(2, '0')}$suffix"
        }
    }

    @Test
    fun mapsTodaySnapshotRecordsWaterAndSleep() {
        val data = WatchHealthData(
            healthSnapshots = listOf(
                HealthSnapshotRow(
                    deviceAddress = device,
                    steps = 2402,
                    stepGoal = 6000,
                    distanceMeters = 1800.0,
                    sleepMinutes = 525,
                    sleepScore = 86,
                    lastSyncMs = now,
                ),
            ),
            stepRecords = listOf(
                StepRecordRow(device, dayStart + 13 * 3_600_000L, 200, 200, 0, 150.0, 10.0, 60_000, now),
                StepRecordRow(device, dayStart + 14 * 3_600_000L, 300, 300, 0, 250.0, 15.0, 60_000, now),
                StepRecordRow(device, dayStart + 7 * 3_600_000L, 999, 999, 0, 900.0, 50.0, 60_000, now),
                StepRecordRow(device, dayStart - 3_600_000L, 999, 999, 0, 900.0, 50.0, 60_000, now),
            ),
            waterIntakes = listOf(
                WaterIntakeRow(device, "w1", dayStart + 8 * 3_600_000L, null, null, 500.0, 250.0, now),
                WaterIntakeRow(device, "w2", dayStart + 9 * 3_600_000L, null, null, 1000.0, 250.0, now),
                WaterIntakeRow(device, "old", dayStart - 86_400_000L, null, null, 750.0, 250.0, now),
            ),
            sleepEpisodes = listOf(
                SleepEpisodeRow(device, "sleep-1", dayStart - 3 * 3_600_000L, dayStart + 6 * 3_600_000L, now),
            ),
            sleepStages = listOf(
                SleepStageRow(device, "sleep-1", dayStart - 3 * 3_600_000L, dayStart - 2 * 3_600_000L, SleepCodec.AWAKE, now),
                SleepStageRow(device, "sleep-1", dayStart - 2 * 3_600_000L, dayStart + 6 * 3_600_000L, SleepCodec.DEEP, now),
            ),
        )

        val summary = HealthSummaryMapper.map(data, now, zoneOffsetMillis = 0, timeFormatter = testTimeFormatter)

        assertEquals(2402, summary.steps)
        assertEquals(6000, summary.stepGoal)
        assertEquals(1.8f, summary.distanceKm)
        assertEquals(1500, summary.waterMl)
        assertEquals(6, summary.waterGlasses)
        assertEquals(525, summary.sleepMinutes)
        assertEquals(86, summary.sleepScore)
        assertEquals(
            SleepSchedule(
                averageBedtimeMinutes = 21 * 60,
                averageWakeTimeMinutes = 6 * 60,
                nightCount = 1,
            ),
            summary.sleepSchedule,
        )
        assertTrue(summary.hasData)

        // Today's graph shows the last 6 hours (1pm-6pm at 6pm); older records are excluded.
        assertEquals(
            listOf("1pm", "2pm", "3pm", "4pm", "5pm", "6pm"),
            summary.activity.map { it.timeLabel },
        )
        val onePm = summary.activity.first { it.timeLabel == "1pm" }
        assertEquals(200, onePm.steps)
        assertEquals(0.15f, onePm.distanceKm)
        val twoPm = summary.activity.first { it.timeLabel == "2pm" }
        assertEquals(300, twoPm.steps)
        assertEquals(0.25f, twoPm.distanceKm)
        assertEquals(0, summary.activity.first { it.timeLabel == "6pm" }.steps)

        // Sleep starts at 9pm (21*60) and ends at 6am (30*60).
        assertEquals(21 * 60, summary.sleepTimelineStart)
        assertEquals(30 * 60, summary.sleepTimelineEnd)
        assertEquals(
            listOf(
                SleepStageSegment(0, 21 * 60, 22 * 60),
                SleepStageSegment(3, 22 * 60, 30 * 60),
            ),
            summary.sleepSegments,
        )
    }

    @Test
    fun derivesValuesFromDetailedRowsWhenSnapshotIsAbsent() {
        val data = WatchHealthData(
            stepRecords = listOf(
                StepRecordRow(device, dayStart + 12 * 3_600_000L, 1200, 1000, 200, 900.0, 50.0, 60_000, now),
            ),
            sleepEpisodes = listOf(
                SleepEpisodeRow(device, "sleep-2", dayStart - 3_600_000L, dayStart + 5 * 3_600_000L, now),
            ),
        )

        val summary = HealthSummaryMapper.map(data, now, zoneOffsetMillis = 0, timeFormatter = testTimeFormatter)

        assertEquals(1200, summary.steps)
        assertEquals(0.9f, summary.distanceKm)
        assertEquals(360, summary.sleepMinutes)
        assertNull(summary.sleepScore)
        assertEquals(0, summary.waterMl)
        assertTrue(summary.hasData)
    }

    @Test
    fun aggregatesDailyActivityForLastFiveDays() {
        val dayMs = 86_400_000L
        val data = WatchHealthData(
            stepRecords = listOf(
                StepRecordRow(device, dayStart + 18 * 3_600_000L, 1200, 1200, 0, 1200.0, 50.0, 60_000, now),
                StepRecordRow(device, dayStart - 1 * dayMs + 18 * 3_600_000L, 300, 300, 0, 300.0, 15.0, 60_000, now),
                StepRecordRow(device, dayStart - 4 * dayMs + 18 * 3_600_000L, 600, 600, 0, 600.0, 25.0, 60_000, now),
                StepRecordRow(device, dayStart - 5 * dayMs + 18 * 3_600_000L, 999, 999, 0, 999.0, 40.0, 60_000, now),
            ),
        )

        val summary = HealthSummaryMapper.map(data, now, zoneOffsetMillis = 0, timeFormatter = testTimeFormatter)

        assertEquals(
            listOf("Sep 30", "Oct 1", "Oct 2", "Oct 3", "Today"),
            summary.dailyActivity.map { it.label },
        )
        assertEquals(
            listOf(600, 0, 0, 300, 1200),
            summary.dailyActivity.map { it.steps },
        )
        assertEquals(
            listOf(0.6f, 0f, 0f, 0.3f, 1.2f),
            summary.dailyActivity.map { it.distanceKm },
        )
    }

    @Test
    fun aggregatesWeeklyActivityAndKeepsOlderThanFourWeeks() {
        val dayMs = 86_400_000L
        val data = WatchHealthData(
            stepRecords = listOf(
                StepRecordRow(device, dayStart + 18 * 3_600_000L, 1200, 1200, 0, 1200.0, 50.0, 60_000, now),
                StepRecordRow(device, dayStart - 7 * dayMs + 18 * 3_600_000L, 700, 700, 0, 700.0, 30.0, 60_000, now),
                StepRecordRow(device, dayStart - 14 * dayMs + 18 * 3_600_000L, 1400, 1400, 0, 1400.0, 60.0, 60_000, now),
                StepRecordRow(device, dayStart - 35 * dayMs + 18 * 3_600_000L, 3500, 3500, 0, 3500.0, 150.0, 60_000, now),
            ),
        )

        val summary = HealthSummaryMapper.map(data, now, zoneOffsetMillis = 0, timeFormatter = testTimeFormatter)

        assertEquals(
            listOf("Aug 26", "Sep 2", "Sep 9", "Sep 16", "Sep 23", "Sep 30"),
            summary.weeklyActivity.map { it.label },
        )
        assertEquals(
            listOf(3500, 0, 0, 1400, 700, 1200),
            summary.weeklyActivity.map { it.steps },
        )
        assertEquals(
            listOf(3.5f, 0f, 0f, 1.4f, 0.7f, 1.2f),
            summary.weeklyActivity.map { it.distanceKm },
        )
    }

    @Test
    fun aggregatesMonthlyActivityAndKeepsOlderThanFourMonths() {
        val dayMs = 86_400_000L
        val data = WatchHealthData(
            stepRecords = listOf(
                StepRecordRow(device, dayStart + 18 * 3_600_000L, 1200, 1200, 0, 1200.0, 50.0, 60_000, now),
                StepRecordRow(device, dayStart - 7 * dayMs + 18 * 3_600_000L, 700, 700, 0, 700.0, 30.0, 60_000, now),
                StepRecordRow(device, dayStart - 35 * dayMs + 18 * 3_600_000L, 3500, 3500, 0, 3500.0, 150.0, 60_000, now),
                StepRecordRow(device, dayStart - 120 * dayMs + 18 * 3_600_000L, 4000, 4000, 0, 4000.0, 170.0, 60_000, now),
            ),
        )

        val summary = HealthSummaryMapper.map(data, now, zoneOffsetMillis = 0, timeFormatter = testTimeFormatter)

        assertEquals(
            listOf("Jun '24", "Jul '24", "Aug '24", "Sep '24", "Oct '24"),
            summary.monthlyActivity.map { it.label },
        )
        assertEquals(
            listOf(4000, 0, 3500, 700, 1200),
            summary.monthlyActivity.map { it.steps },
        )
        assertEquals(
            listOf(4.0f, 0f, 3.5f, 0.7f, 1.2f),
            summary.monthlyActivity.map { it.distanceKm },
        )
    }

    @Test
    fun aggregatesSleepDurationDailyWeeklyAndMonthly() {
        val dayMs = 86_400_000L
        fun episodeRow(
            id: String,
            daysAgo: Long,
            endHour: Long,
            durationMinutes: Long,
        ): SleepEpisodeRow {
            val end = dayStart - daysAgo * dayMs + endHour * 3_600_000L
            return SleepEpisodeRow(
                deviceAddress = device,
                id = id,
                startMs = end - durationMinutes * 60_000L,
                endMs = end,
                updatedAtMs = now,
            )
        }
        val data = WatchHealthData(
            sleepEpisodes = listOf(
                episodeRow("today", 0, 6, 480),
                episodeRow("yesterday", 1, 6, 360),
                episodeRow("four-days-ago", 4, 6, 420),
                episodeRow("a-week-ago", 7, 6, 300),
                episodeRow("five-weeks-ago", 35, 6, 540),
                episodeRow("four-months-ago", 120, 6, 600),
            ),
        )

        val summary = HealthSummaryMapper.map(data, now, zoneOffsetMillis = 0, timeFormatter = testTimeFormatter)

        assertEquals(
            listOf("Sep 30", "Oct 1", "Oct 2", "Oct 3", "Today"),
            summary.dailySleep.map { it.label },
        )
        assertEquals(
            listOf(420, 0, 0, 360, 480),
            summary.dailySleep.map { it.minutes },
        )
        assertEquals(
            listOf(
                "Jun 3", "Jun 10", "Jun 17", "Jun 24", "Jul 1", "Jul 8",
                "Jul 15", "Jul 22", "Jul 29", "Aug 5", "Aug 12", "Aug 19",
                "Aug 26", "Sep 2", "Sep 9", "Sep 16", "Sep 23", "Sep 30",
            ),
            summary.weeklySleep.map { it.label },
        )
        assertEquals(
            listOf(
                600, 0, 0, 0, 0, 0,
                0, 0, 0, 0, 0, 0,
                540, 0, 0, 0, 300, 1260,
            ),
            summary.weeklySleep.map { it.minutes },
        )
        assertEquals(
            listOf("Jun '24", "Jul '24", "Aug '24", "Sep '24", "Oct '24"),
            summary.monthlySleep.map { it.label },
        )
        assertEquals(
            listOf(600, 0, 540, 720, 840),
            summary.monthlySleep.map { it.minutes },
        )
    }

    @Test
    fun averagesSleepScheduleAcrossMidnightForRecentNights() {
        val dayMs = 86_400_000L
        val hourMs = 3_600_000L
        fun episodeRow(
            id: String,
            startMs: Long,
            endMs: Long,
        ) = SleepEpisodeRow(
            deviceAddress = device,
            id = id,
            startMs = startMs,
            endMs = endMs,
            updatedAtMs = now,
        )
        val data = WatchHealthData(
            sleepEpisodes = listOf(
                // 23:00 -> 07:00
                episodeRow(
                    "night-1",
                    startMs = dayStart - dayMs + 23 * hourMs,
                    endMs = dayStart + 7 * hourMs,
                ),
                // 00:30 -> 06:30 (bedtime after midnight)
                episodeRow(
                    "night-2",
                    startMs = dayStart + 30 * 60_000L,
                    endMs = dayStart + 6 * hourMs + 30 * 60_000L,
                ),
                // 22:00 -> 06:00 next day
                episodeRow(
                    "night-3",
                    startMs = dayStart - 2 * dayMs + 22 * hourMs,
                    endMs = dayStart - dayMs + 6 * hourMs,
                ),
                // Too old, must be excluded.
                episodeRow(
                    "old",
                    startMs = dayStart - 8 * dayMs + 20 * hourMs,
                    endMs = dayStart - 7 * dayMs + 4 * hourMs,
                ),
            ),
        )

        val summary = HealthSummaryMapper.map(data, now, zoneOffsetMillis = 0, timeFormatter = testTimeFormatter)

        val schedule = summary.sleepSchedule
        assertTrue(schedule != null)
        assertEquals(3, schedule.nightCount)
        // Bedtimes 23:00 (1380), 24:30 (1470), 22:00 (1320) average to 23:10 (1390).
        assertEquals(23 * 60 + 10, schedule.averageBedtimeMinutes)
        // Wake times 07:00, 06:30, 06:00 average to 06:30.
        assertEquals(6 * 60 + 30, schedule.averageWakeTimeMinutes)
    }

    @Test
    fun mapsTodayHeartRateSamplesToMinMaxAndAverage() {
        val data = WatchHealthData(
            healthSnapshots = listOf(HealthSnapshotRow(deviceAddress = device, lastSyncMs = now)),
            heartRateSamples = listOf(
                HeartRateSampleRow(device, dayStart + 8 * 3_600_000L, 60, 50, 70, now),
                HeartRateSampleRow(device, dayStart + 12 * 3_600_000L, 100, 80, 110, now),
                // Previous day must be excluded.
                HeartRateSampleRow(device, dayStart - 3_600_000L, 40, 30, 45, now),
                // Another device must be excluded.
                HeartRateSampleRow("other", dayStart + 10 * 3_600_000L, 200, 200, 200, now),
            ),
        )

        val summary = HealthSummaryMapper.map(data, now, zoneOffsetMillis = 0, timeFormatter = testTimeFormatter)

        assertEquals(HeartRateSummary(averageBpm = 80, minBpm = 50, maxBpm = 110), summary.heartRate)
        assertTrue(summary.hasData)
    }

    @Test
    fun aggregatesHeartRateChartsByHourDayWeekAndMonth() {
        val data = WatchHealthData(
            healthSnapshots = listOf(HealthSnapshotRow(deviceAddress = device, lastSyncMs = now)),
            heartRateSamples = listOf(
                HeartRateSampleRow(device, dayStart + 13 * 3_600_000L + 30 * 60_000L, 60, 55, 65, now),
                HeartRateSampleRow(device, dayStart + 13 * 3_600_000L + 45 * 60_000L, 80, 75, 85, now),
                HeartRateSampleRow(device, dayStart + 15 * 3_600_000L + 15 * 60_000L, 100, 95, 105, now),
                HeartRateSampleRow(device, dayStart - 2 * 3_600_000L, 50, 48, 52, now),
                HeartRateSampleRow("other", dayStart + 14 * 3_600_000L, 200, 200, 200, now),
            ),
        )

        val summary = HealthSummaryMapper.map(
            data,
            now,
            zoneOffsetMillis = 0,
            timeFormatter = testTimeFormatter,
        )

        assertEquals(
            listOf(
                HeartRatePoint("1pm", 70),
                HeartRatePoint("3pm", 100),
            ),
            summary.hourlyHeartRate,
        )
        assertEquals(
            listOf(
                HeartRatePoint("Oct 3", 50),
                HeartRatePoint("Today", 80),
            ),
            summary.dailyHeartRate,
        )
        assertEquals(listOf(HeartRatePoint("Sep 30", 73)), summary.weeklyHeartRate)
        assertEquals(listOf(HeartRatePoint("Oct '24", 73)), summary.monthlyHeartRate)
    }

    @Test
    fun accumulatesHeartRateByTimeOfDayOverLastSevenDays() {
        val data = WatchHealthData(
            healthSnapshots = listOf(HealthSnapshotRow(deviceAddress = device, lastSyncMs = now)),
            heartRateSamples = listOf(
                HeartRateSampleRow(device, dayStart + 15 * 3_600_000L + 15 * 60_000L, 100, 95, 105, now),
                HeartRateSampleRow(
                    device,
                    dayStart - 9 * 3_600_000L + 30 * 60_000L,
                    80,
                    75,
                    85,
                    now,
                ),
                HeartRateSampleRow(device, dayStart - 6 * 86_400_000L + 15 * 3_600_000L, 60, 55, 65, now),
                // Seven days ago is outside the 7-day window (today + previous 6 days).
                HeartRateSampleRow(device, dayStart - 7 * 86_400_000L + 15 * 3_600_000L, 200, 200, 200, now),
                HeartRateSampleRow("other", dayStart + 14 * 3_600_000L, 190, 190, 190, now),
            ),
        )

        val summary = HealthSummaryMapper.map(
            data,
            now,
            zoneOffsetMillis = 0,
            timeFormatter = testTimeFormatter,
        )

        assertEquals(24, summary.weeklyHeartRateByHour.size)
        val peak = summary.weeklyHeartRateByHour.maxByOrNull { it.averageBpm ?: Int.MIN_VALUE }
        assertNotNull(peak)
        assertEquals(15, peak.hour)
        assertEquals(80, peak.averageBpm)
        assertEquals(55, peak.minBpm)
        assertEquals(105, peak.maxBpm)
        assertEquals(3, peak.sampleCount)
        assertTrue(summary.weeklyHeartRateByHour.filter { it.hour != 15 }.all { it.averageBpm == null })
    }

    @Test
    fun accumulatesStressByTimeOfDayOverLastSevenDays() {
        val data = WatchHealthData(
            healthSnapshots = listOf(HealthSnapshotRow(deviceAddress = device, lastSyncMs = now)),
            stressSamples = listOf(
                StressSampleRow(device, dayStart + 15 * 3_600_000L + 15 * 60_000L, 60, 40, 80, now),
                StressSampleRow(
                    device,
                    dayStart - 9 * 3_600_000L + 30 * 60_000L,
                    30,
                    20,
                    50,
                    now,
                ),
                StressSampleRow(
                    device,
                    dayStart - 6 * 86_400_000L + 15 * 3_600_000L,
                    20,
                    10,
                    40,
                    now,
                ),
                // Seven days ago is outside the 7-day window.
                StressSampleRow(
                    device,
                    dayStart - 7 * 86_400_000L + 15 * 3_600_000L,
                    99,
                    99,
                    99,
                    now,
                ),
                StressSampleRow("other", dayStart + 14 * 3_600_000L, 95, 95, 95, now),
            ),
        )

        val summary = HealthSummaryMapper.map(
            data,
            now,
            zoneOffsetMillis = 0,
            timeFormatter = testTimeFormatter,
        )

        assertEquals(24, summary.weeklyStressByHour.size)
        val peak = summary.weeklyStressByHour.maxByOrNull { it.max ?: Int.MIN_VALUE }
        assertNotNull(peak)
        assertEquals(15, peak.hour)
        assertEquals(37, peak.average)
        assertEquals(10, peak.min)
        assertEquals(80, peak.max)
        assertEquals(3, peak.sampleCount)
        assertTrue(summary.weeklyStressByHour.filter { it.hour != 15 }.all { it.average == null })
    }

    @Test
    fun aggregatesStepsAndDistanceByWeekdayOverLastFourWeeks() {
        val data = WatchHealthData(
            healthSnapshots = listOf(HealthSnapshotRow(deviceAddress = device, lastSyncMs = now)),
            stepRecords = listOf(
                // Today is Friday (dayStart is epoch day 20000, 2024-10-04).
                StepRecordRow(
                    device,
                    dayStart + 10 * 3_600_000L,
                    1_000,
                    1_000,
                    0,
                    1_000.0,
                    40.0,
                    60_000,
                    now,
                ),
                // Yesterday is Thursday.
                StepRecordRow(
                    device,
                    dayStart - 14 * 3_600_000L,
                    500,
                    500,
                    0,
                    500.0,
                    20.0,
                    60_000,
                    now,
                ),
                // Last Friday (7 days ago, inside the 28-day window).
                StepRecordRow(
                    device,
                    dayStart - 7 * 86_400_000L + 10 * 3_600_000L,
                    2_000,
                    2_000,
                    0,
                    3_000.0,
                    80.0,
                    60_000,
                    now,
                ),
                // 28 days ago is outside the 28-day window (today + previous 27 days).
                StepRecordRow(
                    device,
                    dayStart - 28 * 86_400_000L + 10 * 3_600_000L,
                    9_999,
                    9_999,
                    0,
                    9_000.0,
                    300.0,
                    60_000,
                    now,
                ),
                StepRecordRow(
                    "other",
                    dayStart + 12 * 3_600_000L,
                    8_888,
                    8_888,
                    0,
                    8_000.0,
                    200.0,
                    60_000,
                    now,
                ),
            ),
        )

        val summary = HealthSummaryMapper.map(
            data,
            now,
            zoneOffsetMillis = 0,
            timeFormatter = testTimeFormatter,
        )

        assertEquals(7, summary.weekdayActivity.size)
        val friday = assertNotNull(summary.weekdayActivity.firstOrNull { it.dayIndex == 4 })
        assertEquals("Fri", friday.label)
        assertEquals(1_500, friday.averageSteps)
        assertEquals(1_000, friday.minSteps)
        assertEquals(2_000, friday.maxSteps)
        assertEquals(2.0f, friday.averageDistanceKm ?: 0f, 1e-3f)
        assertEquals(1.0f, friday.minDistanceKm ?: 0f, 1e-3f)
        assertEquals(3.0f, friday.maxDistanceKm ?: 0f, 1e-3f)
        assertEquals(2, friday.sampleCount)

        val thursday = assertNotNull(summary.weekdayActivity.firstOrNull { it.dayIndex == 3 })
        assertEquals(500, thursday.averageSteps)
        assertEquals(1, thursday.sampleCount)
        assertTrue(
            summary.weekdayActivity
                .filter { it.dayIndex != 3 && it.dayIndex != 4 }
                .all { it.averageSteps == null },
        )
    }

    @Test
    fun mapsLatestTodaySpo2Sample() {
        val data = WatchHealthData(
            spo2Samples = listOf(
                Spo2SampleRow(device, dayStart + 8 * 3_600_000L, 96, now),
                Spo2SampleRow(device, dayStart + 12 * 3_600_000L, 99, now),
                Spo2SampleRow(device, dayStart - 3_600_000L, 88, now),
            ),
        )

        val summary = HealthSummaryMapper.map(data, now, zoneOffsetMillis = 0, timeFormatter = testTimeFormatter)

        assertEquals(99, summary.bloodOxygenPercent)
        assertTrue(summary.hasData)
    }

    @Test
    fun fallsBackToTodaySnapshotForHeartRateAndSpo2() {
        val data = WatchHealthData(
            healthSnapshots = listOf(
                HealthSnapshotRow(
                    deviceAddress = device,
                    heartRate = 72,
                    heartRateMin = 55,
                    heartRateMax = 120,
                    heartRateAt = dayStart + 9 * 3_600_000L,
                    spo2 = 98,
                    spo2At = dayStart + 9 * 3_600_000L,
                    lastSyncMs = now,
                ),
            ),
        )

        val summary = HealthSummaryMapper.map(data, now, zoneOffsetMillis = 0, timeFormatter = testTimeFormatter)

        assertEquals(HeartRateSummary(averageBpm = 72, minBpm = 55, maxBpm = 120), summary.heartRate)
        assertEquals(98, summary.bloodOxygenPercent)
    }

    @Test
    fun summarizesStressSamplesForTodayOnly() {
        val data = WatchHealthData(
            healthSnapshots = listOf(HealthSnapshotRow(deviceAddress = device)),
            stressSamples = listOf(
                StressSampleRow(device, dayStart + 8 * 3_600_000L, 20, 18, 25, now),
                StressSampleRow(device, dayStart + 12 * 3_600_000L, 60, 55, 72, now),
                StressSampleRow(device, dayStart + 18 * 3_600_000L, 40, 38, 44, now),
                StressSampleRow(device, dayStart - 3_600_000L, 99, 99, 99, now),
                StressSampleRow("other", dayStart + 9 * 3_600_000L, 99, 99, 99, now),
            ),
        )

        val summary = HealthSummaryMapper.map(data, now, zoneOffsetMillis = 0, timeFormatter = testTimeFormatter)

        val stress = assertNotNull(summary.stress)
        assertEquals(40, stress.latest)
        assertEquals(40, stress.average)
        assertEquals(18, stress.min)
        assertEquals(72, stress.max)
        assertEquals(listOf(8 * 60, 12 * 60, 18 * 60), stress.readings.map { it.timeMinutes })
        assertTrue(summary.hasData)
    }

    @Test
    fun sumsCaloriesFromTodayStepRecordsWhenSnapshotIsAbsent() {
        val data = WatchHealthData(
            healthSnapshots = listOf(HealthSnapshotRow(deviceAddress = device)),
            stepRecords = listOf(
                StepRecordRow(device, dayStart + 9 * 3_600_000L, 100, 100, 0, 100.0, 100.4, 60_000, now),
                StepRecordRow(device, dayStart + 10 * 3_600_000L, 150, 150, 0, 120.0, 50.2, 60_000, now),
                StepRecordRow(device, dayStart - 3_600_000L, 999, 999, 0, 900.0, 999.0, 60_000, now),
                StepRecordRow("other", dayStart + 11 * 3_600_000L, 200, 200, 0, 150.0, 77.0, 60_000, now),
            ),
        )

        val summary = HealthSummaryMapper.map(
            data,
            now,
            zoneOffsetMillis = 0,
            timeFormatter = testTimeFormatter,
        )

        assertEquals(151, summary.caloriesKcal)
    }

    @Test
    fun ignoresStaleSnapshotVitalsFromPreviousDay() {
        val data = WatchHealthData(
            healthSnapshots = listOf(
                HealthSnapshotRow(
                    deviceAddress = device,
                    heartRate = 72,
                    heartRateMin = 55,
                    heartRateMax = 120,
                    heartRateAt = dayStart - 3_600_000L,
                    spo2 = 98,
                    spo2At = dayStart - 3_600_000L,
                    lastSyncMs = now,
                ),
            ),
        )

        val summary = HealthSummaryMapper.map(data, now, zoneOffsetMillis = 0, timeFormatter = testTimeFormatter)

        assertNull(summary.heartRate)
        assertNull(summary.bloodOxygenPercent)
    }

    @Test
    fun emptyDatabaseProducesEmptySummary() {
        val summary = HealthSummaryMapper.map(
            WatchHealthData(),
            now,
            zoneOffsetMillis = 0,
            timeFormatter = testTimeFormatter,
        )

        assertFalse(summary.hasData)
        assertEquals(0, summary.steps)
        assertEquals(HealthMetrics.DEFAULT_STEP_GOAL, summary.stepGoal)
        assertNull(summary.sleepMinutes)
        assertNull(summary.sleepSchedule)
        assertTrue(summary.sleepSegments.isEmpty())
        assertEquals(6, summary.activity.size)
        assertTrue(summary.activity.all { it.steps == 0 && it.distanceKm == 0f })
    }
}
