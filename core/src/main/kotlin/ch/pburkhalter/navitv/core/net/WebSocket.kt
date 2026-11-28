package ch.pburkhalter.navitv.core.net

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.security.SecureRandom
import javax.net.ssl.SSLSocket
import android.util.Base64

/**
 * Minimal blocking WebSocket client (RFC 6455): text messages (also fragmented ones), ping/pong, close. Enough for the
 * Samsung TV remote channel and Home Assistant without a library.
 *
 * TLS on a LAN device with a self-signed certificate: trust on first use ([PinningTrustManager]). [pinnedSha256] is the
 * hex SHA-256 of the certificate seen at pairing; when set, any other certificate is rejected. [onCertificate] reports
 * what was seen. With `trustSystem` (a server that may have a public certificate) the system's trust comes first
 * ([Tls.handshake]) and `onTrust` says which one decided.
 */
class WebSocket private constructor(private val socket: Socket, private val frameMs: Int) {
    private val input: InputStream = BufferedInputStream(socket.getInputStream())
    private val output: OutputStream = socket.getOutputStream()
    private val rnd = SecureRandom()
    private var soTimeout = -1
    /** Set once a frame broke off in the middle: the stream is out of step, nothing more can be read. */
    @Volatile private var broken: IOException? = null

    fun sendText(text: String) = sendFrame(0x1, text.toByteArray(Charsets.UTF_8))

    /**
     * Reads the next text message; answers pings on the way. [timeoutMs] bounds the wait for a message to begin: a
     * [SocketTimeoutException] means nothing arrived and the connection is still in step, so the caller may read
     * again. Once a message has begun, the rest must follow within the frame timeout ([FRAME_MS]); otherwise the
     * connection is closed and a plain [IOException] is thrown (a half-read frame would leave the stream out of
     * step). Throws on close.
     */
    fun readText(timeoutMs: Int): String {
        broken?.let { throw IOException(it.message) }
        var text: ByteArrayOutputStream? = null  // a fragmented text message so far
        var skipping = false                     // inside a fragmented binary message (not used here)
        while (true) {
            val b0 = if (text == null && !skipping) {
                timeout(timeoutMs)
                read()  // a timeout here has consumed nothing
            } else midFrame { timeout(maxOf(timeoutMs, frameMs)); read() }
            val fin = (b0 and 0x80) != 0
            val payload = midFrame { timeout(maxOf(timeoutMs, frameMs)); payload() }
            when (b0 and 0x0F) {
                0x1 -> if (fin) return String(payload, Charsets.UTF_8) else text = ByteArrayOutputStream().apply { write(payload) }
                0x0 -> {
                    val t = text
                    if (t != null) {
                        t.write(payload)
                        if (t.size() > MAX_MESSAGE) fail("message too large")
                        if (fin) return String(t.toByteArray(), Charsets.UTF_8)
                    } else if (skipping && fin) skipping = false
                }
                0x2 -> if (!fin) skipping = true
                0x8 -> throw IOException("closed by peer")
                0x9 -> sendFrame(0xA, payload)
                else -> {}  // pong, reserved
            }
        }
    }

    /** The rest of a frame after its first byte (length, mask, payload). */
    private fun payload(): ByteArray {
        val b1 = read()
        var len = (b1 and 0x7F).toLong()
        if (len == 126L) len = ((read() shl 8) or read()).toLong()
        else if (len == 127L) { len = 0; repeat(8) { len = (len shl 8) or read().toLong() } }
        val mask = if ((b1 and 0x80) != 0) ByteArray(4) { read().toByte() } else null
        if (len < 0 || len > MAX_MESSAGE) fail("frame too large")
        val payload = ByteArray(len.toInt())
        var off = 0
        while (off < payload.size) {
            val n = input.read(payload, off, payload.size - off)
            if (n < 0) throw IOException("eof")
            off += n
        }
        if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
        return payload
    }

    /** Runs [block] inside a frame: a timeout there breaks the connection instead of leaving half a frame unread. */
    private inline fun <T> midFrame(block: () -> T): T = try { block() } catch (e: SocketTimeoutException) { fail("timeout inside a frame") }

    private fun fail(why: String): Nothing {
        val e = IOException(why)
        broken = e
        try { socket.close() } catch (_: Exception) {}
        throw e
    }

    private fun timeout(ms: Int) { if (ms != soTimeout) { socket.soTimeout = ms; soTimeout = ms } }

    fun close() {
        try { sendFrame(0x8, ByteArray(0)) } catch (_: Exception) {}
        try { socket.close() } catch (_: Exception) {}
    }

    private fun read(): Int {
        val v = input.read()
        if (v < 0) throw IOException("eof")
        return v
    }

    @Synchronized
    private fun sendFrame(opcode: Int, payload: ByteArray) {
        val out = ByteArrayOutputStream(payload.size + 14)
        out.write(0x80 or opcode)
        val len = payload.size
        when {
            len < 126 -> out.write(0x80 or len)
            len < 65536 -> { out.write(0x80 or 126); out.write(len shr 8); out.write(len and 0xFF) }
            else -> { out.write(0x80 or 127); for (i in 7 downTo 0) out.write(((len.toLong() shr (8 * i)) and 0xFF).toInt()) }
        }
        val mask = ByteArray(4).also { rnd.nextBytes(it) }
        out.write(mask)
        for (i in payload.indices) out.write(payload[i].toInt() xor mask[i % 4].toInt())
        output.write(out.toByteArray())
        output.flush()
    }

    companion object {
        /** How long the rest of a message may take once its first byte arrived (default of `connect`). */
        const val FRAME_MS = 15_000
        /** The largest message accepted (Home Assistant's first state event of many entities stays far below). */
        private const val MAX_MESSAGE = 4_000_000

        /** Opens the connection; on any failure (refused, a changed certificate, no upgrade) the socket is closed. */
        fun connect(
            url: String,
            timeoutMs: Int = 5000,
            pinnedSha256: String? = null,
            frameTimeoutMs: Int = FRAME_MS,
            trustSystem: Boolean = false,
            onTrust: ((Tls.Trust) -> Unit)? = null,
            onCertificate: ((String) -> Unit)? = null,
        ): WebSocket {
            val uri = URI(url)
            val secure = uri.scheme == "wss"
            val port = if (uri.port > 0) uri.port else if (secure) 443 else 80
            // Directly, or through a tunnel's proxy when one routes this host (SocketProxy; only while a tunnel is in use).
            val raw = SocketProxy.connect(uri.host, port, timeoutMs)
            var opened: Socket = raw
            try {
                raw.soTimeout = timeoutMs
                val socket: Socket = when {
                    !secure -> raw
                    trustSystem -> Tls.handshake(raw, uri.host, port, pinnedSha256).let { (s, trust) -> opened = s; onTrust?.invoke(trust); s }
                    else -> {
                        val ctx = Tls.pinnedContext(pinnedSha256, onCertificate)
                        (ctx.socketFactory.createSocket(raw, uri.host, port, true) as SSLSocket).also { opened = it }.apply { startHandshake() }
                    }
                }
                val key = Base64.encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) }, Base64.NO_WRAP)
                val path = (uri.rawPath ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
                val req = "GET $path HTTP/1.1\r\nHost: ${uri.host}:$port\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                    "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n"
                socket.getOutputStream().apply { write(req.toByteArray()); flush() }
                val ws = WebSocket(socket, frameTimeoutMs)
                val status = ws.readHeaders()
                if (!status.contains(" 101")) throw IOException("websocket upgrade failed: $status")
                return ws
            } catch (t: Throwable) {
                // The TLS wrapper once it exists (autoClose closes [raw] too): its close() frees the native SSL state at
                // once instead of leaving it to the finalizer.
                try { opened.close() } catch (_: Exception) {}
                throw t
            }
        }
    }

    private fun readHeaders(): String {
        val sb = StringBuilder()
        var status = ""
        while (true) {
            val c = read()
            if (c == '\n'.code) {
                val line = sb.toString().trimEnd('\r')
                if (status.isEmpty()) status = line
                if (line.isEmpty()) return status
                sb.setLength(0)
            } else sb.append(c.toChar())
            if (sb.length > 8192) throw IOException("header too long")
        }
    }
}
