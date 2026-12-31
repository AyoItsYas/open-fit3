package com.openfit3.widget

import android.content.Context

/** Stores the selected tile types for each master widget instance. */
object MasterWidgetPreferences {
    private const val PREFS_NAME = "openfit_master_widget"
    private const val KEY_PREFIX = "tiles_"
    private const val KEY_CYCLE_PREFIX = "cycle_minutes_"
    const val DEFAULT_CYCLE_MINUTES = 5
    const val MIN_CYCLE_MINUTES = 1
    const val MAX_CYCLE_MINUTES = 1440

    fun selectedTypes(context: Context, appWidgetId: Int): List<HealthWidgetType> {
        val stored = prefs(context)
            .getString(KEY_PREFIX + appWidgetId, null)
        if (stored == null) return HealthWidgetType.entries
        val names = stored.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val selected = HealthWidgetType.entries.filter { it.name in names }
        return selected.ifEmpty { listOf(HealthWidgetType.STEPS) }
    }

    fun saveSelectedTypes(context: Context, appWidgetId: Int, types: Collection<HealthWidgetType>) {
        val value = types.map { it.name }.joinToString(",")
        prefs(context).edit()
            .putString(KEY_PREFIX + appWidgetId, value)
            .apply()
    }

    fun cycleMinutes(context: Context, appWidgetId: Int): Int =
        prefs(context)
            .getInt(KEY_CYCLE_PREFIX + appWidgetId, DEFAULT_CYCLE_MINUTES)
            .coerceIn(MIN_CYCLE_MINUTES, MAX_CYCLE_MINUTES)

    fun saveCycleMinutes(context: Context, appWidgetId: Int, minutes: Int) {
        prefs(context).edit()
            .putInt(
                KEY_CYCLE_PREFIX + appWidgetId,
                minutes.coerceIn(MIN_CYCLE_MINUTES, MAX_CYCLE_MINUTES),
            )
            .apply()
    }

    fun clear(context: Context, appWidgetId: Int) {
        prefs(context).edit()
            .remove(KEY_PREFIX + appWidgetId)
            .remove(KEY_CYCLE_PREFIX + appWidgetId)
            .apply()
    }

    private fun prefs(context: Context) = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
