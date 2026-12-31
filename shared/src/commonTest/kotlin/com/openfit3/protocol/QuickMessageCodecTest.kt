package com.openfit3.protocol

import com.openfit3.protocol.codec.QuickMessageCodec
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class QuickMessageCodecTest {
    @Test
    fun switchStatusMatchesStockPacket() {
        assertContentEquals(
            byteArrayOf(0x02, 0x03, 0x01),
            QuickMessageCodec.quickResponseSwitchEnabled(true),
        )
        assertContentEquals(
            byteArrayOf(0x02, 0x03, 0x00),
            QuickMessageCodec.quickResponseSwitchEnabled(false),
        )
        assertEquals(true, QuickMessageCodec.parseQuickResponseSwitch(byteArrayOf(0x02, 0x03, 0x01)))
        assertEquals(false, QuickMessageCodec.parseQuickResponseSwitch(byteArrayOf(0x02, 0x03, 0x00)))
        assertNull(QuickMessageCodec.parseQuickResponseSwitch(byteArrayOf(0x02, 0x03, 0x02)))
    }

    @Test
    fun callRejectAndQuickResponseListsRoundTrip() {
        val callReject = QuickMessageCodec.callRejectList(
            QuickMessageCodec.DEFAULT_CALL_REJECT_MESSAGES,
        )
        assertEquals(0x01.toByte(), callReject[0])
        assertEquals(0x00.toByte(), callReject[1])
        assertEquals(3.toByte(), callReject[2])
        assertEquals(
            QuickMessageCodec.DEFAULT_CALL_REJECT_MESSAGES,
            QuickMessageCodec.parseCallRejectList(callReject),
        )

        val quick = QuickMessageCodec.quickResponseList(
            QuickMessageCodec.DEFAULT_QUICK_RESPONSES,
        )
        assertEquals(0x00.toByte(), quick[0])
        assertEquals(
            QuickMessageCodec.DEFAULT_QUICK_RESPONSES,
            QuickMessageCodec.parseQuickResponseList(quick),
        )
        assertNull(QuickMessageCodec.parseCallRejectList(quick))
        assertNull(QuickMessageCodec.parseCallRejectList(callReject.copyOf(callReject.size - 1)))
    }

    @Test
    fun exactWireLayoutForList() {
        val bytes = QuickMessageCodec.callRejectList(listOf("Hi", "Bye"))
        assertContentEquals(
            byteArrayOf(
                0x01, 0x00, 0x02,
                0x01, 0x02, 'H'.code.toByte(), 'i'.code.toByte(),
                0x01, 0x03, 'B'.code.toByte(), 'y'.code.toByte(), 'e'.code.toByte(),
            ),
            bytes,
        )
    }
}
