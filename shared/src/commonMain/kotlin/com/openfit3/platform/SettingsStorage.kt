package com.openfit3.platform

/**
 * Minimal key-value storage for app preferences.
 */
interface SettingsStorage {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
}

expect fun getSettingsStorage(): SettingsStorage
