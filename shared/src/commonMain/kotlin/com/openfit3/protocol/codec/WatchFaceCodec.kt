package com.openfit3.protocol.codec

import com.openfit3.protocol.core.SaMessageCodec

/**
 * Watch face service 6 requests and parsers, ported from the Fit3 reference client.
 *
 * The watch supports three read-only face messages:
 *  - id 0: all faces info (current face, maximum slots, installed entry list)
 *  - id 1: installed face list
 *  - id 2: current face
 *
 * Entries use the Samsung face schema (tag 24, field count, then field/value pairs).
 * Unknown field widths are rejected instead of scanning for IDs.
 */
object WatchFaceCodec {
    const val MSG_ALL_FACES_INFO = 0
    const val MSG_INSTALLED_FACES = 1
    const val MSG_CURRENT_FACE = 2
    const val MSG_SET_CURRENT_FACE = 3
    const val MSG_INSTALL_FACE = 4
    const val MSG_DELETE_FACE = 5
    const val MSG_GET_CURRENT_ORDER = 9
    const val MSG_SET_CURRENT_ORDER = 10

    const val ORDER_TYPE_RECENT = 1
    const val ORDER_TYPE_CUSTOM = 2

    private const val FIELD_WIRE_ID = 4
    private const val FIELD_INSTALL_RESULT = 22
    private const val FIELD_UNINSTALL_RESULT = 26
    private const val FIELD_VERSION = 5
    private const val FIELD_NAME = 6
    private const val FIELD_DESCRIPTION = 7
    private const val FIELD_STYLE_ID = 8
    private const val FIELD_CURRENT = 11
    private const val FIELD_WIDGET_INDEX = 17
    private const val FIELD_BACKGROUND = 19
    private const val FIELD_ORDER_TYPE = 25
    private const val FIELD_SAMPLER_ID = 29
    private const val FIELD_EXTRA = 30
    private const val ENTRY_TAG = 24

    val allFacesInfoRequest: ByteArray = SaMessageCodec.fixedRequest(MSG_ALL_FACES_INFO)
    val installedFacesRequest: ByteArray = SaMessageCodec.fixedRequest(MSG_INSTALLED_FACES)
    val currentFaceRequest: ByteArray = SaMessageCodec.fixedRequest(MSG_CURRENT_FACE)
    val currentOrderRequest: ByteArray = SaMessageCodec.fixedRequest(MSG_GET_CURRENT_ORDER)

    data class FaceRef(val id: Int, val sampler: Int) {
        init {
            require(id in 1..99999 && sampler in 0..9)
        }
        val wireId: Int get() = id and 255
    }

    data class OrderTypeInfo(val type: Int)

    data class OrderInfo(
        val type: Int,
        val faces: List<FaceRef>,
    )

    data class InstalledFace(
        val id: Int,
        val sampler: Int,
        val name: String?,
        val current: Boolean,
        val version: String? = null,
    ) {
        val wireId: Int get() = id and 255
        val remotelyAddressable: Boolean get() = id in 1..255
    }

    data class CurrentFaceInfo(val id: Int, val sampler: Int)

    data class InstallResult(
        val id: Int,
        val sampler: Int,
        val status: Int,
    )

    data class UninstallResult(
        val id: Int,
        val sampler: Int,
        val success: Boolean,
    )

    data class FacesInfo(
        val currentId: Int,
        val maximum: Int,
        val faces: List<InstalledFace>,
    )

    fun setCurrentFaceRequest(id: Int, sampler: Int): ByteArray {
        require(id in 1..99999 && sampler in 0..9)
        // Samsung SetCurrentBandFaceRequestBuilder: message 3, WF_ID 4, WF_SAMPLER_ID 29.
        return SaMessageCodec.fixedRequest(
            MSG_SET_CURRENT_FACE,
            SaMessageCodec.byteParam(FIELD_WIRE_ID, id and 255),
            SaMessageCodec.byteParam(FIELD_SAMPLER_ID, sampler),
        )
    }

    fun deleteFaceRequest(id: Int, sampler: Int): ByteArray {
        require(id in 1..99999 && sampler in 0..9)
        // UninstallBandFaceRequestBuilder; AZA3 FUN_0c1105f0.
        return byteArrayOf(5, 4, (id and 255).toByte(), 29, sampler.toByte())
    }

    /** InstallBandFaceRequestBuilder: fixed request id 4, WF_ID(4), WF_SAMPLER_ID(29). */
    fun installFaceRequest(id: Int, sampler: Int): ByteArray {
        require(id in 1..99999 && sampler in 0..9)
        return SaMessageCodec.fixedRequest(
            MSG_INSTALL_FACE,
            SaMessageCodec.byteParam(FIELD_WIRE_ID, id and 255),
            SaMessageCodec.byteParam(FIELD_SAMPLER_ID, sampler),
        )
    }

    /**
     * SetCurrentOrderRequestBuilder: fixed request id 10, WF_CURRENT_ORDER(25) = type,
     * then optional count byte followed by repeated [WF_ID(4), id][WF_SAMPLER_ID(29), sampler].
     */
    fun setOrderRequest(type: Int, faces: List<FaceRef>): ByteArray {
        require(type == ORDER_TYPE_RECENT || type == ORDER_TYPE_CUSTOM)
        require(faces.size <= 255)
        val writer = com.openfit3.protocol.core.ByteWriter()
            .u8(SaMessageCodec.header(SaMessageCodec.FORMAT_FIXED, SaMessageCodec.TYPE_REQUEST, MSG_SET_CURRENT_ORDER).toInt() and 0xff)
            .u8(FIELD_ORDER_TYPE)
            .u8(type)
        if (faces.isNotEmpty()) {
            writer.u8(faces.size)
            faces.forEach { face ->
                writer.u8(FIELD_WIRE_ID).u8(face.wireId)
                writer.u8(FIELD_SAMPLER_ID).u8(face.sampler)
            }
        }
        return writer.toByteArray()
    }

    /** GetCurrentOrderResponseParser: fixed response id 9, [WF_CURRENT_ORDER(25), type]. */
    fun parseCurrentOrderResponse(message: ByteArray): OrderTypeInfo? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            header.type != SaMessageCodec.TYPE_RESPONSE ||
            header.id != MSG_GET_CURRENT_ORDER ||
            message.size != 3 ||
            (message[1].toInt() and 255) != FIELD_ORDER_TYPE
        ) return null
        val type = message[2].toInt() and 255
        if (type != ORDER_TYPE_RECENT && type != ORDER_TYPE_CUSTOM) return null
        return OrderTypeInfo(type)
    }

    /** SetCurrentOrderResponseParser: fixed response id 10, [25, type, count, pairs...]. */
    fun parseSetOrderResponse(message: ByteArray): OrderInfo? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            header.type != SaMessageCodec.TYPE_RESPONSE ||
            header.id != MSG_SET_CURRENT_ORDER ||
            message.size < 4 ||
            (message[1].toInt() and 255) != FIELD_ORDER_TYPE
        ) return null
        val type = message[2].toInt() and 255
        if (type != ORDER_TYPE_RECENT && type != ORDER_TYPE_CUSTOM) return null
        val count = message[3].toInt() and 255
        if (count > 100 || message.size != 4 + count * 4) return null
        val faces = mutableListOf<FaceRef>()
        var offset = 4
        repeat(count) {
            if ((message[offset].toInt() and 255) != FIELD_WIRE_ID ||
                (message[offset + 2].toInt() and 255) != FIELD_SAMPLER_ID
            ) return null
            val wireId = message[offset + 1].toInt() and 255
            val sampler = message[offset + 3].toInt() and 255
            if (wireId !in 1..255 || sampler !in 0..9) return null
            faces += FaceRef(wireId, sampler)
            offset += 4
        }
        return OrderInfo(type, faces)
    }

    /** Reorders [installed] according to [ordered] by low-byte wire identity, appending leftovers. */
    fun applyOrder(
        installed: List<InstalledFace>,
        ordered: List<FaceRef>,
    ): List<InstalledFace> {
        if (installed.isEmpty()) return installed
        val byKey = installed.groupBy { it.wireId to it.sampler }
        val result = mutableListOf<InstalledFace>()
        ordered.forEach { ref ->
            val candidates = byKey[ref.wireId to ref.sampler].orEmpty()
            val match = candidates.firstOrNull { it.id == ref.id }
                ?: candidates.firstOrNull() ?: return@forEach
            if (result.none { it.id == match.id && it.sampler == match.sampler }) {
                result += match
            }
        }
        installed.forEach { face ->
            if (result.none { it.id == face.id && it.sampler == face.sampler }) result += face
        }
        return result
    }

    /** Reconciles a requested custom order with the installed face set. */
    fun reconcileOrder(ordered: List<FaceRef>, installed: List<InstalledFace>): List<FaceRef> {
        val result = mutableListOf<FaceRef>()
        ordered.forEach { ref ->
            val match = installed.firstOrNull {
                it.wireId == ref.wireId && it.sampler == ref.sampler && it.id == ref.id
            } ?: installed.firstOrNull {
                it.wireId == ref.wireId && it.sampler == ref.sampler
            }
            if (match != null && result.none { it.id == match.id && it.sampler == match.sampler }) {
                result += FaceRef(match.id, match.sampler)
            }
        }
        installed.forEach { face ->
            if (result.none { it.id == face.id && it.sampler == face.sampler }) {
                result += FaceRef(face.id, face.sampler)
            }
        }
        return result
    }

    /** Parses the captured watch-originated face change: fixed request id 3 (`03 04 <id> 1d <sampler>`). */
    fun parseWatchFaceChanged(message: ByteArray): CurrentFaceInfo? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            header.type != SaMessageCodec.TYPE_REQUEST ||
            header.id != MSG_SET_CURRENT_FACE
        ) return null
        return findFaceInfo(message)
    }

    /** Parses SetCurrentBandFaceResponse: fixed response id 3 with WF_ID/WF_SAMPLER_ID. */
    fun parseSetCurrentFaceResponse(message: ByteArray): CurrentFaceInfo? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            header.type != SaMessageCodec.TYPE_RESPONSE ||
            header.id != MSG_SET_CURRENT_FACE
        ) return null
        return findFaceInfo(message)
    }

    /** InstallBandFaceResponseParser: [22, result, 4, id, 29, sampler]. */
    fun parseInstallFaceResponse(message: ByteArray): InstallResult? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            header.type != SaMessageCodec.TYPE_RESPONSE ||
            header.id != MSG_INSTALL_FACE ||
            message.size != 7 ||
            (message[1].toInt() and 255) != FIELD_INSTALL_RESULT ||
            (message[3].toInt() and 255) != FIELD_WIRE_ID ||
            (message[5].toInt() and 255) != FIELD_SAMPLER_ID
        ) return null
        return InstallResult(
            id = message[4].toInt() and 255,
            sampler = message[6].toInt() and 255,
            status = message[2].toInt() and 255,
        )
    }

    /** Watch-originated face deletion: fixed request id 5 (`05 04 <id> 1d <sampler>`). */
    fun parseDeleteFaceRequest(message: ByteArray): UninstallResult? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            header.type != SaMessageCodec.TYPE_REQUEST ||
            header.id != MSG_DELETE_FACE ||
            message.size != 5 ||
            (message[1].toInt() and 255) != FIELD_WIRE_ID ||
            (message[3].toInt() and 255) != FIELD_SAMPLER_ID
        ) return null
        val wireId = message[2].toInt() and 255
        val sampler = message[4].toInt() and 255
        if (wireId !in 1..255 || sampler !in 0..9) return null
        // Need full id; watch sends low byte only. Resolve by wire id + sampler in caller? 
        return UninstallResult(id = wireId, sampler = sampler, success = true)
    }

    /** UninstallBandFaceResponse[Parser]: [4, id, 29, sampler, 26, result]. */
    fun parseUninstallFaceResponse(message: ByteArray): UninstallResult? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            (header.type != SaMessageCodec.TYPE_RESPONSE && header.type != SaMessageCodec.TYPE_REQUEST) ||
            header.id != MSG_DELETE_FACE ||
            message.size != 7 ||
            (message[1].toInt() and 255) != FIELD_WIRE_ID ||
            (message[3].toInt() and 255) != FIELD_SAMPLER_ID ||
            (message[5].toInt() and 255) != FIELD_UNINSTALL_RESULT
        ) return null
        val result = message[6].toInt() and 255
        if (result !in 0..1) return null
        return UninstallResult(
            id = message[2].toInt() and 255,
            sampler = message[4].toInt() and 255,
            success = result == 1,
        )
    }

    fun parseAllFacesInfo(message: ByteArray): FacesInfo? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.type != SaMessageCodec.TYPE_RESPONSE || header.id != MSG_ALL_FACES_INFO ||
            message.size < 9 || message[1] != 0.toByte() || message[3] != 1.toByte() ||
            message[5] != 2.toByte() || message[7] != 3.toByte() || message[6] != message[8]) {
            return null
        }
        val maximum = message[4].toInt() and 255
        val count = message[8].toInt() and 255
        if (maximum == 0 || count > maximum) return null
        val faces = parseFaceEntries(message, 9, count) ?: return null
        if (faces.isNotEmpty() && (faces.count { it.current } != 1 ||
                faces.single { it.current }.wireId != (message[2].toInt() and 255))) {
            return null
        }
        val currentId = faces.singleOrNull { it.current }?.id ?: (message[2].toInt() and 255)
        return FacesInfo(currentId, maximum, faces)
    }

    /** Schema-based parsing: never interpret string/customization bytes as IDs. */
    fun parseInstalledFaces(message: ByteArray): List<InstalledFace>? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.type != SaMessageCodec.TYPE_RESPONSE || header.id != MSG_INSTALLED_FACES) return null
        if (message.size < 3 || (message[1].toInt() and 255) != 3) return null // WATCHFACE_LIST
        val count = message[2].toInt() and 255
        return parseFaceEntries(message, 3, count)
    }

    fun parseCurrentFaceInfo(message: ByteArray): CurrentFaceInfo? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.type != SaMessageCodec.TYPE_RESPONSE || header.id != MSG_CURRENT_FACE) return null
        return findFaceInfo(message)
    }

    /** GET_CURRENT alone has no full identity. Ambiguous low-byte aliases need GET_ALL_INFO. */
    fun resolveCurrentFace(info: CurrentFaceInfo, faces: List<InstalledFace>): CurrentFaceInfo? {
        val candidates = faces.filter { it.wireId == info.id && it.sampler == info.sampler }
        return when {
            candidates.size == 1 -> CurrentFaceInfo(candidates.single().id, info.sampler)
            candidates.size > 1 -> null
            else -> info
        }
    }

    fun describe(message: ByteArray): String {
        val header = SaMessageCodec.parseHeader(message) ?: return "Watch face packet"
        return when (header.id) {
            MSG_ALL_FACES_INFO -> "[FACE_INFO]"
            MSG_INSTALLED_FACES -> "[FACE_LIST]"
            MSG_CURRENT_FACE -> parseCurrentFaceInfo(message)?.let {
                "[CURRENT_FACE id=${it.id} sampler=${it.sampler}]"
            } ?: "[CURRENT_FACE]"
            MSG_SET_CURRENT_FACE -> findFaceInfo(message)?.let {
                "[SET_FACE id=${it.id} sampler=${it.sampler}]"
            } ?: "[SET_FACE]"
            MSG_INSTALL_FACE -> parseInstallFaceResponse(message)?.let {
                "[INSTALL_FACE id=${it.id} sampler=${it.sampler} status=${it.status}]"
            } ?: "[INSTALL_FACE]"
            MSG_DELETE_FACE -> parseUninstallFaceResponse(message)?.let {
                "[DELETE_FACE id=${it.id} sampler=${it.sampler} success=${it.success}]"
            } ?: "[DELETE_FACE]"
            MSG_GET_CURRENT_ORDER -> parseCurrentOrderResponse(message)?.let {
                "[CURRENT_ORDER type=${it.type}]"
            } ?: "[CURRENT_ORDER]"
            MSG_SET_CURRENT_ORDER -> parseSetOrderResponse(message)?.let {
                "[SET_ORDER type=${it.type} faces=${it.faces.joinToString(",") { f -> "${f.id}/${f.sampler}" }}]"
            } ?: "[SET_ORDER]"
            else -> "[FACE_MSG id=${header.id}]"
        }
    }

    private fun findFaceInfo(message: ByteArray): CurrentFaceInfo? {
        if (message.size != 5) return null
        var id: Int? = null
        var sampler: Int? = null
        for (i in 1 until message.lastIndex step 2) {
            when (message[i].toInt() and 255) {
                FIELD_WIRE_ID -> {
                    if (id != null) return null
                    id = message[i + 1].toInt() and 255
                }
                FIELD_SAMPLER_ID -> {
                    if (sampler != null) return null
                    sampler = message[i + 1].toInt() and 255
                }
                else -> return null
            }
        }
        return CurrentFaceInfo(id ?: return null, sampler ?: return null)
    }

    private fun parseFaceEntries(message: ByteArray, start: Int, count: Int): List<InstalledFace>? {
        if (count > 100) return null
        var offset = start
        val result = mutableListOf<InstalledFace>()
        repeat(count) {
            if (offset + 2 > message.size || (message[offset++].toInt() and 255) != ENTRY_TAG) return null
            val fields = message[offset++].toInt() and 255
            if (fields !in 1..32) return null
            val seen = mutableSetOf<Int>()
            var id: Int? = null
            var sampler: Int? = null
            var name: String? = null
            var version: String? = null
            var current = false
            repeat(fields) {
                if (offset + 2 > message.size) return null
                val field = message[offset++].toInt() and 255
                if (!seen.add(field)) return null
                val value = message[offset++].toInt() and 255
                when (field) {
                    FIELD_VERSION, FIELD_NAME, FIELD_DESCRIPTION, FIELD_BACKGROUND -> {
                        if (offset + value > message.size) return null
                        val text = message.copyOfRange(offset, offset + value).decodeToString()
                        if (field == FIELD_NAME) {
                            name = text.trimEnd('\u0000').trim().takeIf { it.isNotBlank() }
                        }
                        if (field == FIELD_VERSION) version = text.trimEnd('\u0000')
                        offset += value
                    }
                    FIELD_WIDGET_INDEX -> {
                        if (offset + value > message.size) return null
                        offset += value
                    }
                    4, in 8..16, 18, 29, 30 -> {
                        when (field) {
                            FIELD_WIRE_ID -> id = value
                            FIELD_STYLE_ID, FIELD_SAMPLER_ID -> {
                                if (sampler != null && sampler != value) return null
                                sampler = value // AZA3 list uses STYLE_ID=8, not WF_SAMPLER_ID=29.
                            }
                            FIELD_CURRENT -> {
                                if (value !in 0..1) return null
                                current = value == 1
                            }
                        }
                    }
                    else -> return null
                }
            }
            val wireId = id ?: return null
            // Firmware sends the low byte in WF_ID, but its generated name can retain
            // all five digits. Require both to agree; never identify a face by low byte alone.
            val namedId = name?.let { Regex("^wf_name-(\\d{5})$").matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }
            if (namedId != null && (namedId !in 1..99999 || (namedId and 255) != wireId)) return null
            result += InstalledFace(namedId ?: wireId, sampler ?: return null, name, current, version)
        }
        if (offset != message.size || result.distinctBy { it.id to it.sampler }.size != count ||
            result.count { it.current } > 1) {
            return null
        }
        return result
    }
}
