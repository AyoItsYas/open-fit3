package com.openfit3.ui.chart

import com.openfit3.ui.format.formatDuration
import com.openfit3.ui.format.HealthMetricFormat
import com.openfit3.health.WeekdayActivityPoint
import com.openfit3.protocol.codec.HealthState
import kotlin.math.abs
import kotlin.math.roundToInt

fun formatDistanceValue(value: Float): String =
    "${HealthMetricFormat.formatOneDecimal(value)} km"

fun formatDistanceAxis(value: Float): String {
    if (value == 0f) return "0 km"
    val magnitude = abs(value)
    val digits = when {
        magnitude < 1f -> 2
        magnitude < 10f -> 1
        else -> 0
    }
    val factor = when (digits) {
        2 -> 100
        1 -> 10
        else -> 1
    }
    val scaled = (value * factor).roundToInt()
    val whole = scaled / factor
    val fraction = abs(scaled % factor)
    val text = if (fraction == 0) {
        "$whole"
    } else {
        val fractionText = fraction.toString().padStart(digits, '0').trimEnd('0')
        "$whole.$fractionText"
    }
    return "$text km"
}

fun formatStepsValue(value: Float): String =
    HealthMetricFormat.formatSteps(value.roundToInt())

fun formatSleepDurationValue(value: Float): String =
    formatDuration(value.roundToInt())

fun formatHeartRateValue(value: Float): String =
    "${value.roundToInt()} bpm"

/** Detail lines describing a weekday bucket's distance average and step range. */
fun weekdayActivityDetailParts(point: WeekdayActivityPoint): List<String> = buildList {
    point.averageDistanceKm?.let {
        add("Distance avg ${HealthMetricFormat.formatOneDecimal(it)} km")
    }
    val low = point.minSteps
    val high = point.maxSteps
    if (low != null && high != null) {
        add(
            if (low == high) {
                "Steps ${HealthMetricFormat.formatSteps(low)}"
            } else {
                "Steps range ${HealthMetricFormat.formatSteps(low)}–" +
                    HealthMetricFormat.formatSteps(high)
            },
        )
    }
}

fun formatWaterSummary(health: HealthState): String {
    if (health.waterIntakes.isEmpty()) return "—"
    val total = health.waterIntakes.sumOf { it.amountMl }
    return "${formatCompactDecimal(total)} ml"
}
