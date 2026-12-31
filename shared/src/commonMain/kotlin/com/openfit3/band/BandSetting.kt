package com.openfit3.band

import com.openfit3.protocol.codec.SettingsCodec

/** UI grouping for band setting rows. */
enum class BandSettingGroup(
    val title: String,
) {
    DISPLAY("Display"),
    GENERAL("General"),
}

/** Band settings that can be pinned as quick-setting tiles on the home screen. */
enum class BandSetting(
    val label: String,
    val description: String,
    val group: BandSettingGroup,
) {
    AUTO_BRIGHTNESS(
        "Auto Brightness",
        "Adjust screen brightness automatically",
        BandSettingGroup.DISPLAY,
    ),
    ALWAYS_ON_DISPLAY(
        "Always-On Display",
        "Keep the time visible while idle",
        BandSettingGroup.DISPLAY,
    ),
    RAISE_TO_WAKE(
        "Raise to Wake",
        "Wake the screen when raising your wrist",
        BandSettingGroup.DISPLAY,
    ),
    SLEEP_MODE(
        "Sleep Mode",
        "Turn on sleep mode now",
        BandSettingGroup.GENERAL,
    ),
    TOUCH_TO_WAKE(
        "Touch to Wake",
        "Wake the screen by tapping it",
        BandSettingGroup.DISPLAY,
    ),
    AUTO_MEDIA_CONTROL(
        "Auto Media Control",
        "Show media controls when playing media",
        BandSettingGroup.DISPLAY,
    ),
    VIBRATION(
        "Vibration",
        "Vibrate for alerts and interactions",
        BandSettingGroup.GENERAL,
    ),
    THEATRE_MODE(
        "Theatre Mode",
        "Silence alerts and dim the screen now",
        BandSettingGroup.GENERAL,
    ),
    RIGHT_WRIST(
        "Wear on Right Wrist",
        "Flip the screen for right-wrist use",
        BandSettingGroup.GENERAL,
    ),
    BUTTON_ON_RIGHT(
        "Button on Right",
        "Swap the on-screen button side",
        BandSettingGroup.GENERAL,
    );

    fun isEnabled(settings: SettingsCodec.State): Boolean = when (this) {
        AUTO_BRIGHTNESS -> settings.autoBrightness == true
        ALWAYS_ON_DISPLAY -> settings.alwaysOnDisplay == true
        RAISE_TO_WAKE -> settings.raiseToWake == true
        SLEEP_MODE -> settings.sleepMode == true
        TOUCH_TO_WAKE -> settings.touchToWake == true
        AUTO_MEDIA_CONTROL -> settings.autoMediaControl == true
        VIBRATION -> (settings.vibrationIntensity ?: 0) != 0
        THEATRE_MODE -> settings.theatreMode == true
        RIGHT_WRIST -> settings.rightWrist == true
        BUTTON_ON_RIGHT -> settings.buttonOnRight == true
    }

    fun packet(enabled: Boolean): ByteArray = when (this) {
        AUTO_BRIGHTNESS -> SettingsCodec.setAutoBrightness(enabled)
        ALWAYS_ON_DISPLAY -> SettingsCodec.setAlwaysOnDisplay(enabled)
        RAISE_TO_WAKE -> SettingsCodec.setRaiseToWake(enabled)
        SLEEP_MODE -> SettingsCodec.setSleepMode(enabled)
        TOUCH_TO_WAKE -> SettingsCodec.setTouchToWake(enabled)
        AUTO_MEDIA_CONTROL -> SettingsCodec.setAutoMediaControl(enabled)
        VIBRATION -> SettingsCodec.setVibrationIntensity(enabled)
        THEATRE_MODE -> SettingsCodec.setTheatreMode(enabled)
        RIGHT_WRIST -> SettingsCodec.setRightWrist(enabled)
        BUTTON_ON_RIGHT -> SettingsCodec.setButtonOnRight(enabled)
    }

    companion object {
        val DEFAULT_QUICK_SETTINGS = listOf(
            AUTO_BRIGHTNESS,
            ALWAYS_ON_DISPLAY,
            RAISE_TO_WAKE,
            SLEEP_MODE,
        )

        fun inGroup(group: BandSettingGroup): List<BandSetting> =
            entries.filter { it.group == group }

        fun parseStored(value: String?): List<BandSetting> {
            if (value == null) return DEFAULT_QUICK_SETTINGS
            return value.split(',')
                .mapNotNull { name -> entries.firstOrNull { it.name == name } }
                .distinct()
        }

        fun serialize(settings: List<BandSetting>): String =
            settings.joinToString(",") { it.name }
    }
}
