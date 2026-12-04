package ch.pburkhalter.navitv.plugin.homeassistant

import android.content.Context
import android.content.pm.PackageManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import ch.pburkhalter.navitv.core.Found
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Home Assistant on the home network (docs/plugins.md → Home Assistant → Discovery): mDNS `_home-assistant._tcp`
 * through the system's [NsdManager]; each service found is resolved one at a time (Android 12–13 allow one resolve at a
 * time) and named by its TXT records (`location_name`, `internal_url` / `base_url`, `uuid`). A Wi-Fi multicast lock is
 * held meanwhile where the permission is granted. Blocking (the caller's worker; NsdManager calls back on its own
 * thread), never throws.
 */
internal object HaDiscovery {
    private const val TAG = "NaviHA"
    const val TYPE = "_home-assistant._tcp"
    /** The longest one resolve may take. */
    private const val RESOLVE_MS = 2000L

    fun find(context: Context?, timeoutMs: Long): List<Found> {
        val app = context?.applicationContext ?: return emptyList()
        val end = System.currentTimeMillis() + timeoutMs.coerceIn(500, 15_000)
        val nsd = try { app.getSystemService(NsdManager::class.java) } catch (e: Exception) { null } ?: return emptyList()
        val queue = LinkedBlockingQueue<NsdServiceInfo>()
        val stop = NsdServiceInfo()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onServiceFound(info: NsdServiceInfo) { queue.offer(info) }
            override fun onServiceLost(info: NsdServiceInfo) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.d(TAG, "discovery: not started ($errorCode)")
                queue.offer(stop)
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        val lock = multicastLock(app)
        var started = false
        val answers = ArrayList<Pair<String, Found>>()
        try {
            nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            started = true
            val asked = HashSet<String>()
            while (true) {
                val left = end - System.currentTimeMillis()
                if (left <= 0) break
                val info = queue.poll(left, TimeUnit.MILLISECONDS) ?: break
                if (info === stop) { started = false; break }
                if (!asked.add(info.serviceName.orEmpty())) continue
                resolve(nsd, info, end)?.let { r -> found(r)?.let { answers += it } }
            }
        } catch (e: Exception) {
            Log.d(TAG, "discovery: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            if (started) try { nsd.stopServiceDiscovery(listener) } catch (e: Exception) { Log.d(TAG, "discovery: stop: ${e.message}") }
            try { lock?.release() } catch (e: Exception) { Log.d(TAG, "discovery: lock: ${e.message}") }
        }
        return dedupe(answers)
    }

    /** [info] resolved (host, port, TXT), or null when it fails or takes longer than [RESOLVE_MS] / until [end]. */
    @Suppress("DEPRECATION") // resolveService: its successor (API 34) is not on the box's Android 12.
    private fun resolve(nsd: NsdManager, info: NsdServiceInfo, end: Long): NsdServiceInfo? {
        val done = CountDownLatch(1)
        var out: NsdServiceInfo? = null
        try {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(si: NsdServiceInfo, errorCode: Int) {
                    Log.d(TAG, "discovery: resolve failed ($errorCode)")
                    done.countDown()
                }
                override fun onServiceResolved(si: NsdServiceInfo) { out = si; done.countDown() }
            })
            done.await((end - System.currentTimeMillis()).coerceIn(1, RESOLVE_MS), TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            Log.d(TAG, "discovery: resolve: ${e.message}")
        }
        return out
    }

    @Suppress("DEPRECATION") // host: hostAddresses (API 34) is preferred where there.
    private fun found(si: NsdServiceInfo): Pair<String, Found>? {
        val ip: InetAddress? = if (Build.VERSION.SDK_INT >= 34) si.hostAddresses.firstOrNull { it is Inet4Address } ?: si.hostAddresses.firstOrNull() else si.host
        val txt = HashMap<String, String>()
        for ((k, v) in si.attributes.orEmpty()) if (v != null) txt[k] = String(v, Charsets.UTF_8)
        return found(si.serviceName.orEmpty(), txt, ip?.hostAddress, si.port)
    }

    /**
     * One Home Assistant as (its id, what was found) from its service [name], [txt] records and resolved [ip] / [port]:
     * named by `location_name`, addressed by `internal_url`, else `base_url`, else `http://<ip>:<port>`; a `.local` name
     * in the URL becomes [ip] (Android 12 resolves no mDNS names). Null when no address comes out.
     */
    fun found(name: String, txt: Map<String, String>, ip: String?, port: Int): Pair<String, Found>? {
        val hostIp = ip?.substringBefore('%')?.takeIf { it.isNotEmpty() }
        val url = listOf("internal_url", "base_url").firstNotNullOfOrNull { k -> txt[k]?.let { cleanUrl(it) } }?.let { u -> localToIp(u, hostIp) }
            ?: hostIp?.takeIf { port in 1..65535 }?.let { "http://${hostPart(it)}:$port" }
            ?: return null
        val label = txt["location_name"]?.trim()?.takeIf { it.isNotEmpty() } ?: unescape(name).trim().ifEmpty { "Home Assistant" }
        val id = txt["uuid"]?.trim()?.takeIf { it.isNotEmpty() } ?: url
        return id to Found(label, url)
    }

    /** The first answer per installation (`uuid`), in the order they came. */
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

    /** [url] with a `.local` host replaced by [ip] (port and path kept); unchanged otherwise. */
    private fun localToIp(url: String, ip: String?): String {
        if (ip == null) return url
        val u = URI(url)
        if (!u.host.orEmpty().lowercase().trimEnd('.').endsWith(".local")) return url
        return "${u.scheme}://${hostPart(ip)}${if (u.port != -1) ":${u.port}" else ""}${u.rawPath.orEmpty()}".trimEnd('/')
    }

    private fun hostPart(ip: String) = if (':' in ip) "[$ip]" else ip

    /** DNS-SD's escapes in a service name (`Home\032Assistant` → „Home Assistant“). */
    fun unescape(name: String): String =
        Regex("\\\\(\\d{3})|\\\\(.)").replace(name) { m -> m.groupValues[1].takeIf { it.isNotEmpty() }?.toInt()?.toChar()?.toString() ?: m.groupValues[2] }

    /** A held Wi-Fi multicast lock, or null (no Wi-Fi, permission missing): the search goes on without it. */
    private fun multicastLock(app: Context): WifiManager.MulticastLock? = try {
        if (app.checkSelfPermission(android.Manifest.permission.CHANGE_WIFI_MULTICAST_STATE) != PackageManager.PERMISSION_GRANTED) null
        else app.getSystemService(WifiManager::class.java)?.createMulticastLock("navi-mdns")?.apply { setReferenceCounted(false); acquire() }
    } catch (e: Exception) {
        Log.d(TAG, "discovery: no multicast lock: ${e.message}")
        null
    }
}
