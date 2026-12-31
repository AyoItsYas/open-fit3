package com.openfit3.ui.format

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TimeFormatAndroidHostTest {
    @Test
    fun followsLocaleClockConvention() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            val us = formatTimeOfDay(6 * 60)
            assertTrue(us.startsWith("6:00") && us.endsWith("AM"))

            Locale.setDefault(Locale.GERMANY)
            assertEquals("06:00", formatTimeOfDay(6 * 60))
        } finally {
            Locale.setDefault(original)
        }
    }
}
