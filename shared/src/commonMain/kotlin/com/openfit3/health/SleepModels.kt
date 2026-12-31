package com.openfit3.health

/** One stage interval's total duration (minutes) within a sleep episode. */
data class SleepStageDetail(
    val kind: Int,
    val minutes: Int,
    val start: Long = 0L,
    val end: Long = 0L,
)

/** A single persisted sleep episode with its stage breakdown. */
data class SleepEpisodeDetail(
    val id: String,
    val start: Long,
    val end: Long,
    val score: Int?,
    val efficiency: Double?,
    val stages: List<SleepStageDetail>,
) {
    val durationMinutes: Int get() = ((end - start) / 60_000L).toInt()
    val hasStages: Boolean get() = stages.isNotEmpty()
}

/** All persisted sleep data shown by the sleep screen. */
data class SleepDetail(
    val episodes: List<SleepEpisodeDetail> = emptyList(),
    val lastScore: Int? = null,
    val hasData: Boolean = false,
)

/** One aggregated sleep period (for example a day, week, or month) on the health screen. */
data class SleepPeriod(
    val label: String,
    val minutes: Int,
)

/** A sleep stage interval in absolute timeline minutes. */
data class SleepStageSegment(
    val categoryIndex: Int,
    val startMinutes: Int,
    val endMinutes: Int,
)

/** Average bedtime and wake time (minutes from local midnight) over recent nights. */
data class SleepSchedule(
    val averageBedtimeMinutes: Int,
    val averageWakeTimeMinutes: Int,
    val nightCount: Int,
)
