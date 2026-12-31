package com.openfit3.health

import com.openfit3.database.SleepEpisodeRow
import com.openfit3.database.SleepCombinedRow
import com.openfit3.database.SleepStageRow
import com.openfit3.database.WatchHealthData
import com.openfit3.health.metrics.SleepMetrics
import com.openfit3.protocol.codec.SleepCodec
import com.openfit3.ui.format.formatSleepStageName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SleepMetricsDetailTest {
    private val device = "AA:BB:CC:DD:EE:FF"
    private val start = 1_798_570_970_000L
    private val end = 1_798_593_802_000L

    @Test
    fun correlatesStagesWithEpisodeAndComputesDurations() {
        val data = WatchHealthData(
            sleepEpisodes = listOf(
                SleepEpisodeRow(device, "sleep-1", start, end, 100L, sleepScore = 84, sleepEfficiency = 78.0),
            ),
            sleepStages = listOf(
                SleepStageRow(device, "sleep-1", start, start + 1_800_000L, SleepCodec.AWAKE, 100L),
                SleepStageRow(device, "sleep-1", start + 1_800_000L, start + 7_200_000L, SleepCodec.DEEP, 100L),
                // Unrelated sleep id must be ignored.
                SleepStageRow(device, "other", start, start + 1_800_000L, SleepCodec.REM, 100L),
            ),
        )
        val detail = SleepMetrics.detail(data)
        assertTrue(detail.hasData)
        assertEquals(84, detail.lastScore)
        val episode = detail.episodes.single()
        assertEquals(380, episode.durationMinutes)
        assertEquals(84, episode.score)
        assertEquals(78.0, episode.efficiency)
        assertEquals(
            listOf(
                SleepStageDetail(SleepCodec.AWAKE, 30, start, start + 1_800_000L),
                SleepStageDetail(SleepCodec.DEEP, 90, start + 1_800_000L, start + 7_200_000L),
            ),
            episode.stages,
        )
        assertTrue(episode.hasStages)
    }

    @Test
    fun fallsBackToCombinedSummaryAndKeepsStageTimeFrames() {
        val data = WatchHealthData(
            sleepEpisodes = listOf(
                SleepEpisodeRow(device, "00353839-3137-3735-3734-383638393731", start, end, 1L),
            ),
            sleepStages = listOf(
                SleepStageRow(device, "00353839-3137-3735-3734-383638393731", start, start + 1_800_000L, SleepCodec.DEEP, 1L),
            ),
            sleepCombined = listOf(
                SleepCombinedRow(
                    deviceAddress = device,
                    dataUuid = "00353839-3137-3735-3734-383638393731",
                    startMs = start,
                    endMs = end,
                    quality = 5,
                    efficiency = 82.5,
                    hasSleepData = 1,
                    originalBedTime = null,
                    originalWakeUpTime = null,
                    originalEfficiency = null,
                    sleepScore = 84,
                    sleepDurationMin = 380,
                    sleepCycle = 4,
                    movementAwakening = 2.5,
                    physicalRecovery = 70.0,
                    mentalRecovery = 65.0,
                    factors = List(10) { null },
                    dataVersion = 1,
                    totalRemDurationMin = 95,
                    timeOffsetMs = 0L,
                    updatedAtMs = 2L,
                ),
            ),
        )
        val episode = SleepMetrics.detail(data).episodes.single()
        assertEquals(84, episode.score)
        assertEquals(82.5, episode.efficiency)
        assertEquals(start, episode.stages.single().start)
        assertEquals(start + 1_800_000L, episode.stages.single().end)
    }

    @Test
    fun stageRowsAreClippedToEpisodeBounds() {
        val data = WatchHealthData(
            sleepEpisodes = listOf(SleepEpisodeRow(device, "sleep-1", start, start + 3_600_000L, 1L)),
            sleepStages = listOf(
                SleepStageRow(device, "sleep-1", start - 3_600_000L, start + 1_800_000L, SleepCodec.LIGHT, 1L),
            ),
        )
        val stage = SleepMetrics.detail(data).episodes.single().stages.single()
        assertEquals(30, stage.minutes)
    }

    @Test
    fun emptyDataProducesEmptyDetail() {
        val detail = SleepMetrics.detail(WatchHealthData())
        assertFalse(detail.hasData)
        assertTrue(detail.episodes.isEmpty())
    }

    @Test
    fun stageNamesMatchSamsungKinds() {
        assertEquals("Awake", formatSleepStageName(SleepCodec.AWAKE))
        assertEquals("REM", formatSleepStageName(SleepCodec.REM))
        assertEquals("Light", formatSleepStageName(SleepCodec.LIGHT))
        assertEquals("Deep", formatSleepStageName(SleepCodec.DEEP))
    }
}
