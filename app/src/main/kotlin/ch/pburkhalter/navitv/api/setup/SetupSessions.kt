package ch.pburkhalter.navitv.api.setup

import ch.pburkhalter.navitv.api.Request
import ch.pburkhalter.navitv.api.Response
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * The phone page's PIN and sessions. The TV shows a QR code with a PIN; the first visit with the right PIN starts a
 * 30-minute session (cookie `navi_setup`, HttpOnly, SameSite=Lax, path `/setup`), so logins that leave the page and come
 * back work without typing it again. Five wrong PINs close it.
 */
internal object SetupSessions {
    @Volatile var pin: String? = null
        private set
    @Volatile private var pinUntil = 0L
    @Volatile private var failures = 0
    private val sessions = ConcurrentHashMap<String, Session>()
    private val rnd = SecureRandom()
    const val COOKIE = "navi_setup"
    const val TTL = 30 * 60_000L

    /**
     * One phone's visit. [guestFormToken]: the guest Wi-Fi forms' synchronizer token. [flash]: the last save's message,
     * shown once in its section by the next page (never in the address: a link from elsewhere cannot put words on the page).
     * [tvAnchor]: the section the TV's QR code pointed at (shown on top while no wizard runs).
     */
    class Session(val expiresAt: Long, val guestFormToken: String) {
        @Volatile var flash: Flash? = null
        @Volatile var tvAnchor: String = ""

        fun takeFlash(): Flash? = flash.also { flash = null }
    }

    /** A save's message for section [at]; [connected]: the save connected its service (the success view). */
    class Flash(val text: String, val ok: Boolean, val at: String, val connected: Boolean = false)

    fun open(): String {
        val p = (100000 + rnd.nextInt(900000)).toString()
        pin = p
        pinUntil = System.currentTimeMillis() + TTL
        failures = 0
        return p
    }

    fun ensureOpen(): String = pin?.takeIf { System.currentTimeMillis() < pinUntil } ?: open()

    fun close() { pin = null }

    fun session(req: Request): Session? =
        cookie(req)?.let(sessions::get)?.takeIf { it.expiresAt > System.currentTimeMillis() }

    /** Why [given] does not open a session (a text for the PIN page), null = it does ([start]). */
    fun check(given: String): String? {
        val current = pin?.takeIf { System.currentTimeMillis() < pinUntil } ?: return "not_open"
        if (!java.security.MessageDigest.isEqual(given.trim().toByteArray(), current.toByteArray())) {
            if (++failures >= 5) pin = null
            return "wrong"
        }
        return null
    }

    /** A new session: the redirect to [location] that sets its cookie ([secure]: the page is served over https). */
    fun start(location: String, secure: Boolean, tvAnchor: String): Response {
        val id = token()
        val now = System.currentTimeMillis()
        sessions.entries.removeIf { it.value.expiresAt <= now }
        sessions[id] = Session(now + TTL, token()).also { it.tvAnchor = tvAnchor }
        return Response(303, "text/plain", ByteArray(0), mapOf(
            "Location" to location,
            "Set-Cookie" to "$COOKIE=$id; Path=/setup; Max-Age=${TTL / 1000}; HttpOnly; SameSite=Lax" + if (secure) "; Secure" else "",
        ))
    }

    private fun token() = ByteArray(24).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }

    private fun cookie(req: Request): String? = req.header("cookie")?.split(';')?.map { it.trim() }
        ?.firstOrNull { it.startsWith("$COOKIE=") }?.substringAfter('=')
}
