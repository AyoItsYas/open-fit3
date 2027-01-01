package com.openfit3.protocol.codec

/** Health transport and feature codes discovered from the official Fit3 plugin. */
object HealthConstants {
    // Outer Moden commands.
    const val CMD_CHECK_STATUS = 1
    const val CMD_SYNC_DATA = 2
    const val CMD_REQUEST_DATA = 3
    const val CMD_WEARABLE_MSG = 4
    const val CMD_NETWORK_IMAGE_DOWNLOAD = 6
    const val CMD_PEDOMETER_BACK_SYNC = 7 // 0x87 request / 0xC7 response
    const val CMD_CYCLE_PREDICTION_WMSG = 8
    const val CMD_SOUND_RELAY_WMSG = 9
    const val CMD_WEARABLE_REQUEST_CAPABILITY = 32
    const val CMD_MOBILE_REQUEST_CAPABILITY = 33
    const val CMD_GM_REQUEST_CAPABILITY = 34
    const val CMD_GM_CAPABILITY_NOTI = 35
    const val CMD_PLUGIN_HEALTH_CAPABILITY_REQUEST = 52 // literal 0x34

    // Health data type ids (ModenParameterConstants.FeatureDataType).
    const val DATA_DEVICE_INFO = 5
    const val DATA_PEDO_STEP_COUNT = 7
    const val DATA_HEART_RATE = 10
    const val DATA_WATER_INTAKE = 14
    const val DATA_SLEEP = 16
    const val DATA_SLEEP_STAGE = 17
    const val DATA_SLEEP_DATA = 18
    const val DATA_STRESS = 19
    const val DATA_STRESS_HISTOGRAM = 20
    const val DATA_CALORIES_BURNED = 23
    const val DATA_OXYGEN_SATURATION = 112
    const val DATA_ACTIVITY_DAY_SUMMARY = 126
    const val DATA_FOOD_GOAL = 134
    const val DATA_SLEEP_COMBINED = 137
    const val DATA_SLEEP_GOAL = 138
    const val DATA_SLEEP_RAW_DATA = 139
    const val DATA_SLEEP_SNORING = 140
    const val DATA_FLOORS_CLIMBED = 141
    const val DATA_PEDOMETER_DAY_SUMMARY = 147
    const val DATA_HEALTH_PREFERENCES = 149
}

data class HealthState(
    val steps: Int? = null,
    val walkSteps: Int? = null,
    val runSteps: Int? = null,
    val stepGoal: Int? = null,
    val distanceMeters: Double? = null,
    val activeCalories: Double? = null,
    val activeMinutes: Int? = null,
    val floors: Double? = null,
    val floorRecords: Map<String, FloorCodec.Record> = emptyMap(),
    val floorDay: Long? = null,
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
    val sleepEpisodes: List<SleepCodec.Episode> = emptyList(),
    val sleepStages: List<SleepCodec.Stage> = emptyList(),
    val sleepCombined: List<SleepCodec.Combined> = emptyList(),
    val sleepSnoring: List<SleepCodec.Snoring> = emptyList(),
    val sleepGoal: SleepCodec.SleepGoal? = null,
    val waterIntakes: List<WaterCodec.Intake> = emptyList(),
    val stepHistory: List<Int> = emptyList(),
    val stepRecords: Map<Long, StepRecord> = emptyMap(),
    val stepSourceAddress: String? = null,
    val stepsPartial: Boolean = false,
    val stepDay: Long? = null,
    val sessionReady: Boolean = false,
    val healthProtocolVersion: Int? = null,
    val lastDataTypes: Set<Int> = emptySet(),
    val lastTransportMillis: Long? = null,
    val lastSyncMillis: Long? = null,
    val lastSuccessfulSyncMillis: Long? = null,
)

data class StepRecord(
    val count: Int,
    val walk: Int,
    val run: Int,
    val distanceMeters: Double,
    val calories: Double,
    val durationMillis: Int,
)

enum class HealthEvent {
    CHECK_STATUS,
    GM_CAPABILITY_REQUEST,
    WEARABLE_CAPABILITY_REQUEST,
    CAPABILITY,
    SYNC_DATA,
    PEDOMETER_BACK_SYNC,
    REQUEST_DATA,
    WEARABLE_MESSAGE,
    OTHER,
}

data class HealthIncoming(
    val state: HealthState,
    val reply: ByteArray? = null,
    val status: String,
    val event: HealthEvent = HealthEvent.OTHER,
    val parsedDataTypes: Set<Int> = emptySet(),
)
