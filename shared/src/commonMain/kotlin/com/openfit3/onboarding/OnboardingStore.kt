package com.openfit3.onboarding
import com.openfit3.platform.SettingsStorage

const val KEY_ONBOARDING_COMPLETE = "onboarding_complete"
const val KEY_ONBOARDING_RIGHT_WRIST = "onboarding_right_wrist"
const val KEY_ONBOARDING_BUTTON_ON_RIGHT = "onboarding_button_on_right"

fun isOnboardingComplete(storage: SettingsStorage): Boolean =
    storage.getString(KEY_ONBOARDING_COMPLETE) == "true"
