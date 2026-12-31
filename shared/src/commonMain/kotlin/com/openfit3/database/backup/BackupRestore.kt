package com.openfit3.database.backup

import com.openfit3.database.ColumnSpec
import com.openfit3.database.DatabaseSchema
import com.openfit3.database.TableSpec

data class RestoreTable(
    val name: String,
    val columns: List<ColumnSpec>,
    val rows: List<List<BackupValue>>,
)

data class RestorePlan(
    val sourceSchemaVersion: Int,
    val tables: List<RestoreTable>,
    val ignoredTables: List<String>,
    val ignoredColumns: Map<String, List<String>>,
) {
    val rowCount: Int get() = tables.sumOf { it.rows.size }
}

/**
 * Validates a decoded backup against the current schema and produces an additive,
 * name-matched restore plan. Backups from older schemas work because newly added
 * tables/columns simply receive defaults; backups from newer schemas fail fast.
 */
object BackupRestore {
    fun planImport(
        snapshot: BackupSnapshot,
        currentSchemaVersion: Int = DatabaseSchema.VERSION,
        schema: List<TableSpec> = DatabaseSchema.tables,
    ): RestorePlan {
        if (snapshot.schemaVersion > currentSchemaVersion) {
            throw UnsupportedBackupVersionException(snapshot.schemaVersion, currentSchemaVersion)
        }
        if (snapshot.schemaVersion < 1) {
            throw BackupFormatException("Invalid schema version ${snapshot.schemaVersion}")
        }
        val schemaByName = schema.associateBy { it.name }
        val restoredTables = ArrayList<RestoreTable>()
        val ignoredTables = ArrayList<String>()
        val ignoredColumns = LinkedHashMap<String, List<String>>()
        val seenTables = HashSet<String>()
        for (table in snapshot.tables) {
            if (!seenTables.add(table.name)) throw BackupFormatException("Duplicate backup table ${table.name}")
            if (table.columns.size != table.columns.toSet().size) {
                throw BackupFormatException("Duplicate column in backup table ${table.name}")
            }
            table.rows.forEachIndexed { index, row ->
                if (row.size != table.columns.size) {
                    throw BackupFormatException("Row $index of table ${table.name} does not match column count")
                }
            }
            val spec = schemaByName[table.name]
            if (spec == null) {
                ignoredTables += table.name
                continue
            }
            val knownColumns = ArrayList<ColumnSpec>()
            val knownIndices = ArrayList<Int>()
            val unknownColumns = ArrayList<String>()
            table.columns.forEachIndexed { index, columnName ->
                val columnSpec = spec.column(columnName)
                if (columnSpec == null) {
                    unknownColumns += columnName
                } else {
                    knownColumns += columnSpec
                    knownIndices += index
                }
            }
            val presentColumns = table.columns.toSet()
            val requiredColumns = spec.columns
                .filter { !it.nullable || it.name in spec.primaryKey }
                .map { it.name }
            val missingColumns = requiredColumns.filter { it !in presentColumns }
            if (missingColumns.isNotEmpty()) {
                throw IncompatibleBackupException(
                    "Backup table ${table.name} is missing required columns: ${missingColumns.joinToString(", ")}",
                )
            }
            val primaryKeyIndices = knownColumns.mapIndexedNotNull { index, column ->
                if (column.name in spec.primaryKey) index else null
            }
            table.rows.forEachIndexed { rowIndex, row ->
                for (pkIndex in primaryKeyIndices) {
                    if (row[pkIndex] == BackupValue.NullValue) {
                        throw IncompatibleBackupException(
                            "Backup table ${table.name} row $rowIndex has a null primary key",
                        )
                    }
                }
            }
            if (unknownColumns.isNotEmpty()) ignoredColumns[table.name] = unknownColumns
            val filteredRows = table.rows.map { row -> knownIndices.map { row[it] } }
            restoredTables += RestoreTable(table.name, knownColumns, filteredRows)
        }
        return RestorePlan(
            sourceSchemaVersion = snapshot.schemaVersion,
            tables = restoredTables,
            ignoredTables = ignoredTables,
            ignoredColumns = ignoredColumns,
        )
    }
}
