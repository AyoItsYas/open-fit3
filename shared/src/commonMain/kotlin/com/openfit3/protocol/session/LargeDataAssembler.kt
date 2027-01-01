package com.openfit3.protocol.session

import com.openfit3.protocol.core.ByteWriter
import com.openfit3.protocol.core.readLe32

/**
 * Reassembles Health large-data chunks (id 63) before the normal Health decoder sees them.
 * The transport acknowledges every chunk with id 62 (0x09 accepted, 0x08 rejected).
 */
class LargeDataAssembler {
    data class Result(val payload: ByteArray? = null, val reply: ByteArray? = null)

    private val chunks = ByteWriter()
    private var nextChunk = 0
    private var bigEndianChunks = false

    fun reset() {
        chunks.clear()
        nextChunk = 0
        bigEndianChunks = false
    }

    /** Returns null for a packet that is not a Health large-data chunk. */
    fun accept(message: ByteArray): Result? {
        if (message.isEmpty() || (message[0].toInt() and 0x3f) != CHUNK_ID) return null
        if (message.size < HEADER_SIZE) {
            reset()
            return Result(reply = acknowledgement(0, accepted = false))
        }
        val flag = message[1].toInt() and 0x03
        val leNumber = readLe32(message, 2) ?: 0
        val beNumber = ((message[2].toInt() and 0xff) shl 24) or
            ((message[3].toInt() and 0xff) shl 16) or
            ((message[4].toInt() and 0xff) shl 8) or
            (message[5].toInt() and 0xff)
        if (flag == FIRST && (leNumber == 0 || beNumber == 0)) reset()
        val number = if (nextChunk == 0) {
            when {
                leNumber == 0 || beNumber == 0 -> 0
                else -> {
                    reset()
                    return Result(reply = acknowledgement(0, accepted = false))
                }
            }
        } else {
            when {
                leNumber == nextChunk && beNumber != nextChunk -> {
                    bigEndianChunks = false
                    leNumber
                }
                beNumber == nextChunk && leNumber != nextChunk -> {
                    bigEndianChunks = true
                    beNumber
                }
                leNumber == nextChunk -> leNumber
                else -> {
                    reset()
                    return Result(reply = acknowledgement(leNumber.coerceAtLeast(0), accepted = false))
                }
            }
        }
        if (flag !in FIRST..LAST || (flag == FIRST) != (number == 0) ||
            number != nextChunk ||
            nextChunk >= MAX_CHUNKS || chunks.length + message.size - HEADER_SIZE > MAX_BYTES) {
            reset()
            return Result(reply = acknowledgement(number.coerceAtLeast(0), accepted = false))
        }
        chunks.bytes(message, HEADER_SIZE, message.size - HEADER_SIZE)
        nextChunk++
        if (flag != LAST) return Result()
        val payload = chunks.toByteArray()
        val reply = acknowledgement(nextChunk, accepted = true)
        reset()
        return Result(payload = payload, reply = reply)
    }

    private fun acknowledgement(chunkCount: Int, accepted: Boolean): ByteArray {
        val countBytes = if (bigEndianChunks) {
            byteArrayOf(
                ((chunkCount ushr 24) and 0xff).toByte(),
                ((chunkCount ushr 16) and 0xff).toByte(),
                ((chunkCount ushr 8) and 0xff).toByte(),
                (chunkCount and 0xff).toByte(),
            )
        } else {
            byteArrayOf(
                (chunkCount and 0xff).toByte(),
                ((chunkCount ushr 8) and 0xff).toByte(),
                ((chunkCount ushr 16) and 0xff).toByte(),
                ((chunkCount ushr 24) and 0xff).toByte(),
            )
        }
        return ByteWriter()
            .u8(ACK_ID)
            .u8(if (accepted) ACK_ACCEPTED else ACK_REJECTED)
            .bytes(countBytes)
            .toByteArray()
    }

    companion object {
        const val CHUNK_ID = 63
        const val ACK_ID = 62
        const val ACK_ACCEPTED = 0x09
        const val ACK_REJECTED = 0x08
        const val HEADER_SIZE = 6
        const val FIRST = 0
        const val LAST = 2
        const val MAX_CHUNKS = 256
        const val MAX_BYTES = 1024 * 1024
    }
}
