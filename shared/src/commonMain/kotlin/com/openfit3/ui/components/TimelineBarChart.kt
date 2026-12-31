package com.openfit3.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.openfit3.ui.format.formatClockTime
import com.openfit3.ui.format.formatDuration

/**
 * A filled interval on a vertical timeline for one bar/category.
 * [startMinutes] and [endMinutes] are absolute timeline minutes, so times after midnight
 * can be expressed as values greater than 24h (for example 3am next day = 27 * 60).
 */
data class TimelineSegment(
    val categoryIndex: Int,
    val startMinutes: Int,
    val endMinutes: Int,
)

/**
 * Vertical timeline bar chart.
 *
 * Categories (for example sleep stages) are laid out as bars along the x-axis, while the
 * y-axis is a time range. Each [TimelineSegment] fills the part of its category's bar
 * that intersects the timeline, so bars can have multiple filled sections.
 */
@OptIn(ExperimentalTextApi::class)
@Composable
fun TimelineBarChart(
    title: String,
    categories: List<String>,
    categoryColors: List<Color>,
    segments: List<TimelineSegment>,
    timelineStart: Int,
    timelineEnd: Int,
    modifier: Modifier = Modifier,
    transparent: Boolean = false,
    tickIntervalMinutes: Int = 180,
    showTitle: Boolean = false,
) {
    val textMeasurer = rememberTextMeasurer()
    val timeStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val categoryStyle = MaterialTheme.typography.labelMedium.copy(
        color = MaterialTheme.colorScheme.onSurface,
    )
    val durationStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val fallbackSegmentColor = MaterialTheme.colorScheme.primary

    val ticks = rememberTimelineTicks(timelineStart, timelineEnd, tickIntervalMinutes)
    val durations = remember(categories, segments) {
        categories.indices.map { categoryIndex ->
            segments
                .filter { it.categoryIndex == categoryIndex }
                .sumOf { it.endMinutes - it.startMinutes }
        }
    }
    val chartDescription = remember(title, categories, durations, timelineStart, timelineEnd) {
        buildString {
            append(title)
            append(" chart. ")
            append(
                categories.mapIndexed { index, category ->
                    val duration = formatDuration(durations[index])
                    if (duration == "0m") category else "$category $duration"
                }.joinToString(", "),
            )
            append(" from ${formatClockTime(timelineStart)} to ${formatClockTime(timelineEnd)}.")
        }
    }
    val tickLayouts = remember(ticks, timeStyle, textMeasurer) {
        ticks.map { tick ->
            tick to textMeasurer.measure(formatClockTime(tick), timeStyle)
        }
    }
    val categoryLayouts = remember(categories, categoryStyle, textMeasurer) {
        categories.map { category -> textMeasurer.measure(category, categoryStyle) }
    }
    val durationLayouts = remember(durations, durationStyle, textMeasurer) {
        durations.map { duration -> textMeasurer.measure(formatDuration(duration), durationStyle) }
    }

    ChartContainer(
        modifier = modifier,
        transparent = transparent,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (showTitle) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .semantics { contentDescription = chartDescription },
            ) {
                if (categories.isEmpty() || timelineEnd <= timelineStart) return@Canvas

                val leftLabelWidth = tickLayouts.maxOfOrNull { it.second.size.width }?.toFloat() ?: 0f
                val labelGap = 10.dp.toPx()
                val plotLeft = leftLabelWidth + labelGap
                val plotRight = size.width - 4.dp.toPx()
                val topInset = (tickLayouts.firstOrNull()?.second?.size?.height ?: 0) / 2f + 2.dp.toPx()
                val bottomInset = 46.dp.toPx()
                val plotTop = topInset
                val plotBottom = (size.height - bottomInset).coerceAtLeast(plotTop + 1f)
                val plotHeight = plotBottom - plotTop

                val timeSpan = (timelineEnd - timelineStart).toFloat()
                fun yFor(minutes: Int): Float {
                    val fraction = ((minutes - timelineStart) / timeSpan).coerceIn(0f, 1f)
                    return plotTop + fraction * plotHeight
                }

                // Timeline grid and y-axis labels.
                tickLayouts.forEach { (tick, layout) ->
                    val y = yFor(tick)
                    drawLine(
                        color = gridColor.copy(alpha = 0.35f),
                        start = Offset(plotLeft, y),
                        end = Offset(plotRight, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                    drawText(
                        textLayoutResult = layout,
                        topLeft = Offset(
                            x = leftLabelWidth - layout.size.width,
                            y = y - layout.size.height / 2f,
                        ),
                    )
                }

                val barGap = 10.dp.toPx()
                val plotWidth = (plotRight - plotLeft).coerceAtLeast(1f)
                val maxBarWidth = 42.dp.toPx()
                val rawBarWidth = (plotWidth - barGap * (categories.size - 1)) / categories.size
                val barWidth = rawBarWidth.coerceIn(1f, maxBarWidth)
                val totalBarsWidth = barWidth * categories.size + barGap * (categories.size - 1)
                val startX = plotLeft + (plotWidth - totalBarsWidth) / 2f
                val trackRadius = CornerRadius(10.dp.toPx())

                categories.forEachIndexed { index, _ ->
                    val barX = startX + index * (barWidth + barGap)
                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset(barX, plotTop),
                        size = Size(barWidth, plotHeight),
                        cornerRadius = trackRadius,
                    )
                }

                segments.forEach { segment ->
                    if (segment.categoryIndex !in categories.indices) return@forEach
                    val clippedStart = segment.startMinutes.coerceIn(timelineStart, timelineEnd)
                    val clippedEnd = segment.endMinutes.coerceIn(timelineStart, timelineEnd)
                    if (clippedEnd <= clippedStart) return@forEach
                    val barX = startX + segment.categoryIndex * (barWidth + barGap)
                    val startY = yFor(clippedStart)
                    val endY = yFor(clippedEnd)
                    val segmentHeight = (endY - startY).coerceAtLeast(2.dp.toPx())
                    val color = categoryColors.getOrElse(segment.categoryIndex) {
                        fallbackSegmentColor
                    }
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(barX, startY),
                        size = Size(barWidth, segmentHeight),
                        cornerRadius = CornerRadius((barWidth / 2f).coerceAtMost(8.dp.toPx())),
                    )
                }

                // Category labels and total durations below each bar.
                val categoryTop = plotBottom + 8.dp.toPx()
                categories.forEachIndexed { index, _ ->
                    val centerX = startX + index * (barWidth + barGap) + barWidth / 2f
                    val labelLayout = categoryLayouts[index]
                    drawText(
                        textLayoutResult = labelLayout,
                        topLeft = Offset(
                            x = centerX - labelLayout.size.width / 2f,
                            y = categoryTop,
                        ),
                    )
                    val durationLayout = durationLayouts[index]
                    drawText(
                        textLayoutResult = durationLayout,
                        topLeft = Offset(
                            x = centerX - durationLayout.size.width / 2f,
                            y = categoryTop + labelLayout.size.height + 2.dp.toPx(),
                        ),
                    )
                }
            }
        }
    }
}

private fun rememberTimelineTicks(
    start: Int,
    end: Int,
    interval: Int,
): List<Int> {
    if (end <= start) return listOf(start)
    val step = interval.coerceAtLeast(1)
    return buildList {
        var tick = start
        while (tick <= end) {
            add(tick)
            tick += step
        }
    }
}
