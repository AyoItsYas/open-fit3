package com.openfit3.protocol

import com.openfit3.protocol.codec.SleepCodec
import com.openfit3.protocol.core.ByteWriter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SleepCodecTest {
    private fun le4(value: Int) = byteArrayOf(
        value.toByte(), (value ushr 8).toByte(), (value ushr 16).toByte(), (value ushr 24).toByte(),
    )

    private fun time(millis: Long): ByteArray = le4((millis / 1000L - 631_152_000L).toInt())

    private fun field(id: Int, value: ByteArray) = byteArrayOf(id.toByte()) + value

    private fun lengthPrefixed(type: Int, vararg fields: ByteArray): ByteArray {
        val record = fields.fold(byteArrayOf()) { acc, next -> acc + next }
        return byteArrayOf(0x82.toByte(), 3, 0xe0.toByte(), 1, 0, type.toByte(), 0) +
            le4(record.size) + record
    }

    private fun fixed(type: Int, vararg fields: ByteArray): ByteArray {
        val record = fields.fold(byteArrayOf()) { acc, next -> acc + next }
        return byteArrayOf(0x82.toByte(), 3, 0xe0.toByte(), 1, 0, type.toByte(), 0) + record
    }

    @Test
    fun decodesRealCapturedSleepEpisode() {
        // Field contents are the exact record from a captured Fit3 frame
        // (uuid "179859380171985\0", efficiency 3.0, has-sleep-data -1, extra-data STATE).
        val packet = lengthPrefixed(
            16,
            field(117, "179859380171985\u0000".toByteArray()),
            field(5, time(1798570970000L)),
            field(1, time(1798570970000L)),
            field(2, time(1798593802000L)),
            field(3, le4(19800000)),
            field(80, le4(3.0f.toRawBits())),
            field(81, byteArrayOf(0xff.toByte())),
            field(86, byteArrayOf(0x01)),
            field(151, le4(100032)),
            field(153, le4(100032)),
        )

        val records = SleepCodec.merge(emptyList(), emptyList(), packet, 1798600000000L)
        val episode = records.episodes.single()

        assertEquals("00353839-3137-3130-3833-393538393731", episode.id)
        assertEquals(1798570970000L, episode.start)
        assertEquals(1798593802000L, episode.end)
        assertEquals(3.0, episode.efficiency)
        assertEquals(-1, episode.hasSleepData)
        assertEquals(SleepCodec.SleepResultType.STATE, episode.extraData)
        assertEquals(19800000L, episode.timeOffsetMillis)
        assertNull(episode.score)
    }

    @Test
    fun sixteenByteIdentityFieldsUseSamsungUuidFormat() {
        val packet = lengthPrefixed(18, field(83, ByteArray(16) { 0xAB.toByte() }))
        val data = assertNotNull(SleepCodec.parseSleepData(packet)).single()
        assertEquals("abababab-abab-abab-abab-abababababab", data.sleepUuid)
    }

    @Test
    fun decodesStageUsingFixedEightFieldLayout() {
        val nightStart = 1798570970000L
        val nightEnd = 1798593802000L
        val stagePacket = fixed(
            17,
            field(1, time(nightStart)),
            field(2, time(nightEnd)),
            field(3, le4(0)),
            field(5, time(nightEnd)),
            field(82, le4(SleepCodec.DEEP)),
            field(85, ByteArray(16) { 0x11 }),
            field(151, le4(1)),
            field(153, le4(1)),
        )
        val stage = assertNotNull(SleepCodec.parseStages(stagePacket)).single()
        assertEquals(nightStart, stage.start)
        assertEquals(nightEnd, stage.end)
        assertEquals(SleepCodec.DEEP, stage.kind)
        assertEquals("11111111-1111-1111-1111-111111111111", stage.sleepId)
    }

    @Test
    fun decodesCombinedSummary() {
        val packet = lengthPrefixed(
            137,
            field(117, ByteArray(16) { 0x2 }),
            field(16, le4(5)),                 // quality
            field(17, le4(82.5f.toRawBits())), // efficiency
            field(22, le4(78)),                 // sleep score
            field(23, le4(308)),                // sleep duration 308 min
            field(24, le4(4)),                  // sleep cycle
            field(26, le4(70.0f.toRawBits())),  // physical recovery
            field(27, le4(65.0f.toRawBits())),  // mental recovery
            field(25, le4(2.5f.toRawBits())),   // movement awakening
            field(28, le4(1)),                  // factor 01
            field(35, le4(9)),                  // factor 08 (still a 4-byte slot)
            field(39, le4(4)),                  // extra_data
            field(1, time(1798570970000L)),
            field(2, time(1798593802000L)),
            field(3, le4(19800000)),
        )
        val combined = assertNotNull(SleepCodec.parseCombined(packet)).single()
        assertEquals(5, combined.quality)
        assertEquals(82.5f, combined.efficiency?.toFloat())
        assertEquals(78, combined.sleepScore)
        assertEquals(308, combined.sleepDurationMin)
        assertEquals(4, combined.sleepCycle)
        assertEquals(70.0f, combined.physicalRecovery?.toFloat())
        assertEquals(65.0f, combined.mentalRecovery?.toFloat())
        assertEquals(1, combined.factors[0])
        assertEquals(9, combined.factors[7])
    }

    @Test
    fun decodesSnoringAndGoal() {
        val start = 1798570970000L
        val end = 1798593802000L

        // Snoring duration is an 8-byte little-endian field.
        val snoring = assertNotNull(
            SleepCodec.parseSnoring(
                fixed(
                    140,
                    field(1, time(start)),
                    field(2, time(end)),
                    field(3, le4(0)),
                    field(5, time(end)),
                    field(16, ByteArray(8) { index -> if (index == 0) 0xff.toByte() else 0.toByte() }),
                    field(117, ByteArray(16) { 0x3 }),
                    field(151, le4(1)),
                    field(153, le4(1)),
                ),
            ),
        ).single()
        assertEquals(255L, snoring.durationSec)

        val goal = assertNotNull(
            SleepCodec.parseGoal(
                fixed(
                    138,
                    field(117, ByteArray(16) { 0x4 }),
                    field(5, time(end)),
                    field(16, time(end)),
                    field(17, le4(23 * 60 * 60 * 1000)),
                    field(18, le4(7 * 60 * 60 * 1000)),
                    field(19, le4(8 * 60 * 60 * 1000)),
                    field(151, le4(1)),
                    field(153, le4(1)),
                ),
            ),
        ).single()
        assertEquals(7 * 60 * 60 * 1000, goal.wakeUpTime)
    }

    @Test
    fun decodesRawBinning() {
        val body = ByteWriter()
        repeat(7) { body.le16(10 + it) }
        body.le32(1) // one RRI sample
        body.u8(90).u8(1).le16(800)

        val record = field(117, ByteArray(16) { 0x6 }) +
            field(83, ByteArray(16) { 0x7 }) +
            byteArrayOf(173.toByte()) + le4(body.toByteArray().size) + body.toByteArray()
        val packet = byteArrayOf(0x82.toByte(), 3, 0xe0.toByte(), 1, 0, 139.toByte(), 0) +
            le4(record.size) + record

        val raw = assertNotNull(SleepCodec.parseRawData(packet)).single()
        assertEquals("06060606-0606-0606-0606-060606060606", raw.dataUuid)
        assertEquals("07070707-0707-0707-0707-070707070707", raw.sleepUuid)
        val bin = raw.bins.single()
        assertEquals(listOf(10, 11, 12, 13, 14, 15, 16), bin.acc)
        assertEquals(listOf(listOf(90, 1, 800)), bin.rri)
    }

    @Test
    fun decodesMultipleStageParametersInOneSyncFrame() {
        val nightStart = 1798570970000L
        fun stageRecord(stage: Int, start: Long, end: Long): ByteArray =
            byteArrayOf(0) +
                field(1, time(start)) + field(2, time(end)) +
                field(3, le4(0)) + field(5, time(end)) +
                field(82, le4(stage)) + field(85, ByteArray(16) { 0x11 }) +
                field(151, le4(1)) + field(153, le4(1))
        val frame =
            byteArrayOf(0x82.toByte(), 4, 0xe0.toByte(), 1, 0, 17) +
                stageRecord(SleepCodec.LIGHT, nightStart, nightStart + 60_000L) +
                byteArrayOf(17) +
                stageRecord(SleepCodec.DEEP, nightStart + 60_000L, nightStart + 120_000L) +
                byteArrayOf(5, 0)
        val stages = assertNotNull(SleepCodec.parseStages(frame))
        assertEquals(listOf(SleepCodec.LIGHT, SleepCodec.DEEP), stages.map { it.kind })
    }

    @Test
    fun rejectsUnknownField() {
        val packet = lengthPrefixed(16, field(117, ByteArray(16) { 1 }), field(99, le4(0)))
        assertTrue(SleepCodec.merge(emptyList(), emptyList(), packet, 1798600000000L).episodes.isEmpty())
    }
}
