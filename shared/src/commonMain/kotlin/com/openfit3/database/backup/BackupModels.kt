package com.openfit3.database.backup

open class BackupException(message: String) : Exception(message)

class BackupFormatException(message: String) : BackupException(message)

class UnsupportedBackupVersionException(
    val schemaVersion: Int,
    val supportedVersion: Int,
) : BackupException(
    "Backup schema version $schemaVersion is newer than supported version $supportedVersion; downgrading is not supported",
)

class IncompatibleBackupException(message: String) : BackupException(message)

sealed interface BackupValue {
    data class Integer(val value: Long) : BackupValue
    data class Real(val value: Double) : BackupValue
    data class Text(val value: String) : BackupValue
    data object NullValue : BackupValue
}

data class BackupTable(
    val name: String,
    val columns: List<String>,
    val rows: List<List<BackupValue>>,
)

data class BackupSnapshot(
    val formatVersion: Int,
    val schemaVersion: Int,
    val appVersion: String,
    val exportedAtMillis: Long,
    val tables: List<BackupTable>,
)
