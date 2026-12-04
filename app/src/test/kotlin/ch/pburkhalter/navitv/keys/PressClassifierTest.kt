package ch.pburkhalter.navitv.keys

import ch.pburkhalter.navitv.keys.PressClassifier.Press
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PressClassifierTest {
    private fun all() = PressClassifier(600, 320, hasLong = true, hasDouble = true)

    @Test fun shortWaitsForTheDoubleWindow() {
        val c = all()
        assertNull(c.down(0))
        assertNull(c.up(100))
        assertNull(c.tick(300))
        assertEquals(Press.SHORT, c.tick(421))
        assertNull(c.tick(800))
    }

    @Test fun shortAtOnceWithoutDouble() {
        val c = PressClassifier(600, 320, hasLong = true, hasDouble = false)
        c.down(0)
        assertEquals(Press.SHORT, c.up(100))
    }

    @Test fun longWhileHeldAndNothingOnRelease() {
        val c = all()
        c.down(0)
        assertNull(c.tick(500))
        assertEquals(Press.LONG, c.tick(600))
        assertNull(c.tick(700))
        assertNull(c.up(900))
        assertNull(c.tick(2000))
    }

    @Test fun longFromRepeatsOrRelease() {
        val c = all()
        c.down(0)
        assertEquals(Press.LONG, c.down(650, repeat = 5))
        val d = all()
        d.down(0)
        assertEquals(Press.LONG, d.up(700))
    }

    @Test fun holdIsShortWithoutLong() {
        val c = PressClassifier(600, 320, hasLong = false, hasDouble = false)
        c.down(0)
        assertNull(c.tick(900))
        assertEquals(Press.SHORT, c.up(1000))
    }

    @Test fun doubleOnTheSecondPress() {
        val c = all()
        c.down(0); c.up(80)
        assertEquals(Press.DOUBLE, c.down(250))
        assertNull(c.up(330))
        assertNull(c.tick(1000))
    }

    @Test fun twoShortsWhenTooSlow() {
        val c = all()
        c.down(0); c.up(80)
        assertEquals(Press.SHORT, c.tick(450))
        assertNull(c.down(500))
        assertNull(c.up(560))
        assertEquals(Press.SHORT, c.tick(900))
    }

    @Test fun captureLetsNavigationThrough() {
        for (code in listOf(19, 20, 21, 22, 23, 66, 4, 24, 25)) assertTrue(KeyCapture.passes(code))
        assertFalse(KeyCapture.passes(KeyCapture.HOME))
        assertFalse(KeyCapture.passes(183)) // PROG_RED
        assertFalse(KeyCapture.passes(82))  // MENU
    }
}
