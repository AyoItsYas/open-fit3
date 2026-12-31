package com.openfit3.health

import com.openfit3.database.WatchHealthData
import com.openfit3.database.getOpenFitDatabase
import com.openfit3.health.metrics.SleepMetrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Reads the health summary and sleep detail from the local database, caches them per
 * invalidation generation, and notifies observers when new watch data is persisted.
 */
object HealthRepository {
    private val _updates = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val updates: SharedFlow<Unit> = _updates.asSharedFlow()

    private val invalidationGeneration = MutableStateFlow(0L)
    private val todayMutex = Mutex()
    private val sleepMutex = Mutex()
    private val cachedToday = MutableStateFlow<HealthSummary?>(null)
    private val cachedSleepDetail = MutableStateFlow<SleepDetail?>(null)

    fun notifyDataChanged() {
        invalidationGeneration.value += 1
        cachedToday.value = null
        cachedSleepDetail.value = null
        _updates.tryEmit(Unit)
    }

    /** Last loaded summary, if any, so UI state can be seeded before the first refresh. */
    fun cachedTodaySummary(): HealthSummary? = cachedToday.value

    suspend fun loadToday(
        forceRefresh: Boolean = false,
        timeFormatter: (Int) -> String,
    ): HealthSummary {
        if (!forceRefresh) {
            cachedToday.value?.let { return it }
        }
        return todayMutex.withLock {
            if (!forceRefresh) {
                cachedToday.value?.let { return@withLock it }
            }
            val generation = invalidationGeneration.value
            val summary = withContext(Dispatchers.Default) {
                val now = currentEpochMillis()
                HealthSummaryMapper.map(
                    data = readWatchHealthData(),
                    nowMillis = now,
                    zoneOffsetMillis = currentZoneOffsetMillis(now),
                    timeFormatter = timeFormatter,
                )
            }
            if (invalidationGeneration.value == generation) {
                cachedToday.value = summary
            }
            summary
        }
    }

    suspend fun loadSleepDetail(): SleepDetail {
        cachedSleepDetail.value?.let { return it }
        return sleepMutex.withLock {
            cachedSleepDetail.value?.let { return@withLock it }
            val generation = invalidationGeneration.value
            val detail = withContext(Dispatchers.Default) {
                SleepMetrics.detail(readWatchHealthData())
            }
            if (invalidationGeneration.value == generation) {
                cachedSleepDetail.value = detail
            }
            detail
        }
    }

    private fun readWatchHealthData(): WatchHealthData = getOpenFitDatabase().readWatchHealthData()
}
