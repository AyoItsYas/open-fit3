package com.openfit3.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.openfit3.health.ActivityBucket
import com.openfit3.health.ActivityPeriod
import com.openfit3.ui.format.HealthMetricFormat
import com.openfit3.ui.format.HealthMetricType
import com.openfit3.health.HealthSummary
import com.openfit3.health.HeartRateHourPoint
import com.openfit3.health.HeartRatePoint
import com.openfit3.health.HeartRateSummary
import com.openfit3.health.SleepPeriod
import com.openfit3.health.SleepSchedule
import com.openfit3.health.SleepStageSegment
import com.openfit3.health.StressHourPoint
import com.openfit3.health.StressReading
import com.openfit3.health.StressSummary
import com.openfit3.health.WeekdayActivityPoint
import com.openfit3.ui.theme.OpenFitTheme
import com.openfit3.ui.theme.ThemeMode
import com.openfit3.ui.chart.ChartValueFormatter
import com.openfit3.ui.chart.formatDistanceAxis
import com.openfit3.ui.chart.formatDistanceValue
import com.openfit3.ui.chart.formatHeartRateValue
import com.openfit3.ui.chart.formatSleepDurationValue
import com.openfit3.ui.chart.formatStepsValue
import com.openfit3.ui.components.ChartSeries
import com.openfit3.ui.components.ChartToggleContainer
import com.openfit3.ui.components.LineChart
import com.openfit3.ui.components.ProgressMetricTile
import com.openfit3.ui.components.TimelineBarChart
import com.openfit3.ui.components.TimelineSegment
import com.openfit3.health.metrics.HealthMetrics
import com.openfit3.ui.chart.HEART_RATE_CENTER_BPM
import com.openfit3.ui.chart.HEART_RATE_MIN_BPM
import com.openfit3.ui.chart.logarithmicHeartRateFraction
import com.openfit3.ui.chart.niceAxisScale
import com.openfit3.ui.chart.stressScoreFraction
import com.openfit3.ui.chart.weekdayActivityDetailParts
import com.openfit3.ui.components.CategoryRangeBarChart
import com.openfit3.ui.components.ChartCaptionCard
import com.openfit3.ui.components.ChartContainer
import com.openfit3.ui.components.GaugeSegment
import com.openfit3.ui.components.HourlyRangeBarChart
import com.openfit3.ui.components.HourlyRangePoint
import com.openfit3.ui.components.RangeBarPoint
import com.openfit3.ui.components.RangeBarSeries
import com.openfit3.ui.components.SegmentedGaugeChart
import com.openfit3.ui.components.TimelineChartPoint
import com.openfit3.ui.components.TimelineZoneBand
import com.openfit3.ui.components.ZoneTimelineChart
import com.openfit3.ui.format.formatClockTime
import com.openfit3.ui.format.formatCompactMinuteOfDay
import com.openfit3.ui.format.formatWeekdayName
import kotlin.math.roundToInt
import kotlin.math.sqrt

private val SleepAccent = Color(HealthMetricType.SLEEP.accentArgb)
private val HeartRateChartColor = Color(0xFFFF5A36)
private val StepsChartColor = Color(0xFF43A047)
private val DistanceChartColor = Color(0xFF1E88E5)

private val SleepCategories = listOf("Awake", "REM", "Light", "Deep")

private val SleepStageColors = listOf(
    Color(0xFFFFB74D), // Awake
    Color(0xFF9575CD), // REM
    Color(0xFF4FC3F7), // Light
    Color(0xFF3949AB), // Deep
)

private val ActivityChartTabs = listOf("Today", "Daily", "Weekly", "Monthly")

private val SleepChartTabs = listOf("Previous", "Daily", "Weekly", "Monthly")

@Composable
fun HealthScreen(
    summary: HealthSummary?,
    onOpenSleep: () -> Unit = {},
) {
    val displaySummary = summary ?: HealthSummary()
    HealthScreenContent(
        summary = displaySummary,
        onOpenSleep = onOpenSleep,
        showNoDataMessage = summary != null && !displaySummary.hasData,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HealthScreenContent(
    summary: HealthSummary,
    onOpenSleep: () -> Unit,
    showNoDataMessage: Boolean = !summary.hasData,
) {
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                expandedHeight = 56.dp,
                title = {
                    Text(
                        text = "Health",
                        fontWeight = FontWeight.Bold,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showNoDataMessage) {
                item(key = "no-data", contentType = "message") {
                    Text(
                        text = "No watch health data yet. Sync your Fit3 to see today's activity.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item(key = "steps-distance", contentType = "tile-row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val steps = HealthMetricFormat.formatMetric(HealthMetricType.STEPS, summary)
                    ProgressMetricTile(
                        title = steps.title,
                        value = steps.value,
                        goal = steps.goal,
                        progress = steps.progress,
                        accentColor = Color(steps.accentArgb),
                        modifier = Modifier
                            .weight(1f)
                            .height(100.dp),
                    )
                    val distance = HealthMetricFormat.formatMetric(
                        HealthMetricType.DISTANCE,
                        summary,
                    )
                    ProgressMetricTile(
                        title = distance.title,
                        value = distance.value,
                        goal = distance.goal,
                        progress = distance.progress,
                        accentColor = Color(distance.accentArgb),
                        modifier = Modifier
                            .weight(1f)
                            .height(100.dp),
                    )
                }
            }

            item(key = "calories-water", contentType = "tile-row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val calories = HealthMetricFormat.formatMetric(
                        HealthMetricType.CALORIES,
                        summary,
                    )
                    ProgressMetricTile(
                        title = calories.title,
                        value = calories.value,
                        progress = calories.progress,
                        accentColor = Color(calories.accentArgb),
                        supportingText = calories.supportingText,
                        modifier = Modifier
                            .weight(1f)
                            .height(112.dp),
                    )
                    val water = HealthMetricFormat.formatMetric(HealthMetricType.WATER, summary)
                    ProgressMetricTile(
                        title = water.title,
                        value = water.value,
                        progress = water.progress,
                        accentColor = Color(water.accentArgb),
                        supportingText = water.supportingText,
                        modifier = Modifier
                            .weight(1f)
                            .height(112.dp),
                    )
                }
            }

            item(key = "stress-sleep", contentType = "tile-row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val stress = HealthMetricFormat.formatMetric(
                        HealthMetricType.STRESS,
                        summary,
                    )
                    ProgressMetricTile(
                        title = stress.title,
                        value = stress.value,
                        progress = stress.progress,
                        accentColor = Color(stress.accentArgb),
                        supportingText = stress.supportingText,
                        modifier = Modifier
                            .weight(1f)
                            .height(112.dp),
                    )
                    val sleep = HealthMetricFormat.formatMetric(HealthMetricType.SLEEP, summary)
                    ProgressMetricTile(
                        title = sleep.title,
                        value = sleep.value,
                        accentColor = Color(sleep.accentArgb),
                        supportingText = sleep.supportingText,
                        modifier = Modifier
                            .weight(1f)
                            .height(112.dp)
                            .clickable(onClick = onOpenSleep),
                    )
                }
            }

            item(key = "heart-rate-spo2", contentType = "tile-row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val heartRate = HealthMetricFormat.formatMetric(
                        HealthMetricType.HEART_RATE,
                        summary,
                    )
                    ProgressMetricTile(
                        title = heartRate.title,
                        value = heartRate.value,
                        progress = heartRate.progress,
                        accentColor = Color(heartRate.accentArgb),
                        supportingText = heartRate.supportingText,
                        modifier = Modifier
                            .weight(1f)
                            .height(112.dp),
                    )
                    val bloodOxygen = HealthMetricFormat.formatMetric(
                        HealthMetricType.BLOOD_OXYGEN,
                        summary,
                    )
                    ProgressMetricTile(
                        title = bloodOxygen.title,
                        value = bloodOxygen.value,
                        progress = bloodOxygen.progress,
                        accentColor = Color(bloodOxygen.accentArgb),
                        supportingText = bloodOxygen.supportingText,
                        modifier = Modifier
                            .weight(1f)
                            .height(112.dp),
                    )
                }
            }

            item(key = "activity-day-of-week", contentType = "chart") {
                WeekdayActivityChart(
                    points = summary.weekdayActivity,
                    modifier = Modifier.fillMaxWidth(),
                    transparent = true,
                )
            }

            item(key = "activity-chart", contentType = "chart") {
                ChartToggleContainer(
                    tabs = ActivityChartTabs,
                    modifier = Modifier.fillMaxWidth(),
                    legend = listOf(
                        "Steps" to StepsChartColor,
                        "Distance" to DistanceChartColor,
                    ),
                ) { selectedIndex ->
                    when (selectedIndex) {
                        0 -> StepsDistanceLineChart(
                            title = "Steps & Distance",
                            categories = summary.activity.map { it.timeLabel },
                            steps = summary.activity.map { it.steps },
                            distancesKm = summary.activity.map { it.distanceKm },
                        )
                        1 -> StepsDistanceLineChart(
                            title = "Steps & Distance · 5 Days",
                            categories = summary.dailyActivity.map { it.label },
                            steps = summary.dailyActivity.map { it.steps },
                            distancesKm = summary.dailyActivity.map { it.distanceKm },
                        )
                        2 -> StepsDistanceLineChart(
                            title = "Steps & Distance · Weekly",
                            categories = summary.weeklyActivity.map { it.label },
                            steps = summary.weeklyActivity.map { it.steps },
                            distancesKm = summary.weeklyActivity.map { it.distanceKm },
                            scrollable = true,
                        )
                        else -> StepsDistanceLineChart(
                            title = "Steps & Distance · Monthly",
                            categories = summary.monthlyActivity.map { it.label },
                            steps = summary.monthlyActivity.map { it.steps },
                            distancesKm = summary.monthlyActivity.map { it.distanceKm },
                            scrollable = true,
                        )
                    }
                }
            }

            item(key = "heart-rate-time-of-day", contentType = "chart") {
                HourlyHeartRateChart(
                    points = summary.weeklyHeartRateByHour,
                    modifier = Modifier.fillMaxWidth(),
                    transparent = true,
                )
            }

            item(key = "heart-rate-chart", contentType = "chart") {
                ChartToggleContainer(
                    tabs = ActivityChartTabs,
                    modifier = Modifier.fillMaxWidth(),
                    legend = listOf("Heart Rate" to HeartRateChartColor),
                ) { selectedIndex ->
                    when (selectedIndex) {
                        0 -> HeartRateLineChart(
                            title = "Heart Rate",
                            points = summary.hourlyHeartRate,
                        )
                        1 -> HeartRateLineChart(
                            title = "Heart Rate · 5 Days",
                            points = summary.dailyHeartRate,
                        )
                        2 -> HeartRateLineChart(
                            title = "Heart Rate · Weekly",
                            points = summary.weeklyHeartRate,
                            scrollable = true,
                        )
                        else -> HeartRateLineChart(
                            title = "Heart Rate · Monthly",
                            points = summary.monthlyHeartRate,
                            scrollable = true,
                        )
                    }
                }
            }

            item(key = "sleep-chart", contentType = "chart") {
                ChartToggleContainer(
                    tabs = SleepChartTabs,
                    modifier = Modifier.fillMaxWidth(),
                    legend = listOf("Sleep" to SleepAccent),
                ) { selectedIndex ->
                    when (selectedIndex) {
                        0 -> {
                            if (summary.sleepSegments.isNotEmpty()) {
                                TimelineBarChart(
                                    title = "Sleep",
                                    categories = SleepCategories,
                                    categoryColors = SleepStageColors,
                                    segments = summary.sleepSegments.map {
                                        TimelineSegment(
                                            categoryIndex = it.categoryIndex,
                                            startMinutes = it.startMinutes,
                                            endMinutes = it.endMinutes,
                                        )
                                    },
                                    timelineStart = summary.sleepTimelineStart,
                                    timelineEnd = summary.sleepTimelineEnd,
                                    modifier = Modifier.fillMaxWidth(),
                                    transparent = true,
                                )
                            } else if (summary.sleepTimelineEnd > summary.sleepTimelineStart) {
                                // Stage-less episode (the watch only recorded sleep state, not stages):
                                // render the night as a single "Asleep" band over its actual window.
                                TimelineBarChart(
                                    title = "Sleep",
                                    categories = listOf("Asleep"),
                                    categoryColors = listOf(SleepAccent),
                                    segments = listOf(
                                        TimelineSegment(
                                            categoryIndex = 0,
                                            startMinutes = summary.sleepTimelineStart,
                                            endMinutes = summary.sleepTimelineEnd,
                                        ),
                                    ),
                                    timelineStart = summary.sleepTimelineStart,
                                    timelineEnd = summary.sleepTimelineEnd,
                                    modifier = Modifier.fillMaxWidth(),
                                    transparent = true,
                                )
                            } else {
                                // Keep the chart's footprint reserved while loading or when no
                                // sleep has been recorded yet so the page does not jump in height.
                                TimelineBarChart(
                                    title = "Sleep",
                                    categories = emptyList(),
                                    categoryColors = emptyList(),
                                    segments = emptyList(),
                                    timelineStart = 0,
                                    timelineEnd = 0,
                                    modifier = Modifier.fillMaxWidth(),
                                    transparent = true,
                                )
                            }
                        }
                        1 -> SleepDurationLineChart(
                            title = "Sleep Duration · 5 Days",
                            periods = summary.dailySleep,
                        )
                        2 -> SleepDurationLineChart(
                            title = "Sleep Duration · Weekly",
                            periods = summary.weeklySleep,
                            scrollable = true,
                        )
                        else -> SleepDurationLineChart(
                            title = "Sleep Duration · Monthly",
                            periods = summary.monthlySleep,
                            scrollable = true,
                        )
                    }
                }
            }

            item(key = "stress-time-of-day", contentType = "chart") {
                HourlyStressChart(
                    points = summary.weeklyStressByHour,
                    modifier = Modifier.fillMaxWidth(),
                    transparent = true,
                )
            }

            item(key = "stress-chart", contentType = "chart") {
                val stress = summary.stress
                if (stress != null) {
                    StressChart(
                        summary = stress,
                        modifier = Modifier.fillMaxWidth(),
                        transparent = true,
                    )
                }
            }
        }
    }
}

@Composable
private fun StepsDistanceLineChart(
    title: String,
    categories: List<String>,
    steps: List<Int>,
    distancesKm: List<Float>,
    scrollable: Boolean = false,
) {
    LineChart(
        title = title,
        categories = categories,
        series = listOf(
            ChartSeries(
                name = "Steps",
                color = StepsChartColor,
                values = steps.map { it.toFloat() },
                valueFormatter = ChartValueFormatter(::formatStepsValue),
            ),
            ChartSeries(
                name = "Distance",
                color = DistanceChartColor,
                values = distancesKm,
                valueFormatter = ChartValueFormatter(::formatDistanceValue),
                axisValueFormatter = ChartValueFormatter(::formatDistanceAxis),
            ),
        ),
        modifier = Modifier.fillMaxWidth(),
        transparent = true,
        showLegend = true,
        scrollable = scrollable,
        visiblePoints = 4,
    )
}

@Composable
private fun HeartRateLineChart(
    title: String,
    points: List<HeartRatePoint>,
    scrollable: Boolean = false,
) {
    LineChart(
        title = title,
        categories = points.map { it.label },
        series = listOf(
            ChartSeries(
                name = "Heart Rate",
                color = HeartRateChartColor,
                values = points.map { it.bpm.toFloat() },
                valueFormatter = ChartValueFormatter(::formatHeartRateValue),
            ),
        ),
        modifier = Modifier.fillMaxWidth(),
        transparent = true,
        scrollable = scrollable,
        visiblePoints = 4,
    )
}

@Composable
private fun SleepDurationLineChart(
    title: String,
    periods: List<SleepPeriod>,
    scrollable: Boolean = false,
) {
    LineChart(
        title = title,
        categories = periods.map { it.label },
        series = listOf(
            ChartSeries(
                name = "Sleep",
                color = SleepAccent,
                values = periods.map { it.minutes.toFloat() },
                valueFormatter = ChartValueFormatter(::formatSleepDurationValue),
            ),
        ),
        modifier = Modifier.fillMaxWidth(),
        transparent = true,
        scrollable = scrollable,
        visiblePoints = 4,
    )
}

private val HeartRateBarColor = Color(0xFFFF7043)
private val HeartRatePeakColor = Color(0xFFFF3D2E)
private val StressBarColor = Color(0xFF9C6BFF)
private val StressPeakColor = Color(0xFFFF4D6D)


private val StressZoneColors = listOf(
    Color(0xFF43A047), // Relaxed: 0-29
    Color(0xFFFBC02D), // Normal: 30-59
    Color(0xFFFB8C00), // High: 60-79
    Color(0xFFE53935), // Very high: 80-100
)
private val StressZoneStarts = listOf(0, 30, 60, 80)

private fun stressZoneColor(value: Int): Color =
    StressZoneColors[HealthMetrics.stressZoneIndex(value)]

/** Heart-rate adapter over the generic [HourlyRangeBarChart]. */
@Composable
private fun HourlyHeartRateChart(
    points: List<HeartRateHourPoint>,
    modifier: Modifier = Modifier,
    transparent: Boolean = true,
) {
    val highestBpm = remember(points) {
        points.mapNotNull { it.maxBpm ?: it.averageBpm }.maxOrNull() ?: 0
    }
    val axisMax = remember(highestBpm) {
        niceAxisScale(maxOf(highestBpm.toFloat(), HEART_RATE_CENTER_BPM + 20f)).max
    }
    val tickValues = remember(axisMax) {
        val upperMid = ((sqrt(HEART_RATE_CENTER_BPM * axisMax) / 5f).roundToInt() * 5).toFloat()
            .coerceIn(HEART_RATE_CENTER_BPM + 10f, axisMax - 10f)
        listOf(
            HEART_RATE_MIN_BPM,
            sqrt(HEART_RATE_MIN_BPM * HEART_RATE_CENTER_BPM).roundToInt().toFloat(),
            HEART_RATE_CENTER_BPM,
            upperMid,
            axisMax,
        )
    }
    val datums = remember(points) {
        points.map {
            HourlyRangePoint(
                hour = it.hour,
                average = it.averageBpm,
                min = it.minBpm,
                max = it.maxBpm,
            )
        }
    }
    val chartDescription = remember(points) {
        val peak = points
            .filter { it.averageBpm != null }
            .maxByOrNull { it.maxBpm ?: it.averageBpm ?: Int.MIN_VALUE }
        val low = points
            .filter { it.averageBpm != null }
            .minByOrNull { it.minBpm ?: it.averageBpm ?: Int.MAX_VALUE }
        buildString {
            append("Heart rate by time of day over the last 7 days. ")
            append(
                "Vertical scale is logarithmic around ${HEART_RATE_CENTER_BPM.roundToInt()} bpm " +
                    "with a ${HEART_RATE_MIN_BPM.roundToInt()} bpm floor. ",
            )
            if (peak != null) {
                append(
                    "Highest around ${formatClockTime(peak.hour * 60)} at " +
                        "${peak.maxBpm ?: peak.averageBpm} bpm. ",
                )
            }
            if (low != null && low.hour != peak?.hour) {
                append(
                    "Lowest around ${formatClockTime(low.hour * 60)} at " +
                        "${low.minBpm ?: low.averageBpm} bpm. ",
                )
            }
            append(
                points
                    .filter { it.averageBpm != null }
                    .joinToString(", ") { point ->
                        val lower = point.minBpm ?: point.averageBpm
                        val upper = point.maxBpm ?: point.averageBpm
                        "${formatClockTime(point.hour * 60)} average ${point.averageBpm} bpm, " +
                            "range $lower to $upper bpm"
                    },
            )
        }
    }

    HourlyRangeBarChart(
        points = datums,
        tickValues = tickValues,
        tickLabel = { value -> value.roundToInt().toString() },
        fractionForValue = { value -> logarithmicHeartRateFraction(value, axisMax) },
        barColor = HeartRateBarColor,
        peakColor = HeartRatePeakColor,
        peakLabel = "Highest",
        lowLabel = "Lowest",
        unitSuffix = " bpm",
        detail = { peak ->
            val average = peak.average
            val lower = peak.min
            val upper = peak.max
            if (average != null && lower != null && upper != null) {
                "Avg $average · Range $lower–$upper bpm"
            } else {
                null
            }
        },
        chartDescription = chartDescription,
        modifier = modifier,
        transparent = transparent,
        emphasizedTick = HEART_RATE_CENTER_BPM,
    )
}

/** Stress adapter over the generic [HourlyRangeBarChart]. */
@Composable
private fun HourlyStressChart(
    points: List<StressHourPoint>,
    modifier: Modifier = Modifier,
    transparent: Boolean = true,
) {
    val datums = remember(points) {
        points.map {
            HourlyRangePoint(
                hour = it.hour,
                average = it.average,
                min = it.min,
                max = it.max,
            )
        }
    }
    val tickValues = remember { listOf(0f, 25f, 50f, 75f, 100f) }
    val chartDescription = remember(points) {
        val peak = points
            .filter { it.average != null }
            .maxByOrNull { it.max ?: it.average ?: Int.MIN_VALUE }
        val low = points
            .filter { it.average != null }
            .minByOrNull { it.min ?: it.average ?: Int.MAX_VALUE }
        buildString {
            append("Stress by time of day over the last 7 days. ")
            if (peak != null) {
                append(
                    "Highest around ${formatClockTime(peak.hour * 60)} at " +
                        "${peak.max ?: peak.average}. ",
                )
            }
            if (low != null && low.hour != peak?.hour) {
                append(
                    "Lowest around ${formatClockTime(low.hour * 60)} at " +
                        "${low.min ?: low.average}. ",
                )
            }
            append(
                points
                    .filter { it.average != null }
                    .joinToString(", ") { point ->
                        val lower = point.min ?: point.average
                        val upper = point.max ?: point.average
                        "${formatClockTime(point.hour * 60)} average ${point.average}, " +
                            "range $lower to $upper"
                    },
            )
        }
    }

    HourlyRangeBarChart(
        points = datums,
        tickValues = tickValues,
        tickLabel = { value -> value.roundToInt().toString() },
        fractionForValue = ::stressScoreFraction,
        barColor = StressBarColor,
        peakColor = StressPeakColor,
        peakLabel = "Highest stress",
        lowLabel = "Lowest stress",
        detail = { peak ->
            val average = peak.average
            val lower = peak.min
            val upper = peak.max
            if (average != null && lower != null && upper != null) {
                "Avg $average · Range $lower–$upper"
            } else {
                null
            }
        },
        chartDescription = chartDescription,
        modifier = modifier,
        transparent = transparent,
        emphasizedTick = 50f,
    )
}

/** Weekday activity adapter reshaping [WeekdayActivityPoint]s for [CategoryRangeBarChart]. */
@Composable
private fun WeekdayActivityChart(
    points: List<WeekdayActivityPoint>,
    modifier: Modifier = Modifier,
    transparent: Boolean = true,
) {
    val byDay = remember(points) { points.associateBy { it.dayIndex } }
    val categories = remember(points) {
        (0 until 7).map { index ->
            byDay[index]?.label ?: formatWeekdayName(index)
        }
    }
    val primaryPoints = remember(byDay) {
        (0 until 7).map { index ->
            byDay[index]?.let { point ->
                RangeBarPoint(
                    min = point.minSteps?.toFloat(),
                    average = point.averageSteps?.toFloat(),
                    max = point.maxSteps?.toFloat(),
                )
            }
        }
    }
    val secondaryPoints = remember(byDay) {
        (0 until 7).map { index ->
            byDay[index]?.let { point ->
                RangeBarPoint(
                    min = point.minDistanceKm,
                    average = point.averageDistanceKm,
                    max = point.maxDistanceKm,
                )
            }
        }
    }
    val peak = remember(byDay) {
        points.filter { it.averageSteps != null }
            .maxByOrNull { it.averageSteps ?: Int.MIN_VALUE }
    }
    val leastActive = remember(byDay) {
        points.filter { it.averageSteps != null }
            .minByOrNull { it.averageSteps ?: Int.MAX_VALUE }
    }
    val chartDescription = remember(points, peak, leastActive) {
        buildString {
            append("Steps and distance by day of week over the last 4 weeks. ")
            if (peak != null) {
                append(
                    "Most active day is ${formatWeekdayName(peak.dayIndex, short = false)}, averaging " +
                        "${HealthMetricFormat.formatSteps(peak.averageSteps ?: 0)} steps. ",
                )
            }
            if (leastActive != null && leastActive.dayIndex != peak?.dayIndex) {
                append(
                    "Least active day is ${formatWeekdayName(leastActive.dayIndex, short = false)}, averaging " +
                        "${HealthMetricFormat.formatSteps(leastActive.averageSteps ?: 0)} steps. ",
                )
            }
            append(
                points
                    .filter { it.averageSteps != null }
                    .joinToString(", ") { point ->
                        val stepsMin = point.minSteps ?: point.averageSteps
                        val stepsMax = point.maxSteps ?: point.averageSteps
                        val distanceAvg = point.averageDistanceKm
                            ?.let { HealthMetricFormat.formatOneDecimal(it) + " km" }
                        buildString {
                            append(formatWeekdayName(point.dayIndex, short = false))
                            append(": average ${point.averageSteps} steps")
                            append(", range $stepsMin to $stepsMax")
                            if (distanceAvg != null) {
                                append(", average distance $distanceAvg")
                            }
                        }
                    },
            )
        }
    }
    val stepsSeries = remember(primaryPoints, byDay) {
        RangeBarSeries(
            name = "Steps",
            color = StepsChartColor,
            points = primaryPoints,
            axisTickFormatter = { value -> formatStepsValue(value) },
            valueFormatter = { point ->
                "${HealthMetricFormat.formatSteps((point.average ?: 0f).roundToInt())} steps"
            },
            detailFormatter = { index, _ ->
                byDay[index]?.let { weekdayActivityDetailParts(it).joinToString(" · ") }
                    ?.ifBlank { null }
            },
        )
    }
    val distanceSeries = remember(secondaryPoints) {
        RangeBarSeries(
            name = "Distance",
            color = DistanceChartColor,
            points = secondaryPoints,
            axisTickFormatter = ::formatDistanceAxis,
            valueFormatter = { point ->
                "${HealthMetricFormat.formatOneDecimal(point.average ?: 0f)} km"
            },
        )
    }

    CategoryRangeBarChart(
        categories = categories,
        series = listOf(stepsSeries, distanceSeries),
        chartDescription = chartDescription,
        modifier = modifier,
        transparent = transparent,
        primaryCaptionLabel = "Most active",
        secondaryCaptionLabel = "Least active",
        footerLabel = "Last 4 weeks",
        highlightPeak = true,
    )
}

/** Stress summary adapter over generic gauge and timeline components. */
@Composable
private fun StressChart(
    summary: StressSummary,
    modifier: Modifier = Modifier,
    transparent: Boolean = true,
) {
    val latestColor = stressZoneColor(summary.latest)
    val description = buildString {
        append("Stress chart. Latest ${summary.latest}, average ${summary.average}, ")
        append("range ${summary.min} to ${summary.max}. ")
        append(
            summary.readings.joinToString(", ") {
                "${formatCompactMinuteOfDay(it.timeMinutes)}: ${it.value}"
            },
        )
    }
    val segments = remember {
        StressZoneStarts.mapIndexed { index, start ->
            val end = if (index == StressZoneStarts.lastIndex) 100 else StressZoneStarts[index + 1]
            GaugeSegment(
                startFraction = start / 100f,
                endFraction = end / 100f,
                color = StressZoneColors[index],
            )
        }
    }
    val bands = remember {
        StressZoneStarts.mapIndexed { index, start ->
            val end = if (index == StressZoneStarts.lastIndex) 100 else StressZoneStarts[index + 1]
            TimelineZoneBand(
                lowFraction = start / 100f,
                highFraction = end / 100f,
                color = StressZoneColors[index],
            )
        }
    }
    val timelinePoints = remember(summary.readings) {
        summary.readings.map { reading: StressReading ->
            TimelineChartPoint(
                timeFraction = reading.timeMinutes.coerceIn(0, 1440) / 1440f,
                valueFraction = reading.value.coerceIn(0, 100) / 100f,
                color = stressZoneColor(reading.value),
            )
        }
    }

    ChartContainer(
        modifier = modifier,
        transparent = transparent,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = description },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChartCaptionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Today's stress",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Avg ${summary.average} · Range ${summary.min}–${summary.max}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            SegmentedGaugeChart(
                valueFraction = summary.latestFraction,
                segments = segments,
                valueText = summary.latest.toString(),
                label = HealthMetricFormat.formatStressLabel(summary.latest),
                markerColor = latestColor,
                rangeFraction = summary.minFraction..summary.maxFraction,
                modifier = Modifier.fillMaxWidth(),
            )

            ZoneTimelineChart(
                points = timelinePoints,
                bands = bands,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private val PreviewSummary = HealthSummary(
    steps = 2402,
    stepGoal = 6000,
    distanceKm = 1.8f,
    distanceGoalKm = 5.0f,
    caloriesKcal = 1240,
    waterMl = 1500,
    waterGoalMl = 2000,
    waterGlasses = 6,
    waterGoalGlasses = 8,
    heartRate = HeartRateSummary(averageBpm = 76, minBpm = 50, maxBpm = 100),
    hourlyHeartRate = listOf(
        HeartRatePoint("1pm", 68),
        HeartRatePoint("2pm", 72),
        HeartRatePoint("3pm", 81),
        HeartRatePoint("4pm", 76),
        HeartRatePoint("5pm", 74),
        HeartRatePoint("6pm", 70),
    ),
    dailyHeartRate = listOf(
        HeartRatePoint("Sep 30", 74),
        HeartRatePoint("Oct 1", 77),
        HeartRatePoint("Oct 2", 73),
        HeartRatePoint("Oct 3", 75),
        HeartRatePoint("Today", 76),
    ),
    weeklyHeartRate = listOf(
        HeartRatePoint("Aug 26", 74),
        HeartRatePoint("Sep 2", 75),
        HeartRatePoint("Sep 9", 76),
        HeartRatePoint("Sep 16", 75),
        HeartRatePoint("Sep 23", 77),
        HeartRatePoint("Sep 30", 76),
    ),
    monthlyHeartRate = listOf(
        HeartRatePoint("Jul '24", 75),
        HeartRatePoint("Aug '24", 76),
        HeartRatePoint("Sep '24", 75),
        HeartRatePoint("Oct '24", 76),
    ),
    weeklyHeartRateByHour = listOf(
        HeartRateHourPoint(0, averageBpm = 66, minBpm = 58, maxBpm = 74, sampleCount = 2),
        HeartRateHourPoint(6, averageBpm = 70, minBpm = 62, maxBpm = 80, sampleCount = 2),
        HeartRateHourPoint(12, averageBpm = 78, minBpm = 68, maxBpm = 90, sampleCount = 2),
        HeartRateHourPoint(15, averageBpm = 94, minBpm = 80, maxBpm = 110, sampleCount = 3),
        HeartRateHourPoint(18, averageBpm = 76, minBpm = 66, maxBpm = 86, sampleCount = 2),
        HeartRateHourPoint(21, averageBpm = 72, minBpm = 64, maxBpm = 82, sampleCount = 2),
    ),
    weeklyStressByHour = listOf(
        StressHourPoint(0, average = 22, min = 8, max = 40, sampleCount = 2),
        StressHourPoint(6, average = 28, min = 10, max = 52, sampleCount = 2),
        StressHourPoint(12, average = 38, min = 20, max = 68, sampleCount = 2),
        StressHourPoint(15, average = 58, min = 35, max = 88, sampleCount = 3),
        StressHourPoint(18, average = 40, min = 18, max = 70, sampleCount = 2),
        StressHourPoint(21, average = 30, min = 12, max = 55, sampleCount = 2),
    ),
    stress = StressSummary(
        latest = 42,
        average = 34,
        min = 12,
        max = 72,
        readings = listOf(
            StressReading(8 * 60, 18),
            StressReading(10 * 60, 32),
            StressReading(12 * 60, 45),
            StressReading(14 * 60, 72),
            StressReading(16 * 60, 40),
            StressReading(18 * 60, 42),
        ),
    ),
    bloodOxygenPercent = 98,
    sleepMinutes = 8 * 60 + 45,
    sleepScore = 86,
    sleepSchedule = SleepSchedule(
        averageBedtimeMinutes = 22 * 60 + 30,
        averageWakeTimeMinutes = 6 * 60 + 30,
        nightCount = 7,
    ),
    activity = listOf(
        ActivityBucket("6am", 180, 0.15f),
        ActivityBucket("9am", 620, 0.48f),
        ActivityBucket("12pm", 430, 0.32f),
        ActivityBucket("3pm", 510, 0.40f),
        ActivityBucket("6pm", 480, 0.36f),
        ActivityBucket("9pm", 182, 0.09f),
    ),
    dailyActivity = listOf(
        ActivityPeriod("Sep 30", 1_700, 1.3f),
        ActivityPeriod("Oct 1", 2_300, 1.7f),
        ActivityPeriod("Oct 2", 2_100, 1.6f),
        ActivityPeriod("Oct 3", 2_650, 2.0f),
        ActivityPeriod("Today", 2_402, 1.8f),
    ),
    weeklyActivity = listOf(
        ActivityPeriod("Aug 26", 13_400, 10.2f),
        ActivityPeriod("Sep 2", 14_850, 11.4f),
        ActivityPeriod("Sep 9", 12_900, 9.8f),
        ActivityPeriod("Sep 16", 16_200, 12.6f),
        ActivityPeriod("Sep 23", 15_100, 11.7f),
        ActivityPeriod("Sep 30", 8_900, 6.8f),
    ),
    monthlyActivity = listOf(
        ActivityPeriod("Jul '24", 41_200, 31.5f),
        ActivityPeriod("Aug '24", 44_800, 34.2f),
        ActivityPeriod("Sep '24", 46_100, 35.4f),
        ActivityPeriod("Oct '24", 12_400, 9.6f),
    ),
    weekdayActivity = listOf(
        WeekdayActivityPoint(
            0, "Mon", averageSteps = 3_200, minSteps = 1_800, maxSteps = 4_800,
            averageDistanceKm = 2.4f, minDistanceKm = 1.3f, maxDistanceKm = 3.6f, sampleCount = 4,
        ),
        WeekdayActivityPoint(
            1, "Tue", averageSteps = 4_100, minSteps = 2_600, maxSteps = 5_600,
            averageDistanceKm = 3.1f, minDistanceKm = 1.9f, maxDistanceKm = 4.2f, sampleCount = 4,
        ),
        WeekdayActivityPoint(
            2, "Wed", averageSteps = 6_300, minSteps = 3_900, maxSteps = 8_800,
            averageDistanceKm = 4.7f, minDistanceKm = 2.9f, maxDistanceKm = 6.6f, sampleCount = 4,
        ),
        WeekdayActivityPoint(
            3, "Thu", averageSteps = 4_800, minSteps = 2_700, maxSteps = 6_900,
            averageDistanceKm = 3.6f, minDistanceKm = 2.0f, maxDistanceKm = 5.2f, sampleCount = 4,
        ),
        WeekdayActivityPoint(
            4, "Fri", averageSteps = 5_100, minSteps = 3_000, maxSteps = 7_200,
            averageDistanceKm = 3.8f, minDistanceKm = 2.2f, maxDistanceKm = 5.4f, sampleCount = 4,
        ),
        WeekdayActivityPoint(
            5, "Sat", averageSteps = 3_700, minSteps = 2_100, maxSteps = 5_500,
            averageDistanceKm = 2.8f, minDistanceKm = 1.6f, maxDistanceKm = 4.1f, sampleCount = 4,
        ),
        WeekdayActivityPoint(
            6, "Sun", averageSteps = 2_400, minSteps = 1_200, maxSteps = 3_200,
            averageDistanceKm = 1.8f, minDistanceKm = 0.9f, maxDistanceKm = 2.4f, sampleCount = 4,
        ),
    ),
    dailySleep = listOf(
        SleepPeriod("Sep 30", 420),
        SleepPeriod("Oct 1", 390),
        SleepPeriod("Oct 2", 465),
        SleepPeriod("Oct 3", 405),
        SleepPeriod("Today", 525),
    ),
    weeklySleep = listOf(
        SleepPeriod("Aug 26", 2_900),
        SleepPeriod("Sep 2", 3_100),
        SleepPeriod("Sep 9", 2_850),
        SleepPeriod("Sep 16", 3_000),
        SleepPeriod("Sep 23", 2_950),
        SleepPeriod("Sep 30", 2_205),
    ),
    monthlySleep = listOf(
        SleepPeriod("Jul '24", 12_400),
        SleepPeriod("Aug '24", 12_800),
        SleepPeriod("Sep '24", 12_600),
        SleepPeriod("Oct '24", 2_205),
    ),
    sleepSegments = listOf(
        SleepStageSegment(0, 21 * 60, 21 * 60 + 15),
        SleepStageSegment(1, 21 * 60 + 15, 23 * 60),
        SleepStageSegment(3, 23 * 60, 27 * 60),
        SleepStageSegment(2, 27 * 60, 30 * 60),
    ),
    sleepTimelineStart = 21 * 60,
    sleepTimelineEnd = 30 * 60,
    hasData = true,
)

@Preview
@Composable
private fun HealthScreenPreview() {
    OpenFitTheme(themeMode = ThemeMode.Light, amoledDark = false) {
        HealthScreenContent(summary = PreviewSummary, onOpenSleep = {})
    }
}
