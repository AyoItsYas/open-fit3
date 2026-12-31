package com.openfit3.health

import com.openfit3.protocol.core.localEpochDay
import com.openfit3.protocol.core.localMillisOfDay

/** General calendar and local-time helpers for health aggregation and summaries. */
object HealthCalendar {
    const val MINUTES_PER_DAY = 1440

    val weekdayLabels = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val monthLabels = listOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
    )

    fun normalizeHour(hour: Int): Int = ((hour % 24) + 24) % 24

    fun normalizeMinutes(minutes: Int): Int =
        ((minutes % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY

    fun weekStart(epochDay: Long): Long =
        epochDay - floorMod(epochDay + 3, 7)

    fun monthIndex(epochDay: Long): Long {
        val (year, month, _) = civilDateFromDays(epochDay)
        return year.toLong() * 12L + (month - 1)
    }

    fun formatDateLabel(epochDay: Long, currentYear: Int): String {
        val (year, month, day) = civilDateFromDays(epochDay)
        val base = "${monthLabels[month - 1]} $day"
        return if (year == currentYear) base else "$base '${twoDigitYear(year)}"
    }

    fun formatMonthLabel(monthIndex: Long): String {
        val year = floorDiv(monthIndex, 12L)
        val month = floorMod(monthIndex, 12)
        return "${monthLabels[month.toInt()]} '${twoDigitYear(year.toInt())}"
    }

    fun twoDigitYear(year: Int): String =
        floorMod(year.toLong(), 100).toString().padStart(2, '0')

    fun floorDiv(value: Long, divisor: Long): Long {
        var result = value / divisor
        if ((value xor divisor) < 0 && value % divisor != 0L) result--
        return result
    }

    fun floorMod(value: Long, divisor: Int): Long {
        val d = divisor.toLong()
        return ((value % d) + d) % d
    }

    fun civilDateFromDays(epochDay: Long): Triple<Int, Int, Int> {
        val z = epochDay + 719468L
        val era = (if (z >= 0) z else z - 146096L) / 146097L
        val dayOfEra = (z - era * 146097L).toInt()
        val yearOfEra = (dayOfEra - dayOfEra / 1460 + dayOfEra / 36524 -
            dayOfEra / 146096) / 365
        val year = yearOfEra.toLong() + era * 400L
        val dayOfYear = dayOfEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
        val monthPart = (5 * dayOfYear + 2) / 153
        val day = dayOfYear - (153 * monthPart + 2) / 5 + 1
        val month = monthPart + if (monthPart < 10) 3 else -9
        val fullYear = if (month <= 2) year + 1 else year
        return Triple(fullYear.toInt(), month, day)
    }

    fun localDay(epochMillis: Long, zoneOffsetMillis: Int): Long =
        localEpochDay(epochMillis, zoneOffsetMillis)

    fun localMinuteOfDay(epochMillis: Long, zoneOffsetMillis: Int): Int =
        (localMillisOfDay(epochMillis, zoneOffsetMillis) / 60_000L).toInt()

    fun localHourOfDay(epochMillis: Long, zoneOffsetMillis: Int): Int =
        (localMillisOfDay(epochMillis, zoneOffsetMillis) / 3_600_000L).toInt()
            .coerceIn(0, 23)
}
