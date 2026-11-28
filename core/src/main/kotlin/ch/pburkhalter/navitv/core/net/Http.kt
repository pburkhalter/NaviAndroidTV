package ch.pburkhalter.navitv.core.net

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.Locale
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Minimal blocking HTTP client for worker threads (HttpURLConnection, no dependencies). */
object Http {
    /** [headers] by lower-case name; a header sent several times has its values joined with ", ". */
    class Response(val code: Int, val body: ByteArray, val headers: Map<String, String> = emptyMap()) {
        val ok get() = code in 200..299
        fun header(name: String): String? = headers[name.lowercase(Locale.ROOT)]
        fun text() = String(body, Charsets.UTF_8)
        fun json(): JSONObject = JSONObject(text())
        fun jsonArray(): JSONArray = JSONArray(text())
    }

    /** The largest body read by default: a bigger one is refused before it fills the low-RAM heap. */
    const val MAX_BYTES = 16L shl 20

    /**
     * One exchange. [timeoutMs] bounds connecting and each read; the whole exchange (headers and body) must also end
     * within [deadlineMs] (default five times [timeoutMs]), so a server that trickles a byte at a time cannot hold a
     * worker thread. A body larger than [maxBytes] fails early ([IOException]): at once when Content-Length says so,
     * else as soon as that much arrived. [followRedirects] false returns a 3xx as it is (its `Location` in
     * [Response.headers]).
     */
    fun request(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: ByteArray? = null,
        contentType: String = "application/json",
        timeoutMs: Int = 6000,
        maxBytes: Long = MAX_BYTES,
        deadlineMs: Long = timeoutMs * 5L,
        followRedirects: Boolean = true,
    ): Response {
        val c = URL(url).openConnection() as HttpURLConnection
        // Disconnecting from another thread aborts a blocked connect or read.
        val overdue = watchdog.schedule({ c.disconnect() }, deadlineMs, TimeUnit.MILLISECONDS)
        val end = System.nanoTime() + deadlineMs * 1_000_000
        try {
            c.requestMethod = method
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.useCaches = false
            c.instanceFollowRedirects = followRedirects
            c.setRequestProperty("Accept", "application/json")
            for ((k, v) in headers) c.setRequestProperty(k, v)
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", contentType)
                c.setFixedLengthStreamingMode(body.size)
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            val length = c.contentLengthLong
            if (length > maxBytes) throw IOException("${c.url.host}: response too large ($length bytes)")
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val bytes = stream?.use { s ->
                val out = ByteArrayOutputStream(if (length in 1..maxBytes) length.toInt() else 16 * 1024)
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = s.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw IOException("${c.url.host}: response larger than $maxBytes bytes")
                    if (System.nanoTime() > end) throw SocketTimeoutException("${c.url.host}: no complete answer in $deadlineMs ms")
                }
                out.toByteArray()
            } ?: ByteArray(0)
            return Response(code, bytes, headersOf(c))
        } catch (e: IOException) {
            // The watchdog's disconnect surfaces as some IOException ("Socket closed", "Canceled"): name the cause.
            if (overdue.isDone && e !is SocketTimeoutException) throw SocketTimeoutException("${c.url.host}: no complete answer in $deadlineMs ms")
            throw e
        } finally {
            overdue.cancel(false)
            c.disconnect()
        }
    }

    fun get(url: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 6000, maxBytes: Long = MAX_BYTES) =
        request("GET", url, headers, timeoutMs = timeoutMs, maxBytes = maxBytes)

    fun postJson(url: String, json: Any?, headers: Map<String, String> = emptyMap()) =
        request("POST", url, headers, (json?.toString() ?: "").toByteArray())

    /** [r] when it succeeded; a 401 throws [Unauthorized] (the stored login was refused), other codes [StatusError]. */
    fun requireOk(r: Response, what: String): Response {
        if (r.code == 401) throw Unauthorized(what)
        if (!r.ok) throw StatusError(r.code, what)
        return r
    }

    /** [requireOk]'s failure: the service answered [code] to [what] (the message, for logs and the API). */
    class StatusError(val code: Int, what: String) : IOException("$what: HTTP $code")

    /** [requireOk]'s 401: an [AuthExpired] ([LoginState] sees it) that [Errors] words as a refused login. */
    class Unauthorized(what: String) : AuthExpired("$what: HTTP 401")

    private fun headersOf(c: HttpURLConnection): Map<String, String> {
        val out = HashMap<String, String>()
        for ((k, v) in c.headerFields) if (k != null && v != null) out[k.lowercase(Locale.ROOT)] = v.joinToString(", ")
        return out
    }

    /** One daemon thread for every request's deadline; it ends after a minute without requests. */
    private val watchdog = ScheduledThreadPoolExecutor(1) { r -> Thread(r, "navi-http-deadline").apply { isDaemon = true } }.apply {
        removeOnCancelPolicy = true
        setKeepAliveTime(60, TimeUnit.SECONDS)
        allowCoreThreadTimeOut(true)
    }
}
