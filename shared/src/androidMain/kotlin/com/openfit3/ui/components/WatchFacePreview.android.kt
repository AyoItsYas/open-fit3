package com.openfit3.ui.components

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.openfit3.band.watchface.getWatchFacePhoneStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
actual fun rememberWatchFacePreview(faceId: Int?, sampler: Int): ImageBitmap? {
    if (faceId == null) return null
    val store = getWatchFacePhoneStore()
    val preview by produceState<ImageBitmap?>(null, faceId, sampler, store) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = store.previewBytes(faceId, sampler) ?: return@runCatching null
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }
    return preview
}
