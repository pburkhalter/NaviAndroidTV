package ch.pburkhalter.navitv.core.net

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException

/** Core's [Http] against a scripted server on localhost: headers, redirects, the size cap and the overall deadline. */
class HttpTest {
    private val server = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
    private val url = "http://127.0.0.1:${server.localPort}/x"

    @After fun stop() = server.close()

    /** Answers every request with [answer] (the request's headers are read first). */
    private fun serve(answer: (OutputStream) -> Unit) {
        Thread {
            try {
                while (true) {
                    val c = server.accept()
                    Thread {
                        c.use {
                            val inp = it.getInputStream()
                            var tail = 0
                            while (tail != 0x0D0A0D0A) { val b = inp.read(); if (b < 0) return@Thread; tail = (tail shl 8) or b }
                            try { answer(it.getOutputStream()) } catch (_: IOException) {}
                        }
                    }.apply { isDaemon = true; start() }
                }
            } catch (_: IOException) {}
        }.apply { isDaemon = true; start() }
    }

    private fun OutputStream.reply(head: String, body: String = "") {
        write("$head\r\nConnection: close\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body".toByteArray())
        flush()
    }

    @Test fun headersComeWithTheResponse() {
        serve { it.reply("HTTP/1.1 429 Too Many Requests\r\nRetry-After: 7\r\nX-Two: a\r\nX-Two: b") }
        val r = Http.get(url)
        assertEquals(429, r.code)
        assertEquals("7", r.header("retry-after"))
        assertEquals("7", r.header("Retry-After"))
        assertTrue(r.headers.getValue("x-two").contains("a") && r.headers.getValue("x-two").contains("b"))
    }

    @Test fun aRedirectCanBeReadInsteadOfFollowed() {
        serve { it.reply("HTTP/1.1 302 Found\r\nLocation: app://redirect?code=abc") }
        val r = Http.request("GET", url, followRedirects = false)
        assertEquals(302, r.code)
        assertEquals("app://redirect?code=abc", r.header("Location"))
    }

    @Test fun aTooLargeContentLengthFailsBeforeTheBody() {
        serve { it.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: 5000000\r\n\r\n".toByteArray()); it.flush(); Thread.sleep(2000) }
        val t0 = System.nanoTime()
        try { Http.get(url, maxBytes = 1000); fail("accepted a large body") } catch (e: IOException) {
            assertFalse(e is SocketTimeoutException)
        }
        assertTrue("failed at once", System.nanoTime() - t0 < 1_500_000_000L)
    }

    @Test fun aBodyWithoutLengthStopsAtTheCap() {
        serve {
            it.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n".toByteArray())
            repeat(100) { _ -> it.write(ByteArray(1024)); it.flush() }
        }
        try { Http.get(url, maxBytes = 10_000); fail("accepted a large body") } catch (e: IOException) {
            assertTrue(e.message!!.contains("larger"))
        }
    }

    @Test fun aTricklingServerHitsTheDeadline() {
        serve {
            it.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: 100\r\n\r\n".toByteArray())
            repeat(100) { _ -> it.write('x'.code); it.flush(); Thread.sleep(100) }
        }
        val t0 = System.nanoTime()
        try {
            // Each byte comes well within the read timeout; only the overall deadline ends it.
            Http.request("GET", url, timeoutMs = 1000, deadlineMs = 800)
            fail("no deadline")
        } catch (e: SocketTimeoutException) {}
        assertTrue("ended near the deadline", System.nanoTime() - t0 < 3_000_000_000L)
    }

    @Test fun aRefusedLoginIsAuthExpired() {
        serve { it.reply("HTTP/1.1 401 Unauthorized", "{}") }
        try { Http.requireOk(Http.get(url), "Test"); fail("401 accepted") } catch (e: AuthExpired) {
            assertEquals("Test: HTTP 401", e.message)
        }
    }

    @Test fun otherErrorsAreNoAuthExpired() {
        serve { it.reply("HTTP/1.1 500 Internal Server Error", "{}") }
        try { Http.requireOk(Http.get(url), "Test"); fail("500 accepted") } catch (e: IOException) {
            assertFalse(e is AuthExpired)
        }
    }
}
