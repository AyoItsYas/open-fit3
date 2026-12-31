package com.openfit3.ui.chart

import kotlin.math.roundToInt

/**
 * Pluggable formatter for chart values, tooltips, and axis ticks. Chart components accept
 * [ChartValueFormatter] values so callers can reshape and label their own data without the
 * component knowing anything about the metric it renders.
 */
fun interface ChartValueFormatter {
    fun format(value: Float): String

    companion object {
        val Plain = ChartValueFormatter { it.toString() }
        val Integer = ChartValueFormatter { it.roundToInt().toString() }

        fun of(formatter: (Float) -> String): ChartValueFormatter = ChartValueFormatter(formatter)

        fun integerWithSuffix(suffix: String): ChartValueFormatter =
            of { "${it.roundToInt()}$suffix" }

        fun decimalWithSuffix(suffix: String, decimals: Int = 1): ChartValueFormatter = of { value ->
            val factor = when (decimals) {
                0 -> 1
                1 -> 10
                2 -> 100
                else -> 10.0.pow(decimals).toInt()
            }
            val scaled = (value * factor).roundToInt()
            val whole = scaled / factor
            val fraction = kotlin.math.abs(scaled % factor).toString().padStart(decimals, '0')
                .trimEnd('0')
            if (fraction.isEmpty()) "$whole$suffix" else "$whole.$fraction$suffix"
        }
    }
}

private fun Double.pow(exponent: Int): Double {
    var result = 1.0
    repeat(exponent.coerceAtLeast(0)) { result *= this }
    return result
}

/** Adds a suffix after the formatted value, for example `" km"` or `" bpm"`. */
fun ChartValueFormatter.withSuffix(suffix: String): ChartValueFormatter =
    ChartValueFormatter { format(it) + suffix }

/** Adapts a formatter to a transformed value before formatting. */
fun ChartValueFormatter.contramap(transform: (Float) -> Float): ChartValueFormatter =
    ChartValueFormatter { format(transform(it)) }

/** Reshapes an arbitrary list into chart values with a selector lambda. */
fun <T> Iterable<T>.toChartValues(selector: (T) -> Float): List<Float> = map(selector)

/** Formats a value rounded to one decimal place, dropping a trailing `.0`. */
fun formatCompactDecimal(value: Double): String {
    val rounded = kotlin.math.round(value * 10.0) / 10.0
    return if (rounded == rounded.toLong().toDouble()) {
        rounded.toLong().toString()
    } else {
        rounded.toString()
    }
}
