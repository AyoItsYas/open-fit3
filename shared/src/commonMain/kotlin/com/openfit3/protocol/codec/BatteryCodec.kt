package com.openfit3.protocol.codec

import com.openfit3.protocol.core.SaMessageCodec

/** Full Settings service 11, MSG_BATTERY_INFO (ID 2). */
object BatteryCodec {
    val request = SaMessageCodec.fixedRequest(2)

    data class Reading(val percent: Int, val charging: Boolean)

    fun parse(message: ByteArray): Reading? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.type != SaMessageCodec.TYPE_RESPONSE || header.id != 2) return null
        var level: Int? = null
        var charging: Int? = null
        var i = 1
        while (i + 1 < message.size) {
            val id = message[i].toInt() and 0xff
            val value = message[i + 1].toInt() and 0xff
            when (id) {
                5 -> {
                    if (value !in 0..100) return null
                    level = value
                }
                6 -> {
                    if (value !in 0..3) return null
                    charging = value
                }
                else -> return null
            }
            i += 2
        }
        if (i != message.size) return null
        return if (level != null && charging != null) Reading(level, charging != 0) else null
    }
}
