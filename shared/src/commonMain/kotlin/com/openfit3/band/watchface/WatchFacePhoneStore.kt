package com.openfit3.band.watchface

import com.openfit3.protocol.codec.WatchFaceCodec

/** One downloadable style/preview of a catalogue watch face. */
data class WatchFaceCatalogStyle(
    val id: Int,
    val previewUrl: String,
)

/** Metadata fetched from the Samsung VAS watch-face catalogue. */
data class WatchFaceCatalogFace(
    val faceId: Int,
    val name: String,
    val styles: List<WatchFaceCatalogStyle>,
    val appId: String? = null,
    val versionCode: Long = 0L,
    val downloaded: Boolean = false,
)

/** A watch face whose package/binary is stored in the phone-side app data directory. */
data class StoredWatchFace(
    val faceId: Int,
    val name: String,
    val appId: String? = null,
    val versionCode: Long = 0L,
    val binaryFileName: String = binaryFileName(faceId),
    val packageFileName: String? = null,
    val styleIds: List<Int> = emptyList(),
    val previewFileNames: Map<Int, String> = emptyMap(),
    val addedAtMillis: Long = 0L,
) {
    companion object {
        fun binaryFileName(faceId: Int): String =
            "SM-R390_${faceId.toString().padStart(5, '0')}_256x402.bin"
    }
}

data class WatchFacePhoneSnapshot(
    val catalog: List<WatchFaceCatalogFace> = emptyList(),
    val library: List<StoredWatchFace> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
)

data class WatchFaceArchiveInfo(
    val catalogCount: Int,
    val libraryCount: Int,
    val missingBinaryFaceIds: List<Int> = emptyList(),
)

/**
 * Phone-side watch-face subsystem handlers. All data lives under the app's
 * `files/watchface` directory; network/catalogue work is done on demand.
 */
interface WatchFacePhoneStore {
    suspend fun load(): WatchFacePhoneSnapshot
    suspend fun refreshCatalog(): WatchFacePhoneSnapshot
    suspend fun downloadFace(faceId: Int): StoredWatchFace
    suspend fun downloadAllFaces(
        onProgress: (completed: Int, total: Int, faceId: Int) -> Unit = { _, _, _ -> },
    ): WatchFacePhoneSnapshot
    suspend fun importBinary(
        sourcePath: String,
        faceId: Int = 110,
        name: String = "Big hours",
    ): StoredWatchFace
    suspend fun deleteFace(faceId: Int)
    suspend fun reorderFaces(orderedFaceIds: List<Int>)
    fun binaryPath(faceId: Int): String?
    fun previewPath(faceId: Int, styleId: Int): String?
    suspend fun previewBytes(faceId: Int, styleId: Int): ByteArray?
}

expect fun getWatchFacePhoneStore(): WatchFacePhoneStore

/** Appends a new stored face to the end; updates keep their existing order slot. */
fun mergeStoredWatchFace(
    library: List<StoredWatchFace>,
    face: StoredWatchFace,
): List<StoredWatchFace> {
    val index = library.indexOfFirst { it.faceId == face.faceId }
    if (index < 0) return library + face
    return library.toMutableList().also { it[index] = face }
}

/** Applies a requested phone-library order and keeps any missing faces at the end. */
fun reorderStoredWatchFaces(
    library: List<StoredWatchFace>,
    orderedFaceIds: List<Int>,
): List<StoredWatchFace> {
    if (library.isEmpty()) return library
    val byId = library.associateBy { it.faceId }
    val result = mutableListOf<StoredWatchFace>()
    orderedFaceIds.forEach { id ->
        val face = byId[id] ?: return@forEach
        if (result.none { it.faceId == id }) result += face
    }
    library.forEach { face ->
        if (result.none { it.faceId == face.faceId }) result += face
    }
    return result
}

/**
 * Keeps a stable band watch-face order: existing entries retain their positions,
 * newly installed faces append at the end, and removed faces drop out.
 */
fun reconcileBandWatchFaceOrder(
    currentOrder: List<WatchFaceCodec.FaceRef>,
    installed: List<WatchFaceCodec.InstalledFace>,
): List<WatchFaceCodec.FaceRef> =
    WatchFaceCodec.reconcileOrder(currentOrder, installed)
