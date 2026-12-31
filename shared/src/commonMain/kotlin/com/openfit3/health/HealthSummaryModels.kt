package com.openfit3.health

import com.openfit3.health.metrics.HealthMetrics

/** One activity bucket plotted by the health screen. */
data class ActivityBucket(
    val timeLabel: String,
    val steps: Int,
    val distanceKm: Float,
)

/** One aggregated activity period (for example a week or a month) on the health screen. */
data class ActivityPeriod(
    val label: String,
    val steps: Int,
    val distanceKm: Float,
)

/** Heart rate range and average recorded over the current day. */
data class HeartRateSummary(
    val averageBpm: Int,
    val minBpm: Int,
    val maxBpm: Int,
) {
    /** Position of the average within the min..max range, clamped to 0..1. */
    val averageFraction: Float
        get() = when {
            maxBpm == minBpm -> 0.5f
            maxBpm < minBpm -> 0f
            else -> ((averageBpm - minBpm).toFloat() / (maxBpm - minBpm)).coerceIn(0f, 1f)
        }
}

/** An aggregated heart-rate point for a chart bucket (hour, day, week, or month). */
data class HeartRatePoint(
    val label: String,
    val bpm: Int,
)

/** Heart rate range and average for a local hour accumulated over the last 7 days. */
data class HeartRateHourPoint(
    val hour: Int,
    val averageBpm: Int? = null,
    val minBpm: Int? = null,
    val maxBpm: Int? = null,
    val sampleCount: Int = 0,
)

/** Stress range and average for a local hour accumulated over the last 7 days. */
data class StressHourPoint(
    val hour: Int,
    val average: Int? = null,
    val min: Int? = null,
    val max: Int? = null,
    val sampleCount: Int = 0,
)

/** Daily steps & distance range and average aggregated for one weekday over recent weeks. */
data class WeekdayActivityPoint(
    val dayIndex: Int,
    val label: String,
    val averageSteps: Int? = null,
    val minSteps: Int? = null,
    val maxSteps: Int? = null,
    val averageDistanceKm: Float? = null,
    val minDistanceKm: Float? = null,
    val maxDistanceKm: Float? = null,
    val sampleCount: Int = 0,
)

/** One stress reading plotted on the health screen timeline. */
data class StressReading(
    val timeMinutes: Int,
    val value: Int,
)

/** Today's stress score, range, and intraday readings (values are 0..100). */
data class StressSummary(
    val latest: Int,
    val average: Int,
    val min: Int,
    val max: Int,
    val readings: List<StressReading>,
) {
    val latestFraction: Float get() = (latest / 100f).coerceIn(0f, 1f)
    val minFraction: Float get() = (min / 100f).coerceIn(0f, 1f)
    val maxFraction: Float get() = (max / 100f).coerceIn(0f, 1f)
}

/** Everything the health screen needs for the current day, derived from persisted watch rows. */
data class HealthSummary(
    val steps: Int = 0,
    val stepGoal: Int = HealthMetrics.DEFAULT_STEP_GOAL,
    val distanceKm: Float = 0f,
    val distanceGoalKm: Float = HealthMetrics.DEFAULT_DISTANCE_GOAL_KM,
    val caloriesKcal: Int? = null,
    val waterMl: Int = 0,
    val waterGoalMl: Int = HealthMetrics.DEFAULT_WATER_GOAL_ML,
    val waterGlasses: Int = 0,
    val waterGoalGlasses: Int = HealthMetrics.WATER_GOAL_GLASSES,
    val heartRate: HeartRateSummary? = null,
    val hourlyHeartRate: List<HeartRatePoint> = emptyList(),
    val dailyHeartRate: List<HeartRatePoint> = emptyList(),
    val weeklyHeartRate: List<HeartRatePoint> = emptyList(),
    val monthlyHeartRate: List<HeartRatePoint> = emptyList(),
    val weeklyHeartRateByHour: List<HeartRateHourPoint> = emptyList(),
    val weeklyStressByHour: List<StressHourPoint> = emptyList(),
    val weekdayActivity: List<WeekdayActivityPoint> = emptyList(),
    val stress: StressSummary? = null,
    val bloodOxygenPercent: Int? = null,
    val sleepMinutes: Int? = null,
    val sleepScore: Int? = null,
    val sleepSchedule: SleepSchedule? = null,
    val sleepDetail: SleepDetail = SleepDetail(),
    val activity: List<ActivityBucket> = HealthSummaryMapper.emptyActivity(),
    val dailyActivity: List<ActivityPeriod> = emptyList(),
    val weeklyActivity: List<ActivityPeriod> = emptyList(),
    val monthlyActivity: List<ActivityPeriod> = emptyList(),
    val dailySleep: List<SleepPeriod> = emptyList(),
    val weeklySleep: List<SleepPeriod> = emptyList(),
    val monthlySleep: List<SleepPeriod> = emptyList(),
    val sleepSegments: List<SleepStageSegment> = emptyList(),
    val sleepTimelineStart: Int = 0,
    val sleepTimelineEnd: Int = 0,
    val lastSyncMs: Long? = null,
    val hasData: Boolean = false,
)
