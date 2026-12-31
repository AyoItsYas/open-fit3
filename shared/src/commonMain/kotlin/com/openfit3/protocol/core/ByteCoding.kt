package com.openfit3.protocol.core

/** Little-endian byte helpers shared by all Fit3 protocol codecs. */
internal fun readLe16(bytes: ByteArray, offset: Int): Int? {
    if (offset < 0 || offset + 2 > bytes.size) return null
    return (bytes[offset].toInt() and 0xff) or
        ((bytes[offset + 1].toInt() and 0xff) shl 8)
}

internal fun readLe32(bytes: ByteArray, offset: Int): Int? {
    if (offset < 0 || offset + 4 > bytes.size) return null
    return (bytes[offset].toInt() and 0xff) or
        ((bytes[offset + 1].toInt() and 0xff) shl 8) or
        ((bytes[offset + 2].toInt() and 0xff) shl 16) or
        ((bytes[offset + 3].toInt() and 0xff) shl 24)
}

internal fun readLe32Long(bytes: ByteArray, offset: Int): Long? = readLe32(bytes, offset)?.toLong()?.and(0xffff_ffffL)

internal fun readLeFloat(bytes: ByteArray, offset: Int): Float? =
    readLe32(bytes, offset)?.let(Float::fromBits)

/** Minimal mutable byte buffer for encoding packets without platform I/O classes. */
class ByteWriter(initialCapacity: Int = 32) {
    private var buffer = ByteArray(initialCapacity.coerceAtLeast(8))
    private var size = 0

    val length: Int get() = size

    private fun ensure(extra: Int) {
        val needed = size + extra
        if (needed <= buffer.size) return
        var next = buffer.size
        while (next < needed) next *= 2
        buffer = buffer.copyOf(next)
    }

    fun u8(value: Int): ByteWriter {
        require(value in 0..0xff) { "u8 out of range: $value" }
        ensure(1)
        buffer[size++] = value.toByte()
        return this
    }

    fun le16(value: Int): ByteWriter {
        require(value in 0..0xffff) { "le16 out of range: $value" }
        ensure(2)
        buffer[size++] = (value and 0xff).toByte()
        buffer[size++] = ((value ushr 8) and 0xff).toByte()
        return this
    }

    fun le32(value: Int): ByteWriter {
        ensure(4)
        buffer[size++] = (value and 0xff).toByte()
        buffer[size++] = ((value ushr 8) and 0xff).toByte()
        buffer[size++] = ((value ushr 16) and 0xff).toByte()
        buffer[size++] = ((value ushr 24) and 0xff).toByte()
        return this
    }

    fun le32Long(value: Long): ByteWriter {
        require(value in 0..0xffff_ffffL) { "le32Long out of range: $value" }
        return le32(value.toInt())
    }


    fun bytes(value: ByteArray): ByteWriter {
        ensure(value.size)
        value.copyInto(buffer, size)
        size += value.size
        return this
    }

    fun bytes(value: ByteArray, offset: Int, length: Int): ByteWriter {
        require(offset >= 0 && length >= 0 && offset + length <= value.size)
        ensure(length)
        value.copyInto(buffer, size, offset, offset + length)
        size += length
        return this
    }

    fun hex(value: String): ByteWriter = bytes(value.hexToBytes())

    fun clear() {
        size = 0
    }

    fun toByteArray(): ByteArray = buffer.copyOf(size)
}

fun ByteArray.hex(): String {
    val digits = "0123456789ABCDEF"
    val source = this
    return buildString(source.size * 3) {
        for (index in source.indices) {
            if (index > 0) append(' ')
            val value = source[index].toInt() and 0xff
            append(digits[value ushr 4])
            append(digits[value and 0x0f])
        }
    }
}

fun ByteArray.toLowerHex(): String {
    val digits = "0123456789abcdef"
    val source = this
    return buildString(source.size * 2) {
        for (index in source.indices) {
            val value = source[index].toInt() and 0xff
            append(digits[value ushr 4])
            append(digits[value and 0x0f])
        }
    }
}

fun String.hexToBytes(): ByteArray {
    val clean = filterNot { it.isWhitespace() }
    require(clean.length % 2 == 0) { "Hex string must have an even number of digits" }
    return ByteArray(clean.length / 2) { index ->
        clean.substring(index * 2, index * 2 + 2).toInt(16).toByte()
    }
}
