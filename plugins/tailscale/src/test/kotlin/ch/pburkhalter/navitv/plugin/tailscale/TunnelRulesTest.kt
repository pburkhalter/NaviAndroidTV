package ch.pburkhalter.navitv.plugin.tailscale

import ch.pburkhalter.navitv.plugin.tailscale.TunnelRules.ByHost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class TunnelRulesTest {
    private fun by(host: String, listed: List<String> = emptyList(), suffix: String? = null) = TunnelRules.byHost(host, listed, suffix)

    @Test fun tailnetAddressesGoThroughOthersDirect() {
        assertEquals(ByHost.TAILNET, by("100.64.0.1"))
        assertEquals(ByHost.TAILNET, by("100.90.12.34"))
        assertEquals(ByHost.TAILNET, by("100.127.255.255"))
        assertEquals(ByHost.DIRECT, by("100.63.255.255"))   // just below 100.64.0.0/10
        assertEquals(ByHost.DIRECT, by("100.128.0.1"))      // just above
        assertEquals(ByHost.DIRECT, by("192.168.1.20"))
        assertEquals(ByHost.TAILNET, by("[fd7a:115c:a1e0::1]"))
        assertEquals(ByHost.DIRECT, by("[fd7a:115c:a1e1::1]"))
        assertEquals(ByHost.DIRECT, by("localhost"))
        assertEquals(ByHost.DIRECT, by("127.0.0.1"))
    }

    @Test fun namesByRule() {
        assertEquals(ByHost.TAILNET, by("media.tail1234.ts.net"))
        assertEquals(ByHost.TAILNET, by("Media.Tail1234.TS.NET."))
        assertEquals(ByHost.TAILNET, by("media.tailnet.test", suffix = "tailnet.test"))
        assertEquals(ByHost.RESOLVE, by("play.example.org"))
        assertEquals(ByHost.RESOLVE, by("ts.net.example.org"))
    }

    @Test fun listedHostsAndDomains() {
        val listed = listOf("play.example.org", "*.home.example", "192.168.5.9")
        assertEquals(ByHost.TAILNET, by("PLAY.example.org", listed))
        assertEquals(ByHost.TAILNET, by("nas.home.example", listed))
        assertEquals(ByHost.TAILNET, by("home.example", listed))
        assertEquals(ByHost.RESOLVE, by("other.example.org", listed))
        // A listed LAN address (behind a subnet router) goes through too.
        assertEquals(ByHost.TAILNET, by("192.168.5.9", listed))
    }

    /** What the wizard's media library step asks before it offers the remote access: never for a LAN address. */
    @Test fun mayCarryNamesAndTailnetAddressesOnly() {
        assertTrue(TunnelRules.mayCarry("play.example.org"))
        assertTrue(TunnelRules.mayCarry("media"))
        assertTrue(TunnelRules.mayCarry("100.88.1.2"))
        assertTrue(TunnelRules.mayCarry("fd7a:115c:a1e0::5"))
        assertFalse(TunnelRules.mayCarry("192.168.1.20"))
        assertFalse(TunnelRules.mayCarry("127.0.0.1"))
        assertFalse(TunnelRules.mayCarry("localhost"))
    }

    @Test fun hostOfAndParse() {
        assertEquals("play.example.org", TunnelRules.hostOf("https://play.example.org:8920/web/index.html?x=1"))
        assertEquals("play.example.org", TunnelRules.hostOf("play.example.org:443"))
        assertEquals("play.example.org", TunnelRules.hostOf(" Play.Example.org. "))
        assertEquals("fd7a::1", TunnelRules.hostOf("http://[fd7a::1]:8096/"))
        assertEquals("media", TunnelRules.hostOf("http://user@media/"))
        assertNull(TunnelRules.hostOf("  "))
        assertEquals(listOf("a.example", "*.b.example", "c"), TunnelRules.parseHosts("a.example, *.b.example\nhttps://c/x ; a.example"))
    }

    @Test fun literalsNeverLookUp() {
        assertNull(TunnelRules.literal("play.example.org"))
        assertNull(TunnelRules.literal("1.2.3"))
        assertNull(TunnelRules.literal("1.2.3.256"))
        assertEquals(InetAddress.getByName("100.64.0.3"), TunnelRules.literal("100.64.0.3"))
        assertTrue(TunnelRules.isTailnet(InetAddress.getByName("100.100.100.100")))
        assertFalse(TunnelRules.isTailnet(InetAddress.getByName("10.0.0.1")))
    }

    @Test fun deviceNamesBecomeLabels() {
        assertEquals("wohnzimmer-tv-sony", TunnelRules.dnsLabel("Wohnzimmer-TV (Sony)"))
        assertEquals("kuche", TunnelRules.dnsLabel("Küche"))
        assertEquals("", TunnelRules.dnsLabel("···"))
        assertEquals(40, TunnelRules.dnsLabel("x".repeat(80)).length)
    }
}
