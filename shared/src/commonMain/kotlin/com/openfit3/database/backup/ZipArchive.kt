package com.openfit3.database.backup

/**
 * Minimal pure-Kotlin ZIP reader/writer for STORED (uncompressed) entries. Backup files are
 * small JSON documents, and keeping the archive implementation dependency-free lets the
 * backup format stay testable in common code.
 */
internal object ZipArchive {
    const val METHOD_STORED = 0
    private const val MAX_ENTRIES = 64
    private const val MAX_ENTRY_BYTES = 32 * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 64 * 1024 * 1024
    private const val FLAG_UTF8 = 0x0800
    private const val VERSION = 20
    private const val DOS_DATE = 0x0021 // 1980-01-01
    private const val LOCAL_HEADER_SIGNATURE = 0x04034b50L
    private const val CENTRAL_HEADER_SIGNATURE = 0x02014b50L
    private const val EOCD_SIGNATURE = 0x06054b50L

    data class Entry(val name: String, val data: ByteArray)

    fun write(entries: List<Entry>): ByteArray {
        if (entries.size > MAX_ENTRIES) throw BackupFormatException("Too many ZIP entries")
        val names = HashSet<String>()
        val out = ByteBuilder()
        data class Meta(val nameBytes: ByteArray, val data: ByteArray, val crc: Long, val offset: Int)
        val metas = ArrayList<Meta>(entries.size)
        var totalBytes = 0L
        for (entry in entries) {
            if (!names.add(entry.name)) throw BackupFormatException("Duplicate ZIP entry ${entry.name}")
            if (entry.data.size > MAX_ENTRY_BYTES) throw BackupFormatException("ZIP entry ${entry.name} is too large")
            totalBytes += entry.data.size
            if (totalBytes > MAX_TOTAL_BYTES) throw BackupFormatException("Backup is too large")
            val nameBytes = entry.name.encodeToByteArray()
            if (nameBytes.size > 0xffff) throw BackupFormatException("ZIP entry name is too long")
            val crc = Crc32.compute(entry.data)
            val offset = out.size
            out.u32(LOCAL_HEADER_SIGNATURE)
            out.u16(VERSION)
            out.u16(FLAG_UTF8)
            out.u16(METHOD_STORED)
            out.u16(0)
            out.u16(DOS_DATE)
            out.u32(crc)
            out.u32(entry.data.size.toLong())
            out.u32(entry.data.size.toLong())
            out.u16(nameBytes.size)
            out.u16(0)
            out.bytes(nameBytes)
            out.bytes(entry.data)
            metas += Meta(nameBytes, entry.data, crc, offset)
        }
        val centralStart = out.size
        for (meta in metas) {
            out.u32(CENTRAL_HEADER_SIGNATURE)
            out.u16(VERSION)
            out.u16(VERSION)
            out.u16(FLAG_UTF8)
            out.u16(METHOD_STORED)
            out.u16(0)
            out.u16(DOS_DATE)
            out.u32(meta.crc)
            out.u32(meta.data.size.toLong())
            out.u32(meta.data.size.toLong())
            out.u16(meta.nameBytes.size)
            out.u16(0)
            out.u16(0)
            out.u16(0)
            out.u16(0)
            out.u32(0)
            out.u32(meta.offset.toLong())
            out.bytes(meta.nameBytes)
        }
        val centralSize = out.size - centralStart
        out.u32(EOCD_SIGNATURE)
        out.u16(0)
        out.u16(0)
        out.u16(metas.size)
        out.u16(metas.size)
        out.u32(centralSize.toLong())
        out.u32(centralStart.toLong())
        out.u16(0)
        return out.toByteArray()
    }

    fun read(bytes: ByteArray): Map<String, ByteArray> {
        if (bytes.size < 22) throw BackupFormatException("ZIP archive is truncated")
        val eocdOffset = findEndOfCentralDirectory(bytes)
            ?: throw BackupFormatException("ZIP end of central directory not found")
        val eocd = ByteReader(bytes, eocdOffset)
        if (eocd.u32() != EOCD_SIGNATURE) throw BackupFormatException("Invalid ZIP signature")
        if (eocd.u16() != 0 || eocd.u16() != 0) throw BackupFormatException("Multi-disk ZIP archives are not supported")
        val entriesOnDisk = eocd.u16()
        val totalEntries = eocd.u16()
        val centralSize = eocd.u32()
        val centralOffset = eocd.u32()
        val commentLength = eocd.u16()
        if (entriesOnDisk != totalEntries) throw BackupFormatException("Multi-disk ZIP archives are not supported")
        if (totalEntries > MAX_ENTRIES) throw BackupFormatException("Too many ZIP entries")
        if (eocd.position + commentLength != bytes.size) throw BackupFormatException("Unexpected trailing ZIP data")
        val centralOffsetInt = checkOffset(centralOffset, bytes.size)
        val centralEndLong = centralOffset + centralSize
        if (centralEndLong > bytes.size) throw BackupFormatException("ZIP central directory is out of bounds")
        val centralEnd = centralEndLong.toInt()
        val central = ByteReader(bytes, centralOffsetInt)
        val entries = LinkedHashMap<String, ByteArray>()
        var totalBytes = 0L
        repeat(totalEntries) {
            if (central.u32() != CENTRAL_HEADER_SIGNATURE) throw BackupFormatException("Invalid ZIP central directory entry")
            central.u16() // version made by
            central.u16() // version needed
            val flags = central.u16()
            val method = central.u16()
            central.u16() // mod time
            central.u16() // mod date
            val crc = central.u32()
            val compressedSize = central.u32()
            val uncompressedSize = central.u32()
            val nameLength = central.u16()
            val extraLength = central.u16()
            val commentLen = central.u16()
            central.u16() // disk number
            central.u16() // internal attributes
            central.u32() // external attributes
            val localOffset = central.u32()
            val nameBytes = central.bytes(nameLength)
            central.skip(extraLength + commentLen)
            if (method != METHOD_STORED) {
                throw BackupFormatException("Unsupported ZIP compression method $method")
            }
            if (flags and 0x08 != 0) throw BackupFormatException("ZIP data descriptors are not supported")
            if (compressedSize != uncompressedSize) throw BackupFormatException("Invalid ZIP entry sizes")
            if (uncompressedSize > MAX_ENTRY_BYTES) throw BackupFormatException("ZIP entry is too large")
            totalBytes += uncompressedSize
            if (totalBytes > MAX_TOTAL_BYTES) throw BackupFormatException("Backup is too large")
            val name = nameBytes.decodeToString()
            if (entries.containsKey(name)) throw BackupFormatException("Duplicate ZIP entry $name")
            val localOffsetInt = checkOffset(localOffset, bytes.size)
            val local = ByteReader(bytes, localOffsetInt)
            if (local.u32() != LOCAL_HEADER_SIGNATURE) throw BackupFormatException("Invalid ZIP local header")
            local.u16() // version needed
            local.u16() // flags
            val localMethod = local.u16()
            if (localMethod != METHOD_STORED) throw BackupFormatException("Unsupported ZIP compression method $localMethod")
            local.u16() // time
            local.u16() // date
            val localCrc = local.u32()
            val localCompressed = local.u32()
            val localUncompressed = local.u32()
            val localNameLength = local.u16()
            val localExtraLength = local.u16()
            val localName = local.bytes(localNameLength).decodeToString()
            local.skip(localExtraLength)
            if (localName != name) throw BackupFormatException("ZIP entry name mismatch for $name")
            if (localCrc != crc || localCompressed != compressedSize || localUncompressed != uncompressedSize) {
                throw BackupFormatException("ZIP entry header mismatch for $name")
            }
            val data = local.bytes(uncompressedSize.toInt())
            if (Crc32.compute(data) != crc) throw BackupFormatException("ZIP CRC mismatch for $name")
            entries[name] = data
        }
        if (central.position != centralEnd) throw BackupFormatException("ZIP central directory size mismatch")
        return entries
    }

    private fun findEndOfCentralDirectory(bytes: ByteArray): Int? {
        val minOffset = maxOf(0, bytes.size - 22 - 0xffff)
        for (offset in bytes.size - 22 downTo minOffset) {
            if (bytes.u32At(offset) != EOCD_SIGNATURE) continue
            val commentLength = (bytes[offset + 20].toInt() and 0xff) or
                ((bytes[offset + 21].toInt() and 0xff) shl 8)
            if (offset + 22 + commentLength == bytes.size) return offset
        }
        return null
    }

    private fun checkOffset(value: Long, size: Int): Int {
        if (value < 0 || value > size.toLong()) throw BackupFormatException("ZIP offset out of bounds")
        return value.toInt()
    }

    private fun ByteArray.u32At(offset: Int): Long =
        (this[offset].toLong() and 0xff) or
            ((this[offset + 1].toLong() and 0xff) shl 8) or
            ((this[offset + 2].toLong() and 0xff) shl 16) or
            ((this[offset + 3].toLong() and 0xff) shl 24)

    private class ByteBuilder {
        private var buffer = ByteArray(128)
        private var length = 0

        val size: Int get() = length

        fun u16(value: Int) {
            append(value and 0xff)
            append((value ushr 8) and 0xff)
        }

        fun u32(value: Long) {
            append((value and 0xff).toInt())
            append(((value ushr 8) and 0xff).toInt())
            append(((value ushr 16) and 0xff).toInt())
            append(((value ushr 24) and 0xff).toInt())
        }

        fun bytes(value: ByteArray) {
            ensureCapacity(length + value.size)
            value.copyInto(buffer, length)
            length += value.size
        }

        private fun append(value: Int) {
            ensureCapacity(length + 1)
            buffer[length++] = value.toByte()
        }

        private fun ensureCapacity(required: Int) {
            if (required <= buffer.size) return
            var capacity = buffer.size
            while (capacity < required) capacity = capacity * 2
            buffer = buffer.copyOf(capacity)
        }

        fun toByteArray(): ByteArray = buffer.copyOf(length)
    }

    private class ByteReader(private val bytes: ByteArray, start: Int) {
        var position: Int = start
            private set

        fun u16(): Int {
            requireBytes(2)
            val value = (bytes[position].toInt() and 0xff) or
                ((bytes[position + 1].toInt() and 0xff) shl 8)
            position += 2
            return value
        }

        fun u32(): Long {
            requireBytes(4)
            val value = bytes.u32At(position)
            position += 4
            return value
        }

        fun bytes(count: Int): ByteArray {
            if (count < 0) throw BackupFormatException("Negative ZIP length")
            requireBytes(count)
            val result = bytes.copyOfRange(position, position + count)
            position += count
            return result
        }

        fun skip(count: Int) {
            if (count < 0) throw BackupFormatException("Negative ZIP length")
            requireBytes(count)
            position += count
        }

        private fun requireBytes(count: Int) {
            if (position + count > bytes.size) throw BackupFormatException("ZIP archive is truncated")
        }
    }
}

internal object Crc32 {
    private val table = IntArray(256) { n ->
        var c = n
        repeat(8) {
            c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1
        }
        c
    }

    fun compute(data: ByteArray): Long {
        var crc = 0xFFFFFFFFL
        for (byte in data) {
            val index = ((crc xor (byte.toLong() and 0xff)) and 0xff).toInt()
            crc = (crc ushr 8) xor (table[index].toLong() and 0xffffffffL)
        }
        return crc xor 0xFFFFFFFFL
    }
}
