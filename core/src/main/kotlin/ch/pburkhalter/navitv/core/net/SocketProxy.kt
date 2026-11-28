package ch.pburkhalter.navitv.core.net

import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket

/**
 * Where Navi's own raw sockets ([WebSocket]) go. HttpURLConnection asks the default `ProxySelector` by itself; a plain
 * `Socket()` never does on Android, so a tunnel plugin (Tailscale) sets [route] while it is in use. Unset (no tunnel
 * signed in: every TV at home) every socket connects directly, exactly as without this hook.
 */
object SocketProxy {
    /** The proxy for [host]:[port] (SOCKS), or null for a direct connection. Called on the connecting thread. */
    @Volatile var route: ((host: String, port: Int) -> Proxy?)? = null

    /**
     * A socket connected to [host]:[port] within [timeoutMs], through [route]'s proxy when it names one: the name
     * then goes to the proxy unresolved (a tunnel resolves names only it knows).
     */
    fun connect(host: String, port: Int, timeoutMs: Int): Socket {
        val proxy = route?.invoke(host, port)?.takeIf { it.type() == Proxy.Type.SOCKS }
        val s = if (proxy == null) Socket() else Socket(proxy)
        try {
            s.connect(if (proxy == null) InetSocketAddress(host, port) else InetSocketAddress.createUnresolved(host, port), timeoutMs)
        } catch (t: Throwable) {
            try { s.close() } catch (_: Exception) {}
            throw t
        }
        return s
    }
}
