package ch.pburkhalter.navitv.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Fokus's header clock on one line (owner 2026-12-06: „11:18  So. 06.12“): the short date's pattern. */
class DateClockTest {
    @Test fun theShortDateDropsCommasAndTheClosingDot() {
        assertEquals("EEE dd.MM", shortPattern("EEE, dd.MM."))
        assertEquals("EEE MM/dd", shortPattern("EEE, MM/dd"))
        assertEquals("EEE dd/MM", shortPattern("EEE dd/MM"))
        assertEquals("EEE dd.MM", shortPattern("EEE,  dd.MM. "))
    }

    @Test fun itReadsAsTheOwnersExample() {
        val c = Calendar.getInstance()
        c.set(2026, Calendar.DECEMBER, 6)
        assertEquals("Sun 12/06", SimpleDateFormat(shortPattern("EEE, MM/dd"), Locale.ENGLISH).format(c.time))
        // The JVM's German weekday abbreviation is „So.“ (CLDR), as Android's.
        assertEquals("So. 06.12", SimpleDateFormat(shortPattern("EEE, dd.MM."), Locale.GERMAN).format(c.time))
    }
}
