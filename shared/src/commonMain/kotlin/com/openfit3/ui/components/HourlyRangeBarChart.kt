package com.openfit3.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.openfit3.ui.format.formatClockTime

/** One hour-of-day bucket rendered as a floating range bar with an average marker. */
data class HourlyRangePoint(
    val hour: Int,
    val average: Int? = null,
    val min: Int? = null,
    val max: Int? = null,
)

/**
 * Generic 24-hour floating-bar chart: each bar spans a recorded min..max range for an hour,
 * with a dot marking the average and a highlighted peak hour. Every visual value and axis
 * mapping is supplied by the caller via lambdas.
 */
@OptIn(ExperimentalTextApi::class)
@Composable
fun HourlyRangeBarChart(
    points: List<HourlyRangePoint>,
    tickValues: List<Float>,
    tickLabel: (Float) -> String,
    fractionForValue: (Float) -> Float,
    barColor: Color,
    peakColor: Color,
    peakLabel: String,
    lowLabel: String,
    detail: (HourlyRangePoint) -> String?,
    chartDescription: String,
    modifier: Modifier = Modifier,
    transparent: Boolean = true,
    unitSuffix: String = "",
    emphasizedTick: Float? = null,
    timeLabel: (Int) -> String = { formatClockTime(it) },
    height: androidx.compose.ui.unit.Dp = 190.dp,
) {
    val textMeasurer = rememberTextMeasurer()
    val axisStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val emptyStyle = MaterialTheme.typography.labelMedium.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val averageMarkerColor = MaterialTheme.colorScheme.surface

    val peak = remember(points) {
        points
            .filter { it.average != null }
            .maxByOrNull { it.max ?: it.average ?: Int.MIN_VALUE }
    }
    val low = remember(points) {
        points
            .filter { it.average != null }
            .minByOrNull { it.min ?: it.average ?: Int.MAX_VALUE }
    }
    val tickLayouts = remember(tickValues, tickLabel, axisStyle, textMeasurer) {
        tickValues.map { value ->
            textMeasurer.measure(tickLabel(value), axisStyle)
        }
    }
    val labelHours = remember { listOf(0, 6, 12, 18) }
    val hourLabelLayouts = remember(labelHours, axisStyle, textMeasurer) {
        labelHours.map { hour ->
            textMeasurer.measure(timeLabel(hour * 60), axisStyle)
        }
    }
    val emptyLayout = remember(emptyStyle, textMeasurer) {
        textMeasurer.measure("No data yet", emptyStyle)
    }

    ChartContainer(
        modifier = modifier,
        transparent = transparent,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (peak != null) {
                ChartCaptionCard {
                    ChartStatRow(
                        label = peakLabel,
                        prominent = timeLabel(peak.hour * 60),
                        value = "${peak.max ?: peak.average}$unitSuffix",
                        detail = detail(peak),
                    )
                    if (low != null && low.hour != peak.hour) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        )
                        ChartStatRow(
                            label = lowLabel,
                            prominent = timeLabel(low.hour * 60),
                            value = "${low.min ?: low.average}$unitSuffix",
                            detail = detail(low),
                        )
                    }
                }
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(height)
                    .semantics { contentDescription = chartDescription },
            ) {
                val leftLabelWidth =
                    tickLayouts.maxOfOrNull { it.size.width }?.toFloat() ?: 0f
                val labelGap = 8.dp.toPx()
                val plotLeft = leftLabelWidth + labelGap
                val plotRight = size.width - 2.dp.toPx()
                val plotTop = 6.dp.toPx()
                val labelHeight = hourLabelLayouts.firstOrNull()?.size?.height ?: 0
                val plotBottom = size.height - (labelHeight + 12.dp.toPx())
                if (plotRight <= plotLeft || plotBottom <= plotTop) return@Canvas
                val plotWidth = plotRight - plotLeft
                val plotHeight = plotBottom - plotTop

                tickValues.forEachIndexed { index, tickValue ->
                    val fraction = fractionForValue(tickValue)
                    val y = plotBottom - fraction * plotHeight
                    val isEmphasized = emphasizedTick != null && tickValue == emphasizedTick
                    drawLine(
                        color = gridColor.copy(alpha = if (isEmphasized) 0.6f else 0.35f),
                        start = Offset(plotLeft, y),
                        end = Offset(plotRight, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                    val layout = tickLayouts[index]
                    drawText(
                        textLayoutResult = layout,
                        topLeft = Offset(
                            x = leftLabelWidth - layout.size.width,
                            y = y - layout.size.height / 2f,
                        ),
                    )
                }

                if (peak == null) {
                    drawText(
                        textLayoutResult = emptyLayout,
                        topLeft = Offset(
                            x = (size.width - emptyLayout.size.width) / 2f,
                            y = plotTop + (plotHeight - emptyLayout.size.height) / 2f,
                        ),
                    )
                    return@Canvas
                }

                val hourCount = 24
                val barGap = 2.dp.toPx()
                val barWidth = ((plotWidth - barGap * (hourCount - 1)) / hourCount)
                    .coerceAtLeast(1f)
                val totalWidth = barWidth * hourCount + barGap * (hourCount - 1)
                val startX = plotLeft + (plotWidth - totalWidth) / 2f
                val corner = CornerRadius((barWidth * 0.45f).coerceAtMost(4.dp.toPx()))

                val peakBandX = startX + peak.hour * (barWidth + barGap) - barGap / 2f
                drawRoundRect(
                    color = peakColor.copy(alpha = 0.08f),
                    topLeft = Offset(peakBandX, plotTop),
                    size = Size(barWidth + barGap, plotHeight),
                    cornerRadius = CornerRadius(4.dp.toPx()),
                )

                val pointsByHour = points.associateBy { it.hour }
                var tickLayoutIndex = 0
                for (hour in 0 until hourCount) {
                    val barX = startX + hour * (barWidth + barGap)
                    drawRoundRect(
                        color = trackColor.copy(alpha = 0.35f),
                        topLeft = Offset(barX, plotTop),
                        size = Size(barWidth, plotHeight),
                        cornerRadius = corner,
                    )
                    if (tickLayoutIndex < labelHours.size && labelHours[tickLayoutIndex] == hour) {
                        val layout = hourLabelLayouts[tickLayoutIndex]
                        val centerX = barX + barWidth / 2f
                        val labelX = (centerX - layout.size.width / 2f)
                            .coerceIn(0f, (size.width - layout.size.width).coerceAtLeast(0f))
                        drawText(
                            textLayoutResult = layout,
                            topLeft = Offset(labelX, plotBottom + 8.dp.toPx()),
                        )
                        tickLayoutIndex++
                    }

                    val point = pointsByHour[hour] ?: continue
                    val average = point.average ?: continue
                    val lowValue = (point.min ?: average).coerceAtMost(average).toFloat()
                    val highValue = (point.max ?: average).coerceAtLeast(average).toFloat()
                    val lowFraction = fractionForValue(lowValue).coerceIn(0f, 1f)
                    val highFraction = fractionForValue(highValue).coerceIn(0f, 1f)
                    val rawTop = plotBottom - highFraction * plotHeight
                    val rawBottom = plotBottom - lowFraction * plotHeight
                    val minBarHeight = (barWidth * 0.8f).coerceAtLeast(2.dp.toPx())
                    val barHeight = (rawBottom - rawTop).coerceAtLeast(minBarHeight)
                    val barTop = (rawBottom - barHeight).coerceAtLeast(plotTop)
                    val averageFraction = fractionForValue(average.toFloat()).coerceIn(0f, 1f)
                    val averageY = plotBottom - averageFraction * plotHeight
                    val isPeak = peak.hour == hour
                    val color = if (isPeak) {
                        peakColor
                    } else {
                        barColor.copy(alpha = 0.35f + 0.45f * averageFraction)
                    }

                    drawRoundRect(
                        color = color,
                        topLeft = Offset(barX, barTop),
                        size = Size(barWidth, barHeight),
                        cornerRadius = corner,
                    )

                    val centerX = barX + barWidth / 2f
                    drawCircle(
                        color = averageMarkerColor,
                        radius = (barWidth * 0.26f).coerceAtLeast(1.5.dp.toPx()),
                        center = Offset(centerX, averageY),
                    )
                }
            }
        }
    }
}
