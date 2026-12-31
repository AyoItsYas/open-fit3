package com.openfit3.band

/**
 * Portable command surface for changing band state from any subsystem (UI, widgets,
 * notifications). Implementations connect these calls to the active band session.
 */
interface BandCommandBindings {
    fun sendPacket(packet: ByteArray)
    fun applySetting(setting: BandSetting, enabled: Boolean)
    fun setSleepMode(enabled: Boolean)
    fun setDndState(enabled: Boolean)
    fun setNotificationMutePhoneNotifications(enabled: Boolean)
    fun setNotificationScreenOffOnly(enabled: Boolean)
    fun syncQuickMessages(quickResponses: List<String>, callRejectMessages: List<String>)
    fun syncTime()
    fun syncWatchFaces()
    fun setCurrentWatchFace(faceId: Int, sampler: Int)
    fun deleteWatchFace(faceId: Int, sampler: Int)
    fun installWatchFaceFromFile(faceId: Int, sampler: Int, filePath: String)
    fun reorderWatchFaces(orderedFaces: List<com.openfit3.protocol.codec.WatchFaceCodec.FaceRef>)
}

/** Returns the app-wide band command bindings. */
expect fun getBandCommandBindings(): BandCommandBindings
