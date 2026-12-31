package com.openfit3.ui.chart

import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow

/** Axis scale with a rounded step and a max that leaves a little headroom above the data. */
data class AxisScale(
    val step: Float,
    val max: Float,
)

const val CHART_AXIS_INTERVALS = 4

private val NiceStepFractions = floatArrayOf(
    1f, 1.5f, 2f, 2.5f, 3f, 4f, 5f, 6f, 7.5f, 10f,
)

/** Lowest displayed BPM; lower readings are clamped to this floor. */
const val HEART_RATE_MIN_BPM = 20f

/** Center of the symmetric logarithmic heart-rate scale. */
const val HEART_RATE_CENTER_BPM = 80f

/**
 * Picks a clean axis step for [maxValue] so ticks land on readable round numbers and the
 * tallest data point sits slightly below the top grid line.
 */
fun niceAxisScale(maxValue: Float, intervals: Int = CHART_AXIS_INTERVALS): AxisScale {
    val safeIntervals = intervals.coerceAtLeast(1)
    if (!maxValue.isFinite() || maxValue <= 0f) {
        return AxisScale(step = 1f, max = safeIntervals.toFloat())
    }
    val target = maxValue * 1.08f
    val rawStep = target / safeIntervals
    val exponent = floor(log10(rawStep.toDouble())).toInt()
    val base = 10.0.pow(exponent).toFloat()
    val fraction = rawStep / base
    val niceFraction = NiceStepFractions.firstOrNull { it >= fraction - 1e-4f }
        ?: NiceStepFractions.last()
    val step = niceFraction * base
    return AxisScale(step = step, max = step * safeIntervals)
}

/** Returns the evenly spaced axis values from zero through [AxisScale.max]. */
fun AxisScale.tickValues(intervals: Int = CHART_AXIS_INTERVALS): List<Float> {
    val safeIntervals = intervals.coerceAtLeast(1)
    return List(safeIntervals + 1) { index -> index * step }
}

/**
 * Maps a BPM value to a 0..1 height fraction using a piecewise logarithmic scale. The lower
 * half runs logarithmically from [minBpm] to [center], and the upper half runs
 * logarithmically from the center up to [axisMax].
 */
fun logarithmicHeartRateFraction(
    bpm: Float,
    axisMax: Float,
    center: Float = HEART_RATE_CENTER_BPM,
    minBpm: Float = HEART_RATE_MIN_BPM,
): Float {
    val safeMax = axisMax.coerceAtLeast(center + 1f)
    val clamped = bpm.coerceIn(minBpm, safeMax)
    return if (clamped <= center) {
        val span = ln(center / minBpm)
        if (span <= 0f) {
            0.5f
        } else {
            0.5f * ln(clamped / minBpm) / span
        }
    } else {
        0.5f + 0.5f * ln(clamped / center) / ln(safeMax / center)
    }.coerceIn(0f, 1f)
}

/** Maps a 0..100 stress score onto the chart's 0..1 vertical axis. */
fun stressScoreFraction(value: Float): Float =
    (value / 100f).coerceIn(0f, 1f)
