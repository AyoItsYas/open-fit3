package com.openfit3.health.now

/** Platform-neutral health record types collected from the watch database. */
enum class HealthDataType {
    STEPS,
    HEART_RATE,
    OXYGEN_SATURATION,
    SLEEP,
    ACTIVE_CALORIES,
    DISTANCE,
    FLOORS_CLIMBED,
    HYDRATION,
}

enum class SleepStageKind {
    AWAKE,
    LIGHT,
    DEEP,
    REM,
    UNKNOWN,
}

data class SleepStage(
    val start: Long,
    val end: Long,
    val kind: SleepStageKind,
)

/**
 * Portable health record with a stable per-source identifier. Timestamps are epoch millis.
 * The sync layer turns [stableId] into a stable Health Connect client record id and tracks
 * content changes through [fingerprint].
 */
sealed interface HealthRecord {
    val dataType: HealthDataType
    val stableId: String

    data class Steps(
        val start: Long,
        val end: Long,
        val count: Long,
        override val stableId: String,
    ) : HealthRecord {
        override val dataType: HealthDataType get() = HealthDataType.STEPS
    }

    data class HeartRate(
        val time: Long,
        val beatsPerMinute: Int,
        override val stableId: String,
    ) : HealthRecord {
        override val dataType: HealthDataType get() = HealthDataType.HEART_RATE
    }

    data class OxygenSaturation(
        val time: Long,
        val percent: Double,
        override val stableId: String,
    ) : HealthRecord {
        override val dataType: HealthDataType get() = HealthDataType.OXYGEN_SATURATION
    }

    data class Sleep(
        val start: Long,
        val end: Long,
        val stages: List<SleepStage>,
        override val stableId: String,
    ) : HealthRecord {
        override val dataType: HealthDataType get() = HealthDataType.SLEEP
    }

    data class ActiveCalories(
        val start: Long,
        val end: Long,
        val kilocalories: Double,
        override val stableId: String,
    ) : HealthRecord {
        override val dataType: HealthDataType get() = HealthDataType.ACTIVE_CALORIES
    }

    data class Distance(
        val start: Long,
        val end: Long,
        val meters: Double,
        override val stableId: String,
    ) : HealthRecord {
        override val dataType: HealthDataType get() = HealthDataType.DISTANCE
    }

    data class FloorsClimbed(
        val start: Long,
        val end: Long,
        val floors: Double,
        override val stableId: String,
    ) : HealthRecord {
        override val dataType: HealthDataType get() = HealthDataType.FLOORS_CLIMBED
    }

    data class Hydration(
        val start: Long,
        val end: Long,
        val milliliters: Double,
        val zoneOffsetSeconds: Int? = null,
        override val stableId: String,
    ) : HealthRecord {
        override val dataType: HealthDataType get() = HealthDataType.HYDRATION
    }
}
