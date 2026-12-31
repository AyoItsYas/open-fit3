package com.openfit3.band

import com.openfit3.health.HealthHeartRateSample
import com.openfit3.health.HealthSpo2Sample
import com.openfit3.health.HealthStressSample
import com.openfit3.health.WatchHealthSamples
import com.openfit3.protocol.codec.BatteryCodec
import com.openfit3.protocol.codec.HealthState
import com.openfit3.protocol.codec.SettingsCodec
import com.openfit3.protocol.codec.SleepCodec
import com.openfit3.protocol.codec.StepRecord
import com.openfit3.protocol.codec.WaterCodec
import com.openfit3.protocol.session.ProtocolLogEntry
import com.openfit3.protocol.session.ProtocolState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WatchPersistenceMapperTest {
    private val device = WatchDeviceSnapshot(
        address = "AA:BB:CC:DD:EE:FF",
        name = "Galaxy Fit3",
        paired = true,
        rssi = -52,
    )

    private fun fullState() = ProtocolState(
        sapReady = true,
        softwareVersion = "R390XXU1AZA3",
        healthCapabilityReady = true,
        battery = BatteryCodec.Reading(percent = 80, charging = false),
        settings = SettingsCodec.State(
            brightness = 7,
            autoBrightness = true,
            alwaysOnDisplay = false,
            rightWrist = true,
        ),
        status = "Health data received: steps",
        lastSyncMillis = 1_000L,
        lastRefreshMillis = 900L,
        health = HealthState(
            steps = 120,
            walkSteps = 100,
            runSteps = 20,
            distanceMeters = 100.0,
            activeCalories = 12.5,
            activeMinutes = 1,
            floors = 3.0,
            heartRate = 72,
            heartRateMin = 60,
            heartRateMax = 90,
            heartRateAt = 500L,
            stress = 30,
            stressMin = 20,
            stressMax = 40,
            stressAt = 500L,
            spo2 = 98,
            spo2At = 500L,
            sleepMinutes = 420,
            sleepScore = 82,
            sleepEndAt = 600L,
            sleepEpisodes = listOf(SleepCodec.Episode("sleep-1", 100L, 900L)),
            sleepStages = listOf(
                SleepCodec.Stage("sleep-1", 100L, 400L, SleepCodec.LIGHT),
                SleepCodec.Stage("sleep-1", 400L, 700L, SleepCodec.DEEP),
            ),
            sleepCombined = listOf(
                SleepCodec.Combined(
                    dataUuid = "sleep-1", start = 100L, end = 900L,
                    efficiency = 82.5, sleepScore = 82, sleepDurationMin = 420,
                    totalRemDurationMin = 95, factors = List(10) { it + 1 },
                ),
            ),
            sleepSnoring = listOf(SleepCodec.Snoring("snore-1", 200L, 300L, 55L)),
            sleepGoal = SleepCodec.SleepGoal("goal-1", 10L, 20L, 30L, 40L),
            waterIntakes = listOf(
                WaterCodec.Intake("water-1", 250L, 300L, 3_600, 250.0, 200.0),
            ),
            stepHistory = listOf(40, 80, 120),
            stepRecords = mapOf(
                60_000L to StepRecord(40, 30, 10, 40.0, 4.0, 60_000),
                120_000L to StepRecord(80, 70, 10, 60.0, 8.5, 60_000),
            ),
            stepSourceAddress = "AA:BB:CC:DD:EE:FF",
            stepsPartial = true,
            stepDay = 20,
            sessionReady = true,
            healthProtocolVersion = 301,
            lastDataTypes = setOf(7, 10, 112),
            lastTransportMillis = 800L,
            lastSuccessfulSyncMillis = 1_000L,
        ),
    )

    @Test
    fun mapsCompleteProtocolStateToWatchTables() {
        val mapper = WatchPersistenceMapper()
        val frames = listOf(
            ProtocolLogEntry(1L, "TX", 10, "health request data seq=1", "AA BB"),
            ProtocolLogEntry(2L, "RX", 10, "health reply", "CC DD"),
        )
        val batch = mapper.map(
            WatchStateSnapshot(
                device = device,
                protocolState = fullState(),
                nowMillis = 2_000L,
                zoneOffsetMillis = 3_600_000,
                healthSamples = fullSamples(),
                logs = frames,
            ),
        )
        assertEquals(device.address, batch.device?.address)
        assertEquals("R390XXU1AZA3", batch.device?.softwareVersion)
        assertEquals(7, batch.watchSettings?.brightness)
        assertEquals(true, batch.watchSettings?.autoBrightness)
        assertEquals(80, batch.batteryReading?.percent)
        assertEquals(false, batch.batteryReading?.charging)
        assertEquals("Health data received: steps", batch.protocolState?.status)
        assertEquals("IDLE", batch.protocolState?.setupStage)
        assertEquals(2, batch.protocolFrames.size)
        assertEquals("RX", batch.protocolFrames[1].direction)
        assertEquals(2, batch.stepRecords.size)
        assertEquals(1, batch.heartRateSamples.size)
        assertEquals(60, batch.heartRateSamples.single().minBpm)
        assertEquals(1, batch.stressSamples.size)
        assertEquals(1, batch.spo2Samples.size)
        assertEquals(1, batch.sleepEpisodes.size)
        assertEquals(2, batch.sleepStages.size)
        assertEquals(1, batch.sleepCombined.size)
        assertEquals(82, batch.sleepCombined.single().sleepScore)
        assertEquals(10, batch.sleepCombined.single().factors.getOrNull(9))
        assertEquals(1, batch.sleepSnoring.size)
        assertEquals(55L, batch.sleepSnoring.single().durationSec)
        assertEquals(1, batch.sleepGoal.size)
        assertEquals(40L, batch.sleepGoal.single().sleepTime)
        assertEquals(1, batch.waterIntakes.size)
        assertEquals("7,10,112", batch.healthSnapshot?.lastDataTypes)
        val history = assertNotNull(batch.stepHistory)
        assertEquals(20L, history.epochDay)
        assertEquals(listOf(40, 80, 120), history.steps)
    }

    @Test
    fun incrementalMappingOnlyEmitsChangedData() {
        val mapper = WatchPersistenceMapper()
        val firstState = fullState()
        val firstSamples = fullSamples()
        mapper.map(
            WatchStateSnapshot(
                device,
                firstState,
                nowMillis = 2_000L,
                zoneOffsetMillis = 0,
                healthSamples = firstSamples,
            ),
        )

        val secondState = firstState.copy(
            status = "Updated",
            health = firstState.health.copy(
                stepRecords = firstState.health.stepRecords + (
                    180_000L to StepRecord(20, 20, 0, 10.0, 1.0, 60_000)
                ),
            ),
        )
        val secondSamples = firstSamples.copy(
            heartRateSamples = firstSamples.heartRateSamples +
                HealthHeartRateSample(600L, 75, 65, 95),
        )
        val second = mapper.map(
            WatchStateSnapshot(
                device,
                secondState,
                nowMillis = 3_000L,
                zoneOffsetMillis = 0,
                healthSamples = secondSamples,
            ),
        )
        assertEquals(1, second.stepRecords.size)
        assertEquals(180_000L, second.stepRecords.single().recordedAtMs)
        assertEquals(1, second.heartRateSamples.size)
        assertEquals(600L, second.heartRateSamples.single().recordedAtMs)
        assertTrue(second.sleepEpisodes.isEmpty())
        assertTrue(second.sleepStages.isEmpty())
        assertTrue(second.waterIntakes.isEmpty())
        assertTrue(second.stressSamples.isEmpty())
        assertTrue(second.spo2Samples.isEmpty())
        assertNull(second.batteryReading)
        assertNull(second.watchSettings)
        val third = mapper.map(
            WatchStateSnapshot(
                device,
                secondState.copy(status = "Idle"),
                nowMillis = 4_000L,
                zoneOffsetMillis = 0,
                healthSamples = secondSamples,
            ),
        )
        assertTrue(third.stepRecords.isEmpty())
        assertTrue(third.heartRateSamples.isEmpty())
        assertEquals("Idle", third.protocolState?.status)
    }

    @Test
    fun protocolLogsArePersistedIncrementally() {
        val mapper = WatchPersistenceMapper()
        val state = fullState()
        val first = ProtocolLogEntry(1L, "TX", 10, "health request data seq=1", "AA BB")
        val second = ProtocolLogEntry(2L, "RX", 10, "health reply", "CC DD")
        val mappedFirst = mapper.map(
            WatchStateSnapshot(device, state, nowMillis = 10L, logs = listOf(first)),
        )
        assertEquals(1, mappedFirst.protocolFrames.size)
        val mappedSecond = mapper.map(
            WatchStateSnapshot(
                device,
                state.copy(status = "Next"),
                nowMillis = 20L,
                logs = listOf(first, second),
            ),
        )
        assertEquals(1, mappedSecond.protocolFrames.size)
        assertEquals("RX", mappedSecond.protocolFrames.single().direction)
        val mappedAgain = mapper.map(
            WatchStateSnapshot(
                device,
                state.copy(status = "Again"),
                nowMillis = 30L,
                logs = listOf(first, second),
            ),
        )
        assertTrue(mappedAgain.protocolFrames.isEmpty())
    }

    @Test
    fun healthChangedReflectsHealthDataOnly() {
        val mapper = WatchPersistenceMapper()
        val first = mapper.map(
            WatchStateSnapshot(device, fullState(), nowMillis = 2_000L, healthSamples = fullSamples()),
        )
        assertTrue(first.healthChanged)

        val unchanged = mapper.map(
            WatchStateSnapshot(
                device,
                fullState().copy(status = "Status only"),
                nowMillis = 3_000L,
                healthSamples = fullSamples(),
            ),
        )
        assertFalse(unchanged.healthChanged)

        val settingsOnly = mapper.map(
            WatchStateSnapshot(
                device,
                fullState().copy(
                    battery = BatteryCodec.Reading(90, false),
                    settings = SettingsCodec.State(brightness = 1),
                ),
                nowMillis = 4_000L,
                healthSamples = fullSamples(),
            ),
        )
        assertFalse(settingsOnly.healthChanged)

        val newSteps = mapper.map(
            WatchStateSnapshot(
                device,
                fullState().copy(
                    health = fullState().health.copy(
                        stepRecords = fullState().health.stepRecords +
                            (240_000L to StepRecord(10, 10, 0, 5.0, 0.5, 60_000)),
                    ),
                ),
                nowMillis = 5_000L,
                healthSamples = fullSamples(),
            ),
        )
        assertTrue(newSteps.healthChanged)
    }

    private fun fullSamples() = WatchHealthSamples(
        heartRateSamples = listOf(HealthHeartRateSample(500L, 72, 60, 90)),
        stressSamples = listOf(HealthStressSample(500L, 30, 20, 40)),
        spo2Samples = listOf(HealthSpo2Sample(500L, 98)),
    )

    @Test
    fun batteryAndSettingsOnlyEmitWhenChanged() {
        val mapper = WatchPersistenceMapper()
        val state = ProtocolState(
            sapReady = true,
            battery = BatteryCodec.Reading(50, true),
            settings = SettingsCodec.State(brightness = 5, vibrationIntensity = 1),
        )
        val first = mapper.map(WatchStateSnapshot(device, state, nowMillis = 10L))
        assertEquals(50, first.batteryReading?.percent)
        assertEquals(true, first.batteryReading?.charging)
        assertEquals(5, first.watchSettings?.brightness)
        assertEquals(1, first.watchSettings?.vibrationIntensity)
        val second = mapper.map(WatchStateSnapshot(device, state, nowMillis = 20L))
        assertNull(second.batteryReading)
        assertNull(second.watchSettings)
        val changed = state.copy(
            battery = BatteryCodec.Reading(49, true),
            settings = state.settings.copy(brightness = 6),
        )
        val third = mapper.map(WatchStateSnapshot(device, changed, nowMillis = 30L))
        assertEquals(49, third.batteryReading?.percent)
        assertEquals(6, third.watchSettings?.brightness)
        assertEquals(30L, third.batteryReading?.recordedAtMs)
    }
}
