package ch.pburkhalter.navitv.plugin.spotify

import android.content.Context
import ch.pburkhalter.navitv.core.PluginHost
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder

/** The launcher side for JVM tests: config and secrets in memory, no Android context. */
internal class FakeHost : PluginHost {
    val config = JSONObject()
    val secrets = HashMap<String, String>()
    var saves = 0
    override val context: Context get() = throw UnsupportedOperationException("no Android context in JVM tests")
    override fun settings(pluginId: String): JSONObject = config.optJSONObject(pluginId) ?: JSONObject().also { config.put(pluginId, it) }
    override fun save() { saves++ }
    override fun secret(name: String) = secrets[name].orEmpty()
    override fun setSecret(name: String, value: String?) { if (value == null) secrets.remove(name) else secrets[name] = value }
    override val shellReady = false
    override fun shell(command: String, authWaitMs: Int) = ""
    /** Navi's address (a public https name; a test sets the box's LAN address for the loopback redirect). */
    override var baseUrl = "https://navi.example"
    override fun phoneSetupUrl(pluginId: String) = "$baseUrl/setup#$pluginId"
    override fun launchInBackground(pkg: String, returnAfterMs: Long) {}
    override fun returnToNavi() {}
}

/** Spotify for JVM tests: answers per "METHOD /path" in order (the last answer repeats) and records every call. */
internal class FakeNet : Transport {
    class Call(val method: String, val url: String, val body: String?, val headers: Map<String, String>) {
        private val uri = URI(url)
        val path: String = uri.path
        /** Decoded query parameters. */
        val query: Map<String, String> = uri.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
        }
        fun json() = JSONObject(body!!)
        override fun toString() = "$method $url"
    }

    val calls = ArrayList<Call>()
    private val routes = HashMap<String, ArrayDeque<Reply>>()
    private val servers = HashMap<String, (Call) -> Reply>()

    /** The answers to "[method] [path]" from now on (replaces earlier ones). */
    fun on(method: String, path: String, vararg replies: Reply) {
        routes["$method $path"] = ArrayDeque(replies.toList())
    }

    /** Answers "[method] [path]" from the request itself (e.g. its offset and limit). */
    fun serve(method: String, path: String, answer: (Call) -> Reply) {
        servers["$method $path"] = answer
    }

    /** Calls to the Web API (not the token endpoint). */
    val api get() = calls.filter { it.path.startsWith("/v1/") }

    fun calls(method: String, path: String) = calls.filter { it.method == method && it.path == path }

    override fun request(method: String, url: String, headers: Map<String, String>, body: ByteArray?, contentType: String): Reply {
        val c = Call(method, url, body?.let { String(it, Charsets.UTF_8) }, headers)
        calls += c
        servers["$method ${c.path}"]?.let { return it(c) }
        val q = routes["$method ${c.path}"] ?: throw AssertionError("unexpected request: $c")
        return if (q.size > 1) q.removeFirst() else q.first()
    }
}

internal fun fixture(name: String): ByteArray =
    FakeNet::class.java.getResourceAsStream("/spotify/$name")?.use { it.readBytes() } ?: throw AssertionError("no fixture $name")

internal fun ok(name: String) = Reply(200, fixture(name))

internal fun ok(json: JSONObject) = Reply(200, json.toString().toByteArray())

internal fun status(code: Int, retryAfterS: Long? = null) =
    Reply(code, JSONObject().put("error", JSONObject().put("status", code).put("message", "test")).toString().toByteArray(), retryAfterS)

internal val NO_CONTENT = Reply(204, ByteArray(0))

/** A generated page of [n] simplified tracks (offset paging), for paging tests. */
internal fun trackPage(prefix: String, offset: Int, n: Int, total: Int) = JSONObject()
    .put("total", total).put("offset", offset).put("limit", n)
    .put("items", JSONArray().apply {
        for (i in offset until offset + n) put(JSONObject().put("id", "$prefix$i").put("name", "Track $i").put("type", "track")
            .put("uri", "spotify:track:$prefix$i").put("duration_ms", 100_000 + i).put("is_local", false)
            .put("artists", JSONArray().put(JSONObject().put("id", "art2").put("name", "Various Inventions"))))
    })

/**
 * A generated playlist of [total] entries served by offset and limit; entries where [localAt] is true are local files
 * (left out by the plugin). Track ids are "pl" + the entry's position.
 */
internal fun playlistServer(total: Int, localAt: (Int) -> Boolean): (FakeNet.Call) -> Reply = { c ->
    val offset = c.query["offset"]!!.toInt()
    val limit = c.query["limit"]!!.toInt()
    val items = JSONArray()
    for (i in offset until minOf(total, offset + limit)) {
        val tr = JSONObject().put("type", "track").put("id", "pl$i").put("name", "Entry $i").put("duration_ms", 120_000)
            .put("uri", if (localAt(i)) "spotify:local:a:b:Entry+$i:120" else "spotify:track:pl$i")
            .put("artists", JSONArray().put(JSONObject().put("name", "Invented Band").put("uri", "spotify:artist:art1")))
            .put("album", JSONObject().put("name", "Nordlicht").put("images", JSONArray()))
        items.put(JSONObject().put("is_local", localAt(i)).put("item", tr))
    }
    ok(JSONObject().put("total", total).put("items", items))
}

/** A generated page of [n] saved albums without tracks. */
internal fun albumPage(offset: Int, n: Int, total: Int) = JSONObject()
    .put("total", total).put("offset", offset).put("limit", n)
    .put("items", JSONArray().apply {
        for (i in offset until offset + n) put(JSONObject().put("added_at", "2026-01-01T00:00:00Z").put("album", JSONObject()
            .put("id", "galb$i").put("name", "Album $i").put("uri", "spotify:album:galb$i").put("total_tracks", 10)
            .put("release_date", "2020").put("images", JSONArray())
            .put("artists", JSONArray().put(JSONObject().put("id", "art2").put("name", "Various Inventions")))))
    })
