package com.openfit3.health.metrics

import com.openfit3.health.HealthCalendar
import com.openfit3.database.HealthSnapshotRow
import com.openfit3.database.StepRecordRow
import com.openfit3.database.WatchHealthData
import com.openfit3.health.ActivityBucket
import com.openfit3.health.ActivityPeriod
import com.openfit3.health.WeekdayActivityPoint
import com.openfit3.protocol.core.localMillisOfDay
import kotlin.math.roundToInt

/** Steps, distance, calories, and their hourly/daily/weekly/monthly/weekday timelines. */
internal object StepsMetrics {
    data class Today(
        val steps: Int,
        val stepGoal: Int,
        val distanceMeters: Double,
        val distanceKm: Float,
        val caloriesKcal: Int?,
        val hasRecords: Boolean,
    )

    private data class DailyActivity(
        val steps: Long,
        val distanceMeters: Double,
    )

    fun today(
        data: WatchHealthData,
        snapshot: HealthSnapshotRow?,
        deviceAddress: String?,
        today: Long,
        zoneOffsetMillis: Int,
    ): Today {
        val todaySteps = data.stepRecords.filter { row ->
            HealthMetrics.matchesDevice(deviceAddress, row.deviceAddress) &&
                HealthCalendar.localDay(row.recordedAtMs, zoneOffsetMillis) == today
        }
        val stepsFromRecords = todaySteps.sumOf { (it.count ?: 0).coerceAtLeast(0) }
        val steps = snapshot?.steps?.takeIf { it >= 0 } ?: stepsFromRecords
        val stepGoal = snapshot?.stepGoal?.takeIf { it > 0 } ?: HealthMetrics.DEFAULT_STEP_GOAL
        val distanceMeters = snapshot?.distanceMeters
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?: todaySteps.sumOf { row ->
                row.distanceMeters?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            }
        val caloriesFromRecords = todaySteps.mapNotNull { row ->
            row.calories?.takeIf { it.isFinite() && it >= 0.0 }
        }
        val caloriesKcal = snapshot?.activeCalories
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.roundToInt()
            ?: caloriesFromRecords.takeIf { it.isNotEmpty() }?.sum()?.roundToInt()
        return Today(
            steps = steps,
            stepGoal = stepGoal,
            distanceMeters = distanceMeters,
            distanceKm = (distanceMeters / 1000.0).toFloat(),
            caloriesKcal = caloriesKcal,
            hasRecords = todaySteps.isNotEmpty(),
        )
    }

    fun emptyActivity(
        endHour: Int = HealthMetrics.ACTIVITY_WINDOW_HOURS - 1,
        timeFormatter: (Int) -> String = { minutes -> "${(minutes / 60) % 24}:${(minutes % 60).toString().padStart(2, '0')}" },
    ): List<ActivityBucket> {
        val startHour = endHour - (HealthMetrics.ACTIVITY_WINDOW_HOURS - 1)
        return (0 until HealthMetrics.ACTIVITY_WINDOW_HOURS).map { index ->
            val hour = HealthCalendar.normalizeHour(startHour + index)
            ActivityBucket(
                timeLabel = timeFormatter(hour * 60),
                steps = 0,
                distanceKm = 0f,
            )
        }
    }

    fun hourlyActivity(
        rows: List<StepRecordRow>,
        deviceAddress: String?,
        nowMillis: Long,
        zoneOffsetMillis: Int,
        timeFormatter: (Int) -> String,
    ): List<ActivityBucket> {
        val bucketCount = HealthMetrics.ACTIVITY_WINDOW_HOURS
        val nowLocalMillis = localMillisOfDay(nowMillis, zoneOffsetMillis)
        val endHour = (nowLocalMillis / HealthMetrics.HOUR_MS).toInt().coerceIn(0, 23)
        val startHour = endHour - (bucketCount - 1)
        val dayStartMillis = nowMillis - nowLocalMillis
        val windowStartMillis = dayStartMillis + startHour * HealthMetrics.HOUR_MS
        val windowEndMillis = windowStartMillis + bucketCount * HealthMetrics.HOUR_MS
        val steps = IntArray(bucketCount)
        val distanceMeters = DoubleArray(bucketCount)
        rows.filter { HealthMetrics.matchesDevice(deviceAddress, it.deviceAddress) }
            .forEach { row ->
                val recordedAt = row.recordedAtMs
                if (recordedAt < windowStartMillis || recordedAt >= windowEndMillis) {
                    return@forEach
                }
                val index = ((recordedAt - windowStartMillis) / HealthMetrics.HOUR_MS)
                    .toInt()
                    .coerceIn(0, bucketCount - 1)
                steps[index] += (row.count ?: 0).coerceAtLeast(0)
                distanceMeters[index] += row.distanceMeters
                    ?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            }
        return (0 until bucketCount).map { index ->
            val hour = HealthCalendar.normalizeHour(startHour + index)
            ActivityBucket(
                timeLabel = timeFormatter(hour * 60),
                steps = steps[index],
                distanceKm = (distanceMeters[index] / 1000.0).toFloat(),
            )
        }
    }

    fun dailyTrend(
        rows: List<StepRecordRow>,
        deviceAddress: String?,
        today: Long,
        zoneOffsetMillis: Int,
        todayData: Today,
    ): List<ActivityPeriod> {
        val daily = buildDailyActivity(
            rows = rows,
            deviceAddress = deviceAddress,
            today = today,
            zoneOffsetMillis = zoneOffsetMillis,
            todaySteps = todayData.steps,
            todayDistanceMeters = todayData.distanceMeters,
        )
        val firstDay = today - (HealthMetrics.TREND_DAYS - 1)
        val currentYear = HealthCalendar.civilDateFromDays(today).first
        return (firstDay..today).map { day ->
            val activity = daily[day]
            ActivityPeriod(
                label = if (day == today) {
                    "Today"
                } else {
                    HealthCalendar.formatDateLabel(day, currentYear)
                },
                steps = (activity?.steps ?: 0L)
                    .coerceAtMost(Int.MAX_VALUE.toLong())
                    .toInt(),
                distanceKm = ((activity?.distanceMeters ?: 0.0) / 1000.0).toFloat(),
            )
        }
    }

    fun weeklyActivity(
        rows: List<StepRecordRow>,
        deviceAddress: String?,
        today: Long,
        zoneOffsetMillis: Int,
        todayData: Today,
    ): List<ActivityPeriod> {
        val daily = buildDailyActivity(
            rows = rows,
            deviceAddress = deviceAddress,
            today = today,
            zoneOffsetMillis = zoneOffsetMillis,
            todaySteps = todayData.steps,
            todayDistanceMeters = todayData.distanceMeters,
        )
        val currentWeekStart = HealthCalendar.weekStart(today)
        val earliestWeekStart = daily.keys.minOrNull()?.let(HealthCalendar::weekStart)
            ?: currentWeekStart
        val firstWeekStart = minOf(
            currentWeekStart - HealthMetrics.DAYS_PER_WEEK.toLong() *
                (HealthMetrics.TREND_WEEKS - 1),
            earliestWeekStart,
        )
        val currentYear = HealthCalendar.civilDateFromDays(today).first
        val weeks = mutableListOf<ActivityPeriod>()
        var weekStart = firstWeekStart
        while (weekStart <= currentWeekStart) {
            var steps = 0L
            var distanceMeters = 0.0
            for (offset in 0 until HealthMetrics.DAYS_PER_WEEK) {
                daily[weekStart + offset]?.let { day ->
                    steps += day.steps
                    distanceMeters += day.distanceMeters
                }
            }
            weeks += ActivityPeriod(
                label = HealthCalendar.formatDateLabel(weekStart, currentYear),
                steps = steps.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                distanceKm = (distanceMeters / 1000.0).toFloat(),
            )
            weekStart += HealthMetrics.DAYS_PER_WEEK
        }
        return weeks
    }

    fun monthlyActivity(
        rows: List<StepRecordRow>,
        deviceAddress: String?,
        today: Long,
        zoneOffsetMillis: Int,
        todayData: Today,
    ): List<ActivityPeriod> {
        val daily = buildDailyActivity(
            rows = rows,
            deviceAddress = deviceAddress,
            today = today,
            zoneOffsetMillis = zoneOffsetMillis,
            todaySteps = todayData.steps,
            todayDistanceMeters = todayData.distanceMeters,
        )
        val currentMonth = HealthCalendar.monthIndex(today)
        val earliestMonth = daily.keys.minOrNull()?.let(HealthCalendar::monthIndex) ?: currentMonth
        val firstMonth = minOf(
            currentMonth - (HealthMetrics.TREND_MONTHS - 1),
            earliestMonth,
        )
        val stepsByMonth = mutableMapOf<Long, Long>()
        val distanceByMonth = mutableMapOf<Long, Double>()
        daily.forEach { (day, activity) ->
            val month = HealthCalendar.monthIndex(day)
            stepsByMonth[month] = (stepsByMonth[month] ?: 0L) + activity.steps
            distanceByMonth[month] = (distanceByMonth[month] ?: 0.0) + activity.distanceMeters
        }
        val months = mutableListOf<ActivityPeriod>()
        var month = firstMonth
        while (month <= currentMonth) {
            months += ActivityPeriod(
                label = HealthCalendar.formatMonthLabel(month),
                steps = (stepsByMonth[month] ?: 0L)
                    .coerceAtMost(Int.MAX_VALUE.toLong())
                    .toInt(),
                distanceKm = ((distanceByMonth[month] ?: 0.0) / 1000.0).toFloat(),
            )
            month++
        }
        return months
    }

    fun weekdayActivity(
        rows: List<StepRecordRow>,
        deviceAddress: String?,
        today: Long,
        zoneOffsetMillis: Int,
    ): List<WeekdayActivityPoint> {
        val firstDay = today - (HealthMetrics.WEEKDAY_TREND_DAYS - 1)
        val stepsByDay = mutableMapOf<Long, Long>()
        val metersByDay = mutableMapOf<Long, Double>()
        rows.forEach { row ->
            if (!HealthMetrics.matchesDevice(deviceAddress, row.deviceAddress)) return@forEach
            val day = HealthCalendar.localDay(row.recordedAtMs, zoneOffsetMillis)
            if (day !in firstDay..today) return@forEach
            stepsByDay[day] = (stepsByDay[day] ?: 0L) +
                (row.count ?: 0).coerceAtLeast(0).toLong()
            metersByDay[day] = (metersByDay[day] ?: 0.0) +
                (row.distanceMeters?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0)
        }
        val days = (stepsByDay.keys + metersByDay.keys).toSet()
        if (days.isEmpty()) return emptyList()
        val buckets = Array(HealthMetrics.DAYS_PER_WEEK) { WeekdayActivityAccumulator() }
        days.forEach { day ->
            val steps = (stepsByDay[day] ?: 0L)
                .coerceAtMost(Int.MAX_VALUE.toLong())
                .toInt()
            val distanceKm = ((metersByDay[day] ?: 0.0) / 1000.0).toFloat()
            buckets[weekdayIndex(day)].add(steps, distanceKm)
        }
        return (0 until HealthMetrics.DAYS_PER_WEEK).map { index ->
            val bucket = buckets[index]
            val hasDays = bucket.hasDays()
            WeekdayActivityPoint(
                dayIndex = index,
                label = HealthCalendar.weekdayLabels[index],
                averageSteps = if (hasDays) bucket.averageSteps() else null,
                minSteps = if (hasDays) bucket.minSteps() else null,
                maxSteps = if (hasDays) bucket.maxSteps() else null,
                averageDistanceKm = if (hasDays) bucket.averageDistanceKm() else null,
                minDistanceKm = if (hasDays) bucket.minDistanceKm() else null,
                maxDistanceKm = if (hasDays) bucket.maxDistanceKm() else null,
                sampleCount = bucket.sampleCount(),
            )
        }
    }

    private fun buildDailyActivity(
        rows: List<StepRecordRow>,
        deviceAddress: String?,
        today: Long,
        zoneOffsetMillis: Int,
        todaySteps: Int,
        todayDistanceMeters: Double,
    ): Map<Long, DailyActivity> {
        val stepsByDay = mutableMapOf<Long, Long>()
        val distanceByDay = mutableMapOf<Long, Double>()
        rows.forEach { row ->
            if (!HealthMetrics.matchesDevice(deviceAddress, row.deviceAddress)) return@forEach
            val day = HealthCalendar.localDay(row.recordedAtMs, zoneOffsetMillis)
            if (day > today) return@forEach
            stepsByDay[day] = (stepsByDay[day] ?: 0L) +
                (row.count ?: 0).coerceAtLeast(0).toLong()
            distanceByDay[day] = (distanceByDay[day] ?: 0.0) +
                (row.distanceMeters?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0)
        }
        val days = (stepsByDay.keys + distanceByDay.keys).toMutableSet()
        days += today
        return days.associateWith { day ->
            if (day == today) {
                DailyActivity(todaySteps.coerceAtLeast(0).toLong(), todayDistanceMeters)
            } else {
                DailyActivity(
                    steps = stepsByDay[day] ?: 0L,
                    distanceMeters = distanceByDay[day] ?: 0.0,
                )
            }
        }
    }

    private fun weekdayIndex(epochDay: Long): Int =
        HealthCalendar.floorMod(epochDay + 3, HealthMetrics.DAYS_PER_WEEK).toInt()

    private class WeekdayActivityAccumulator {
        private var days = 0
        private var stepsTotal = 0L
        private var minSteps = Int.MAX_VALUE
        private var maxSteps = Int.MIN_VALUE
        private var distanceTotal = 0.0
        private var minDistance = Double.POSITIVE_INFINITY
        private var maxDistance = Double.NEGATIVE_INFINITY

        fun add(steps: Int, distanceKm: Float) {
            days++
            stepsTotal += steps
            minSteps = minOf(minSteps, steps)
            maxSteps = maxOf(maxSteps, steps)
            val distance = distanceKm.toDouble()
            distanceTotal += distance
            minDistance = minOf(minDistance, distance)
            maxDistance = maxOf(maxDistance, distance)
        }

        fun hasDays(): Boolean = days > 0

        fun sampleCount(): Int = days

        fun averageSteps(): Int = (stepsTotal.toDouble() / days).roundToInt()

        fun averageDistanceKm(): Float = (distanceTotal / days).toFloat()

        fun minSteps(): Int = minSteps

        fun maxSteps(): Int = maxSteps

        fun minDistanceKm(): Float = minDistance.toFloat()

        fun maxDistanceKm(): Float = maxDistance.toFloat()
    }

}
