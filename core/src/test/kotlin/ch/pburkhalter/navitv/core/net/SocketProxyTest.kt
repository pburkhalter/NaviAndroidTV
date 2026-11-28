package ch.pburkhalter.navitv.core.net

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.DataInputStream
import java.net.Authenticator
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.ServerSocket

/**
 * [SocketProxy] (the raw sockets' route, e.g. the WebSocket's) against a scripted SOCKS5 server with a password, like
 * the tailnet node's: the name reaches the proxy unresolved, the login comes from the Authenticator; unset, a socket
 * connects directly.
 */
class SocketProxyTest {
    private val server = ServerSocket(0, 4, InetAddress.getLoopbackAddress())

    @After fun reset() {
        SocketProxy.route = null
        Authenticator.setDefault(null)
        server.close()
    }

    /** One SOCKS5 exchange (user/password, CONNECT by name); answers "ok" through the tunnel. Returns what it saw. */
    private fun socks(seen: StringBuilder) = Thread {
        server.accept().use { c ->
            val inp = DataInputStream(c.getInputStream())
            val out = c.getOutputStream()
            inp.readByte(); val n = inp.readUnsignedByte(); repeat(n) { inp.readByte() }
            out.write(byteArrayOf(5, 2)); out.flush()                      // user/password, please
            inp.readByte()
            val user = String(ByteArray(inp.readUnsignedByte()).also { inp.readFully(it) })
            val pass = String(ByteArray(inp.readUnsignedByte()).also { inp.readFully(it) })
            out.write(byteArrayOf(1, 0)); out.flush()
            inp.readByte(); inp.readByte(); inp.readByte()
            val type = inp.readUnsignedByte()
            val host = if (type == 3) String(ByteArray(inp.readUnsignedByte()).also { inp.readFully(it) }) else "addr-type-$type"
            val port = inp.readUnsignedShort()
            seen.append("$user:$pass@$host:$port")
            out.write(byteArrayOf(5, 0, 0, 1, 127, 0, 0, 1, 0, 80)); out.write("ok".toByteArray()); out.flush()
        }
    }.apply { isDaemon = true; start() }

    @Test fun throughTheRoutesProxyByName() {
        val seen = StringBuilder()
        val t = socks(seen)
        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(InetAddress.getLoopbackAddress(), server.localPort))
        SocketProxy.route = { host, _ -> if (host.endsWith(".ts.net")) proxy else null }
        Authenticator.setDefault(object : Authenticator() {
            override fun getPasswordAuthentication() = PasswordAuthentication("navi", "secret".toCharArray())
        })
        SocketProxy.connect("media.tail1.ts.net", 8123, 3000).use { s ->
            val b = ByteArray(2)
            DataInputStream(s.getInputStream()).readFully(b)
            assertEquals("ok", String(b))
        }
        t.join(3000)
        assertEquals("navi:secret@media.tail1.ts.net:8123", seen.toString())
    }

    @Test fun withoutARouteDirect() {
        val accepted = Thread { server.accept().use { it.getOutputStream().write(42) } }.apply { isDaemon = true; start() }
        SocketProxy.connect("127.0.0.1", server.localPort, 3000).use { assertEquals(42, it.getInputStream().read()) }
        accepted.join(3000)
    }
}
