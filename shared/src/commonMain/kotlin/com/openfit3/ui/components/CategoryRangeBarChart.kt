package com.openfit3.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openfit3.ui.chart.CHART_AXIS_INTERVALS
import com.openfit3.ui.chart.niceAxisScale
import com.openfit3.ui.chart.tickValues

/** One category's min..max range with an average marker. */
data class RangeBarPoint(
    val min: Float? = null,
    val average: Float? = null,
    val max: Float? = null,
)

/**
 * One category-aligned series rendered as floating range bars. [points] must align with the
 * chart's `categories` list (entries may be `null` when a category has no data).
 */
data class RangeBarSeries(
    val name: String,
    val color: Color,
    val points: List<RangeBarPoint?>,
    val axisTickFormatter: (Float) -> String,
    val valueFormatter: (RangeBarPoint) -> String,
    val detailFormatter: ((categoryIndex: Int, point: RangeBarPoint) -> String?)? = null,
)

/**
 * Generic category range bar chart. Supports one or two series sharing categories; the first
 * series drives the primary (left) axis, the optional second series uses the secondary
 * (right) axis. Each series renders a floating min..max bar with an average dot, and the
 * category with the highest primary average is highlighted.
 */
@OptIn(ExperimentalTextApi::class)
@Composable
fun CategoryRangeBarChart(
    categories: List<String>,
    series: List<RangeBarSeries>,
    chartDescription: String,
    modifier: Modifier = Modifier,
    transparent: Boolean = true,
    primaryCaptionLabel: String = "Highest",
    secondaryCaptionLabel: String = "Lowest",
    footerLabel: String? = null,
    highlightPeak: Boolean = true,
    height: Dp = 220.dp,
) {
    if (series.isEmpty()) return
    require(series.size <= 2) { "CategoryRangeBarChart supports at most two series" }
    val primary = series.first()
    val secondary = series.getOrNull(1)
    val textMeasurer = rememberTextMeasurer()
    val subtitleStyle = MaterialTheme.typography.labelMedium.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val axisStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val averageMarkerColor = MaterialTheme.colorScheme.surface
    val peakBandColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
    val emptyStyle = MaterialTheme.typography.labelMedium.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val emptyLayout = remember(emptyStyle, textMeasurer) {
        textMeasurer.measure("No data yet", emptyStyle)
    }

    val primaryAverageIndices = remember(primary.points) {
        primary.points.mapIndexedNotNull { index, point ->
            if (point?.average != null) index to point.average else null
        }
    }
    val peakIndex = remember(primaryAverageIndices) {
        primaryAverageIndices.maxByOrNull { it.second }?.first
    }
    val lowIndex = remember(primaryAverageIndices) {
        primaryAverageIndices.minByOrNull { it.second }?.first
    }

    fun scaleFor(rangeSeries: RangeBarSeries) = niceAxisScale(
        rangeSeries.points.mapNotNull { it?.max ?: it?.average }.maxOrNull() ?: 0f,
    )

    val primaryScale = remember(primary) { scaleFor(primary) }
    val secondaryScale = remember(secondary) { secondary?.let { scaleFor(it) } }
    val primaryTickLayouts = remember(primaryScale, primary, axisStyle, textMeasurer) {
        primaryScale.tickValues().map { value ->
            textMeasurer.measure(
                primary.axisTickFormatter(value),
                axisStyle.copy(color = primary.color),
            )
        }
    }
    val secondaryTickLayouts = remember(secondaryScale, secondary, axisStyle, textMeasurer) {
        if (secondary == null || secondaryScale == null) {
            emptyList()
        } else {
            secondaryScale.tickValues().map { value ->
                textMeasurer.measure(
                    secondary.axisTickFormatter(value),
                    axisStyle.copy(color = secondary.color),
                )
            }
        }
    }
    val categoryLayouts = remember(categories, axisStyle, textMeasurer) {
        categories.map { textMeasurer.measure(it, axisStyle) }
    }

    ChartContainer(
        modifier = modifier,
        transparent = transparent,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (peakIndex != null) {
                val peakPoint = primary.points.getOrNull(peakIndex)
                val lowPoint = lowIndex?.let { primary.points.getOrNull(it) }
                ChartCaptionCard {
                    if (peakPoint != null) {
                        ChartStatRow(
                            label = primaryCaptionLabel,
                            prominent = categories.getOrElse(peakIndex) { "" },
                            value = primary.valueFormatter(peakPoint),
                            detail = primary.detailFormatter?.invoke(peakIndex, peakPoint),
                        )
                    }
                    if (lowIndex != null && lowIndex != peakIndex && lowPoint != null) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
                        )
                        ChartStatRow(
                            label = secondaryCaptionLabel,
                            prominent = categories.getOrElse(lowIndex) { "" },
                            value = primary.valueFormatter(lowPoint),
                            detail = primary.detailFormatter?.invoke(lowIndex, lowPoint),
                        )
                    }
                }
                if (series.size > 1 || footerLabel != null) {
                    ChartCaptionCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                series.forEach { ChartLegendItem(it.name, it.color) }
                            }
                            if (footerLabel != null) {
                                Text(text = footerLabel, style = subtitleStyle)
                            }
                        }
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
                    primaryTickLayouts.maxOfOrNull { it.size.width }?.toFloat() ?: 0f
                val rightLabelWidth =
                    secondaryTickLayouts.maxOfOrNull { it.size.width }?.toFloat() ?: 0f
                val labelGap = 8.dp.toPx()
                val plotLeft = leftLabelWidth + labelGap
                val plotRight = size.width - rightLabelWidth -
                    if (secondary != null) labelGap else 2.dp.toPx()
                val plotTop = 6.dp.toPx()
                val categoryLabelHeight = categoryLayouts.firstOrNull()?.size?.height ?: 0
                val plotBottom = size.height - (categoryLabelHeight + 12.dp.toPx())
                if (plotRight <= plotLeft || plotBottom <= plotTop) return@Canvas
                val plotWidth = plotRight - plotLeft
                val plotHeight = plotBottom - plotTop

                for (stepIndex in 0..CHART_AXIS_INTERVALS) {
                    val fraction = stepIndex / CHART_AXIS_INTERVALS.toFloat()
                    val y = plotBottom - fraction * plotHeight
                    drawLine(
                        color = gridColor.copy(alpha = 0.35f),
                        start = Offset(plotLeft, y),
                        end = Offset(plotRight, y),
                        strokeWidth = 1.dp.toPx(),
                    )
                    val leftLayout = primaryTickLayouts[stepIndex]
                    drawText(
                        textLayoutResult = leftLayout,
                        topLeft = Offset(
                            x = leftLabelWidth - leftLayout.size.width,
                            y = y - leftLayout.size.height / 2f,
                        ),
                    )
                    secondaryTickLayouts.getOrNull(stepIndex)?.let { rightLayout ->
                        drawText(
                            textLayoutResult = rightLayout,
                            topLeft = Offset(
                                x = plotRight + labelGap,
                                y = y - rightLayout.size.height / 2f,
                            ),
                        )
                    }
                }

                if (peakIndex == null) {
                    drawText(
                        textLayoutResult = emptyLayout,
                        topLeft = Offset(
                            x = (size.width - emptyLayout.size.width) / 2f,
                            y = plotTop + (plotHeight - emptyLayout.size.height) / 2f,
                        ),
                    )
                    return@Canvas
                }

                val categoryCount = categories.size.coerceAtLeast(1)
                val groupWidth = plotWidth / categoryCount
                val innerGap = 2.dp.toPx()
                val groupPadding = (groupWidth * 0.14f).coerceAtMost(8.dp.toPx())
                val barCount = series.size
                val barWidth = ((
                    groupWidth - groupPadding * 2f - innerGap * (barCount - 1)
                    ) / barCount).coerceAtLeast(2.dp.toPx())
                val pairWidth = barWidth * barCount + innerGap * (barCount - 1)
                val corner = CornerRadius((barWidth * 0.45f).coerceAtMost(4.dp.toPx()))
                val minBarHeight = (barWidth * 0.8f).coerceAtLeast(2.dp.toPx())
                val scaleMaxima = listOfNotNull(primaryScale, secondaryScale).map { it.max }.toTypedArray()

                fun yForFraction(fraction: Float): Float =
                    plotBottom - fraction.coerceIn(0f, 1f) * plotHeight

                for (categoryIndex in 0 until categoryCount) {
                    val groupLeft = plotLeft + categoryIndex * groupWidth
                    val pairLeft = groupLeft + (groupWidth - pairWidth) / 2f
                    val isPeak = highlightPeak && peakIndex == categoryIndex
                    if (isPeak) {
                        drawRoundRect(
                            color = peakBandColor,
                            topLeft = Offset(groupLeft + 1.dp.toPx(), plotTop),
                            size = Size(
                                (groupWidth - 2.dp.toPx()).coerceAtLeast(1f),
                                plotHeight,
                            ),
                            cornerRadius = CornerRadius(6.dp.toPx()),
                        )
                    }

                    val labelLayout = categoryLayouts.getOrNull(categoryIndex)
                    if (labelLayout != null) {
                        val labelX = groupLeft + (groupWidth - labelLayout.size.width) / 2f
                        drawText(
                            textLayoutResult = labelLayout,
                            topLeft = Offset(
                                x = labelX.coerceIn(
                                    0f,
                                    (size.width - labelLayout.size.width).coerceAtLeast(0f),
                                ),
                                y = plotBottom + 8.dp.toPx(),
                            ),
                        )
                    }

                    series.forEachIndexed { seriesIndex, rangeSeries ->
                        val barX = pairLeft + seriesIndex * (barWidth + innerGap)
                        drawRoundRect(
                            color = trackColor.copy(alpha = 0.28f),
                            topLeft = Offset(barX, plotTop),
                            size = Size(barWidth, plotHeight),
                            cornerRadius = corner,
                        )
                        val point = rangeSeries.points.getOrNull(categoryIndex) ?: return@forEachIndexed
                        val average = point.average ?: return@forEachIndexed
                        val scaleMax = scaleMaxima[seriesIndex]
                        if (scaleMax <= 0f) return@forEachIndexed
                        val low = (point.min ?: average).coerceAtMost(average)
                        val high = (point.max ?: average).coerceAtLeast(average)
                        val lowFraction = (low / scaleMax).coerceIn(0f, 1f)
                        val highFraction = (high / scaleMax).coerceIn(0f, 1f)
                        val rawTop = yForFraction(highFraction)
                        val rawBottom = yForFraction(lowFraction)
                        val barHeight = (rawBottom - rawTop).coerceAtLeast(minBarHeight)
                        val barTop = (rawBottom - barHeight).coerceAtLeast(plotTop)
                        val averageFraction = (average / scaleMax).coerceIn(0f, 1f)
                        val averageY = yForFraction(averageFraction)
                        val color = if (isPeak) {
                            rangeSeries.color
                        } else {
                            rangeSeries.color.copy(alpha = 0.35f + 0.45f * averageFraction)
                        }
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(barX, barTop),
                            size = Size(barWidth, barHeight),
                            cornerRadius = corner,
                        )
                        drawCircle(
                            color = averageMarkerColor,
                            radius = (barWidth * 0.26f).coerceAtLeast(1.5f.dp.toPx()),
                            center = Offset(barX + barWidth / 2f, averageY),
                        )
                    }
                }
            }
        }
    }
}
