package com.openfit3.protocol.codec

import com.openfit3.protocol.core.ByteWriter

/** Samsung plugin's four-message OOBE exchange, without platform dependencies. */
object OobeCodec {
    val watchInfoRequest = byteArrayOf(0x01, 0x04, 0x02, 0, 0, 0, 0x05, 0, 0x0e)
    val deviceStatusRequest = byteArrayOf(0x02, 0x01, 0x00)
    val userAgreementRequest = byteArrayOf(0x84.toByte(), 0x01, 0x01)

    fun initSettingsRequest(
        epochMillis: Long,
        zoneOffsetSeconds: Int,
        localeId: Int,
        hour24: Boolean = true,
    ): ByteArray {
        require(localeId in 0..0xffff)
        require(zoneOffsetSeconds in -0xffff..0xffff)
        val epoch = (epochMillis / 1000L).toString().encodeToByteArray()
        require(epoch.size <= 255)
        val absoluteOffset = if (zoneOffsetSeconds < 0) -zoneOffsetSeconds else zoneOffsetSeconds
        return ByteWriter()
            .u8(0x83) // variable request, message id 3
            .u8(1).le16(localeId)
            .u8(2).u8(0) // roaming off
            .u8(3).u8(epoch.size).bytes(epoch)
            .u8(4).u8(if (zoneOffsetSeconds < 0) 1 else 0).le16(absoluteOffset)
            .u8(5).u8(if (hour24) 1 else 0)
            .toByteArray()
    }

    fun responseId(message: ByteArray): Int? {
        if (message.isEmpty()) return null
        val header = message[0].toInt() and 0xff
        return if (header in 0x41..0x44) header and 0x3f else null
    }

    fun findSoftwareVersion(message: ByteArray): String? {
        val ascii = message.decodeToString()
        return Regex("R390[A-Z0-9]{7,12}").find(ascii)?.value
    }
}
