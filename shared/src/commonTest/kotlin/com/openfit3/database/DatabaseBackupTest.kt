package com.openfit3.database

import com.openfit3.database.backup.BackupArchive
import com.openfit3.database.backup.BackupFormatException
import com.openfit3.database.backup.BackupRestore
import com.openfit3.database.backup.BackupSnapshot
import com.openfit3.database.backup.BackupTable
import com.openfit3.database.backup.BackupValue
import com.openfit3.database.backup.IncompatibleBackupException
import com.openfit3.database.backup.UnsupportedBackupVersionException
import com.openfit3.database.backup.ZipArchive
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DatabaseSchemaTest {
    @Test
    fun schemaTablesAreWellFormed() {
        assertTrue(DatabaseSchema.VERSION >= 1)
        val names = DatabaseSchema.tables.map { it.name }
        assertEquals(names.size, names.toSet().size, "Table names must be unique")
        DatabaseSchema.tables.forEach { table ->
            val columns = table.columns.map { it.name }
            assertEquals(columns.size, columns.toSet().size, "Duplicate column in ${table.name}")
            assertTrue(table.primaryKey.isNotEmpty(), "${table.name} needs a primary key")
            assertTrue(table.primaryKey.all { it in columns }, "${table.name} has unknown primary key column")
            val sql = table.createSql
            assertTrue(sql.startsWith("CREATE TABLE IF NOT EXISTS \"${table.name}\""), sql)
        }
    }

    @Test
    fun migrationsFormContiguousPathToCurrentVersion() {
        val path = DatabaseSchema.migrationPath(0)
        assertTrue(path.isNotEmpty())
        assertEquals(0, path.first().fromVersion)
        assertEquals(DatabaseSchema.VERSION, path.last().toVersion)
        path.zipWithNext().forEach { (previous, next) ->
            assertEquals(previous.toVersion, next.fromVersion)
        }
        assertTrue(DatabaseSchema.migrationPath(DatabaseSchema.VERSION).isEmpty())
    }

    @Test
    fun downgradeIsRejected() {
        val error = assertFailsWith<IllegalArgumentException> {
            DatabaseSchema.migrationPath(DatabaseSchema.VERSION, DatabaseSchema.VERSION - 1)
        }
        assertTrue(error.message.orEmpty().contains("downgrade"))
    }
}

class BackupArchiveTest {
    @Test
    fun backupZipRoundTrips() {
        val snapshot = BackupSnapshot(
            formatVersion = BackupArchive.FORMAT_VERSION,
            schemaVersion = DatabaseSchema.VERSION,
            appVersion = "1.0",
            exportedAtMillis = 1_700_000_000_000L,
            tables = listOf(
                BackupTable(
                    "app_setting",
                    listOf("key", "value"),
                    listOf(
                        listOf(BackupValue.Text("theme_mode"), BackupValue.Text("dark")),
                        listOf(BackupValue.Text("quoted"), BackupValue.Text("line1\n\"line2\"\\\u2603")),
                    ),
                ),
                BackupTable(
                    "step_record",
                    listOf("device_address", "recorded_at_ms", "count", "distance_meters", "calories", "walk"),
                    listOf(
                        listOf(
                            BackupValue.Text("AA:BB"),
                            BackupValue.Integer(1_700_000_000_000L),
                            BackupValue.Integer(123),
                            BackupValue.Real(45.5),
                            BackupValue.Real(12.0),
                            BackupValue.NullValue,
                        ),
                    ),
                ),
                BackupTable("empty", listOf("id"), emptyList()),
            ),
        )
        val archive = BackupArchive.encode(snapshot)
        assertContentEquals(byteArrayOf(0x50, 0x4b, 0x03, 0x04), archive.copyOfRange(0, 4))
        val decoded = BackupArchive.decode(archive)
        assertEquals(snapshot, decoded)
        val plan = BackupRestore.planImport(decoded)
        assertEquals(DatabaseSchema.VERSION, plan.sourceSchemaVersion)
        assertEquals(3, plan.rowCount)
        assertTrue(plan.ignoredTables.contains("empty"))
    }

    @Test
    fun storedZipEntriesRoundTripAndRejectCorruption() {
        val entries = listOf(
            ZipArchive.Entry("a.txt", "hello".encodeToByteArray()),
            ZipArchive.Entry("dir/b.bin", byteArrayOf(0, 1, 2, 3, 127, -1)),
        )
        val zip = ZipArchive.write(entries)
        val decoded = ZipArchive.read(zip)
        assertEquals(setOf("a.txt", "dir/b.bin"), decoded.keys)
        assertContentEquals(entries[0].data, decoded.getValue("a.txt"))
        assertContentEquals(entries[1].data, decoded.getValue("dir/b.bin"))

        val corrupted = zip.copyOf()
        corrupted[corrupted.size / 2] = (corrupted[corrupted.size / 2].toInt() xor 0x01).toByte()
        assertFailsWith<BackupFormatException> { ZipArchive.read(corrupted) }
        assertFailsWith<BackupFormatException> { ZipArchive.read(byteArrayOf(1, 2, 3)) }
    }

    @Test
    fun newerSchemaBackupIsRejected() {
        val snapshot = BackupSnapshot(
            formatVersion = BackupArchive.FORMAT_VERSION,
            schemaVersion = DatabaseSchema.VERSION + 1,
            appVersion = "2.0",
            exportedAtMillis = 5L,
            tables = emptyList(),
        )
        val decoded = BackupArchive.decode(BackupArchive.encode(snapshot))
        val error = assertFailsWith<UnsupportedBackupVersionException> {
            BackupRestore.planImport(decoded)
        }
        assertEquals(DatabaseSchema.VERSION + 1, error.schemaVersion)
        assertEquals(DatabaseSchema.VERSION, error.supportedVersion)
    }

    @Test
    fun olderBackupMissingNewColumnsAndTablesIsAccepted() {
        val snapshot = BackupSnapshot(
            formatVersion = BackupArchive.FORMAT_VERSION,
            schemaVersion = 1,
            appVersion = "0.9",
            exportedAtMillis = 5L,
            tables = listOf(
                BackupTable(
                    "device",
                    listOf("address", "name", "removed_legacy_column"),
                    listOf(listOf(BackupValue.Text("AA:BB"), BackupValue.Text("Fit3"), BackupValue.Text("x"))),
                ),
                BackupTable(
                    "retired_table",
                    listOf("id"),
                    listOf(listOf(BackupValue.Integer(1))),
                ),
            ),
        )
        val plan = BackupRestore.planImport(snapshot, currentSchemaVersion = 2)
        assertEquals(1, plan.sourceSchemaVersion)
        val device = plan.tables.single()
        assertEquals("device", device.name)
        assertEquals(listOf("address", "name"), device.columns.map { it.name })
        assertEquals(
            listOf(listOf(BackupValue.Text("AA:BB"), BackupValue.Text("Fit3"))),
            device.rows,
        )
        assertEquals(listOf("retired_table"), plan.ignoredTables)
        assertEquals(mapOf("device" to listOf("removed_legacy_column")), plan.ignoredColumns)
    }

    @Test
    fun missingRequiredColumnAndNullPrimaryKeyAreRejected() {
        val missing = BackupSnapshot(
            BackupArchive.FORMAT_VERSION,
            1,
            "1.0",
            0L,
            listOf(
                BackupTable(
                    "app_setting",
                    listOf("key"),
                    listOf(listOf(BackupValue.Text("theme_mode"))),
                ),
            ),
        )
        assertFailsWith<IncompatibleBackupException> { BackupRestore.planImport(missing) }

        val nullKey = BackupSnapshot(
            BackupArchive.FORMAT_VERSION,
            1,
            "1.0",
            0L,
            listOf(
                BackupTable(
                    "app_setting",
                    listOf("key", "value"),
                    listOf(listOf(BackupValue.NullValue, BackupValue.Text("dark"))),
                ),
            ),
        )
        assertFailsWith<IncompatibleBackupException> { BackupRestore.planImport(nullKey) }
    }

    @Test
    fun malformedArchiveIsRejected() {
        assertFailsWith<BackupFormatException> {
            BackupArchive.decode("not a zip".encodeToByteArray())
        }
        val missingDatabase = ZipArchive.write(
            listOf(ZipArchive.Entry(BackupArchive.MANIFEST_PATH, "{}".encodeToByteArray())),
        )
        assertFailsWith<BackupFormatException> { BackupArchive.decode(missingDatabase) }
    }
}
