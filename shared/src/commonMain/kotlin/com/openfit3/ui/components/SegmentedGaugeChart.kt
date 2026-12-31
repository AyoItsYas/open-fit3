package com.openfit3.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** One colored arc segment on a [SegmentedGaugeChart], expressed as 0..1 fractions. */
data class GaugeSegment(
    val startFraction: Float,
    val endFraction: Float,
    val color: Color,
)

/**
 * Generic semicircular segmented gauge. Draws colored segments across the upper half of a
 * circle, an optional range indicator, a value marker, and caller-supplied value/label text.
 */
@Composable
fun SegmentedGaugeChart(
    valueFraction: Float,
    segments: List<GaugeSegment>,
    valueText: String,
    label: String,
    modifier: Modifier = Modifier,
    markerColor: Color = MaterialTheme.colorScheme.primary,
    rangeFraction: ClosedFloatingPointRange<Float>? = null,
    height: Dp = 140.dp,
    gapDegrees: Float = 3f,
) {
    val rangeColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    val markerRing = MaterialTheme.colorScheme.background
    val clampedValue = valueFraction.coerceIn(0f, 1f)
    Box(modifier = modifier.height(height)) {
        Canvas(modifier = Modifier.fillMaxWidth().height(height)) {
            val strokeWidth = 14.dp.toPx()
            val radius = min(size.width / 2f - strokeWidth, size.height * 0.85f)
            val center = Offset(size.width / 2f, size.height * 0.86f)
            val arcTopLeft = Offset(center.x - radius, center.y - radius)
            val arcSize = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f)

            segments.forEach { segment ->
                val startFraction = segment.startFraction.coerceIn(0f, 1f)
                val endFraction = segment.endFraction.coerceIn(startFraction, 1f)
                if (endFraction <= startFraction) return@forEach
                val startAngle = 180f + startFraction * 180f
                val sweep = (endFraction - startFraction) * 180f - gapDegrees
                if (sweep <= 0f) return@forEach
                drawArc(
                    color = segment.color,
                    startAngle = startAngle + gapDegrees / 2f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
                )
            }

            if (rangeFraction != null) {
                val rangeStart = 180f + rangeFraction.start.coerceIn(0f, 1f) * 180f
                val rangeEnd = 180f + rangeFraction.endInclusive.coerceIn(0f, 1f) * 180f
                if (rangeEnd > rangeStart) {
                    drawArc(
                        color = rangeColor,
                        startAngle = rangeStart,
                        sweepAngle = rangeEnd - rangeStart,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }

            val angle = 180f + clampedValue * 180f
            val radians = angle * PI / 180.0
            val markerCenter = Offset(
                center.x + radius * cos(radians).toFloat(),
                center.y + radius * sin(radians).toFloat(),
            )
            drawCircle(color = markerRing, radius = 9.dp.toPx(), center = markerCenter)
            drawCircle(color = markerColor, radius = 6.dp.toPx(), center = markerCenter)
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = valueText,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = markerColor,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
