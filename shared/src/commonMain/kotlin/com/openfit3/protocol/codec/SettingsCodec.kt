package com.openfit3.protocol.codec

import com.openfit3.protocol.core.SaMessageCodec

/** Full Settings service 11. Packet ids/parameters follow the official Fit3 plugin. */
object SettingsCodec {
    const val MSG_RTC = 0
    const val MSG_LANGUAGE = 1
    const val MSG_BATTERY = 2
    const val MSG_VIBRATION = 3
    const val MSG_BRIGHTNESS = 5
    const val MSG_DISPLAY = 6
    const val MSG_DISPLAY_LIST = 7
    const val MSG_ADVANCED = 8
    const val MSG_MODES = 9
    const val MSG_TIMEOUT = 10
    const val MSG_SLEEP_MODE_NOW = 11
    const val MSG_THEATRE_MODE_NOW = 13
    const val MSG_FULL_SETTINGS = 32
    const val MSG_RESET = 33
    const val MSG_WRIST_DETECTION = 35
    const val MSG_DND = 36
    const val MSG_PRESS_HOLD = 38
    const val MSG_STATUS_INDICATOR = 39
    const val MSG_RESTART = 43

    const val P_VIBRATION_INTENSITY = 2
    /** Watch broadcasts vibration mode as parameter 0 (`03 00 <0|1>`). */
    const val P_VIBRATION_ENABLED = 0
    const val P_BRIGHTNESS = 7
    const val P_AUTO_BRIGHTNESS = 8
    const val P_AOD = 9
    const val P_RAISE_WAKE = 10
    const val P_TOUCH_WAKE = 11
    const val P_AUTO_MEDIA = 12
    const val P_TIMEOUT = 14
    const val P_SHOW_LAST_APP = 15
    const val P_DISCONNECT_ALERT = 16
    const val P_DOUBLE_PRESS = 17
    const val P_STATUS_INDICATOR = 18
    const val P_SYNC_SLEEP_MODE = 19
    const val P_WRIST_INFO = 20
    const val P_BUTTON_POSITION = 21
    const val P_SLEEP_MODE_ON = 22
    const val P_THEATRE_MODE_ON = 27

    const val DEFAULT_LOCALE_ID = 13 // English

    data class State(
        val brightness: Int? = null,
        val autoBrightness: Boolean? = null,
        val alwaysOnDisplay: Boolean? = null,
        val raiseToWake: Boolean? = null,
        val touchToWake: Boolean? = null,
        val autoMediaControl: Boolean? = null,
        val timeoutSeconds: Int? = null,
        val doublePressAction: Int? = null,
        val statusIndicator: Int? = null,
        val vibrationIntensity: Int? = null,
        val sleepMode: Boolean? = null,
        val syncSleepMode: Boolean? = null,
        val theatreMode: Boolean? = null,
        val rightWrist: Boolean? = null,
        val buttonOnRight: Boolean? = null,
    )

    val fullSettingsRequest = SaMessageCodec.fixedRequest(MSG_FULL_SETTINGS)

    fun setAutoBrightness(enabled: Boolean): ByteArray = displayBool(P_AUTO_BRIGHTNESS, enabled)
    fun setAlwaysOnDisplay(enabled: Boolean): ByteArray = displayBool(P_AOD, enabled)
    fun setRaiseToWake(enabled: Boolean): ByteArray = displayBool(P_RAISE_WAKE, enabled)
    fun setTouchToWake(enabled: Boolean): ByteArray = displayBool(P_TOUCH_WAKE, enabled)
    fun setAutoMediaControl(enabled: Boolean): ByteArray = displayBool(P_AUTO_MEDIA, enabled)
    fun setRightWrist(enabled: Boolean): ByteArray =
        SaMessageCodec.fixedRequest(MSG_TIMEOUT, SaMessageCodec.boolParam(P_WRIST_INFO, enabled))
    fun setButtonOnRight(enabled: Boolean): ByteArray =
        SaMessageCodec.fixedRequest(MSG_TIMEOUT, SaMessageCodec.boolParam(P_BUTTON_POSITION, enabled))
    fun setSleepMode(enabled: Boolean): ByteArray =
        SaMessageCodec.fixedResponse(MSG_SLEEP_MODE_NOW, SaMessageCodec.boolParam(P_SLEEP_MODE_ON, enabled))
    fun setTheatreMode(enabled: Boolean): ByteArray =
        SaMessageCodec.fixedResponse(MSG_THEATRE_MODE_NOW, SaMessageCodec.boolParam(P_THEATRE_MODE_ON, enabled))

    private fun displayBool(param: Int, enabled: Boolean): ByteArray =
        SaMessageCodec.fixedRequest(MSG_DISPLAY, SaMessageCodec.boolParam(param, enabled))

    fun setVibrationIntensity(enabled: Boolean): ByteArray =
        SaMessageCodec.fixedRequest(MSG_VIBRATION, SaMessageCodec.boolParam(P_VIBRATION_INTENSITY, enabled))

    /** Parses the watch-initiated Sleep mode request: fixed request id 11, param 22 = 0/1. */
    fun parseSleepModeRequest(message: ByteArray): Boolean? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            header.type != SaMessageCodec.TYPE_REQUEST ||
            header.id != MSG_SLEEP_MODE_NOW ||
            message.size != 3 ||
            (message[1].toInt() and 0xff) != P_SLEEP_MODE_ON
        ) return null
        return when (message[2].toInt() and 0xff) {
            0 -> false
            1 -> true
            else -> null
        }
    }

    /** Parses an outgoing Sleep mode packet built by [setSleepMode]. */
    fun parseSleepModeSetting(message: ByteArray): Boolean? {
        val header = SaMessageCodec.parseHeader(message) ?: return null
        if (header.format != SaMessageCodec.FORMAT_FIXED ||
            header.id != MSG_SLEEP_MODE_NOW ||
            message.size != 3 ||
            (message[1].toInt() and 0xff) != P_SLEEP_MODE_ON
        ) return null
        return when (message[2].toInt() and 0xff) {
            0 -> false
            1 -> true
            else -> null
        }
    }

    fun merge(old: State, message: ByteArray): State {
        val h = SaMessageCodec.parseHeader(message) ?: return old
        // The watch broadcasts setting changes with the same fixed-request layout the phone
        // uses for writes; responses carry full/single-setting state as well.
        fun bool(v: Int) = v != 0
        return when (h.id) {
            MSG_FULL_SETTINGS -> {
                val p = parseFullSettings(message)
                old.copy(
                    brightness = p[P_BRIGHTNESS] ?: old.brightness,
                    autoBrightness = p[P_AUTO_BRIGHTNESS]?.let(::bool) ?: old.autoBrightness,
                    alwaysOnDisplay = p[P_AOD]?.let(::bool) ?: old.alwaysOnDisplay,
                    raiseToWake = p[P_RAISE_WAKE]?.let(::bool) ?: old.raiseToWake,
                    touchToWake = p[P_TOUCH_WAKE]?.let(::bool) ?: old.touchToWake,
                    autoMediaControl = p[P_AUTO_MEDIA]?.let(::bool) ?: old.autoMediaControl,
                    timeoutSeconds = p[P_TIMEOUT] ?: old.timeoutSeconds,
                    doublePressAction = p[P_DOUBLE_PRESS] ?: old.doublePressAction,
                    statusIndicator = p[P_STATUS_INDICATOR] ?: old.statusIndicator,
                    // Full settings exposes vibration as field 3 in captured firmware.
                    vibrationIntensity = p[3] ?: p[P_VIBRATION_INTENSITY]
                        ?: old.vibrationIntensity,
                    syncSleepMode = p[P_SYNC_SLEEP_MODE]?.let(::bool) ?: old.syncSleepMode,
                    rightWrist = p[P_WRIST_INFO]?.let(::bool) ?: old.rightWrist,
                    buttonOnRight = p[P_BUTTON_POSITION]?.let(::bool) ?: old.buttonOnRight,
                )
            }
            MSG_BRIGHTNESS -> byteParam(message, P_BRIGHTNESS)?.let { old.copy(brightness = it) } ?: old
            MSG_DISPLAY -> {
                val params = SaMessageCodec.byteParams(message, setOf(
                    P_AUTO_BRIGHTNESS, P_AOD, P_RAISE_WAKE, P_TOUCH_WAKE, P_AUTO_MEDIA,
                )).toMap()
                old.copy(
                    autoBrightness = params[P_AUTO_BRIGHTNESS]?.let(::bool) ?: old.autoBrightness,
                    alwaysOnDisplay = params[P_AOD]?.let(::bool) ?: old.alwaysOnDisplay,
                    raiseToWake = params[P_RAISE_WAKE]?.let(::bool) ?: old.raiseToWake,
                    touchToWake = params[P_TOUCH_WAKE]?.let(::bool) ?: old.touchToWake,
                    autoMediaControl = params[P_AUTO_MEDIA]?.let(::bool) ?: old.autoMediaControl,
                )
            }
            MSG_VIBRATION -> {
                val intensity = byteParam(message, P_VIBRATION_INTENSITY)
                val broadcast = byteParam(message, P_VIBRATION_ENABLED)
                val normalized = intensity ?: broadcast?.let { if (it == 0) 1 else 0 }
                normalized?.let { old.copy(vibrationIntensity = it) } ?: old
            }
            MSG_DISPLAY_LIST -> byteParam(message, P_TIMEOUT)?.let {
                old.copy(timeoutSeconds = it)
            } ?: old
            MSG_ADVANCED -> old.copy(
                doublePressAction = byteParam(message, P_DOUBLE_PRESS) ?: old.doublePressAction,
                statusIndicator = byteParam(message, P_STATUS_INDICATOR) ?: old.statusIndicator,
            )
            MSG_TIMEOUT -> {
                val params = SaMessageCodec.byteParams(message,
                    setOf(P_WRIST_INFO, P_BUTTON_POSITION)).toMap()
                old.copy(
                    rightWrist = params[P_WRIST_INFO]?.let(::bool) ?: old.rightWrist,
                    buttonOnRight = params[P_BUTTON_POSITION]?.let(::bool) ?: old.buttonOnRight,
                )
            }
            MSG_SLEEP_MODE_NOW -> byteParam(message, P_SLEEP_MODE_ON)?.let {
                old.copy(sleepMode = bool(it))
            } ?: old
            MSG_THEATRE_MODE_NOW -> byteParam(message, P_THEATRE_MODE_ON)?.let {
                old.copy(theatreMode = bool(it))
            } ?: old
            else -> old
        }
    }

    /** Optimistically applies an outgoing settings request so the UI reflects the toggle at once. */
    fun applyRequest(old: State, message: ByteArray): State {
        val h = SaMessageCodec.parseHeader(message) ?: return old
        fun bool(v: Int) = v != 0
        return when (h.id) {
            MSG_BRIGHTNESS -> byteParam(message, P_BRIGHTNESS)?.let { old.copy(brightness = it) } ?: old
            MSG_DISPLAY -> {
                val params = SaMessageCodec.byteParams(message, setOf(
                    P_AUTO_BRIGHTNESS, P_AOD, P_RAISE_WAKE, P_TOUCH_WAKE, P_AUTO_MEDIA,
                )).toMap()
                old.copy(
                    autoBrightness = params[P_AUTO_BRIGHTNESS]?.let(::bool) ?: old.autoBrightness,
                    alwaysOnDisplay = params[P_AOD]?.let(::bool) ?: old.alwaysOnDisplay,
                    raiseToWake = params[P_RAISE_WAKE]?.let(::bool) ?: old.raiseToWake,
                    touchToWake = params[P_TOUCH_WAKE]?.let(::bool) ?: old.touchToWake,
                    autoMediaControl = params[P_AUTO_MEDIA]?.let(::bool) ?: old.autoMediaControl,
                )
            }
            MSG_TIMEOUT -> {
                val params = SaMessageCodec.byteParams(message,
                    setOf(P_WRIST_INFO, P_BUTTON_POSITION)).toMap()
                old.copy(
                    rightWrist = params[P_WRIST_INFO]?.let(::bool) ?: old.rightWrist,
                    buttonOnRight = params[P_BUTTON_POSITION]?.let(::bool) ?: old.buttonOnRight,
                )
            }
            MSG_SLEEP_MODE_NOW -> byteParam(message, P_SLEEP_MODE_ON)?.let {
                old.copy(sleepMode = bool(it))
            } ?: old
            MSG_THEATRE_MODE_NOW -> byteParam(message, P_THEATRE_MODE_ON)?.let {
                old.copy(theatreMode = bool(it))
            } ?: old
            MSG_VIBRATION -> {
                val intensity = byteParam(message, P_VIBRATION_INTENSITY)
                val broadcast = byteParam(message, P_VIBRATION_ENABLED)
                val normalized = intensity ?: broadcast?.let { if (it == 0) 1 else 0 }
                normalized?.let { old.copy(vibrationIntensity = it) } ?: old
            }
            MSG_DISPLAY_LIST -> byteParam(message, P_TIMEOUT)?.let {
                old.copy(timeoutSeconds = it)
            } ?: old
            MSG_ADVANCED -> old.copy(
                doublePressAction = byteParam(message, P_DOUBLE_PRESS) ?: old.doublePressAction,
                statusIndicator = byteParam(message, P_STATUS_INDICATOR) ?: old.statusIndicator,
            )
            else -> old
        }
    }

    private fun byteParam(message: ByteArray, id: Int): Int? =
        SaMessageCodec.byteParams(message, setOf(id)).lastOrNull { it.first == id }?.second

    private val FULL_SETTINGS_SHORT_PARAMS = setOf(5, 6, 14, 15, 16, 17, 18)

    private fun parseFullSettings(message: ByteArray): Map<Int, Int> {
        if (message.size < 2) return emptyMap()
        val count = message[1].toInt() and 0xff
        if (count !in 1..64) return emptyMap()
        val out = linkedMapOf<Int, Int>()
        var i = 2
        for (index in 0 until count) {
            if (i >= message.size) break
            val id = message[i++].toInt() and 0xff
            val value = if (id in FULL_SETTINGS_SHORT_PARAMS) {
                if (i + 1 >= message.size) break
                val v = SaMessageCodec.readLeShort(message, i) ?: break
                i += 2
                v
            } else {
                if (i >= message.size) break
                message[i++].toInt() and 0xff
            }
            out[id] = value
        }
        return out
    }
}
