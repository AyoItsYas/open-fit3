package com.openfit3.health

/** Current time and local offset, provided by the platform for DB-to-UI mapping. */
expect fun currentEpochMillis(): Long

expect fun currentZoneOffsetMillis(epochMillis: Long): Int
