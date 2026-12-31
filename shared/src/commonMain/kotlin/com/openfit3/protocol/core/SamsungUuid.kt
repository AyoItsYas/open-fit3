package com.openfit3.protocol.core

/**
 * Formats a 16-byte Health data-uuid / sleep-id field the way the stock Fit3 plugin does
 * (`read16BytesDataUUID`): hex-encode the bytes in reverse order, then hyphenate as a UUID.
 * Every 16-byte identity field (117 data-uuid, 82 combined-id, 85 sleep-id, 83 sleep-uuid)
 * uses this exact wire convention, so episode and stage identifiers correlate directly.
 */
fun ByteArray.toSamsungUuid(): String {
    require(size == 16) { "Samsung data-uuid fields are exactly 16 bytes" }
    val hex = buildString(32) {
        for (index in 15 downTo 0) {
            val byte = this@toSamsungUuid[index].toInt() and 0xff
            append(HEX_DIGITS[(byte ushr 4) and 0x0f])
            append(HEX_DIGITS[byte and 0x0f])
        }
    }
    return buildString(36) {
        append(hex, 0, 8).append('-')
        append(hex, 8, 12).append('-')
        append(hex, 12, 16).append('-')
        append(hex, 16, 20).append('-')
        append(hex, 20, 32)
    }
}

private const val HEX_DIGITS = "0123456789abcdef"
