package com.openfit3.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openfit3.ui.chart.CHART_AXIS_INTERVALS
import com.openfit3.ui.chart.ChartValueFormatter
import com.openfit3.ui.chart.niceAxisScale
import com.openfit3.ui.chart.tickValues
import kotlin.math.roundToInt

/** A named data series rendered by [LineChart]. */
data class ChartSeries(
    val name: String,
    val color: Color,
    val values: List<Float>,
    val valueFormatter: ChartValueFormatter = ChartValueFormatter.Plain,
    /** Optional formatter for the value axis; defaults to [valueFormatter]. */
    val axisValueFormatter: ChartValueFormatter? = null,
)

/**
 * Line chart with time categories along the bottom x-axis.
 *
 * The first series is plotted against the left y-axis and an optional second series
 * against the right y-axis. Lines use smooth monotone curves with a soft area fill and
 * tap/drag selection shows a vertical guide and value tooltip.
 *
 * When [scrollable] is true the plot scrolls horizontally, initially positioned at the
 * newest data on the right. About [visiblePoints] points fit in the viewport, so older
 * points can be revealed by scrolling back. The value axes stay pinned while plotting.
 */
@OptIn(ExperimentalTextApi::class)
@Composable
fun LineChart(
    title: String,
    categories: List<String>,
    series: List<ChartSeries>,
    modifier: Modifier = Modifier,
    transparent: Boolean = false,
    showLegend: Boolean = false,
    scrollable: Boolean = false,
    visiblePoints: Int = 4,
) {
    val textMeasurer = rememberTextMeasurer()
    val valueBaseStyle = MaterialTheme.typography.labelSmall
    val categoryStyle = valueBaseStyle.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val markerInnerColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val emptyMessageStyle = MaterialTheme.typography.labelMedium.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val tooltipTextStyle = valueBaseStyle.copy(
        color = MaterialTheme.colorScheme.inverseOnSurface,
        fontWeight = FontWeight.SemiBold,
    )
    val tooltipBackground = MaterialTheme.colorScheme.inverseSurface
    val selectionGuideColor = MaterialTheme.colorScheme.onSurfaceVariant
    val leftSeries = series.getOrNull(0)
    val rightSeries = series.getOrNull(1)

    val leftMaxValue = leftSeries?.values
        ?.filter { it.isFinite() }
        ?.maxOrNull()
        ?.takeIf { it > 0f } ?: 0f
    val rightMaxValue = rightSeries?.values
        ?.filter { it.isFinite() }
        ?.maxOrNull()
        ?.takeIf { it > 0f } ?: 0f
    val leftScale = remember(leftMaxValue) { niceAxisScale(leftMaxValue) }
    val rightScale = remember(rightMaxValue) { niceAxisScale(rightMaxValue) }
    val leftMax = leftScale.max
    val rightMax = rightScale.max.takeIf { rightSeries != null }
    val leftAxisFormatter = leftSeries?.let { it.axisValueFormatter ?: it.valueFormatter }
    val rightAxisFormatter = rightSeries?.let { it.axisValueFormatter ?: it.valueFormatter }

    val leftTickLayouts = remember(
        leftSeries?.color,
        leftAxisFormatter,
        leftScale,
        valueBaseStyle,
        textMeasurer,
    ) {
        leftSeries?.let { chartSeries ->
            val axisStyle = valueBaseStyle.copy(color = chartSeries.color)
            leftScale.tickValues().map { value ->
                textMeasurer.measure(
                    leftAxisFormatter!!.format(value),
                    axisStyle,
                )
            }
        }.orEmpty()
    }
    val rightTickLayouts = remember(
        rightSeries?.color,
        rightAxisFormatter,
        rightScale,
        valueBaseStyle,
        textMeasurer,
    ) {
        rightSeries?.let { chartSeries ->
            val axisStyle = valueBaseStyle.copy(color = chartSeries.color)
            rightScale.tickValues().map { value ->
                textMeasurer.measure(
                    rightAxisFormatter!!.format(value),
                    axisStyle,
                )
            }
        }.orEmpty()
    }
    val categoryLayouts = remember(categories, categoryStyle, textMeasurer) {
        categories.map { textMeasurer.measure(it, categoryStyle) }
    }
    val emptyLayout = remember(emptyMessageStyle, textMeasurer) {
        textMeasurer.measure("No data yet", emptyMessageStyle)
    }

    val axisGap = 6.dp
    val tickLength = 4.dp
    val plotTopPadding = 10.dp
    val density = LocalDensity.current
    val leftAxisWidth: Dp = if (leftSeries != null) {
        with(density) {
            (leftTickLayouts.maxOfOrNull { it.size.width } ?: 0).toDp()
        } + axisGap
    } else {
        0.dp
    }
    val rightAxisWidth: Dp = if (rightSeries != null) {
        with(density) {
            (rightTickLayouts.maxOfOrNull { it.size.width } ?: 0).toDp()
        } + axisGap
    } else {
        0.dp
    }
    val categoryHeight = remember(categoryStyle, textMeasurer, density) {
        with(density) {
            textMeasurer.measure("Ag", categoryStyle).size.height.toDp()
        }
    }
    val bottomReserve = categoryHeight + tickLength + axisGap * 2
    val pointInset = if (scrollable) 14.dp else 0.dp

    val chartDescription = remember(title, categories, series) {
        buildString {
            append(title)
            append(" line chart with time on the x-axis. ")
            series.forEachIndexed { index, chartSeries ->
                if (index > 0) append(", ")
                append(chartSeries.name)
                append(": ")
                append(categories.zip(chartSeries.values).joinToString(", ") { (category, value) ->
                    "$category ${chartSeries.valueFormatter.format(value)}"
                })
            }
        }
    }

    ChartContainer(
        modifier = modifier,
        transparent = transparent,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (showLegend || series.size > 1) {
                ChartCaptionCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        series.forEach { chartSeries ->
                            ChartLegendItem(chartSeries.name, chartSeries.color)
                        }
                    }
                }
            }
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp),
            ) {
                val viewportPlotWidth = (maxWidth - leftAxisWidth - rightAxisWidth)
                    .coerceAtLeast(1.dp)
                val pointCount = categories.size
                val scrollState = rememberScrollState()
                val intervalCount = (visiblePoints.coerceAtLeast(2) - 1)
                val slotWidth = if (pointCount > 1) {
                    (viewportPlotWidth / intervalCount.toFloat())
                        .coerceAtLeast(48.dp)
                } else {
                    viewportPlotWidth
                }
                val contentWidth = if (scrollable && pointCount > 1) {
                    maxOf(
                        viewportPlotWidth,
                        slotWidth * (pointCount - 1).toFloat() + pointInset * 2,
                    )
                } else {
                    viewportPlotWidth
                }
                if (scrollable) {
                    LaunchedEffect(scrollState.maxValue) {
                        scrollState.scrollTo(scrollState.maxValue)
                    }
                }

                var selectedIndex by remember(categories) { mutableStateOf<Int?>(null) }
                LaunchedEffect(categories) { selectedIndex = null }
                val tooltipLayout: TextLayoutResult? = remember(
                    selectedIndex,
                    categories,
                    series,
                    tooltipTextStyle,
                    textMeasurer,
                ) {
                    val index = selectedIndex
                    if (index == null || index !in categories.indices) {
                        return@remember null
                    }
                    val text = buildString {
                        append(categories[index])
                        series.forEach { chartSeries ->
                            val value = chartSeries.values.getOrElse(index) { 0f }
                            append("\n")
                            append(chartSeries.name)
                            append(": ")
                            append(chartSeries.valueFormatter.format(value))
                        }
                    }
                    textMeasurer.measure(text, tooltipTextStyle)
                }

                Row(modifier = Modifier.fillMaxSize()) {
                    if (leftSeries != null) {
                        Canvas(
                            modifier = Modifier
                                .width(leftAxisWidth)
                                .fillMaxHeight(),
                        ) {
                            val plotTop = plotTopPadding.toPx()
                            val plotBottom = (size.height - bottomReserve.toPx())
                                .coerceAtLeast(plotTop + 1f)
                            val strokeWidth = 1.dp.toPx()
                            val gap = axisGap.toPx()
                            for (stepIndex in 0..CHART_AXIS_INTERVALS) {
                                val fraction = stepIndex / CHART_AXIS_INTERVALS.toFloat()
                                val y = plotBottom - fraction * (plotBottom - plotTop)
                                val layout = leftTickLayouts[stepIndex]
                                drawText(
                                    textLayoutResult = layout,
                                    topLeft = Offset(
                                        x = size.width - gap - layout.size.width,
                                        y = y - layout.size.height / 2f,
                                    ),
                                )
                            }
                            drawLine(
                                color = gridColor,
                                start = Offset(size.width - strokeWidth / 2f, plotTop),
                                end = Offset(size.width - strokeWidth / 2f, plotBottom),
                                strokeWidth = strokeWidth,
                            )
                        }
                    }
                    val plotModifier = if (scrollable) {
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .horizontalScroll(scrollState)
                    } else {
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    }
                    Box(modifier = plotModifier) {
                        Box(
                            modifier = Modifier
                                .width(contentWidth)
                                .fillMaxHeight()
                                .semantics { contentDescription = chartDescription }
                                .pointerInput(categories) {
                                    detectTapGestures { position ->
                                        if (categories.isEmpty()) return@detectTapGestures
                                        val insetPx = pointInset.toPx()
                                        val left = insetPx
                                        val right = (size.width - insetPx)
                                            .coerceAtLeast(left + 1f)
                                        val fraction = ((position.x - left) / (right - left))
                                            .coerceIn(0f, 1f)
                                        selectedIndex = if (categories.size == 1) {
                                            0
                                        } else {
                                            (fraction * (categories.size - 1))
                                                .roundToInt()
                                                .coerceIn(0, categories.lastIndex)
                                        }
                                    }
                                }
                                .then(
                                    if (!scrollable) {
                                        Modifier.pointerInput(categories) {
                                            detectHorizontalDragGestures { change, _ ->
                                                if (categories.isEmpty()) {
                                                    return@detectHorizontalDragGestures
                                                }
                                                change.consume()
                                                val insetPx = pointInset.toPx()
                                                val left = insetPx
                                                val right = (size.width - insetPx)
                                                    .coerceAtLeast(left + 1f)
                                                val fraction = ((change.position.x - left) /
                                                    (right - left)).coerceIn(0f, 1f)
                                                selectedIndex = if (categories.size == 1) {
                                                    0
                                                } else {
                                                    (fraction * (categories.size - 1))
                                                        .roundToInt()
                                                        .coerceIn(0, categories.lastIndex)
                                                }
                                            }
                                        }
                                    } else {
                                        Modifier
                                    },
                                )
                                .drawWithCache {
                                    val plotTop = plotTopPadding.toPx()
                                    val plotBottom = (size.height - bottomReserve.toPx())
                                        .coerceAtLeast(plotTop + 1f)
                                    val plotHeight = plotBottom - plotTop
                                    val strokeWidth = 1.dp.toPx()
                                    val inset = pointInset.toPx()
                                    val plotLeft = inset
                                    val plotRight = (size.width - inset)
                                        .coerceAtLeast(plotLeft + 1f)
                                    val plotWidth = plotRight - plotLeft
                                    val tickLengthPx = tickLength.toPx()
                                    val labelTop = plotBottom + tickLengthPx + axisGap.toPx()
                                    val gridLineColor = gridColor.copy(alpha = 0.35f)
                                    val pathStroke = Stroke(
                                        width = 2.5.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round,
                                    )
                                    val secondaryPathStroke = Stroke(
                                        width = 2.dp.toPx(),
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round,
                                    )
                                    val pointRadius = 4.5.dp.toPx()
                                    val pointInnerRadius = 2.7.dp.toPx()
                                    val haloRadius = 8.5.dp.toPx()
                                    val hasData = categories.isNotEmpty() &&
                                        series.any { chartSeries ->
                                            chartSeries.values.any { it.isFinite() && it != 0f }
                                        }

                                    fun xForIndex(index: Int): Float {
                                        if (categories.size == 1) {
                                            return plotLeft + plotWidth / 2f
                                        }
                                        return plotLeft +
                                            (index / (categories.size - 1f)) * plotWidth
                                    }

                                    fun yForFraction(fraction: Float): Float =
                                        plotBottom - fraction.coerceIn(0f, 1f) * plotHeight

                                    val gridYs = FloatArray(CHART_AXIS_INTERVALS + 1) { stepIndex ->
                                        yForFraction(stepIndex / CHART_AXIS_INTERVALS.toFloat())
                                    }
                                    val tickXs = FloatArray(categories.size) { index ->
                                        xForIndex(index)
                                    }
                                    val seriesGeometry = if (
                                        categories.isEmpty() || series.isEmpty() || !hasData
                                    ) {
                                        emptyList()
                                    } else {
                                        series.take(2).mapIndexedNotNull {
                                                seriesIndex, chartSeries ->
                                            val axisMax = if (seriesIndex == 0) {
                                                leftMax
                                            } else {
                                                rightMax ?: return@mapIndexedNotNull null
                                            }
                                            val points = categories.indices.map { index ->
                                                val value =
                                                    chartSeries.values.getOrElse(index) { 0f }
                                                val fraction =
                                                    (value / axisMax).coerceIn(0f, 1f)
                                                Offset(
                                                    x = tickXs[index],
                                                    y = yForFraction(fraction),
                                                )
                                            }
                                            val linePath = buildSmoothPath(points, plotTop, plotBottom)
                                            val areaPath = linePath?.let { smooth ->
                                                Path().apply {
                                                    addPath(smooth)
                                                    lineTo(points.last().x, plotBottom)
                                                    lineTo(points.first().x, plotBottom)
                                                    close()
                                                }
                                            }
                                            SeriesGeometry(
                                                color = chartSeries.color,
                                                points = points,
                                                linePath = linePath,
                                                areaPath = areaPath,
                                                secondary = seriesIndex > 0,
                                            )
                                        }
                                    }

                                    onDrawBehind {
                                        if (!hasData) {
                                            drawLine(
                                                color = gridLineColor,
                                                start = Offset(plotLeft, plotBottom),
                                                end = Offset(plotRight, plotBottom),
                                                strokeWidth = strokeWidth,
                                            )
                                            val message = emptyLayout
                                            drawText(
                                                textLayoutResult = message,
                                                topLeft = Offset(
                                                    x = (size.width - message.size.width) / 2f,
                                                    y = plotTop + (plotHeight - message.size.height) / 2f,
                                                ),
                                            )
                                            return@onDrawBehind
                                        }

                                        // Horizontal grid lines for the value axes.
                                        gridYs.forEach { y ->
                                            drawLine(
                                                color = gridLineColor,
                                                start = Offset(0f, y),
                                                end = Offset(size.width, y),
                                                strokeWidth = strokeWidth,
                                            )
                                        }

                                        // Bottom time axis.
                                        drawLine(
                                            color = gridColor,
                                            start = Offset(0f, plotBottom),
                                            end = Offset(size.width, plotBottom),
                                            strokeWidth = strokeWidth,
                                        )

                                        // Time labels and tick marks along the bottom x-axis.
                                        tickXs.forEachIndexed { index, x ->
                                            drawLine(
                                                color = gridColor,
                                                start = Offset(x, plotBottom),
                                                end = Offset(x, plotBottom + tickLengthPx),
                                                strokeWidth = strokeWidth,
                                            )
                                            val layout = categoryLayouts[index]
                                            val labelX = (x - layout.size.width / 2f)
                                                .coerceIn(
                                                    0f,
                                                    (size.width - layout.size.width)
                                                        .coerceAtLeast(0f),
                                                )
                                            drawText(
                                                textLayoutResult = layout,
                                                topLeft = Offset(x = labelX, y = labelTop),
                                            )
                                        }

                                        // Soft area fills underneath each series.
                                        seriesGeometry.forEach { geometry ->
                                            val area = geometry.areaPath ?: return@forEach
                                            val peakAlpha = if (geometry.secondary) 0.12f else 0.24f
                                            drawPath(
                                                path = area,
                                                brush = Brush.verticalGradient(
                                                    colors = listOf(
                                                        geometry.color.copy(alpha = peakAlpha),
                                                        geometry.color.copy(alpha = 0.01f),
                                                    ),
                                                    startY = plotTop,
                                                    endY = plotBottom,
                                                ),
                                            )
                                        }

                                        // Smooth line series plotted with time (x) against value (y).
                                        seriesGeometry.forEach { geometry ->
                                            val line = geometry.linePath ?: return@forEach
                                            drawPath(
                                                path = line,
                                                color = geometry.color,
                                                style = if (geometry.secondary) {
                                                    secondaryPathStroke
                                                } else {
                                                    pathStroke
                                                },
                                            )
                                        }

                                        // Markers: solid for the primary series, hollow for the
                                        // secondary, with a halo on the latest point.
                                        seriesGeometry.forEach { geometry ->
                                            val lastIndex = geometry.points.lastIndex
                                            geometry.points.forEachIndexed { index, point ->
                                                val isSelected = selectedIndex == index
                                                val isLatest = index == lastIndex
                                                if (isLatest || isSelected) {
                                                    drawCircle(
                                                        color = geometry.color.copy(alpha = 0.20f),
                                                        radius = if (isSelected) {
                                                            haloRadius + 1.dp.toPx()
                                                        } else {
                                                            haloRadius
                                                        },
                                                        center = point,
                                                    )
                                                }
                                                val radius = if (isSelected) {
                                                    pointRadius + 1.dp.toPx()
                                                } else {
                                                    pointRadius
                                                }
                                                if (geometry.secondary) {
                                                    drawCircle(
                                                        color = geometry.color,
                                                        radius = radius,
                                                        center = point,
                                                    )
                                                    drawCircle(
                                                        color = markerInnerColor,
                                                        radius = pointInnerRadius,
                                                        center = point,
                                                    )
                                                } else {
                                                    drawCircle(
                                                        color = markerInnerColor,
                                                        radius = radius,
                                                        center = point,
                                                    )
                                                    drawCircle(
                                                        color = geometry.color,
                                                        radius = pointInnerRadius,
                                                        center = point,
                                                    )
                                                }
                                            }
                                        }

                                        // Selection guide and tooltip.
                                        val index = selectedIndex
                                        val tooltip = tooltipLayout
                                        if (
                                            index != null && index in tickXs.indices &&
                                            tooltip != null
                                        ) {
                                            val x = tickXs[index]
                                            drawLine(
                                                color = selectionGuideColor.copy(alpha = 0.65f),
                                                start = Offset(x, plotTop),
                                                end = Offset(x, plotBottom),
                                                strokeWidth = 1.dp.toPx(),
                                                pathEffect = PathEffect.dashPathEffect(
                                                    floatArrayOf(
                                                        4.dp.toPx(),
                                                        4.dp.toPx(),
                                                    ),
                                                ),
                                            )
                                            val tooltipPadding = 8.dp.toPx()
                                            val tooltipMargin = 8.dp.toPx()
                                            val tooltipWidth =
                                                tooltip.size.width + tooltipPadding * 2
                                            val tooltipHeight =
                                                tooltip.size.height + tooltipPadding * 2
                                            val placeRight = x <= plotLeft + plotWidth / 2f
                                            val rawLeft = if (placeRight) {
                                                x + tooltipMargin
                                            } else {
                                                x - tooltipMargin - tooltipWidth
                                            }
                                            val maxLeft = (plotRight - tooltipWidth -
                                                tooltipMargin)
                                                .coerceAtLeast(plotLeft + tooltipMargin)
                                            val tooltipLeft = rawLeft.coerceIn(
                                                plotLeft + tooltipMargin,
                                                maxLeft,
                                            )
                                            val tooltipTop = (plotTop + tooltipMargin)
                                                .coerceAtMost(
                                                    (plotBottom - tooltipHeight - tooltipMargin)
                                                        .coerceAtLeast(plotTop + tooltipMargin),
                                                )
                                            drawRoundRect(
                                                color = tooltipBackground.copy(alpha = 0.94f),
                                                topLeft = Offset(tooltipLeft, tooltipTop),
                                                size = Size(tooltipWidth, tooltipHeight),
                                                cornerRadius = CornerRadius(10.dp.toPx()),
                                            )
                                            drawText(
                                                textLayoutResult = tooltip,
                                                topLeft = Offset(
                                                    tooltipLeft + tooltipPadding,
                                                    tooltipTop + tooltipPadding,
                                                ),
                                            )
                                        }
                                    }
                                },
                        )
                    }
                    if (rightSeries != null) {
                        Canvas(
                            modifier = Modifier
                                .width(rightAxisWidth)
                                .fillMaxHeight(),
                        ) {
                            val plotTop = plotTopPadding.toPx()
                            val plotBottom = (size.height - bottomReserve.toPx())
                                .coerceAtLeast(plotTop + 1f)
                            val strokeWidth = 1.dp.toPx()
                            val gap = axisGap.toPx()
                            for (stepIndex in 0..CHART_AXIS_INTERVALS) {
                                val fraction = stepIndex / CHART_AXIS_INTERVALS.toFloat()
                                val y = plotBottom - fraction * (plotBottom - plotTop)
                                val layout = rightTickLayouts[stepIndex]
                                drawText(
                                    textLayoutResult = layout,
                                    topLeft = Offset(
                                        x = gap,
                                        y = y - layout.size.height / 2f,
                                    ),
                                )
                            }
                            drawLine(
                                color = gridColor,
                                start = Offset(strokeWidth / 2f, plotTop),
                                end = Offset(strokeWidth / 2f, plotBottom),
                                strokeWidth = strokeWidth,
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class SeriesGeometry(
    val color: Color,
    val points: List<Offset>,
    val linePath: Path?,
    val areaPath: Path?,
    val secondary: Boolean,
)

/**
 * Builds a smooth monotone cubic path through [points], clamped to the plot's vertical range
 * so curves never overshoot below the baseline or above the chart.
 */
private fun buildSmoothPath(
    points: List<Offset>,
    plotTop: Float,
    plotBottom: Float,
): Path? {
    if (points.isEmpty()) return null
    val path = Path()
    path.moveTo(points.first().x, points.first().y)
    if (points.size == 1) return path

    val segmentCount = points.size - 1
    val dx = FloatArray(segmentCount) { index ->
        (points[index + 1].x - points[index].x).coerceAtLeast(0.0001f)
    }
    val secants = FloatArray(segmentCount) { index ->
        (points[index + 1].y - points[index].y) / dx[index]
    }
    val slopes = FloatArray(points.size)
    slopes[0] = secants[0]
    slopes[points.lastIndex] = secants.last()
    for (index in 1 until points.lastIndex) {
        val previous = secants[index - 1]
        val next = secants[index]
        slopes[index] = if (previous * next <= 0f) {
            0f
        } else {
            val h0 = dx[index - 1]
            val h1 = dx[index]
            val w1 = 2f * h1 + h0
            val w2 = h1 + 2f * h0
            (w1 + w2) / (w1 / previous + w2 / next)
        }
    }

    fun clampY(y: Float): Float = y.coerceIn(plotTop, plotBottom)

    for (index in 0 until segmentCount) {
        val start = points[index]
        val end = points[index + 1]
        val segmentWidth = dx[index]
        val control1 = Offset(
            x = start.x + segmentWidth / 3f,
            y = clampY(start.y + slopes[index] * segmentWidth / 3f),
        )
        val control2 = Offset(
            x = end.x - segmentWidth / 3f,
            y = clampY(end.y - slopes[index + 1] * segmentWidth / 3f),
        )
        path.cubicTo(
            control1.x,
            control1.y,
            control2.x,
            control2.y,
            end.x,
            end.y,
        )
    }
    return path
}
