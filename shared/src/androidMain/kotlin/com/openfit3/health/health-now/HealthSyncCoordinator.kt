package com.openfit3.health.now

import com.openfit3.ui.format.initTimeFormat

import android.content.Context
import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import com.openfit3.database.getOpenFitDatabase
import com.openfit3.database.initOpenFitDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.TimeZone

/**
 * Process-wide coordinator that debounces sync requests after watch data is persisted.
 * All export work runs off the main thread and is serialized through a [Mutex].
 */
object HealthSyncCoordinator {
    private const val DEBOUNCE_MS = 1_500L
    private const val MIN_SYNC_INTERVAL_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val triggers = Channel<Unit>(Channel.CONFLATED)
    private val mutex = Mutex()
    private var lastSyncAt = 0L

    @Volatile
    private var engine: HealthSyncEngine? = null

    @Volatile
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appContext = context.applicationContext
            val store = getOpenFitDatabase()
            val syncEngine = HealthSyncEngine(
                platform = HealthConnectPlatform(appContext),
                ledger = HealthSyncCoordinatorLedger(appContext),
                source = WatchHealthDataSource(
                    store = store,
                    zoneOffsetMillis = { instant -> TimeZone.getDefault().getOffset(instant) },
                ),
                clock = { System.currentTimeMillis() },
            )
            engine = syncEngine
            initialized = true
            scope.launch {
                for (ignored in triggers) {
                    delay(DEBOUNCE_MS)
                    while (triggers.tryReceive().getOrNull() != null) {
                        // Conflated trigger; drain duplicate requests.
                    }
                    val sinceLast = System.currentTimeMillis() - lastSyncAt
                    if (sinceLast < MIN_SYNC_INTERVAL_MS) {
                        // Rate-limit: wait out the cooldown, then sync the latest state.
                        delay(MIN_SYNC_INTERVAL_MS - sinceLast)
                        while (triggers.tryReceive().getOrNull() != null) {
                            // Drain requests that arrived during the cooldown.
                        }
                    }
                    mutex.withLock {
                        val result = try {
                            syncEngine.sync()
                        } catch (error: Exception) {
                            HealthSyncResult(
                                outcome = HealthSyncOutcome.FAILED,
                                error = "${error.javaClass.simpleName}: ${error.message.orEmpty().take(160)}",
                                finishedAt = System.currentTimeMillis(),
                            )
                        }
                    }
                    lastSyncAt = System.currentTimeMillis()
                }
            }
        }
    }

    fun requestSync() {
        if (initialized) triggers.trySend(Unit)
    }

    suspend fun syncNow(): HealthSyncResult? {
        val current = engine ?: return null
        return mutex.withLock { current.sync() }
    }
}

/**
 * One-time app initialization for persistence and the Android Health export pipeline.
 * Idempotent; safe to call from both the foreground service and the activity.
 */
fun initOpenFit(context: Context) {
    initOpenFitDatabase(context)
    initTimeFormat(context)
    HealthSyncCoordinator.init(context)
}

/** Activity-result contract for requesting Android Health permissions from a host Activity. */
fun healthConnectPermissionRequestContract(): ActivityResultContract<Set<String>, Set<String>> =
    PermissionController.createRequestPermissionResultContract()

/** Returns the write permissions that still need to be requested, if the service is usable. */
suspend fun missingHealthConnectPermissions(context: Context): Set<String> {
    val appContext = context.applicationContext
    val status = runCatching { HealthConnectClient.getSdkStatus(appContext) }.getOrDefault(0)
    if (status != HealthConnectClient.SDK_AVAILABLE) return emptySet()
    val client = runCatching { HealthConnectClient.getOrCreate(appContext) }.getOrNull()
        ?: return emptySet()
    val granted = runCatching {
        client.permissionController.getGrantedPermissions()
    }.getOrDefault(emptySet())
    val required = HealthConnectPermissions.all
    // Avoid re-prompting on every launch after the user has already granted some access.
    if (granted.any { it in required }) return emptySet()
    return required - granted
}
