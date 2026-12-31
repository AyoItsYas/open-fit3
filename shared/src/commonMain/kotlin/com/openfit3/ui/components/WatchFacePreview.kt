package com.openfit3.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

/**
 * Resolves a watch face preview image for the given installed face id/sampler when the
 * face is not available as a bundled stock preview. On Android this looks up the face in
 * the Samsung official face catalog and caches its preview image.
 */
@Composable
expect fun rememberWatchFacePreview(faceId: Int?, sampler: Int): ImageBitmap?
