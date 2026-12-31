package com.openfit3.protocol.core

internal fun localEpochDay(epochMillis: Long, zoneOffsetMillis: Int): Long {
    val shifted = epochMillis + zoneOffsetMillis
    var day = shifted / 86_400_000L
    if (shifted < 0 && shifted % 86_400_000L != 0L) day--
    return day
}

internal fun localMillisOfDay(epochMillis: Long, zoneOffsetMillis: Int): Long {
    val shifted = epochMillis + zoneOffsetMillis
    val mod = shifted % 86_400_000L
    return if (mod < 0) mod + 86_400_000L else mod
}
