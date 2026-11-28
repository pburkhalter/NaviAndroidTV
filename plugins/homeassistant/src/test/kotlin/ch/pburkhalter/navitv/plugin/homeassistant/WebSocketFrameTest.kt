package ch.pburkhalter.navitv.plugin.homeassistant

import ch.pburkhalter.navitv.core.net.WebSocket
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Core's WebSocket (the transport of [HaSocket]) against a scripted server on localhost: a read timeout must never
 * leave half a frame unread (the stream would be out of step and every later message garbage).
 */
class WebSocketFrameTest {
    private val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
    private val done = CountDownLatch(1)

    @After fun stop() { done.countDown(); server.close() }

    /** Accepts one client, answers the upgrade, then runs [script] with the raw streams. */
    private fun serve(script: (InputStream, OutputStream) -> Unit) {
        Thread {
            server.accept().use { c ->
                val inp = c.getInputStream()
                val out = c.getOutputStream()
                var tail = 0  // the last four bytes of the request: its headers end with an empty line
                while (tail != 0x0D0A0D0A) { val b = inp.read(); if (b < 0) return@Thread; tail = (tail shl 8) or b }
                out.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n\r\n".toByteArray())
                out.flush()
                script(inp, out)
                done.await(5, TimeUnit.SECONDS)
            }
        }.apply { isDaemon = true; start() }
    }

    private fun frame(opcode: Int, text: String, fin: Boolean = true): ByteArray {
        val p = text.toByteArray()
        return byteArrayOf(((if (fin) 0x80 else 0) or opcode).toByte(), p.size.toByte()) + p
    }

    private fun connect(frameMs: Int = 2_000) =
        WebSocket.connect("ws://127.0.0.1:${server.localPort}/api/websocket", 2_000, frameTimeoutMs = frameMs)

    @Test fun aQuietWaitTimesOutCleanlyAndAFrameAcrossAPauseArrivesWhole() {
        val go = CountDownLatch(1)
        serve { _, out ->
            go.await(3, TimeUnit.SECONDS)
            val f = frame(0x1, "hello world")
            out.write(f, 0, 3); out.flush()  // the frame begins …
            Thread.sleep(300)               // … and pauses longer than the reader waits for a message
            out.write(f, 3, f.size - 3); out.write(frame(0x1, "next")); out.flush()
        }
        val ws = connect()
        assertThrows("nothing yet", SocketTimeoutException::class.java) { ws.readText(50) }
        go.countDown()
        assertEquals("hello world", ws.readText(150))
        assertEquals("next", ws.readText(500))
        ws.close()
    }

    @Test fun aFrameThatStopsHalfwayBreaksTheConnection() {
        serve { _, out -> out.write(frame(0x1, "hello world"), 0, 4); out.flush() }
        val ws = connect(frameMs = 150)
        val e = assertThrows(IOException::class.java) { ws.readText(50) }
        assertFalse("not a harmless timeout", e is SocketTimeoutException)
        assertThrows(IOException::class.java) { ws.readText(50) }
    }

    @Test fun fragmentedTextIsJoinedAndPingsAreAnswered() {
        val pong = CountDownLatch(1)
        serve { inp, out ->
            out.write(frame(0x1, "hel", fin = false) + frame(0x9, "p") + frame(0x0, "lo"))
            out.flush()
            if ((inp.read() and 0x0F) == 0xA) pong.countDown()
        }
        val ws = connect()
        assertEquals("hello", ws.readText(1_000))
        assertTrue("pong sent", pong.await(2, TimeUnit.SECONDS))
        ws.close()
    }
}
