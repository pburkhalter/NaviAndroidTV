package ch.pburkhalter.navitv.core.net

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The access token Spotify, PlayStation and Nintendo keep: renewed when it runs out, dropped only by its own refusal. */
class AccessTokenTest {
    private var now = 1_000_000L
    private val token = AccessToken { now }
    private var renewals = 0
    private fun renew() = token.keep("t${++renewals}", 3600)

    @Test fun keptUntilAMinuteBeforeItRunsOut() {
        assertEquals("t1", token.get(::renew))
        now += 3540_000L - 1
        assertEquals("t1", token.get(::renew))
        now += 1
        assertEquals("t2", token.get(::renew))
        assertEquals(2, renewals)
    }

    @Test fun aRefusalOfAnOlderTokenKeepsTheRenewedOne() {
        val old = token.get(::renew)
        // Another call got a 401 with the old token and renewed already; a late 401 with the old one changes nothing.
        token.refused(old)
        val fresh = token.get(::renew)
        token.refused(old)
        assertEquals(fresh, token.valid())
        assertEquals(2, renewals)
        // A refusal of the kept one drops it.
        token.refused(fresh)
        assertNull(token.valid())
        assertEquals("t3", token.get(::renew))
    }
}
