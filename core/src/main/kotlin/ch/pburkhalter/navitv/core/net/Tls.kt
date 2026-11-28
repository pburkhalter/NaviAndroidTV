package ch.pburkhalter.navitv.core.net

import java.net.Socket
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * TLS to LAN devices with a self-signed certificate (Samsung TV): trust on first use. A server that may also have a
 * publicly trusted certificate (an https Home Assistant) goes through [handshake]: the system's trust first.
 */
object Tls {
    /** Hex SHA-256 of [bytes]; of a certificate's DER encoding it is the pin. */
    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** A cache file's name for [key] (SHA-1 is enough: no secret, only a short stable name). */
    fun sha1Hex(key: String): String =
        MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

    /** A TLS context that trusts like [PinningTrustManager]. */
    fun pinnedContext(pin: String?, onCertificate: ((String) -> Unit)? = null): SSLContext =
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(PinningTrustManager(pin, onCertificate)), SecureRandom()) }

    /** How a server's certificate was trusted: [validated] by the system (chain and name), else by the pin (or on first use). */
    class Trust(val fingerprint: String, val validated: Boolean)

    /**
     * TLS over [raw] to [host]. Valid when the system trusts the chain and the certificate is for [host] (a public
     * certificate: Let's Encrypt, Nabu Casa; its renewal keeps working); otherwise the pin decides like
     * [PinningTrustManager] ([pin] null or empty = trust on first use, a self-signed LAN server). On a refusal the TLS
     * socket is closed (and with it [raw]) and the exception thrown. [system] and [names] are the platform's own.
     */
    fun handshake(
        raw: Socket, host: String, port: Int, pin: String?,
        system: X509TrustManager = systemTrust(), names: HostnameVerifier = HttpsURLConnection.getDefaultHostnameVerifier(),
    ): Pair<SSLSocket, Trust> {
        val tm = SystemOrPinTrustManager(pin, system)
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), SecureRandom()) }
        val s = ctx.socketFactory.createSocket(raw, host, port, true) as SSLSocket
        try {
            s.startHandshake()
            val fp = tm.fingerprint ?: throw SSLPeerUnverifiedException("no certificate")
            val validated = tm.chainTrusted && names.verify(host, s.session)
            // A trusted chain for another name was let through the handshake: the pin decides now.
            if (!validated && tm.chainTrusted && !matches(pin, fp)) throw SSLPeerUnverifiedException("certificate changed")
            return s to Trust(fp, validated)
        } catch (t: Throwable) {
            try { s.close() } catch (_: Exception) {}
            throw t
        }
    }

    /** The platform's default trust manager (its CA store). */
    fun systemTrust(): X509TrustManager {
        val f = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
        return f.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    /** Whether the certificate [fp] passes [pin]: any while no pin is set (first use), else only that one. */
    internal fun matches(pin: String?, fp: String) = pin.isNullOrEmpty() || pin.equals(fp, ignoreCase = true)
}

/**
 * Accepts only the server certificate whose SHA-256 is [pin] (hex, any case); any certificate while [pin] is null or
 * empty (pairing). [onCertificate] gets the fingerprint of every certificate seen, so the caller can pin it.
 */
class PinningTrustManager(private val pin: String?, private val onCertificate: ((String) -> Unit)? = null) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val cert = chain?.firstOrNull() ?: throw CertificateException("no certificate")
        val fp = Tls.sha256Hex(cert.encoded)
        onCertificate?.invoke(fp)
        if (!Tls.matches(pin, fp)) throw CertificateException("certificate changed")
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

/**
 * [Tls.handshake]'s trust: a chain [system] trusts passes (its name is checked after the handshake), any other only by
 * [pin] like [PinningTrustManager]. Remembers what it saw for the caller.
 */
private class SystemOrPinTrustManager(private val pin: String?, private val system: X509TrustManager) : X509TrustManager {
    @Volatile var fingerprint: String? = null
    @Volatile var chainTrusted = false

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = throw CertificateException("no client certificates")

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val cert = chain?.firstOrNull() ?: throw CertificateException("no certificate")
        val fp = Tls.sha256Hex(cert.encoded)
        fingerprint = fp
        chainTrusted = try { system.checkServerTrusted(chain, authType); true } catch (e: CertificateException) { false }
        if (!chainTrusted && !Tls.matches(pin, fp)) throw CertificateException("certificate changed")
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers
}
