package ch.pburkhalter.navitv.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * The recent searches' rule (kept in memory, written on a worker): newest first, no doubles, at most five; and when a
 * source counts as failed.
 */
class SearchRepoTest {
    @Test fun newestFirstWithoutDoubles() {
        assertEquals(listOf("Aurora", "Echoes", "Nebel"), SearchRepo.remembered(listOf("Echoes", "aurora", "Nebel"), " Aurora "))
    }

    @Test fun keepsAtMostFive() {
        val cur = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf("f", "a", "b", "c", "d"), SearchRepo.remembered(cur, "f"))
        assertEquals(SearchRepo.RECENT, SearchRepo.remembered(cur, "f").size)
    }

    @Test fun blankChangesNothing() {
        val cur = listOf("a", "b")
        assertEquals(cur, SearchRepo.remembered(cur, "   "))
    }

    private fun hit(title: String) = SearchRepo.Hit(SearchRepo.Kind.MUSIC, title, "", null)

    /** A source whose services all failed fails (its reason shows); one that answered keeps the others' hits. */
    @Test fun aSourceFailsOnlyWhenNoServiceAnswered() {
        val down = java.io.IOException("down")
        val hits = SearchRepo.merged(listOf("a", "b")) { s -> if (s == "a") throw down else listOf(hit("Echoes")) }
        assertEquals(listOf("Echoes"), hits.map { it.title })
        val e = assertThrows(java.io.IOException::class.java) { SearchRepo.merged(listOf("a", "b")) { throw down } }
        assertSame(down, e)
        assertEquals(emptyList<SearchRepo.Hit>(), SearchRepo.merged(emptyList<String>()) { throw down })
    }
}
