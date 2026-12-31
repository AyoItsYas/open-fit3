package com.openfit3.band.watchface

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WatchFaceStoreUiState(
    val snapshot: WatchFacePhoneSnapshot = WatchFacePhoneSnapshot(),
    val busy: String? = null,
    val downloadingFaceId: Int? = null,
    val downloadProgress: Triple<Int, Int, Int>? = null,
    val message: String? = null,
    val messageIsError: Boolean = false,
    val initialized: Boolean = false,
)

/**
 * Process-wide store screen state holder so catalogue refresh and downloads keep running
 * when the user navigates back to Band Settings and returns to the store.
 */
class WatchFaceStoreController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow(WatchFaceStoreUiState())
    val state: StateFlow<WatchFaceStoreUiState> = _state.asStateFlow()
    private var downloadAllJob: Job? = null

    fun ensureLoaded(store: WatchFacePhoneStore?) {
        if (_state.value.initialized) return
        if (store == null) {
            _state.update {
                it.copy(
                    initialized = true,
                    message = "Watch face storage unavailable",
                    messageIsError = true,
                )
            }
            return
        }
        _state.update { it.copy(initialized = true, busy = "Refreshing catalogue…") }
        scope.launch {
            val loaded = runCatching { store.load() }.getOrNull()
            if (loaded != null) _state.update { it.copy(snapshot = loaded) }
            refreshInternal(store)
        }
    }

    fun refresh(store: WatchFacePhoneStore?) {
        if (store == null) return
        val current = _state.value
        if (current.busy != null || current.downloadingFaceId != null) return
        _state.update { it.copy(busy = "Refreshing catalogue…") }
        scope.launch { refreshInternal(store) }
    }

    private suspend fun refreshInternal(store: WatchFacePhoneStore) {
        val refreshed = runCatching { store.refreshCatalog() }
            .getOrElse {
                _state.update { state ->
                    state.copy(
                        busy = null,
                        message = it.message ?: "Catalogue unavailable",
                        messageIsError = true,
                    )
                }
                return
            }
        _state.update { state ->
            if (refreshed.error != null) {
                state.copy(
                    snapshot = refreshed,
                    busy = null,
                    message = refreshed.error,
                    messageIsError = true,
                )
            } else {
                state.copy(
                    snapshot = refreshed,
                    busy = null,
                    message = "Catalogue refreshed (${refreshed.catalog.size} faces)",
                    messageIsError = false,
                )
            }
        }
    }

    fun downloadFace(store: WatchFacePhoneStore?, face: WatchFaceCatalogFace) {
        if (store == null) return
        val current = _state.value
        if (current.busy != null || current.downloadingFaceId != null) return
        _state.update {
            it.copy(
                downloadingFaceId = face.faceId,
                message = "Downloading ${face.name}…",
                messageIsError = false,
            )
        }
        scope.launch {
            try {
                store.downloadFace(face.faceId)
                val snapshot = store.load()
                _state.update {
                    it.copy(
                        snapshot = snapshot,
                        downloadingFaceId = null,
                        message = "${face.name} saved to the phone",
                        messageIsError = false,
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        downloadingFaceId = null,
                        message = error.message ?: "Watch face download failed",
                        messageIsError = true,
                    )
                }
            }
        }
    }

    fun downloadAllFaces(store: WatchFacePhoneStore?) {
        if (store == null) return
        val current = _state.value
        if (current.busy != null || current.downloadingFaceId != null) return
        downloadAllJob = scope.launch {
            _state.update {
                it.copy(
                    busy = "Downloading all watch faces…",
                    downloadProgress = Triple(0, it.snapshot.catalog.size, 0),
                    message = null,
                )
            }
            try {
                val result = store.downloadAllFaces { completed, total, faceId ->
                    _state.update {
                        it.copy(downloadProgress = Triple(completed, total, faceId))
                    }
                }
                _state.update {
                    it.copy(
                        snapshot = result,
                        busy = null,
                        downloadProgress = null,
                        message = result.error ?: "All available watch faces saved (${result.library.size} stored)",
                        messageIsError = result.error != null,
                    )
                }
            } catch (cancel: CancellationException) {
                _state.update {
                    it.copy(
                        busy = null,
                        downloadProgress = null,
                        message = "Download all cancelled; press Download all to resume",
                        messageIsError = false,
                    )
                }
                throw cancel
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        busy = null,
                        downloadProgress = null,
                        message = error.message ?: "Download all failed",
                        messageIsError = true,
                    )
                }
            } finally {
                downloadAllJob = null
            }
        }
    }

    fun cancelDownloadAll() {
        val job = downloadAllJob ?: return
        _state.update {
            if (it.busy?.startsWith("Downloading all") == true) {
                it.copy(busy = "Cancelling download…")
            } else {
                it
            }
        }
        job.cancel()
    }

    fun deleteStoredFace(store: WatchFacePhoneStore?, faceId: Int) {
        if (store == null) return
        val current = _state.value
        if (current.busy != null || current.downloadingFaceId != null) return
        scope.launch {
            _state.update { it.copy(busy = "Deleting face from phone…") }
            try {
                store.deleteFace(faceId)
                val snapshot = store.load()
                _state.update {
                    it.copy(
                        snapshot = snapshot,
                        busy = null,
                        message = "Removed face $faceId from phone storage",
                        messageIsError = false,
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        busy = null,
                        message = error.message ?: "Failed to delete stored face",
                        messageIsError = true,
                    )
                }
            }
        }
    }

    fun reorderStoredFaces(store: WatchFacePhoneStore?, orderedFaceIds: List<Int>) {
        if (store == null) return
        val current = _state.value
        if (current.busy != null || current.downloadingFaceId != null) return
        scope.launch {
            _state.update { it.copy(busy = "Saving phone watch face order…") }
            try {
                store.reorderFaces(orderedFaceIds)
                val snapshot = store.load()
                _state.update {
                    it.copy(
                        snapshot = snapshot,
                        busy = null,
                        message = "Phone watch face order saved",
                        messageIsError = false,
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        busy = null,
                        message = error.message ?: "Failed to save phone order",
                        messageIsError = true,
                    )
                }
            }
        }
    }

    fun onArchiveExported(info: WatchFaceArchiveInfo) {
        _state.update {
            it.copy(
                message = "Exported ${info.catalogCount} catalogue faces and " +
                    "${info.libraryCount} stored faces to ZIP",
                messageIsError = false,
            )
        }
    }

    fun onArchiveImported(store: WatchFacePhoneStore?, info: WatchFaceArchiveInfo) {
        val missing = info.missingBinaryFaceIds
        val warning = if (missing.isEmpty()) {
            ""
        } else {
            "; warning: missing binaries for face${if (missing.size == 1) "" else "s"} " +
                missing.joinToString(", ")
        }
        _state.update {
            it.copy(
                message = "Imported ${info.catalogCount} catalogue faces and " +
                    "${info.libraryCount} stored faces$warning",
                messageIsError = missing.isNotEmpty(),
            )
        }
        if (store == null) return
        scope.launch {
            runCatching { store.load() }.getOrNull()?.let { snapshot ->
                _state.update { it.copy(snapshot = snapshot) }
            }
        }
    }

    fun onArchiveFailed(message: String) {
        _state.update { it.copy(message = message, messageIsError = true) }
    }

    fun showMessage(message: String, isError: Boolean = false) {
        _state.update { it.copy(message = message, messageIsError = isError) }
    }
}

val watchFaceStoreController = WatchFaceStoreController()
