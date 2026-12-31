package com.openfit3.ui.format

import com.openfit3.protocol.codec.SleepCodec

/** Display names for persisted Samsung sleep stage kinds. */
fun formatSleepStageName(kind: Int): String = when (kind) {
    SleepCodec.AWAKE -> "Awake"
    SleepCodec.REM -> "REM"
    SleepCodec.LIGHT -> "Light"
    SleepCodec.DEEP -> "Deep"
    else -> "Unknown"
}
