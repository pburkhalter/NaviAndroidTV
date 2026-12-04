package ch.pburkhalter.navitv.ui.subpages.wizard

import ch.pburkhalter.navitv.ui.subpages.wizard.WizardSteps.Companion.CONSOLES
import ch.pburkhalter.navitv.ui.subpages.wizard.WizardSteps.Companion.DONE
import ch.pburkhalter.navitv.ui.subpages.wizard.WizardSteps.Companion.HOME
import ch.pburkhalter.navitv.ui.subpages.wizard.WizardSteps.Companion.LIBRARY
import ch.pburkhalter.navitv.ui.subpages.wizard.WizardSteps.Companion.PROFILES
import ch.pburkhalter.navitv.ui.subpages.wizard.WizardSteps.Companion.REMOTE
import ch.pburkhalter.navitv.ui.subpages.wizard.WizardSteps.Companion.REQUESTS
import ch.pburkhalter.navitv.ui.subpages.wizard.WizardSteps.Companion.SOURCES
import ch.pburkhalter.navitv.ui.subpages.wizard.WizardSteps.Companion.TUNNEL
import ch.pburkhalter.navitv.ui.subpages.wizard.WizardSteps.Companion.TV
import ch.pburkhalter.navitv.ui.subpages.wizard.WizardSteps.Companion.WELCOME
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WizardStepsTest {
    private val all = setOf(REMOTE, TV, SOURCES, TUNNEL, LIBRARY, HOME, REQUESTS, CONSOLES, PROFILES)
    private fun model() = WizardSteps(WizardSteps.order(all, listOf("spotify")), setOf(LIBRARY))

    @Test fun ownersOrder() {
        assertEquals(listOf(WELCOME, REMOTE, TV, SOURCES, TUNNEL, LIBRARY, "music:spotify", HOME, REQUESTS, CONSOLES, PROFILES, DONE),
            WizardSteps.order(all, listOf("spotify")))
        // What the box lacks is left out; Willkommen and Fertig are always there.
        assertEquals(listOf(WELCOME, REMOTE, LIBRARY, DONE), WizardSteps.order(setOf(LIBRARY, REMOTE)))
    }

    @Test fun skipEverythingButTheLibrary() {
        val m = model()
        assertFalse(m.canSkip(WELCOME))
        assertFalse(m.canSkip(DONE))
        assertFalse(m.canSkip(LIBRARY))
        assertFalse(m.skip(LIBRARY))
        assertEquals(StepState.OPEN, m.state(LIBRARY))
        assertTrue(m.skip(REMOTE))
        assertEquals(StepState.SKIPPED, m.state(REMOTE))
        assertFalse(m.mayLeave(LIBRARY, done = false))
        assertTrue(m.mayLeave(LIBRARY, done = true))
        assertTrue(m.mayLeave(HOME, done = false))
    }

    @Test fun doneStaysDoneWhenSkipped() {
        val m = model()
        m.setDone(TV, true)
        m.skip(TV)
        assertEquals(StepState.DONE, m.state(TV))
        m.setDone(TV, false)
        assertEquals(StepState.OPEN, m.state(TV))
        m.skip(TV)
        m.setDone(TV, false)
        assertEquals(StepState.SKIPPED, m.state(TV))
    }

    @Test fun notNeededIsPassedBothWays() {
        val m = model()
        m.go(m.keys.indexOf(TV))
        m.notNeeded(SOURCES)
        m.notNeeded(TUNNEL)
        assertEquals(LIBRARY, m.keys[m.nextIndex()])
        m.go(m.keys.indexOf(LIBRARY))
        assertEquals(TV, m.keys[m.prevIndex()])
        m.go(0)
        assertEquals(-1, m.prevIndex())
    }

    @Test fun lastStepAtMost() {
        val m = model()
        m.go(m.count - 1)
        assertEquals(m.count - 1, m.nextIndex())
        m.go(99)
        assertEquals(DONE, m.current)
    }

    @Test fun firstSkippedAndResume() {
        val m = model()
        assertEquals(-1, m.firstSkipped())
        m.skip(HOME); m.skip(TV)
        assertEquals(TV, m.keys[m.firstSkipped()])
        m.resume(REMOTE)
        assertEquals(REMOTE, m.current)
        m.resume("gone")
        assertEquals(WELCOME, m.current)
    }
}
