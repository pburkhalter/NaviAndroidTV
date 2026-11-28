package ch.pburkhalter.navitv.api

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.security.auth.x500.X500Principal

/**
 * TLS for the control API. The key is an EC P-256 key generated inside the Android keystore of the box (never
 * leaves it), with a self-signed certificate valid for 20 years. Clients pin the certificate's SHA-256 fingerprint
 * (they get it when pairing, and `GET /api/v1/health` shows it), the same trust-on-first-use scheme Navi itself uses
 * for the Samsung TV. No CA, no renewal, nothing to expire in practice.
 */
object ServerTls {
    private const val TAG = "NaviTls"
    private const val ALIAS = "navi-api-tls"

    @Volatile private var ctx: SSLContext? = null
    @Volatile var fingerprint: String = ""
        private set

    /** The server SSLContext (creates the key on first use). Null when the keystore fails (then plain HTTP). */
    fun serverContext(): SSLContext? {
        ctx?.let { return it }
        return try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (!ks.containsAlias(ALIAS)) generate()
            val cert = ks.getCertificate(ALIAS)
            fingerprint = MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }
            val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            kmf.init(ks, null)
            SSLContext.getInstance("TLS").apply { init(kmf.keyManagers, null, null) }.also { ctx = it }
        } catch (e: Exception) {
            Log.w(TAG, "TLS unavailable: ${e.message}", e)
            null
        }
    }

    private fun generate() {
        val now = System.currentTimeMillis()
        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        kpg.initialize(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                // NONE: Conscrypt hashes the handshake itself and asks the keystore for a raw ECDSA signature.
                .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256)
                .setCertificateSubject(X500Principal("CN=Navi TV"))
                .setCertificateSerialNumber(BigInteger.valueOf(now))
                .setCertificateNotBefore(Date(now - 86_400_000L))
                .setCertificateNotAfter(Date(now + 20L * 365 * 86_400_000L))
                .build(),
        )
        kpg.generateKeyPair()
        Log.i(TAG, "TLS key created")
    }
}
