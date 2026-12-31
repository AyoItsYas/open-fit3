package com.openfit3.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.openfit3.band.BandQuickTile
import com.openfit3.band.BandSettingsStore
import com.openfit3.band.isEnabled
import com.openfit3.bluetooth.Fit3ControllerState
import com.openfit3.notifications.NotificationSyncSettings
import com.openfit3.protocol.codec.BatteryCodec
import com.openfit3.protocol.codec.SettingsCodec
import com.openfit3.ui.icon
import com.openfit3.ui.components.Tile
import com.openfit3.ui.components.WatchOverviewTile
import com.openfit3.ui.theme.OpenFitTheme
import com.openfit3.ui.theme.ThemeMode
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenSettings: () -> Unit,
    onOpenDebug: () -> Unit,
    onOpenBandSettings: () -> Unit,
    quickTiles: List<BandQuickTile> = BandQuickTile.DEFAULT_QUICK_TILES,
    notificationSettings: NotificationSyncSettings = NotificationSyncSettings(),
    onQuickTilesChange: (List<BandQuickTile>) -> Unit = {},
    onToggleQuickTile: (BandQuickTile) -> Unit = {},
    onReconnect: () -> Unit = {},
    state: Fit3ControllerState = Fit3ControllerState(),
    activeProfileName: String? = null,
) {
    var showQuickSettingsDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                expandedHeight = 56.dp,
                title = {
                    Text(
                        text = "OpenFit3",
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                onClick = onOpenSettings,
                                onLongClick = onOpenDebug,
                                role = Role.Button,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Settings",
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            WatchOverviewTile(
                batteryPercent = state.battery?.percent,
                charging = state.battery?.charging == true,
                signalDbm = state.rssi,
                firmwareVersion = state.softwareVersion,
                lastSyncMillis = state.lastSyncMillis,
                connected = state.connected && state.sapReady,
                currentFaceId = state.currentWatchFaceId,
                currentFaceSampler = state.currentWatchFaceSampler,
                activeProfileName = activeProfileName,
                onReconnect = onReconnect,
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        onClick = onOpenBandSettings,
                        role = Role.Button,
                    ),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Quick Settings",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { showQuickSettingsDialog = true },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Edit quick settings",
                    )
                }
            }

            quickTiles.chunked(2).forEach { rowTiles ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    rowTiles.forEach { tile ->
                        QuickSettingTile(
                            tile = tile,
                            state = state,
                            notificationSettings = notificationSettings,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                if (state.connected && state.sapReady) {
                                    onToggleQuickTile(tile)
                                }
                            },
                            onRemove = {
                                onQuickTilesChange(BandSettingsStore.removeQuickTile(quickTiles, tile))
                            },
                        )
                    }
                    if (rowTiles.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            if (quickTiles.isEmpty()) {
                Text(
                    text = "No quick settings yet. Tap + to add one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (showQuickSettingsDialog) {
        QuickSettingsDialog(
            tiles = quickTiles,
            onTilesChange = onQuickTilesChange,
            onDismiss = { showQuickSettingsDialog = false },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickSettingTile(
    tile: BandQuickTile,
    state: Fit3ControllerState,
    notificationSettings: NotificationSyncSettings,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val checked = tile.isEnabled(state.settings, notificationSettings)
    val watchReady = state.connected && state.sapReady
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val backgroundColor = when {
        !watchReady -> Color(0xFFFFCDD2)
        checked -> if (darkTheme) Color.Black else Color.White
        else -> if (darkTheme) Color(0xFF424242) else Color(0xFFBDBDBD)
    }
    val contentColor = when {
        !watchReady -> Color(0xFF5D1A1A)
        checked -> if (darkTheme) Color.White else Color.Black
        else -> if (darkTheme) Color.White else Color.Black
    }

    Tile(
        modifier = modifier
            .height(100.dp)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onRemove,
                role = Role.Button,
            ),
        backgroundColor = backgroundColor,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = tile.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = contentColor,
                    maxLines = 2,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = tile.icon,
                    contentDescription = tile.label,
                    tint = contentColor,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = when {
                    !watchReady -> "NA"
                    checked -> "On"
                    else -> "Off"
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = contentColor,
            )
        }
    }
}

@Composable
private fun QuickSettingsDialog(
    tiles: List<BandQuickTile>,
    onTilesChange: (List<BandQuickTile>) -> Unit,
    onDismiss: () -> Unit,
) {
    val available = remember(tiles) { BandQuickTile.all().filterNot { it in tiles } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick Settings") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "Drag the handle on the left to reorder tiles.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                if (tiles.isEmpty()) {
                    Text(
                        text = "No quick settings yet. Add one below.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    ReorderableTileList(
                        tiles = tiles,
                        onTilesChange = onTilesChange,
                    )
                }

                if (available.isNotEmpty()) {
                    Text(
                        text = "Add tiles",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                    )
                    available.forEach { tile ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        onTilesChange(BandSettingsStore.addQuickTile(tiles, tile))
                                    },
                                    role = Role.Button,
                                )
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = tile.icon,
                                contentDescription = tile.label,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tile.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = tile.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "Add ${tile.label}",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
    )
}

@Composable
private fun ReorderableTileList(
    tiles: List<BandQuickTile>,
    onTilesChange: (List<BandQuickTile>) -> Unit,
) {
    var draggingTile by remember { mutableStateOf<BandQuickTile?>(null) }
    var dragOffset by remember { mutableStateOf(0f) }
    val currentTiles by rememberUpdatedState(tiles)
    val currentOnTilesChange by rememberUpdatedState(onTilesChange)
    val rowHeight = 64.dp
    val rowHeightPx = with(LocalDensity.current) { rowHeight.toPx() }

    Column {
        tiles.forEach { tile ->
            val isDragging = draggingTile == tile
            key(tile) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                        .zIndex(if (isDragging) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (isDragging) dragOffset else 0f
                        }
                        .background(
                            if (isDragging) MaterialTheme.colorScheme.surfaceVariant
                            else Color.Transparent,
                            RoundedCornerShape(8.dp),
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .pointerInput(tile) {
                                detectDragGestures(
                                    onDragStart = {
                                        draggingTile = tile
                                        dragOffset = 0f
                                    },
                                    onDragEnd = {
                                        draggingTile = null
                                        dragOffset = 0f
                                    },
                                    onDragCancel = {
                                        draggingTile = null
                                        dragOffset = 0f
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        if (draggingTile != tile) return@detectDragGestures
                                        dragOffset += dragAmount.y
                                        val snapshot = currentTiles
                                        val from = snapshot.indexOf(tile)
                                        if (from < 0) return@detectDragGestures
                                        val target = (from + (dragOffset / rowHeightPx).roundToInt())
                                            .coerceIn(0, snapshot.lastIndex)
                                        if (target != from) {
                                            currentOnTilesChange(
                                                BandSettingsStore.moveQuickTile(snapshot, from, target),
                                            )
                                            dragOffset -= (target - from) * rowHeightPx
                                        }
                                    },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.DragHandle,
                            contentDescription = "Drag to reorder ${tile.label}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Icon(
                        imageVector = tile.icon,
                        contentDescription = tile.label,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tile.label,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                        )
                        Text(
                            text = tile.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    IconButton(onClick = {
                        currentOnTilesChange(BandSettingsStore.removeQuickTile(currentTiles, tile))
                    }) {
                        Icon(
                            imageVector = Icons.Default.RemoveCircleOutline,
                            contentDescription = "Remove ${tile.label}",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Preview
@Composable
private fun HomeScreenPreview() {
    OpenFitTheme(themeMode = ThemeMode.Light, amoledDark = false) {
        HomeScreen(
            onOpenSettings = {},
            onOpenDebug = {},
            onOpenBandSettings = {},
            state = Fit3ControllerState(
                connected = true,
                sapReady = true,
                softwareVersion = "R390XXU1AZA3",
                battery = BatteryCodec.Reading(78, false),
                lastSyncMillis = 1_735_000_000_000L,
                rssi = -62,
                currentWatchFaceId = 22,
                currentWatchFaceSampler = 0,
                settings = SettingsCodec.State(
                    autoBrightness = true,
                    alwaysOnDisplay = false,
                    raiseToWake = true,
                    sleepMode = true,
                ),
            ),
        )
    }
}
