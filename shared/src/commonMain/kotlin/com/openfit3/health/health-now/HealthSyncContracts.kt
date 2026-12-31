package com.openfit3.health.now

enum class HealthPlatformAvailability {
    AVAILABLE,
    UPDATE_REQUIRED,
    UNAVAILABLE,
}

/** One record ready to be written, with the stable id and revision assigned by the engine. */
data class HealthRecordWrite(
    val record: HealthRecord,
    val clientRecordId: String,
    val version: Long,
)

/** Abstraction over the system health store. All Health Connect specifics live in androidMain. */
interface HealthPlatform {
    fun availability(): HealthPlatformAvailability

    /** Maps every supported data type to its platform write permission string. */
    fun writePermissions(): Map<HealthDataType, String>

    suspend fun grantedPermissions(): Set<String>

    suspend fun insert(records: List<HealthRecordWrite>)
}

/** Collector of watch-derived records for export. */
interface HealthDataSource {
    val id: String
    suspend fun collect(): List<HealthRecord>
}

data class HealthLedgerEntry(
    val clientRecordId: String,
    val sourceId: String,
    val fingerprint: String,
    val version: Long,
)

/** Tracks what was already written so repeated syncs are cheap and idempotent. */
interface HealthSyncLedger {
    fun loadAll(): Map<String, HealthLedgerEntry>
    fun commit(entries: List<HealthLedgerEntry>, now: Long)
}

enum class HealthSyncOutcome {
    UNAVAILABLE,
    UPDATE_REQUIRED,
    NEEDS_PERMISSIONS,
    UP_TO_DATE,
    SYNCED,
    PARTIAL,
    FAILED,
}

data class HealthSyncResult(
    val outcome: HealthSyncOutcome,
    val availableRecords: Int = 0,
    val writtenRecords: Int = 0,
    val alreadySynced: Int = 0,
    val missingPermissions: Set<HealthDataType> = emptySet(),
    val error: String? = null,
    val finishedAt: Long = 0L,
)
