package com.openfit3.band

import com.openfit3.database.WatchSettingsRow
import com.openfit3.protocol.codec.SettingsCodec

/** Conversions between persisted watch settings rows and protocol settings state. */
object BandSettingsMapper {
    fun toState(row: WatchSettingsRow): SettingsCodec.State = SettingsCodec.State(
        brightness = row.brightness,
        autoBrightness = row.autoBrightness,
        alwaysOnDisplay = row.alwaysOnDisplay,
        raiseToWake = row.raiseToWake,
        touchToWake = row.touchToWake,
        autoMediaControl = row.autoMediaControl,
        timeoutSeconds = row.timeoutSeconds,
        doublePressAction = row.doublePressAction,
        statusIndicator = row.statusIndicator,
        vibrationIntensity = row.vibrationIntensity,
        sleepMode = row.sleepMode,
        syncSleepMode = row.syncSleepMode,
        theatreMode = row.theatreMode,
        rightWrist = row.rightWrist,
        buttonOnRight = row.buttonOnRight,
    )

    fun toRow(
        deviceAddress: String,
        updatedAtMs: Long,
        state: SettingsCodec.State,
    ): WatchSettingsRow = WatchSettingsRow(
        deviceAddress = deviceAddress,
        brightness = state.brightness,
        autoBrightness = state.autoBrightness,
        alwaysOnDisplay = state.alwaysOnDisplay,
        raiseToWake = state.raiseToWake,
        touchToWake = state.touchToWake,
        autoMediaControl = state.autoMediaControl,
        timeoutSeconds = state.timeoutSeconds,
        doublePressAction = state.doublePressAction,
        statusIndicator = state.statusIndicator,
        vibrationIntensity = state.vibrationIntensity,
        sleepMode = state.sleepMode,
        syncSleepMode = state.syncSleepMode,
        theatreMode = state.theatreMode,
        rightWrist = state.rightWrist,
        buttonOnRight = state.buttonOnRight,
        updatedAtMs = updatedAtMs,
    )
}
