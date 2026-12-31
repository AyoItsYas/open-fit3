package com.openfit3.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Fraction of the tile's accent color used as its base background tint. */
private const val TILE_BACKGROUND_ALPHA = 0.20f

/** Shared rounded shape used by tiles and tile-like controls. */
internal val TileShape = RoundedCornerShape(20.dp)

/**
 * Base rounded tile used across the app.
 *
 * When [accentColor] is supplied the tile gets a 20% opacity tint of that color as its
 * background. When [progress] is also supplied a solid [accentColor] bar fills from the
 * left up to [progress], turning the tile into a loading bar.
 */
@Composable
fun Tile(
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    backgroundColor: Color? = null,
    progress: Float? = null,
    clipToShape: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = TileShape
    val clippedProgress = progress?.coerceIn(0f, 1f)
    val resolvedBackgroundColor = backgroundColor
        ?: accentColor?.copy(alpha = TILE_BACKGROUND_ALPHA)
        ?: MaterialTheme.colorScheme.surfaceContainerHighest

    Box(
        modifier = modifier
            .then(if (clipToShape) Modifier.clip(shape) else Modifier)
            .background(resolvedBackgroundColor)
            .then(
                if (clippedProgress != null && accentColor != null) {
                    Modifier.drawBehind {
                        if (clippedProgress > 0f) {
                            drawRect(
                                color = accentColor,
                                topLeft = Offset.Zero,
                                size = Size(size.width * clippedProgress, size.height),
                            )
                        }
                    }
                } else {
                    Modifier
                },
            )
            .padding(contentPadding),
        content = content,
    )
}

/**
 * Container for chart components. Uses a padded [Tile] by default, or a bare transparent
 * box with no padding when [transparent] is true.
 */
@Composable
internal fun ChartContainer(
    modifier: Modifier = Modifier,
    transparent: Boolean,
    content: @Composable () -> Unit,
) {
    if (transparent) {
        Box(modifier = modifier) {
            content()
        }
    } else {
        Tile(
            modifier = modifier,
            contentPadding = PaddingValues(16.dp),
        ) {
            content()
        }
    }
}

/**
 * Tile displaying a primary value, an optional smaller goal ("2402/6000") and an optional
 * supporting line. Pass an [accentColor] for the 20% opacity background tint and a
 * [progress] for the solid progress fill.
 */
@Composable
fun ProgressMetricTile(
    title: String,
    value: String,
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
    goal: String? = null,
    progress: Float? = null,
    supportingText: String? = null,
    showTitle: Boolean = true,
) {
    Tile(
        modifier = modifier,
        accentColor = accentColor,
        progress = progress,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            if (showTitle) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
                    Text(
                        text = value,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.alignByBaseline(),
                    )
                    if (goal != null) {
                        Text(
                            text = "/$goal",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .alignByBaseline()
                                .padding(start = 2.dp),
                        )
                    }
                }
                if (supportingText != null) {
                    Text(
                        text = supportingText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

