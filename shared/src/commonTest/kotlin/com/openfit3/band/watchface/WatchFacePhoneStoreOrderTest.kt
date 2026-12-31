package com.openfit3.band.watchface

import com.openfit3.protocol.codec.WatchFaceCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WatchFacePhoneStoreOrderTest {
    private fun stored(id: Int) = StoredWatchFace(faceId = id, name = "Face $id")

    @Test
    fun mergeAppendsNewFacesAndKeepsExistingSlot() {
        val library = listOf(stored(1), stored(2))
        val merged = mergeStoredWatchFace(library, stored(3))
        assertEquals(listOf(1, 2, 3), merged.map { it.faceId })

        val updated = mergeStoredWatchFace(merged, stored(2).copy(name = "Updated"))
        assertEquals(listOf(1, 2, 3), updated.map { it.faceId })
        assertEquals("Updated", updated[1].name)
    }

    @Test
    fun reorderKeepsMissingFacesAtEnd() {
        val library = listOf(stored(1), stored(2), stored(3))
        val reordered = reorderStoredWatchFaces(library, listOf(3, 99, 1))
        assertEquals(listOf(3, 1, 2), reordered.map { it.faceId })
    }

    @Test
    fun reconcileBandOrderAppendsNewInstalledFacesAtEnd() {
        val existing = listOf(
            WatchFaceCodec.FaceRef(22, 0),
            WatchFaceCodec.FaceRef(110, 0),
        )
        val installed = listOf(
            WatchFaceCodec.InstalledFace(110, 0, null, false),
            WatchFaceCodec.InstalledFace(254, 0, null, true),
            WatchFaceCodec.InstalledFace(22, 0, null, false),
        )
        val reconciled = reconcileBandWatchFaceOrder(existing, installed)
        assertEquals(
            listOf(
                WatchFaceCodec.FaceRef(22, 0),
                WatchFaceCodec.FaceRef(110, 0),
                WatchFaceCodec.FaceRef(254, 0),
            ),
            reconciled,
        )
        assertTrue(reconciled.last().id == 254)
    }
}
