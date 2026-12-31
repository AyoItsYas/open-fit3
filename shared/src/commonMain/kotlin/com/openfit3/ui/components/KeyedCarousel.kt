package com.openfit3.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Generic horizontally scrollable keyed carousel.
 *
 * Items are identified by [key]. Long-press an item and drag horizontally to reorder;
 * [onReorder] receives the full updated list while the carousel keeps the drag visual
 * anchored to the dragged item. Dragging near the left/right edge auto-scrolls the row.
 * [itemContent] renders each item so callers can pass any card/preview UI.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun <T> KeyedCarousel(
    items: List<T>,
    key: (T) -> Any,
    onReorder: (List<T>) -> Unit,
    modifier: Modifier = Modifier,
    itemWidth: Dp = 132.dp,
    spacing: Dp = 12.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp),
    disabled: Boolean = false,
    enableReorder: Boolean = true,
    onItemClick: ((T) -> Unit)? = null,
    itemContent: @Composable (T) -> Unit,
) {
    val currentItems by rememberUpdatedState(items)
    val currentOnReorder by rememberUpdatedState(onReorder)
    val currentOnItemClick by rememberUpdatedState(onItemClick)
    var draggingKey by remember { mutableStateOf<Any?>(null) }
    var dragOffset by remember { mutableStateOf(0f) }
    var viewportWidthPx by remember { mutableStateOf(0f) }
    val autoScrollJob = remember { mutableStateOf<Job?>(null) }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val itemWidthPx = with(density) { itemWidth.toPx() }
    val spacingPx = with(density) { spacing.toPx() }
    val stepPx = itemWidthPx + spacingPx
    val startPaddingPx = with(density) {
        contentPadding.calculateStartPadding(LayoutDirection.Ltr).toPx()
    }
    val edgeThresholdPx = with(density) { 72.dp.toPx() }
    val autoScrollStepPx = with(density) { 12.dp.toPx() }

    fun commitDragReorder(draggedKey: Any) {
        val snapshot = currentItems
        val from = snapshot.indexOfFirst { key(it) == draggedKey }
        if (from < 0) return
        val target = (from + (dragOffset / stepPx).roundToInt())
            .coerceIn(0, snapshot.lastIndex)
        if (target != from) {
            val reordered = snapshot.toMutableList().also {
                val moved = it.removeAt(from)
                it.add(target, moved)
            }
            currentOnReorder(reordered)
            dragOffset -= (target - from) * stepPx
        }
    }

    fun startAutoScroll(draggedKey: Any) {
        autoScrollJob.value?.cancel()
        autoScrollJob.value = scope.launch {
            while (isActive && draggingKey == draggedKey) {
                delay(16)
                if (viewportWidthPx <= 0f) continue
                val snapshot = currentItems
                val from = snapshot.indexOfFirst { key(it) == draggedKey }
                if (from < 0) continue
                val visualLeft = startPaddingPx + from * stepPx + dragOffset - scrollState.value
                val visualRight = visualLeft + itemWidthPx
                val rightEdge = viewportWidthPx - edgeThresholdPx
                val delta = when {
                    visualLeft < edgeThresholdPx -> {
                        val strength = ((edgeThresholdPx - visualLeft) / edgeThresholdPx)
                            .coerceIn(0.35f, 1f)
                        -autoScrollStepPx * strength
                    }
                    visualRight > rightEdge -> {
                        val strength = ((visualRight - rightEdge) / edgeThresholdPx)
                            .coerceIn(0.35f, 1f)
                        autoScrollStepPx * strength
                    }
                    else -> 0f
                }
                if (delta != 0f) {
                    val consumed = scrollState.dispatchRawDelta(delta)
                    if (consumed != 0f) {
                        // Compensate for the row scrolling underneath the dragged item so it
                        // stays under the finger and advances to further reorder positions.
                        dragOffset += consumed
                        commitDragReorder(draggedKey)
                    }
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { viewportWidthPx = it.width.toFloat() },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState)
                .padding(contentPadding),
            horizontalArrangement = Arrangement.spacedBy(spacing),
        ) {
            items.forEach { item ->
                val itemKey = key(item)
                val isDragging = draggingKey == itemKey
                key(itemKey) {
                    val dragScale = if (isDragging) 0.94f else 1f
                    val interactionModifier = Modifier
                        .width(itemWidth)
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer {
                            translationX = if (isDragging) dragOffset else 0f
                            scaleX = dragScale
                            scaleY = dragScale
                            alpha = if (disabled) 0.2f else 1f
                        }
                        .then(
                            if (!disabled && currentOnItemClick != null) {
                                Modifier.clickable { currentOnItemClick?.invoke(item) }
                            } else {
                                Modifier
                            },
                        )
                        .then(
                            if (enableReorder && !disabled) {
                                Modifier.pointerInput(itemKey) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            draggingKey = itemKey
                                            dragOffset = 0f
                                            startAutoScroll(itemKey)
                                        },
                                        onDragEnd = {
                                            autoScrollJob.value?.cancel()
                                            autoScrollJob.value = null
                                            draggingKey = null
                                            dragOffset = 0f
                                        },
                                        onDragCancel = {
                                            autoScrollJob.value?.cancel()
                                            autoScrollJob.value = null
                                            draggingKey = null
                                            dragOffset = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            if (draggingKey != itemKey) return@detectDragGesturesAfterLongPress
                                            dragOffset += dragAmount.x
                                            commitDragReorder(itemKey)
                                        },
                                    )
                                }
                            } else {
                                Modifier
                            },
                        )
                    Box(modifier = interactionModifier) {
                        itemContent(item)
                    }
                }
            }
        }
    }
}
