package ch.pburkhalter.navitv.content

import org.junit.Assert.assertTrue
import org.junit.Test

/** The demo live TV's guide: every window shows the same broadcasts at the same times. */
class DemoLiveTvTest {
    private val ids = DemoLiveTv.channels().map { it.id }

    @Test fun anyWindowShowsTheSameBroadcasts() {
        val now = System.currentTimeMillis()
        val a = DemoLiveTv.guide(ids, now - 2 * 3600_000L, now + 3600_000L)
        val b = DemoLiveTv.guide(ids, now - 17 * 60_000L, now + 3600_000L)
        for (id in ids) {
            val inB = b.getValue(id).map { it.title to it.start }
            assertTrue(id, a.getValue(id).map { it.title to it.start }.containsAll(inB))
            assertTrue("$id: overlapping the window", b.getValue(id).all { it.end > now - 17 * 60_000L && it.start < now + 3600_000L })
        }
    }
}
