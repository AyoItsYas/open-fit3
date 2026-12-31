package com.openfit3.health.now

import com.openfit3.database.WatchDataStore

/** Reads watch health rows from the app database and reshapes them into portable records. */
class WatchHealthDataSource(
    private val store: WatchDataStore,
    private val zoneOffsetMillis: (Long) -> Int = { 0 },
    override val id: String = "fit3-watch",
) : HealthDataSource {
    override suspend fun collect(): List<HealthRecord> =
        HealthDataReshaper.toHealthRecords(store.readWatchHealthData(), zoneOffsetMillis)
}
