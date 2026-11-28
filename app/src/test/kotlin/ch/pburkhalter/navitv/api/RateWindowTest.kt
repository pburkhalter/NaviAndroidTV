package ch.pburkhalter.navitv.api

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RateWindowTest {
    @Test fun slidingWindow() {
        val w = RateWindow(3, 1000)
        assertTrue(w.take(0))
        assertTrue(w.take(100))
        assertTrue(w.take(200))
        assertFalse(w.take(300))
        // A refused event does not count: the first one leaves the window at 1000.
        assertFalse(w.take(999))
        assertTrue(w.take(1000))
        assertFalse(w.take(1050))
        assertTrue(w.take(1100))
    }

    @Test fun fullDoesNotCount() {
        val w = RateWindow(2, 1000)
        assertFalse(w.full(0))
        assertTrue(w.take(0))
        assertFalse(w.full(10))
        assertTrue(w.take(20))
        assertTrue(w.full(30))
        assertFalse(w.full(1000))
    }

    /** Review 2026-11-28 (parity 8): per client address, like the Tizen app (requests, failed logins). */
    @Test fun perAddress() {
        val l = AddressLimits(2, 1000)
        assertTrue(l.take("a", 0))
        assertTrue(l.take("a", 1))
        assertFalse(l.take("a", 2))
        assertTrue(l.full("a", 3))
        assertTrue(l.take("b", 3))
        assertFalse(l.full("b", 4))
        assertFalse(l.full("c", 4))
        assertTrue(l.take("a", 1000))
    }
}
