package com.openfit3.ui

import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.openfit3.band.watchface.exportWatchFaceCatalog
import com.openfit3.band.watchface.importWatchFaceCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
actual fun rememberWatchFaceArchiveTransfer(
    onResult: (WatchFaceArchiveResult) -> Unit,
): WatchFaceArchiveTransfer {
    val currentOnResult by rememberUpdatedState(onResult)
    val context = LocalContext.current
    val registryOwner = LocalActivityResultRegistryOwner.current
    if (registryOwner == null) {
        return remember { WatchFaceArchiveTransfer(export = {}, import = {}) }
    }
    val scope = rememberCoroutineScope()

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri, "w")
                        ?: error("Unable to open export destination")
                    output.use { stream -> exportWatchFaceCatalog(context, stream) }
                }
            }.fold(
                onSuccess = { WatchFaceArchiveResult.Exported(it) },
                onFailure = { WatchFaceArchiveResult.Failed(it.message ?: "Export failed") },
            )
            currentOnResult(result)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val input = context.contentResolver.openInputStream(uri)
                        ?: error("Unable to open archive")
                    input.use { stream -> importWatchFaceCatalog(context, stream) }
                }
            }.fold(
                onSuccess = { WatchFaceArchiveResult.Imported(it) },
                onFailure = { WatchFaceArchiveResult.Failed(it.message ?: "Import failed") },
            )
            currentOnResult(result)
        }
    }

    return remember(exportLauncher, importLauncher) {
        WatchFaceArchiveTransfer(
            export = {
                exportLauncher.launch("openfit3-watchfaces-${System.currentTimeMillis()}.zip")
            },
            import = {
                importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
            },
        )
    }
}
