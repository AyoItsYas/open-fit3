package com.openfit3.band

import com.openfit3.database.WatchDataStore
import com.openfit3.health.WatchHealthSamples
import com.openfit3.protocol.session.ProtocolLogEntry
import com.openfit3.protocol.session.ProtocolState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import java.util.TimeZone

/**
 * Bridges the BLE protocol state flow and pipeline-collected health samples into the watch
 * tables on a background dispatcher. Snapshots are conflated because protocol state is
 * cumulative.
 */
class WatchDataPersister(
    private val store: WatchDataStore,
    scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val zoneOffsetMillis: (Long) -> Int = { now -> TimeZone.getDefault().getOffset(now) },
    private val onPersisted: () -> Unit = {},
) {
    private val mapper = WatchPersistenceMapper()
    private val snapshots = MutableStateFlow<WatchStateSnapshot?>(null)

    private val job: Job = snapshots
        .filterNotNull()
        .onEach { snapshot ->
            val batch = mapper.map(snapshot)
            val result = runCatching { store.applyWatchBatch(batch) }
            if (result.isSuccess && batch.healthChanged) onPersisted()
        }
        .launchIn(scope)

    fun submit(
        device: WatchDeviceSnapshot,
        protocolState: ProtocolState,
        healthSamples: WatchHealthSamples,
        logs: List<ProtocolLogEntry> = emptyList(),
    ) {
        val now = clock()
        snapshots.value = WatchStateSnapshot(
            device = device,
            protocolState = protocolState,
            nowMillis = now,
            zoneOffsetMillis = zoneOffsetMillis(now),
            healthSamples = healthSamples,
            logs = logs,
        )
    }

    fun close() {
        job.cancel()
    }
}
