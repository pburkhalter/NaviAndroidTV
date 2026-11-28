package ch.pburkhalter.navitv.plugin.psn

import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.GamePresence
import ch.pburkhalter.navitv.core.I18n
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
import org.json.JSONObject
import java.io.IOException

/**
 * PlayStation Network (unofficial, the API of Sony's PlayStation app, as used by psn-api / PSNAWP / Home Assistant):
 * recently played PS4/PS5 titles with cover, last played and play time, and the PS5 presence ("playing now").
 *
 * Login: the owner copies the NPSSO (playstation.com, then ca.account.sony.com/api/v1/ssocookie, in a private browser
 * window that is closed WITHOUT logging out — logging out kills it) into the phone setup page. Sony's lifetimes (2026):
 * access token 1 h, refresh token only 10 days (fixed, not extended by use), the NPSSO itself about 60 days. So the
 * NPSSO is kept (secret) and used again to get a new refresh token whenever the old one runs out; only after the
 * NPSSO's ~60 days does the owner paste a new one (no automatic way exists: Sony blocks password logins with bot
 * protection). The NPSSO's real expiry comes from the ssocookie endpoint. Read-only, few requests.
 *
 * Only a refusal renews: a 400/401 from the token endpoint (refresh token refused → the NPSSO gets a new one; the old
 * refresh token is dropped once that worked). A network error keeps everything. Sony refusing the NPSSO itself makes
 * [status] "expired" until a new one is pasted.
 */
class PsnPlugin : GameService {
    override val id = "psn"
    override val name = "PlayStation"
    override val description get() = t("psn.description")
    override val secretNames = listOf("npsso", "refresh")
    // The NPSSO is typed on the phone page (phoneSteps) and kept: it renews the 10-day refresh token.
    override val sourceIds get() = listOf(s.optString("source", "ps5"))

    private lateinit var host: PluginHost
    private val s get() = host.settings(id)
    private val access = AccessToken()
    /** Whether Sony refused the kept NPSSO (the login a person can replace). */
    private val login = LoginState()

    override fun init(host: PluginHost) { this.host = host }

    private val npsso get() = host.secret("$id.npsso")

    override fun status(): PluginStatus {
        val now = System.currentTimeMillis()
        val npssoExp = s.optLong("npssoExpires", 0)
        val hasNpsso = npsso.isNotEmpty() && (npssoExp == 0L || npssoExp > now)
        val refreshOk = host.secret("$id.refresh").isNotEmpty() && s.optLong("refreshExpires", 0).let { it == 0L || it > now }
        return when {
            login.refused(npsso) || !hasNpsso && !refreshOk && npssoExp in 1 until now ->
                PluginStatus(false, t("psn.status.expired"), t("plugin.short.login_expired"))
            !hasNpsso && !refreshOk -> PluginStatus(false, t("psn.status.no_npsso"), t("plugin.short.signed_out"))
            else -> PluginStatus(true, t("psn.status.signed_in"))
        }
    }

    /**
     * When the owner must paste a new NPSSO: Sony's own date for it. The refresh token's 10 days are not the login's
     * end while the NPSSO is kept (it renews the refresh token; owner 2026-11-25: Navi said „läuft in 9 Tagen ab“,
     * the NPSSO lives ≈ 60 days). Without a kept NPSSO the refresh token's date it is.
     */
    override fun loginExpires(): Long? {
        s.optLong("npssoExpires", 0).takeIf { it > 0 }?.let { return it }
        if (npsso.isNotEmpty()) return null
        return s.optLong("refreshExpires", 0).takeIf { it > 0 }
    }

    override fun phoneSteps(): List<PhoneStep> {
        val exp = loginExpires() ?: 0L
        val ok = status().ready
        val steps = ArrayList<PhoneStep>()
        if (ok) steps += PhoneStep.Done(if (exp > 0) t("psn.phone.signed_in_until", I18n.date(exp)) else t("psn.phone.signed_in"))
        // Said where the login is set up (owner 2026-11-28): Sony's app login, no public interface.
        steps += PhoneStep.Text(t("psn.unofficial"))
        steps += PhoneStep.Text((if (ok) t("psn.phone.renews") + " " else "") + t("psn.phone.private_window"))
        steps += PhoneStep.Link(t("psn.phone.login"), "https://www.playstation.com/")
        steps += PhoneStep.Link(t("psn.phone.show_npsso"), "https://ca.account.sony.com/api/v1/ssocookie")
        steps += PhoneStep.Input("npsso", t("psn.phone.paste"), secret = true, hint = t("psn.phone.paste_hint"))
        return steps
    }

    override fun phoneInput(key: String, value: String): String? {
        if (key != "npsso") return null
        val v = Regex("[A-Za-z0-9]{64}").find(value)?.value ?: return t("psn.error.not_npsso")
        host.setSecret("$id.npsso", v)
        return try {
            login.watch(v) { exchangeNpsso() }
            readNpssoExpiry()
            null
        } catch (e: Exception) { if (e.message.isNullOrBlank()) t("psn.error.login_failed") else Errors.text(e) }
    }

    override fun setup() = SetupFlow { ui ->
        ui.show(t("psn.setup.title"), null, t("psn.setup.hint") + " " + t("psn.unofficial"))
        ui.link(host.phoneSetupUrl(id), t("psn.setup.waiting"))
        while (!ui.cancelled && host.secret("$id.refresh").isEmpty()) Thread.sleep(700)
        if (ui.cancelled) return@SetupFlow
        val n = try { recent(3).joinToString { it.name } } catch (e: Exception) { "" }
        ui.show(t("psn.setup.done"), "✓", if (n.isNotEmpty()) t("psn.setup.recent", n) else "")
    }

    // ---- auth ----------------------------------------------------------------------------------------------------

    /**
     * NPSSO → authorization code (from the redirect, not followed) → tokens. The NPSSO is kept for the next renewal.
     * No code in an answer from Sony = the NPSSO is refused ([AuthExpired]); a server error or none at all is not.
     */
    private fun exchangeNpsso(): Tokens {
        val npsso = npsso.ifEmpty { throw AuthExpired(t("psn.error.no_npsso")) }
        val q = "access_type=offline&client_id=$CLIENT_ID&redirect_uri=${enc(REDIRECT)}&response_type=code&scope=${enc(SCOPE)}"
        val r = Http.request("GET", "$AUTH/authorize?$q", mapOf("Cookie" to "npsso=$npsso", "Accept" to "*/*"),
            timeoutMs = 8000, followRedirects = false)
        val code = Regex("[?&]code=([^&]+)").find(r.header("Location").orEmpty())?.groupValues?.get(1)
            ?: throw if (r.code >= 500 || r.code == 429) IOException(t("psn.error.login_http", r.code)) else AuthExpired(t("psn.error.npsso_invalid"))
        return token("grant_type=authorization_code&code=${enc(code)}&redirect_uri=${enc(REDIRECT)}&token_format=jwt")
    }

    /** When [readNpssoExpiry] last asked (a failed answer is not asked again for six hours). */
    @Volatile private var expiryAskedAt = 0L

    /**
     * The NPSSO's remaining lifetime from Sony (`expires_in`, seconds), stored as `npssoExpires`. Asked at login, and
     * alongside every renewal and the next data request while it is unknown (it was missing after a renewal).
     */
    private fun readNpssoExpiry() {
        val npsso = npsso.ifEmpty { return }
        expiryAskedAt = System.currentTimeMillis()
        try {
            val r = Http.get("https://ca.account.sony.com/api/v1/ssocookie", mapOf("Cookie" to "npsso=$npsso"), timeoutMs = 8000)
            val left = if (r.code == 200) r.json().optLong("expires_in", 0) else 0L
            // The answer's shape only, never the NPSSO.
            Log.i(TAG, "ssocookie: HTTP ${r.code}, expires_in ${if (left > 0) "${left / 86_400} d" else "missing"}")
            if (left > 0) host.editSettings(id) { it.put("npssoExpires", System.currentTimeMillis() + left * 1000) }
        } catch (e: Exception) { Log.i(TAG, "ssocookie: ${e.message}") }
    }

    /** The NPSSO's date is unknown and was not asked for six hours: ask now (on a worker, with a data request). */
    private fun expiryUnknown() = s.optLong("npssoExpires", 0) == 0L && npsso.isNotEmpty() &&
        System.currentTimeMillis() - expiryAskedAt > 6 * 3_600_000L

    /** A token answer: the access token (kept) and whether a refresh token came along (stored). */
    private class Tokens(val access: String, val refreshed: Boolean)

    /** Sony's token endpoint; a 400/401 means the grant (refresh token or code) was refused ([AuthExpired]). */
    private fun token(form: String): Tokens {
        val r = Http.request("POST", "$AUTH/token", mapOf("Authorization" to "Basic $BASIC"), form.toByteArray(), contentType = OAuth.FORM)
        if (r.code == 400 || r.code == 401) throw AuthExpired(t("psn.error.login_http", r.code))
        if (!r.ok) throw IOException(t("psn.error.login_http", r.code))
        val o = r.json()
        val token = access.keep(o.getString("access_token"), o.optLong("expires_in", 3600))
        val refresh = o.str("refresh_token")?.also { host.setSecret("$id.refresh", it) }
        o.optLong("refresh_token_expires_in", 0).takeIf { it > 0 }?.let { left ->
            host.editSettings(id) { it.put("refreshExpires", System.currentTimeMillis() + left * 1000) }
        }
        return Tokens(token, refresh != null)
    }

    /** The access token: the kept one while valid, else one renewal shared by every caller, its failure too ([AccessToken]). */
    private fun bearer(): String = access.get(::renew)

    /**
     * A valid access token: refreshed with the refresh token; when that has run out (10 days) or Sony refuses it,
     * the kept NPSSO gets a new one (and the NPSSO's expiry is read again). A network error fails without renewing.
     */
    private fun renew(): String {
        val refresh = host.secret("$id.refresh")
        val refreshExpired = s.optLong("refreshExpires", 0).let { it in 1..System.currentTimeMillis() + 60_000 }
        if (refresh.isEmpty() || refreshExpired) return renewWithNpsso()
        try { return token("grant_type=refresh_token&refresh_token=${enc(refresh)}&scope=${enc(SCOPE)}&token_format=jwt").access }
        catch (e: AuthExpired) { Log.i(TAG, "refresh token refused (${e.message}), renewing with the NPSSO") }
        return renewWithNpsso()
    }

    /** A new refresh token from the NPSSO; the old one is dropped only after that worked and brought none. */
    private fun renewWithNpsso(): String {
        val got = exchangeNpsso()
        if (!got.refreshed) host.setSecret("$id.refresh", null)
        readNpssoExpiryAlongside()
        return got.access
    }

    /**
     * [readNpssoExpiry] on a worker of its own, alongside the call that needs the token: Sony's date never holds that
     * call up (an unreachable Sony: one time limit, not two one after the other).
     */
    private fun readNpssoExpiryAlongside() {
        expiryAskedAt = System.currentTimeMillis()
        Bg.io.execute { readNpssoExpiry() }
    }

    /** A Web API call; a 401 is tried once more with a fresh access token, a second one is a refusal. */
    private fun api(path: String): JSONObject = login.watch(npsso) {
        if (expiryUnknown()) readNpssoExpiryAlongside()
        val token = bearer()
        val r = Http.get("$API$path", mapOf("Authorization" to "Bearer $token"))
        if (r.code != 401) return@watch Http.requireOk(r, "PlayStation").json()
        access.refused(token)
        Http.requireOk(Http.get("$API$path", mapOf("Authorization" to "Bearer ${bearer()}")), "PlayStation").json()
    }

    // ---- data ----------------------------------------------------------------------------------------------------

    override fun recent(limit: Int): List<PlayedTitle> {
        val a = api("/gamelist/v2/users/me/titles?categories=ps4_game,ps5_native_game&limit=$limit&offset=0").optJSONArray("titles")
            ?: return emptyList()
        return a.objects().map { t ->
            PlayedTitle(t.optString("titleId"), t.optString("name"), t.str("imageUrl"),
                isoMillis(t.optString("lastPlayedDateTime")), minutes(t.optString("playDuration")))
        }
    }

    override fun presence(): GamePresence? = try {
        val p = api("/userProfile/v1/internal/users/me/basicPresences?type=primary").optJSONObject("basicPresence") ?: return null
        val platform = p.optJSONObject("primaryPlatformInfo")
        val online = platform.str("onlineStatus") == "online"
        val g = p.optJSONArray("gameTitleInfoList")?.optJSONObject(0)
        GamePresence(online, g?.let { PlayedTitle(it.optString("npTitleId"), it.optString("titleName"),
            it.str("conceptIconUrl") ?: it.str("npTitleIconUrl"), null, null) }, platform.str("platform"))
    } catch (e: Exception) { Log.d(TAG, "presence: ${e.message}"); null }

    /** ISO 8601 duration (PT228H56M33S) → minutes. */
    private fun minutes(d: String): Long? {
        val m = Regex("""P(?:(\d+)D)?T?(?:(\d+)H)?(?:(\d+)M)?""").find(d) ?: return null
        val (days, h, min) = m.destructured
        return (days.toLongOrNull() ?: 0) * 1440 + (h.toLongOrNull() ?: 0) * 60 + (min.toLongOrNull() ?: 0)
    }

    companion object {
        private const val TAG = "NaviPsn"
        private const val AUTH = "https://ca.account.sony.com/api/authz/v3/oauth"
        private const val API = "https://m.np.playstation.com/api"
        // Public client of Sony's PlayStation app (as published in psn-api / PSNAWP).
        private const val CLIENT_ID = "09515159-7237-4370-9b40-3806e67c0891"
        private const val BASIC = "MDk1MTUxNTktNzIzNy00MzcwLTliNDAtMzgwNmU2N2MwODkxOnVjUGprYTV0bnRCMktxc1A="
        private const val REDIRECT = "com.scee.psxandroid.scecompcall://redirect"
        private const val SCOPE = "psn:mobile.v2.core psn:clientapp"
    }
}
