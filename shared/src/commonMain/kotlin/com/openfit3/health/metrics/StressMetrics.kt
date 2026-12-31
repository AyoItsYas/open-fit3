package com.openfit3.health.metrics

import com.openfit3.health.HealthCalendar
import com.openfit3.database.HealthSnapshotRow
import com.openfit3.database.StressSampleRow
import com.openfit3.health.metrics.HealthMetrics.HOURS_PER_DAY
import com.openfit3.health.metrics.HealthMetrics.MINUTE_MS
import com.openfit3.health.metrics.HealthMetrics.TIME_OF_DAY_DAYS
import com.openfit3.health.metrics.HealthMetrics.VALID_STRESS_RANGE
import com.openfit3.health.StressHourPoint
import com.openfit3.health.StressReading
import com.openfit3.health.StressSummary
import kotlin.math.roundToInt

/** Today's stress summary and the 7-day hour-of-day stress timeline. */
internal object StressMetrics {
    data class Data(
        val summary: StressSummary?,
        val weeklyByHour: List<StressHourPoint>,
    )

    private data class TimedStress(
        val timestamp: Long,
        val value: Int,
        val minValue: Int? = null,
        val maxValue: Int? = null,
    )

    private class HourlyAccumulator {
        private var total = 0L
        private var count = 0
        private var low = Int.MAX_VALUE
        private var high = Int.MIN_VALUE

        fun add(reading: TimedStress) {
            total += reading.value
            count++
            val readingLow = reading.minValue ?: reading.value
            val readingHigh = reading.maxValue ?: reading.value
            low = minOf(low, reading.value, readingLow)
            high = maxOf(high, reading.value, readingHigh)
        }

        fun hasSamples(): Boolean = count > 0
        fun sampleCount(): Int = count
        fun average(): Int = (total.toDouble() / count).roundToInt()
        fun min(): Int = low
        fun max(): Int = high
    }

    fun calculate(
        samples: List<StressSampleRow>,
        snapshot: HealthSnapshotRow?,
        deviceAddress: String?,
        today: Long,
        zoneOffsetMillis: Int,
        nowMillis: Long,
    ): Data {
        val readings = buildReadings(
            samples = samples,
            snapshot = snapshot,
            deviceAddress = deviceAddress,
            today = today,
            zoneOffsetMillis = zoneOffsetMillis,
            nowMillis = nowMillis,
        )
        return Data(
            summary = buildSummary(readings, today, zoneOffsetMillis),
            weeklyByHour = buildWeeklyByHour(readings, today, zoneOffsetMillis),
        )
    }

    private fun buildReadings(
        samples: List<StressSampleRow>,
        snapshot: HealthSnapshotRow?,
        deviceAddress: String?,
        today: Long,
        zoneOffsetMillis: Int,
        nowMillis: Long,
    ): List<TimedStress> {
        val readings = samples
            .filter { HealthMetrics.matchesDevice(deviceAddress, it.deviceAddress) }
            .mapNotNull { row ->
                val value = row.value?.takeIf { it in VALID_STRESS_RANGE }
                    ?: return@mapNotNull null
                TimedStress(
                    timestamp = row.recordedAtMs,
                    value = value,
                    minValue = row.minValue?.takeIf { it in VALID_STRESS_RANGE },
                    maxValue = row.maxValue?.takeIf { it in VALID_STRESS_RANGE },
                )
            }
            .sortedBy { it.timestamp }
        val hasTodaySample = readings.any {
            HealthCalendar.localDay(it.timestamp, zoneOffsetMillis) == today
        }
        if (hasTodaySample) return readings
        val snapshotStress = snapshot?.stress?.takeIf { it in VALID_STRESS_RANGE }
            ?: return readings
        val measuredAt = snapshot.stressAt
        if (measuredAt != null && HealthCalendar.localDay(measuredAt, zoneOffsetMillis) != today) {
            return readings
        }
        return (
            readings + TimedStress(
                timestamp = measuredAt ?: nowMillis,
                value = snapshotStress,
                minValue = snapshot.stressMin?.takeIf { it in VALID_STRESS_RANGE },
                maxValue = snapshot.stressMax?.takeIf { it in VALID_STRESS_RANGE },
            )
            ).sortedBy { it.timestamp }
    }

    private fun buildWeeklyByHour(
        readings: List<TimedStress>,
        today: Long,
        zoneOffsetMillis: Int,
    ): List<StressHourPoint> {
        val firstDay = today - (TIME_OF_DAY_DAYS - 1)
        val buckets = Array(HOURS_PER_DAY) { HourlyAccumulator() }
        readings.forEach { reading ->
            val day = HealthCalendar.localDay(reading.timestamp, zoneOffsetMillis)
            if (day !in firstDay..today) return@forEach
            val hour = HealthCalendar.localHourOfDay(reading.timestamp, zoneOffsetMillis)
            buckets[hour].add(reading)
        }
        if (buckets.none { it.hasSamples() }) return emptyList()
        return (0 until HOURS_PER_DAY).map { hour ->
            val bucket = buckets[hour]
            val hasSamples = bucket.hasSamples()
            StressHourPoint(
                hour = hour,
                average = if (hasSamples) bucket.average() else null,
                min = if (hasSamples) bucket.min() else null,
                max = if (hasSamples) bucket.max() else null,
                sampleCount = bucket.sampleCount(),
            )
        }
    }

    private fun buildSummary(
        readings: List<TimedStress>,
        today: Long,
        zoneOffsetMillis: Int,
    ): StressSummary? {
        val todayReadings = readings
            .filter { HealthCalendar.localDay(it.timestamp, zoneOffsetMillis) == today }
            .sortedBy { it.timestamp }
        if (todayReadings.isEmpty()) return null
        val values = todayReadings.map { it.value }
        val mins = todayReadings.mapNotNull { it.minValue }
        val maxs = todayReadings.mapNotNull { it.maxValue }
        val chartReadings = todayReadings.map {
            StressReading(
                timeMinutes = HealthCalendar.localMinuteOfDay(it.timestamp, zoneOffsetMillis),
                value = it.value,
            )
        }
        return StressSummary(
            latest = chartReadings.last().value,
            average = (values.sum().toDouble() / values.size).roundToInt(),
            min = (values + mins).min(),
            max = (values + maxs).max(),
            readings = chartReadings,
        )
    }
}
