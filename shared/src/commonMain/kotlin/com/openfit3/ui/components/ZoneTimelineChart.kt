package com.openfit3.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A horizontal background band on a [ZoneTimelineChart], expressed as 0..1 fractions. */
data class TimelineZoneBand(
    val lowFraction: Float,
    val highFraction: Float,
    val color: Color,
)

/** One point on a [ZoneTimelineChart], with normalized time and value fractions. */
data class TimelineChartPoint(
    val timeFraction: Float,
    val valueFraction: Float,
    val color: Color,
)

/**
 * Generic single-day line chart over colored horizontal bands (for example score zones).
 * Points are pre-normalized by the caller, so the component is independent of any metric.
 */
@Composable
fun ZoneTimelineChart(
    points: List<TimelineChartPoint>,
    bands: List<TimelineZoneBand>,
    modifier: Modifier = Modifier,
    gridFractions: List<Float> = listOf(0.3f, 0.6f, 0.8f),
    axisLabels: List<String> = listOf("12am", "6am", "12pm", "6pm", "12am"),
    lineColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    pointOutlineColor: Color = MaterialTheme.colorScheme.background,
    height: Dp = 110.dp,
    bandAlpha: Float = 0.14f,
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    Box(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(height),
        ) {
            val chartHeight = size.height
            val chartWidth = size.width

            bands.forEach { band ->
                val low = band.lowFraction.coerceIn(0f, 1f)
                val high = band.highFraction.coerceIn(low, 1f)
                val top = chartHeight * (1f - high)
                val bottom = chartHeight * (1f - low)
                if (bottom > top) {
                    drawRect(
                        color = band.color.copy(alpha = bandAlpha),
                        topLeft = Offset(0f, top),
                        size = Size(chartWidth, bottom - top),
                    )
                }
            }
            gridFractions.forEach { fraction ->
                val y = chartHeight * (1f - fraction.coerceIn(0f, 1f))
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(chartWidth, y),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            val offsets = points.map { point ->
                Offset(
                    x = point.timeFraction.coerceIn(0f, 1f) * chartWidth,
                    y = chartHeight * (1f - point.valueFraction.coerceIn(0f, 1f)),
                )
            }
            if (offsets.size > 1) {
                val path = Path().apply {
                    moveTo(offsets.first().x, offsets.first().y)
                    offsets.drop(1).forEach { lineTo(it.x, it.y) }
                }
                drawPath(
                    path = path,
                    color = lineColor,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )
            }
            offsets.forEachIndexed { index, point ->
                val color = points[index].color
                if (offsets.size > 1) {
                    drawCircle(color = pointOutlineColor, radius = 4.5.dp.toPx(), center = point)
                }
                drawCircle(color = color, radius = 3.dp.toPx(), center = point)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = height + 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            axisLabels.forEach { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
