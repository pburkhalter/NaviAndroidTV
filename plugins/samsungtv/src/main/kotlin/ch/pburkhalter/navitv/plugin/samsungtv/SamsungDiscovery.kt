package ch.pburkhalter.navitv.plugin.samsungtv

import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.Found
import ch.pburkhalter.navitv.core.net.Http
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/**
 * Samsung TVs on the home network (docs/plugins.md → Samsung TV → Discovery): an SSDP M-SEARCH to 239.255.255.250:1900
 * for Samsung's remote receiver and DIAL (sent twice against a lost packet), then each responder's device API
 * `http://<ip>:8001/api/v2/` confirms a Samsung TV and gives its name and model. The answers come back unicast; a Wi-Fi
 * multicast lock is held meanwhile where the permission is granted (some Wi-Fi drivers filter otherwise). Blocking,
 * never throws.
 */
internal object SamsungDiscovery {
    private const val TAG = "NaviSamsungTv"
    private const val SSDP_HOST = "239.255.255.250"
    private const val SSDP_PORT = 1900
    val TARGETS = listOf("urn:samsung.com:device:RemoteControlReceiver:1", "urn:dial-multiscreen-org:service:dial:1")

    fun find(context: Context?, timeoutMs: Long): List<Found> {
        val start = System.currentTimeMillis()
        val total = timeoutMs.coerceIn(500, 15_000)
        val end = start + total
        // Listen for two thirds of the time; the device API checks (started as answers come) get the rest.
        val listenEnd = start + total * 2 / 3
        val checks = LinkedHashMap<String, Future<Found?>>()
        val lock = multicastLock(context)
        try {
            DatagramSocket().use { socket ->
                val group = InetAddress.getByName(SSDP_HOST)
                fun search() = TARGETS.forEach { st ->
                    val b = mSearch(st).toByteArray(Charsets.US_ASCII)
                    try { socket.send(DatagramPacket(b, b.size, group, SSDP_PORT)) } catch (e: Exception) { Log.d(TAG, "discovery: M-SEARCH not sent: ${e.message}") }
                }
                search()
                val resendAt = start + total / 4
                var resent = false
                val buf = ByteArray(2048)
                while (true) {
                    val now = System.currentTimeMillis()
                    if (now >= listenEnd) break
                    if (!resent && now >= resendAt) { search(); resent = true }
                    socket.soTimeout = ((if (resent) listenEnd else resendAt) - now).coerceAtLeast(1).toInt()
                    val packet = DatagramPacket(buf, buf.size)
                    try { socket.receive(packet) } catch (e: SocketTimeoutException) { continue }
                    val ip = responder(String(packet.data, packet.offset, packet.length, Charsets.UTF_8), packet.address?.hostAddress) ?: continue
                    if (ip !in checks) checks[ip] = Bg.flows.submit(Callable { confirm(ip, end) })
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "discovery: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            try { lock?.release() } catch (e: Exception) { Log.d(TAG, "discovery: lock: ${e.message}") }
        }
        val out = ArrayList<Found>()
        for ((ip, f) in checks) try {
            f.get((end - System.currentTimeMillis()).coerceAtLeast(1), TimeUnit.MILLISECONDS)?.let { out += it }
        } catch (e: Exception) {
            f.cancel(true)
            Log.d(TAG, "discovery: $ip not confirmed: ${e.javaClass.simpleName}")
        }
        return dedupe(out)
    }

    /** Asks [ip]'s device API whether it is a Samsung TV; null when it is not or did not answer by [end]. */
    private fun confirm(ip: String, end: Long): Found? = try {
        val ms = (end - System.currentTimeMillis()).coerceIn(300, 3000).toInt()
        val r = Http.get("http://${hostPart(ip)}:8001/api/v2/", timeoutMs = ms, maxBytes = 64 * 1024)
        if (r.ok) device(r.text(), ip) else null
    } catch (e: Exception) {
        Log.d(TAG, "discovery: $ip: ${e.javaClass.simpleName}: ${e.message}")
        null
    }

    private fun hostPart(ip: String) = if (':' in ip) "[$ip]" else ip

    /** The M-SEARCH for [st]: answers within MX = 1 s. */
    fun mSearch(st: String) =
        "M-SEARCH * HTTP/1.1\r\nHOST: $SSDP_HOST:$SSDP_PORT\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: $st\r\n\r\n"

    /**
     * The responder's address of an SSDP answer ([text]: `HTTP/1.1 200 OK` with a `LOCATION`), its LOCATION's host,
     * else [source] (the packet's sender); null for anything else (another M-SEARCH, a NOTIFY, garbage).
     */
    fun responder(text: String, source: String?): String? {
        val lines = text.split("\r\n", "\n")
        if (!lines.firstOrNull().orEmpty().trim().uppercase().let { it.startsWith("HTTP/") && " 200" in it }) return null
        val location = lines.firstOrNull { it.substringBefore(':').trim().equals("LOCATION", ignoreCase = true) }
            ?.substringAfter(':')?.trim().orEmpty()
        val host = try { URI(location).host?.trim('[', ']') } catch (e: Exception) { null }
        return host?.takeIf { it.isNotEmpty() } ?: source?.takeIf { it.isNotEmpty() }
    }

    /**
     * A Samsung TV from its `/api/v2/` answer ([json]) at [ip]: „<name> · <model>“ (the name without Samsung's „[TV] “,
     * the model where the name lacks it); null when the answer is no TV's.
     */
    fun device(json: String, ip: String): Found? {
        // The answer may carry control characters, which JSON forbids.
        val d = try { JSONObject(json.filter { it >= ' ' }).optJSONObject("device") } catch (e: Exception) { null } ?: return null
        val type = d.optString("type")
        if (type.isNotEmpty() && !type.contains("TV", ignoreCase = true)) return null
        val name = d.optString("name").trim().removePrefix("[TV]").trim()
        val model = d.optString("modelName").trim().ifEmpty { d.optString("model").trim() }
        val label = when {
            name.isEmpty() && model.isEmpty() -> "Samsung TV"
            name.isEmpty() -> model
            model.isEmpty() || name.contains(model, ignoreCase = true) -> name
            else -> "$name · $model"
        }
        return Found(label, ip)
    }

    /** Several answers for the same TV (both search targets, each round) count once: by address. */
    fun dedupe(found: List<Found>): List<Found> {
        val seen = HashSet<String>()
        return found.filter { seen.add(it.address) }
    }

    /** A held Wi-Fi multicast lock, or null (no Wi-Fi, permission missing): the search goes on without it. */
    private fun multicastLock(context: Context?): WifiManager.MulticastLock? = try {
        val app = context?.applicationContext
        if (app == null || app.checkSelfPermission(android.Manifest.permission.CHANGE_WIFI_MULTICAST_STATE) != PackageManager.PERMISSION_GRANTED) null
        else app.getSystemService(WifiManager::class.java)?.createMulticastLock("navi-ssdp")?.apply { setReferenceCounted(false); acquire() }
    } catch (e: Exception) {
        Log.d(TAG, "discovery: no multicast lock: ${e.message}")
        null
    }
}
