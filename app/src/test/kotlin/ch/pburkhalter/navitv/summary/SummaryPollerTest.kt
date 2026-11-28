package ch.pburkhalter.navitv.summary

import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What Start (and the fairy waiting for it) relies on (review 2026-11-28, structure 27; the Tizen app's
 * SummaryPollerChecks): every source answers once, equal answers are not delivered again, a failure keeps what shows.
 * android.jar's stub Handler posts nothing: only the answers given at once count here.
 */
class SummaryPollerTest {
    /** A source that answers at once with what [next] says, and remembers its watcher. */
    private class Fake(var next: Pair<DestinationSummary?, Boolean>) : SummarySource {
        var loads = 0
        var pushed: (() -> Unit)? = null
        var closed = 0
        val performed = ArrayList<String>()
        override val refreshMs = 60_000L
        override fun load(cb: (DestinationSummary?, Boolean) -> Unit) { loads++; cb(next.first, next.second) }
        override fun perform(actionId: String, say: (String?) -> Unit) { performed += actionId; say("done") }
        override fun watch(onChange: () -> Unit): AutoCloseable { pushed = onChange; return AutoCloseable { closed++ } }
    }

    private val watch = Fake(DestinationSummary("Weiterschauen", "Dune") to false)
    private val music = Fake(null to true)
    private val results = ArrayList<Pair<String, DestinationSummary?>>()
    private val poller = SummaryPoller(ContextWrapper(null), sources = { k -> mapOf("watch" to watch, "music" to music)[k] }) { k, s -> results += k to s }

    @Test fun everySourceAnswersOnce() {
        var answers = 0
        poller.onAnswer = { answers++ }
        poller.setKeys(listOf("watch", "music", "play"))
        assertFalse(poller.answered)
        poller.onShow()
        // A failure counts as an answer (the fairy does not wait for a service that is down), but shows nothing.
        assertTrue(poller.answered)
        assertEquals(2, answers)
        assertEquals(listOf("watch" to watch.next.first), results)
        // A new set of entries waits again.
        poller.setKeys(listOf("watch"))
        assertTrue(poller.answered)
    }

    /** Shown again within 30 s, nothing is asked again; hidden, a push asks nothing and the pushes are closed. */
    @Test fun calmWhileShownAndHidden() {
        poller.setKeys(listOf("watch"))
        poller.onShow()
        assertEquals(1, watch.loads)
        poller.onHide()
        poller.onShow()
        assertEquals(1, watch.loads)
        assertEquals(1, results.size)
        poller.onHide()
        watch.pushed?.invoke()
        assertEquals(1, watch.loads)
        assertTrue(watch.closed >= 2)
    }

    @Test fun nothingToShowIsDelivered() {
        watch.next = null to false
        poller.setKeys(listOf("watch"))
        poller.onShow()
        assertEquals(1, results.size)
        assertNull(results[0].second)
    }

    @Test fun controlsReachTheirSource() {
        poller.setKeys(listOf("watch"))
        poller.onShow()
        val said = ArrayList<String>()
        poller.perform("watch", "resume:1") { said += it }
        poller.perform("music", "next") { said += it }
        assertEquals(listOf("resume:1"), watch.performed)
        assertEquals(listOf("done"), said)
    }
}
