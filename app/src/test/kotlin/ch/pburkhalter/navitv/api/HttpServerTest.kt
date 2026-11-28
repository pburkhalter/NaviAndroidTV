package ch.pburkhalter.navitv.api

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files

/** The server on a local port, plain HTTP. */
class HttpServerTest {
    @Test fun uploadRoutes() {
        assertTrue(HttpServer.isUpload("/api/v1/music"))
        assertTrue(HttpServer.isUpload("/api/v1/weather/day-clear"))
        assertTrue(HttpServer.isUpload("/setup/weather/night-rain"))
        assertFalse(HttpServer.isUpload("/api/v1/weather/"))
        assertFalse(HttpServer.isUpload("/api/v1/weather"))
        assertFalse(HttpServer.isUpload("/api/v1/config"))
    }

    /** R2C-4: peers that never read their (large) answer do not hold the workers past the write deadline. */
    @Test(timeout = 30_000) fun peersThatStopReadingAreClosedAfterTheWriteDeadline() {
        val big = ByteArray(32 * 1024 * 1024)
        val port = ServerSocket(0).use { it.localPort }
        val dir = Files.createTempDirectory("uploads").toFile()
        val server = HttpServer(port, { dir }, { null }, { Response.empty(401) }, { req ->
            if (req.path == "/big") Response(200, "application/octet-stream", big) else Response.text(200, "ok")
        }, writeMs = { 500L })
        server.start()
        val stalled = ArrayList<Socket>()
        try {
            // Every worker busy with a peer that reads nothing (32 MB fill any socket buffer).
            repeat(HttpServer.WORKERS) { stalled += request(port, "/big") }
            Thread.sleep(200)
            val started = System.nanoTime()
            request(port, "/small").use { s ->
                val answer = s.getInputStream().readBytes().toString(Charsets.UTF_8)
                assertTrue(answer, answer.startsWith("HTTP/1.1 200") && answer.endsWith("ok"))
            }
            val ms = (System.nanoTime() - started) / 1_000_000
            assertTrue("answered after $ms ms", ms < 10_000)
        } finally {
            stalled.forEach { it.close() }
            server.stop()
            dir.deleteRecursively()
        }
    }

    private fun request(port: Int, path: String): Socket {
        // The server binds on its own thread: try until it listens (a socket whose connect failed is closed: a new one).
        val until = System.nanoTime() + 5_000_000_000
        var s: Socket
        while (true) {
            // A small receive buffer, so the answer fills it soon.
            s = Socket().apply { receiveBufferSize = 4096 }
            try { s.connect(InetSocketAddress("127.0.0.1", port), 1000); break } catch (e: java.io.IOException) {
                s.close()
                if (System.nanoTime() > until) throw e
                Thread.sleep(50)
            }
        }
        s.getOutputStream().apply { write("GET $path HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray()); flush() }
        return s
    }
}
