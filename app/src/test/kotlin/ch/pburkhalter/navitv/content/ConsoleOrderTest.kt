package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.PlayedTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The console used last (owner 2026-12-06): one rule for Vollbild's Spielen and Fokus's Spielen. */
class ConsoleOrderTest {
    private fun game(at: Long) = PlayedTitle("g$at", "Game $at", null, at, null)

    private fun console(id: String, online: Boolean = false, lastPlayed: Long? = null) =
        Console(id, id, id, "HDMI 1", 0, if (online) ConsoleState.ONLINE else ConsoleState.OFF,
            playing = if (online) game(9_999) else null, recent = listOfNotNull(lastPlayed?.let { game(it) }), online = online)

    private fun ids(list: List<Console>) = list.map { it.id }

    @Test fun noConsoles() {
        assertNull(ConsoleOrder.usedLast(emptyList(), "ps5" to 1L))
        assertEquals(emptyList<Console>(), ConsoleOrder.usedLastFirst(emptyList(), null))
    }

    @Test fun nothingKnownKeepsTheConfigOrder() {
        val all = listOf(console("ps5"), console("switch"), console("xbox"))
        assertEquals("ps5", ConsoleOrder.usedLast(all, null)?.id)
        assertEquals(listOf("ps5", "switch", "xbox"), ids(ConsoleOrder.usedLastFirst(all, null)))
    }

    @Test fun anOnlineConsoleComesFirst() {
        val all = listOf(console("ps5", lastPlayed = 500), console("switch"), console("xbox", online = true))
        // Even over a newer switch through Navi.
        assertEquals(listOf("xbox", "ps5", "switch"), ids(ConsoleOrder.usedLastFirst(all, "switch" to 10_000L)))
    }

    @Test fun naviSwitchWinsUnlessAGameWasPlayedSince() {
        val all = listOf(console("ps5", lastPlayed = 500), console("switch"), console("xbox", lastPlayed = 300))
        assertEquals("switch", ConsoleOrder.usedLast(all, "switch" to 600L)?.id)
        assertEquals("switch", ConsoleOrder.usedLast(all, "switch" to 500L)?.id)
        // A game on the PS5 after Navi's switch to the Switch.
        assertEquals("ps5", ConsoleOrder.usedLast(all, "switch" to 400L)?.id)
        assertEquals(listOf("ps5", "switch", "xbox"), ids(ConsoleOrder.usedLastFirst(all, "switch" to 400L)))
    }

    @Test fun theLastGameDecidesWithoutASwitch() {
        val all = listOf(console("ps5", lastPlayed = 100), console("switch"), console("xbox", lastPlayed = 300))
        assertEquals(listOf("xbox", "ps5", "switch"), ids(ConsoleOrder.usedLastFirst(all, null)))
        assertEquals("xbox", ConsoleOrder.lastPlayed(all)?.first?.id)
    }

    @Test fun aSwitchToAConsoleNoLongerShownIsIgnored() {
        val all = listOf(console("ps5"), console("switch", lastPlayed = 50))
        assertEquals("switch", ConsoleOrder.usedLast(all, "gone" to 1_000L)?.id)
    }
}
