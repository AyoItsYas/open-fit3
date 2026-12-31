package com.openfit3.database.backup

import com.openfit3.database.DatabaseSchema

/**
 * Backup archive layout (ZIP, stored entries):
 *
 * - `manifest.json`: format id/version, source schema version, app version, export time.
 * - `database.json`: complete table dump, including declared column names for every table.
 *
 * Import is additive: a backup from an older schema version is mapped onto the current
 * schema by name; tables or columns that no longer exist are ignored by the restore planner,
 * while a backup from a newer schema version is rejected outright (no downgrade support).
 */
object BackupArchive {
    const val FORMAT_ID = "openfit3-backup"
    const val FORMAT_VERSION = 1
    const val MANIFEST_PATH = "manifest.json"
    const val DATABASE_PATH = "database.json"

    fun encode(snapshot: BackupSnapshot): ByteArray {
        if (snapshot.formatVersion != FORMAT_VERSION) {
            throw BackupFormatException("Unsupported backup format version ${snapshot.formatVersion}")
        }
        if (snapshot.schemaVersion < 1) {
            throw BackupFormatException("Invalid schema version ${snapshot.schemaVersion}")
        }
        val tableNames = HashSet<String>()
        for (table in snapshot.tables) {
            if (!tableNames.add(table.name)) throw BackupFormatException("Duplicate table ${table.name}")
            if (table.columns.size != table.columns.toSet().size) {
                throw BackupFormatException("Duplicate column in table ${table.name}")
            }
            table.rows.forEachIndexed { index, row ->
                if (row.size != table.columns.size) {
                    throw BackupFormatException("Row $index of table ${table.name} does not match column count")
                }
            }
        }
        val manifest = linkedMapOf<String, Any?>(
            "format" to FORMAT_ID,
            "formatVersion" to snapshot.formatVersion,
            "schemaVersion" to snapshot.schemaVersion,
            "appVersion" to snapshot.appVersion,
            "exportedAtMillis" to snapshot.exportedAtMillis,
            "tableCount" to snapshot.tables.size,
        )
        val database = linkedMapOf<String, Any?>(
            "formatVersion" to snapshot.formatVersion,
            "schemaVersion" to snapshot.schemaVersion,
            "tables" to snapshot.tables.map { table ->
                linkedMapOf<String, Any?>(
                    "name" to table.name,
                    "columns" to table.columns,
                    "rows" to table.rows.map { row -> row.map(::encodeValue) },
                )
            },
        )
        return ZipArchive.write(
            listOf(
                ZipArchive.Entry(MANIFEST_PATH, JsonCodec.write(manifest).encodeToByteArray()),
                ZipArchive.Entry(DATABASE_PATH, JsonCodec.write(database).encodeToByteArray()),
            ),
        )
    }

    fun decode(archive: ByteArray): BackupSnapshot {
        val entries = ZipArchive.read(archive)
        val manifestBytes = entries[MANIFEST_PATH]
            ?: throw BackupFormatException("Backup is missing $MANIFEST_PATH")
        val databaseBytes = entries[DATABASE_PATH]
            ?: throw BackupFormatException("Backup is missing $DATABASE_PATH")
        val manifest = parseObject(manifestBytes, MANIFEST_PATH)
        val manifestFormat = manifest.requireString("format")
        if (manifestFormat != FORMAT_ID) throw BackupFormatException("Unknown backup format $manifestFormat")
        val formatVersion = manifest.requireInt("formatVersion")
        if (formatVersion != FORMAT_VERSION) {
            throw BackupFormatException("Unsupported backup format version $formatVersion")
        }
        val schemaVersion = manifest.requireInt("schemaVersion")
        if (schemaVersion < 1) throw BackupFormatException("Invalid schema version $schemaVersion")
        val appVersion = manifest.requireString("appVersion")
        val exportedAtMillis = manifest.requireLong("exportedAtMillis")
        val tableCount = manifest.requireInt("tableCount")
        if (tableCount < 0) throw BackupFormatException("Invalid table count")

        val database = parseObject(databaseBytes, DATABASE_PATH)
        if (database.requireInt("formatVersion") != formatVersion) {
            throw BackupFormatException("Backup manifest and database format versions differ")
        }
        if (database.requireInt("schemaVersion") != schemaVersion) {
            throw BackupFormatException("Backup manifest and database schema versions differ")
        }
        val rawTables = database.requireArray("tables")
        if (rawTables.size != tableCount) {
            throw BackupFormatException("Backup table count does not match manifest")
        }
        val seenTables = HashSet<String>()
        val tables = rawTables.mapIndexed { tableIndex, rawTable ->
            val table = asObject(rawTable, "tables[$tableIndex]")
            val name = table.requireString("name")
            if (!seenTables.add(name)) throw BackupFormatException("Duplicate backup table $name")
            val columns = table.requireArray("columns").mapIndexed { columnIndex, value ->
                value as? String
                    ?: throw BackupFormatException("tables[$tableIndex].columns[$columnIndex] must be a string")
            }
            if (columns.size != columns.toSet().size) {
                throw BackupFormatException("Duplicate column in backup table $name")
            }
            val rows = table.requireArray("rows").mapIndexed { rowIndex, rawRow ->
                val row = rawRow as? List<*>
                    ?: throw BackupFormatException("Row $rowIndex of table $name must be an array")
                if (row.size != columns.size) {
                    throw BackupFormatException("Row $rowIndex of table $name does not match column count")
                }
                row.mapIndexed { columnIndex, value ->
                    decodeValue(value, "tables[$tableIndex].rows[$rowIndex][$columnIndex]")
                }
            }
            BackupTable(name, columns, rows)
        }
        return BackupSnapshot(
            formatVersion = formatVersion,
            schemaVersion = schemaVersion,
            appVersion = appVersion,
            exportedAtMillis = exportedAtMillis,
            tables = tables,
        )
    }

    private fun encodeValue(value: BackupValue): Any? = when (value) {
        is BackupValue.Integer -> value.value
        is BackupValue.Real -> value.value
        is BackupValue.Text -> value.value
        BackupValue.NullValue -> null
    }

    private fun decodeValue(value: Any?, path: String): BackupValue = when (value) {
        null -> BackupValue.NullValue
        is String -> BackupValue.Text(value)
        is Long -> BackupValue.Integer(value)
        is Double -> BackupValue.Real(value)
        else -> throw BackupFormatException("$path has unsupported value type")
    }

    private fun parseObject(bytes: ByteArray, name: String): Map<String, Any?> {
        val parsed = try {
            JsonCodec.parse(bytes.decodeToString())
        } catch (e: BackupException) {
            throw BackupFormatException("$name: ${e.message}")
        }
        if (parsed !is Map<*, *>) throw BackupFormatException("$name must contain a JSON object")
        @Suppress("UNCHECKED_CAST")
        val result = parsed as Map<String, Any?>
        return result
    }

    private fun asObject(value: Any?, path: String): Map<String, Any?> {
        if (value !is Map<*, *>) throw BackupFormatException("$path must be an object")
        @Suppress("UNCHECKED_CAST")
        val result = value as Map<String, Any?>
        return result
    }

    private fun Map<String, Any?>.requireString(key: String): String =
        this[key] as? String ?: throw BackupFormatException("Missing or invalid \"$key\"")

    private fun Map<String, Any?>.requireInt(key: String): Int {
        val value = requireLong(key)
        if (value !in Int.MIN_VALUE..Int.MAX_VALUE) throw BackupFormatException("\"$key\" is out of range")
        return value.toInt()
    }

    private fun Map<String, Any?>.requireLong(key: String): Long =
        this[key] as? Long ?: throw BackupFormatException("Missing or invalid \"$key\"")

    private fun Map<String, Any?>.requireArray(key: String): List<*> =
        this[key] as? List<*> ?: throw BackupFormatException("Missing or invalid \"$key\"")
}
