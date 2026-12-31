package com.openfit3.protocol.core

/** CRC-16/MODBUS used by the Samsung SAP transport. */
fun crc16(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Int {
    var crc = 0
    for (index in offset until offset + length) {
        crc = crc xor (data[index].toInt() and 0xff)
        repeat(8) {
            crc = if ((crc and 1) != 0) (crc ushr 1) xor 0xa001 else crc ushr 1
        }
    }
    return crc and 0xffff
}

fun crcBytes(data: ByteArray): ByteArray {
    val value = crc16(data)
    return byteArrayOf((value ushr 8).toByte(), value.toByte())
}
