package com.openfit3.health.now


import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * SQLite ledger tracking what was already pushed to Android Health. This is sync bookkeeping
 * only; Android Health data is never copied into the app database.
 */
internal class HealthSyncCoordinatorLedger(context: Context) : HealthSyncLedger {
    private val helper = object : SQLiteOpenHelper(
        context.applicationContext ?: context,
        LEDGER_DATABASE,
        null,
        1,
    ) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE synced_records (" +
                    "client_id TEXT PRIMARY KEY, " +
                    "source_id TEXT NOT NULL, " +
                    "fingerprint TEXT NOT NULL, " +
                    "version INTEGER NOT NULL, " +
                    "updated_at INTEGER NOT NULL)",
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    @Synchronized
    override fun loadAll(): Map<String, HealthLedgerEntry> {
        val result = HashMap<String, HealthLedgerEntry>()
        helper.readableDatabase.rawQuery(
            "SELECT client_id, source_id, fingerprint, version FROM synced_records",
            null,
        ).use { rows ->
            while (rows.moveToNext()) {
                val entry = HealthLedgerEntry(
                    clientRecordId = rows.getString(0),
                    sourceId = rows.getString(1),
                    fingerprint = rows.getString(2),
                    version = rows.getLong(3),
                )
                result[entry.clientRecordId] = entry
            }
        }
        return result
    }

    @Synchronized
    override fun commit(entries: List<HealthLedgerEntry>, now: Long) {
        if (entries.isEmpty()) return
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            entries.forEach { entry ->
                val row = db.insertWithOnConflict(
                    "synced_records",
                    null,
                    ContentValues().apply {
                        put("client_id", entry.clientRecordId)
                        put("source_id", entry.sourceId)
                        put("fingerprint", entry.fingerprint)
                        put("version", entry.version)
                        put("updated_at", now)
                    },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
                check(row != -1L) { "Could not update health sync ledger" }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        private const val LEDGER_DATABASE = "openfit3_health_sync.db"
    }
}
