package ch.pburkhalter.navitv.plugin.jellyfin

import android.util.Log
import ch.pburkhalter.navitv.core.Found
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URI

/**
 * Jellyfin's client discovery (docs/plugins.md → Jellyfin → Discovery): the text `who is JellyfinServer?` as a UDP
 * broadcast to port 7359 (255.255.255.255 and each interface's own broadcast address, sent twice against a lost
 * packet); every server answers the sender directly with `{"Address":"http://…:8096","Id":"…","Name":"…"}`. The
 * answers are unicast, so no Wi-Fi multicast lock is needed. Blocking, never throws.
 */
internal object JfDiscovery {
    private const val TAG = "NaviJellyfin"
    const val PORT = 7359
    const val ASK = "who is JellyfinServer?"

    fun find(timeoutMs: Long): List<Found> {
        val start = System.currentTimeMillis()
        val total = timeoutMs.coerceIn(300, 15_000)
        val end = start + total
        // A second round after a third of the time, for a packet lost on the way out.
        val resendAt = start + total / 3
        val answers = ArrayList<Pair<String, Found>>()
        try {
            DatagramSocket().use { socket ->
                socket.broadcast = true
                val targets = broadcastAddresses()
                send(socket, targets)
                var resent = false
                val buf = ByteArray(4096)
                while (true) {
                    val now = System.currentTimeMillis()
                    if (now >= end) break
                    if (!resent && now >= resendAt) { send(socket, targets); resent = true }
                    socket.soTimeout = ((if (resent) end else resendAt) - now).coerceAtLeast(1).toInt()
                    val packet = DatagramPacket(buf, buf.size)
                    try { socket.receive(packet) } catch (e: SocketTimeoutException) { continue }
                    parse(String(packet.data, packet.offset, packet.length, Charsets.UTF_8))?.let { answers += it }
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "discovery: ${e.javaClass.simpleName}: ${e.message}")
        }
        return dedupe(answers)
    }

    private fun send(socket: DatagramSocket, targets: List<InetAddress>) {
        val bytes = ASK.toByteArray(Charsets.US_ASCII)
        for (a in targets) try {
            socket.send(DatagramPacket(bytes, bytes.size, a, PORT))
        } catch (e: Exception) {
            Log.d(TAG, "discovery: no broadcast to ${a.hostAddress}: ${e.message}")
        }
    }

    /** 255.255.255.255 plus each running IPv4 interface's own broadcast address (some routers drop the limited one). */
    private fun broadcastAddresses(): List<InetAddress> {
        val out = LinkedHashSet<InetAddress>()
        out += InetAddress.getByAddress(byteArrayOf(-1, -1, -1, -1))
        try {
            for (nif in NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()) {
                if (!nif.isUp || nif.isLoopback) continue
                for (ia in nif.interfaceAddresses) if (ia.address is Inet4Address) ia.broadcast?.let { out += it }
            }
        } catch (e: Exception) {
            Log.d(TAG, "discovery: interfaces: ${e.message}")
        }
        return out.toList()
    }

    /** One server's answer as (its id, what was found); null for anything else (another program on the port). */
    fun parse(text: String): Pair<String, Found>? {
        val o = try { JSONObject(text.trim()) } catch (e: Exception) { return null }
        val address = cleanUrl(o.optString("Address")) ?: return null
        val name = o.optString("Name").trim().ifEmpty { URI(address).host ?: address }
        val id = o.optString("Id").trim().ifEmpty { address }
        return id to Found(name, address)
    }

    /** The first answer per server id (a server answers each broadcast address it got), in the order they came. */
    fun dedupe(answers: List<Pair<String, Found>>): List<Found> {
        val seen = HashSet<String>()
        return answers.filter { seen.add(it.first.lowercase()) }.map { it.second }
    }

    /** [raw] as a server address (`http(s)://host[:port][/path]`, no trailing slash), or null when it is none. */
    fun cleanUrl(raw: String): String? {
        val v = raw.trim()
        if (v.isEmpty() || v.any { it.isWhitespace() || it.code < 0x20 }) return null
        val u = try { URI(v) } catch (e: Exception) { return null }
        val scheme = u.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        val authority = u.rawAuthority
        if (authority.isNullOrEmpty() || '@' in authority || u.host.isNullOrEmpty() || u.rawQuery != null || u.rawFragment != null) return null
        return v.trimEnd('/')
    }
}
