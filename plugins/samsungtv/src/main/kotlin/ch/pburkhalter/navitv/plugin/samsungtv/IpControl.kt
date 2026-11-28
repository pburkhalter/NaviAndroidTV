package ch.pburkhalter.navitv.plugin.samsungtv

import ch.pburkhalter.navitv.core.net.Tls
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocket

/**
 * Samsung "IP Control": JSON-RPC 2.0 over HTTPS, port 1515 on 2019-and-older TVs, 1516 on 2020+. Local API for
 * input source (`inputSourceControl`: HDMI1..4, TV), power, volume, mute, and state (`getTVStates`).
 *
 * Quirks measured on the QE65Q60R (2019): the server needs compact JSON in a single write together with the
 * headers, insists on `Accept: application/json` (empty reply without it), and its TLS offers only DHE with a weak
 * group or plain RSA key exchange — Android has no DHE, so the client offers the RSA suites. The self-signed
 * certificate is pinned on first use. Keep one instance per TV (host, port, pin): calls then resume the TLS session.
 */
class IpControl(
    val host: String,
    val port: Int,
    val pin: String?,
    private val onCertificate: (String) -> Unit,
) {
    class RpcError(val code: Int, message: String) : IOException(message)

    /** Nothing answers on [port] (closed, IP Remote off, no route): the TV is off or has no IP Control there. */
    class Unreachable(cause: IOException) : IOException(cause.message, cause)

    /** One context per TV: its session cache lets the next call resume the TLS session instead of a full handshake. */
    private val tls by lazy { Tls.pinnedContext(pin, onCertificate) }

    /**
     * Calls [method]; [token] goes into params as AccessToken (omit for createAccessToken). [params] are strings or
     * numbers (`directVolumeControl` takes its volume as a number).
     */
    fun call(method: String, token: String?, params: Map<String, Any> = emptyMap(), timeoutMs: Int = 8000): JSONObject {
        val p = JSONObject()
        if (token != null) p.put("AccessToken", token)
        for ((k, v) in params) p.put(k, v)
        val req = JSONObject().put("jsonrpc", "2.0").put("id", 1).put("method", method)
        if (p.length() > 0) req.put("params", p)
        val body = req.toString().toByteArray()
        val head = "POST / HTTP/1.1\r\nHost: $host:$port\r\nContent-Type: application/json\r\nAccept: application/json\r\n" +
            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        socket(timeoutMs).use { s ->
            s.outputStream.apply { write(head.toByteArray() + body); flush() }
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            val input = s.inputStream
            while (true) {
                val n = try { input.read(buf) } catch (e: java.net.SocketTimeoutException) { -1 }
                if (n < 0) break
                out.write(buf, 0, n)
            }
            val text = out.toString("UTF-8")
            val json = text.substringAfter("\r\n\r\n", "").trim()
            if (json.isEmpty()) throw IOException("IP Control: empty reply")
            val o = JSONObject(json)
            val err = o.optJSONObject("error") ?: if (o.has("code")) o else null
            if (err != null) throw RpcError(err.optInt("code"), err.optString("message", "error"))
            return o.optJSONObject("result") ?: JSONObject()
        }
    }

    /** A TLS socket after the handshake; closed again when connecting or the handshake fails (e.g. a changed pin). */
    private fun socket(timeoutMs: Int): SSLSocket {
        val raw = Socket()
        var opened: Socket = raw
        try {
            try { raw.connect(InetSocketAddress(host, port), 4000) } catch (e: IOException) { throw Unreachable(e) }
            raw.soTimeout = timeoutMs
            val s = tls.socketFactory.createSocket(raw, host, port, true) as SSLSocket
            opened = s
            // Offer the RSA key-exchange suites the TV accepts (it has no ECDHE; Android has no DHE).
            val wanted = listOf(
                "TLS_RSA_WITH_AES_256_GCM_SHA384", "TLS_RSA_WITH_AES_128_GCM_SHA256",
                "TLS_RSA_WITH_AES_256_CBC_SHA", "TLS_RSA_WITH_AES_128_CBC_SHA",
            ).filter { it in s.supportedCipherSuites }
            if (wanted.isNotEmpty()) s.enabledCipherSuites = (s.enabledCipherSuites.toList() + wanted).distinct().toTypedArray()
            s.enabledProtocols = s.supportedProtocols.filter { it == "TLSv1.2" }.toTypedArray().ifEmpty { s.enabledProtocols }
            s.startHandshake()
            return s
        } catch (t: Throwable) {
            // The TLS wrapper once it exists (autoClose closes `raw` too): its close() frees the native SSL state at once.
            try { opened.close() } catch (_: Exception) {}
            throw t
        }
    }
}
