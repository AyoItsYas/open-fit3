package com.openfit3.health

/** Historical watch samples extracted from health packets by the data pipeline. */
data class HealthHeartRateSample(
    val recordedAt: Long,
    val bpm: Int,
    val minBpm: Int?,
    val maxBpm: Int?,
)

data class HealthStressSample(
    val recordedAt: Long,
    val value: Int,
    val minValue: Int?,
    val maxValue: Int?,
)

data class HealthSpo2Sample(
    val recordedAt: Long,
    val percent: Int,
)

data class WatchHealthSamples(
    val heartRateSamples: List<HealthHeartRateSample> = emptyList(),
    val stressSamples: List<HealthStressSample> = emptyList(),
    val spo2Samples: List<HealthSpo2Sample> = emptyList(),
)
