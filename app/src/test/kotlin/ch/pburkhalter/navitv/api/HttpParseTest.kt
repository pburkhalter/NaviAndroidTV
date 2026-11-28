package ch.pburkhalter.navitv.api

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.SocketTimeoutException

class HttpParseTest {
    private fun stream(s: String) = ByteArrayInputStream(s.toByteArray())

    private fun status(s: String): Int = try { Http1.head(stream(s)); -1 } catch (e: HttpError) { e.status }

    @Test fun requestLineHeadersAndQuery() {
        val h = Http1.head(stream("patch /api/v1/config?w=200&url=https%3A%2F%2Fx%2Fa.png HTTP/1.1\r\nHost: box\r\nContent-Length: 12\r\nX-Name:  a b \r\n\r\n{\"ui\":{}}xyz"))!!
        assertEquals("PATCH", h.method)
        assertEquals("/api/v1/config", h.path)
        assertEquals("200", h.query["w"])
        assertEquals("https://x/a.png", h.query["url"])
        assertEquals(12L, h.length)
        assertEquals("a b", h.header("X-Name"))
        val r = h.request(ByteArray(0), InetAddress.getLoopbackAddress(), null)
        assertEquals("box", r.header("host"))
    }

    @Test fun closedBeforeARequest() {
        assertNull(Http1.head(stream("")))
    }

    @Test fun malformedRequests() {
        assertEquals(400, status("GARBAGE\r\n\r\n"))
        assertEquals(400, status("GET relative HTTP/1.1\r\n\r\n"))
        assertEquals(400, status("PUT /api/v1/music HTTP/1.1\r\nContent-Length: -5\r\n\r\n"))
        assertEquals(400, status("PUT /api/v1/music HTTP/1.1\r\nContent-Length: lots\r\n\r\n"))
        assertEquals(400, status("GET /x?a=%zz HTTP/1.1\r\n\r\n"))
        assertEquals(431, status("GET /" + "a".repeat(Http1.MAX_LINE + 1) + " HTTP/1.1\r\n\r\n"))
        assertEquals(431, status("GET / HTTP/1.1\r\n" + "X-A: 1\r\n".repeat(Http1.MAX_HEADERS + 1) + "\r\n"))
    }

    @Test fun bodyMustBeComplete() {
        assertArrayEquals("abc".toByteArray(), Http1.body(stream("abcdef"), 3))
        try { Http1.body(stream("ab"), 3); fail() } catch (e: IOException) {}
        val out = ByteArrayOutputStream()
        Http1.copy(stream("x".repeat(200_000)), out, 150_000)
        assertEquals(150_000, out.size())
        try { Http1.copy(stream("short"), ByteArrayOutputStream(), 10); fail() } catch (e: IOException) {}
    }

    /** C7: one deadline for everything read, however the bytes trickle in. */
    @Test fun deadlineCoversAllReads() {
        val timeouts = ArrayList<Int>()
        val slow = object : InputStream() {
            override fun read(): Int { Thread.sleep(30); return 'a'.code }
        }
        val d = DeadlineInput(slow, { timeouts += it }, 100)
        try {
            while (true) d.read()
        } catch (e: SocketTimeoutException) {}
        assertTrue("stopped after a few reads, not per-read timeouts: ${timeouts.size}", timeouts.size in 2..6)
        assertTrue(timeouts.all { it in 1..100 })
        // A new deadline for the body.
        d.extend(1000)
        assertEquals('a'.code, d.read())
    }
}
