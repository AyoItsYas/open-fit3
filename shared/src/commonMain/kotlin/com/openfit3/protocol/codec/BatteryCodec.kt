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
                5 -> if (value in 0..100) level = value
                6 -> if (value in 0..3) charging = value
            }
            i += 2
        }
        if (level == null || charging == null) {
            for (p in 1 until message.lastIndex) {
                when (message[p].toInt() and 0xff) {
                    5 -> (message[p + 1].toInt() and 0xff).takeIf { it <= 100 }?.let { level = it }
                    6 -> (message[p + 1].toInt() and 0xff).takeIf { it <= 3 }?.let { charging = it }
                }
            }
        }
        return if (level != null && charging != null) Reading(level, charging != 0) else null
    }
}
