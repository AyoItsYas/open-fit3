package com.openfit3.ui

import androidx.compose.runtime.Composable
import com.openfit3.database.ImportSummary

class BackupTransfer(
    val export: () -> Unit,
    val import: () -> Unit,
)

sealed interface BackupResult {
    data class Exported(val bytes: Int) : BackupResult
    data class Imported(val summary: ImportSummary) : BackupResult
    data class Failed(val message: String) : BackupResult
}

@Composable
expect fun rememberBackupTransfer(onResult: (BackupResult) -> Unit): BackupTransfer
