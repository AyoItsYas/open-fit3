package com.openfit3.database

/** Persistence rows for the watch/protocol tables. Kept platform-neutral for testability. */

data class DeviceRow(
    val address: String,
    val name: String?,
    val paired: Boolean?,
    val rssi: Int?,
    val softwareVersion: String?,
    val createdAtMs: Long?,
    val updatedAtMs: Long?,
)

data class WatchSettingsRow(
    val deviceAddress: String,
    val brightness: Int? = null,
    val autoBrightness: Boolean? = null,
    val alwaysOnDisplay: Boolean? = null,
    val raiseToWake: Boolean? = null,
    val touchToWake: Boolean? = null,
    val autoMediaControl: Boolean? = null,
    val timeoutSeconds: Int? = null,
    val doublePressAction: Int? = null,
    val statusIndicator: Int? = null,
    val vibrationIntensity: Int? = null,
    val sleepMode: Boolean? = null,
    val syncSleepMode: Boolean? = null,
    val theatreMode: Boolean? = null,
    val rightWrist: Boolean? = null,
    val buttonOnRight: Boolean? = null,
    val updatedAtMs: Long? = null,
)

data class BatteryReadingRow(
    val deviceAddress: String,
    val recordedAtMs: Long,
    val percent: Int?,
    val charging: Boolean?,
)

data class ProtocolStateRow(
    val deviceAddress: String,
    val sapReady: Boolean?,
    val setupStage: String?,
    val softwareVersion: String?,
    val healthCapabilityReady: Boolean?,
    val refreshing: Boolean?,
    val status: String?,
    val lastSyncMs: Long?,
    val lastRefreshMs: Long?,
    val updatedAtMs: Long?,
    val currentWatchFaceId: Int? = null,
    val currentWatchFaceSampler: Int? = null,
)

data class ProtocolFrameRow(
    val deviceAddress: String?,
    val recordedAtMs: Long,
    val direction: String,
    val serviceId: Int?,
    val summary: String?,
    val hex: String,
)

data class HealthSnapshotRow(
    val deviceAddress: String,
    val steps: Int? = null,
    val walkSteps: Int? = null,
    val runSteps: Int? = null,
    val stepGoal: Int? = null,
    val distanceMeters: Double? = null,
    val activeCalories: Double? = null,
    val activeMinutes: Int? = null,
    val floors: Double? = null,
    val heartRate: Int? = null,
    val heartRateMin: Int? = null,
    val heartRateMax: Int? = null,
    val heartRateAt: Long? = null,
    val stress: Int? = null,
    val stressMin: Int? = null,
    val stressMax: Int? = null,
    val stressAt: Long? = null,
    val spo2: Int? = null,
    val spo2At: Long? = null,
    val sleepMinutes: Int? = null,
    val sleepScore: Int? = null,
    val sleepEndAt: Long? = null,
    val sessionReady: Boolean? = null,
    val stepSourceAddress: String? = null,
    val stepsPartial: Boolean? = null,
    val stepDay: Long? = null,
    val healthProtocolVersion: Int? = null,
    val lastDataTypes: String? = null,
    val lastTransportMs: Long? = null,
    val lastSyncMs: Long? = null,
    val lastSuccessfulSyncMs: Long? = null,
    val updatedAtMs: Long? = null,
)

data class StepRecordRow(
    val deviceAddress: String,
    val recordedAtMs: Long,
    val count: Int?,
    val walk: Int?,
    val run: Int?,
    val distanceMeters: Double?,
    val calories: Double?,
    val durationMs: Int?,
    val updatedAtMs: Long?,
)

data class HeartRateSampleRow(
    val deviceAddress: String,
    val recordedAtMs: Long,
    val bpm: Int?,
    val minBpm: Int?,
    val maxBpm: Int?,
    val updatedAtMs: Long?,
)

data class StressSampleRow(
    val deviceAddress: String,
    val recordedAtMs: Long,
    val value: Int?,
    val minValue: Int?,
    val maxValue: Int?,
    val updatedAtMs: Long?,
)

data class Spo2SampleRow(
    val deviceAddress: String,
    val recordedAtMs: Long,
    val percent: Int?,
    val updatedAtMs: Long?,
)

data class SleepEpisodeRow(
    val deviceAddress: String,
    val id: String,
    val startMs: Long?,
    val endMs: Long?,
    val updatedAtMs: Long?,
    val sleepScore: Int? = null,
    val sleepEfficiency: Double? = null,
)

data class SleepStageRow(
    val deviceAddress: String,
    val sleepId: String,
    val startMs: Long,
    val endMs: Long,
    val kind: Int?,
    val updatedAtMs: Long?,
)

data class SleepCombinedRow(
    val deviceAddress: String,
    val dataUuid: String,
    val startMs: Long?,
    val endMs: Long?,
    val quality: Int?,
    val efficiency: Double?,
    val hasSleepData: Int?,
    val originalBedTime: Long?,
    val originalWakeUpTime: Long?,
    val originalEfficiency: Double?,
    val sleepScore: Int?,
    val sleepDurationMin: Int?,
    val sleepCycle: Int?,
    val movementAwakening: Double?,
    val physicalRecovery: Double?,
    val mentalRecovery: Double?,
    val factors: List<Int?>,
    val dataVersion: Int?,
    val totalRemDurationMin: Int?,
    val timeOffsetMs: Long?,
    val updatedAtMs: Long?,
)

data class SleepSnoringRow(
    val deviceAddress: String,
    val dataUuid: String,
    val startMs: Long,
    val endMs: Long,
    val durationSec: Long?,
    val updatedAtMs: Long?,
)

data class SleepGoalRow(
    val deviceAddress: String,
    val dataUuid: String,
    val setTime: Long?,
    val bedTime: Long?,
    val wakeUpTime: Long?,
    val sleepTime: Long?,
    val updatedAtMs: Long?,
)

data class WaterIntakeRow(
    val deviceAddress: String,
    val id: String,
    val startMs: Long?,
    val updateAtMs: Long?,
    val timeOffsetSeconds: Int?,
    val amountMl: Double?,
    val unitAmountMl: Double?,
    val updatedAtMs: Long?,
)

data class StepHistoryUpdate(
    val deviceAddress: String,
    val epochDay: Long,
    val steps: List<Int>,
)

data class WatchWriteBatch(
    val device: DeviceRow? = null,
    val watchSettings: WatchSettingsRow? = null,
    val batteryReading: BatteryReadingRow? = null,
    val protocolState: ProtocolStateRow? = null,
    val protocolFrames: List<ProtocolFrameRow> = emptyList(),
    val healthSnapshot: HealthSnapshotRow? = null,
    val stepRecords: List<StepRecordRow> = emptyList(),
    val stepHistory: StepHistoryUpdate? = null,
    val heartRateSamples: List<HeartRateSampleRow> = emptyList(),
    val stressSamples: List<StressSampleRow> = emptyList(),
    val spo2Samples: List<Spo2SampleRow> = emptyList(),
    val sleepEpisodes: List<SleepEpisodeRow> = emptyList(),
    val sleepStages: List<SleepStageRow> = emptyList(),
    val sleepCombined: List<SleepCombinedRow> = emptyList(),
    val sleepSnoring: List<SleepSnoringRow> = emptyList(),
    val sleepGoal: List<SleepGoalRow> = emptyList(),
    val waterIntakes: List<WaterIntakeRow> = emptyList(),
    val healthChanged: Boolean = false,
) {
    val isEmpty: Boolean
        get() = device == null && watchSettings == null && batteryReading == null &&
            protocolState == null && protocolFrames.isEmpty() && healthSnapshot == null &&
            stepRecords.isEmpty() && stepHistory == null && heartRateSamples.isEmpty() &&
            stressSamples.isEmpty() && spo2Samples.isEmpty() && sleepEpisodes.isEmpty() &&
            sleepStages.isEmpty() && sleepCombined.isEmpty() && sleepSnoring.isEmpty() &&
            sleepGoal.isEmpty() && waterIntakes.isEmpty()
}

/** Detailed watch health rows read for export to Android Health. */
data class WatchHealthData(
    val stepRecords: List<StepRecordRow> = emptyList(),
    val heartRateSamples: List<HeartRateSampleRow> = emptyList(),
    val stressSamples: List<StressSampleRow> = emptyList(),
    val spo2Samples: List<Spo2SampleRow> = emptyList(),
    val sleepEpisodes: List<SleepEpisodeRow> = emptyList(),
    val sleepStages: List<SleepStageRow> = emptyList(),
    val sleepCombined: List<SleepCombinedRow> = emptyList(),
    val sleepSnoring: List<SleepSnoringRow> = emptyList(),
    val sleepGoal: List<SleepGoalRow> = emptyList(),
    val waterIntakes: List<WaterIntakeRow> = emptyList(),
    val healthSnapshots: List<HealthSnapshotRow> = emptyList(),
)

/** Latest persisted watch status used to fill dashboard tiles before a fresh sync. */
data class WatchOverviewRow(
    val deviceAddress: String? = null,
    val rssi: Int? = null,
    val softwareVersion: String? = null,
    val batteryPercent: Int? = null,
    val batteryCharging: Boolean? = null,
    val lastSyncMs: Long? = null,
    val currentWatchFaceId: Int? = null,
    val currentWatchFaceSampler: Int? = null,
    val watchSettings: WatchSettingsRow? = null,
)

data class BandProfileRow(
    val profileId: String,
    val name: String,
    val description: String? = null,
    val isDefault: Boolean,
    val autoBrightness: Boolean? = null,
    val alwaysOnDisplay: Boolean? = null,
    val raiseToWake: Boolean? = null,
    val sleepMode: Boolean? = null,
    val touchToWake: Boolean? = null,
    val autoMediaControl: Boolean? = null,
    val vibration: Boolean? = null,
    val theatreMode: Boolean? = null,
    val rightWrist: Boolean? = null,
    val buttonOnRight: Boolean? = null,
    val notificationEnabled: Boolean? = null,
    val notificationAllAppsEnabled: Boolean? = null,
    val notificationScreenOffOnly: Boolean? = null,
    val notificationMutePhoneNotifications: Boolean? = null,
    val notificationDisabledApps: String? = null,
    val createdAtMs: Long,
    val updatedAtMs: Long,
)

data class BandProfileSummary(
    val profileId: String,
    val name: String,
    val description: String? = null,
    val isDefault: Boolean,
    val settingCount: Int,
    val updatedAtMs: Long,
)

/** Database operations needed for the watch-to-app pipeline. */
interface WatchDataStore {
    fun applyWatchBatch(batch: WatchWriteBatch)

    fun readWatchHealthData(): WatchHealthData

    fun readWatchOverview(): WatchOverviewRow
}

/** Band profile persistence (profiles are global for the app's single watch). */
interface BandProfileStore {
    fun upsertBandProfile(row: BandProfileRow)
    fun readBandProfile(profileId: String): BandProfileRow?
    fun listBandProfiles(): List<BandProfileRow>
    fun deleteBandProfile(profileId: String): Boolean
}
