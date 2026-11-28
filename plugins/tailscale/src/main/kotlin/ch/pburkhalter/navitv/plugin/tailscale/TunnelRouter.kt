package ch.pburkhalter.navitv.plugin.tailscale

import android.os.Looper
import android.util.Log
import ch.pburkhalter.navitv.core.net.SocketProxy
import java.io.IOException
import java.net.Authenticator
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Navi's side of the routing, [install]ed only while Tailscale is on and in use (the plugin [uninstall]s it when it is
 * switched off or signed out): a [ProxySelector] that sends http(s) for tailnet hosts ([TunnelRules]) through the
 * node's SOCKS5 proxy, an [Authenticator] that answers that proxy's login and nothing else, and the same rule for raw
 * sockets ([SocketProxy], the WebSocket). Every other host goes the way it went before (the previous selector: direct,
 * or the system's proxy). HttpURLConnection — core Http, the images, the player's MediaHTTPConnection — passes a SOCKS
 * host unresolved, so the node resolves names only it knows. It stays while the node rests: a request for a tailnet
 * host wakes the node instead of going directly.
 *
 * A name is resolved once per [TTL_MS] (cached; never on the main thread: there it counts as direct until a worker has
 * looked it up); the lookup thread ends after a minute without lookups.
 */
internal class TunnelRouter(
    private val gate: Gate,
    private val resolve: (String) -> Array<InetAddress> = { InetAddress.getAllByName(it) },
    private val onMainThread: () -> Boolean = { Looper.myLooper() == Looper.getMainLooper() },
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    /** What the router needs from the plugin. */
    interface Gate {
        /** Tailscale on and signed in (or signing in): tailnet hosts go through it. */
        val routing: Boolean
        /** Hosts the person listed for the tunnel (the field „Über Tailscale“), normalized: always through it. */
        fun listed(): Collection<String>
        /** The media library's server, normalized: through the tunnel unless it is on the local network. */
        fun preferred(): Collection<String>
        /** The tailnet's MagicDNS suffix (e.g. tail1234.ts.net, or Headscale's base domain), if known. */
        val magicSuffix: String?
        /**
         * The proxy's address: brings a resting node up and waits up to [waitMs] while it connects (0 on the main
         * thread). Null when there is none.
         */
        fun proxy(waitMs: Long): InetSocketAddress?
        /** The proxy's user and password while it runs. */
        val credential: Pair<String, String>?
    }

    private class Seen(val tailnet: Boolean, val until: Long)
    private val seen = ConcurrentHashMap<String, Seen>()
    private val lookups = ThreadPoolExecutor(1, 1, 60, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread(r, "navi-tailnet-dns").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }
    @Volatile private var proxyObj: Proxy? = null
    private var selector: Selector? = null
    private val route: (String, Int) -> Proxy? = { host, _ -> proxyFor(host) }

    /** Navi's connections start asking the router (main thread). */
    fun install() {
        if (selector != null) return
        selector = Selector(ProxySelector.getDefault()).also { ProxySelector.setDefault(it) }
        Authenticator.setDefault(Login())
        SocketProxy.route = route
        Log.i(TAG, "routing installed")
    }

    /** Every connection goes the way it went before [install] (main thread). */
    fun uninstall() {
        val s = selector ?: return
        selector = null
        if (ProxySelector.getDefault() === s) ProxySelector.setDefault(s.previous)
        // Navi sets no other Authenticator; none answered before.
        Authenticator.setDefault(null)
        if (SocketProxy.route === route) SocketProxy.route = null
        proxyObj = null
        forget()
        Log.i(TAG, "routing removed")
    }

    /** The SOCKS proxy for [host], or null for the usual way. */
    fun proxyFor(host: String): Proxy? {
        if (!gate.routing) return null
        val tailnet = when (TunnelRules.byHost(host, gate.listed(), gate.magicSuffix, gate.preferred())) {
            TunnelRules.ByHost.TAILNET -> true
            TunnelRules.ByHost.DIRECT -> false
            TunnelRules.ByHost.RESOLVE -> byDns(TunnelRules.normalize(host) ?: return null, prefer = false)
            TunnelRules.ByHost.PREFER -> byDns(TunnelRules.normalize(host) ?: return null, prefer = true)
        }
        if (!tailnet) return null
        val addr = gate.proxy(if (onMainThread()) 0 else WAIT_MS) ?: return null
        proxyObj?.let { if (it.address() == addr) return it }
        return Proxy(Proxy.Type.SOCKS, addr).also { proxyObj = it }
    }

    /** [decide] from the host's addresses (cached; a name that does not resolve: shorter). */
    private fun byDns(host: String, prefer: Boolean): Boolean {
        val key = if (prefer) "+$host" else host
        val t = now()
        seen[key]?.let { if (it.until > t) return it.tailnet }
        if (onMainThread()) {
            lookups.execute { lookup(host, key, prefer) }
            return false
        }
        return lookup(host, key, prefer)
    }

    private fun lookup(host: String, key: String, prefer: Boolean): Boolean {
        val (tailnet, ttl) = try {
            decide(resolve(host), prefer) to TTL_MS
        } catch (e: UnknownHostException) {
            decide(null, prefer) to UNKNOWN_TTL_MS
        } catch (e: Exception) {
            false to UNKNOWN_TTL_MS
        }
        if (seen.size > MAX_SEEN) seen.clear()
        seen[key] = Seen(tailnet, now() + ttl)
        return tailnet
    }

    /** Forgets what names resolved to (the tailnet or the network changed). */
    fun forget() = seen.clear()

    internal inner class Selector(val previous: ProxySelector?) : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> {
            val host = uri?.host
            val scheme = uri?.scheme
            if (host != null && (scheme.equals("https", true) || scheme.equals("http", true))) proxyFor(host)?.let { return listOf(it) }
            return previous?.select(uri) ?: DIRECT
        }

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
            if (sa is InetSocketAddress && sa == proxyObj?.address()) { Log.d(TAG, "proxy connect failed: ${ioe?.message}"); return }
            previous?.connectFailed(uri, sa, ioe)
        }
    }

    /** The proxy's login (the SOCKS5 user and password of this run), for that proxy only; every other request: none. */
    internal inner class Login : Authenticator() {
        override fun getPasswordAuthentication(): PasswordAuthentication? {
            if (requestingProtocol?.startsWith("SOCKS", ignoreCase = true) != true) return null
            val addr = proxyObj?.address() as? InetSocketAddress ?: return null
            if (requestingPort != addr.port || requestingSite?.isLoopbackAddress == false) return null
            val (user, pass) = gate.credential ?: return null
            return PasswordAuthentication(user, pass.toCharArray())
        }
    }

    internal companion object {
        /**
         * A name by its addresses ([addrs] null: it does not resolve): through the tunnel when it resolves into the tailnet
         * or not at all (only MagicDNS knows it); the media library's server ([prefer]) also when it resolves elsewhere,
         * unless only to the local network.
         */
        fun decide(addrs: Array<InetAddress>?, prefer: Boolean): Boolean = when {
            addrs == null -> true
            addrs.any(TunnelRules::isTailnet) -> true
            prefer -> addrs.isEmpty() || !addrs.all(TunnelRules::isLocal)
            else -> false
        }

        private const val TAG = "NaviTailnet"
        /** How long a request waits for a resting or connecting node (a start takes 1–3 s). */
        private const val WAIT_MS = 10_000L
        private const val TTL_MS = 5 * 60_000L
        private const val UNKNOWN_TTL_MS = 30_000L
        private const val MAX_SEEN = 256
        private val DIRECT = listOf(Proxy.NO_PROXY)
    }
}
