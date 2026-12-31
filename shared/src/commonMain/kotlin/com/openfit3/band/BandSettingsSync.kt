package com.openfit3.band

import com.openfit3.protocol.codec.SettingsCodec

/** Pure band-side helpers mapping settings packets and persisted rows to synchronized state. */
object BandSettingsSync {
    /** Applies a watch-initiated or response settings packet to the current band state. */
    fun applyWatchChange(
        current: SettingsCodec.State,
        packet: ByteArray,
    ): SettingsCodec.State = SettingsCodec.merge(current, packet)

    /** Applies a phone UI toggle to the current band state optimistically. */
    fun applyPhoneToggle(
        current: SettingsCodec.State,
        setting: BandSetting,
        enabled: Boolean,
    ): SettingsCodec.State = SettingsCodec.applyRequest(current, setting.packet(enabled))

    fun valueOf(setting: BandSetting, state: SettingsCodec.State): Boolean =
        setting.isEnabled(state)
}
