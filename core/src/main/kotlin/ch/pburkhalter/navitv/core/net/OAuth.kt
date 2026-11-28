package ch.pburkhalter.navitv.core.net

import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/** The pieces of an OAuth login with PKCE (RFC 7636) that the account plugins share. */
object OAuth {
    const val FORM = "application/x-www-form-urlencoded"

    private val rnd = SecureRandom()

    /** URL-safe base64 without padding or line breaks (RFC 4648 §5). */
    fun b64url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    /** [n] random bytes as [b64url]: a PKCE verifier (32+ bytes) or a `state`. */
    fun random(n: Int): String = b64url(ByteArray(n).also { rnd.nextBytes(it) })

    /** The S256 challenge of [verifier]. */
    fun challenge(verifier: String): String = b64url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    /** A query or form value, percent-encoded. */
    fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")

    /** An `application/x-www-form-urlencoded` body ([FORM]). */
    fun form(vararg kv: Pair<String, String>): ByteArray = kv.joinToString("&") { "${enc(it.first)}=${enc(it.second)}" }.toByteArray()
}
