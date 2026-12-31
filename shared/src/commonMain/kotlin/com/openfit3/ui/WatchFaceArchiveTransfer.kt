package com.openfit3.ui

import androidx.compose.runtime.Composable
import com.openfit3.band.watchface.WatchFaceArchiveInfo

class WatchFaceArchiveTransfer(
    val export: () -> Unit,
    val import: () -> Unit,
)

sealed interface WatchFaceArchiveResult {
    data class Exported(val info: WatchFaceArchiveInfo) : WatchFaceArchiveResult
    data class Imported(val info: WatchFaceArchiveInfo) : WatchFaceArchiveResult
    data class Failed(val message: String) : WatchFaceArchiveResult
}

@Composable
expect fun rememberWatchFaceArchiveTransfer(
    onResult: (WatchFaceArchiveResult) -> Unit,
): WatchFaceArchiveTransfer
