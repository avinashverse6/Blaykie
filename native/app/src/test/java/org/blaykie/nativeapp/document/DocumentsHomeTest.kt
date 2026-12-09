package org.blaykie.nativeapp.document

import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class DocumentsHomeTest {
    private val zone = TimeZone.getTimeZone("UTC")
    private val locale = Locale.US
    private fun date(day: Int, hour: Int = 12, minute: Int = 0): Long =
        Calendar.getInstance(zone).apply { clear(); set(2025, Calendar.APRIL, day, hour, minute) }.timeInMillis

    @Test fun relativeDatesAndOlderInTwelveHourTime() {
        val now = date(10, 23)
        assertEquals("Edited today, 10:05 am", editedDateLabel(date(10, 10, 5), now, zone, locale, false))
        assertEquals("Edited yesterday, 6:18 pm", editedDateLabel(date(9, 18, 18), now, zone, locale, false))
        assertEquals("Edited Mon, 6:18 pm", editedDateLabel(date(7, 18, 18), now, zone, locale, false))
        assertEquals("Edited Fri, 6:18 pm", editedDateLabel(date(4, 18, 18), now, zone, locale, false))
        assertEquals("Edited 3 Apr 2025, 6:18 pm", editedDateLabel(date(3, 18, 18), now, zone, locale, false))
    }
    @Test fun twentyFourHourAndDeviceTimeZone() {
        val india = TimeZone.getTimeZone("Asia/Kolkata")
        val now = date(10, 20, 0) // April 11 in India
        assertEquals("Edited today, 01:25", editedDateLabel(date(10, 19, 55), now, india, locale, true))
        assertEquals("Edited yesterday, 23:48", editedDateLabel(date(10, 18, 18), now, india, locale, true))
        assertEquals("Edited 3 Apr 2025, 18:18", editedDateLabel(date(3, 18, 18), date(10), zone, locale, true))
    }
    @Test fun weekdayAndMonthNamesUseLocale() {
        val french = Locale.FRANCE
        assertEquals("Edited lun., 18:18", editedDateLabel(date(7, 18, 18), date(10), zone, french, true))
        assertEquals("Edited 3 avr. 2025, 18:18", editedDateLabel(date(3, 18, 18), date(10), zone, french, true))
    }
    @Test fun tintCycles() { assertEquals(listOf(0, 1, 2, 0, 1, 2), (0..5).map(::documentTintIndex)) }
}
