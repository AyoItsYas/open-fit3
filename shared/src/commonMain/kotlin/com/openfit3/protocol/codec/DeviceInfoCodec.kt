package com.openfit3.protocol.codec

import com.openfit3.protocol.core.readLe16
import com.openfit3.protocol.core.readLe32Long

/**
 * Fit3 `DEVICE_INFO` (feature type 5) sync metadata decoder.
 *
 * Layout from the stock Fit3 plugin (`parseDeviceInfoByte` / DeviceInfoConstants):
 * tag 1 device name/id (1 byte), 2 device type (u16 LE), 3 version (major/minor bytes),
 * 4 last sync time, 5 sync start, 6 sync end, 7 is-last-chunk (1 byte), 8 reset time.
 */
object DeviceInfoCodec {
    private const val SYNC_HEADER = 0x82
    private const val PARAM_SEQUENCE = 0xE0
    private const val FEATURE_TYPE = HealthConstants.DATA_DEVICE_INFO

    data class Info(
        val deviceType: Int? = null,
        val version: String? = null,
        val lastSyncTime: Long? = null,
        val syncStart: Long? = null,
        val syncEnd: Long? = null,
        val isLastChunk: Boolean? = null,
        val resetTime: Long? = null,
    )

    /** Parses a sync frame whose first feature parameter is device info (type 5). */
    fun parse(message: ByteArray): Info? {
        if (message.size < 8 || (message[0].toInt() and 0xff) != SYNC_HEADER) return null
        if ((message[2].toInt() and 0xff) != PARAM_SEQUENCE ||
            (message[5].toInt() and 0xff) != FEATURE_TYPE
        ) return null
        val length = message[6].toInt() and 0xff
        val start = 7
        val end = start + length
        if (end > message.size) return null

        var info = Info()
        var offset = start
        while (offset < end) {
            val tag = message[offset++].toInt() and 0xff
            when (tag) {
                1 -> {
                    if (offset >= end) return null
                    offset += 1
                }
                2 -> {
                    if (offset + 2 > end) return null
                    info = info.copy(deviceType = readLe16(message, offset))
                    offset += 2
                }
                3 -> {
                    if (offset + 2 > end) return null
                    val major = message[offset].toInt() and 0xff
                    val minor = message[offset + 1].toInt() and 0xff
                    info = info.copy(version = "$major.${minor.toString().padStart(2, '0')}")
                    offset += 2
                }
                4, 5, 6, 8 -> {
                    val time = readTime(message, offset, end) ?: return null
                    info = when (tag) {
                        4 -> info.copy(lastSyncTime = time)
                        5 -> info.copy(syncStart = time)
                        6 -> info.copy(syncEnd = time)
                        else -> info.copy(resetTime = time)
                    }
                    offset += 4
                }
                7 -> {
                    if (offset >= end) return null
                    info = info.copy(isLastChunk = (message[offset].toInt() and 0xff) != 0)
                    offset += 1
                }
                else -> return null
            }
        }
        return info
    }

    private fun readTime(message: ByteArray, offset: Int, end: Int): Long? {
        if (offset + 4 > end) return null
        val raw = readLe32Long(message, offset) ?: return null
        return if (raw == 0L) 0L else (raw + 631_152_000L) * 1000L
    }
}
