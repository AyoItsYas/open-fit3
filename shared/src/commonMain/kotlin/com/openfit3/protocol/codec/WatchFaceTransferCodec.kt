package com.openfit3.protocol.codec

/**
 * Pure wire framing for Samsung's classic-Bluetooth SPP watch-face uploader
 * (`p119l7/f.java`, `p119l7/d.java`, `p117l5/z.java`).
 *
 * Handshake: phone sends `30`, watch replies `300`; phone sends
 * `33<ext>,/<destination>/<file>,<size>`, watch replies `330`; phone streams
 * fixed-size blocks. Each 39,600-byte block is sent as 960-byte packets; the last
 * packet carries the little-endian CRC-32 of the whole block. The watch acknowledges each
 * whole block with `310`; the final file is confirmed by `320` after the phone sends `32`.
 */
object WatchFaceTransferCodec {
    const val HANDSHAKE = "30"
    const val HANDSHAKE_ACK = "300"
    const val FILE_READY = "330"
    const val PACKET_ACK = "310"
    const val PACKET_RESEND = "311"
    const val FILE_ACK = "320"
    const val STOP = "34"
    const val STOP_ACK = "340"

    const val WATCHFACE_DESTINATION = "user/wf"
    const val PACKET_SIZE = 960
    const val BLOCK_SIZE = 39_600

    data class Packet(
        val bytes: ByteArray,
        val blockIndex: Int,
        val blockEnd: Boolean,
        val final: Boolean,
    )

    /** File-size announcement accepted by the watch SPP daemon. */
    fun fileMessage(destination: String, fileName: String, fileSize: Long): String {
        require(fileSize >= 0)
        require(destination.isNotBlank() && ',' !in destination &&
            !destination.startsWith('/') && !destination.endsWith('/'))
        require(fileName.isNotBlank() && '/' !in fileName && ',' !in fileName)
        val extension = fileName.substringAfterLast('.', "")
        return "33$extension,/$destination/$fileName,$fileSize"
    }

    /**
     * Splits [data] into the exact packet stream expected by the watch:
     * each 39,600-byte block becomes full 960-byte packets followed by the remainder
     * plus a 4-byte little-endian CRC-32 over the entire block.
     */
    fun packets(data: ByteArray, packetSize: Int = PACKET_SIZE, blockSize: Int = BLOCK_SIZE): List<Packet> {
        require(data.isNotEmpty())
        require(packetSize > 0 && blockSize > 0)
        val out = mutableListOf<Packet>()
        var blockStart = 0
        var blockIndex = 0
        while (blockStart < data.size) {
            val blockEndExclusive = minOf(blockStart + blockSize, data.size)
            val block = data.copyOfRange(blockStart, blockEndExclusive)
            val crc = crc32(block)
            val finalBlock = blockEndExclusive >= data.size
            var offset = 0
            while (offset + packetSize <= block.size) {
                out += Packet(
                    bytes = block.copyOfRange(offset, offset + packetSize),
                    blockIndex = blockIndex,
                    blockEnd = false,
                    final = false,
                )
                offset += packetSize
            }
            val remainder = block.copyOfRange(offset, block.size)
            val last = ByteArray(remainder.size + 4)
            remainder.copyInto(last)
            last[remainder.size] = (crc and 0xff).toByte()
            last[remainder.size + 1] = ((crc ushr 8) and 0xff).toByte()
            last[remainder.size + 2] = ((crc ushr 16) and 0xff).toByte()
            last[remainder.size + 3] = ((crc ushr 24) and 0xff).toByte()
            out += Packet(
                bytes = last,
                blockIndex = blockIndex,
                blockEnd = true,
                final = finalBlock,
            )
            blockStart = blockEndExclusive
            blockIndex++
        }
        return out
    }

    /** Standard reflected IEEE 802.3 CRC-32 (polynomial 0xEDB88320), matching `p119l7/e.java`. */
    fun crc32(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): Int {
        var crc = -1
        var end = offset + length
        require(offset >= 0 && length >= 0 && end <= bytes.size)
        for (i in offset until end) {
            crc = crc xor (bytes[i].toInt() and 0xff)
            repeat(8) {
                crc = if ((crc and 1) != 0) (crc ushr 1) xor 0xEDB88320.toInt() else crc ushr 1
            }
        }
        return crc.inv()
    }
}
