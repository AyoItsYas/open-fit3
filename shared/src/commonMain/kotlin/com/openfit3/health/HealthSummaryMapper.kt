package com.openfit3.health

import com.openfit3.database.WatchHealthData
import com.openfit3.health.metrics.BloodOxygenMetrics
import com.openfit3.health.metrics.HealthMetrics
import com.openfit3.health.metrics.HeartRateMetrics
import com.openfit3.health.metrics.SleepMetrics
import com.openfit3.health.metrics.StepsMetrics
import com.openfit3.health.metrics.StressMetrics
import com.openfit3.health.metrics.WaterMetrics

/** Orchestrates metric-specific aggregation into the health screen summary. */
object HealthSummaryMapper {
    fun emptyActivity(
        endHour: Int = HealthMetrics.ACTIVITY_WINDOW_HOURS - 1,
        timeFormatter: (Int) -> String = { minutes -> "${(minutes / 60) % 24}:${(minutes % 60).toString().padStart(2, '0')}" },
    ): List<ActivityBucket> = StepsMetrics.emptyActivity(endHour, timeFormatter)

    fun map(
        data: WatchHealthData,
        nowMillis: Long,
        zoneOffsetMillis: Int,
        timeFormatter: (Int) -> String,
    ): HealthSummary {
        val snapshot = data.latestHealthSnapshot()
        val query = HealthSummaryQuery(
            data = data,
            snapshot = snapshot,
            deviceAddress = snapshot?.deviceAddress,
            today = HealthCalendar.localDay(nowMillis, zoneOffsetMillis),
            zoneOffsetMillis = zoneOffsetMillis,
            nowMillis = nowMillis,
            timeFormatter = timeFormatter,
        )

        val steps = StepsMetrics.today(
            data = query.data,
            snapshot = query.snapshot,
            deviceAddress = query.deviceAddress,
            today = query.today,
            zoneOffsetMillis = query.zoneOffsetMillis,
        )
        val water = WaterMetrics.today(
            data = query.data,
            deviceAddress = query.deviceAddress,
            today = query.today,
            zoneOffsetMillis = query.zoneOffsetMillis,
        )
        val sleep = SleepMetrics.calculate(
            data = query.data,
            snapshot = query.snapshot,
            deviceAddress = query.deviceAddress,
            today = query.today,
            zoneOffsetMillis = query.zoneOffsetMillis,
            nowMillis = query.nowMillis,
        )
        val heartRate = HeartRateMetrics.calculate(
            samples = query.data.heartRateSamples,
            snapshot = query.snapshot,
            deviceAddress = query.deviceAddress,
            today = query.today,
            zoneOffsetMillis = query.zoneOffsetMillis,
            nowMillis = query.nowMillis,
            timeFormatter = query.timeFormatter,
        )
        val stress = StressMetrics.calculate(
            samples = query.data.stressSamples,
            snapshot = query.snapshot,
            deviceAddress = query.deviceAddress,
            today = query.today,
            zoneOffsetMillis = query.zoneOffsetMillis,
            nowMillis = query.nowMillis,
        )
        val bloodOxygenPercent = BloodOxygenMetrics.today(
            samples = query.data.spo2Samples,
            snapshot = query.snapshot,
            deviceAddress = query.deviceAddress,
            today = query.today,
            zoneOffsetMillis = query.zoneOffsetMillis,
        )

        val hasData = query.snapshot != null || steps.hasRecords ||
            water.ml > 0 || sleep.hasEpisodes ||
            heartRate.today != null || stress.summary != null || bloodOxygenPercent != null

        return HealthSummary(
            steps = steps.steps,
            stepGoal = steps.stepGoal,
            distanceKm = steps.distanceKm,
            distanceGoalKm = HealthMetrics.DEFAULT_DISTANCE_GOAL_KM,
            caloriesKcal = steps.caloriesKcal,
            waterMl = water.ml,
            waterGoalMl = HealthMetrics.DEFAULT_WATER_GOAL_ML,
            waterGlasses = water.glasses,
            waterGoalGlasses = HealthMetrics.WATER_GOAL_GLASSES,
            heartRate = heartRate.today,
            hourlyHeartRate = heartRate.hourly,
            dailyHeartRate = heartRate.daily,
            weeklyHeartRate = heartRate.weekly,
            monthlyHeartRate = heartRate.monthly,
            weeklyHeartRateByHour = heartRate.weeklyByHour,
            weeklyStressByHour = stress.weeklyByHour,
            stress = stress.summary,
            bloodOxygenPercent = bloodOxygenPercent,
            sleepMinutes = sleep.sleepMinutes,
            sleepScore = sleep.sleepScore,
            sleepSchedule = sleep.sleepSchedule,
            sleepDetail = sleep.detail,
            activity = StepsMetrics.hourlyActivity(
                rows = query.data.stepRecords,
                deviceAddress = query.deviceAddress,
                nowMillis = query.nowMillis,
                zoneOffsetMillis = query.zoneOffsetMillis,
                timeFormatter = query.timeFormatter,
            ),
            dailyActivity = StepsMetrics.dailyTrend(
                rows = query.data.stepRecords,
                deviceAddress = query.deviceAddress,
                today = query.today,
                zoneOffsetMillis = query.zoneOffsetMillis,
                todayData = steps,
            ),
            weeklyActivity = StepsMetrics.weeklyActivity(
                rows = query.data.stepRecords,
                deviceAddress = query.deviceAddress,
                today = query.today,
                zoneOffsetMillis = query.zoneOffsetMillis,
                todayData = steps,
            ),
            monthlyActivity = StepsMetrics.monthlyActivity(
                rows = query.data.stepRecords,
                deviceAddress = query.deviceAddress,
                today = query.today,
                zoneOffsetMillis = query.zoneOffsetMillis,
                todayData = steps,
            ),
            weekdayActivity = StepsMetrics.weekdayActivity(
                rows = query.data.stepRecords,
                deviceAddress = query.deviceAddress,
                today = query.today,
                zoneOffsetMillis = query.zoneOffsetMillis,
            ),
            dailySleep = sleep.daily,
            weeklySleep = sleep.weekly,
            monthlySleep = sleep.monthly,
            sleepSegments = sleep.timeline.segments,
            sleepTimelineStart = sleep.timeline.startMinutes,
            sleepTimelineEnd = sleep.timeline.endMinutes,
            lastSyncMs = query.snapshot?.lastSyncTimestamp,
            hasData = hasData,
        )
    }
}
