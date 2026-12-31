package com.openfit3.band

import com.openfit3.platform.SettingsStorage
import com.openfit3.protocol.codec.QuickMessageCodec
import kotlin.test.Test
import kotlin.test.assertEquals

class QuickMessageSettingsTest {
    private class MemoryStorage : SettingsStorage {
        val values = mutableMapOf<String, String>()
        override fun getString(key: String): String? = values[key]
        override fun putString(key: String, value: String) {
            values[key] = value
        }
    }

    @Test
    fun defaultsAreUsedUntilSaved() {
        val storage = MemoryStorage()
        assertEquals(
            QuickMessageCodec.DEFAULT_QUICK_RESPONSES,
            QuickMessageSettings.loadQuickResponses(storage),
        )
        assertEquals(
            QuickMessageCodec.DEFAULT_CALL_REJECT_MESSAGES,
            QuickMessageSettings.loadCallRejectMessages(storage),
        )
    }

    @Test
    fun listsRoundTripAndAreSanitized() {
        val storage = MemoryStorage()
        QuickMessageSettings.saveQuickResponses(
            storage,
            listOf("Yes", "  Yes  ", "On my way", "", "No\u001Fthanks"),
        )
        assertEquals(
            listOf("Yes", "On my way", "No thanks"),
            QuickMessageSettings.loadQuickResponses(storage),
        )

        QuickMessageSettings.saveCallRejectMessages(
            storage,
            listOf("  Busy  ", "Call later", "Busy"),
        )
        assertEquals(
            listOf("Busy", "Call later"),
            QuickMessageSettings.loadCallRejectMessages(storage),
        )
    }

    @Test
    fun limitsAndTruncatesMessages() {
        val messages = (1..20).map { "Message $it" } + "x".repeat(200)
        val sanitized = QuickMessageSettings.sanitizeCallRejectMessages(messages)
        assertEquals(QuickMessageSettings.MAX_CALL_REJECT_MESSAGES, sanitized.size)
        val long = QuickMessageSettings.sanitizeQuickResponses(listOf("x".repeat(200))).single()
        assertEquals(QuickMessageSettings.MAX_MESSAGE_CHARS, long.length)
    }
}
