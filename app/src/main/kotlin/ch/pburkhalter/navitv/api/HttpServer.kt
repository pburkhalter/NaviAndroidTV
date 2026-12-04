package ch.pburkhalter.navitv.api

import android.util.Log
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Parsed HTTP request. [body] holds a small body; on an upload route (see [HttpServer.isUpload]) it is empty and
 * [upload] is the body on disk instead (removed after the answer unless the handler moved it).
 */
class Request(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: ByteArray,
    val remote: InetAddress,
    val upload: File? = null,
) {
    fun header(name: String) = headers[name.lowercase()]
    fun text() = String(body, Charsets.UTF_8)
}

class Response(val status: Int, val contentType: String, val body: ByteArray, val headers: Map<String, String> = emptyMap()) {
    companion object {
        fun json(status: Int, json: Any) = Response(status, "application/json; charset=utf-8", json.toString().toByteArray())
        fun text(status: Int, text: String) = Response(status, "text/plain; charset=utf-8", text.toByteArray())
        fun empty(status: Int) = Response(status, "text/plain", ByteArray(0))
    }
}

/** A request the server answers itself with [status] (malformed, too large, not allowed to upload). */
class HttpError(val status: Int, msg: String) : IOException(msg)

/**
 * Tiny blocking HTTP/1.1 server (one request per connection, small thread pool). Enough for a LAN control API
 * called now and then by Home Assistant; no dependency.
 *
 * Anyone on the LAN can connect, so every connection is bounded: request line and headers within [HEAD_MS] in total (a
 * byte every few seconds does not keep a worker), small bodies within [BODY_MS], the answer taken within [writeMs] (a
 * peer that stops reading is closed), at most [QUEUE] connections waiting for the [WORKERS] workers (more are closed
 * at once), [AddressLimits.REQUESTS] requests per 10 s per client address (then 429, the Tizen app's limit). An upload
 * body is read only after [uploadRefusal] accepted the request's headers, and goes to a file in [uploads]' directory
 * (asked on the server's thread: finding an app's files directory looks at the disk), never into memory. Every answer
 * defaults to no caching, no content sniffing and no referrer; a handler's failure is "internal error" (the
 * detail in the log only).
 *
 * [tls] runs on the server's own thread before it listens (the first start creates the key, ≈ 1 s); null = plain HTTP.
 */
class HttpServer(
    private val port: Int,
    private val uploads: () -> File,
    private val tls: () -> javax.net.ssl.SSLContext?,
    /** Why an upload may not send its body (the answer then, the body is never read); null = it may. */
    private val uploadRefusal: (Request) -> Response?,
    private val handler: (Request) -> Response,
    /** How long a peer may take to read an answer of that many bytes: [WRITE_MS] plus the time at [MIN_RATE] (the 10 MB APK: about 3 min). */
    private val writeMs: (Int) -> Long = { size -> WRITE_MS + size / MIN_RATE },
) {
    @Volatile private var server: ServerSocket? = null
    @Volatile private var running = false
    private val stopped = CountDownLatch(1)
    private val requests = AddressLimits(AddressLimits.REQUESTS, AddressLimits.REQUESTS_MS)
    private val pool = ThreadPoolExecutor(WORKERS, WORKERS, 30, TimeUnit.SECONDS, ArrayBlockingQueue(QUEUE)) { r -> Thread(r, "navi-api") }
        .apply { allowCoreThreadTimeOut(true) }
    /** Write deadlines ([write]): at most one per worker, a thread each, so one slow close never delays another's. */
    private val writeWatch = ScheduledThreadPoolExecutor(WORKERS) { r -> Thread(r, "navi-api-write").apply { isDaemon = true } }.apply {
        removeOnCancelPolicy = true
        setKeepAliveTime(30, TimeUnit.SECONDS)
        allowCoreThreadTimeOut(true)
    }

    fun start() {
        synchronized(this) {
            if (running || stopped.count == 0L) return
            running = true
        }
        Thread(::run, "navi-api-accept").start()
    }

    /** Closes the port and lets the workers finish their requests; safe before [start] finished binding. */
    fun stop() {
        synchronized(this) {
            running = false
            try { server?.close() } catch (_: Exception) {}
            server = null
        }
        stopped.countDown()
        pool.shutdown()
        // Deadlines already armed still fire (the default policy); nothing new is scheduled.
        writeWatch.shutdown()
    }

    /** [uploads], set by [run] before it accepts a connection. */
    @Volatile private lateinit var uploadDir: File

    private fun run() {
        uploadDir = uploads()
        uploadDir.mkdirs()
        // Uploads a killed process left behind.
        uploadDir.listFiles()?.forEach { it.delete() }
        val ctx = try { tls() } catch (e: Exception) { Log.w(TAG, "TLS: ${e.message}"); null }
        var retry = 1000L
        while (running) {
            val ss = try { listen(ctx) } catch (e: Exception) {
                // The port may still be held by the previous process (a restart): try again, more slowly each time.
                Log.w(TAG, "API cannot listen on :$port (${e.message}); again in ${retry / 1000} s")
                if (stopped.await(retry, TimeUnit.MILLISECONDS)) break
                retry = minOf(retry * 2, 60_000L)
                continue
            }
            retry = 1000L
            synchronized(this) {
                if (!running) { try { ss.close() } catch (_: Exception) {}; return }
                server = ss
            }
            Log.i(TAG, "API listening on :$port (${if (ctx != null) "https" else "http"})")
            ss.use { accept(it) }
        }
    }

    private fun listen(ctx: javax.net.ssl.SSLContext?): ServerSocket {
        val ss = ctx?.serverSocketFactory?.createServerSocket() ?: ServerSocket()
        (ss as? javax.net.ssl.SSLServerSocket)?.let { s ->
            s.enabledProtocols = s.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
        }
        try {
            ss.reuseAddress = true
            ss.bind(java.net.InetSocketAddress(port))
        } catch (e: Exception) { ss.close(); throw e }
        return ss
    }

    private fun accept(ss: ServerSocket) {
        var pause = 50L
        while (running && !ss.isClosed) {
            val s = try { ss.accept() } catch (e: IOException) {
                if (!running || ss.isClosed) return
                // E.g. out of file descriptors: wait instead of spinning a core on the error.
                Log.d(TAG, "accept: ${e.message}")
                if (stopped.await(pause, TimeUnit.MILLISECONDS)) return
                pause = minOf(pause * 2, 2000L)
                continue
            }
            pause = 50L
            try { pool.execute { serve(s) } } catch (e: RejectedExecutionException) {
                try { s.close() } catch (_: Exception) {}
            }
        }
    }

    private fun serve(s: Socket) {
        var file: File? = null
        s.use { sock ->
            try {
                val deadline = DeadlineInput(sock.getInputStream(), { sock.soTimeout = it }, HEAD_MS)
                val input = BufferedInputStream(deadline)
                val head = try { Http1.head(input) ?: return } catch (e: HttpError) { write(sock, error(e)); return }
                if (!requests.take(sock.inetAddress.hostAddress ?: "?", System.currentTimeMillis())) {
                    write(sock, error(HttpError(429, "too many requests"))); return
                }
                val req = if (head.method == "PUT" && isUpload(head.path)) {
                    if (head.length > MAX_UPLOAD) { write(sock, error(HttpError(413, "body too large"))); return }
                    val bare = head.request(ByteArray(0), sock.inetAddress, null)
                    uploadRefusal(bare)?.let { write(sock, it); return }
                    if (head.header("expect").equals("100-continue", ignoreCase = true)) sock.getOutputStream().apply { write(CONTINUE); flush() }
                    deadline.extend(UPLOAD_MS)
                    val f = File.createTempFile("upload", ".tmp", uploadDir).also { file = it }
                    f.outputStream().use { Http1.copy(input, it, head.length) }
                    head.request(ByteArray(0), sock.inetAddress, f)
                } else {
                    if (head.length > MAX_SMALL) { write(sock, error(HttpError(413, "body too large"))); return }
                    deadline.extend(BODY_MS)
                    head.request(Http1.body(input, head.length.toInt()), sock.inetAddress, null)
                }
                val res = try { handler(req) } catch (e: Exception) {
                    Log.w(TAG, "handler failed", e)
                    Response.json(500, org.json.JSONObject().put("ok", false).put("error", "internal error"))
                }
                write(sock, res)
            } catch (e: Exception) {
                Log.d(TAG, "connection: ${e.message}")
            } finally {
                file?.delete()
            }
        }
    }

    private fun error(e: HttpError) = Response.json(e.status, org.json.JSONObject().put("ok", false).put("error", e.message))

    private fun write(sock: Socket, r: Response) {
        val reason = when (r.status) {
            200 -> "OK"; 202 -> "Accepted"; 204 -> "No Content"; 400 -> "Bad Request"; 401 -> "Unauthorized"
            303 -> "See Other"; 403 -> "Forbidden"; 404 -> "Not Found"; 405 -> "Method Not Allowed"; 409 -> "Conflict"
            413 -> "Content Too Large"; 429 -> "Too Many Requests"; 431 -> "Request Header Fields Too Large"
            500 -> "Internal Server Error"; 502 -> "Bad Gateway"; 503 -> "Service Unavailable"
            else -> "Status"
        }
        val head = StringBuilder()
            .append("HTTP/1.1 ").append(r.status).append(' ').append(reason).append("\r\n")
            .append("Content-Type: ").append(r.contentType).append("\r\n")
            .append("Content-Length: ").append(r.body.size).append("\r\n")
            .append("Connection: close\r\nX-Content-Type-Options: nosniff\r\n")
        if (r.headers.keys.none { it.equals("Referrer-Policy", ignoreCase = true) })
            head.append("Referrer-Policy: no-referrer\r\n")
        // Nothing is kept by a browser or proxy (pages with config values, tokens), but what says otherwise (proxied pictures).
        if ("Cache-Control" !in r.headers) head.append("Cache-Control: no-store\r\n")
        for ((k, v) in r.headers) head.append(k).append(": ").append(v).append("\r\n")
        head.append("\r\n")
        val out = sock.getOutputStream()
        // soTimeout bounds reads only: a peer that stops taking the answer (a TV switched off during the APK download, a
        // LAN client that never reads) would hold this worker until TCP gives up, many minutes. Past the deadline the
        // socket is closed, which ends the blocked write.
        val overdue = writeWatch.schedule({ try { sock.close() } catch (_: Exception) {} }, writeMs(r.body.size), TimeUnit.MILLISECONDS)
        try {
            out.write(head.toString().toByteArray())
            out.write(r.body)
            out.flush()
        } finally {
            overdue.cancel(false)
        }
    }

    companion object {
        const val TAG = "NaviApi"
        const val MAX_UPLOAD = 25L * 1024 * 1024 // own music file upload
        const val MAX_SMALL = 64 * 1024
        const val HEAD_MS = 10_000L
        const val BODY_MS = 10_000L
        const val UPLOAD_MS = 180_000L
        const val WRITE_MS = 15_000L
        /** The slowest reader still served, in bytes per millisecond (64 KB/s). */
        const val MIN_RATE = 64L
        const val WORKERS = 3
        const val QUEUE = 16
        val UPLOADS = setOf("/setup/music", "/api/v1/music")
        /** Upload routes with an id after the prefix (a weather picture: `/api/v1/weather/day-clear`). */
        val UPLOAD_PREFIXES = listOf("/setup/weather/", "/api/v1/weather/")

        /** Whether a PUT to [path] is an upload ([UPLOADS], [UPLOAD_PREFIXES]): its body goes to a file. */
        fun isUpload(path: String) = path in UPLOADS || UPLOAD_PREFIXES.any { path.startsWith(it) && path.length > it.length }
        private val CONTINUE = "HTTP/1.1 100 Continue\r\n\r\n".toByteArray()
    }
}

/**
 * [inner] with one deadline for everything read through it: before each read the remaining time becomes the socket's
 * timeout ([setTimeout]), and past the deadline a read fails at once. [extend] starts a new deadline (for the body).
 */
internal class DeadlineInput(private val inner: InputStream, private val setTimeout: (Int) -> Unit, ms: Long) : InputStream() {
    private var until = System.nanoTime() + ms * 1_000_000

    fun extend(ms: Long) { until = System.nanoTime() + ms * 1_000_000 }

    private fun arm() {
        val left = (until - System.nanoTime()) / 1_000_000
        if (left <= 0) throw SocketTimeoutException("deadline passed")
        setTimeout(left.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
    }

    override fun read(): Int { arm(); return inner.read() }
    override fun read(b: ByteArray, off: Int, len: Int): Int { arm(); return inner.read(b, off, len) }
    override fun available(): Int = inner.available()
    override fun close() = inner.close()
}

/** HTTP/1.1 request parsing, without sockets (tested on the JVM). */
internal object Http1 {
    const val MAX_LINE = 8192
    const val MAX_HEADERS = 100

    class Head(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val length: Long) {
        fun header(name: String) = headers[name.lowercase()]
        fun request(body: ByteArray, remote: InetAddress, upload: File?) = Request(method, path, query, headers, body, remote, upload)
    }

    /** Request line and headers; null when the connection closed before a request. Throws [HttpError] when malformed. */
    fun head(input: InputStream): Head? {
        val requestLine = line(input) ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 2 || parts[0].isEmpty() || !parts[1].startsWith("/")) throw HttpError(400, "bad request line")
        val headers = HashMap<String, String>()
        var n = 0
        while (true) {
            val l = line(input) ?: break
            if (l.isEmpty()) break
            if (++n > MAX_HEADERS) throw HttpError(431, "too many headers")
            val i = l.indexOf(':')
            if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
        }
        val length = headers["content-length"]?.let { it.toLongOrNull()?.takeIf { n -> n >= 0 } ?: throw HttpError(400, "bad Content-Length") } ?: 0L
        val target = parts[1]
        val q = target.indexOf('?')
        val path = if (q >= 0) target.substring(0, q) else target
        return Head(parts[0].uppercase(), path, if (q >= 0) query(target.substring(q + 1)) else emptyMap(), headers, length)
    }

    fun query(s: String): Map<String, String> {
        val out = HashMap<String, String>()
        for (kv in s.split('&')) {
            val e = kv.indexOf('=')
            if (e > 0) try {
                out[URLDecoder.decode(kv.substring(0, e), "UTF-8")] = URLDecoder.decode(kv.substring(e + 1), "UTF-8")
            } catch (ex: IllegalArgumentException) { throw HttpError(400, "bad query") }
        }
        return out
    }

    /** Exactly [len] bytes; a body that ends early is an error (never a half-read upload or JSON). */
    fun body(input: InputStream, len: Int): ByteArray {
        val body = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = input.read(body, off, len - off)
            if (n < 0) throw IOException("body ended after $off of $len bytes")
            off += n
        }
        return body
    }

    /** Copies exactly [len] bytes from [input] to [out]. */
    fun copy(input: InputStream, out: java.io.OutputStream, len: Long) {
        val buf = ByteArray(64 * 1024)
        var left = len
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) throw IOException("upload ended ${len - left} of $len bytes in")
            out.write(buf, 0, n)
            left -= n
        }
    }

    /** One line (CRLF or LF), null at the end of the stream; longer than [MAX_LINE] is an error. */
    fun line(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val c = input.read()
            if (c < 0) return if (out.size() == 0) null else out.toString("UTF-8")
            if (c == '\n'.code) return out.toString("UTF-8").trimEnd('\r')
            out.write(c)
            if (out.size() > MAX_LINE) throw HttpError(431, "line too long")
        }
    }
}
