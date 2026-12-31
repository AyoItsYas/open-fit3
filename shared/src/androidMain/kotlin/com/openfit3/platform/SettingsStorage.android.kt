package com.openfit3.platform

import android.content.Context

private const val PREFS_NAME = "openfit3_settings"

private var appContext: Context? = null
private val fallbackStorage = mutableMapOf<String, String>()

/**
 * Must be called from the Android entry point before using persisted settings.
 * Falls back to an in-memory store when uninitialized (e.g. previews).
 */
fun initSettingsStorage(context: Context) {
    appContext = context.applicationContext
}

actual fun getSettingsStorage(): SettingsStorage = object : SettingsStorage {
    override fun getString(key: String): String? {
        val context = appContext ?: return fallbackStorage[key]
        return context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(key, null)
    }

    override fun putString(key: String, value: String) {
        val context = appContext
        if (context == null) {
            fallbackStorage[key] = value
            return
        }
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key, value)
            .apply()
    }
}
