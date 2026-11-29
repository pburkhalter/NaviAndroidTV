package ch.pburkhalter.navitv.plugin.jellyfin

import android.content.Context
import ch.pburkhalter.navitv.core.PlaybackDevice
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.net.Http
import org.json.JSONObject
import java.net.URLDecoder
import java.util.Collections

const val BASE = "http://jellyfin.test:8096"
const val USER = "11111111111111111111111111111111"
const val DEVICE = "0123456789abcdef0123456789abcdef"
const val TOKEN = "test-token-0000"

fun fixture(name: String): String =
    requireNotNull(TestSupport::class.java.getResource("/fixtures/$name")) { "fixture $name" }.readText()

object TestSupport

/**
 * Loads this plugin's English texts into [ch.pburkhalter.navitv.core.I18n] without an Android context, so `t()`
 * answers real texts ("S1 · E2 · Nebelhorn"). Tests run in the module directory.
 */
fun english() {
    val o = JSONObject(java.io.File("src/main/assets/i18n/jellyfin/en.json").readText())
    val map = HashMap<String, String>()
    for (k in o.keys()) map[k] = o.getString(k)
    for (field in listOf("texts", "fallback")) {
        ch.pburkhalter.navitv.core.I18n::class.java.getDeclaredField(field).apply { isAccessible = true }.set(null, map)
    }
}

/** The Swisscom box as the player would measure it (4K, HDR10/HLG, Dolby audio, stereo out). */
val boxDevice = PlaybackDevice(
    name = "Navi TV-Box",
    videoCodecs = setOf("h264", "hevc", "vp9", "mpeg2video"),
    audioCodecs = setOf("aac", "mp3", "ac3", "eac3", "flac", "opus", "vorbis"),
    containers = setOf("mp4", "m4v", "mkv", "webm", "ts", "mov"),
    maxWidth = 3840,
    maxHeight = 2160,
    hdr = setOf("hdr10", "hlg"),
    maxBitrate = 60_000_000,
    maxAudioChannels = 2,
)

class FakeHost(private val secrets: MutableMap<String, String> = mutableMapOf("jellyfin.token" to TOKEN)) : PluginHost {
    val config = JSONObject().put("url", "$BASE/").put("userId", USER).put("deviceId", DEVICE)
    var saves = 0
    override val context: Context get() = throw UnsupportedOperationException("no Android context in JVM tests")
    override fun settings(pluginId: String) = config
    override fun save() { saves++ }
    override fun secret(name: String) = secrets[name].orEmpty()
    override fun setSecret(name: String, value: String?) { if (value == null) secrets.remove(name) else secrets[name] = value }
    override val shellReady = false
    override fun shell(command: String, authWaitMs: Int) = ""
    override val baseUrl = "https://navi.test"
    override fun phoneSetupUrl(pluginId: String) = ""
    override fun launchInBackground(pkg: String, returnAfterMs: Long) {}
    override fun returnToNavi() {}
}

/** One request the plugin made. */
class Req(val method: String, val url: String, val headers: Map<String, String>, val body: String?) {
    val path: String get() = url.removePrefix(BASE).substringBefore('?')
    val params: Map<String, String> get() = url.substringAfter('?', "").split('&').filter { it.isNotEmpty() }
        .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8") }
    val json: JSONObject get() = JSONObject(body ?: "{}")
}

/** Answers by method + path with fixture files; records every request (thread-safe: the plugin asks in parallel). */
class FakeServer {
    val requests: MutableList<Req> = Collections.synchronizedList(ArrayList())
    private val routes = HashMap<String, Pair<Int, String>>()

    fun on(method: String, path: String, fixtureName: String?, code: Int = 200): FakeServer {
        routes["$method $path"] = code to (fixtureName?.let(::fixture) ?: "")
        return this
    }

    /** Answers requests of [path] that carry the query parameter [name] = [value] (before the path's own route). */
    fun onParam(method: String, path: String, name: String, value: String, fixtureName: String?, code: Int = 200): FakeServer {
        routes["$method $path $name=$value"] = code to (fixtureName?.let(::fixture) ?: "")
        return this
    }

    /** Answers requests of [path] with the query parameter [name] = [value] with [body] itself. */
    fun onBodyParam(method: String, path: String, name: String, value: String, body: String): FakeServer {
        routes["$method $path $name=$value"] = 200 to body
        return this
    }

    /** Answers with [body] itself (a fixture changed in the test). */
    fun onBody(method: String, path: String, body: String): FakeServer {
        routes["$method $path"] = 200 to body
        return this
    }

    val transport: (String, String, Map<String, String>, ByteArray?, Int) -> Http.Response = { method, url, headers, body, _ ->
        val r = Req(method, url, headers, body?.let { String(it, Charsets.UTF_8) })
        requests += r
        val byParam = r.params.entries.firstNotNullOfOrNull { (k, v) -> routes["$method ${r.path} $k=$v"] }
        val (code, text) = byParam ?: routes["$method ${r.path}"] ?: (404 to "")
        Http.Response(code, text.toByteArray(Charsets.UTF_8))
    }

    fun only(method: String, path: String): Req = requests.single { it.method == method && it.path == path }
}

fun plugin(server: FakeServer, host: FakeHost = FakeHost()): JellyfinPlugin =
    JellyfinPlugin().apply { init(host); transport = server.transport }
