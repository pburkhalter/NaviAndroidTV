package ch.pburkhalter.navitv.plugin.spotify

import ch.pburkhalter.navitv.core.net.Http
import org.json.JSONObject
import java.io.IOException

/** One HTTP exchange; [retryAfterS] is the `Retry-After` header in seconds (sent with 429), null when absent. */
internal class Reply(val code: Int, val body: ByteArray, val retryAfterS: Long? = null) {
    val ok get() = code in 200..299
    fun json() = JSONObject(String(body, Charsets.UTF_8))
}

/** The plugin's HTTP (accounts and Web API), a seam for the unit tests. */
internal fun interface Transport {
    fun request(method: String, url: String, headers: Map<String, String>, body: ByteArray?, contentType: String): Reply
}

/** A refused Web API call with its HTTP status (429 also when Navi holds back on its own while a wait lasts). */
internal class SpotifyException(val code: Int, message: String) : IOException(message)

/** Core's [Http] (blocking, for worker threads); a 429's `Retry-After` comes from its response headers. */
internal object UrlTransport : Transport {
    override fun request(method: String, url: String, headers: Map<String, String>, body: ByteArray?, contentType: String): Reply {
        val r = Http.request(method, url, headers, body, contentType)
        return Reply(r.code, r.body, r.header("Retry-After")?.trim()?.toLongOrNull())
    }
}
