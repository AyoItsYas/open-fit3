package com.openfit3.ui.format

import com.openfit3.health.HealthCalendar

/**
 * Formats local [minutes] from midnight using the current device locale and 24-hour clock
 * preference, for example "6 AM", "6:30 PM", or "18:00".
 *
 * When [compact] is true, on-the-hour 12-hour labels omit the minutes ("6 AM"). Values
 * outside 0..1439 wrap to the previous/next day.
 */
expect fun formatTimeOfDay(minutes: Int, compact: Boolean = true): String


/** Formats absolute timeline minutes as a clock label such as "9 PM", "6:30 PM", or "21:00". */
fun formatClockTime(minutes: Int): String = formatTimeOfDay(minutes)

/** Formats a minute duration such as 105 as "1h 45m". */
fun formatDuration(minutes: Int): String {
    if (minutes <= 0) return "0m"
    val hours = minutes / 60
    val remainder = minutes % 60
    return when {
        hours > 0 && remainder > 0 -> "${hours}h ${remainder}m"
        hours > 0 -> "${hours}h"
        else -> "${remainder}m"
    }
}

private const val MILLIS_PER_DAY = 86_400_000L

/** Formats a local epoch-millis timestamp as a clock time, e.g. "9:05 PM" / "21:05". */
fun formatLocalTimeOfDay(millis: Long, zoneOffsetMillis: Int): String {
    val millisIntoDay = ((millis + zoneOffsetMillis) % MILLIS_PER_DAY + MILLIS_PER_DAY) % MILLIS_PER_DAY
    return formatClockTime((millisIntoDay / 60_000L).toInt())
}

/** Formats a local timestamp relative to [nowMillis] as Today / Yesterday / N days ago. */
fun formatRelativeDayLabel(millis: Long, nowMillis: Long, zoneOffsetMillis: Int): String {
    val day = HealthCalendar.localDay(millis, zoneOffsetMillis)
    val today = HealthCalendar.localDay(nowMillis, zoneOffsetMillis)
    return when {
        day == today -> "Today"
        day == today - 1 -> "Yesterday"
        day > today -> "Upcoming"
        else -> "${today - day} days ago"
    }
}

fun formatSignalStrengthLabel(rssi: Int): String = when {
    rssi >= -55 -> "Excellent"
    rssi >= -67 -> "Good"
    rssi >= -78 -> "Fair"
    else -> "Weak"
}

/** Formats the watch overview's last-sync timestamp relative to [nowMillis]. */
fun formatSyncTimestamp(
    lastSyncMillis: Long?,
    nowMillis: Long,
    zoneOffsetMillis: Int,
): String {
    if (lastSyncMillis == null) return "—"
    val localMillis = lastSyncMillis + zoneOffsetMillis
    val localNowMillis = nowMillis + zoneOffsetMillis
    val day = HealthCalendar.floorDiv(localMillis, MILLIS_PER_DAY)
    val nowDay = HealthCalendar.floorDiv(localNowMillis, MILLIS_PER_DAY)
    val millisIntoDay = localMillis - day * MILLIS_PER_DAY
    val secondsIntoDay = (millisIntoDay / 1000L).toInt()
    val hour = secondsIntoDay / 3600
    val minute = (secondsIntoDay % 3600) / 60
    val time = "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

    return when {
        day == nowDay -> "Today, $time"
        day == nowDay - 1 -> "Yesterday, $time"
        else -> {
            val (year, month, dayOfMonth) = HealthCalendar.civilDateFromDays(day)
            val date = "$dayOfMonth ${HealthCalendar.monthLabels[month - 1]}"
            val yearSuffix = if (year != HealthCalendar.civilDateFromDays(nowDay).first) " $year" else ""
            "$date$yearSuffix, $time"
        }
    }
}

/** Short lowercase 12-hour clock label for accessibility text, e.g. "2:05pm". */
fun formatCompactMinuteOfDay(minutes: Int): String {
    val normalized = ((minutes % 1440) + 1440) % 1440
    val hour24 = normalized / 60
    val minute = normalized % 60
    val suffix = if (hour24 < 12) "am" else "pm"
    val hour12 = (hour24 % 12).let { if (it == 0) 12 else it }
    return if (minute == 0) {
        "${hour12}$suffix"
    } else {
        "${hour12}:${minute.toString().padStart(2, '0')}$suffix"
    }
}

private val ShortWeekdayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
private val FullWeekdayNames = listOf(
    "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday",
)

/** Formats a 0-based weekday index (Monday = 0) as a short or full English weekday name. */
fun formatWeekdayName(dayIndex: Int, short: Boolean = true): String {
    val labels = if (short) ShortWeekdayNames else FullWeekdayNames
    return labels.getOrElse(dayIndex) { "" }
}
