package ch.pburkhalter.navitv.plugin.swisscomtv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The Swisscom UI's live tune lines (`logcat -v epoch`, as logged on the box 2026-12-04) → channel id and time. */
class TunedChannelTest {
    private fun line(epoch: String, id: String) =
        "         $epoch 29719 29719 I tl.ConferenceModeHelper: [27] loadUniversalSport(broadcast=MinimalBroadcastEntity(" +
            "identifier=t0${id}c1b1fe8c451, title=A Film, channelId=$id, start=2026-12-04T19:55:00Z, end=2026-12-04T22:20:00Z))"

    @Test fun newestLineWins() {
        val log = line("1796413001.570", "399") + "\n" + line("1796415680.818", "322") + "\n"
        assertEquals("322" to 1796415680818L, SwisscomTvPlugin.parseTuned(log))
    }

    @Test fun nothingTuned() {
        assertNull(SwisscomTvPlugin.parseTuned(""))
        assertNull(SwisscomTvPlugin.parseTuned("--------- beginning of main\n"))
    }
}
