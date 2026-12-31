package com.openfit3.protocol.core

/** Assembles one SAP response at a time; invalid continuations are dropped. */
class SapReassembler {
    private var serviceId: Int? = null
    private var stream = -1
    private var nextSequence = 0
    private val data = ByteWriter()

    fun reset() {
        serviceId = null
        stream = -1
        nextSequence = 0
        data.clear()
    }

    fun push(fragment: SapCodec.Fragment): Pair<Int, ByteArray>? {
        if (fragment.kind == 0) {
            reset()
            return fragment.serviceId?.let { it to fragment.payload }
        }
        if (fragment.kind == 1) {
            reset()
            if (fragment.sequence != 0 || fragment.serviceId == null) return null
            serviceId = fragment.serviceId
            stream = fragment.stream
            nextSequence = 1
            data.bytes(fragment.payload)
            return null
        }
        val id = serviceId ?: return null
        if (fragment.stream != stream || fragment.sequence != nextSequence ||
            fragment.kind !in 2..3 || data.length + fragment.payload.size > SapCodec.MAX_MESSAGE_BYTES) {
            reset()
            return null
        }
        data.bytes(fragment.payload)
        nextSequence++
        if (fragment.kind != 3) return null
        val result = id to data.toByteArray()
        reset()
        return result
    }
}
