package com.openfit3.database

/** Result of restoring a ZIP backup into the local database. */
data class ImportSummary(
    val sourceSchemaVersion: Int,
    val restoredTables: Int,
    val restoredRows: Int,
    val ignoredTables: List<String>,
    val ignoredColumns: Map<String, List<String>>,
)

/**
 * Local OpenFit3 database facade. Watch sync writes are exposed through [WatchDataStore];
 * restoring a backup remains available for imports.
 */
interface OpenFitDatabase : WatchDataStore, BandProfileStore, BandProfileTriggerStore {
    val schemaVersion: Int

    /** Read-only row counts per known table, useful for diagnostics. */
    fun tableRowCounts(): Map<String, Int>

    /** Serializes the whole database as a ZIP backup archive. */
    fun exportBackup(appVersion: String, exportedAtMillis: Long): ByteArray

    /**
     * Validates and atomically restores a ZIP backup archive produced by [exportBackup].
     * Backups from newer schema versions are rejected.
     */
    fun importBackup(archive: ByteArray): ImportSummary

    fun close()
}

expect fun getOpenFitDatabase(): OpenFitDatabase
