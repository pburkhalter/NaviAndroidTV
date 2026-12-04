package ch.pburkhalter.navitv.content

import org.junit.Assert.assertEquals
import org.junit.Test

/** The Apps page's rules (owner 2026-12-04): order, new apps, hidden ones, moving, the launches kept. */
class AppsModelTest {
    private val day = 86_400_000L

    @Test fun ownOrderFirstNewAppsAfterHiddenOnesOut() {
        val installed = listOf("live", "a", "b", "c", "d")
        assertEquals(listOf("live", "a", "b", "c", "d"), AppsModel.arrange(installed, emptyList(), emptySet()))
        // The owner's order first (gone apps skipped), the others after it in the list's order, hidden ones left out.
        assertEquals(listOf("c", "a", "live", "d"), AppsModel.arrange(installed, listOf("c", "gone", "a", "c"), setOf("b")))
    }

    @Test fun moveClampsAndKeepsTheRest() {
        assertEquals(listOf("b", "a", "c"), AppsModel.move(listOf("a", "b", "c"), 0, 1))
        assertEquals(listOf("b", "c", "a"), AppsModel.move(listOf("a", "b", "c"), 0, 9))
        assertEquals(listOf("a", "b", "c"), AppsModel.move(listOf("a", "b", "c"), 5, 0))
    }

    @Test fun storedOrderKeepsWhatThePageDoesNotShow() {
        assertEquals(listOf("b", "a", "hidden"), AppsModel.storeOrder(listOf("b", "a"), listOf("a", "hidden", "b")))
    }

    @Test fun launchesKeepAMonthAndCountTheWeek() {
        val now = 100 * day
        val times = AppsModel.record(listOf(now - 40 * day, now - 8 * day, now - 2 * day), now)
        assertEquals(listOf(now - 8 * day, now - 2 * day, now), times)
        assertEquals(2, AppsModel.week(times, now))
        assertEquals(AppsModel.KEEP, AppsModel.record(List(60) { now - it }, now).size)
    }

    @Test fun recentNewestFirstOnlyShownAndLaunched() {
        val l = mapOf("a" to listOf(5L), "b" to listOf(9L, 1L), "hidden" to listOf(20L))
        assertEquals(listOf("b", "a"), AppsModel.recent(l, listOf("a", "b", "c"), 4))
        assertEquals(listOf("b"), AppsModel.recent(l, listOf("a", "b", "c"), 1))
    }
}
