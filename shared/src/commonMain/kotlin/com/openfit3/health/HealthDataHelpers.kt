package com.openfit3.health

import com.openfit3.database.HealthSnapshotRow
import com.openfit3.database.WatchHealthData

/** Latest persisted watch snapshot, ranked by sync recency. */
internal fun WatchHealthData.latestHealthSnapshot(): HealthSnapshotRow? =
    healthSnapshots.maxByOrNull { row ->
        row.lastSyncMs ?: row.lastSuccessfulSyncMs ?: row.updatedAtMs ?: Long.MIN_VALUE
    }

/** Timestamp shown to the user as the last completed sync for a snapshot. */
internal val HealthSnapshotRow.lastSyncTimestamp: Long?
    get() = lastSuccessfulSyncMs ?: lastSyncMs

/** Shared query parameters for one health-summary aggregation pass. */
internal data class HealthSummaryQuery(
    val data: WatchHealthData,
    val snapshot: HealthSnapshotRow?,
    val deviceAddress: String?,
    val today: Long,
    val zoneOffsetMillis: Int,
    val nowMillis: Long,
    val timeFormatter: (Int) -> String,
)
