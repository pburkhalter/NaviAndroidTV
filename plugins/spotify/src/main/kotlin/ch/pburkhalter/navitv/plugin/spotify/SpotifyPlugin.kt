package ch.pburkhalter.navitv.plugin.spotify

import android.util.Log
import ch.pburkhalter.navitv.core.ArtistPage
import ch.pburkhalter.navitv.core.Field
import ch.pburkhalter.navitv.core.HttpCallback
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.MusicDevice
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicItem
import ch.pburkhalter.navitv.core.net.isoMillis
import ch.pburkhalter.navitv.core.LastPlayed
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.MusicService
import ch.pburkhalter.navitv.core.MusicShelf
import ch.pburkhalter.navitv.core.NowPlaying
import ch.pburkhalter.navitv.core.PhoneStep
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.Tool
import ch.pburkhalter.navitv.core.ToolError
import ch.pburkhalter.navitv.core.ToolParam
import ch.pburkhalter.navitv.core.net.AccessToken
import ch.pburkhalter.navitv.core.net.AuthExpired
import ch.pburkhalter.navitv.core.net.LoginState
import ch.pburkhalter.navitv.core.net.OAuth
import ch.pburkhalter.navitv.core.net.OAuth.enc
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.core.net.Http
import ch.pburkhalter.navitv.core.net.forEachObject
import ch.pburkhalter.navitv.core.net.objects
import ch.pburkhalter.navitv.core.net.str
import ch.pburkhalter.navitv.core.t
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Calendar
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap

/**
 * Spotify through the official Web API: browsing (recently played, playlists, saved albums, followed artists, an
 * artist's albums, the queue) and playback control via Spotify Connect. Audio plays in the Spotify app on the box
 * (Navi starts it in the background when it is not running yet) or on any other Connect device of the account.
 *
 * Login: Authorization Code with PKCE (no client secret on the box), step by step on the phone page (owner 2026-11-27: a
 * friend opens the developer portal with one button and follows the steps): ① create a Spotify app (Development Mode,
 * needs Premium) with the redirect URI [redirectUri], ② paste its client id, ③ sign in, ④ paste the address the browser
 * ended on. Spotify takes no LAN address as redirect, so a box without a public https address (one behind
 * a reverse proxy has: `<baseUrl>/callback/spotify`, [onCallback]) sends the login to http://127.0.0.1:8765/callback/spotify
 * ([redirectFor]): the phone's browser cannot load it, and its address carries the code (phone input "callback",
 * [parseReturn]). The TV's setup page shows the same steps and follows them ([setup]). The refresh token (secret
 * "spotify.refresh") keeps the box logged in for six months (Spotify's limit since 2026-07); access tokens (1 h) are
 * renewed automatically.
 *
 * Only endpoints Development Mode apps may still use (Feb 2026 changes, docs/plugins.md → Spotify): no artist top
 * tracks, related artists, recommendations or browse categories; playlist contents only of own and collaborative
 * playlists (others still play). No polling here: the launcher decides when to ask.
 */
class SpotifyPlugin internal constructor(
    private val net: Transport,
    private val clock: () -> Long,
    private val sleep: (Long) -> Unit,
) : MusicService, HttpCallback {
    constructor() : this(UrlTransport, { System.currentTimeMillis() }, { Thread.sleep(it) })

    override val id = "spotify"
    override val name = "Spotify"
    override val description get() = t("spotify.description")
    override val secretNames = listOf("refresh")
    override val fields get() = listOf(
        Field("clientId", t("spotify.field.client_id"), hint = t("spotify.field.client_id_hint")),
    )

    private lateinit var host: PluginHost
    private val s get() = host.settings(id)
    private val clientId get() = s.optString("clientId").trim()
    /** Where Spotify sends the login's code ([redirectFor] of Navi's address). */
    private val redirectUri get() = redirectFor(host.baseUrl)
    /** The login comes back to a page the phone cannot load: its address is pasted on the phone page. */
    private val pasted get() = redirectUri.startsWith(LOOPBACK)

    private val access = AccessToken(clock)
    /** After a long 429: no request before this time (epoch ms). */
    @Volatile private var blockedUntil = 0L
    /** The refresh token Spotify refused ("" once a refused one was deleted). */
    private val login = LoginState()

    /** Logins started from the phone page: state → PKCE verifier (a few minutes). */
    private val logins = ConcurrentHashMap<String, Pair<String, Long>>()

    override fun init(host: PluginHost) { this.host = host }

    override fun status(): PluginStatus {
        val refresh = host.secret("$id.refresh")
        return when {
            clientId.isEmpty() -> PluginStatus(false, t("spotify.status.no_client_id"), t("plugin.short.not_set_up"))
            login.refused(refresh) -> PluginStatus(false, t("spotify.status.login_expired"), t("plugin.short.login_expired"))
            refresh.isEmpty() -> PluginStatus(false, t("spotify.status.signed_out"), t("plugin.short.signed_out"))
            else -> PluginStatus(true, t("spotify.status.signed_in"))
        }
    }

    /** Stations are missing on purpose: the Web API has no radio (recommendations and Spotify's mixes are closed). */
    override val features: Set<MusicFeature> get() = if (status().ready) FEATURES else emptySet()

    /** The Spotify user id stored at login. */
    override val accountId: String get() = s.optString("userId")

    // ---- setup (phone page; the TV only shows the QR code) --------------------------------------------------------

    private fun authorizeUrl(): String {
        val now = System.currentTimeMillis()
        logins.entries.removeIf { now - it.value.second > 15 * 60_000L }
        val state = OAuth.random(16)
        val verifier = OAuth.random(48)
        logins[state] = verifier to now
        val challenge = OAuth.challenge(verifier)
        return "https://accounts.spotify.com/authorize?response_type=code&client_id=${enc(clientId)}" +
            "&redirect_uri=${enc(redirectUri)}&code_challenge_method=S256&code_challenge=$challenge&state=$state&scope=${enc(SCOPES)}"
    }

    /**
     * The phone page's steps by state: ① the developer portal and how to create the app there (the redirect URI to copy),
     * ② the client id; once it is saved ③ the login and ④ the address to paste ([pasted]); signed in, the account, the
     * box's app and a new login.
     */
    override fun phoneSteps() = when {
        clientId.isEmpty() -> listOf(
            PhoneStep.Text(t("spotify.phone.intro")),
            PhoneStep.Link(t("spotify.step", 1, t("spotify.phone.open_dashboard")), "https://developer.spotify.com/dashboard"),
            PhoneStep.Text(t("spotify.phone.create_app")),
            PhoneStep.Copy(t("spotify.phone.redirect_uri"), redirectUri),
            PhoneStep.Text(t("spotify.phone.create_app_save")),
            PhoneStep.Input("clientId", t("spotify.step", 2, t("spotify.phone.client_id")), hint = t("spotify.phone.client_id_hint")),
            PhoneStep.Text(t("spotify.phone.next_steps")),
        )
        host.secret("$id.refresh").isEmpty() -> listOfNotNull(
            PhoneStep.Done(t("spotify.phone.client_id_saved")),
            PhoneStep.Copy(t("spotify.phone.redirect_uri_check"), redirectUri),
            PhoneStep.Link(t("spotify.step", 3, t("spotify.phone.login")), authorizeUrl()),
            PhoneStep.Text(t("spotify.phone.login_hint")),
            if (pasted) PhoneStep.Text(t("spotify.step", 4, t("spotify.phone.paste_steps"))) else null,
            if (pasted) pasteInput() else null,
            PhoneStep.Input("clientId", t("spotify.phone.client_id_change")),
        )
        else -> listOfNotNull(
            PhoneStep.Done(s.optString("user").let { if (it.isNotEmpty()) t("spotify.phone.signed_in_as", it) else t("spotify.phone.signed_in") }),
            s.optString("boxDeviceName").takeIf { it.isNotEmpty() }?.let { PhoneStep.Done(t("spotify.phone.box_device", it)) },
            loginExpires()?.let { PhoneStep.Text(t("spotify.phone.valid_until", I18n.date(it))) },
            PhoneStep.Text(t("spotify.phone.box_app")),
            PhoneStep.Action("openBoxApp", t("spotify.phone.open_box_app")),
            if (followGranted()) null else PhoneStep.Text(t("spotify.phone.follow_scope")),
            PhoneStep.Link(t("spotify.phone.login_again"), authorizeUrl()),
            if (pasted) PhoneStep.Text(t("spotify.phone.paste_steps")) else null,
            if (pasted) pasteInput() else null,
        )
    }

    private fun pasteInput() = PhoneStep.Input("callback", t("spotify.phone.paste_address"),
        hint = t("spotify.phone.paste_address_hint", redirectUri), button = t("spotify.phone.connect"))

    /** When the refresh token runs out: six months after the login (Spotify, since 2026-07-20); null for older logins. */
    override fun loginExpires(): Long? {
        val at = s.optLong("loginAt", 0L).takeIf { it > 0 } ?: return null
        return Calendar.getInstance().apply { timeInMillis = at; add(Calendar.MONTH, 6) }.timeInMillis
    }

    /**
     * The TV's side (Einstellungen → Dienste & Zugänge → Spotify, the wizard's Spotify step): the QR code to the phone page
     * with the steps in short, which follow the phone (client id saved, signed in).
     */
    override fun setup() = SetupFlow { ui ->
        // Connected already: the QR stays, the phone page signs in anew (the renewal every 6 months, new scopes), changes
        // the Client-ID and opens the box app (owner 2026-11-25: the page showed only „verbunden“, no way to log in again).
        if (status().ready) {
            ui.show(t("spotify.setup.connected"), null, t("spotify.setup.connected_hint"))
            ui.link(host.phoneSetupUrl(id), t("spotify.setup.manage"))
            while (!ui.cancelled) Thread.sleep(700)
            return@SetupFlow
        }
        var shown: Boolean? = null
        while (!ui.cancelled && !status().ready) {
            val saved = clientId.isNotEmpty()
            if (saved != shown) {
                shown = saved
                ui.show(if (saved) t("spotify.setup.title_login") else t("spotify.setup.title"), null, tvSteps(saved))
                ui.link(host.phoneSetupUrl(id), t("spotify.setup.waiting"))
            }
            Thread.sleep(700)
        }
        if (ui.cancelled) return@SetupFlow
        val user = s.optString("user")
        ui.show(t("spotify.setup.done"), "✓", if (user.isNotEmpty()) t("spotify.phone.signed_in_as", user) else "")
    }

    /** The phone page's steps in one line for the TV; [saved]: the first two are done. */
    private fun tvSteps(saved: Boolean): String {
        val steps = if (saved) mutableListOf(t("spotify.setup.step.done"))
        else mutableListOf(t("spotify.step", 1, t("spotify.setup.step.app")), t("spotify.step", 2, t("spotify.setup.step.client_id")))
        steps += t("spotify.step", 3, t("spotify.phone.login"))
        if (pasted) steps += t("spotify.step", 4, t("spotify.setup.step.paste"))
        return steps.joinToString(" · ")
    }

    /**
     * The end of a login (the redirect at /callback/spotify, or the pasted address): a state this plugin handed out (one
     * attempt each), then the code for tokens. A message for the person either way.
     */
    override fun onCallback(query: Map<String, String>): String {
        val state = query["state"].orEmpty()
        query["error"]?.let { err ->
            logins.remove(state)
            return if (err == "access_denied") t("spotify.callback.cancelled") else t("spotify.callback.denied", err)
        }
        val verifier = logins.remove(state)?.first
            ?: return t("spotify.callback.expired")
        val code = query["code"] ?: return t("spotify.error.no_code")
        return try {
            val r = net.request("POST", TOKEN_URL, emptyMap(), OAuth.form(
                "grant_type" to "authorization_code", "code" to code, "redirect_uri" to redirectUri,
                "client_id" to clientId, "code_verifier" to verifier,
            ), OAuth.FORM)
            // invalid_grant: the code ran out (minutes) or was used already (a second paste).
            if (r.code == 400) return t("spotify.callback.code_used")
            if (!r.ok) return t("spotify.callback.failed", r.code)
            val before = s.optString("userId")
            s.remove("scopes")  // the new login's own (sent with its tokens)
            takeTokens(r.json())
            val me = try { api("GET", "/me") } catch (e: IOException) { Log.w(TAG, "me: ${e.message}"); null }
            val uid = me.str("id").orEmpty()
            // Another account (or one that cannot be told): nothing of the old one may stay, not even the box device.
            val other = uid.isEmpty() || uid != before
            host.editSettings(id) { st ->
                st.put("loginAt", clock())
                if (other) ACCOUNT_SETTINGS.forEach { st.remove(it) }
                if (uid.isNotEmpty()) st.put("userId", uid).put("user", me?.optString("display_name").orEmpty())
            }
            if (other) forgetAccount()
            t("spotify.callback.done")
        } catch (e: Exception) { Errors.text(e) }
    }

    /** Drops what Navi remembers of the account's library (a login with another account must not show the old one). */
    private fun forgetAccount() {
        closed.clear()
        synchronized(albumTracks) { albumTracks.clear() }
        synchronized(marks) { marks.clear() }
        synchronized(cursors) { cursors.clear() }
        totals.clear()
        artistsFollowed = true
        lastContext = null
    }

    /** Keeps the answer's tokens; returns the access token. */
    private fun takeTokens(o: JSONObject): String {
        val token = access.keep(o.getString("access_token"), o.optLong("expires_in", 3600))
        o.str("refresh_token")?.let { host.setSecret("$id.refresh", it) }
        login.succeeded()
        // The granted scopes decide what is offered (followed artists need a login since this version).
        o.str("scope")?.takeIf { it != s.optString("scopes") }?.let { scope -> host.editSettings(id) { it.put("scopes", scope) } }
        return token
    }

    private fun followGranted() = "user-follow-read" in s.optString("scopes").split(' ')

    /** The access token: the kept one while valid, else one renewal shared by every caller, its failure too ([AccessToken]). */
    private fun token(): String = access.get(::renew)

    private fun renew(): String {
        val refresh = host.secret("$id.refresh").ifEmpty { throw AuthExpired(t("spotify.error.signed_out")) }
        val r = net.request("POST", TOKEN_URL, emptyMap(), OAuth.form(
            "grant_type" to "refresh_token", "refresh_token" to refresh, "client_id" to clientId,
        ), OAuth.FORM)
        if (r.code == 400) {
            // invalid_grant: revoked or older than six months. Do not retry; the phone page offers a new login.
            host.setSecret("$id.refresh", null)
            host.editSettings(id) { it.remove("loginAt"); it.remove("scopes") }
            login.refuse("")
            throw AuthExpired(t("spotify.error.login_expired"))
        }
        if (!r.ok) throw failed(r.code)
        return takeTokens(r.json())
    }

    /** A status Spotify answered that has no text of its own: worded like core's [Errors] (the code stays for the checks). */
    private fun failed(code: Int) = SpotifyException(code, Errors.text(Http.StatusError(code, "Spotify")))

    /**
     * Web API call; null for 204 or an empty body. A 401 renews the token once; a 429 waits once when Spotify asks
     * for at most [MAX_WAIT_S], else every call fails without a request until the wait is over.
     */
    private fun api(method: String, path: String, body: JSONObject? = null): JSONObject? {
        var renewed = false
        var waited = false
        while (true) {
            if (clock() < blockedUntil) throw SpotifyException(429, t("spotify.error.rate_limited"))
            val bearer = token()
            val r = net.request(method, API + path, mapOf("Authorization" to "Bearer $bearer"),
                body?.toString()?.toByteArray() ?: if (method == "PUT" || method == "POST") ByteArray(0) else null, JSON)
            when {
                r.ok -> {
                    login.succeeded()
                    return if (r.code == 204 || r.body.isEmpty()) null else try { r.json() } catch (e: Exception) { null }
                }
                r.code == 401 && !renewed -> { access.refused(bearer); renewed = true }
                r.code == 429 -> {
                    val wait = (r.retryAfterS ?: DEFAULT_WAIT_S).coerceAtLeast(1)
                    if (!waited && wait <= MAX_WAIT_S) { waited = true; sleep(wait * 1000); continue }
                    blockedUntil = clock() + wait * 1000
                    Log.w(TAG, "rate limited for $wait s ($method ${path.substringBefore('?')})")
                    throw SpotifyException(429, t("spotify.error.rate_limited"))
                }
                r.code == 401 -> {
                    // Refused again with a fresh access token: the login itself (app removed, access revoked).
                    login.refuse(host.secret("$id.refresh"))
                    throw AuthExpired(t("spotify.error.unauthorized"))
                }
                r.code == 404 && path.startsWith("/me/player") -> throw SpotifyException(404, t("spotify.error.no_active_device"))
                r.code == 403 -> throw SpotifyException(403, t("spotify.error.forbidden"))
                else -> throw failed(r.code)
            }
        }
    }

    /** Library reads: refused (403) or missing (404) means "nothing there", which is how removed endpoints answer. */
    private inline fun <T> orEmpty(what: String, block: () -> List<T>): List<T> = try { block() } catch (e: SpotifyException) {
        if (e.code != 403 && e.code != 404) throw e
        Log.i(TAG, "$what: HTTP ${e.code}")
        emptyList()
    }

    /** One page of an offset-paged list: the parsed items, how many entries the page had and the list's total. */
    private class Page(val items: List<MusicItem>, val raw: Int, val total: Int)

    /** [limit] items from [start] in pages of at most [max] (each call of [fetch] gets offset and count). */
    private fun paged(start: Int, limit: Int, max: Int, fetch: (Int, Int) -> Page): List<MusicItem> {
        val out = ArrayList<MusicItem>()
        var offset = start.coerceAtLeast(0)
        val want = limit.coerceAtLeast(1)
        while (out.size < want) {
            val n = minOf(max, want - out.size)
            val p = fetch(offset, n)
            out += p.items
            offset += p.raw
            if (p.raw < n || offset >= p.total) break
        }
        return if (out.size > want) out.subList(0, want).toList() else out
    }

    private fun items(o: JSONObject?) = o?.optJSONArray("items") ?: JSONArray()

    // ---- browsing ------------------------------------------------------------------------------------------------

    /**
     * Recently played, playlists, top and saved tracks; a shelf that fails is left out. When none of them answered
     * (offline, the login refused), the first failure is thrown, so the page says why instead of showing nothing.
     */
    override fun shelves(): List<MusicShelf> {
        val out = ArrayList<MusicShelf>()
        var failure: Exception? = null
        var answered = false
        fun shelf(what: String, block: () -> Unit) {
            try { block(); answered = true } catch (e: Exception) { Log.w(TAG, "$what: ${e.message}"); if (failure == null) failure = e }
        }
        shelf("recently played") {
            val seen = HashSet<String>()
            val items = items(api("GET", "/me/player/recently-played?limit=40"))
            val list = ArrayList<MusicItem>()
            items.forEachObject { o ->
                val tr = o.optJSONObject("track") ?: return@forEachObject
                // Local files have no id: they count by uri.
                if (seen.add(tr.str("id") ?: tr.optString("uri"))) list += track(tr, o.optJSONObject("context").str("uri"))
            }
            if (list.isNotEmpty()) out += MusicShelf(t("spotify.shelf.recent"), list.take(20))
        }
        shelf("playlists") {
            val list = playlistPage(0, 30).items
            if (list.isNotEmpty()) out += MusicShelf(t("spotify.shelf.playlists"), list)
        }
        shelf("top") {
            val items = items(api("GET", "/me/top/tracks?limit=20&time_range=short_term"))
            val list = items.objects().map { track(it, null) }
            if (list.isNotEmpty()) out += MusicShelf(t("spotify.shelf.top"), list)
        }
        shelf("saved") {
            val items = items(api("GET", "/me/tracks?limit=20"))
            val list = items.objects().mapNotNull { it.optJSONObject("track") }.map { track(it, null) }
            if (list.isNotEmpty()) out += MusicShelf(t("spotify.shelf.saved"), list)
        }
        if (!answered) failure?.let { throw it }
        return out
    }

    /** Search allows at most 10 per type since 2026; 5 keep the answer small. */
    override fun search(query: String): List<MusicItem> {
        val o = api("GET", "/search?type=track,playlist,album,artist&limit=5&market=from_token&q=${enc(query)}") ?: return emptyList()
        val out = ArrayList<MusicItem>()
        val me = s.optString("userId").ifEmpty { null }
        items(o.optJSONObject("playlists")).forEachObject { out += playlist(it, foreign(it, me)) }
        items(o.optJSONObject("albums")).forEachObject { out += album(it) }
        items(o.optJSONObject("tracks")).forEachObject { out += track(it, null) }
        items(o.optJSONObject("artists")).forEachObject { out += artist(it) }
        return out
    }

    // ---- Für dich (owner 2026-11-29, Musik variant A; Development Mode endpoints only) -----------------------------

    /**
     * The containers of what was played lately, newest first, each once: an album (from the track itself), a playlist
     * (`GET /playlists/{id}`) or an artist (`GET /artists/{id}`); a track played without one counts as its album. A
     * container that cannot be read is left out; the lookups are kept ([contexts]).
     */
    override fun recentContexts(limit: Int): List<MusicItem> {
        val out = ArrayList<MusicItem>()
        val seen = HashSet<String>()
        items(api("GET", "/me/player/recently-played?limit=50")).forEachObject { o ->
            if (out.size >= limit) return@forEachObject
            val tr = o.optJSONObject("track") ?: return@forEachObject
            val key = o.optJSONObject("context").str("uri") ?: tr.optJSONObject("album").str("uri") ?: return@forEachObject
            if (!seen.add(key)) return@forEachObject
            context(key, tr)?.let { out += it }
        }
        return out
    }

    /** The container [uri] as a row's item ([track] gives an album without a request). */
    private fun context(uri: String, track: JSONObject?): MusicItem? {
        synchronized(contexts) { contexts[uri] }?.let { return it }
        val item = try {
            when {
                uri.startsWith("spotify:album:") -> track?.optJSONObject("album")?.takeIf { it.str("uri") == uri }?.let { al ->
                    val a = album(al)
                    MusicItem(a.id, a.title, t("spotify.album_by", a.subtitle), a.imageUrl, a.uri, kind = MusicKind.ALBUM,
                        artistUri = a.artistUri, largeImageUrl = a.largeImageUrl)
                } ?: api("GET", "/albums/${uri.substringAfterLast(':')}?market=from_token")?.let { al ->
                    val a = album(al)
                    MusicItem(a.id, a.title, t("spotify.album_by", a.subtitle), a.imageUrl, a.uri, kind = MusicKind.ALBUM,
                        artistUri = a.artistUri, largeImageUrl = a.largeImageUrl)
                }
                uri.startsWith("spotify:playlist:") || uri.contains(":playlist:") ->
                    api("GET", "/playlists/${uri.substringAfterLast(':')}")?.let { p ->
                        val pl = playlist(p, foreign(p, s.optString("userId").ifEmpty { null }))
                        val n = (p.optJSONObject("items") ?: p.optJSONObject("tracks"))?.optInt("total", -1) ?: -1
                        MusicItem(pl.id, pl.title, if (n >= 0) t("spotify.playlist_count", n) else t("spotify.playlist"), pl.imageUrl, pl.uri,
                            kind = MusicKind.PLAYLIST, detail = pl.detail, largeImageUrl = pl.largeImageUrl, tracksHidden = pl.tracksHidden)
                    }
                uri.startsWith("spotify:artist:") -> api("GET", "/artists/${uri.substringAfterLast(':')}")?.let { artist(it) }
                else -> null
            }
        } catch (e: IOException) { Log.d(TAG, "context $uri: ${e.message}"); null }
        if (item != null) synchronized(contexts) { contexts[uri] = item }
        return item
    }

    /** Containers read before ([context]); a few dozen at most. */
    private val contexts = object : LinkedHashMap<String, MusicItem>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MusicItem>?) = size > 64
    }

    override fun topArtists(limit: Int): List<MusicItem> =
        items(api("GET", "/me/top/artists?limit=${limit.coerceIn(1, 50)}&time_range=medium_term")).objects().map { artist(it) }

    /**
     * The last track played, its container and when; where it stopped from the player when it holds that track paused
     * (`GET /me/player`; nothing there: 0).
     */
    override fun lastPlayed(): LastPlayed? {
        val o = items(api("GET", "/me/player/recently-played?limit=1")).objects().firstOrNull() ?: return null
        val tr = o.optJSONObject("track") ?: return null
        val ctxUri = o.optJSONObject("context").str("uri") ?: tr.optJSONObject("album").str("uri") ?: return null
        val ctx = context(ctxUri, tr) ?: return null
        val at = isoMillis(o.str("played_at")) ?: 0L
        val player = try { api("GET", "/me/player") } catch (e: IOException) { null }
        val pos = player?.takeIf { !it.optBoolean("is_playing") && it.optJSONObject("item").str("uri") == tr.str("uri") }?.optLong("progress_ms") ?: 0L
        return LastPlayed(ctx, track(tr, ctxUri), at, pos)
    }

    /** The track in its album or playlist at its position (an artist: from its start), on Navi's device. */
    override fun resume(last: LastPlayed, deviceId: String?) {
        val path = "/me/player/play?device_id=${enc(deviceId ?: target())}"
        val ctx = offsetContext(last.context.uri)
        val body = if (ctx != null) JSONObject().put("context_uri", ctx).put("offset", JSONObject().put("uri", last.track.uri))
            .put("position_ms", last.positionMs.coerceAtLeast(0))
            else JSONObject().put("context_uri", last.context.uri)
        api("PUT", path, body)
    }

    /** spotify:album:ID → https://open.spotify.com/album/ID (a Sonos plays these through its own Spotify). */
    override fun shareLink(uri: String): String? = shareLinkOf(uri)

    override fun recentlyPlayed(limit: Int): List<MusicItem> {
        val items = items(api("GET", "/me/player/recently-played?limit=${limit.coerceIn(1, 50)}"))
        return items.objects().mapNotNull { o -> o.optJSONObject("track")?.let { track(it, o.optJSONObject("context").str("uri")) } }
    }

    // ---- library -------------------------------------------------------------------------------------------------

    /**
     * Saved albums. Each comes with its first 50 tracks (Spotify sends them along, there is no lighter request), so
     * [tracks] of a saved album usually needs no request at all.
     */
    override fun albums(start: Int, limit: Int): List<MusicItem> = orEmpty("albums") {
        paged(start, limit, 50) { off, n ->
            val o = api("GET", "/me/albums?limit=$n&offset=$off&market=from_token")
            noteTotal(MusicKind.ALBUM, o)
            val a = items(o)
            Page(a.objects().mapNotNull { it.optJSONObject("album") }.map { al ->
                album(al).also { remember(al, it) }
            }, a.length(), o?.optInt("total", 0) ?: 0)
        }
    }

    /** Where [artists] came from at start 0, so later pages continue the same list. */
    @Volatile private var artistsFollowed = true
    /** `after` cursors of the followed artists by offset (that endpoint pages by cursor, not offset). */
    private val cursors = HashMap<Int, String>()

    /**
     * Followed artists. Without the permission (a login from before this version) or when the person follows none,
     * the most played artists stand in, so the tab is never empty for no reason.
     */
    override fun artists(start: Int, limit: Int): List<MusicItem> {
        if (start <= 0) {
            token() // a renewal tells the granted scopes (free while the access token is valid)
            artistsFollowed = followGranted()
        }
        if (artistsFollowed) {
            val list = try { followed(start.coerceAtLeast(0), limit.coerceAtLeast(1)) } catch (e: SpotifyException) {
                if (e.code != 403 && e.code != 404) throw e
                Log.i(TAG, "followed artists: HTTP ${e.code}")
                null
            }
            if (list != null && (list.isNotEmpty() || start > 0)) return list
            artistsFollowed = false
        }
        return orEmpty("top artists") {
            paged(start, limit, 50) { off, n ->
                val o = api("GET", "/me/top/artists?limit=$n&offset=$off&time_range=medium_term")
                noteTotal(MusicKind.ARTIST, o)
                val a = items(o)
                Page(a.objects().map { artist(it) }, a.length(), o?.optInt("total", 0) ?: 0)
            }
        }
    }

    private fun followed(start: Int, limit: Int): List<MusicItem> {
        var offset: Int
        var after: String?
        synchronized(cursors) {
            if (start == 0) cursors.clear()
            offset = cursors.keys.filter { it <= start }.maxOrNull() ?: 0
            after = cursors[offset]
        }
        val out = ArrayList<MusicItem>()
        while (out.size < limit) {
            // Walk up to [start] first (only when a page in between was never read), then collect.
            val n = if (offset < start) minOf(50, start - offset) else minOf(50, limit - out.size)
            val o = api("GET", "/me/following?type=artist&limit=$n" + (after?.let { "&after=${enc(it)}" } ?: ""))?.optJSONObject("artists") ?: break
            if (o.optInt("total", 0) > 0) noteTotal(MusicKind.ARTIST, o) // none followed: the top artists stand in
            val a = items(o)
            if (offset >= start) a.forEachObject { out += artist(it) }
            offset += a.length()
            after = o.optJSONObject("cursors").str("after")
            after?.let { c -> synchronized(cursors) { cursors[offset] = c } }
            if (after == null || a.length() < n) break
        }
        return out
    }

    /** Own and followed playlists (only own and collaborative ones show their tracks, see [tracks]). */
    override fun playlists(start: Int, limit: Int): List<MusicItem> = orEmpty("playlists") {
        paged(start, limit, 50) { off, n -> playlistPage(off, n) }
    }

    private fun playlistPage(offset: Int, limit: Int): Page {
        val o = api("GET", "/me/playlists?limit=$limit&offset=$offset")
        noteTotal(MusicKind.PLAYLIST, o)
        val a = items(o)
        val me = userId()
        val list = a.objects().map { p ->
            val hidden = foreign(p, me)
            if (hidden) closed.add(p.optString("id")) else closed.remove(p.optString("id"))
            playlist(p, hidden)
        }
        return Page(list, a.length(), o?.optInt("total", 0) ?: 0)
    }

    /** The account's user id (stored at login; asked once for logins from before). */
    private fun userId(): String? {
        s.optString("userId").takeIf { it.isNotEmpty() }?.let { return it }
        val me = try { api("GET", "/me") } catch (e: SpotifyException) { null } ?: return null
        val uid = me.str("id") ?: return null
        host.editSettings(id) { st ->
            st.put("userId", uid)
            me.str("display_name")?.let { st.put("user", it) }
        }
        return uid
    }

    /** Playlists whose contents Spotify does not show this app (other people's); asking would only give a 403. */
    private val closed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Tracks of saved albums (album id → tracks), from [albums]; a few dozen albums, least recently used out. */
    private val albumTracks = object : LinkedHashMap<String, List<MusicItem>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<MusicItem>>?) = size > 64
    }

    /** Keeps the tracks a saved album came with, when they are all of them. */
    private fun remember(al: JSONObject, item: MusicItem) {
        val tr = al.optJSONObject("tracks") ?: return
        val a = items(tr)
        if (a.length() == 0 || a.length() < tr.optInt("total", Int.MAX_VALUE)) return
        val list = a.objects().filter { playable(it) }
            .map { track(it, item.uri, item.imageUrl, item.title, item.largeImageUrl) }
        synchronized(albumTracks) { albumTracks[item.id] = list }
    }

    /** The first page of an album's or playlist's tracks (one request; [PAGE] tracks). */
    override fun tracks(container: MusicItem): List<MusicItem> = tracks(container, 0, PAGE)

    /**
     * An album's or playlist's tracks from [start] in order, each with the container as context (playback continues
     * there). Local files, episodes, vanished tracks and tracks not available in the account's country are left out;
     * [start] counts the tracks returned, so pages follow each other without gaps or doubles although Spotify's
     * offsets count the left-out entries too (see [walk]).
     */
    override fun tracks(container: MusicItem, start: Int, limit: Int): List<MusicItem> {
        val uri = container.uri
        if (!uri.startsWith("spotify:album:") && !uri.startsWith("spotify:playlist:")) return emptyList()
        val cid = idOf(uri)
        val from = start.coerceAtLeast(0)
        val n = limit.coerceAtLeast(1)
        return when {
            uri.startsWith("spotify:album:") -> {
                synchronized(albumTracks) { albumTracks[cid] }?.let { return it.drop(from).take(n) }
                orEmpty("album tracks") {
                    walk(uri, from, n) { off, count ->
                        val o = api("GET", "/albums/$cid/tracks?limit=$count&offset=$off&market=from_token")
                        val a = items(o)
                        Entries((0 until a.length()).map { i ->
                            a.optJSONObject(i)?.takeIf { playable(it) }?.let { track(it, uri, container.imageUrl, container.title, container.largeImageUrl) }
                        }, o?.optInt("total", 0) ?: 0)
                    }
                }.also { if (from == 0 && it.isNotEmpty() && it.size < n) synchronized(albumTracks) { albumTracks[cid] = it } }
            }
            uri.startsWith("spotify:playlist:") -> {
                if (container.tracksHidden || cid in closed) return emptyList()
                try {
                    walk(uri, from, n) { off, count ->
                        val o = api("GET", "/playlists/$cid/items?limit=$count&offset=$off&market=from_token&fields=${enc(PLAYLIST_FIELDS)}")
                        val a = items(o)
                        Entries((0 until a.length()).map { i ->
                            a.optJSONObject(i)?.let { e -> (e.optJSONObject("item") ?: e.optJSONObject("track"))?.takeIf { playable(it, e.optBoolean("is_local")) } }
                                ?.let { track(it, uri) }
                        }, o?.optInt("total", 0) ?: 0)
                    }
                } catch (e: SpotifyException) {
                    if (e.code != 403 && e.code != 404) throw e
                    // Someone else's playlist (Development Mode shows only own and collaborative ones); it still plays.
                    closed.add(cid)
                    emptyList()
                }
            }
            else -> emptyList()
        }
    }

    /** One page as Spotify sent it: one element per entry (null = left out) and the list's total. */
    private class Entries(val items: List<MusicItem?>, val total: Int)

    /** Per track list (its uri): track index → Spotify offset where an earlier page ended; a few dozen lists. */
    private val marks = object : LinkedHashMap<String, TreeMap<Int, Int>>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TreeMap<Int, Int>>?) = size > 32
    }

    /**
     * [limit] tracks from track index [start] of the list [key], in requests of at most [PAGE]: continues at the offset
     * where an earlier page ended, else walks there from the nearest known one. Start 0 forgets the marks (the
     * playlist may have changed since).
     */
    private fun walk(key: String, start: Int, limit: Int, fetch: (Int, Int) -> Entries): List<MusicItem> {
        val m = synchronized(marks) { marks.getOrPut(key) { TreeMap() } }
        var index: Int
        var offset: Int
        synchronized(m) {
            if (start == 0) m.clear()
            m.putIfAbsent(0, 0)
            val e = m.floorEntry(start)
            index = e.key
            offset = e.value
        }
        val out = ArrayList<MusicItem>()
        while (out.size < limit) {
            val count = minOf(PAGE, start - minOf(index, start) + limit - out.size)
            val p = fetch(offset, count)
            for (item in p.items) {
                if (out.size == limit) break
                offset++
                if (item == null) continue
                if (index >= start) out += item
                index++
            }
            synchronized(m) { m[index] = offset }
            if (p.items.size < count || offset >= p.total) break
        }
        return out
    }

    /**
     * An artist's page: albums and singles (the endpoint allows 10 per request since 2026) and, instead of the top
     * tracks Spotify removed in Feb 2026, the best search hits by this artist. No related artists (closed since
     * Nov 2024). [artist] may also be a track or an album: then its first artist ([MusicItem.artistUri], one request
     * for the artist's name and picture; e.g. "go to artist" in the player).
     */
    override fun artist(artist: MusicItem): ArtistPage? {
        val a = resolveArtist(artist) ?: return null
        val aid = idOf(a.uri)
        val albums = orEmpty("artist albums") {
            val a2 = items(api("GET", "/artists/$aid/albums?include_groups=album,single&market=from_token&limit=10"))
            a2.objects().map { album(it) }
        }
        val top = orEmpty("artist tracks") {
            val q = "artist:\"${a.title.replace("\"", "")}\""
            val a2 = items(api("GET", "/search?type=track&limit=10&market=from_token&q=${enc(q)}")?.optJSONObject("tracks"))
            a2.objects().filter { tr ->
                val ar = tr.optJSONArray("artists")
                ar != null && ar.objects().any { it.str("id") == aid }
            }.map { track(it, null) }
        }
        return ArtistPage(a, top, albums)
    }

    private fun resolveArtist(item: MusicItem): MusicItem? {
        val uri = item.uri
        if (uri.startsWith("spotify:artist:")) return item
        return try {
            // Tracks and albums carry their first artist ([MusicItem.artistUri]); older items ask the track or album.
            val aid = item.artistUri?.takeIf { it.startsWith("spotify:artist:") }?.let(::idOf) ?: run {
                val path = when {
                    uri.startsWith("spotify:track:") -> "/tracks/"
                    uri.startsWith("spotify:album:") -> "/albums/"
                    else -> return null
                }
                (api("GET", path + idOf(uri))?.optJSONArray("artists")?.optJSONObject(0)).str("id") ?: return null
            }
            // The artist object of a track carries no picture; the artist's own one does.
            api("GET", "/artists/${idOf(aid)}")?.let { artist(it) }
        } catch (e: SpotifyException) {
            if (e.code != 403 && e.code != 404) throw e
            null
        }
    }

    // ---- playback ------------------------------------------------------------------------------------------------

    /** The album or playlist playing, from the last [nowPlaying]; the queue's tracks continue in it. */
    @Volatile private var lastContext: String? = null

    override fun nowPlaying(): NowPlaying? {
        val p = api("GET", "/me/player") ?: return null
        val ctx = p.optJSONObject("context").str("uri")
        lastContext = offsetContext(ctx)
        val tr = p.optJSONObject("item") ?: return null
        val dev = p.optJSONObject("device")
        return NowPlaying(
            tr.optString("name"), artists(tr), images(tr.optJSONObject("album")?.optJSONArray("images")), p.optBoolean("is_playing"),
            p.optLong("progress_ms"), tr.optLong("duration_ms"), dev.str("name"), dev.str("id"),
            dev?.takeIf { it.has("volume_percent") && !it.isNull("volume_percent") }?.optInt("volume_percent"),
            album = tr.optJSONObject("album").str("name"),
            trackUri = tr.str("uri"), contextUri = ctx,
            largeImageUrl = largeImage(tr.optJSONObject("album")?.optJSONArray("images")),
            shuffle = if (p.has("shuffle_state") && !p.isNull("shuffle_state")) p.optBoolean("shuffle_state") else null,
        )
    }

    /** The next tracks (Spotify sends up to about 20, the person's own queue first). */
    override fun queue(): List<MusicItem> {
        val o = try { api("GET", "/me/player/queue") } catch (e: SpotifyException) {
            if (e.code != 403 && e.code != 404) throw e
            null
        } ?: return emptyList()
        val a = o.optJSONArray("queue") ?: return emptyList()
        val ctx = lastContext
        return a.objects().filter { it.optString("type", "track") == "track" }.map { track(it, ctx) }
    }

    override fun seek(positionMs: Long) { api("PUT", "/me/player/seek?position_ms=${positionMs.coerceAtLeast(0)}") }

    /** On the active device (as play/pause); [nowPlaying] tells the state afterwards. */
    override fun shuffle(on: Boolean) { api("PUT", "/me/player/shuffle?state=$on") }

    // ---- counts ----------------------------------------------------------------------------------------------------

    private class Total(val n: Int, val at: Long)

    /** The library's sizes by kind, from the `total` of every page Navi reads anyway (albums, artists, playlists). */
    private val totals = ConcurrentHashMap<MusicKind, Total>()

    private fun noteTotal(kind: MusicKind, page: JSONObject?) {
        if (page != null && page.has("total")) totals[kind] = Total(page.optInt("total"), clock())
    }

    /**
     * "42 Alben": the total of the last page read (no request), else one request for a single entry. Artists count
     * the list [artists] shows: the followed ones, or the most played when there are none (or no permission).
     * -1 when Spotify does not tell (an error is not worth an exception for a number).
     */
    override fun count(kind: MusicKind): Int {
        if (kind != MusicKind.ALBUM && kind != MusicKind.ARTIST && kind != MusicKind.PLAYLIST) return -1
        totals[kind]?.takeIf { clock() - it.at < COUNT_TTL_MS }?.let { return it.n }
        return try {
            when (kind) {
                MusicKind.ALBUM -> noteTotal(kind, api("GET", "/me/albums?limit=1&market=from_token"))
                MusicKind.PLAYLIST -> noteTotal(kind, api("GET", "/me/playlists?limit=1"))
                else -> {
                    token() // a renewal tells the granted scopes
                    val followed = if (followGranted()) try {
                        api("GET", "/me/following?type=artist&limit=1")?.optJSONObject("artists")
                    } catch (e: SpotifyException) { if (e.code != 403 && e.code != 404) throw e; null } else null
                    if (followed != null && followed.optInt("total", 0) > 0) noteTotal(kind, followed)
                    else noteTotal(kind, api("GET", "/me/top/artists?limit=1&time_range=medium_term"))
                }
            }
            totals[kind]?.n ?: -1
        } catch (e: IOException) {
            Log.i(TAG, "count $kind: ${e.message}")
            -1
        }
    }

    override fun devices(): List<MusicDevice> {
        val a = api("GET", "/me/player/devices")?.optJSONArray("devices") ?: return emptyList()
        // A device without an id (JSON null: a restricted one) cannot be played on or moved to.
        return a.objects().mapNotNull { d ->
            MusicDevice(d.str("id") ?: return@mapNotNull null, d.optString("name"), d.optString("type"), d.optBoolean("is_active"),
                if (d.isNull("volume_percent")) null else d.optInt("volume_percent"))
        }
    }

    /** The box's name in Android (Einstellungen → Gerätename, "TV-Box 1"): its Spotify app registers under it. */
    internal var boxName: () -> String? = {
        android.provider.Settings.Global.getString(host.context.contentResolver, android.provider.Settings.Global.DEVICE_NAME)
    }

    /**
     * The box's own Spotify app among [list]: the remembered id; else the TV device with the box's name ([boxName], or
     * the remembered one): the app registers under it, with a new id after a sign-in, an update or a new account (owner
     * 2026-11-25: the app was running as "TV-Box 1", Navi did not know its id, brought it to the front and gave up);
     * else, after a wake, a TV device that was not in [before]. Remembered when found by anything but the id.
     */
    private fun box(list: List<MusicDevice>, before: Set<String>? = null): MusicDevice? {
        val boxId = s.optString("boxDevice")
        if (boxId.isNotEmpty()) list.firstOrNull { it.id == boxId }?.let { return it }
        val names = listOfNotNull(boxName()?.takeIf { it.isNotBlank() }, s.optString("boxDeviceName").ifEmpty { null })
        val d = list.firstOrNull { it.type.equals("TV", true) && names.any { n -> it.name.equals(n, true) } }
            ?: before?.let { b -> list.firstOrNull { it.id !in b && it.type.equals("TV", true) } }
            ?: return null
        Log.i(TAG, "box device: ${d.name}/${d.type}")
        host.editSettings(id) { it.put("boxDevice", d.id).put("boxDeviceName", d.name) }
        return d
    }

    /** The login allows the Web Playback SDK (logins before 2026-11-25 lack it until the next one). */
    private fun streamingGranted() = "streaming" in s.optString("scopes").split(' ')

    /**
     * Navi itself as the player ([WebPlayer]): its device id once it is ready, else null (a login without the scope,
     * an error, 8 s without an answer): the box's app plays then.
     */
    private fun naviDevice(): String? {
        if (!streamingGranted()) return null
        webPlayer.start()
        return webPlayer.awaitReady(8_000).also { if (it == null) Log.w(TAG, "Navi player not ready (${webPlayer.state}): the box app plays") }
    }

    /**
     * The device to play on: Navi itself ([naviDevice]), else the box's Spotify app ([box]; woken in the background
     * when it is not running), else the active device.
     */
    private fun target(): String {
        naviDevice()?.let { return it }
        var list = devices()
        box(list)?.let { return it.id }
        if (!boxAppInstalled()) return list.firstOrNull { it.active }?.id ?: list.firstOrNull()?.id
            ?: throw IOException(t("spotify.error.no_device"))
        // Not registered (app not running): wake it invisibly by binding its media service; Android starts the
        // process in the background and the signed-in app registers with Spotify Connect.
        Log.i(TAG, "devices before wake: ${list.joinToString { it.name + "/" + it.type }}")
        val before = list.map { it.id }.toSet()
        wake()
        val quiet = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < quiet) {
            Thread.sleep(700)
            list = devices()
            box(list, before)?.let { return it.id }
        }
        // Still nothing: bring the app to the front until it shows up, then return to Navi (at most 20 s). If it
        // never does, it is most likely signed out: it stays in front with its own QR login, and nothing plays on
        // another device behind the owner's back (the device chip on Music can pick one).
        host.launchInBackground(PKG, 0)
        val until = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < until) {
            Thread.sleep(800)
            list = devices()
            val fresh = box(list, before)
            if (fresh != null) {
                host.returnToNavi()
                Thread.sleep(600) // let it settle before playback starts
                return fresh.id
            }
        }
        Log.w(TAG, "box app did not register: ${list.joinToString { it.name + "/" + it.type }}")
        throw IOException(t("spotify.error.box_app_silent"))
    }

    @Volatile private var browser: android.media.browse.MediaBrowser? = null
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val unbind = Runnable { browser?.let { try { it.disconnect() } catch (_: Exception) {} }; browser = null }

    /** The Musik page opened: Navi's player starts (ready when something plays), else the box app is woken. */
    override fun warmUp() {
        if (!status().ready) return
        if (streamingGranted()) webPlayer.start() else if (boxAppInstalled()) wake()
    }

    /**
     * Binds the box app's MediaBrowserService for a minute (starts its process without UI). One browser at a time,
     * connected or still connecting: a second one (the Musik page, then a play a few seconds later) would leave the
     * first bound for the life of the process, and with it the ≈ 143 MB app.
     */
    private fun wake() {
        main.post {
            main.removeCallbacks(unbind)
            if (browser == null) browser = try {
                android.media.browse.MediaBrowser(host.context, android.content.ComponentName(PKG, SERVICE),
                    object : android.media.browse.MediaBrowser.ConnectionCallback() {
                        override fun onConnected() { Log.i(TAG, "box app media service connected") }
                        override fun onConnectionFailed() { Log.w(TAG, "box app media service refused"); main.post(unbind) }
                    }, null).also { it.connect() }
            } catch (e: Exception) { Log.w(TAG, "wake: ${e.message}"); null }
            main.postDelayed(unbind, 60_000)
        }
    }

    private fun boxAppInstalled() = host.context.packageManager.getLaunchIntentForPackage(PKG) != null ||
        host.context.packageManager.getLeanbackLaunchIntentForPackage(PKG) != null

    /** "openBoxApp" (the phone page's button) starts the box's Spotify app; "callback" is the pasted address of the login's end. */
    override fun phoneInput(key: String, value: String): String? {
        if (key == "callback") {
            val q = parseReturn(value, redirectUri)
            val msg = q.problem ?: onCallback(q.params)
            return if (host.secret("$id.refresh").isNotEmpty() && msg == t("spotify.callback.done")) null else msg
        }
        if (key != "openBoxApp") return null
        if (!boxAppInstalled()) return t("spotify.error.box_app_missing")
        host.launchInBackground(PKG, 0)
        return null
    }

    /**
     * A track with an album or playlist as context starts there (playback continues in it); when the context does not
     * hold the track (a track the person queued), the track plays alone. Albums, playlists and artists play as a whole.
     */
    override fun play(item: MusicItem, deviceId: String?) {
        val path = "/me/player/play?device_id=${enc(deviceId ?: target())}"
        val ctx = offsetContext(item.contextUri)
        val single = item.uri.startsWith("spotify:track:") || item.uri.startsWith("spotify:episode:")
        val alone = JSONObject().put("uris", JSONArray().put(item.uri))
        when {
            single && ctx != null -> try {
                api("PUT", path, JSONObject().put("context_uri", ctx).put("offset", JSONObject().put("uri", item.uri)))
            } catch (e: SpotifyException) {
                if (e.code != 400 && e.code != 404) throw e
                api("PUT", path, alone)
            }
            single -> api("PUT", path, alone)
            else -> api("PUT", path, JSONObject().put("context_uri", item.uri))
        }
    }

    override fun control(action: MusicControl) {
        when (action) {
            MusicControl.TOGGLE -> control(if (nowPlaying()?.playing == true) MusicControl.PAUSE else MusicControl.PLAY)
            MusicControl.PLAY -> api("PUT", "/me/player/play")
            MusicControl.PAUSE -> api("PUT", "/me/player/pause")
            MusicControl.NEXT -> api("POST", "/me/player/next")
            MusicControl.PREVIOUS -> api("POST", "/me/player/previous")
        }
    }

    override fun setVolume(percent: Int) { api("PUT", "/me/player/volume?volume_percent=${percent.coerceIn(0, 100)}") }

    override fun transfer(deviceId: String) { api("PUT", "/me/player", JSONObject().put("device_ids", JSONArray().put(deviceId)).put("play", true)) }

    /** Navi's own Spotify player (Web Playback SDK); made on first use. */
    private val webPlayer by lazy { WebPlayer(host.context) { token() } }

    override fun tools(): List<Tool> = listOf(
        Tool("music_web_player", "Navi's own Spotify player (the Connect device \"Navi\", Web Playback SDK): start, stop, " +
            "status. Needs a Spotify login with the scope streaming.",
            listOf(ToolParam("action", "Action", options = listOf("start", "stop", "status")))) { a ->
            val granted = streamingGranted()
            when (a.getString("action")) {
                "start" -> if (granted) webPlayer.start() else throw ToolError("Spotify login without the scope streaming: log in again on the phone page.")
                "stop" -> webPlayer.stop()
            }
            (if (granted) "" else "scope streaming missing (log in again)\n") + webPlayer.status()
        },
        Tool("music_play", "Plays music from Spotify: searches for the term (track, album, playlist, artist) and plays the best match on the TV box.",
            listOf(ToolParam("query", "Search term"))) { a ->
            val hit = search(a.getString("query")).firstOrNull() ?: throw ToolError("Nothing found.")
            play(hit)
            "Playing: ${hit.title}${if (hit.subtitle.isNotEmpty()) " – ${hit.subtitle}" else ""}"
        },
        Tool("music_control", "Controls Spotify playback.",
            listOf(ToolParam("action", "Action", options = MusicControl.entries.map { it.id }))) { a ->
            control(MusicControl.of(a.getString("action")) ?: throw ToolError("Unknown action '${a.getString("action")}'.")); "ok"
        },
        Tool("music_devices", "Lists the Spotify Connect devices of the signed-in account (name, type, active).", emptyList()) { _ ->
            devices().joinToString("\n") { "${it.name} (${it.type})${if (it.active) " – active" else ""}" }.ifEmpty { "No devices. Spotify only reports devices where the app is open and signed in to this account." }
        },
        Tool("music_now_playing", "What is playing on Spotify right now?", emptyList()) { _ ->
            nowPlaying()?.let { "${it.title} – ${it.artist}${if (it.playing) "" else " (paused)"} on ${it.device}" } ?: "Nothing."
        },
    )

    // ---- helpers -------------------------------------------------------------------------------------------------

    /** The id of "spotify:<type>:<id>" (or a bare id), checked: letters, digits, - and _ only (Spotify's are base62). */
    private fun idOf(uri: String): String = uri.substringAfterLast(':').also { require(ID.matches(it)) { "Spotify: not an id" } }

    /** A pasted address: its parameters (code, state, error), or why it is not the login's end ([problem], for the person). */
    class Return(val params: Map<String, String>, val problem: String?)

    companion object {
        private const val TAG = "NaviSpotify"
        /** Nothing that could change a request path ("/", "?", "#", "%", "."). */
        private val ID = Regex("^[0-9A-Za-z_-]+$")
        private const val SERVICE = "com.spotify.androidtv.medialibraryservice.AndroidTvMediaLibraryService"
        /** Spotify's Android TV app. */
        const val PKG = "com.spotify.tv.android"
        private const val API = "https://api.spotify.com/v1"
        private const val TOKEN_URL = "https://accounts.spotify.com/api/token"
        private const val JSON = "application/json"
        // streaming, user-read-email, user-read-private: the Web Playback SDK's ([WebPlayer]; logins before 2026-11-25 lack them)
        private const val SCOPES = "user-read-playback-state user-modify-playback-state user-read-currently-playing " +
            "user-read-recently-played user-top-read user-library-read user-follow-read playlist-read-private playlist-read-collaborative " +
            "streaming user-read-email user-read-private"
        private val FEATURES = setOf(MusicFeature.ALBUMS, MusicFeature.ARTISTS, MusicFeature.PLAYLISTS, MusicFeature.QUEUE,
            MusicFeature.SEEK, MusicFeature.SHUFFLE)
        /** A count older than this is asked again (the person saves and follows in other apps too). */
        private const val COUNT_TTL_MS = 10 * 60_000L
        /** A 429 asking for at most this many seconds is waited out once; longer ones fail at once. */
        private const val MAX_WAIT_S = 2L
        /** A 429 without `Retry-After` (Development Mode's quota answer may lack it). */
        private const val DEFAULT_WAIT_S = 30L
        /** Settings that belong to the signed-in account (dropped when another one logs in). */
        private val ACCOUNT_SETTINGS = listOf("user", "userId", "boxDevice", "boxDeviceName")
        /** Tracks per request (the Web API's maximum for album tracks and playlist items). */
        internal const val PAGE = 50
        /** Only what a track row needs (the playlist items endpoint can filter, the others cannot). */
        private const val PLAYLIST_FIELDS = "total,items(is_local,item(type,id,uri,name,duration_ms,is_playable,artists(name,uri),album(name,images)))"
        private const val LOOPBACK = "http://127.0.0.1:"
        /** The API's port when Navi's address names none (config `api.port`'s default). */
        private const val API_PORT = 8765
        private val IPV4 = Regex("^[0-9]{1,3}(\\.[0-9]{1,3}){3}$")

        /**
         * Where Spotify sends the login's code for a Navi at [baseUrl]. Spotify takes https or a loopback IP over http, and
         * nothing else (no LAN address, no "localhost"; the URI must match exactly): an https address under a name (a
         * reverse proxy, config `api.url`) gets `<base>/callback/spotify`, which the phone reaches; any other gets
         * http://127.0.0.1:<its port>/callback/spotify — one fixed URI for every box, whose page the phone cannot load (its
         * address is pasted, [parseReturn]).
         */
        internal fun redirectFor(baseUrl: String): String {
            val b = baseUrl.trim().trimEnd('/')
            val u = try { java.net.URI(b) } catch (e: java.net.URISyntaxException) { null }
            val host = u?.host.orEmpty()
            val named = '.' in host && !IPV4.matches(host) && !host.startsWith("[")
            if (u?.scheme == "https" && named) return "$b/callback/spotify"
            return LOOPBACK + (u?.port?.takeIf { it > 0 } ?: API_PORT) + "/callback/spotify"
        }

        /**
         * The address the browser ended on after the login, as pasted (Spotify's redirect to [redirect]: ?code=…&state=…,
         * or ?error=…&state=…): its parameters, or the reason in the person's words. Forgiving: whitespace anywhere (an
         * address wrapped while copying), quotes or brackets around it, no scheme, only the query. An address of Spotify's
         * own (a login page, its error page for a wrong redirect URI or client id) says so.
         */
        internal fun parseReturn(pasted: String, redirect: String): Return {
            val s = pasted.replace(Regex("\\s+"), "").trim('"', '\'', '<', '>', '\u201C', '\u201D', '\u201E', '\u00AB', '\u00BB')
            if (s.contains("accounts.spotify.com", ignoreCase = true)) return Return(emptyMap(), t("spotify.error.spotify_page"))
            val q = LinkedHashMap<String, String>()
            for (m in Regex("(?:^|[?&#])(code|state|error)=([^&#]*)").findAll(s)) {
                val (k, v) = m.destructured
                if (k in q || v.isEmpty()) continue
                try { q[k] = java.net.URLDecoder.decode(v, "UTF-8") } catch (e: IllegalArgumentException) {}
            }
            return when {
                "error" in q -> Return(q, null)
                "code" !in q -> Return(q, if ("state" in q) t("spotify.error.no_code") else t("spotify.error.wrong_address", redirect))
                "state" !in q -> Return(q, t("spotify.error.wrong_address", redirect))
                else -> Return(q, null)
            }
        }
    }
}
