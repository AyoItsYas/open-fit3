package com.openfit3.bluetooth

import android.content.Context
import com.openfit3.protocol.core.toLowerHex
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Development-only capture of raw GATT traffic. When enabled, every notification (RX)
 * and write (TX) frame is appended to a timestamped hex log under
 * `<app files>/raw_stream/`, one file per connection session.
 */
class RawStreamRecorder(context: Context) {
    private val directory = File(context.applicationContext.filesDir, DIRECTORY_NAME)
    private val lock = Any()
    private var enabled = false
    private var writer: BufferedWriter? = null


    fun setEnabled(value: Boolean) {
        synchronized(lock) {
            if (enabled == value) return
            enabled = value
            if (!value) closeLocked()
        }
    }

    fun event(message: String, timestamp: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            if (!enabled) return
            try {
                writerForLocked(timestamp)
                    .append(timestamp.toString())
                    .append("\tEVENT\t")
                    .append(message)
                    .append('\n')
                    .flush()
            } catch (_: IOException) {
                closeLocked()
            }
        }
    }

    fun record(direction: String, bytes: ByteArray, timestamp: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            if (!enabled) return
            try {
                writerForLocked(timestamp)
                    .append(timestamp.toString())
                    .append('\t')
                    .append(direction)
                    .append('\t')
                    .append(bytes.toLowerHex())
                    .append('\n')
                    .flush()
            } catch (_: IOException) {
                closeLocked()
            }
        }
    }

    fun endSession(timestamp: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val current = writer ?: return
            try {
                current.append(timestamp.toString()).append("\tEVENT\tsession end\n").flush()
            } catch (_: IOException) {
            }
            closeLocked()
        }
    }

    fun close() {
        synchronized(lock) {
            closeLocked()
        }
    }

    private fun writerForLocked(timestamp: Long): BufferedWriter {
        writer?.let { return it }
        if (!directory.exists()) directory.mkdirs()
        val stamp = FILE_STAMP.format(Instant.ofEpochMilli(timestamp))
        var file = File(directory, "sap_$stamp.log")
        var suffix = 1
        while (file.exists()) {
            file = File(directory, "sap_${stamp}_${suffix++}.log")
        }
        return file.bufferedWriter(Charsets.UTF_8).also { writer = it }
    }

    private fun closeLocked() {
        try {
            writer?.close()
        } catch (_: IOException) {
        }
        writer = null
    }

    companion object {
        const val DIRECTORY_NAME = "raw_stream"
        private val FILE_STAMP: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS").withZone(ZoneId.systemDefault())
    }
}
