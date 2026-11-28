package ch.pburkhalter.navitv.api

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * One https GET for the image proxy that never reaches into the home network. The host is resolved once, every address
 * must be public ([isPublic]), and the socket connects to that checked address: a second lookup (as an HTTP client
 * makes) could answer differently (DNS rebinding). TLS, SNI and the certificate check still use the host name.
 * Redirects are followed by hand, each hop checked the same way. One deadline for the answer, at most `maxBytes`.
 */
internal object PublicFetch {
    class Result(val code: Int, val body: ByteArray)
    /** Not fetched: the URL is not https (or malformed: [badUrl]) or the host is not public. */
    class Blocked(msg: String, val badUrl: Boolean = false) : IOException(msg)
    class TooLarge : IOException("too large")

    private const val HOPS = 3
    private val REDIRECTS = setOf(301, 302, 303, 307, 308)
    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    fun get(url: String, timeoutMs: Int, maxBytes: Int): Result {
        var u = target(url)
        for (hop in 0..HOPS) {
            val (code, location, body) = once(u, timeoutMs, maxBytes)
            if (code !in REDIRECTS || location == null) return Result(code, body)
            u = target(try { u.resolve(location.trim()).toString() } catch (e: Exception) { throw Blocked("bad redirect", badUrl = true) })
        }
        throw IOException("too many redirects")
    }

    private fun target(url: String): URI {
        val u = try { URI(url) } catch (e: Exception) { throw Blocked("bad url", badUrl = true) }
        if (u.scheme?.lowercase() != "https" || u.host.isNullOrEmpty() || u.rawUserInfo != null) throw Blocked("url must be https", badUrl = true)
        return u
    }

    private fun once(u: URI, timeoutMs: Int, maxBytes: Int): Triple<Int, String?, ByteArray> {
        val host = u.host
        val port = if (u.port > 0) u.port else 443
        val addrs = try { InetAddress.getAllByName(host) } catch (e: Exception) { throw IOException("cannot resolve $host") }
        if (addrs.isEmpty() || !addrs.all(::isPublic)) throw Blocked("only public hosts")
        val raw = Socket()
        // Closed through the TLS wrapper once it exists (autoClose closes `raw` too): only its close() frees the native
        // SSL state at once instead of leaving it to the finalizer.
        var opened: SSLSocket? = null
        try {
            raw.connect(InetSocketAddress(addrs[0], port), timeoutMs)
            raw.soTimeout = timeoutMs
            val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, host, port, true) as SSLSocket
            opened = ssl
            val bare = host.trim('[', ']')
            if (!bare.contains(':') && !IPV4.matches(bare)) ssl.sslParameters = ssl.sslParameters.apply { serverNames = listOf<javax.net.ssl.SNIServerName>(SNIHostName(bare)) }
            ssl.startHandshake()
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(bare, ssl.session)) throw SSLPeerUnverifiedException("certificate is not for $host")
            val path = (u.rawPath ?: "").ifEmpty { "/" } + (u.rawQuery?.let { "?$it" } ?: "")
            val hostHeader = if (port == 443) host else "$host:$port"
            ssl.outputStream.apply {
                write("GET $path HTTP/1.1\r\nHost: $hostHeader\r\nUser-Agent: Navi\r\nAccept: image/*\r\nAccept-Encoding: identity\r\nConnection: close\r\n\r\n".toByteArray())
                flush()
            }
            val input = BufferedInputStream(DeadlineInput(ssl.inputStream, { ssl.soTimeout = it }, timeoutMs.toLong()))
            val status = Http1.line(input) ?: throw IOException("no answer")
            val code = status.split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("bad status line")
            val headers = HashMap<String, String>()
            while (true) {
                val l = Http1.line(input) ?: break
                if (l.isEmpty()) break
                val i = l.indexOf(':')
                if (i > 0) headers[l.substring(0, i).trim().lowercase()] = l.substring(i + 1).trim()
            }
            if (code in REDIRECTS) return Triple(code, headers["location"], ByteArray(0))
            val body = when {
                code == 204 || code == 304 -> ByteArray(0)
                headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true -> chunked(input, maxBytes)
                headers["content-length"] != null -> {
                    val len = headers["content-length"]?.toLongOrNull()?.takeIf { it >= 0 } ?: throw IOException("bad Content-Length")
                    if (len > maxBytes) throw TooLarge()
                    Http1.body(input, len.toInt())
                }
                else -> untilEnd(input, maxBytes)
            }
            return Triple(code, null, body)
        } finally {
            try { (opened ?: raw).close() } catch (_: Exception) {}
        }
    }

    /** A chunked body (RFC 9112 §7.1), at most [max] bytes. */
    fun chunked(input: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val line = Http1.line(input) ?: throw IOException("chunked body ended early")
            // Long arithmetic: an Int sum of the bytes so far and a size near Int.MAX_VALUE would overflow past the cap.
            val size = line.substringBefore(';').trim().toLongOrNull(16)?.takeIf { it >= 0 } ?: throw IOException("bad chunk size")
            if (size == 0L) {
                // Trailer fields up to the empty line.
                while (Http1.line(input)?.isNotEmpty() == true) Unit
                return out.toByteArray()
            }
            if (out.size() + size > max) throw TooLarge()
            out.write(Http1.body(input, size.toInt()))
            Http1.line(input) // the CRLF after the chunk
        }
    }

    private fun untilEnd(input: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) return out.toByteArray()
            if (out.size() + n > max) throw TooLarge()
            out.write(buf, 0, n)
        }
    }

    /**
     * Not in the home network or the box itself: loopback, private (10/8, 172.16/12, 192.168/16, fec0::/10), link-local,
     * unspecified, multicast, "this network" 0/8, carrier-grade NAT 100.64/10, broadcast and IPv6 unique local fc00::/7
     * (Java maps IPv4-mapped IPv6 addresses to [Inet4Address] itself). An IPv4 address inside IPv6 by NAT64
     * (64:ff9b::/96) or 6to4 (2002::/16) is judged as that IPv4 address.
     */
    fun isPublic(a: InetAddress): Boolean {
        if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || a.isAnyLocalAddress || a.isMulticastAddress) return false
        val b = a.address
        return when (a) {
            is Inet4Address -> {
                val b0 = b[0].toInt() and 0xFF
                val b1 = b[1].toInt() and 0xFF
                !(b0 == 0 || (b0 == 100 && b1 in 64..127) || b.all { it == 0xFF.toByte() })
            }
            is Inet6Address -> when {
                (b[0].toInt() and 0xFE) == 0xFC -> false
                NAT64.indices.all { b[it] == NAT64[it] } -> isPublic(InetAddress.getByAddress(b.copyOfRange(12, 16)))
                b[0] == 0x20.toByte() && b[1] == 0x02.toByte() -> isPublic(InetAddress.getByAddress(b.copyOfRange(2, 6)))
                else -> true
            }
            else -> false
        }
    }

    /** The NAT64 well-known prefix 64:ff9b::/96 (its first 12 bytes). */
    private val NAT64 = byteArrayOf(0, 0x64, 0xFF.toByte(), 0x9B.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
}
