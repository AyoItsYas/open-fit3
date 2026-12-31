package com.openfit3.watchface

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import com.openfit3.protocol.codec.WatchFaceTransferCodec
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Classic-Bluetooth SPP uploader for watch-face binaries, following Samsung's
 * `p119l7` / `p117l5.z` protocol. Runs blocking I/O; call from a background thread.
 */
object SppWatchFaceUploader {
    val RFCOMM_UUID: UUID = UUID.fromString("db764ac8-4b08-7f25-aafe-59d03c27bae3")

    @SuppressLint("MissingPermission")
    fun upload(
        adapter: BluetoothAdapter,
        address: String,
        file: File,
        destination: String = WatchFaceTransferCodec.WATCHFACE_DESTINATION,
        onProgress: (Int) -> Unit = {},
    ) {
        require(file.isFile && file.length() > 0) { "Watch face binary is missing or empty: ${file.path}" }
        require(file.length() <= 20L * 1024 * 1024) { "Watch face binary is too large" }
        val data = file.readBytes()
        val packets = WatchFaceTransferCodec.packets(data)
        val device: BluetoothDevice = adapter.getRemoteDevice(address)
        runCatching { adapter.cancelDiscovery() }
        val socket = device.createRfcommSocketToServiceRecord(RFCOMM_UUID)
        try {
            socket.connect()
            val reader = TokenReader(socket.inputStream)
            reader.start()
            val output = socket.outputStream
            try {
                output.write(WatchFaceTransferCodec.HANDSHAKE.toByteArray(Charsets.US_ASCII))
                output.flush()
                reader.await(WatchFaceTransferCodec.HANDSHAKE_ACK)

                val message = WatchFaceTransferCodec.fileMessage(destination, file.name, file.length())
                output.write(message.toByteArray(Charsets.US_ASCII))
                output.flush()
                reader.await(WatchFaceTransferCodec.FILE_READY)

                val blocks = packets.groupBy { it.blockIndex }
                var lastProgress = -1
                for ((blockIndex, blockPackets) in blocks) {
                    val isFinalBlock = blockPackets.last().final
                    var resendCount = 0
                    var blockAcknowledged = false
                    var fileAcknowledged = false
                    while (!blockAcknowledged && !fileAcknowledged) {
                        blockPackets.forEach { packet ->
                            output.write(packet.bytes)
                        }
                        output.flush()
                        val token = reader.await(
                            WatchFaceTransferCodec.PACKET_RESEND,
                            WatchFaceTransferCodec.PACKET_ACK,
                            WatchFaceTransferCodec.FILE_ACK,
                            timeoutMs = 30_000L,
                        )
                        when (token) {
                            WatchFaceTransferCodec.PACKET_RESEND -> {
                                resendCount++
                                if (resendCount > 10) {
                                    throw IOException("Watch requested too many block resends")
                                }
                            }
                            WatchFaceTransferCodec.PACKET_ACK -> blockAcknowledged = true
                            WatchFaceTransferCodec.FILE_ACK -> {
                                if (!isFinalBlock) {
                                    throw IOException("Watch acknowledged the file before the last block")
                                }
                                fileAcknowledged = true
                            }
                            else -> throw IOException("Unexpected file transfer response: $token")
                        }
                    }
                    if (isFinalBlock && blockAcknowledged) {
                        // Samsung sends "32" after the final 310 block ACK to verify the upload;
                        // the watch replies "320" when the file is complete.
                        output.write("32".toByteArray(Charsets.US_ASCII))
                        output.flush()
                        val token = reader.await(
                            WatchFaceTransferCodec.FILE_ACK,
                            WatchFaceTransferCodec.PACKET_RESEND,
                        )
                        if (token != WatchFaceTransferCodec.FILE_ACK) {
                            throw IOException("Watch requested resend after final verification")
                        }
                    }
                    val progress = ((blockIndex + 1) * 100 / blocks.size)
                    if (progress != lastProgress) {
                        lastProgress = progress
                        onProgress(progress)
                    }
                }

                Thread.sleep(250)
                output.write(WatchFaceTransferCodec.STOP.toByteArray(Charsets.US_ASCII))
                output.flush()
                reader.await(WatchFaceTransferCodec.STOP_ACK)
            } finally {
                reader.close()
            }
        } finally {
            runCatching { socket.close() }
        }
    }

    private class TokenReader(private val input: InputStream) {
        private val chunks = LinkedBlockingQueue<ByteArray>()
        private val buffer = StringBuilder()
        private var failure: Throwable? = null

        private val thread = Thread({
            val bytes = ByteArray(4096)
            try {
                while (true) {
                    val read = input.read(bytes)
                    if (read < 0) {
                        chunks.offer(ByteArray(0))
                        return@Thread
                    }
                    if (read > 0) chunks.offer(bytes.copyOf(read))
                }
            } catch (error: Throwable) {
                failure = error
                chunks.offer(ByteArray(0))
            }
        }, "OpenFit3-SppReader").apply {
            isDaemon = true
        }

        fun start() = thread.start()

        fun await(vararg tokens: String, timeoutMs: Long = 20_000L): String {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (true) {
                val match = findToken(tokens)
                if (match != null) {
                    val (token, index) = match
                    buffer.delete(0, index + token.length)
                    return token
                }
                if (buffer.length > 4096) buffer.setLength(0)
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0) throw IOException("Timed out waiting for watch response")
                val chunk = chunks.poll(minOf(remaining, 200L), TimeUnit.MILLISECONDS) ?: continue
                if (chunk.isEmpty()) {
                    failure?.let { throw IOException("SPP read failed: ${it.message}", it) }
                    throw IOException("Watch closed SPP connection")
                }
                buffer.append(String(chunk, Charsets.ISO_8859_1))
                if (buffer.contains("open error")) {
                    throw IOException("Watch rejected file path: $buffer")
                }
            }
        }

        private fun findToken(tokens: Array<out String>): Pair<String, Int>? {
            var bestIndex = -1
            var bestToken: String? = null
            for (token in tokens) {
                val index = buffer.indexOf(token)
                if (index >= 0 && (bestIndex < 0 || index < bestIndex)) {
                    bestIndex = index
                    bestToken = token
                }
            }
            return if (bestToken != null) bestToken to bestIndex else null
        }

        fun close() {
            thread.interrupt()
        }
    }
}
