package com.openfit3.health.metrics

import kotlin.math.roundToInt

/** Metric goals, sampling windows, validation ranges, and metric value aggregation helpers. */
object HealthMetrics {
    const val DEFAULT_STEP_GOAL = 6000
    const val DEFAULT_DISTANCE_GOAL_KM = 5.0f
    const val DEFAULT_WATER_GOAL_ML = 2000
    const val GLASS_ML = 250
    const val WATER_GOAL_GLASSES = DEFAULT_WATER_GOAL_ML / GLASS_ML

    const val MINUTE_MS = 60_000L
    const val HOUR_MS = 3_600_000L
    const val ACTIVITY_WINDOW_HOURS = 6
    const val DAYS_PER_WEEK = 7
    const val SCHEDULE_DAYS = 7
    const val TIME_OF_DAY_DAYS = 7
    const val HOURS_PER_DAY = 24
    const val WEEKDAY_TREND_DAYS = 28
    const val MINUTES_PER_DAY = 1440
    const val NOON_MINUTES = 12 * 60
    const val TREND_DAYS = 5
    const val TREND_WEEKS = 4
    const val TREND_MONTHS = 4

    val VALID_HEART_RATE_RANGE = 25..250
    val VALID_STRESS_RANGE = 0..100
    val VALID_SPO2_RANGE = 50..100

    fun matchesDevice(snapshotAddress: String?, rowAddress: String): Boolean =
        snapshotAddress == null || snapshotAddress == rowAddress

    fun averageRounded(values: List<Int>): Int =
        if (values.isEmpty()) 0 else ((values.sum().toLong() + values.size / 2) / values.size).toInt()

    fun average(values: List<Int>): Int =
        (values.sum().toDouble() / values.size).roundToInt()

    /** Maps a 0..100 stress score to its zone: relaxed, normal, high, or very high. */
    fun stressZoneIndex(value: Int): Int = when {
        value < 30 -> 0
        value < 60 -> 1
        value < 80 -> 2
        else -> 3
    }
}
