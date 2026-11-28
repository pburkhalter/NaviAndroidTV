package ch.pburkhalter.navitv.plugin.tailscale

import ch.pburkhalter.navitv.core.t
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TailnetStatusTest {
    @Test fun parsesTheNodesStatus() {
        val st = TailnetStatus.parse("""{"v":7,"state":"running","ip":"100.64.0.3","tailnet":"example.org","dnsSuffix":"tail1.ts.net",
            "peers":4,"online":2,"conns":1,"rx":1048576,"tx":512,"lastUse":1700000000000}""")
        assertEquals(7, st.version)
        assertTrue(st.running)
        assertEquals("100.64.0.3", st.ip)
        assertEquals("tail1.ts.net", st.dnsSuffix)
        assertEquals(4, st.peers)
        assertEquals(2, st.online)
        assertEquals(1, st.conns)
        assertEquals(1_048_576L, st.rx)
        assertNull(st.authUrl)
        assertNull(st.error)
    }

    @Test fun brokenJsonIsAnError() {
        val st = TailnetStatus.parse("not json")
        assertEquals(TailnetStatus.ERROR, st.state)
        assertFalse(st.running)
    }

    @Test fun statusLines() {
        fun line(state: String, enabled: Boolean = true, signedIn: Boolean = true, key: Boolean = false, error: String? = null) =
            TailnetStatus.line(enabled, signedIn, key, TailnetStatus(1, state, ip = "100.64.0.3", tailnet = "example.org", error = error))
        assertEquals(t("tailscale.status.off"), line(TailnetStatus.RUNNING, enabled = false))
        assertEquals("${t("tailscale.status.connected")} · 100.64.0.3 · example.org", line(TailnetStatus.RUNNING))
        assertEquals(t("tailscale.status.connecting"), line(TailnetStatus.STARTING))
        // A refused key keeps the node "starting", with the reason.
        assertEquals(t("tailscale.status.error", "invalid key"), line(TailnetStatus.STARTING, signedIn = false, key = true, error = "invalid key"))
        assertEquals(t("tailscale.status.needs_login"), line(TailnetStatus.NEEDS_LOGIN, signedIn = false))
        assertEquals(t("tailscale.status.needs_approval"), line(TailnetStatus.NEEDS_APPROVAL))
        // A resting node (Navi in the background for a while): signed in, it connects when needed.
        assertEquals(t("tailscale.status.idle"), line(TailnetStatus.OFF))
        assertEquals(t("tailscale.status.signed_out"), line(TailnetStatus.OFF, signedIn = false))
        assertEquals(t("tailscale.status.connecting"), line(TailnetStatus.OFF, signedIn = false, key = true))
    }

    @Test fun shortStatusOnlyWhenNotReady() {
        fun short(state: String, enabled: Boolean = true, signedIn: Boolean = true, error: String? = null) =
            TailnetStatus.short(enabled, signedIn, TailnetStatus(1, state, error = error))
        assertNull(short(TailnetStatus.RUNNING))
        assertNull("resting, it connects when needed", short(TailnetStatus.OFF))
        assertNull("„Aus“ is short already", short(TailnetStatus.RUNNING, enabled = false))
        assertEquals(t("tailscale.status.short_approval"), short(TailnetStatus.NEEDS_APPROVAL))
        assertEquals(t("common.error"), short(TailnetStatus.ERROR))
        assertEquals(t("common.error"), short(TailnetStatus.STARTING, signedIn = false, error = "invalid key"))
        assertEquals(t("plugin.short.signed_out"), short(TailnetStatus.NEEDS_LOGIN, signedIn = false))
    }
}
