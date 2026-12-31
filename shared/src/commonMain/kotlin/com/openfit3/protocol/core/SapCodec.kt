package com.openfit3.protocol.core

/**
 * Samsung Accessory Protocol (SAP) framing carried over the Fit3 GATT notify/write pair.
 *
 * A frame is: [length prefix][body][CRC16(body)]. Length prefixes are either two equal
 * bytes (short form) or four bytes plus a CRC16 over the length for long form. The body
 * starts with a fragment header (flags, stream/sequence) and, for FIRST frames, the
 * service id twice.
 */
object SapCodec {
    const val CAPABILITY_REQUEST = 0x14
    const val CAPABILITY_RESPONSE = 0x15

    const val SERVICE_OOBE = 1
    const val SERVICE_CALL = 3
    const val SERVICE_LOCATION = 4
    const val SERVICE_WEATHER = 5
    const val SERVICE_WATCHFACE = 6
    const val SERVICE_NOTIFICATIONS = 7
    const val SERVICE_CALENDAR = 8
    const val SERVICE_MEDIA = 9
    const val SERVICE_HEALTH = 10
    const val SERVICE_SETTINGS = 11
    const val SERVICE_ALARM = 13
    const val SERVICE_WIDGETS = 15
    const val SERVICE_QUICK_MESSAGES = 18
    const val SERVICE_QUICK_PANEL = 19
    const val SERVICE_APPS = 24
    const val SERVICE_OTA_TRANSFER = 30

    const val MAX_MESSAGE_BYTES = 64 * 1024

    data class Fragment(
        val kind: Int,
        val sequence: Int,
        val stream: Int,
        val serviceId: Int?,
        val payload: ByteArray,
    )

    fun capabilityResponse(request: ByteArray): ByteArray {
        require(request.size == 105 && (request[0].toInt() and 0xff) == 104) {
            "Invalid Fit3 capability length"
        }
        require((request[1].toInt() and 0xff) == CAPABILITY_REQUEST) {
            "Not a capability request"
        }
        return request.copyOf().also { it[1] = CAPABILITY_RESPONSE.toByte() }
    }

    fun negotiatedTransportMtu(request: ByteArray): Int {
        require(request.size == 105)
        return ((request[0x2c].toInt() and 0xff) shl 8) or
            (request[0x2d].toInt() and 0xff)
    }

    fun encodeSingle(serviceId: Int, message: ByteArray, transportMtu: Int): ByteArray {
        require(serviceId in 1..31 && message.isNotEmpty())
        require(transportMtu in 15..500)
        val body = ByteArray(4 + message.size)
        body[0] = 0
        body[1] = 0x40
        body[2] = serviceId.toByte()
        body[3] = serviceId.toByte()
        message.copyInto(body, 4)
        val frame = encodeTransportBody(body, transportMtu)
        require(frame.size <= transportMtu) { "Fragmentation required" }
        return frame
    }

    /**
     * Encode one SAP message into one or more transport frames.
     * Fragment kinds: FIRST=1, CONTINUE=2, LAST=3 (single packet is kind 0).
     */
    fun encodeMessage(
        serviceId: Int,
        message: ByteArray,
        transportMtu: Int,
        stream: Int = 0,
    ): List<ByteArray> {
        require(serviceId in 1..31 && message.isNotEmpty())
        require(transportMtu in 15..500)
        require(stream in 0..7)
        runCatching { encodeSingle(serviceId, message, transportMtu) }.getOrNull()?.let { return listOf(it) }

        val prefixSize = if (transportMtu < 256) 2 else 4
        val crcSize = 2
        val firstHeader = 4
        val continueHeader = 2
        val firstCapacity = transportMtu - prefixSize - crcSize - firstHeader
        val continueCapacity = transportMtu - prefixSize - crcSize - continueHeader
        require(firstCapacity > 0 && continueCapacity > 0)

        val out = mutableListOf<ByteArray>()
        var offset = 0
        var sequence = 0
        val firstTake = minOf(firstCapacity, message.size)
        val firstBody = ByteWriter(4 + firstTake)
            .u8((1 shl 1))
            .u8((stream shl 5) or sequence)
            .u8(serviceId)
            .u8(serviceId)
            .bytes(message, 0, firstTake)
            .toByteArray()
        out += encodeTransportBody(firstBody, transportMtu)
        offset = firstTake
        sequence++

        while (offset < message.size) {
            require(sequence <= 15) { "SAP message needs more than 16 fragments" }
            val take = minOf(continueCapacity, message.size - offset)
            val last = offset + take >= message.size
            val kind = if (last) 3 else 2
            val body = ByteWriter(2 + take)
                .u8(kind shl 1)
                .u8((stream shl 5) or sequence)
                .bytes(message, offset, take)
                .toByteArray()
            out += encodeTransportBody(body, transportMtu)
            offset += take
            sequence++
        }
        return out
    }

    private fun encodeTransportBody(body: ByteArray, transportMtu: Int): ByteArray {
        val prefixSize = if (transportMtu < 256) 2 else 4
        val writer = ByteWriter()
        if (prefixSize == 2) {
            require(body.size <= 255)
            writer.u8(body.size).u8(body.size)
        } else {
            require(body.size <= 0xffff)
            val length = byteArrayOf((body.size ushr 8).toByte(), body.size.toByte())
            writer.bytes(length).bytes(crcBytes(length))
        }
        writer.bytes(body).bytes(crcBytes(body))
        return writer.toByteArray()
    }

    fun decodeFrame(frame: ByteArray): Fragment {
        require(frame.size >= 8) { "Frame too short" }
        val shortLength = frame[0].toInt() and 0xff
        val shortOk = frame[0] == frame[1] && shortLength + 4 == frame.size
        val longLength = (shortLength shl 8) or (frame[1].toInt() and 0xff)
        val longOk = frame.size >= 10 && longLength + 6 == frame.size &&
            frame.copyOfRange(2, 4).contentEquals(crcBytes(frame.copyOfRange(0, 2)))
        val prefixSize = when {
            shortOk -> 2
            longOk -> 4
            else -> error("Invalid SAP frame prefix")
        }
        val body = frame.copyOfRange(prefixSize, frame.size - 2)
        require(frame.copyOfRange(frame.size - 2, frame.size).contentEquals(crcBytes(body))) {
            "Invalid SAP frame CRC"
        }
        require(body.size >= 2)
        val flags = body[0].toInt() and 0xff
        require((flags ushr 6) == 0) { "Unsupported SAP control frame" }
        val kind = (flags ushr 1) and 3
        val sequenceFlags = body[1].toInt() and 0xff
        val first = kind == 0 || kind == 1
        if (first) require(body.size >= 4 && body[2] == body[3])
        return Fragment(
            kind = kind,
            sequence = sequenceFlags and 0x0f,
            stream = sequenceFlags ushr 5,
            serviceId = if (first) body[2].toInt() and 0xff else null,
            payload = body.copyOfRange(if (first) 4 else 2, body.size),
        )
    }
}
