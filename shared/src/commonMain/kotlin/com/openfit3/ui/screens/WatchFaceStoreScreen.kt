package com.openfit3.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.openfit3.band.watchface.StoredWatchFace
import com.openfit3.band.watchface.WatchFaceCatalogFace
import com.openfit3.band.watchface.WatchFaceCatalogStyle
import com.openfit3.band.watchface.getWatchFacePhoneStore
import com.openfit3.band.watchface.watchFaceStoreController
import com.openfit3.ui.WatchFaceArchiveResult
import com.openfit3.ui.components.rememberWatchFacePreview
import com.openfit3.ui.rememberWatchFaceArchiveTransfer
import com.openfit3.ui.theme.OpenFitTheme
import com.openfit3.ui.theme.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchFaceStoreScreen(
    showBackButton: Boolean,
    onBack: () -> Unit,
    watchFaceAction: String? = null,
    watchConnected: Boolean = false,
    onInstallStoredWatchFace: (faceId: Int, sampler: Int, binaryPath: String) -> Unit =
        { _, _, _ -> },
) {
    val store = remember { runCatching { getWatchFacePhoneStore() }.getOrNull() }
    val uiState by watchFaceStoreController.state.collectAsState()
    val snapshot = uiState.snapshot
    var stylePickerFace by remember { mutableStateOf<WatchFaceCatalogFace?>(null) }
    var showPhoneLibrary by remember { mutableStateOf(false) }
    var facePendingPhoneDelete by remember { mutableStateOf<StoredWatchFace?>(null) }

    val archiveTransfer = rememberWatchFaceArchiveTransfer { result ->
        when (result) {
            is WatchFaceArchiveResult.Exported ->
                watchFaceStoreController.onArchiveExported(result.info)
            is WatchFaceArchiveResult.Imported ->
                watchFaceStoreController.onArchiveImported(store, result.info)
            is WatchFaceArchiveResult.Failed ->
                watchFaceStoreController.onArchiveFailed(result.message)
        }
    }

    LaunchedEffect(store) {
        watchFaceStoreController.ensureLoaded(store)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                expandedHeight = 56.dp,
                title = { Text("Watch Face Store") },
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                StoreControlsCard(
                    catalogCount = snapshot.catalog.size,
                    storedCount = snapshot.library.size,
                    busy = uiState.busy,
                    busyDisabled = uiState.busy != null || uiState.downloadingFaceId != null,
                    downloadProgress = uiState.downloadProgress,
                    showPhoneLibrary = showPhoneLibrary,
                    watchFaceAction = watchFaceAction,
                    message = uiState.message,
                    messageIsError = uiState.messageIsError,
                    onShowCatalogue = { showPhoneLibrary = false },
                    onShowPhoneLibrary = { showPhoneLibrary = true },
                    onRefresh = { watchFaceStoreController.refresh(store) },
                    onDownloadAll = { watchFaceStoreController.downloadAllFaces(store) },
                    onCancelDownloadAll = { watchFaceStoreController.cancelDownloadAll() },
                    onExport = archiveTransfer.export,
                    onImport = archiveTransfer.import,
                )
            }
            if (!showPhoneLibrary) {
                if (snapshot.catalog.isEmpty()) {
                    item {
                        Text(
                            text = if (uiState.busy != null) {
                                "Loading watch face catalogue…"
                            } else {
                                "No catalogue loaded. Check your connection and tap Refresh."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                        )
                    }
                } else {
                    items(snapshot.catalog, key = { it.faceId }) { face ->
                        val stored = snapshot.library.firstOrNull { it.faceId == face.faceId }
                        CatalogFaceRow(
                            face = face,
                            updateAvailable = stored != null && face.versionCode > stored.versionCode,
                            enabled = uiState.busy == null && uiState.downloadingFaceId == null,
                            downloading = uiState.downloadingFaceId == face.faceId,
                            addEnabled = watchConnected && watchFaceAction == null && face.downloaded,
                            onDownload = { watchFaceStoreController.downloadFace(store, face) },
                            onAdd = { stylePickerFace = face },
                        )
                    }
                }
            } else if (snapshot.library.isEmpty()) {
                item {
                    Text(
                        text = "No watch faces saved on the phone yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                    )
                }
            } else {
                itemsIndexed(snapshot.library, key = { _, face -> face.faceId }) { index, face ->
                    StoredFaceRow(
                        face = face,
                        index = index,
                        count = snapshot.library.size,
                        enabled = uiState.busy == null && uiState.downloadingFaceId == null,
                        addEnabled = watchConnected && watchFaceAction == null,
                        onAdd = {
                            stylePickerFace = snapshot.catalog.firstOrNull { it.faceId == face.faceId }
                                ?: face.toCatalogFace()
                        },
                        onMoveUp = {
                            val ids = snapshot.library.map { it.faceId }.toMutableList()
                            val moved = ids.removeAt(index)
                            ids.add(index - 1, moved)
                            watchFaceStoreController.reorderStoredFaces(store, ids)
                        },
                        onMoveDown = {
                            val ids = snapshot.library.map { it.faceId }.toMutableList()
                            val moved = ids.removeAt(index)
                            ids.add(index + 1, moved)
                            watchFaceStoreController.reorderStoredFaces(store, ids)
                        },
                        onDelete = { facePendingPhoneDelete = face },
                    )
                }
            }
        }
    }

    stylePickerFace?.let { face ->
        StylePickerDialog(
            face = face,
            onDismiss = { stylePickerFace = null },
            onConfirm = { style ->
                val path = store?.binaryPath(face.faceId)
                if (path == null) {
                    watchFaceStoreController.showMessage(
                        "Stored watch face binary not found",
                        isError = true,
                    )
                } else {
                    onInstallStoredWatchFace(face.faceId, style.id, path)
                }
                stylePickerFace = null
            },
        )
    }

    facePendingPhoneDelete?.let { face ->
        AlertDialog(
            onDismissRequest = { facePendingPhoneDelete = null },
            title = { Text("Remove from phone?") },
            text = {
                Text(
                    "Remove ${face.name} from phone storage? " +
                        "This does not delete it from the watch.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        facePendingPhoneDelete = null
                        watchFaceStoreController.deleteStoredFace(store, face.faceId)
                    },
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { facePendingPhoneDelete = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

private fun StoredWatchFace.toCatalogFace(): WatchFaceCatalogFace {
    val styles = styleIds
        .ifEmpty { previewFileNames.keys.toList() }
        .ifEmpty { listOf(0) }
        .map { WatchFaceCatalogStyle(it, "") }
    return WatchFaceCatalogFace(
        faceId = faceId,
        name = name,
        styles = styles,
        appId = appId,
        versionCode = versionCode,
        downloaded = true,
    )
}

@Composable
private fun StoreControlsCard(
    catalogCount: Int,
    storedCount: Int,
    busy: String?,
    busyDisabled: Boolean,
    downloadProgress: Triple<Int, Int, Int>?,
    showPhoneLibrary: Boolean,
    watchFaceAction: String?,
    message: String?,
    messageIsError: Boolean,
    onShowCatalogue: () -> Unit,
    onShowPhoneLibrary: () -> Unit,
    onRefresh: () -> Unit,
    onDownloadAll: () -> Unit,
    onCancelDownloadAll: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "$catalogCount catalogue faces • $storedCount saved on phone",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!showPhoneLibrary) {
                    Button(onClick = onShowCatalogue, modifier = Modifier.weight(1f)) {
                        Text("Catalogue")
                    }
                    OutlinedButton(onClick = onShowPhoneLibrary, modifier = Modifier.weight(1f)) {
                        Text("On phone ($storedCount)")
                    }
                } else {
                    OutlinedButton(onClick = onShowCatalogue, modifier = Modifier.weight(1f)) {
                        Text("Catalogue")
                    }
                    Button(onClick = onShowPhoneLibrary, modifier = Modifier.weight(1f)) {
                        Text("On phone ($storedCount)")
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onRefresh,
                    enabled = !busyDisabled,
                    modifier = Modifier.weight(1f),
                ) { Text("Refresh") }
                OutlinedButton(
                    onClick = onDownloadAll,
                    enabled = !busyDisabled && catalogCount > 0,
                    modifier = Modifier.weight(1f),
                ) { Text("Download all") }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onExport,
                    enabled = !busyDisabled,
                    modifier = Modifier.weight(1f),
                ) { Text("Export ZIP") }
                OutlinedButton(
                    onClick = onImport,
                    enabled = !busyDisabled,
                    modifier = Modifier.weight(1f),
                ) { Text("Import ZIP") }
            }
            if (busy != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = busy,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (watchFaceAction != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = "$watchFaceAction…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            downloadProgress?.let { (completed, total, faceId) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Progress: $completed / $total" +
                            if (faceId > 0) " (face $faceId)" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (busy?.startsWith("Downloading all") == true) {
                        OutlinedButton(onClick = onCancelDownloadAll) {
                            Text("Cancel")
                        }
                    }
                }
            }
            message?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (messageIsError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
        }
    }
}

@Composable
private fun CatalogFaceRow(
    face: WatchFaceCatalogFace,
    updateAvailable: Boolean,
    enabled: Boolean,
    downloading: Boolean,
    addEnabled: Boolean,
    onDownload: () -> Unit,
    onAdd: () -> Unit,
) {
    val previewStyleId = face.styles.firstOrNull()?.id ?: 0
    val preview = rememberWatchFacePreview(face.faceId, previewStyleId)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(64.dp)
                    .aspectRatio(256f / 402f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (preview != null) {
                    Image(
                        bitmap = preview,
                        contentDescription = face.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        text = face.name.take(1),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = face.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "ID ${face.faceId} • ${face.styles.size} style" +
                        if (face.styles.size == 1) "" else "s",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (face.downloaded) {
                    Text(
                        text = if (updateAvailable) "Update available" else "Saved on phone",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            when {
                downloading -> CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                )
                face.downloaded && updateAvailable -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Button(
                        onClick = onDownload,
                        enabled = enabled,
                        contentPadding = PaddingValues(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Update ${face.name}",
                        )
                    }
                    IconButton(onClick = onAdd, enabled = addEnabled) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add ${face.name} to band",
                        )
                    }
                }
                face.downloaded -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    OutlinedButton(
                        onClick = {},
                        enabled = false,
                        contentPadding = PaddingValues(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.DownloadDone,
                            contentDescription = "Saved ${face.name}",
                        )
                    }
                    IconButton(onClick = onAdd, enabled = addEnabled) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "Add ${face.name} to band",
                        )
                    }
                }
                else -> Button(
                    onClick = onDownload,
                    enabled = enabled,
                    contentPadding = PaddingValues(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = "Download ${face.name}",
                    )
                }
            }
        }
    }
}

@Composable
private fun StylePickerDialog(
    face: WatchFaceCatalogFace,
    onDismiss: () -> Unit,
    onConfirm: (WatchFaceCatalogStyle) -> Unit,
) {
    val styles = remember(face.faceId, face.styles) {
        face.styles.ifEmpty { listOf(WatchFaceCatalogStyle(0, "")) }
    }
    var selectedStyleId by remember(face.faceId) {
        mutableStateOf(styles.firstOrNull()?.id ?: 0)
    }
    val selectedStyle = styles.firstOrNull { it.id == selectedStyleId } ?: styles.first()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose a style") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = face.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(styles, key = { it.id }) { style ->
                        val preview = rememberWatchFacePreview(face.faceId, style.id)
                        val selected = style.id == selectedStyleId
                        Column(
                            modifier = Modifier
                                .width(88.dp)
                                .clickable { selectedStyleId = style.id },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(256f / 402f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .then(
                                        if (selected) {
                                            Modifier.border(
                                                width = 2.dp,
                                                color = MaterialTheme.colorScheme.primary,
                                                shape = RoundedCornerShape(12.dp),
                                            )
                                        } else {
                                            Modifier
                                        },
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (preview != null) {
                                    Image(
                                        bitmap = preview,
                                        contentDescription = "Style ${style.id + 1}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Text(
                                        text = "${style.id + 1}",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                text = "Style ${style.id + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selectedStyle) }) {
                Text("Add style ${selectedStyle.id + 1}")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun StoredFaceRow(
    face: StoredWatchFace,
    index: Int,
    count: Int,
    enabled: Boolean,
    addEnabled: Boolean,
    onAdd: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    val previewStyleId = face.styleIds.firstOrNull()
        ?: face.previewFileNames.keys.firstOrNull()
        ?: 0
    val preview = rememberWatchFacePreview(face.faceId, previewStyleId)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(64.dp)
                        .aspectRatio(256f / 402f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    if (preview != null) {
                        Image(
                            bitmap = preview,
                            contentDescription = face.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = face.name.take(1),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = face.name,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val styleCount = face.styleIds.size
                    Text(
                        text = "ID ${face.faceId} • $styleCount style" +
                            if (styleCount == 1) "" else "s",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Stored on phone",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onAdd, enabled = enabled && addEnabled) {
                    Icon(Icons.Default.Add, contentDescription = "Add ${face.name} to band")
                }
                IconButton(onClick = onMoveUp, enabled = enabled && index > 0) {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move ${face.name} up")
                }
                IconButton(onClick = onMoveDown, enabled = enabled && index < count - 1) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move ${face.name} down")
                }
                IconButton(onClick = onDelete, enabled = enabled) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete ${face.name} from phone",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }
}

@Preview
@Composable
private fun WatchFaceStoreScreenPreview() {
    OpenFitTheme(themeMode = ThemeMode.Light, amoledDark = false) {
        WatchFaceStoreScreen(showBackButton = true, onBack = {})
    }
}
