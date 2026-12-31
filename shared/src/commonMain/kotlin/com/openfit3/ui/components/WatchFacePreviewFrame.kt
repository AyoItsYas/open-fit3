package com.openfit3.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import openfit3.shared.generated.resources.Res
import openfit3.shared.generated.resources.fit3_preview_body
import org.jetbrains.compose.resources.imageResource

/**
 * Samsung Fit3 case artwork cropped at render time to the device silhouette (no strap).
 * The source artwork keeps its transparent display aperture at 242 x 378 within the
 * 328 x 472 body, matching the Fit3 preview frame used across the app.
 */
@Composable
internal fun WatchFacePreviewFrame(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val body = imageResource(Res.drawable.fit3_preview_body)
    BoxWithConstraints(modifier.aspectRatio(328f / 472f)) {
        Box(
            modifier = Modifier
                .offset(maxWidth * (38f / 328f), maxHeight * (34f / 472f))
                .size(maxWidth * (242f / 328f), maxHeight * (378f / 472f))
                .clip(RoundedCornerShape(maxWidth * (30f / 328f)))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
            content = content,
        )
        // Draw after the face so the case covers edge pixels and preserves its highlights.
        Canvas(Modifier.fillMaxSize()) {
            // Clip the source artwork to the case silhouette, including its side button.
            val silhouette = Path().apply {
                addRoundRect(RoundRect(Rect(2f, 5f, 320f, 463f), CornerRadius(60f)))
                addRoundRect(RoundRect(Rect(317f, 183f, 326f, 287f), CornerRadius(3f)))
            }
            withTransform({ scale(size.width / 328f, size.height / 472f, Offset.Zero) }) {
                clipPath(silhouette) {
                    drawImage(
                        image = body,
                        srcOffset = IntOffset(378, 158),
                        srcSize = IntSize(328, 472),
                        dstSize = IntSize(328, 472),
                        filterQuality = FilterQuality.High,
                    )
                }
            }
        }
    }
}
