package ch.pburkhalter.navitv.plugin.tailscale

import ch.pburkhalter.navitv.core.net.SocketProxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Authenticator
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.io.IOException

class TunnelRouterTest {
    private val socks = InetSocketAddress(InetAddress.getLoopbackAddress(), 41_234)

    private class Gate(
        var on: Boolean = true, var listed: List<String> = emptyList(), var addr: InetSocketAddress?, var library: List<String> = emptyList(),
    ) : TunnelRouter.Gate {
        val waits = ArrayList<Long>()
        override val routing get() = on
        override fun listed() = listed
        override fun preferred() = library
        override val magicSuffix: String? = "tailnet.test"
        override fun proxy(waitMs: Long): InetSocketAddress? { waits += waitMs; return addr }
        override val credential: Pair<String, String>? get() = addr?.let { "navi" to "secret" }
    }

    private val lookups = HashMap<String, Int>()
    private var main = false
    private var clock = 0L

    private fun router(gate: Gate) = TunnelRouter(gate, resolve = { host ->
        lookups[host] = (lookups[host] ?: 0) + 1
        when (host) {
            "play.example.org" -> arrayOf(InetAddress.getByName("100.90.12.34"))
            "api.example.com", "jelly.example.org" -> arrayOf(InetAddress.getByName("93.184.216.34"))
            "jelly.home.arpa" -> arrayOf(InetAddress.getByName("192.168.1.5"))
            else -> throw UnknownHostException(host)
        }
    }, onMainThread = { main }, now = { clock })

    @Test fun offEverythingDirect() {
        val r = router(Gate(on = false, addr = socks))
        assertNull(r.proxyFor("100.64.0.1"))
        assertNull(r.proxyFor("media.tail1.ts.net"))
        assertEquals(0, lookups.size)
    }

    @Test fun tailnetHostsGetTheProxy() {
        val g = Gate(listed = listOf("jelly.example"), addr = socks)
        val r = router(g)
        val p = r.proxyFor("100.64.0.7")!!
        assertEquals(Proxy.Type.SOCKS, p.type())
        assertEquals(socks, p.address())
        assertSame(p, r.proxyFor("media.tailnet.test"))  // one Proxy per address, not one per request
        assertEquals(socks, r.proxyFor("jelly.example")?.address())
        assertNull(r.proxyFor("192.168.1.50"))
        assertEquals(10_000L, g.waits.first())
    }

    @Test fun namesResolvingIntoTheTailnetAndUnknownNamesGoThrough() {
        val r = router(Gate(addr = socks))
        assertEquals(socks, r.proxyFor("play.example.org")?.address())
        assertNull(r.proxyFor("api.example.com"))
        assertEquals(socks, r.proxyFor("media")?.address())  // only MagicDNS knows it
        // Cached: a second request does not look up again, until the entry runs out.
        r.proxyFor("play.example.org"); r.proxyFor("api.example.com")
        assertEquals(1, lookups["play.example.org"]); assertEquals(1, lookups["api.example.com"])
        clock += 6 * 60_000L
        r.proxyFor("api.example.com")
        assertEquals(2, lookups["api.example.com"])
    }

    @Test fun theLibrarysServerGoesThroughUnlessItIsAtHome() {
        val r = router(Gate(addr = socks, library = listOf("jelly.example.org", "jelly.home.arpa", "jelly.tailnet-only")))
        assertEquals(socks, r.proxyFor("jelly.example.org")?.address())  // public address: through the tunnel
        assertNull(r.proxyFor("jelly.home.arpa"))                         // the friend's own LAN: directly
        assertEquals(socks, r.proxyFor("jelly.tailnet-only")?.address())  // unknown to DNS: MagicDNS may know it
        assertNull(r.proxyFor("api.example.com"))                         // the same address, not the library: directly
    }

    @Test fun decideByAddresses() {
        fun a(vararg ips: String) = ips.map { InetAddress.getByName(it) }.toTypedArray()
        assertTrue(TunnelRouter.decide(null, prefer = false))
        assertTrue(TunnelRouter.decide(a("100.64.0.1"), prefer = false))
        assertFalse(TunnelRouter.decide(a("93.184.216.34"), prefer = false))
        assertTrue(TunnelRouter.decide(a("93.184.216.34"), prefer = true))
        assertFalse(TunnelRouter.decide(a("192.168.1.20", "fe80::1"), prefer = true))
        assertTrue(TunnelRouter.decide(a("192.168.1.20", "100.64.0.1"), prefer = true))
        assertFalse(TunnelRouter.decide(a("fd12::1"), prefer = true))       // a home ULA
        assertTrue(TunnelRouter.decide(a("fd7a:115c:a1e0::5"), prefer = true))
    }

    @Test fun theMainThreadNeverLooksUpOrWaits() {
        val g = Gate(addr = socks)
        val r = router(g)
        main = true
        assertNull(r.proxyFor("play.example.org"))           // not known yet: direct, looked up on a worker
        assertEquals(socks, r.proxyFor("100.64.0.9")?.address())
        assertEquals(0L, g.waits.last())
        // The worker's lookup lands in the cache.
        Thread.sleep(200)
        assertEquals(socks, r.proxyFor("play.example.org")?.address())
    }

    @Test fun noProxyYetMeansDirect() {
        assertNull(router(Gate(addr = null)).proxyFor("100.64.0.1"))
    }

    @Test fun selectorDelegatesTheRest() {
        val r = router(Gate(addr = socks))
        val previous = object : ProxySelector() {
            var failed = 0
            override fun select(uri: URI?): List<Proxy> = listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("corp", 3128)))
            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) { failed++ }
        }
        val sel = r.Selector(previous)
        assertEquals(Proxy.Type.SOCKS, sel.select(URI("https://100.64.0.2/x")).single().type())
        assertEquals(Proxy.Type.HTTP, sel.select(URI("https://api.example.com/")).single().type())
        assertEquals(Proxy.Type.HTTP, sel.select(URI("ftp://100.64.0.2/")).single().type())
        sel.connectFailed(URI("https://100.64.0.2/"), socks, IOException("x"))
        assertEquals(0, previous.failed)  // ours stays ours
        sel.connectFailed(URI("https://api.example.com/"), InetSocketAddress.createUnresolved("corp", 3128), IOException("x"))
        assertEquals(1, previous.failed)
        assertEquals(Proxy.NO_PROXY, r.Selector(null).select(URI("https://api.example.com/")).single())
    }

    /** In while in use, out afterwards: every hook back as it was (a TV at home never has any of it). */
    @Test fun installAndUninstallLeaveNothingBehind() {
        val before = ProxySelector.getDefault()
        val r = router(Gate(addr = socks))
        r.install()
        try {
            assertTrue(ProxySelector.getDefault() is TunnelRouter.Selector)
            assertEquals(Proxy.Type.SOCKS, ProxySelector.getDefault().select(URI("https://100.64.0.2/")).single().type())
            assertEquals(socks, SocketProxy.route?.invoke("100.64.0.2", 443)?.address())
            r.install()   // twice: still one selector over the previous one
            assertSame(before, (ProxySelector.getDefault() as TunnelRouter.Selector).previous)
        } finally {
            r.uninstall()
        }
        assertSame(before, ProxySelector.getDefault())
        assertNull(SocketProxy.route)
        assertNull(Authenticator.requestPasswordAuthentication("127.0.0.1", InetAddress.getLoopbackAddress(), socks.port, "SOCKS5", "", null))
        r.uninstall()   // twice: nothing
        assertSame(before, ProxySelector.getDefault())
    }

    @Test fun loginOnlyForOurProxy() {
        val r = router(Gate(addr = socks))
        r.proxyFor("100.64.0.2")
        Authenticator.setDefault(r.Login())
        try {
            val lo = InetAddress.getLoopbackAddress()
            val ok = Authenticator.requestPasswordAuthentication("127.0.0.1", lo, socks.port, "SOCKS5", "SOCKS authentication", null)
            assertEquals("navi", ok?.userName)
            assertEquals("secret", ok?.password?.let { String(it) })
            assertNull(Authenticator.requestPasswordAuthentication("127.0.0.1", lo, socks.port + 1, "SOCKS5", "", null))
            assertNull(Authenticator.requestPasswordAuthentication("play.example.org", null, 443, "https", "realm", "basic"))
        } finally {
            Authenticator.setDefault(null)
        }
    }
}
