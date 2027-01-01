package com.openfit3.protocol

import com.openfit3.protocol.codec.DeviceInfoCodec
import com.openfit3.protocol.codec.FoodGoalCodec
import com.openfit3.protocol.codec.HealthCodec
import com.openfit3.protocol.codec.HealthEvent
import com.openfit3.protocol.codec.HealthState
import com.openfit3.protocol.session.LargeDataAssembler
import com.openfit3.protocol.codec.SleepCodec
import com.openfit3.protocol.codec.WaterCodec
import com.openfit3.protocol.core.ByteWriter
import com.openfit3.protocol.core.SaMessageCodec
import com.openfit3.protocol.core.hexToBytes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HealthCodecTest {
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

    private val now = utcMillis(2026, 9, 27, 8, 0)

    @Test
    fun repliesToRealGmCapabilityRequest() {
        val request = byteArrayOf(
            0xa2.toByte(), 0x02,
            0xe0.toByte(), 0x17, 0x27,
            0xe1.toByte(), 0x2d, 0x01,
        )
        val result = HealthCodec.handle(HealthState(), request, 100L)
        assertTrue(result.state.sessionReady)
        assertEquals(301, result.state.healthProtocolVersion)
        assertEquals(HealthEvent.GM_CAPABILITY_REQUEST, result.event)
        val reply = requireNotNull(result.reply)
        assertEquals(0xe2, reply[0].toInt() and 0xff)
        assertEquals(6, reply[1].toInt() and 0xff)
    }

    @Test
    fun repliesToWearableCapabilityAndEchoesSequence() {
        val request = byteArrayOf(
            0xa0.toByte(), 0x17,
            0xe0.toByte(), 0x3a, 0x27,
            0xa0.toByte(), 0x01,
            0xa1.toByte(), 0x04, 0x33,
            0xa3.toByte(), 0x11,
        )
        val result = HealthCodec.handle(HealthState(), request, 100L)
        assertEquals(HealthEvent.WEARABLE_CAPABILITY_REQUEST, result.event)
        val reply = requireNotNull(result.reply)
        assertEquals(0xe0, reply[0].toInt() and 0xff)
        assertEquals(0xe0, reply[2].toInt() and 0xff)
        assertEquals(0x3a, reply[3].toInt() and 0xff)
        assertEquals(0x27, reply[4].toInt() and 0xff)
        assertTrue(reply.size > 40)
        assertTrue(reply.any { (it.toInt() and 0xff) == 0xc3 })
    }

    @Test
    fun wearableCapabilityMatchesStockSamsungHealth704Shape() {
        val request = byteArrayOf(
            0xa0.toByte(), 0x17,
            0xe0.toByte(), 0x3a, 0x27,
            0xa0.toByte(), 0x01,
            0xa1.toByte(), 0x04, 0x33,
            0xa3.toByte(), 0x11,
        )
        val reply = requireNotNull(HealthCodec.handle(HealthState(), request, 100L).reply)
        // Stock SHealth 7.1.4.003 base response does not send a request manifest (B2).
        assertTrue(reply.none { (it.toInt() and 0xff) == 0xb2 })
        // Binning carries the stock pedometer bin only; sleep binning is 0.
        val ae = reply.indexOfFirst { (it.toInt() and 0xff) == 0xae }
        assertTrue(ae > 0)
        assertContentEquals(
            byteArrayOf(0xae.toByte(), 1, 4, 3, 0),
            reply.copyOfRange(ae, ae + 5),
        )
        // Tracker feature advertises sleep_message version 1001 so the watch enables
        // detailed sleep staging and stage sync.
        val b3 = reply.indexOfFirst { (it.toInt() and 0xff) == 0xb3 }
        assertTrue(b3 > 0)
        assertContentEquals(
            byteArrayOf(0xb3.toByte(), 4, 1, 12, 0xe9.toByte(), 3),
            reply.copyOfRange(b3, b3 + 6),
        )
        // Wearable message version is 5.03 (not 5.18).
        val c3 = reply.indexOfFirst { (it.toInt() and 0xff) == 0xc3 }
        assertTrue(c3 > 0)
        assertContentEquals(
            byteArrayOf(0xc3.toByte(), 1, 1, 3, 1, 2, 5, 3, 4, 0x10, 0x27),
            reply.copyOfRange(c3, c3 + 11),
        )
    }

    @Test
    fun combinedSleepEnrichesEpisodeScoreEfficiencyAndRem() {
        val start = utcMillis(2026, 11, 2, 23, 0)
        val end = utcMillis(2026, 11, 3, 7, 0)
        fun le4(value: Int) = byteArrayOf(
            value.toByte(), (value ushr 8).toByte(), (value ushr 16).toByte(), (value ushr 24).toByte(),
        )
        fun time(millis: Long) = le4((millis / 1000L - 631_152_000L).toInt())
        fun field(id: Int, value: ByteArray) = byteArrayOf(id.toByte()) + value
        fun lengthPrefixed(type: Int, vararg fields: ByteArray): ByteArray {
            val record = fields.fold(byteArrayOf()) { acc, next -> acc + next }
            return byteArrayOf(0x82.toByte(), 3, 0xe0.toByte(), 1, 0, type.toByte(), 0) +
                le4(record.size) + record
        }
        val uuid = ByteArray(16) { 0x2 }
        val episodePacket = lengthPrefixed(
            16,
            field(117, uuid), field(1, time(start)), field(2, time(end)),
            field(3, le4(0)), field(5, time(end)),
        )
        val combinedPacket = lengthPrefixed(
            137,
            field(117, uuid), field(1, time(start)), field(2, time(end)),
            field(17, le4(82.5f.toRawBits())), field(22, le4(78)),
            field(40, le4(95)),
        )
        val episode = HealthCodec.handle(HealthState(), episodePacket, end + 60_000L).state
        val combined = HealthCodec.handle(episode, combinedPacket, end + 60_000L).state
        val row = combined.sleepEpisodes.single()
        assertEquals(78, row.score)
        assertEquals(82.5, row.efficiency)
        assertEquals(95, row.totalRemDurationMin)
        assertEquals(78, combined.sleepScore)
    }

    @Test
    fun acknowledgesSyncDataWithSequence() {
        val request = byteArrayOf(0x82.toByte(), 3, 0xe0.toByte(), 0x6d, 0x28, 0x07)
        val result = HealthCodec.handle(HealthState(), request, 100L)
        assertEquals(HealthEvent.SYNC_DATA, result.event)
        assertContentEquals(
            byteArrayOf(0x42, 0x02, 0xe0.toByte(), 0x6d, 0x28, 0x04, 0x02, 0x01, 0x01),
            result.reply,
        )
    }

    @Test
    fun requestDataResponseEchoesSequence() {
        val request = byteArrayOf(
            0x03, 0xe0.toByte(), 0x4c, 0x27, 0x04, 0x02, 0x01, 0x01,
            0x05, 0x19, 0x01, 0x19, 0x02, 0x4c, 0x27,
        )
        val result = HealthCodec.handle(HealthState(), request, 100L)
        assertEquals(HealthEvent.REQUEST_DATA, result.event)
        assertContentEquals(
            byteArrayOf(0x43, 0xe0.toByte(), 0x4c, 0x27, 0x04, 0x02, 0x01, 0x01),
            result.reply,
        )
    }

    @Test
    fun requestDataMatchesStockDeviceInfoRequest() {
        val timestamp = (631_152_000L + 1_234_567L) * 1000L
        val request = HealthCodec.requestData(10001, timestamp)
        assertEquals(31, request.size)
        assertEquals(
            listOf(3, 0xe0, 0x11, 0x27, 5, 25, 1, 0, 2, 0, 0, 3, 4, 51),
            request.take(14).map { it.toInt() and 0xff },
        )
        assertEquals(1_234_567, SaMessageCodec.readLeInt(request, 25))
        assertEquals(10001, HealthCodec.sequence(request))
    }

    @Test
    fun checkStatusRequestHasOfficialFieldCount() {
        val request = HealthCodec.checkStatusRequest(10001)
        assertEquals(listOf(0x01, 0x01, 0xe0, 0x11, 0x27), request.map { it.toInt() and 0xff })
        assertEquals(0x34, HealthCodec.mobileCapabilityRequest.single().toInt() and 0xff)
    }

    @Test
    fun parsesDataFeatureAfterLeadingDeviceInfo() {
        val record = field(1, time(now - 120_000L)) + field(2, time(now - 60_000L)) +
            field(32, byteArrayOf(75))
        val frame = byteArrayOf(0x82.toByte(), 3, 0xe0.toByte(), 1, 0, 5, 0, 10, 0) +
            le4(record.size) + record
        val result = HealthCodec.handle(HealthState(), frame, now)
        assertEquals(75, result.state.heartRate)
    }

    @Test
    fun heartRateUsesOneByteMeasurement() {
        val bytes = packet(
            10,
            field(1, time(now - 120_000L)), field(2, time(now - 60_000L)),
            field(32, byteArrayOf(75)), field(33, byteArrayOf(60)), field(34, byteArrayOf(90)),
        )
        val result = HealthCodec.handle(HealthState(), bytes, now)
        assertEquals(75, result.state.heartRate)
        assertEquals(60, result.state.heartRateMin)
        assertEquals(90, result.state.heartRateMax)
        assertEquals(now - 60_000L, result.state.heartRateAt)
    }

    @Test
    fun stressAndOxygenUseOneByteMeasurements() {
        val stress = packet(
            19,
            field(1, time(now - 60_000L)), field(96, byteArrayOf(42)),
            field(102, byteArrayOf(20)), field(103, byteArrayOf(70)),
        )
        val oxygen = packet(
            112,
            field(1, time(now - 30_000L)), field(169, byteArrayOf(97)), field(170, byteArrayOf(78)),
        )
        val first = HealthCodec.handle(HealthState(), stress, now)
        val second = HealthCodec.handle(first.state, oxygen, now)
        assertEquals(42, second.state.stress)
        assertEquals(97, second.state.spo2)
        assertEquals(20, second.state.stressMin)
    }

    @Test
    fun malformedRecordIsRejected() {
        val bytes = packet(112, field(1, time(now)), field(169, byteArrayOf(98)))
        bytes[7] = 0x7f
        val result = HealthCodec.handle(HealthState(), bytes, now)
        assertNull(result.state.spo2)
    }

    @Test
    fun pedometerIntervalsMergePerMinute() {
        fun pedometerPacket(count: Int, start: Long): ByteArray {
            val writer = ByteWriter()
                .u8(0x82).u8(3).u8(0xe0).u8(1).u8(0).u8(7)
                .u8(0) // last record
            fun tagged(id: Int, value: Int) {
                writer.u8(id).le32(value)
            }
            tagged(5, ((start / 1000L) - 631_152_000L).toInt())
            tagged(1, ((start / 1000L) - 631_152_000L).toInt())
            tagged(2, 0)
            tagged(3, 0)
            tagged(16, count)
            tagged(17, 100f.toRawBits())
            tagged(18, 0)
            tagged(19, 5f.toRawBits())
            tagged(20, 0)
            tagged(21, count)
            tagged(22, 60_000)
            writer.u8(23).u8(0)
            return writer.toByteArray()
        }
        val start = now - 180_000L
        val first = HealthCodec.handle(HealthState(), pedometerPacket(100, start), now)
        val second = HealthCodec.handle(first.state, pedometerPacket(150, start), now)
        assertEquals(150, second.state.steps)
        assertTrue(second.state.stepsPartial)
        assertEquals(1, second.state.stepRecords.size)
    }

    @Test
    fun sleepVacationAndDayMath() {
        val zone = 0
        fun at(day: Int, hour: Int, minute: Int = 0) = utcMillis(2026, 10, day, hour, minute)
        val night = SleepCodec.Episode("n", at(2, 23), at(3, 7))
        val nap = SleepCodec.Episode("d", at(3, 14), at(3, 15))
        val epochDay = at(3, 0) / 86_400_000L
        assertEquals(listOf(night, nap), SleepCodec.forDay(listOf(night, nap), epochDay, zone))
        assertTrue(SleepCodec.isNight(night, zone))
        assertFalse(SleepCodec.isNight(nap, zone))
        assertEquals(540, SleepCodec.todayMinutes(listOf(night, nap), emptyList(), at(3, 18), zone))
    }

    @Test
    fun sleepStagePacketUsesFixedEightFieldLayout() {
        val nightStart = utcMillis(2026, 10, 2, 23, 0)
        val nightEnd = utcMillis(2026, 10, 3, 7, 0)
        fun stagePacket(): ByteArray =
            byteArrayOf(0x82.toByte(), 3, 0xe0.toByte(), 1, 0, 17, 0) +
                field(1, time(nightStart)) + field(2, time(nightEnd)) +
                field(3, le4(0)) + field(5, time(nightEnd)) +
                field(82, le4(SleepCodec.DEEP)) + field(85, ByteArray(16) { 1 }) +
                field(151, le4(1)) + field(153, le4(1))
        val stage = requireNotNull(SleepCodec.parseStages(stagePacket())).single()
        assertEquals(nightStart, stage.start)
        assertEquals(nightEnd, stage.end)
        assertEquals(SleepCodec.DEEP, stage.kind)
        assertEquals("01010101-0101-0101-0101-010101010101", stage.sleepId)
        val merged = SleepCodec.merge(emptyList(), emptyList(), stagePacket(), utcMillis(2026, 10, 3, 18, 0))
        assertEquals(1, merged.stages.size)
        val again = SleepCodec.merge(merged.episodes, merged.stages, stagePacket(), utcMillis(2026, 10, 3, 18, 0))
        assertEquals(merged, again)
    }

    @Test
    fun deviceInfoAndFoodGoalFramesAreStructured() {
        val deviceFrame = (
            "8202e0614005190119024c2703050304405d9645056a5e9645066a5e96450701"
            ).hexToBytes()
        val info = assertNotNull(DeviceInfoCodec.parse(deviceFrame))
        assertEquals(10060, info.deviceType)
        assertEquals("5.03", info.version)
        assertEquals(true, info.isLastChunk)
        val deviceResult = HealthCodec.handle(HealthState(), deviceFrame, now)
        assertEquals(setOf(5), deviceResult.parsedDataTypes)

        val foodGoalFrame = (
            "8203e06b4086002f00000075313739383633343437365f3363666135060000000005000000" +
                "00030000000007000000000800800944090600000005190119024c27030503046c5e9645056c5e9645066c5e96450700"
            ).hexToBytes()
        val goals = assertNotNull(FoodGoalCodec.parse(foodGoalFrame))
        assertEquals(1, goals.size)
        assertEquals(550.0, goals.single().goalValue)
        assertEquals(6, goals.single().goalBy)
        val foodResult = HealthCodec.handle(HealthState(), foodGoalFrame, now)
        assertEquals(setOf(134), foodResult.parsedDataTypes)
        assertTrue(!foodResult.status.contains("unknown"))
    }

    @Test
    fun waterRejectsTypeByteInsideAnotherFeatureFrame() {
        val packet = byteArrayOf(
            0x82.toByte(), 3, 0xe0.toByte(), 1, 0, 141.toByte(), 0,
            0x0e, 0, 117,
        ) + ByteArray(16) { 0x11 } +
            field(1, time(now)) + field(5, time(now)) + field(3, le4(0)) +
            field(161, le4(250f.toRawBits())) + field(162, le4(250f.toRawBits()))
        assertNull(WaterCodec.parse(packet))
    }

    @Test
    fun largeDataAssemblerReassemblesBigEndianChunksAndAcks() {
        val assembler = LargeDataAssembler()
        val first = byteArrayOf(63, 0, 0, 0, 0, 0, 1, 2, 3)
        val second = byteArrayOf(63, 2, 0, 0, 0, 1, 4, 5)
        assertNull(assembler.accept(first)?.payload)
        val result = assembler.accept(second)
        assertNotNull(result)
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), result.payload)
        assertContentEquals(byteArrayOf(62, 9, 0, 0, 0, 2), result.reply)
    }

    @Test
    fun largeDataAssemblerReassemblesCapturedLittleEndianChunksAndAcks() {
        val assembler = LargeDataAssembler()
        val first = byteArrayOf(63, 0x08, 0, 0, 0, 0, 1, 2, 3)
        val second = byteArrayOf(63, 0x0A, 1, 0, 0, 0, 4, 5)
        assertNull(assembler.accept(first)?.payload)
        val result = assembler.accept(second)
        assertNotNull(result)
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), result.payload)
        assertContentEquals(byteArrayOf(62, 9, 2, 0, 0, 0), result.reply)
    }

    private fun utcMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (month + (if (month > 2) -3 else 9)) + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        val days = era * 146_097L + doe - 719_468L
        return days * 86_400_000L + hour * 3_600_000L + minute * 60_000L
    }
}
