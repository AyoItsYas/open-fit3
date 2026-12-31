package com.openfit3.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openfit3.health.currentEpochMillis
import com.openfit3.health.currentZoneOffsetMillis
import com.openfit3.ui.format.formatSyncTimestamp
import com.openfit3.ui.format.formatSignalStrengthLabel
import openfit3.shared.generated.resources.Res
import openfit3.shared.generated.resources.face_106
import openfit3.shared.generated.resources.face_108
import openfit3.shared.generated.resources.face_22
import openfit3.shared.generated.resources.face_254
import openfit3.shared.generated.resources.face_28
import openfit3.shared.generated.resources.face_46
import openfit3.shared.generated.resources.face_79
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/**
 * Large overview tile showing an illustrated watch face on the left and the watch's
 * battery, signal, firmware and last sync details on the right.
 */
@Composable
fun WatchOverviewTile(
    batteryPercent: Int?,
    charging: Boolean,
    signalDbm: Int?,
    firmwareVersion: String?,
    lastSyncMillis: Long?,
    connected: Boolean = false,
    currentFaceId: Int? = null,
    currentFaceSampler: Int = 0,
    activeProfileName: String? = null,
    onReconnect: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val nowMillis = currentEpochMillis()
    val zoneOffsetMillis = currentZoneOffsetMillis(nowMillis)

    Tile(
        modifier = modifier,
        backgroundColor = Color.Transparent,
        clipToShape = false,
        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Band Settings",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onReconnect,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Reconnect watch",
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
            Box(
                modifier = Modifier.weight(0.37f),
                contentAlignment = Alignment.CenterStart,
            ) {
                WatchFaceSlot(
                    faceId = currentFaceId,
                    sampler = currentFaceSampler,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(328f / 472f),
                )
            }

            Column(
                modifier = Modifier.weight(0.63f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                WatchDetailRow(
                    label = "Battery",
                    value = batteryPercent?.let { percent ->
                        if (charging) "$percent% • Charging" else "$percent%"
                    } ?: "—",
                    badge = activeProfileName,
                )
                WatchDetailRow(
                    label = "Signal",
                    value = signalDbm?.let { "${formatSignalStrengthLabel(it)} ($it dBm)" } ?: "—",
                    badge = if (connected) "Connected" else "Disconnected",
                    badgeColor = if (connected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                )
                WatchDetailRow(
                    label = "Firmware",
                    value = firmwareVersion ?: "—",
                )
                WatchDetailRow(
                    label = "Last sync",
                    value = formatSyncTimestamp(lastSyncMillis, nowMillis, zoneOffsetMillis),
                )
            }
            }
        }
    }
}

@Composable
private fun WatchFaceSlot(
    faceId: Int?,
    sampler: Int,
    modifier: Modifier = Modifier,
) {
    if (faceId == null) {
        WatchFaceIllustration(modifier = modifier.semantics {
            contentDescription = "Watch face"
        })
        return
    }
    val bundled = bundledFaceResource(faceId)
    WatchFacePreviewFrame(modifier = modifier) {
        if (bundled != null) {
            Image(
                painter = painterResource(bundled),
                contentDescription = "Current watch face",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        } else {
            val preview = rememberWatchFacePreview(faceId, sampler)
            if (preview != null) {
                Image(
                    bitmap = preview,
                    contentDescription = "Current watch face",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
            } else {
                WatchFacePlaceholder(Modifier.fillMaxSize())
            }
        }
    }
}

private fun bundledFaceResource(faceId: Int): DrawableResource? = when (faceId) {
    22 -> Res.drawable.face_22
    28 -> Res.drawable.face_28
    46 -> Res.drawable.face_46
    79 -> Res.drawable.face_79
    106 -> Res.drawable.face_106
    108 -> Res.drawable.face_108
    254 -> Res.drawable.face_254
    else -> null
}

@Composable
private fun WatchFacePlaceholder(modifier: Modifier = Modifier) {
    val dialColor = MaterialTheme.colorScheme.onSurface
    val accentColor = MaterialTheme.colorScheme.primary
    Canvas(modifier = modifier) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = minOf(size.width, size.height) * 0.28f
        drawCircle(
            color = dialColor.copy(alpha = 0.35f),
            radius = radius,
            center = center,
            style = Stroke(width = radius * 0.08f),
        )
        drawLine(
            color = accentColor,
            start = center,
            end = Offset(center.x, center.y - radius * 0.55f),
            strokeWidth = radius * 0.1f,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = accentColor,
            start = center,
            end = Offset(center.x + radius * 0.4f, center.y),
            strokeWidth = radius * 0.08f,
            cap = StrokeCap.Round,
        )
        drawCircle(color = accentColor, radius = radius * 0.1f, center = center)
    }
}

@Composable
private fun WatchDetailRow(
    label: String,
    value: String,
    badge: String? = null,
    badgeColor: Color = MaterialTheme.colorScheme.primary,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (badge != null) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = badgeColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun WatchFaceIllustration(
    modifier: Modifier = Modifier,
) {
    val strapColor = MaterialTheme.colorScheme.onSurfaceVariant
    val caseColor = MaterialTheme.colorScheme.outline
    val screenColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val accentColor = MaterialTheme.colorScheme.primary
    val handColor = MaterialTheme.colorScheme.onPrimary
    val tickColor = MaterialTheme.colorScheme.onSurfaceVariant

    Canvas(
        modifier = modifier.semantics {
            contentDescription = "Watch face"
        },
    ) {
        val width = size.width
        val height = size.height
        val centerX = width / 2f

        // Straps above and below the watch case.
        val strapWidth = width * 0.54f
        val strapCorner = CornerRadius(width * 0.06f, width * 0.06f)
        drawRoundRect(
            color = strapColor,
            topLeft = Offset(centerX - strapWidth / 2f, 0f),
            size = Size(strapWidth, height * 0.22f),
            cornerRadius = strapCorner,
        )
        drawRoundRect(
            color = strapColor,
            topLeft = Offset(centerX - strapWidth / 2f, height * 0.78f),
            size = Size(strapWidth, height * 0.22f),
            cornerRadius = strapCorner,
        )

        // Watch case.
        val caseTop = height * 0.13f
        val caseHeight = height * 0.74f
        val caseCorner = CornerRadius(width * 0.3f, width * 0.3f)
        drawRoundRect(
            color = caseColor,
            topLeft = Offset(0f, caseTop),
            size = Size(width, caseHeight),
            cornerRadius = caseCorner,
        )

        // Display glass.
        val bezel = width * 0.09f
        val screenTop = caseTop + bezel
        val screenHeight = caseHeight - bezel * 2f
        drawRoundRect(
            color = screenColor,
            topLeft = Offset(bezel, screenTop),
            size = Size(width - bezel * 2f, screenHeight),
            cornerRadius = CornerRadius(width * 0.26f, width * 0.26f),
        )

        // Analog dial.
        val dialCenter = Offset(centerX, caseTop + caseHeight / 2f)
        val dialRadius = minOf(width - bezel * 2f, screenHeight) / 2f - width * 0.06f
        drawCircle(
            color = accentColor,
            radius = dialRadius,
            center = dialCenter,
            style = Stroke(width = width * 0.035f),
        )
        // Hour ticks.
        for (tick in 0 until 12) {
            val angle = tick * (360f / 12f) - 90f
            val radians = angle * (kotlin.math.PI / 180.0)
            val tickOuter = dialRadius * 0.86f
            val tickInner = if (tick % 3 == 0) dialRadius * 0.68f else dialRadius * 0.76f
            drawLine(
                color = tickColor,
                start = Offset(
                    dialCenter.x + (kotlin.math.cos(radians) * tickInner).toFloat(),
                    dialCenter.y + (kotlin.math.sin(radians) * tickInner).toFloat(),
                ),
                end = Offset(
                    dialCenter.x + (kotlin.math.cos(radians) * tickOuter).toFloat(),
                    dialCenter.y + (kotlin.math.sin(radians) * tickOuter).toFloat(),
                ),
                strokeWidth = width * 0.025f,
                cap = StrokeCap.Round,
            )
        }
        // Hour and minute hands.
        val hourRadians = (10 * 30f + 9 * 0.5f - 90f) * (kotlin.math.PI / 180.0)
        drawLine(
            color = accentColor,
            start = dialCenter,
            end = Offset(
                dialCenter.x + (kotlin.math.cos(hourRadians) * dialRadius * 0.45f).toFloat(),
                dialCenter.y + (kotlin.math.sin(hourRadians) * dialRadius * 0.45f).toFloat(),
            ),
            strokeWidth = width * 0.055f,
            cap = StrokeCap.Round,
        )
        val minuteRadians = (9 * 6f - 90f) * (kotlin.math.PI / 180.0)
        drawLine(
            color = accentColor,
            start = dialCenter,
            end = Offset(
                dialCenter.x + (kotlin.math.cos(minuteRadians) * dialRadius * 0.68f).toFloat(),
                dialCenter.y + (kotlin.math.sin(minuteRadians) * dialRadius * 0.68f).toFloat(),
            ),
            strokeWidth = width * 0.04f,
            cap = StrokeCap.Round,
        )
        drawCircle(
            color = handColor,
            radius = width * 0.05f,
            center = dialCenter,
        )
        drawCircle(
            color = accentColor,
            radius = width * 0.025f,
            center = dialCenter,
        )
    }
}
