package org.blaykie.nativeapp.document

import org.blaykie.nativeapp.documentTitle
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class DocumentsHomeTest {
    @Test fun titlesHideOnlyTheFinalWordExtension() {
        assertEquals("Research.v2", documentTitle("Research.v2.DOCX"))
        assertEquals("a.docx.bak", documentTitle("a.docx.bak"))
        assertEquals(".docx", documentTitle(".docx"))
    }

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
    @Test fun groupsUseLocalMidnightAcrossDaylightSaving() {
        val local = TimeZone.getTimeZone("America/New_York")
        val morning = Calendar.getInstance(local).apply { clear(); set(2025, Calendar.MARCH, 10, 8, 30) }
        val bounds = recentBoundaries(morning.timeInMillis, local)
        assertEquals(23 * 3600_000L, bounds.today - bounds.yesterday)
        assertEquals("Today", bounds.group(bounds.today))
        assertEquals("Yesterday", bounds.group(bounds.today - 1))
        assertEquals("Yesterday", bounds.group(bounds.yesterday))
        assertEquals("Earlier", bounds.group(bounds.yesterday - 1))
    }

    @Test fun searchMatchesSavedNamesAndMultilingualTitles() {
        assertTrue(matchesDocument("शोध Draft.docx", " draft "))
        assertTrue(matchesDocument("शोध Draft.docx", "शोध"))
        assertTrue(matchesDocument("ગુજરાતી.docx", "ગુજરાતી"))
        assertFalse(matchesDocument("Paper.docx", "report"))
    }
}
