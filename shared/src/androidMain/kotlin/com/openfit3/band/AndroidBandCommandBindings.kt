package com.openfit3.band

import com.openfit3.bluetooth.getFit3Controller
import com.openfit3.protocol.codec.SettingsCodec

private object AndroidBandCommandBindings : BandCommandBindings {
    override fun sendPacket(packet: ByteArray) {
        SettingsCodec.parseSleepModeSetting(packet)?.let { enabled ->
            Thread(
                { getBandPhoneModeSync().setBedtimeEnabled(enabled) },
                "OpenFit3-PhoneBedtime",
            ).start()
        }
        getFit3Controller().sendSettings(packet)
    }

    override fun applySetting(setting: BandSetting, enabled: Boolean) {
        sendPacket(setting.packet(enabled))
    }

    override fun setSleepMode(enabled: Boolean) {
        sendPacket(SettingsCodec.setSleepMode(enabled))
    }

    override fun setDndState(enabled: Boolean) {
        getFit3Controller().postDndState(enabled)
    }

    override fun setNotificationMutePhoneNotifications(enabled: Boolean) {
        getFit3Controller().postNotificationMutePhoneNotifications(enabled)
    }

    override fun setNotificationScreenOffOnly(enabled: Boolean) {
        getFit3Controller().postNotificationScreenOffOnly(enabled)
    }

    override fun syncQuickMessages(
        quickResponses: List<String>,
        callRejectMessages: List<String>,
    ) {
        getFit3Controller().syncQuickMessages(quickResponses, callRejectMessages)
    }

    override fun syncTime() {
        getFit3Controller().syncTime()
    }

    override fun syncWatchFaces() {
        getFit3Controller().syncWatchFaces()
    }

    override fun setCurrentWatchFace(faceId: Int, sampler: Int) {
        getFit3Controller().setCurrentWatchFace(faceId, sampler)
    }

    override fun deleteWatchFace(faceId: Int, sampler: Int) {
        getFit3Controller().deleteWatchFace(faceId, sampler)
    }

    override fun installWatchFaceFromFile(faceId: Int, sampler: Int, filePath: String) {
        getFit3Controller().installWatchFaceFromFile(faceId, sampler, filePath)
    }

    override fun reorderWatchFaces(orderedFaces: List<com.openfit3.protocol.codec.WatchFaceCodec.FaceRef>) {
        getFit3Controller().reorderWatchFaces(orderedFaces)
    }
}

actual fun getBandCommandBindings(): BandCommandBindings = AndroidBandCommandBindings
