package com.openfit3.ui.format

import android.content.Context
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

private const val MINUTES_PER_DAY = 1440
private const val MILLIS_PER_MINUTE = 60_000L

private var appContext: Context? = null

/**
 * Must be called from an Android entry point so the formatter can follow the system
 * 24-hour clock setting. Without it, formatting falls back to the locale's convention.
 */
fun initTimeFormat(context: Context) {
    appContext = context.applicationContext
}

actual fun formatTimeOfDay(minutes: Int, compact: Boolean): String {
    val normalized = ((minutes % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
    val locale = Locale.getDefault()
    val context = appContext
    return if (context != null) {
        val use24Hour = DateFormat.is24HourFormat(context)
        val minute = normalized % 60
        val skeleton = when {
            use24Hour -> "Hm"
            compact && minute == 0 -> "ha"
            else -> "hma"
        }
        val pattern = DateFormat.getBestDateTimePattern(locale, skeleton)
        formatWithIcuPattern(normalized, pattern, locale)
    } else {
        // Previews and host-side tests have no Android context; java.text still provides
        // locale-specific patterns and AM/PM markers.
        val formatter = java.text.DateFormat.getTimeInstance(
            java.text.DateFormat.SHORT,
            locale,
        ) as? SimpleDateFormat
        val pattern = formatter?.toPattern() ?: "HH:mm"
        formatWithJavaPattern(normalized, pattern, locale)
    }
}

private fun formatWithJavaPattern(minutes: Int, pattern: String, locale: Locale): String {
    val formatter = SimpleDateFormat(pattern, locale).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    return formatter.format(Date(minutes * MILLIS_PER_MINUTE))
}

private fun formatWithIcuPattern(minutes: Int, pattern: String, locale: Locale): String {
    val formatter = android.icu.text.SimpleDateFormat(pattern, locale).apply {
        timeZone = android.icu.util.TimeZone.getTimeZone("UTC")
    }
    return formatter.format(Date(minutes * MILLIS_PER_MINUTE))
}
