package com.openfit3.health.metrics

import com.openfit3.health.HealthCalendar
import com.openfit3.health.latestHealthSnapshot
import com.openfit3.database.HealthSnapshotRow
import com.openfit3.database.WatchHealthData
import com.openfit3.health.metrics.HealthMetrics.DAYS_PER_WEEK
import com.openfit3.health.metrics.HealthMetrics.MINUTE_MS
import com.openfit3.health.metrics.HealthMetrics.MINUTES_PER_DAY
import com.openfit3.health.metrics.HealthMetrics.NOON_MINUTES
import com.openfit3.health.metrics.HealthMetrics.SCHEDULE_DAYS
import com.openfit3.health.metrics.HealthMetrics.TREND_DAYS
import com.openfit3.health.metrics.HealthMetrics.TREND_MONTHS
import com.openfit3.health.metrics.HealthMetrics.TREND_WEEKS
import com.openfit3.health.SleepDetail
import com.openfit3.health.SleepEpisodeDetail
import com.openfit3.health.SleepPeriod
import com.openfit3.health.SleepSchedule
import com.openfit3.health.SleepStageDetail
import com.openfit3.health.SleepStageSegment
import com.openfit3.protocol.codec.SleepCodec
import com.openfit3.protocol.core.localMillisOfDay

/** Sleep duration, schedule, timeline segments, and daily/weekly/monthly trends. */
internal object SleepMetrics {
    data class Timeline(
        val segments: List<SleepStageSegment> = emptyList(),
        val startMinutes: Int = 0,
        val endMinutes: Int = 0,
    )

    data class Data(
        val sleepMinutes: Int?,
        val sleepScore: Int?,
        val sleepSchedule: SleepSchedule?,
        val daily: List<SleepPeriod>,
        val weekly: List<SleepPeriod>,
        val monthly: List<SleepPeriod>,
        val timeline: Timeline,
        val detail: SleepDetail,
        val hasEpisodes: Boolean,
    )

    fun calculate(
        data: WatchHealthData,
        snapshot: HealthSnapshotRow?,
        deviceAddress: String?,
        today: Long,
        zoneOffsetMillis: Int,
        nowMillis: Long,
    ): Data {
        val episodeRows = data.sleepEpisodes
            .filter { HealthMetrics.matchesDevice(deviceAddress, it.deviceAddress) }
            .mapNotNull { row ->
                val start = row.startMs ?: return@mapNotNull null
                val end = row.endMs ?: return@mapNotNull null
                if (end <= start) return@mapNotNull null
                row to SleepCodec.Episode(row.id, start, end)
            }
        val stageRows = data.sleepStages
            .filter { HealthMetrics.matchesDevice(deviceAddress, it.deviceAddress) }
            .mapNotNull { row ->
                val kind = row.kind ?: return@mapNotNull null
                SleepCodec.Stage(row.sleepId, row.startMs, row.endMs, kind)
            }
        val episodes = episodeRows.map { it.second }
        val todayEpisodes = episodes.filter { episode ->
            HealthCalendar.localDay(episode.end, zoneOffsetMillis) == today
        }
        val todayMinutes = if (todayEpisodes.isNotEmpty()) {
            SleepCodec.todayMinutes(todayEpisodes, stageRows, nowMillis, zoneOffsetMillis)
        } else {
            null
        }
        val selectedEpisode = todayEpisodes.maxByOrNull { it.end }
            ?: episodes.maxByOrNull { it.end }
        val sleepMinutes = snapshot?.sleepMinutes?.takeIf { it >= 0 }
            ?: todayMinutes
            ?: selectedEpisode?.let { ((it.end - it.start) / MINUTE_MS).toInt() }
        val dailyMinutes = buildDailyMinutes(
            episodes = episodes,
            stages = stageRows,
            today = today,
            zoneOffsetMillis = zoneOffsetMillis,
            todaySleepMinutes = sleepMinutes,
        )
        val detail = buildDetail(data)
        return Data(
            sleepMinutes = sleepMinutes,
            sleepScore = snapshot?.sleepScore?.takeIf { it in 0..100 }
                ?: detail.lastScore,
            sleepSchedule = buildSleepSchedule(episodes, today, zoneOffsetMillis),
            daily = buildDailyTrend(dailyMinutes, today),
            weekly = buildWeekly(dailyMinutes, today),
            monthly = buildMonthly(dailyMinutes, today),
            timeline = buildTimeline(selectedEpisode, stageRows, zoneOffsetMillis),
            detail = detail,
            hasEpisodes = episodes.isNotEmpty(),
        )
    }

    /** Single source for the sleep screen's persisted episode/stage detail projection. */
    fun detail(data: WatchHealthData): SleepDetail = buildDetail(data)

    private fun buildDetail(data: WatchHealthData): SleepDetail {
        val snapshot = data.latestHealthSnapshot()
        val address = snapshot?.deviceAddress

        val episodes = data.sleepEpisodes
            .filter { row -> address == null || row.deviceAddress == address }
            .mapNotNull { row ->
                val start = row.startMs ?: return@mapNotNull null
                val end = row.endMs ?: return@mapNotNull null
                if (end <= start) return@mapNotNull null
                val combined = data.sleepCombined.firstOrNull { summary ->
                    summary.dataUuid == row.id ||
                        (summary.startMs == start && summary.endMs == end)
                }
                val stages = data.sleepStages
                    .filter { stage ->
                        stage.deviceAddress == row.deviceAddress && stage.sleepId == row.id
                    }
                    .mapNotNull { stage ->
                        val kind = stage.kind ?: return@mapNotNull null
                        val clippedStart = maxOf(stage.startMs, start)
                        val clippedEnd = minOf(stage.endMs, end)
                        if (clippedEnd <= clippedStart) return@mapNotNull null
                        SleepStageDetail(
                            kind = kind,
                            minutes = ((clippedEnd - clippedStart) / MINUTE_MS).toInt(),
                            start = clippedStart,
                            end = clippedEnd,
                        )
                    }
                    .sortedBy { it.start }
                SleepEpisodeDetail(
                    id = row.id,
                    start = start,
                    end = end,
                    score = row.sleepScore ?: combined?.sleepScore,
                    efficiency = row.sleepEfficiency ?: combined?.efficiency,
                    stages = stages,
                )
            }
            .sortedBy { it.start }

        return SleepDetail(
            episodes = episodes,
            lastScore = snapshot?.sleepScore?.takeIf { it in 0..100 }
                ?: episodes.lastOrNull()?.score?.takeIf { it in 0..100 },
            hasData = episodes.isNotEmpty(),
        )
    }

    private fun buildSleepSchedule(
        episodes: List<SleepCodec.Episode>,
        today: Long,
        zoneOffsetMillis: Int,
    ): SleepSchedule? {
        val firstDay = today - (SCHEDULE_DAYS - 1)
        val recent = episodes.filter { episode ->
            val day = HealthCalendar.localDay(episode.end, zoneOffsetMillis)
            day in firstDay..today
        }
        if (recent.isEmpty()) return null
        val bedtimes = recent.map { episode ->
            val minutes = (localMillisOfDay(episode.start, zoneOffsetMillis) / MINUTE_MS).toInt()
            // Treat early-morning hours as the tail of the previous night's bedtime.
            if (minutes < NOON_MINUTES) minutes + MINUTES_PER_DAY else minutes
        }
        val wakeTimes = recent.map { episode ->
            (localMillisOfDay(episode.end, zoneOffsetMillis) / MINUTE_MS).toInt()
        }
        return SleepSchedule(
            averageBedtimeMinutes = HealthCalendar.normalizeMinutes(
                HealthMetrics.averageRounded(bedtimes),
            ),
            averageWakeTimeMinutes = HealthCalendar.normalizeMinutes(
                HealthMetrics.averageRounded(wakeTimes),
            ),
            nightCount = recent.size,
        )
    }

    private fun buildDailyMinutes(
        episodes: List<SleepCodec.Episode>,
        stages: List<SleepCodec.Stage>,
        today: Long,
        zoneOffsetMillis: Int,
        todaySleepMinutes: Int?,
    ): Map<Long, Long> {
        val episodesByDay = episodes
            .filter { HealthCalendar.localDay(it.end, zoneOffsetMillis) <= today }
            .groupBy { HealthCalendar.localDay(it.end, zoneOffsetMillis) }
        val minutesByDay = episodesByDay.mapValues { (_, dayEpisodes) ->
            (SleepCodec.durationMillis(dayEpisodes, stages) / MINUTE_MS).coerceAtLeast(0L)
        }.toMutableMap()
        if (todaySleepMinutes != null) {
            minutesByDay[today] = todaySleepMinutes.coerceAtLeast(0).toLong()
        }
        return minutesByDay
    }

    private fun buildDailyTrend(
        daily: Map<Long, Long>,
        today: Long,
    ): List<SleepPeriod> {
        val firstDay = today - (TREND_DAYS - 1)
        val currentYear = HealthCalendar.civilDateFromDays(today).first
        return (firstDay..today).map { day ->
            SleepPeriod(
                label = if (day == today) {
                    "Today"
                } else {
                    HealthCalendar.formatDateLabel(day, currentYear)
                },
                minutes = (daily[day] ?: 0L)
                    .coerceAtMost(Int.MAX_VALUE.toLong())
                    .toInt(),
            )
        }
    }

    private fun buildWeekly(daily: Map<Long, Long>, today: Long): List<SleepPeriod> {
        val currentWeekStart = HealthCalendar.weekStart(today)
        val earliestWeekStart = daily.keys.minOrNull()?.let(HealthCalendar::weekStart)
            ?: currentWeekStart
        val firstWeekStart = minOf(
            currentWeekStart - DAYS_PER_WEEK.toLong() * (TREND_WEEKS - 1),
            earliestWeekStart,
        )
        val currentYear = HealthCalendar.civilDateFromDays(today).first
        val weeks = mutableListOf<SleepPeriod>()
        var weekStart = firstWeekStart
        while (weekStart <= currentWeekStart) {
            var minutes = 0L
            for (offset in 0 until DAYS_PER_WEEK) {
                minutes += daily[weekStart + offset] ?: 0L
            }
            weeks += SleepPeriod(
                label = HealthCalendar.formatDateLabel(weekStart, currentYear),
                minutes = minutes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            )
            weekStart += DAYS_PER_WEEK
        }
        return weeks
    }

    private fun buildMonthly(daily: Map<Long, Long>, today: Long): List<SleepPeriod> {
        val currentMonth = HealthCalendar.monthIndex(today)
        val earliestMonth = daily.keys.minOrNull()?.let(HealthCalendar::monthIndex)
            ?: currentMonth
        val firstMonth = minOf(
            currentMonth - (TREND_MONTHS - 1),
            earliestMonth,
        )
        val minutesByMonth = mutableMapOf<Long, Long>()
        daily.forEach { (day, minutes) ->
            val month = HealthCalendar.monthIndex(day)
            minutesByMonth[month] = (minutesByMonth[month] ?: 0L) + minutes
        }
        val months = mutableListOf<SleepPeriod>()
        var month = firstMonth
        while (month <= currentMonth) {
            months += SleepPeriod(
                label = HealthCalendar.formatMonthLabel(month),
                minutes = (minutesByMonth[month] ?: 0L)
                    .coerceAtMost(Int.MAX_VALUE.toLong())
                    .toInt(),
            )
            month++
        }
        return months
    }

    private fun buildTimeline(
        episode: SleepCodec.Episode?,
        stages: List<SleepCodec.Stage>,
        zoneOffsetMillis: Int,
    ): Timeline {
        if (episode == null) return Timeline()
        val startMinutes = (localMillisOfDay(episode.start, zoneOffsetMillis) / MINUTE_MS).toInt()
        val durationMinutes = ((episode.end - episode.start) / MINUTE_MS).toInt()
        if (durationMinutes <= 0) return Timeline()
        val endMinutes = startMinutes + durationMinutes
        val segments = stages
            .filter { sleep ->
                sleep.sleepId == episode.id && sleep.start < episode.end && sleep.end > episode.start
            }
            .mapNotNull { stage ->
                val categoryIndex = when (stage.kind) {
                    SleepCodec.AWAKE -> 0
                    SleepCodec.REM -> 1
                    SleepCodec.LIGHT -> 2
                    SleepCodec.DEEP -> 3
                    else -> return@mapNotNull null
                }
                val clippedStart = maxOf(stage.start, episode.start)
                val clippedEnd = minOf(stage.end, episode.end)
                val segmentStart = startMinutes +
                    ((clippedStart - episode.start) / MINUTE_MS).toInt()
                val segmentEnd = startMinutes +
                    ((clippedEnd - episode.start) / MINUTE_MS).toInt()
                if (segmentEnd > segmentStart) {
                    SleepStageSegment(categoryIndex, segmentStart, segmentEnd)
                } else {
                    null
                }
            }
            .sortedBy { it.startMinutes }
        return Timeline(
            segments = segments,
            startMinutes = startMinutes,
            endMinutes = endMinutes,
        )
    }
}
