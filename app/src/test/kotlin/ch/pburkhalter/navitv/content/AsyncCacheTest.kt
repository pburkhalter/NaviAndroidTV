package ch.pburkhalter.navitv.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ch.pburkhalter.navitv.core.t
import java.net.SocketTimeoutException
import java.util.concurrent.Executor

/** The repositories' cache with a hand-moved clock; requests run when the test says so ([work]), answers inline. */
class AsyncCacheTest {
    private var now = 1_000L
    private val work = ArrayDeque<Runnable>()
    private val worker = Executor { work.addLast(it) }
    private val cache = AsyncCache("test", ttlMs = 100, max = 3, main = Executor { it.run() }, clock = { now })
    private var asked = 0

    private fun get(key: String, value: String? = "v", fail: Boolean = false, force: Boolean = false, into: MutableList<String?>) =
        cache.get<String>(key, { into += it }, force, worker) { asked++; if (fail) throw IllegalStateException("down"); value }

    private fun runAll() { while (work.isNotEmpty()) work.removeFirst().run() }

    @Test fun aFreshAnswerComesAtOnceWithoutAskingAgain() {
        val got = ArrayList<String?>()
        get("a", "one", into = got)
        assertTrue(got.isEmpty())
        runAll()
        assertEquals(listOf<String?>("one"), got)
        now += 99
        get("a", "two", into = got)
        assertEquals(listOf<String?>("one", "one"), got)
        assertEquals(1, asked)
        assertTrue(cache.fresh("a"))
    }

    @Test fun aFailureTellsWhyUntilARequestAnswers() {
        val got = ArrayList<String?>()
        var seen: String? = "unset"
        // The status view asks in its callback: the reason is set before the callers are told.
        cache.get<String>("a", { seen = cache.lastError; got += it }, executor = worker) { throw SocketTimeoutException("read timed out") }
        runAll()
        assertEquals(t("net.timeout"), seen)
        assertEquals(listOf<String?>(null), got)
        get("b", "fine", into = got); runAll()
        assertNull(cache.lastError)
    }

    @Test fun anOldAnswerIsAskedAgainAndForceAsksAlways() {
        val got = ArrayList<String?>()
        get("a", "one", into = got); runAll()
        now += 100
        assertFalse(cache.fresh("a"))
        get("a", "two", into = got); runAll()
        get("a", "three", force = true, into = got); runAll()
        assertEquals(listOf<String?>("one", "two", "three"), got)
        assertEquals(3, asked)
    }

    @Test fun callersOfAKeyUnderWayShareOneRequest() {
        val first = ArrayList<String?>()
        val second = ArrayList<String?>()
        get("a", "one", into = first)
        get("a", "other", into = second)
        assertEquals(1, work.size)
        runAll()
        assertEquals(listOf<String?>("one"), first)
        assertEquals(listOf<String?>("one"), second)
        assertEquals(1, asked)
    }

    @Test fun aFailureAnswersNullIsNotCachedAndKeepsTheLastAnswer() {
        val got = ArrayList<String?>()
        get("a", "one", into = got); runAll()
        now += 100
        get("a", fail = true, into = got); runAll()
        assertEquals(listOf("one", null), got)
        assertEquals("one", cache.last<String>("a"))
        // Not cached: the next call asks again.
        get("a", "two", into = got); runAll()
        assertEquals(3, asked)
    }

    @Test fun anAnswerAskedBeforeADropIsHandedOnButNotCached() {
        val got = ArrayList<String?>()
        get("a", "before", into = got)
        cache.drop()
        runAll()
        assertEquals(listOf<String?>("before"), got)
        assertNull(cache.last<String>("a"))
        get("a", "after", into = got); runAll()
        assertEquals(listOf<String?>("before", "after"), got)
    }

    @Test fun theLeastUsedAnswerGoesFirst() {
        val got = ArrayList<String?>()
        for (k in listOf("a", "b", "c")) { get(k, k, into = got); runAll() }
        get("a", into = got) // a used again: b is now the least used
        get("d", "d", into = got); runAll()
        assertNull(cache.last<String>("b"))
        assertEquals("a", cache.last<String>("a"))
        assertEquals("d", cache.last<String>("d"))
    }

    @Test fun aDropByKeyForgetsOnlyThoseAnswers() {
        val got = ArrayList<String?>()
        for (k in listOf("details:1", "details:2", "rows")) { get(k, k, into = got); runAll() }
        cache.drop { it.startsWith("details:") }
        assertNull(cache.last<String>("details:1"))
        assertNull(cache.last<String>("details:2"))
        assertEquals("rows", cache.last<String>("rows"))
    }
}
