package com.openfit3.ui.format

import com.openfit3.health.metrics.HealthMetrics
import com.openfit3.health.HealthSummary
import kotlin.math.roundToInt

/** The health metrics rendered as tiles on the health screen and as home-screen widgets. */
enum class HealthMetricType(
    val title: String,
    val accentArgb: Long,
) {
    STEPS("Steps", 0xFF43A047L),
    DISTANCE("Distance", 0xFF26A69AL),
    CALORIES("Calories", 0xFFFB8C00L),
    WATER("Water", 0xFF1976D2L),
    SLEEP("Sleep", 0xFF3949ABL),
    HEART_RATE("Heart Rate", 0xFFFDD835L),
    STRESS("Stress", 0xFF8E24AAL),
    BLOOD_OXYGEN("Blood Oxygen", 0xFF0288D1L),
}

/** Pure presentation values shared by the Compose health tiles and the app widgets. */
data class HealthMetricContent(
    val type: HealthMetricType,
    val title: String,
    val value: String,
    val goal: String? = null,
    val supportingText: String? = null,
    val progress: Float? = null,
    val accentArgb: Long,
) {
    /** Secondary line used by compact widget surfaces. */
    val widgetSupportingText: String
        get() = goal?.let { "Goal $it" } ?: supportingText.orEmpty()
}

/** Source of truth for health metric titles, formatting, colors, and progress. */
object HealthMetricFormat {
    // Tile-safe dark accents: white tile text must stay legible over the solid progress fill.
    private val HeartRateGradient = listOf(
        0xFF8D6E00L, // Dark amber (min)
        0xFFB45309L, // Dark orange
        0xFFC62828L, // Dark red (max)
    )

    fun formatMetric(type: HealthMetricType, summary: HealthSummary): HealthMetricContent =
        when (type) {
            HealthMetricType.STEPS -> HealthMetricContent(
                type = type,
                title = type.title,
                value = formatSteps(summary.steps),
                goal = formatSteps(summary.stepGoal),
                progress = summary.steps.toFloat() / summary.stepGoal,
                accentArgb = type.accentArgb,
            )
            HealthMetricType.DISTANCE -> HealthMetricContent(
                type = type,
                title = type.title,
                value = "${formatOneDecimal(summary.distanceKm)} km",
                goal = "${formatOneDecimal(summary.distanceGoalKm)} km",
                progress = summary.distanceKm / summary.distanceGoalKm,
                accentArgb = type.accentArgb,
            )
            HealthMetricType.CALORIES -> {
                val calories = summary.caloriesKcal
                HealthMetricContent(
                    type = type,
                    title = type.title,
                    value = calories?.let { "${formatSteps(it)} kcal" } ?: "—",
                    supportingText = calories?.let { "Active calories" } ?: "No readings today",
                    progress = null,
                    accentArgb = type.accentArgb,
                )
            }
            HealthMetricType.WATER -> HealthMetricContent(
                type = type,
                title = type.title,
                value = formatLitres(summary.waterMl),
                supportingText = "${summary.waterGlasses} of " +
                    "${summary.waterGoalGlasses} glasses",
                progress = summary.waterMl.toFloat() / summary.waterGoalMl,
                accentArgb = type.accentArgb,
            )
            HealthMetricType.SLEEP -> HealthMetricContent(
                type = type,
                title = type.title,
                value = summary.sleepMinutes?.let { minutes ->
                    "${minutes / 60}h ${(minutes % 60).toString().padStart(2, '0')}m"
                } ?: "—",
                supportingText = buildList {
                    summary.sleepSchedule?.let { schedule ->
                        add(
                            "${formatClockTime(schedule.averageBedtimeMinutes)}–" +
                                formatClockTime(schedule.averageWakeTimeMinutes),
                        )
                    }
                    summary.sleepScore?.let { score ->
                        add("${formatSleepQuality(score)} · $score")
                    }
                }.takeIf { it.isNotEmpty() }?.joinToString("\n"),
                progress = null,
                accentArgb = type.accentArgb,
            )
            HealthMetricType.HEART_RATE -> {
                val heartRate = summary.heartRate
                HealthMetricContent(
                    type = type,
                    title = type.title,
                    value = heartRate?.let { "${it.averageBpm} bpm" } ?: "—",
                    supportingText = heartRate?.let { "${it.minBpm}–${it.maxBpm} bpm" }
                        ?: "No readings today",
                    progress = heartRate?.averageFraction,
                    accentArgb = heartRate?.let { heartRateColor(it.averageFraction) }
                        ?: HeartRateGradient.first(),
                )
            }
            HealthMetricType.STRESS -> {
                val stress = summary.stress
                HealthMetricContent(
                    type = type,
                    title = type.title,
                    value = stress?.let { "${it.latest}" } ?: "—",
                    supportingText = stress?.let {
                        "${formatStressLabel(it.latest)} · Avg ${it.average}"
                    } ?: "No readings today",
                    progress = stress?.latestFraction,
                    accentArgb = stress?.let { stressColor(it.latest) }
                        ?: type.accentArgb,
                )
            }
            HealthMetricType.BLOOD_OXYGEN -> {
                val bloodOxygen = summary.bloodOxygenPercent
                HealthMetricContent(
                    type = type,
                    title = type.title,
                    value = bloodOxygen?.let { "$it%" } ?: "—",
                    supportingText = bloodOxygen?.let { "SpO₂ · Normal" } ?: "No readings today",
                    progress = bloodOxygen?.let { it / 100f },
                    accentArgb = type.accentArgb,
                )
            }
        }

    fun formatStressLabel(value: Int): String = when (HealthMetrics.stressZoneIndex(value)) {
        0 -> "Relaxed"
        1 -> "Normal"
        2 -> "High"
        else -> "Very high"
    }

    fun stressColor(value: Int): Long = when {
        value < 30 -> 0xFF2E7D32L
        value < 60 -> 0xFF8D6E00L
        value < 80 -> 0xFFB45309L
        else -> 0xFFC62828L
    }

    fun heartRateColor(fraction: Float): Long {
        val scaled = fraction.coerceIn(0f, 1f) * (HeartRateGradient.size - 1)
        val index = scaled.toInt().coerceAtMost(HeartRateGradient.lastIndex - 1)
        return blendArgb(
            HeartRateGradient[index],
            HeartRateGradient[index + 1],
            scaled - index,
        )
    }

    fun blendArgb(start: Long, end: Long, fraction: Float): Long {
        val t = fraction.coerceIn(0f, 1f)
        fun channel(shift: Int): Long {
            val a = (start shr shift) and 0xFFL
            val b = (end shr shift) and 0xFFL
            return (a + (b - a) * t).roundToInt().coerceIn(0, 255).toLong()
        }
        return (channel(24) shl 24) or
            (channel(16) shl 16) or
            (channel(8) shl 8) or
            channel(0)
    }

    fun formatSteps(count: Int): String = count.toString()
        .reversed()
        .chunked(3)
        .joinToString(",")
        .reversed()

    fun formatLitres(ml: Int): String {
        val tenths = (ml + 50) / 100
        return "${tenths / 10}.${tenths % 10} L"
    }

    fun formatOneDecimal(value: Float): String {
        val tenths = (value * 10f).roundToInt()
        return "${tenths / 10}.${tenths % 10}"
    }

    fun formatSleepQuality(score: Int): String = when {
        score >= 85 -> "Excellent quality"
        score >= 75 -> "Good quality"
        score >= 60 -> "Fair quality"
        else -> "Poor quality"
    }
}
