package com.openfit3.database

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import android.database.sqlite.SQLiteStatement
import com.openfit3.database.backup.BackupArchive
import com.openfit3.database.backup.BackupRestore
import com.openfit3.database.backup.BackupSnapshot
import com.openfit3.database.backup.BackupTable
import com.openfit3.database.backup.BackupValue
import com.openfit3.protocol.core.hexToBytes
import com.openfit3.protocol.core.toSamsungUuid

private const val DATABASE_NAME = "openfit3.db"

private var appContext: Context? = null
private var instance: OpenFitDatabase? = null
private val databaseLock = Any()

/**
 * Must be called from the Android entry point before using the database.
 * The database is not opened eagerly; the file and schema are created on first access.
 */
fun initOpenFitDatabase(context: Context) {
    appContext = context.applicationContext
}

actual fun getOpenFitDatabase(): OpenFitDatabase {
    val context = appContext ?: error("initOpenFitDatabase(context) must be called first")
    return instance ?: synchronized(databaseLock) {
        instance ?: AndroidOpenFitDatabase(context).also { instance = it }
    }
}

/**
 * One-time repair for sleep identity rows persisted before the 16-byte identity fields were
 * decoded as Samsung UUIDs. Legacy ids are the plain little-endian hex of the raw field
 * (e.g. `31373938353933383031373139383500`); the canonical form is the reversed, hyphenated
 * UUID produced by [toSamsungUuid]. Idempotent: canonical ids never match the legacy shape.
 */
private fun migrateLegacySleepIds(db: SQLiteDatabase) {
    repairLegacyIdColumn(db, "sleep_episode", "id")
    repairLegacyIdColumn(db, "sleep_stage", "sleep_id")
}

private fun repairLegacyIdColumn(db: SQLiteDatabase, table: String, column: String) {
    val fixes = mutableListOf<Pair<String, String>>()
    db.rawQuery("SELECT $column FROM $table", null).use { cursor ->
        while (cursor.moveToNext()) {
            val id = cursor.getString(0) ?: continue
            if (id.length == 32 && id.all { it in "0123456789abcdefABCDEF" }) {
                val repaired = id.hexToBytes().toSamsungUuid()
                if (repaired != id) fixes += id to repaired
            }
        }
    }
    if (fixes.isEmpty()) return
    db.beginTransaction()
    try {
        val statement = db.compileStatement(
            "UPDATE $table SET $column = ? WHERE $column = ?",
        )
        try {
            fixes.distinct().forEach { (from, to) ->
                statement.clearBindings()
                statement.bindString(1, to)
                statement.bindString(2, from)
                statement.executeUpdateDelete()
            }
        } finally {
            statement.close()
        }
        db.setTransactionSuccessful()
    } finally {
        db.endTransaction()
    }
}

private class OpenFitSqliteHelper(context: Context) : SQLiteOpenHelper(
    context,
    DATABASE_NAME,
    null,
    DatabaseSchema.VERSION,
) {
    override fun onCreate(db: SQLiteDatabase) {
        DatabaseSchema.createStatements.forEach(db::execSQL)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        DatabaseSchema.migrationPath(oldVersion, newVersion).forEach { migration ->
            migration.statements.forEach(db::execSQL)
        }
    }

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        throw SQLiteException(
            "Downgrading OpenFit3 database from schema version $oldVersion to $newVersion is not supported",
        )
    }
}

private class AndroidOpenFitDatabase(context: Context) : OpenFitDatabase {
    private val helper = OpenFitSqliteHelper(context.applicationContext)
    private val watchStore = WatchDataSqliteStore(helper)

    init {
        migrateLegacySleepIds(helper.writableDatabase)
    }

    override val schemaVersion: Int = DatabaseSchema.VERSION

    override fun applyWatchBatch(batch: WatchWriteBatch) = watchStore.applyWatchBatch(batch)

    override fun readWatchHealthData(): WatchHealthData = watchStore.readWatchHealthData()

    override fun readWatchOverview(): WatchOverviewRow = watchStore.readWatchOverview()

    @Synchronized
    override fun upsertBandProfile(row: BandProfileRow) {
        val values = ContentValues().apply {
            put("profile_id", row.profileId)
            put("name", row.name)
            put("description", row.description)
            put("is_default", if (row.isDefault) 1 else 0)
            put("auto_brightness", row.autoBrightness?.let { if (it) 1 else 0 })
            put("always_on_display", row.alwaysOnDisplay?.let { if (it) 1 else 0 })
            put("raise_to_wake", row.raiseToWake?.let { if (it) 1 else 0 })
            put("sleep_mode", row.sleepMode?.let { if (it) 1 else 0 })
            put("touch_to_wake", row.touchToWake?.let { if (it) 1 else 0 })
            put("auto_media_control", row.autoMediaControl?.let { if (it) 1 else 0 })
            put("vibration", row.vibration?.let { if (it) 1 else 0 })
            put("theatre_mode", row.theatreMode?.let { if (it) 1 else 0 })
            put("right_wrist", row.rightWrist?.let { if (it) 1 else 0 })
            put("button_on_right", row.buttonOnRight?.let { if (it) 1 else 0 })
            put("notification_enabled", row.notificationEnabled?.let { if (it) 1 else 0 })
            put(
                "notification_all_apps_enabled",
                row.notificationAllAppsEnabled?.let { if (it) 1 else 0 },
            )
            put(
                "notification_screen_off_only",
                row.notificationScreenOffOnly?.let { if (it) 1 else 0 },
            )
            put(
                "notification_mute_phone_notifications",
                row.notificationMutePhoneNotifications?.let { if (it) 1 else 0 },
            )
            put("notification_disabled_apps", row.notificationDisabledApps)
            put("created_at_ms", row.createdAtMs)
            put("updated_at_ms", row.updatedAtMs)
        }
        helper.writableDatabase.insertWithOnConflict(
            "band_profile",
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    @Synchronized
    override fun readBandProfile(profileId: String): BandProfileRow? {
        val db = helper.readableDatabase
        return db.query(
            "band_profile",
            BAND_PROFILE_COLUMNS,
            "profile_id = ?",
            arrayOf(profileId),
            null,
            null,
            null,
            "1",
        ).use { cursor -> if (cursor.moveToFirst()) cursor.toBandProfileRow() else null }
    }

    @Synchronized
    override fun listBandProfiles(): List<BandProfileRow> {
        val db = helper.readableDatabase
        val rows = ArrayList<BandProfileRow>()
        db.query(
            "band_profile",
            BAND_PROFILE_COLUMNS,
            null,
            null,
            null,
            null,
            "is_default DESC, updated_at_ms DESC, profile_id ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) rows += cursor.toBandProfileRow()
        }
        return rows
    }

    @Synchronized
    override fun deleteBandProfile(profileId: String): Boolean =
        helper.writableDatabase.delete(
            "band_profile",
            "profile_id = ?",
            arrayOf(profileId),
        ) > 0

    @Synchronized
    override fun upsertBandProfileTrigger(row: BandProfileTriggerRow) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("trigger_id", row.triggerId)
                put("trigger_type", row.triggerType)
                put("profile_id", row.profileId)
                put("enabled", if (row.enabled) 1 else 0)
                put("created_at_ms", row.createdAtMs)
                put("updated_at_ms", row.updatedAtMs)
            }
            db.insertWithOnConflict(
                "band_profile_trigger",
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE,
            )
            db.delete(
                "band_profile_trigger_config",
                "trigger_id = ?",
                arrayOf(row.triggerId),
            )
            row.config.forEach { (key, value) ->
                val configValues = ContentValues().apply {
                    put("trigger_id", row.triggerId)
                    put("key", key)
                    put("value", value)
                }
                db.insertWithOnConflict(
                    "band_profile_trigger_config",
                    null,
                    configValues,
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    override fun readBandProfileTrigger(triggerId: String): BandProfileTriggerRow? {
        val db = helper.readableDatabase
        return db.query(
            "band_profile_trigger",
            BAND_PROFILE_TRIGGER_COLUMNS,
            "trigger_id = ?",
            arrayOf(triggerId),
            null,
            null,
            null,
            "1",
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.toBandProfileTriggerRow(readTriggerConfig(db, triggerId))
            } else {
                null
            }
        }
    }

    @Synchronized
    override fun listBandProfileTriggers(): List<BandProfileTriggerRow> {
        val db = helper.readableDatabase
        val configs = readAllTriggerConfigs(db)
        val rows = ArrayList<BandProfileTriggerRow>()
        db.query(
            "band_profile_trigger",
            BAND_PROFILE_TRIGGER_COLUMNS,
            null,
            null,
            null,
            null,
            "created_at_ms ASC, trigger_id ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val row = cursor.toBandProfileTriggerRow(emptyMap())
                rows += row.copy(config = configs[row.triggerId].orEmpty())
            }
        }
        return rows
    }

    @Synchronized
    override fun deleteBandProfileTrigger(triggerId: String): Boolean {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            db.delete(
                "band_profile_trigger_config",
                "trigger_id = ?",
                arrayOf(triggerId),
            )
            val deleted = db.delete(
                "band_profile_trigger",
                "trigger_id = ?",
                arrayOf(triggerId),
            ) > 0
            db.setTransactionSuccessful()
            return deleted
        } finally {
            db.endTransaction()
        }
    }

    private fun readTriggerConfig(
        db: SQLiteDatabase,
        triggerId: String,
    ): Map<String, String> {
        val config = linkedMapOf<String, String>()
        db.query(
            "band_profile_trigger_config",
            BAND_PROFILE_TRIGGER_CONFIG_COLUMNS,
            "trigger_id = ?",
            arrayOf(triggerId),
            null,
            null,
            "key ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                config[cursor.getString(1)] = cursor.getString(2)
            }
        }
        return config
    }

    private fun readAllTriggerConfigs(
        db: SQLiteDatabase,
    ): Map<String, Map<String, String>> {
        val configs = linkedMapOf<String, MutableMap<String, String>>()
        db.query(
            "band_profile_trigger_config",
            BAND_PROFILE_TRIGGER_CONFIG_COLUMNS,
            null,
            null,
            null,
            null,
            "trigger_id ASC, key ASC",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val triggerId = cursor.getString(0)
                configs.getOrPut(triggerId) { linkedMapOf() }[cursor.getString(1)] =
                    cursor.getString(2)
            }
        }
        return configs
    }

    private fun Cursor.toBandProfileTriggerRow(
        config: Map<String, String>,
    ): BandProfileTriggerRow =
        BandProfileTriggerRow(
            triggerId = getString(0),
            triggerType = getString(1),
            profileId = getString(2),
            enabled = getInt(3) != 0,
            config = config,
            createdAtMs = getLong(4),
            updatedAtMs = getLong(5),
        )

    private fun Cursor.toBandProfileRow(): BandProfileRow = BandProfileRow(
        profileId = getString(0),
        name = getString(1),
        description = if (isNull(2)) null else getString(2),
        isDefault = getInt(3) != 0,
        autoBrightness = bandProfileBoolOrNull(4),
        alwaysOnDisplay = bandProfileBoolOrNull(5),
        raiseToWake = bandProfileBoolOrNull(6),
        sleepMode = bandProfileBoolOrNull(7),
        touchToWake = bandProfileBoolOrNull(8),
        autoMediaControl = bandProfileBoolOrNull(9),
        vibration = bandProfileBoolOrNull(10),
        theatreMode = bandProfileBoolOrNull(11),
        rightWrist = bandProfileBoolOrNull(12),
        buttonOnRight = bandProfileBoolOrNull(13),
        notificationEnabled = bandProfileBoolOrNull(14),
        notificationAllAppsEnabled = bandProfileBoolOrNull(15),
        notificationScreenOffOnly = bandProfileBoolOrNull(16),
        notificationMutePhoneNotifications = bandProfileBoolOrNull(17),
        notificationDisabledApps = if (isNull(18)) null else getString(18),
        createdAtMs = getLong(19),
        updatedAtMs = getLong(20),
    )

    private fun Cursor.bandProfileBoolOrNull(index: Int): Boolean? =
        if (isNull(index)) null else getInt(index) != 0

    private companion object {
        val BAND_PROFILE_COLUMNS = arrayOf(
            "profile_id",
            "name",
            "description",
            "is_default",
            "auto_brightness",
            "always_on_display",
            "raise_to_wake",
            "sleep_mode",
            "touch_to_wake",
            "auto_media_control",
            "vibration",
            "theatre_mode",
            "right_wrist",
            "button_on_right",
            "notification_enabled",
            "notification_all_apps_enabled",
            "notification_screen_off_only",
            "notification_mute_phone_notifications",
            "notification_disabled_apps",
            "created_at_ms",
            "updated_at_ms",
        )
        val BAND_PROFILE_TRIGGER_COLUMNS = arrayOf(
            "trigger_id",
            "trigger_type",
            "profile_id",
            "enabled",
            "created_at_ms",
            "updated_at_ms",
        )
        val BAND_PROFILE_TRIGGER_CONFIG_COLUMNS = arrayOf(
            "trigger_id",
            "key",
            "value",
        )
    }

    @Synchronized
    override fun tableRowCounts(): Map<String, Int> {
        val db = helper.readableDatabase
        return DatabaseSchema.tables.associate { table ->
            val count = db.rawQuery(
                "SELECT COUNT(*) FROM ${quoteIdentifier(table.name)}",
                null,
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(0) else 0
            }
            table.name to count
        }
    }

    @Synchronized
    override fun exportBackup(appVersion: String, exportedAtMillis: Long): ByteArray {
        val db = helper.readableDatabase
        val tables = DatabaseSchema.tables.map { spec ->
            val columns = spec.columns.map { it.name }
            val projection = columns.joinToString(", ") { quoteIdentifier(it) }
            val rows = ArrayList<List<BackupValue>>()
            db.rawQuery(
                "SELECT $projection FROM ${quoteIdentifier(spec.name)}",
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    rows += columns.indices.map { index -> readValue(cursor, index) }
                }
            }
            BackupTable(spec.name, columns, rows)
        }
        return BackupArchive.encode(
            BackupSnapshot(
                formatVersion = BackupArchive.FORMAT_VERSION,
                schemaVersion = schemaVersion,
                appVersion = appVersion,
                exportedAtMillis = exportedAtMillis,
                tables = tables,
            ),
        )
    }

    @Synchronized
    override fun importBackup(archive: ByteArray): ImportSummary {
        val snapshot = BackupArchive.decode(archive)
        val plan = BackupRestore.planImport(snapshot)
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            DatabaseSchema.tables.forEach { table ->
                db.execSQL("DELETE FROM ${quoteIdentifier(table.name)}")
            }
            for (table in plan.tables) {
                if (table.columns.isEmpty()) continue
                val columnList = table.columns.joinToString(", ") { quoteIdentifier(it.name) }
                val placeholders = table.columns.joinToString(", ") { "?" }
                val statement = db.compileStatement(
                    "INSERT INTO ${quoteIdentifier(table.name)} ($columnList) VALUES ($placeholders)",
                )
                try {
                    for (row in table.rows) {
                        statement.clearBindings()
                        row.forEachIndexed { index, value ->
                            bind(statement, index + 1, value, table.columns[index])
                        }
                        statement.executeInsert()
                    }
                } finally {
                    statement.close()
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return ImportSummary(
            sourceSchemaVersion = snapshot.schemaVersion,
            restoredTables = plan.tables.size,
            restoredRows = plan.rowCount,
            ignoredTables = plan.ignoredTables,
            ignoredColumns = plan.ignoredColumns,
        )
    }

    @Synchronized
    override fun close() {
        helper.close()
    }

    private fun readValue(cursor: Cursor, index: Int): BackupValue = when (cursor.getType(index)) {
        Cursor.FIELD_TYPE_NULL -> BackupValue.NullValue
        Cursor.FIELD_TYPE_INTEGER -> BackupValue.Integer(cursor.getLong(index))
        Cursor.FIELD_TYPE_FLOAT -> BackupValue.Real(cursor.getDouble(index))
        Cursor.FIELD_TYPE_STRING -> BackupValue.Text(cursor.getString(index))
        else -> throw IllegalStateException(
            "Unsupported SQLite column type ${cursor.getType(index)} at index $index",
        )
    }

    private fun bind(
        statement: SQLiteStatement,
        parameterIndex: Int,
        value: BackupValue,
        column: ColumnSpec,
    ) {
        when (value) {
            BackupValue.NullValue -> statement.bindNull(parameterIndex)
            is BackupValue.Integer -> when (column.type) {
                ColumnType.INTEGER -> statement.bindLong(parameterIndex, value.value)
                ColumnType.REAL -> statement.bindDouble(parameterIndex, value.value.toDouble())
                ColumnType.TEXT -> statement.bindString(parameterIndex, value.value.toString())
            }
            is BackupValue.Real -> when (column.type) {
                ColumnType.INTEGER -> statement.bindLong(parameterIndex, value.value.toLong())
                ColumnType.REAL -> statement.bindDouble(parameterIndex, value.value)
                ColumnType.TEXT -> statement.bindString(parameterIndex, value.value.toString())
            }
            is BackupValue.Text -> when (column.type) {
                ColumnType.INTEGER -> statement.bindLong(parameterIndex, value.value.toLongOrNull() ?: 0L)
                ColumnType.REAL -> statement.bindDouble(parameterIndex, value.value.toDoubleOrNull() ?: 0.0)
                ColumnType.TEXT -> statement.bindString(parameterIndex, value.value)
            }
        }
    }
}
