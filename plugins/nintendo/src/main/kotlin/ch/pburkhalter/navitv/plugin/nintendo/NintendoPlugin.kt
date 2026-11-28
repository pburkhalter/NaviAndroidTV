package ch.pburkhalter.navitv.plugin.nintendo

import ch.pburkhalter.navitv.core.GameService
import ch.pburkhalter.navitv.core.PhoneStep
import ch.pburkhalter.navitv.core.PlayedTitle
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.net.AccessToken
import ch.pburkhalter.navitv.core.net.AuthExpired
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.core.net.Http
import ch.pburkhalter.navitv.core.net.isoMillis
import ch.pburkhalter.navitv.core.net.LoginState
import ch.pburkhalter.navitv.core.net.OAuth
import ch.pburkhalter.navitv.core.net.OAuth.enc
import ch.pburkhalter.navitv.core.net.objects
import ch.pburkhalter.navitv.core.net.str
import ch.pburkhalter.navitv.core.t
import java.io.IOException
import org.json.JSONObject

/**
 * Nintendo (unofficial, the API of Nintendo's Store app): the play history of Switch / Switch 2 — titles with cover,
 * last played and total play time (Nintendo updates it while the console sleeps online, up to a day late). Talks
 * only to Nintendo, no third-party servers; no live presence (that would need one).
 *
 * Login once on the phone setup page: sign in at Nintendo, long-press "Select this person", copy the link, paste
 * it. The session token (≈ 2 years) stays on the box ("nintendo.session"). Nintendo refusing it (400 at the token
 * endpoint, a 401 even with a fresh access token) makes [status] "expired" until the next login.
 */
class NintendoPlugin : GameService {
    override val id = "nintendo"
    override val name = "Nintendo"
    override val description get() = t("nintendo.description")
    override val secretNames = listOf("session")
    override val sourceIds get() = listOf(s.optString("source", "switch"))

    private lateinit var host: PluginHost
    private val s get() = host.settings(id)
    private val access = AccessToken()
    /** The session Nintendo refused ("" once the refused one was deleted). */
    private val login = LoginState()
    private val session get() = host.secret("$id.session")

    /** The login started from the phone page (one at a time): PKCE verifier and the authorize URL. */
    @Volatile private var pending: Triple<String, String, Long>? = null

    override fun init(host: PluginHost) { this.host = host }

    override fun status() = when {
        login.refused(session) -> PluginStatus(false, t("nintendo.status.login_expired"), t("plugin.short.login_expired"))
        session.isEmpty() -> PluginStatus(false, t("nintendo.status.signed_out"), t("plugin.short.signed_out"))
        else -> PluginStatus(true, t("nintendo.status.signed_in"))
    }

    override fun loginExpires(): Long? = s.optLong("sessionExpires", 0).takeIf { it > 0 }

    private fun authUrl(): String {
        pending?.takeIf { System.currentTimeMillis() - it.third < 15 * 60_000L }?.let { return it.second }
        val verifier = OAuth.random(32)
        val state = OAuth.random(24)
        val challenge = OAuth.challenge(verifier)
        val url = "https://accounts.nintendo.com/connect/1.0.0/authorize?state=$state&redirect_uri=${enc(REDIRECT)}" +
            "&client_id=$CLIENT_ID&scope=${enc(SCOPE)}&response_type=session_token_code" +
            "&session_token_code_challenge=$challenge&session_token_code_challenge_method=S256&theme=login_form"
        pending = Triple(verifier, url, System.currentTimeMillis())
        return url
    }

    override fun phoneSteps(): List<PhoneStep> {
        val steps = ArrayList<PhoneStep>()
        val ready = status().ready
        if (ready) steps += PhoneStep.Done(t("nintendo.phone.signed_in"))
        // Said where the login is set up (owner 2026-11-28): the Store app's login, no public interface.
        steps += PhoneStep.Text(t("nintendo.unofficial"))
        steps += PhoneStep.Link(if (!ready) t("nintendo.phone.login") else t("nintendo.phone.login_again"), authUrl())
        steps += PhoneStep.Text(t("nintendo.phone.copy_link"))
        steps += PhoneStep.Input("link", t("nintendo.phone.paste"), hint = t("nintendo.phone.paste_hint", REDIRECT))
        return steps
    }

    override fun phoneInput(key: String, value: String): String? {
        if (key != "link") return null
        val code = Regex("session_token_code=([^&#\\s]+)").find(value)?.groupValues?.get(1)
            ?: return t("nintendo.error.wrong_link")
        val verifier = pending?.first ?: return t("nintendo.error.expired")
        return try {
            val r = Http.request("POST", "$ACCOUNTS/api/session_token", body = OAuth.form(
                "client_id" to CLIENT_ID, "session_token_code" to code, "session_token_code_verifier" to verifier,
            ), contentType = OAuth.FORM)
            if (!r.ok) return t("nintendo.error.login_failed", r.code)
            host.setSecret("$id.session", r.json().getString("session_token"))
            host.editSettings(id) { it.put("sessionExpires", System.currentTimeMillis() + 2L * 365 * 86_400_000L) }
            login.succeeded()
            pending = null
            null
        } catch (e: Exception) { Errors.text(e) }
    }

    override fun setup() = SetupFlow { ui ->
        ui.show(t("nintendo.setup.title"), null, t("nintendo.setup.hint") + " " + t("nintendo.unofficial"))
        ui.link(host.phoneSetupUrl(id), t("nintendo.setup.waiting"))
        while (!ui.cancelled && host.secret("$id.session").isEmpty()) Thread.sleep(700)
        if (ui.cancelled) return@SetupFlow
        val n = try { recent(3).joinToString { it.name } } catch (e: Exception) { "" }
        ui.show(t("nintendo.setup.done"), "✓", if (n.isNotEmpty()) t("nintendo.setup.recent", n) else t("nintendo.setup.no_history"))
    }

    // ---- data ----------------------------------------------------------------------------------------------------

    /** The access token: the kept one while valid, else one renewal shared by every caller, its failure too ([AccessToken]). */
    private fun bearer(): String = access.get(::renew)

    private fun renew(): String {
        // Never signed in is no refusal: the status keeps saying "not signed in".
        val session = session.ifEmpty { throw IOException(t("nintendo.error.signed_out")) }
        val r = Http.postJson("$ACCOUNTS/api/token", JSONObject().put("client_id", CLIENT_ID).put("session_token", session)
            .put("grant_type", "urn:ietf:params:oauth:grant-type:jwt-bearer-session-token"))
        if (r.code == 400) {
            // The session is revoked or ran out: deleted, and the status says "expired" (not "never signed in").
            host.setSecret("$id.session", null)
            login.refuse("")
            throw AuthExpired(t("nintendo.error.session_expired"))
        }
        Http.requireOk(r, "Nintendo")
        val o = r.json()
        return access.keep(o.getString("access_token"), o.optLong("expires_in", 900))
    }

    override fun recent(limit: Int): List<PlayedTitle> {
        val ua = s.optString("userAgent").ifEmpty { USER_AGENT }
        // Since 2026 the Store app's API lives on app-api.znej (the old mypage-api.entry host no longer resolves).
        fun history(token: String) = Http.get(HISTORY, mapOf("Authorization" to "Bearer $token", "User-Agent" to ua,
            "Accept" to "application/json", "gentry-locale" to s.optString("locale", "de-DE")))
        val r = login.watch(session) {
            // An access token revoked before its time: once more with a fresh one; a second 401 is a refusal.
            val token = bearer()
            val first = history(token)
            Http.requireOk(if (first.code == 401) { access.refused(token); history(bearer()) } else first, "Nintendo play history")
        }
        val a = r.json().optJSONArray("playHistories") ?: return emptyList()
        return a.objects().map { t ->
            PlayedTitle(t.optString("titleId"), t.optString("titleName"), t.str("imageUrl"),
                isoMillis(t.optString("lastPlayedAt")), t.optLong("totalPlayedMinutes", -1).takeIf { it >= 0 })
        }.sortedByDescending { it.lastPlayed ?: 0 }.take(limit)
    }

    companion object {
        private const val ACCOUNTS = "https://accounts.nintendo.com/connect/1.0.0"
        private const val HISTORY = "https://app-api.znej.nintendo.com/api/v2.0/users/me/play_histories"
        // Nintendo Store app (as used by the open-source "switch-game-play-history" extension); configurable UA.
        private const val CLIENT_ID = "5c38e31cd085304b"
        private const val REDIRECT = "npf5c38e31cd085304b://auth"
        private const val SCOPE = "openid user user.mii user.email user.links[].id"
        private const val USER_AGENT = "com.nintendo.znej/1.13.0 (Android/7.1.2)"
    }
}
