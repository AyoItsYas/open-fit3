package com.openfit3.band

import com.openfit3.platform.SettingsStorage
import com.openfit3.protocol.codec.SettingsCodec

/** Persistence and pure ordering helpers for the home-screen quick-setting tiles. */
object BandSettingsStore {
    const val KEY_QUICK_SETTINGS = "quick_settings"

    fun loadQuickTiles(storage: SettingsStorage): List<BandQuickTile> =
        BandQuickTile.parseStored(storage.getString(KEY_QUICK_SETTINGS))

    fun saveQuickTiles(storage: SettingsStorage, tiles: List<BandQuickTile>) {
        storage.putString(KEY_QUICK_SETTINGS, BandQuickTile.serialize(tiles))
    }

    fun loadQuickSettings(storage: SettingsStorage): List<BandSetting> =
        BandSetting.parseStored(storage.getString(KEY_QUICK_SETTINGS))

    fun saveQuickSettings(storage: SettingsStorage, settings: List<BandSetting>) {
        storage.putString(KEY_QUICK_SETTINGS, BandSetting.serialize(settings))
    }

    fun applySetting(setting: BandSetting, enabled: Boolean): ByteArray =
        setting.packet(enabled)

    fun togglePacket(setting: BandSetting, settings: SettingsCodec.State): ByteArray =
        setting.packet(!setting.isEnabled(settings))

    /** Moves a tile to [toIndex], clamping out-of-range positions safely. */
    fun moveQuickTile(
        tiles: List<BandQuickTile>,
        fromIndex: Int,
        toIndex: Int,
    ): List<BandQuickTile> {
        if (fromIndex !in tiles.indices) return tiles
        val target = toIndex.coerceIn(tiles.indices)
        if (fromIndex == target) return tiles
        return tiles.toMutableList().apply { add(target, removeAt(fromIndex)) }
    }

    fun addQuickTile(tiles: List<BandQuickTile>, tile: BandQuickTile): List<BandQuickTile> =
        if (tile in tiles) tiles else tiles + tile

    fun removeQuickTile(tiles: List<BandQuickTile>, tile: BandQuickTile): List<BandQuickTile> =
        tiles.filterNot { it == tile }
}
