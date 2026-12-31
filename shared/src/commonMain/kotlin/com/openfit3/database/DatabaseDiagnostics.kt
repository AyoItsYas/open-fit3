package com.openfit3.database

data class DataMetrics(
    val schemaVersion: Int,
    val tableCounts: Map<String, Int>,
) {
    val totalRows: Int get() = tableCounts.values.sum()
    val populatedTables: Int get() = tableCounts.count { it.value > 0 }
    val populatedTableCounts: Map<String, Int>
        get() = tableCounts.filterValues { it > 0 }
}

fun loadDataMetrics(): DataMetrics? = runCatching {
    val database = getOpenFitDatabase()
    DataMetrics(
        schemaVersion = database.schemaVersion,
        tableCounts = database.tableRowCounts(),
    )
}.getOrNull()

fun formatByteCount(bytes: Int): String = when {
    bytes >= 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "$bytes B"
}
