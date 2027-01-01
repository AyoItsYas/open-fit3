package com.openfit3.health

import com.openfit3.health.metrics.HealthMetrics
import com.openfit3.protocol.codec.HealthConstants
import com.openfit3.protocol.codec.VitalCodec
import com.openfit3.protocol.core.SapCodec
import com.openfit3.protocol.core.SapReassembler
import com.openfit3.protocol.session.LargeDataAssembler

/**
 * Pipeline-side extractor for detailed watch samples that the protocol state machine does not
 * retain (it only exposes the latest heart-rate, stress, and SpO2 values).
 *
 * This lives outside `protocol/codec`: codecs stay stateless decoders, while this collector
 * reassembles incoming SAP frames and accumulates history for database persistence.
 */
class HealthPacketCollector(
    private val nowMillis: () -> Long,
    private val maxAgeMillis: Long = DEFAULT_MAX_AGE_MILLIS,
    private val maxFutureMillis: Long = DEFAULT_MAX_FUTURE_MILLIS,
) {
    private val assembler = SapReassembler()
    private val largeData = LargeDataAssembler()
    private val heartRates = sortedMapOf<Long, HealthHeartRateSample>()
    private val stresses = sortedMapOf<Long, HealthStressSample>()
    private val spo2s = sortedMapOf<Long, HealthSpo2Sample>()

    fun handleNotification(data: ByteArray) {
        if (data.size == 105 && (data[1].toInt() and 0xff) == SapCodec.CAPABILITY_REQUEST) return
        val fragment = runCatching { SapCodec.decodeFrame(data) }.getOrNull() ?: return
        val (serviceId, message) = assembler.push(fragment) ?: return
        if (serviceId != SapCodec.SERVICE_HEALTH) return
        collect(message)
    }

    fun snapshot(): WatchHealthSamples = WatchHealthSamples(
        heartRateSamples = heartRates.values.toList(),
        stressSamples = stresses.values.toList(),
        spo2Samples = spo2s.values.toList(),
    )

    fun reset() {
        assembler.reset()
        largeData.reset()
        heartRates.clear()
        stresses.clear()
        spo2s.clear()
    }

    private fun collect(message: ByteArray) {
        val payload = resolvePayload(message) ?: return
        val samples = VitalCodec.parse(payload) ?: return
        val now = nowMillis()
        val oldest = now - maxAgeMillis
        val newest = now + maxFutureMillis
        samples.groupBy { it.type }.forEach { (type, typeSamples) ->
            if (type !in COLLECTED_TYPES) return@forEach
            val valid = typeSamples.filter { it.isMeasuredWithin(oldest, newest) }
            when (type) {
                HealthConstants.DATA_HEART_RATE -> collectHeartRates(valid)
                HealthConstants.DATA_STRESS -> collectStress(valid)
                HealthConstants.DATA_OXYGEN_SATURATION -> collectSpo2(valid)
            }
        }
    }

    private fun resolvePayload(message: ByteArray): ByteArray? {
        val large = largeData.accept(message)
        return if (large != null) large.payload else message
    }

    private fun VitalCodec.Sample.isMeasuredWithin(oldest: Long, newest: Long): Boolean =
        measuredAt?.let { it in oldest..newest } == true

    private fun collectHeartRates(samples: List<VitalCodec.Sample>) {
        val range = HealthMetrics.VALID_HEART_RATE_RANGE
        samples.forEach { sample ->
            val at = sample.measuredAt ?: return@forEach
            val bpm = sample.value?.takeIf { it in range } ?: return@forEach
            heartRates[at] = HealthHeartRateSample(
                recordedAt = at,
                bpm = bpm,
                minBpm = sample.min?.takeIf { it in range },
                maxBpm = sample.max?.takeIf { it in range },
            )
        }
    }

    private fun collectStress(samples: List<VitalCodec.Sample>) {
        val range = HealthMetrics.VALID_STRESS_RANGE
        samples.forEach { sample ->
            val at = sample.measuredAt ?: return@forEach
            val value = sample.value?.takeIf { it in range } ?: return@forEach
            stresses[at] = HealthStressSample(
                recordedAt = at,
                value = value,
                minValue = sample.min?.takeIf { it in range },
                maxValue = sample.max?.takeIf { it in range },
            )
        }
    }

    private fun collectSpo2(samples: List<VitalCodec.Sample>) {
        val range = HealthMetrics.VALID_SPO2_RANGE
        samples.forEach { sample ->
            val at = sample.measuredAt ?: return@forEach
            val percent = sample.value?.takeIf { it in range } ?: return@forEach
            spo2s[at] = HealthSpo2Sample(recordedAt = at, percent = percent)
        }
    }

    companion object {
        private const val DEFAULT_MAX_AGE_MILLIS = 24 * 60 * 60_000L
        private const val DEFAULT_MAX_FUTURE_MILLIS = 5 * 60_000L
        private val COLLECTED_TYPES = setOf(
            HealthConstants.DATA_HEART_RATE,
            HealthConstants.DATA_STRESS,
            HealthConstants.DATA_OXYGEN_SATURATION,
        )
    }
}
