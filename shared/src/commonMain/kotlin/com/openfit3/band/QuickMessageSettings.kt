package com.openfit3.band

import com.openfit3.platform.SettingsStorage
import com.openfit3.protocol.codec.QuickMessageCodec

/** Persisted quick-reply and call-decline message lists sent to the watch over service 18. */
object QuickMessageSettings {
    const val KEY_QUICK_RESPONSES = "quick_responses"
    const val KEY_CALL_REJECT_MESSAGES = "call_reject_messages"

    const val MAX_QUICK_RESPONSES = 16
    const val MAX_CALL_REJECT_MESSAGES = 6
    const val MAX_MESSAGE_CHARS = 120

    private const val SEPARATOR = "\u001F"

    fun loadQuickResponses(storage: SettingsStorage): List<String> =
        parse(storage.getString(KEY_QUICK_RESPONSES))
            ?: QuickMessageCodec.DEFAULT_QUICK_RESPONSES

    fun loadCallRejectMessages(storage: SettingsStorage): List<String> =
        parse(storage.getString(KEY_CALL_REJECT_MESSAGES))
            ?: QuickMessageCodec.DEFAULT_CALL_REJECT_MESSAGES

    fun saveQuickResponses(storage: SettingsStorage, messages: List<String>) {
        storage.putString(KEY_QUICK_RESPONSES, encode(messages, MAX_QUICK_RESPONSES))
    }

    fun saveCallRejectMessages(storage: SettingsStorage, messages: List<String>) {
        storage.putString(KEY_CALL_REJECT_MESSAGES, encode(messages, MAX_CALL_REJECT_MESSAGES))
    }

    fun sanitizeQuickResponses(messages: List<String>): List<String> =
        sanitize(messages, MAX_QUICK_RESPONSES)

    fun sanitizeCallRejectMessages(messages: List<String>): List<String> =
        sanitize(messages, MAX_CALL_REJECT_MESSAGES)

    private fun encode(messages: List<String>, max: Int): String =
        sanitize(messages, max).joinToString(SEPARATOR)

    private fun parse(raw: String?): List<String>? {
        if (raw == null) return null
        val messages = raw.split(SEPARATOR)
            .map { it.replace(SEPARATOR, " ").trim() }
            .filter { it.isNotEmpty() }
        return messages.ifEmpty { null }
    }

    private fun sanitize(messages: List<String>, max: Int): List<String> =
        messages.asSequence()
            .map { it.replace(SEPARATOR, " ").trim() }
            .filter { it.isNotEmpty() }
            .map { message ->
                if (message.length > MAX_MESSAGE_CHARS) {
                    message.take(MAX_MESSAGE_CHARS).trimEnd()
                } else {
                    message
                }
            }
            .distinct()
            .take(max)
            .toList()
}
