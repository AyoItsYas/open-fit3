package com.openfit3.ui.theme

enum class ThemeMode(val label: String, val storageValue: String) {
    Auto("Auto", "auto"),
    Light("Light", "light"),
    Dark("Dark", "dark");

    companion object {
        fun fromStorage(value: String?): ThemeMode =
            entries.firstOrNull { it.storageValue == value } ?: Auto
    }
}
