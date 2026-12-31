package com.openfit3.health.metrics

import com.openfit3.health.HealthCalendar
import com.openfit3.database.HealthSnapshotRow
import com.openfit3.database.HeartRateSampleRow
import com.openfit3.health.metrics.HealthMetrics.ACTIVITY_WINDOW_HOURS
import com.openfit3.health.metrics.HealthMetrics.HOUR_MS
import com.openfit3.health.metrics.HealthMetrics.TIME_OF_DAY_DAYS
import com.openfit3.health.metrics.HealthMetrics.TREND_DAYS
import com.openfit3.health.metrics.HealthMetrics.TREND_MONTHS
import com.openfit3.health.metrics.HealthMetrics.TREND_WEEKS
import com.openfit3.health.metrics.HealthMetrics.DAYS_PER_WEEK
import com.openfit3.health.metrics.HealthMetrics.HOURS_PER_DAY
import com.openfit3.health.metrics.HealthMetrics.VALID_HEART_RATE_RANGE
import com.openfit3.health.HeartRateHourPoint
import com.openfit3.health.HeartRatePoint
import com.openfit3.health.HeartRateSummary
import kotlin.math.roundToInt

/** Today's heart-rate summary and hourly/daily/weekly/monthly chart timelines. */
internal object HeartRateMetrics {
    data class Data(
        val today: HeartRateSummary?,
        val hourly: List<HeartRatePoint>,
        val daily: List<HeartRatePoint>,
        val weekly: List<HeartRatePoint>,
        val monthly: List<HeartRatePoint>,
        val weeklyByHour: List<HeartRateHourPoint>,
    )

    private data class TimedHeartRate(
        val timestamp: Long,
        val bpm: Int,
        val minBpm: Int? = null,
        val maxBpm: Int? = null,
    )

    fun calculate(
        samples: List<HeartRateSampleRow>,
        snapshot: HealthSnapshotRow?,
        deviceAddress: String?,
        today: Long,
        zoneOffsetMillis: Int,
        nowMillis: Long,
        timeFormatter: (Int) -> String,
    ): Data {
        val summary = buildToday(samples, snapshot, deviceAddress, today, zoneOffsetMillis)
        val readings = buildReadings(
            samples = samples,
            snapshot = snapshot,
            deviceAddress = deviceAddress,
            today = today,
            zoneOffsetMillis = zoneOffsetMillis,
            nowMillis = nowMillis,
        )
        return Data(
            today = summary,
            hourly = buildHourly(readings, nowMillis, zoneOffsetMillis, timeFormatter),
            daily = buildDaily(readings, today, zoneOffsetMillis),
            weekly = buildWeekly(readings, today, zoneOffsetMillis),
            monthly = buildMonthly(readings, today, zoneOffsetMillis),
            weeklyByHour = buildWeeklyByHour(readings, today, zoneOffsetMillis),
        )
    }

    private fun buildToday(
        samples: List<HeartRateSampleRow>,
        snapshot: HealthSnapshotRow?,
        deviceAddress: String?,
        today: Long,
        zoneOffsetMillis: Int,
    ): HeartRateSummary? {
        val todaySamples = samples.filter { row ->
            HealthMetrics.matchesDevice(deviceAddress, row.deviceAddress) &&
                HealthCalendar.localDay(row.recordedAtMs, zoneOffsetMillis) == today
        }
        val bpms = todaySamples.mapNotNull { row ->
            row.bpm?.takeIf { it in VALID_HEART_RATE_RANGE }
        }
        if (bpms.isNotEmpty()) {
            val mins = todaySamples.mapNotNull { row ->
                row.minBpm?.takeIf { it in VALID_HEART_RATE_RANGE }
            }
            val maxs = todaySamples.mapNotNull { row ->
                row.maxBpm?.takeIf { it in VALID_HEART_RATE_RANGE }
            }
            val average = (bpms.sum().toDouble() / bpms.size).roundToInt()
            val min = minOf((bpms + mins).min(), average)
            val max = maxOf((bpms + maxs).max(), average)
            return HeartRateSummary(averageBpm = average, minBpm = min, maxBpm = max)
        }
        val snapshotBpm = snapshot?.heartRate?.takeIf { it in VALID_HEART_RATE_RANGE } ?: return null
        val measuredAt = snapshot.heartRateAt
        if (measuredAt != null && HealthCalendar.localDay(measuredAt, zoneOffsetMillis) != today) {
            return null
        }
        val min = snapshot.heartRateMin
            ?.takeIf { it in VALID_HEART_RATE_RANGE }
            ?.coerceAtMost(snapshotBpm)
            ?: snapshotBpm
        val max = snapshot.heartRateMax
            ?.takeIf { it in VALID_HEART_RATE_RANGE }
            ?.coerceAtLeast(snapshotBpm)
            ?: snapshotBpm
        return HeartRateSummary(averageBpm = snapshotBpm, minBpm = min, maxBpm = max)
    }

    private class HourlyAccumulator {
        private var total = 0L
        private var count = 0
        private var low = Int.MAX_VALUE
        private var high = Int.MIN_VALUE

        fun add(reading: TimedHeartRate) {
            total += reading.bpm
            count++
            val readingLow = reading.minBpm ?: reading.bpm
            val readingHigh = reading.maxBpm ?: reading.bpm
            low = minOf(low, reading.bpm, readingLow)
            high = maxOf(high, reading.bpm, readingHigh)
        }

        fun hasSamples(): Boolean = count > 0
        fun sampleCount(): Int = count
        fun average(): Int = (total.toDouble() / count).roundToInt()
        fun min(): Int = low
        fun max(): Int = high
    }

    private class AverageAccumulator {
        private var total = 0L
        private var count = 0

        fun add(bpm: Int) {
            total += bpm
            count++
        }

        fun hasSamples(): Boolean = count > 0
        fun average(): Int = (total.toDouble() / count).roundToInt()
    }

    private fun buildReadings(
        samples: List<HeartRateSampleRow>,
        snapshot: HealthSnapshotRow?,
        deviceAddress: String?,
        today: Long,
        zoneOffsetMillis: Int,
        nowMillis: Long,
    ): List<TimedHeartRate> {
        val readings = samples
            .filter { HealthMetrics.matchesDevice(deviceAddress, it.deviceAddress) }
            .mapNotNull { row ->
                val bpm = row.bpm?.takeIf { it in VALID_HEART_RATE_RANGE }
                    ?: return@mapNotNull null
                TimedHeartRate(
                    timestamp = row.recordedAtMs,
                    bpm = bpm,
                    minBpm = row.minBpm?.takeIf { it in VALID_HEART_RATE_RANGE },
                    maxBpm = row.maxBpm?.takeIf { it in VALID_HEART_RATE_RANGE },
                )
            }
            .sortedBy { it.timestamp }
        val hasTodaySample = readings.any {
            HealthCalendar.localDay(it.timestamp, zoneOffsetMillis) == today
        }
        if (hasTodaySample) return readings
        val snapshotBpm = snapshot?.heartRate?.takeIf { it in VALID_HEART_RATE_RANGE }
            ?: return readings
        val measuredAt = snapshot.heartRateAt
        if (measuredAt != null && HealthCalendar.localDay(measuredAt, zoneOffsetMillis) != today) {
            return readings
        }
        return (
            readings + TimedHeartRate(
                timestamp = measuredAt ?: nowMillis,
                bpm = snapshotBpm,
                minBpm = snapshot.heartRateMin?.takeIf { it in VALID_HEART_RATE_RANGE },
                maxBpm = snapshot.heartRateMax?.takeIf { it in VALID_HEART_RATE_RANGE },
            )
            ).sortedBy { it.timestamp }
    }

    private fun buildHourly(
        readings: List<TimedHeartRate>,
        nowMillis: Long,
        zoneOffsetMillis: Int,
        timeFormatter: (Int) -> String,
    ): List<HeartRatePoint> {
        val bucketCount = ACTIVITY_WINDOW_HOURS
        val nowLocalMillis = com.openfit3.protocol.core.localMillisOfDay(nowMillis, zoneOffsetMillis)
        val endHour = (nowLocalMillis / HOUR_MS).toInt().coerceIn(0, 23)
        val startHour = endHour - (bucketCount - 1)
        val dayStartMillis = nowMillis - nowLocalMillis
        val windowStartMillis = dayStartMillis + startHour * HOUR_MS
        val windowEndMillis = windowStartMillis + bucketCount * HOUR_MS
        val buckets = Array(bucketCount) { AverageAccumulator() }
        readings.forEach { reading ->
            val recordedAt = reading.timestamp
            if (recordedAt < windowStartMillis || recordedAt >= windowEndMillis) return@forEach
            val index = ((recordedAt - windowStartMillis) / HOUR_MS)
                .toInt()
                .coerceIn(0, bucketCount - 1)
            buckets[index].add(reading.bpm)
        }
        return (0 until bucketCount).mapNotNull { index ->
            val hour = HealthCalendar.normalizeHour(startHour + index)
            val bucket = buckets[index]
            if (!bucket.hasSamples()) return@mapNotNull null
            HeartRatePoint(
                label = timeFormatter(hour * 60),
                bpm = bucket.average(),
            )
        }
    }

    private fun buildDaily(
        readings: List<TimedHeartRate>,
        today: Long,
        zoneOffsetMillis: Int,
    ): List<HeartRatePoint> {
        val firstDay = today - (TREND_DAYS - 1)
        val byDay = mutableMapOf<Long, AverageAccumulator>()
        readings.forEach { reading ->
            val day = HealthCalendar.localDay(reading.timestamp, zoneOffsetMillis)
            if (day !in firstDay..today) return@forEach
            byDay.getOrPut(day) { AverageAccumulator() }.add(reading.bpm)
        }
        val currentYear = HealthCalendar.civilDateFromDays(today).first
        return (firstDay..today).mapNotNull { day ->
            val accumulator = byDay[day] ?: return@mapNotNull null
            HeartRatePoint(
                label = if (day == today) "Today" else HealthCalendar.formatDateLabel(day, currentYear),
                bpm = accumulator.average(),
            )
        }
    }

    private fun buildWeekly(
        readings: List<TimedHeartRate>,
        today: Long,
        zoneOffsetMillis: Int,
    ): List<HeartRatePoint> {
        val currentWeekStart = HealthCalendar.weekStart(today)
        val pastDays = readings
            .map { HealthCalendar.localDay(it.timestamp, zoneOffsetMillis) }
            .filter { it <= today }
        val earliestWeekStart = pastDays.minOrNull()?.let(HealthCalendar::weekStart)
            ?: currentWeekStart
        val firstWeekStart = minOf(
            currentWeekStart - DAYS_PER_WEEK.toLong() * (TREND_WEEKS - 1),
            earliestWeekStart,
        )
        val byWeek = mutableMapOf<Long, AverageAccumulator>()
        readings.forEach { reading ->
            val day = HealthCalendar.localDay(reading.timestamp, zoneOffsetMillis)
            if (day > today) return@forEach
            val week = HealthCalendar.weekStart(day)
            if (week !in firstWeekStart..currentWeekStart) return@forEach
            byWeek.getOrPut(week) { AverageAccumulator() }.add(reading.bpm)
        }
        val currentYear = HealthCalendar.civilDateFromDays(today).first
        val weeks = mutableListOf<HeartRatePoint>()
        var weekStart = firstWeekStart
        while (weekStart <= currentWeekStart) {
            byWeek[weekStart]?.let { accumulator ->
                weeks += HeartRatePoint(
                    label = HealthCalendar.formatDateLabel(weekStart, currentYear),
                    bpm = accumulator.average(),
                )
            }
            weekStart += DAYS_PER_WEEK
        }
        return weeks
    }

    private fun buildMonthly(
        readings: List<TimedHeartRate>,
        today: Long,
        zoneOffsetMillis: Int,
    ): List<HeartRatePoint> {
        val currentMonth = HealthCalendar.monthIndex(today)
        val pastDays = readings
            .map { HealthCalendar.localDay(it.timestamp, zoneOffsetMillis) }
            .filter { it <= today }
        val earliestMonth = pastDays.minOrNull()?.let(HealthCalendar::monthIndex) ?: currentMonth
        val firstMonth = minOf(
            currentMonth - (TREND_MONTHS - 1),
            earliestMonth,
        )
        val byMonth = mutableMapOf<Long, AverageAccumulator>()
        readings.forEach { reading ->
            val day = HealthCalendar.localDay(reading.timestamp, zoneOffsetMillis)
            if (day > today) return@forEach
            val month = HealthCalendar.monthIndex(day)
            if (month !in firstMonth..currentMonth) return@forEach
            byMonth.getOrPut(month) { AverageAccumulator() }.add(reading.bpm)
        }
        val months = mutableListOf<HeartRatePoint>()
        var month = firstMonth
        while (month <= currentMonth) {
            byMonth[month]?.let { accumulator ->
                months += HeartRatePoint(
                    label = HealthCalendar.formatMonthLabel(month),
                    bpm = accumulator.average(),
                )
            }
            month++
        }
        return months
    }

    private fun buildWeeklyByHour(
        readings: List<TimedHeartRate>,
        today: Long,
        zoneOffsetMillis: Int,
    ): List<HeartRateHourPoint> {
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
            HeartRateHourPoint(
                hour = hour,
                averageBpm = if (hasSamples) bucket.average() else null,
                minBpm = if (hasSamples) bucket.min() else null,
                maxBpm = if (hasSamples) bucket.max() else null,
                sampleCount = bucket.sampleCount(),
            )
        }
    }
}
