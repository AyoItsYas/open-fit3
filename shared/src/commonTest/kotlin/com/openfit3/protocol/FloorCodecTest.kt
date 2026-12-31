package com.openfit3.protocol

import com.openfit3.protocol.codec.FloorCodec
import com.openfit3.protocol.codec.HealthCodec
import com.openfit3.protocol.codec.HealthState
import com.openfit3.protocol.core.hexToBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class FloorCodecTest {
    // Captured S10 frame at 2026-12-30 18:11:16 (+05:30): 4 floor records + DeviceInfo footer.
    private val capturedFrame = (
        "8206e071408d007536623333633234345f30315f6634326401c424954505c424954502c4249545" +
            "03c01f2e01100000803f11080000000000803fc42495458d007536623333653639385f30315f" +
            "3863636601184995450518499545021849954503c01f2e01100000803f11080000000000803f" +
            "184995458d007536623334393261305f30325f663432640120f595450520f595450220f59545" +
            "03c01f2e01100000004011080000000000004020f595458d007536623334656661635f30315f" +
            "38636366012c529645052c529645022c52964503c01f2e01100000803f11080000000000803f" +
            "2c52964505190119024c27030503046c5e9645056c5e9645066c5e96450700"
        ).hexToBytes()

    @Test
    fun decodesCapturedFloorRecordsFromTaggedFields() {
        val records = assertNotNull(FloorCodec.parse(capturedFrame))
        assertEquals(4, records.size)
        assertEquals(listOf(1.0, 1.0, 2.0, 1.0), records.map { it.floors })
        assertEquals(
            listOf(
                "64323466-5f31-305f-3434-326333336236",
                "66636338-5f31-305f-3839-366533336236",
                "64323466-5f32-305f-3061-323934336236",
                "66636338-5f31-305f-6361-666534336236",
            ),
            records.map { it.dataUuid },
        )
        assertEquals(19_800_000, records.first().timeOffsetMillis)
        assertEquals(1, records.first().rawSegments.size)
        assertEquals(1.0, records.first().rawSegments.single().floors)
        assertEquals(records.first().end, records.first().rawSegments.single().endTime)
    }

    @Test
    fun healthSyncSumsTodayFloorRecordsAndDeduplicatesRepeats() {
        // 2026-12-30 12:41 UTC == 18:11 in +05:30.
        val now = utcMillis(2026, 12, 30, 12, 41)
        val zoneOffset = 19_800_000
        val first = HealthCodec.handle(HealthState(), capturedFrame, now, zoneOffset)
        assertEquals(3.0, first.state.floors)
        assertEquals(4, first.state.floorRecords.size)
        assertEquals(setOf(141), first.parsedDataTypes)

        val repeated = HealthCodec.handle(first.state, capturedFrame, now, zoneOffset)
        assertEquals(3.0, repeated.state.floors)
        assertEquals(4, repeated.state.floorRecords.size)
    }

    @Test
    fun malformedFloorsFrameIsRejected() {
        assertNull(FloorCodec.parse(capturedFrame.copyOf(capturedFrame.size - 4)))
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
