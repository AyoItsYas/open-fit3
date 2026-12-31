package com.openfit3.health

import java.util.TimeZone

actual fun currentEpochMillis(): Long = System.currentTimeMillis()

actual fun currentZoneOffsetMillis(epochMillis: Long): Int =
    TimeZone.getDefault().getOffset(epochMillis)
