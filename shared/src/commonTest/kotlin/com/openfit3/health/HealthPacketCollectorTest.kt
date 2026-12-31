package com.openfit3.health

import com.openfit3.protocol.core.SapCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HealthPacketCollectorTest {
    private var now = 1_800_000_000_000L

    private fun le4(value: Int) = byteArrayOf(
        value.toByte(), (value ushr 8).toByte(), (value ushr 16).toByte(), (value ushr 24).toByte(),
    )

    private fun time(millis: Long): ByteArray = le4((millis / 1000L - 631_152_000L).toInt())

    private fun field(id: Int, value: ByteArray) = byteArrayOf(id.toByte()) + value

    private fun packet(type: Int, vararg fields: ByteArray): ByteArray {
        val record = fields.fold(byteArrayOf()) { acc, next -> acc + next }
        return byteArrayOf(0x82.toByte(), 3, 0xe0.toByte(), 1, 0, type.toByte(), 0) +
            le4(record.size) + record + byteArrayOf(5, 0)
    }

    private fun feed(collector: HealthPacketCollector, message: ByteArray, mtu: Int = 500) {
        SapCodec.encodeMessage(SapCodec.SERVICE_HEALTH, message, mtu).forEach {
            collector.handleNotification(it)
        }
    }

    @Test
    fun collectsHeartRateStressAndSpo2SamplesFromHealthFrames() {
        val collector = HealthPacketCollector(nowMillis = { now })

        feed(
            collector,
            packet(
                10,
                field(1, time(now - 120_000L)),
                field(2, time(now - 60_000L)),
                field(32, byteArrayOf(75)),
                field(33, byteArrayOf(60)),
                field(34, byteArrayOf(90)),
            ),
        )
        feed(
            collector,
            packet(
                19,
                field(1, time(now - 60_000L)),
                field(96, byteArrayOf(42)),
                field(102, byteArrayOf(20)),
                field(103, byteArrayOf(70)),
            ),
        )
        feed(
            collector,
            packet(
                112,
                field(1, time(now - 30_000L)),
                field(169, byteArrayOf(97)),
            ),
        )

        val snapshot = collector.snapshot()
        assertEquals(
            listOf(HealthHeartRateSample(now - 60_000L, 75, 60, 90)),
            snapshot.heartRateSamples,
        )
        assertEquals(
            listOf(HealthStressSample(now - 60_000L, 42, 20, 70)),
            snapshot.stressSamples,
        )
        assertEquals(
            listOf(HealthSpo2Sample(now - 30_000L, 97)),
            snapshot.spo2Samples,
        )
    }

    @Test
    fun reassemblesFragmentedFramesAndDeduplicatesSamples() {
        val collector = HealthPacketCollector(nowMillis = { now })
        val first = packet(
            10,
            field(1, time(now - 120_000L)),
            field(2, time(now - 60_000L)),
            field(32, byteArrayOf(75)),
        )
        // Low MTU forces SAP fragmentation and reassembly.
        feed(collector, first, mtu = 20)
        assertEquals(listOf(75), collector.snapshot().heartRateSamples.map { it.bpm })

        val updated = packet(
            10,
            field(1, time(now - 120_000L)),
            field(2, time(now - 60_000L)),
            field(32, byteArrayOf(80)),
        )
        feed(collector, updated, mtu = 500)
        val snapshot = collector.snapshot()
        assertEquals(listOf(HealthHeartRateSample(now - 60_000L, 80, null, null)), snapshot.heartRateSamples)
        assertEquals(1, snapshot.heartRateSamples.size)
    }

    @Test
    fun ignoresOutOfRangeSamplesAndClearsOnReset() {
        val collector = HealthPacketCollector(nowMillis = { now })
        feed(
            collector,
            packet(
                10,
                field(1, time(now - 3 * 24 * 60 * 60_000L)),
                field(2, time(now - 2 * 24 * 60 * 60_000L)),
                field(32, byteArrayOf(75)),
            ),
        )
        feed(
            collector,
            packet(
                112,
                field(1, time(now - 30_000L)),
                field(169, byteArrayOf(40)),
            ),
        )
        assertTrue(collector.snapshot().heartRateSamples.isEmpty())
        assertTrue(collector.snapshot().spo2Samples.isEmpty())

        feed(
            collector,
            packet(
                112,
                field(1, time(now - 30_000L)),
                field(169, byteArrayOf(97)),
            ),
        )
        assertEquals(1, collector.snapshot().spo2Samples.size)
        collector.reset()
        assertTrue(collector.snapshot().spo2Samples.isEmpty())
    }

    @Test
    fun ignoresCapabilityAndNonHealthServices() {
        val collector = HealthPacketCollector(nowMillis = { now })
        val capability = ByteArray(105).also {
            it[0] = 104
            it[1] = SapCodec.CAPABILITY_REQUEST.toByte()
        }
        collector.handleNotification(capability)
        SapCodec.encodeMessage(
            SapCodec.SERVICE_SETTINGS,
            byteArrayOf(0x22, 0x01, 0x02),
            500,
        ).forEach(collector::handleNotification)
        assertTrue(collector.snapshot().heartRateSamples.isEmpty())
        assertTrue(collector.snapshot().stressSamples.isEmpty())
        assertTrue(collector.snapshot().spo2Samples.isEmpty())
    }
}
