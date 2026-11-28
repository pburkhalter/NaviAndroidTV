package ch.pburkhalter.navitv.core.net

import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * [Tls.handshake] against a local TLS server with a self-signed certificate for "localhost" (made by the JDK's keytool
 * for this run only): a chain the "system" trusts for the right name passes whatever pin is stored; any other only by
 * the pin, or on first use.
 */
class TlsTest {
    private fun connect(pin: String?, system: X509TrustManager, names: HostnameVerifier): Tls.Trust {
        val raw = Socket(InetAddress.getLoopbackAddress(), server.localPort)
        val (s, trust) = Tls.handshake(raw, "localhost", server.localPort, pin, system, names)
        s.close()
        return trust
    }

    @Test fun aChainTheSystemTrustsForTheNameIsValidAndNeedsNoPin() {
        val t = connect("00".repeat(32), trusting, rightName)
        assertTrue(t.validated)
        assertEquals(fingerprint, t.fingerprint)
    }

    @Test fun aSelfSignedCertificateIsTrustedOnFirstUseThenOnlyByItsPin() {
        val first = connect(null, untrusting, rightName)
        assertFalse(first.validated)
        assertEquals(fingerprint, first.fingerprint)
        assertFalse(connect(fingerprint.uppercase(), untrusting, rightName).validated)
        try { connect("00".repeat(32), untrusting, rightName); fail("another certificate than the pinned one") } catch (e: IOException) {}
    }

    @Test fun aTrustedChainForAnotherNameIsOnlyAsGoodAsThePin() {
        try { connect("00".repeat(32), trusting, wrongName); fail("a public certificate for another name") } catch (e: IOException) {}
        assertFalse(connect(null, trusting, wrongName).validated)
        assertFalse(connect(fingerprint, trusting, wrongName).validated)
    }

    private companion object {
        val rightName = HostnameVerifier { h, _ -> h == "localhost" }
        val wrongName = HostnameVerifier { _, _ -> false }
        lateinit var dir: File
        lateinit var server: SSLServerSocket
        lateinit var trusting: X509TrustManager
        lateinit var fingerprint: String
        val untrusting: X509TrustManager = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) =
                throw java.security.cert.CertificateException("unknown issuer")
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

        @BeforeClass @JvmStatic fun start() {
            dir = File(System.getProperty("java.io.tmpdir"), "navi-tls-${System.nanoTime()}").apply { mkdirs() }
            val ks = File(dir, "server.p12")
            val keytool = File(System.getProperty("java.home"), "bin/keytool").path
            val p = ProcessBuilder(keytool, "-genkeypair", "-alias", "server", "-keyalg", "EC", "-groupname", "secp256r1",
                "-dname", "CN=localhost", "-ext", "san=dns:localhost", "-validity", "2", "-keystore", ks.path,
                "-storetype", "PKCS12", "-storepass", "navitest", "-keypass", "navitest").redirectErrorStream(true).start()
            p.inputStream.readBytes()
            check(p.waitFor() == 0) { "keytool failed" }
            val store = KeyStore.getInstance("PKCS12").apply { ks.inputStream().use { load(it, "navitest".toCharArray()) } }
            val cert = store.getCertificate("server") as X509Certificate
            fingerprint = Tls.sha256Hex(cert.encoded)
            trusting = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                init(KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null); setCertificateEntry("ca", cert) })
            }.trustManagers.filterIsInstance<X509TrustManager>().first()
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, "navitest".toCharArray()) }
            val ctx = SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }
            server = ctx.serverSocketFactory.createServerSocket(0, 8, InetAddress.getLoopbackAddress()) as SSLServerSocket
            Thread {
                while (!server.isClosed) {
                    try {
                        server.accept().use { c -> (c as javax.net.ssl.SSLSocket).startHandshake(); c.getInputStream().read() }
                    } catch (e: IOException) {}
                }
            }.apply { isDaemon = true }.start()
        }

        @AfterClass @JvmStatic fun stop() {
            server.close()
            dir.deleteRecursively()
        }
    }
}
