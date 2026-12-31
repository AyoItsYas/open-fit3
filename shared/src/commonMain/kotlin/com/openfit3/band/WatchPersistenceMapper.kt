package com.openfit3.band

import com.openfit3.database.BatteryReadingRow
import com.openfit3.database.DeviceRow
import com.openfit3.database.HealthSnapshotRow
import com.openfit3.database.HeartRateSampleRow
import com.openfit3.database.ProtocolFrameRow
import com.openfit3.database.ProtocolStateRow
import com.openfit3.database.SleepCombinedRow
import com.openfit3.database.SleepEpisodeRow
import com.openfit3.database.SleepGoalRow
import com.openfit3.database.SleepSnoringRow
import com.openfit3.database.SleepStageRow
import com.openfit3.database.Spo2SampleRow
import com.openfit3.database.StepHistoryUpdate
import com.openfit3.database.StepRecordRow
import com.openfit3.database.StressSampleRow
import com.openfit3.database.WatchSettingsRow
import com.openfit3.database.WatchWriteBatch
import com.openfit3.database.WaterIntakeRow
import com.openfit3.health.WatchHealthSamples
import com.openfit3.protocol.codec.BatteryCodec
import com.openfit3.protocol.codec.SettingsCodec
import com.openfit3.protocol.core.localEpochDay
import com.openfit3.protocol.session.ProtocolLogEntry
import com.openfit3.protocol.session.ProtocolState

data class WatchDeviceSnapshot(
    val address: String,
    val name: String? = null,
    val paired: Boolean? = null,
    val rssi: Int? = null,
)

data class WatchStateSnapshot(
    val device: WatchDeviceSnapshot,
    val protocolState: ProtocolState,
    val nowMillis: Long,
    val zoneOffsetMillis: Int = 0,
    val healthSamples: WatchHealthSamples = WatchHealthSamples(),
    val logs: List<ProtocolLogEntry> = emptyList(),
)

private data class LogFingerprint(
    val timestamp: Long,
    val direction: String,
    val serviceId: Int?,
    val summary: String,
    val hex: String,
)

/**
 * Incrementally maps protocol state snapshots, protocol logs, and pipeline-collected health
 * samples to the watch-side database tables.
 *
 * The mapper is stateful so unchanged history rows are not rewritten on every status update.
 * Health data is cumulative in [ProtocolState], so a fresh mapper still writes the current
 * day's complete snapshot (idempotent upserts).
 */
class WatchPersistenceMapper {
    private var lastAddress: String? = null
    private var lastProtocolState: ProtocolState? = null
    private var lastBattery: BatteryCodec.Reading? = null
    private var lastHealthSamples: WatchHealthSamples? = null
    private var lastLogs: List<LogFingerprint> = emptyList()

    fun map(snapshot: WatchStateSnapshot): WatchWriteBatch {
        val state = snapshot.protocolState
        val health = state.health
        val now = snapshot.nowMillis
        val address = snapshot.device.address
        if (lastAddress != address) {
            lastAddress = address
            lastProtocolState = null
            lastBattery = null
            lastHealthSamples = null
        }
        val previous = lastProtocolState
        val previousHealth = previous?.health
        val previousSamples = lastHealthSamples
        val samples = snapshot.healthSamples

        val device = DeviceRow(
            address = address,
            name = snapshot.device.name,
            paired = snapshot.device.paired,
            rssi = snapshot.device.rssi,
            softwareVersion = state.softwareVersion,
            createdAtMs = now,
            updatedAtMs = now,
        )

        val settings = state.settings
        val watchSettings = if (settings != SettingsCodec.State() &&
            (previous == null || settings != previous.settings)
        ) {
            BandSettingsMapper.toRow(address, now, settings)
        } else null

        val battery = state.battery
        val batteryRow = if (battery != null && battery != lastBattery) {
            lastBattery = battery
            BatteryReadingRow(
                deviceAddress = address,
                recordedAtMs = now,
                percent = battery.percent,
                charging = battery.charging,
            )
        } else null

        val protocolState = ProtocolStateRow(
            deviceAddress = address,
            sapReady = state.sapReady,
            setupStage = state.setupStage.name,
            softwareVersion = state.softwareVersion,
            healthCapabilityReady = state.healthCapabilityReady,
            refreshing = state.refreshing,
            status = state.status,
            lastSyncMs = state.lastSyncMillis,
            lastRefreshMs = state.lastRefreshMillis,
            updatedAtMs = now,
            currentWatchFaceId = state.currentWatchFaceId,
            currentWatchFaceSampler = state.currentWatchFaceId?.let { state.currentWatchFaceSampler },
        )

        val snapshotRow = HealthSnapshotRow(
            deviceAddress = address,
            steps = health.steps,
            walkSteps = health.walkSteps,
            runSteps = health.runSteps,
            stepGoal = health.stepGoal,
            distanceMeters = health.distanceMeters,
            activeCalories = health.activeCalories,
            activeMinutes = health.activeMinutes,
            floors = health.floors,
            heartRate = health.heartRate,
            heartRateMin = health.heartRateMin,
            heartRateMax = health.heartRateMax,
            heartRateAt = health.heartRateAt,
            stress = health.stress,
            stressMin = health.stressMin,
            stressMax = health.stressMax,
            stressAt = health.stressAt,
            spo2 = health.spo2,
            spo2At = health.spo2At,
            sleepMinutes = health.sleepMinutes,
            sleepScore = health.sleepScore,
            sleepEndAt = health.sleepEndAt,
            sessionReady = health.sessionReady,
            stepSourceAddress = health.stepSourceAddress,
            stepsPartial = health.stepsPartial,
            stepDay = health.stepDay,
            healthProtocolVersion = health.healthProtocolVersion,
            lastDataTypes = health.lastDataTypes.takeIf { it.isNotEmpty() }
                ?.sorted()?.joinToString(","),
            lastTransportMs = health.lastTransportMillis,
            lastSyncMs = health.lastSyncMillis,
            lastSuccessfulSyncMs = health.lastSuccessfulSyncMillis,
            updatedAtMs = now,
        )

        val previousSteps = previousHealth?.stepRecords.orEmpty()
        val stepRecords = health.stepRecords.mapNotNull { (at, record) ->
            if (previousSteps[at] == record) return@mapNotNull null
            StepRecordRow(
                deviceAddress = address,
                recordedAtMs = at,
                count = record.count,
                walk = record.walk,
                run = record.run,
                distanceMeters = record.distanceMeters,
                calories = record.calories,
                durationMs = record.durationMillis,
                updatedAtMs = now,
            )
        }

        val historyDay = health.stepDay ?: localEpochDay(now, snapshot.zoneOffsetMillis)
        val stepHistory = if (health.stepHistory.isNotEmpty() &&
            (previousHealth == null || health.stepHistory != previousHealth.stepHistory ||
                health.stepDay != previousHealth.stepDay)
        ) {
            StepHistoryUpdate(
                deviceAddress = address,
                epochDay = historyDay,
                steps = health.stepHistory,
            )
        } else null

        val heartRateSamples = changed(
            previousSamples?.heartRateSamples,
            samples.heartRateSamples,
        ) { it.recordedAt }.map {
            HeartRateSampleRow(
                deviceAddress = address,
                recordedAtMs = it.recordedAt,
                bpm = it.bpm,
                minBpm = it.minBpm,
                maxBpm = it.maxBpm,
                updatedAtMs = now,
            )
        }

        val stressSamples = changed(previousSamples?.stressSamples, samples.stressSamples) {
            it.recordedAt
        }.map {
            StressSampleRow(
                deviceAddress = address,
                recordedAtMs = it.recordedAt,
                value = it.value,
                minValue = it.minValue,
                maxValue = it.maxValue,
                updatedAtMs = now,
            )
        }

        val spo2Samples = changed(previousSamples?.spo2Samples, samples.spo2Samples) {
            it.recordedAt
        }.map {
            Spo2SampleRow(
                deviceAddress = address,
                recordedAtMs = it.recordedAt,
                percent = it.percent,
                updatedAtMs = now,
            )
        }

        val sleepEpisodes = changed(previousHealth?.sleepEpisodes, health.sleepEpisodes) {
            it.id
        }.map {
            SleepEpisodeRow(
                deviceAddress = address,
                id = it.id,
                startMs = it.start,
                endMs = it.end,
                sleepScore = it.score,
                sleepEfficiency = it.efficiency,
                updatedAtMs = now,
            )
        }

        val sleepStages = changed(previousHealth?.sleepStages, health.sleepStages) {
            Triple(it.sleepId, it.start, it.end)
        }.map {
            SleepStageRow(
                deviceAddress = address,
                sleepId = it.sleepId,
                startMs = it.start,
                endMs = it.end,
                kind = it.kind,
                updatedAtMs = now,
            )
        }

        val sleepCombined = changed(previousHealth?.sleepCombined, health.sleepCombined) {
            it.dataUuid
        }.map {
            SleepCombinedRow(
                deviceAddress = address,
                dataUuid = it.dataUuid,
                startMs = it.start,
                endMs = it.end,
                quality = it.quality,
                efficiency = it.efficiency,
                hasSleepData = it.hasSleepData,
                originalBedTime = it.originalBedTime,
                originalWakeUpTime = it.originalWakeUpTime,
                originalEfficiency = it.originalEfficiency,
                sleepScore = it.sleepScore,
                sleepDurationMin = it.sleepDurationMin,
                sleepCycle = it.sleepCycle,
                movementAwakening = it.movementAwakening,
                physicalRecovery = it.physicalRecovery,
                mentalRecovery = it.mentalRecovery,
                factors = List(10) { index -> it.factors.getOrNull(index) },
                dataVersion = it.dataVersion,
                totalRemDurationMin = it.totalRemDurationMin,
                timeOffsetMs = it.timeOffsetMillis,
                updatedAtMs = now,
            )
        }

        val sleepSnoring = changed(previousHealth?.sleepSnoring, health.sleepSnoring) {
            Triple(it.dataUuid, it.start, it.end)
        }.map {
            SleepSnoringRow(
                deviceAddress = address,
                dataUuid = it.dataUuid,
                startMs = it.start,
                endMs = it.end,
                durationSec = it.durationSec,
                updatedAtMs = now,
            )
        }

        val sleepGoal = changed(
            previousHealth?.sleepGoal?.let(::listOf).orEmpty(),
            health.sleepGoal?.let(::listOf).orEmpty(),
        ) { it.dataUuid }.map {
            SleepGoalRow(
                deviceAddress = address,
                dataUuid = it.dataUuid,
                setTime = it.setTime,
                bedTime = it.bedTime,
                wakeUpTime = it.wakeUpTime,
                sleepTime = it.sleepTime,
                updatedAtMs = now,
            )
        }

        val waterIntakes = changed(previousHealth?.waterIntakes, health.waterIntakes) {
            it.id
        }.map {
            WaterIntakeRow(
                deviceAddress = address,
                id = it.id,
                startMs = it.start,
                updateAtMs = it.updateAt,
                timeOffsetSeconds = it.timeOffsetSeconds,
                amountMl = it.amountMl,
                unitAmountMl = it.unitAmountMl,
                updatedAtMs = now,
            )
        }

        val protocolFrames = newLogEntries(snapshot.logs).map {
            ProtocolFrameRow(
                deviceAddress = address,
                recordedAtMs = it.timestamp,
                direction = it.direction,
                serviceId = it.serviceId,
                summary = it.summary,
                hex = it.hex,
            )
        }

        val floorsChanged = if (previousHealth == null) {
            (health.floors ?: 0.0) > 0.0
        } else {
            health.floors != previousHealth.floors ||
                health.lastSyncMillis != previousHealth.lastSyncMillis ||
                health.lastSuccessfulSyncMillis != previousHealth.lastSuccessfulSyncMillis
        }
        val hasHealthMetrics = health.steps != null || health.distanceMeters != null ||
            health.activeCalories != null || health.activeMinutes != null ||
            health.heartRate != null || health.stress != null || health.spo2 != null ||
            health.sleepMinutes != null || health.sleepScore != null || health.floors != null
        val snapshotChanged = if (previousHealth == null) {
            hasHealthMetrics
        } else {
            health.steps != previousHealth.steps ||
                health.distanceMeters != previousHealth.distanceMeters ||
                health.activeCalories != previousHealth.activeCalories ||
                health.activeMinutes != previousHealth.activeMinutes ||
                health.heartRate != previousHealth.heartRate ||
                health.stress != previousHealth.stress ||
                health.spo2 != previousHealth.spo2 ||
                health.sleepMinutes != previousHealth.sleepMinutes ||
                health.sleepScore != previousHealth.sleepScore ||
                floorsChanged
        }
        val healthChanged = stepRecords.isNotEmpty() || stepHistory != null ||
            heartRateSamples.isNotEmpty() || stressSamples.isNotEmpty() ||
            spo2Samples.isNotEmpty() || sleepEpisodes.isNotEmpty() ||
            sleepStages.isNotEmpty() || sleepCombined.isNotEmpty() ||
            sleepSnoring.isNotEmpty() || sleepGoal.isNotEmpty() ||
            waterIntakes.isNotEmpty() || snapshotChanged

        lastProtocolState = state
        lastHealthSamples = samples

        return WatchWriteBatch(
            device = device,
            watchSettings = watchSettings,
            batteryReading = batteryRow,
            protocolState = protocolState,
            protocolFrames = protocolFrames,
            healthSnapshot = snapshotRow,
            stepRecords = stepRecords,
            stepHistory = stepHistory,
            heartRateSamples = heartRateSamples,
            stressSamples = stressSamples,
            spo2Samples = spo2Samples,
            sleepEpisodes = sleepEpisodes,
            sleepStages = sleepStages,
            sleepCombined = sleepCombined,
            sleepSnoring = sleepSnoring,
            sleepGoal = sleepGoal,
            waterIntakes = waterIntakes,
            healthChanged = healthChanged,
        )
    }

    private fun newLogEntries(logs: List<ProtocolLogEntry>): List<ProtocolLogEntry> {
        if (logs.isEmpty()) {
            lastLogs = emptyList()
            return emptyList()
        }
        val current = logs.map { entry ->
            LogFingerprint(
                timestamp = entry.timestamp,
                direction = entry.direction,
                serviceId = entry.serviceId,
                summary = entry.summary,
                hex = entry.hex,
            )
        }
        if (current == lastLogs) return emptyList()
        val maxOverlap = minOf(lastLogs.size, current.size)
        var overlap = 0
        for (k in maxOverlap downTo 1) {
            if (lastLogs.takeLast(k) == current.take(k)) {
                overlap = k
                break
            }
        }
        val newEntries = if (overlap > 0) logs.drop(overlap) else logs
        lastLogs = current
        return newEntries
    }

    private fun <T> changed(previous: List<T>?, current: List<T>, key: (T) -> Any): List<T> {
        val previousByKey = previous?.associateBy(key).orEmpty()
        return current.filter { previousByKey[key(it)] != it }
    }
}
