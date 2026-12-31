package com.openfit3.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.openfit3.database.getOpenFitDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream

private const val MAX_BACKUP_BYTES = 64 * 1024 * 1024

@Composable
actual fun rememberBackupTransfer(onResult: (BackupResult) -> Unit): BackupTransfer {
    val currentOnResult by rememberUpdatedState(onResult)
    val context = LocalContext.current
    val registryOwner = LocalActivityResultRegistryOwner.current
    if (registryOwner == null) {
        // Previews and other hosts without an Activity result registry.
        return remember { BackupTransfer(export = {}, import = {}) }
    }
    val scope = rememberCoroutineScope()

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = getOpenFitDatabase().exportBackup(
                        appVersion = appVersion(context),
                        exportedAtMillis = System.currentTimeMillis(),
                    )
                    writeArchive(context, uri, bytes)
                    bytes.size
                }
            }.fold(
                onSuccess = { BackupResult.Exported(it) },
                onFailure = { BackupResult.Failed(it.message ?: "Export failed") },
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
                    val bytes = readArchive(context, uri)
                    getOpenFitDatabase().importBackup(bytes)
                }
            }.fold(
                onSuccess = { BackupResult.Imported(it) },
                onFailure = { BackupResult.Failed(it.message ?: "Import failed") },
            )
            currentOnResult(result)
        }
    }

    return remember(exportLauncher, importLauncher) {
        BackupTransfer(
            export = {
                exportLauncher.launch("openfit3-backup-${System.currentTimeMillis()}.zip")
            },
            import = {
                importLauncher.launch(arrayOf("*/*"))
            },
        )
    }
}

private fun appVersion(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName
}.getOrNull() ?: "unknown"

private fun writeArchive(context: Context, uri: Uri, bytes: ByteArray) {
    val output = context.contentResolver.openOutputStream(uri, "w")
        ?: error("Unable to open backup destination")
    output.use { it.write(bytes) }
}

private fun readArchive(context: Context, uri: Uri): ByteArray {
    val input = context.contentResolver.openInputStream(uri)
        ?: error("Unable to open backup file")
    return input.use { readBounded(it) }
}

private fun readBounded(input: InputStream): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > MAX_BACKUP_BYTES) error("Backup file is too large")
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}
