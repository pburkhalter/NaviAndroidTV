package ch.pburkhalter.navitv.plugin.seerr

import android.util.Log
import ch.pburkhalter.navitv.core.DiscoverList
import ch.pburkhalter.navitv.core.DiscoverPage
import ch.pburkhalter.navitv.core.RequestGenre
import ch.pburkhalter.navitv.core.Field
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.IssueKind
import ch.pburkhalter.navitv.core.MediaIssue
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaRequest
import ch.pburkhalter.navitv.core.MediaRequests
import ch.pburkhalter.navitv.core.PhoneStep
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.RequestDetails
import ch.pburkhalter.navitv.core.RequestTitle
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.net.AuthExpired
import ch.pburkhalter.navitv.core.net.Http
import ch.pburkhalter.navitv.core.net.Renewal
import ch.pburkhalter.navitv.core.net.objects
import ch.pburkhalter.navitv.core.net.str
import ch.pburkhalter.navitv.core.t
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Seerr (github.com/seerr-team/seerr, API v1; H2, owner 2026-11-29): finds films and series also outside the library,
 * asks for them (the server approves by itself), follows the person's requests and reports problems. Optional: nothing
 * of it shows unless [status] is ready.
 *
 * Login per media-library account (I1's profiles), each with its own Seerr session (the `connect.sid` cookie, secret
 * `seerr.sessions`: account → cookie and Seerr's user number). Zero-click through Seerr's Jellyfin Quick Connect
 * (since v3.4): Seerr starts it, the library approves the code with the account's own login
 * ([PluginHost.approveLibraryLogin]), Seerr signs in. A refused or expired session is renewed that way once. Older
 * servers: the phone page sends a Jellyfin user and password once to `/auth/jellyfin` (the password is never kept).
 */
class SeerrPlugin : MediaRequests {
    override val id = "seerr"
    override val name = "Seerr"
    override val description get() = t("seerr.description")
    override val secretNames = listOf(SESSIONS)
    override val fields get() = listOf(Field(URL, t("seerr.field.url"), hint = "https://seerr.example.com", address = true))

    private lateinit var host: PluginHost

    /** Blocking HTTP (tests replace it): method, URL, headers, body. */
    internal var transport: (String, String, Map<String, String>, ByteArray?) -> Http.Response =
        { m, u, h, b -> Http.request(m, u, h, b, timeoutMs = 8000) }
    internal var clock: () -> Long = System::currentTimeMillis

    /** The CSRF cookies of a server with CSRF protection (`_csrf`, `XSRF-TOKEN`), kept from any answer. */
    private val csrf = ConcurrentHashMap<String, String>()
    /** One renewal per account at a time ([Renewal]). */
    private val renewals = ConcurrentHashMap<String, Renewal>()
    /** Titles' videos per language ("movie:603:de"), from their details: a trailer asks only what it lacks. */
    private val videos = ConcurrentHashMap<String, SeerrParse.Videos>()
    /** Accounts whose Quick Connect login Seerr refused (an account it does not know): not ready until the next start. */
    private val refused = ConcurrentHashMap.newKeySet<String>()
    /** Titles already read (a request names only its TMDB number), by [RequestTitle.key]; a few hundred at most. */
    private val titles = ConcurrentHashMap<String, RequestTitle>()
    @Volatile private var publicSettings: Pair<Long, JSONObject>? = null
    /** Per account: when [seesAllRequests] was asked and its answer. */
    private val seesAll = ConcurrentHashMap<String, Pair<Long, Boolean>>()

    override fun init(host: PluginHost) { this.host = host }

    private val settings get() = host.settings(id)
    private val base get() = settings.optString(URL).trimEnd('/')
    private val account get() = host.libraryAccount

    override fun status(): PluginStatus {
        val acc = account
        return when {
            base.isEmpty() -> PluginStatus(false, t("seerr.status.no_url"), t("plugin.short.not_set_up"))
            acc.isEmpty() -> PluginStatus(false, t("seerr.status.no_library"), t("plugin.short.signed_out"))
            acc in refused -> PluginStatus(false, t("seerr.status.refused"), t("plugin.short.signed_out"))
            session(acc) != null || settings.optBoolean(QUICK_CONNECT, false) -> PluginStatus(true, t("seerr.status.ready"))
            else -> PluginStatus(false, t("seerr.status.signed_out"), t("plugin.short.signed_out"))
        }
    }

    /** The wizard and Einstellungen: the zero-click login, else the phone page's. Only once the address is set. */
    override fun setup(): SetupFlow? = if (base.isEmpty()) null else SetupFlow { ui ->
        ui.show(t("seerr.setup.signing_in"))
        val problem = try { signIn(account); null } catch (e: Exception) { Log.w(TAG, "login: ${e.message}"); e }
        if (problem == null) { ui.show(t("seerr.setup.done")); return@SetupFlow }
        ui.show(t("seerr.setup.phone"), hint = t("seerr.setup.phone_hint"))
        ui.link(host.phoneSetupUrl(id), t("seerr.setup.phone_caption"))
        while (!ui.cancelled && session(account) == null) Thread.sleep(1000)
        if (session(account) != null) ui.show(t("seerr.setup.done"))
    }

    override val hasSetup: Boolean get() = base.isNotEmpty()

    override fun phoneSteps(): List<PhoneStep> {
        val out = ArrayList<PhoneStep>()
        out += PhoneStep.Input(URL, t("seerr.field.url"), hint = "https://seerr.example.com")
        if (base.isEmpty()) return out
        val acc = account
        when {
            acc.isEmpty() -> out += PhoneStep.Text(t("seerr.status.no_library"))
            session(acc) != null -> out += PhoneStep.Done(t("seerr.phone.signed_in"))
            else -> {
                out += PhoneStep.Text(t("seerr.phone.text"))
                out += PhoneStep.Action(SIGN_IN, t("seerr.phone.quick_connect"))
                out += PhoneStep.Input(LOGIN_USER, t("seerr.phone.user"), hint = settings.optString(LOGIN_USER))
                out += PhoneStep.Input(LOGIN_PASSWORD, t("seerr.phone.password"), secret = true, button = t("seerr.phone.sign_in"))
            }
        }
        return out
    }

    override fun phoneInput(key: String, value: String): String? = when (key) {
        // A new address: the launcher dropped the sessions already; try the zero-click login at once.
        URL, SIGN_IN -> try { csrf.clear(); publicSettings = null; signIn(account); null }
            catch (e: Exception) { Log.w(TAG, "login: ${e.message}"); if (key == URL) null else t("seerr.phone.quick_connect_failed") }
        LOGIN_USER -> { host.editSettings(id) { it.put(LOGIN_USER, value.trim()) }; null }
        LOGIN_PASSWORD -> passwordLogin(settings.optString(LOGIN_USER), value)
        else -> null
    }

    // ---- MediaRequests ------------------------------------------------------------------------------------------

    override fun search(query: String): List<RequestTitle> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        // Seerr wants %20, not "+", for a space.
        val enc = URLEncoder.encode(q, "UTF-8").replace("+", "%20")
        return SeerrParse.titles(get("/search?query=$enc&page=1&language=${lang()}"), images(), clock()).onEach(::remember)
    }

    override fun discover(list: DiscoverList, page: Int, genreId: Int?): DiscoverPage {
        val path = when (list) {
            DiscoverList.TRENDING -> "/discover/trending"
            DiscoverList.POPULAR_MOVIES -> "/discover/movies"
            DiscoverList.POPULAR_SERIES -> "/discover/tv"
            DiscoverList.UPCOMING_MOVIES -> "/discover/movies/upcoming"
            DiscoverList.UPCOMING_SERIES -> "/discover/tv/upcoming"
            DiscoverList.POPULAR_MOVIES -> "/discover/movies"
            DiscoverList.POPULAR_SERIES -> "/discover/tv"
        }
        val options = if (list == DiscoverList.POPULAR_MOVIES || list == DiscoverList.POPULAR_SERIES) {
            "&sortBy=popularity.desc" + (genreId?.let { "&genre=$it" } ?: "")
        } else ""
        val result = get("$path?page=$page&language=${lang()}$options")
        val titles = SeerrParse.titles(result, images(), clock(), list.kind).onEach(::remember)
        return DiscoverPage(titles, page < result.optInt("totalPages", page))
    }

    override fun genres(kind: MediaKind): List<RequestGenre> {
        val path = "/discover/genreslider/${SeerrParse.typeOf(kind)}?language=${lang()}"
        val response = call("GET", path, null)
        if (response.code == 403) throw Http.Unauthorized("Seerr $path")
        val entries = JSONArray(Http.requireOk(response, "Seerr ${path.substringBefore('?')}").text())
        val images = images()
        return entries.objects().mapNotNull { genre ->
            val id = genre.optInt("id").takeIf { it > 0 } ?: return@mapNotNull null
            val name = genre.str("name") ?: return@mapNotNull null
            val backdrop = genre.optJSONArray("backdrops")?.optString(0)?.takeIf { it.startsWith("/") }
            RequestGenre(id, name, backdrop?.let(images::backdrop), kind)
        }
    }

    override fun details(kind: MediaKind, tmdbId: Int): RequestDetails? {
        if (tmdbId <= 0) return null
        val o = try { get("/${SeerrParse.typeOf(kind)}/$tmdbId?language=${lang()}") }
            catch (e: Http.StatusError) { if (e.code == 404) return null else throw e }
        val pub = public()
        val can4k = if (kind == MediaKind.SERIES) pub.optBoolean("series4kEnabled") else pub.optBoolean("movie4kEnabled")
        videos[videosKey(kind, tmdbId, lang())] = SeerrParse.videos(o)
        return SeerrParse.details(o, kind, images(), can4k, pub.optBoolean("partialRequestsEnabled", true), clock())
            ?.also { remember(it.title) }
    }

    override fun trailer(kind: MediaKind, tmdbId: Int): String? {
        if (tmdbId <= 0) return null
        val display = lang()
        val first = videosIn(kind, tmdbId, display) ?: return null
        return SeerrParse.trailer(display, first) { l -> videosIn(kind, tmdbId, l)?.list.orEmpty() }?.url
    }

    /** The title's videos asked in [language] (Seerr's details; kept, the details' own answer too); null: unknown. */
    private fun videosIn(kind: MediaKind, tmdbId: Int, language: String): SeerrParse.Videos? {
        val key = videosKey(kind, tmdbId, language)
        videos[key]?.let { return it }
        val o = try { get("/${SeerrParse.typeOf(kind)}/$tmdbId?language=${URLEncoder.encode(language, "UTF-8")}") }
            catch (e: Http.StatusError) { if (e.code == 404) return null else throw e }
        return SeerrParse.videos(o).also { videos[key] = it }
    }

    private fun videosKey(kind: MediaKind, tmdbId: Int, language: String): String {
        if (videos.size > MAX_VIDEOS) videos.clear()
        return RequestTitle.keyOf(kind, tmdbId) + ":" + language
    }

    override fun request(kind: MediaKind, tmdbId: Int, seasons: List<Int>?, is4k: Boolean): String? {
        val body = JSONObject().put("mediaType", SeerrParse.typeOf(kind)).put("mediaId", tmdbId).put("is4k", is4k)
        if (kind == MediaKind.SERIES) body.put("seasons", seasons?.let { JSONArray(it.distinct().sorted()) } ?: "all")
        val r = call("POST", "/request", body)
        return when {
            r.code == 201 || r.code == 200 -> null
            // NoSeasonsAvailableError comes as 202: nothing left to ask for.
            r.code == 202 -> t("seerr.error.nothing_left")
            r.code == 409 -> t("seerr.error.exists")
            r.code == 403 -> t("seerr.error.denied")
            else -> throw Http.StatusError(r.code, "Seerr request")
        }
    }

    override fun myRequests(): List<MediaRequest> {
        val me = userId()
        val o = get("/request?take=$PAGE&skip=0&sort=added&filter=all" + (if (me > 0) "&requestedBy=$me" else ""))
        val now = clock()
        return (o.optJSONArray("results") ?: JSONArray()).objects().mapNotNull { SeerrParse.request(it, now, ::titleOf) }
    }

    /**
     * Whether the account may see everyone's requests ([SeerrParse.seesAll] of `/auth/me`'s permissions), asked at most
     * every [PUBLIC_MS] per account.
     */
    override fun seesAllRequests(): Boolean {
        val acc = account
        if (base.isEmpty() || acc.isEmpty()) return false
        seesAll[acc]?.let { (at, v) -> if (clock() - at < PUBLIC_MS) return v }
        val cookie = session(acc) ?: renew(acc, null)
        val me = me(cookie) ?: me(renew(acc, cookie)) ?: return false
        return SeerrParse.seesAll(me.optLong("permissions", 0L)).also { seesAll[acc] = clock() to it }
    }

    /**
     * Requests in the library now (the bell): one page of the latest changed (`sort=modified`: Seerr marks a request
     * completed when its media becomes available), the person's own unless [everyone] (Seerr itself shows only the own
     * to an account without the right). Titles are looked up only for the ids [named] asks for.
     */
    override fun availableRequests(everyone: Boolean, named: (Int) -> Boolean): List<MediaRequest> {
        val me = userId()
        val o = get("/request?take=$AVAILABLE_PAGE&skip=0&sort=modified&filter=all" + (if (!everyone && me > 0) "&requestedBy=$me" else ""))
        val now = clock()
        return (o.optJSONArray("results") ?: JSONArray()).objects().filter(SeerrParse::requestAvailable).mapNotNull { r ->
            val look: (MediaKind, Int) -> RequestTitle? = if (named(r.optInt("id", 0))) ::titleOf else { k, n -> titles[RequestTitle.keyOf(k, n)] }
            SeerrParse.request(r, now, look, me, available = true)
        }
    }

    /**
     * The person's own problems. `/issue` takes no `createdBy` (its OpenAPI validator answers 400 to any query parameter
     * the spec does not name, and the spec's `requestedBy` is not read by the route): the list is filtered here by
     * `createdBy.id` (an account without the right to see all issues gets only its own anyway).
     */
    override fun myIssues(): List<MediaIssue> {
        val me = userId()
        val o = get("/issue?take=$ISSUES&skip=0&sort=added&filter=all")
        return (o.optJSONArray("results") ?: JSONArray()).objects()
            .filter { me <= 0 || (it.optJSONObject("createdBy")?.optInt("id", 0) ?: 0).let { by -> by == 0 || by == me } }
            .mapNotNull { SeerrParse.issue(it, ::titleOf) }
    }

    override fun reportIssue(kind: MediaKind, tmdbId: Int, issue: IssueKind, season: Int, episode: Int, message: String): String? {
        val media = details(kind, tmdbId)?.mediaId ?: 0
        if (media <= 0) return t("seerr.error.unknown_title")
        val body = JSONObject().put("mediaId", media).put("issueType", SeerrParse.issueCode(issue))
            .put("message", message.trim().take(2000).ifEmpty { t("seerr.issue.no_note") })
        if (season > 0) body.put("problemSeason", season)
        if (season > 0 && episode > 0) body.put("problemEpisode", episode)
        val r = call("POST", "/issue", body)
        return when {
            r.ok -> null
            r.code == 403 -> t("seerr.error.denied")
            else -> throw Http.StatusError(r.code, "Seerr issue")
        }
    }

    // ---- requests ------------------------------------------------------------------------------------------------

    private fun get(path: String): JSONObject {
        val r = call("GET", path, null)
        if (r.code == 403) throw Http.Unauthorized("Seerr $path")
        return Http.requireOk(r, "Seerr ${path.substringBefore('?')}").json()
    }

    /**
     * [path] under `/api/v1` with the account's session, signing in first when it has none; a 401/403 renews the
     * session once (Quick Connect) and asks again. The answer as it is (the caller reads its code).
     */
    private fun call(method: String, path: String, body: JSONObject?): Http.Response {
        val acc = account
        if (base.isEmpty() || acc.isEmpty()) throw AuthExpired("Seerr: not set up")
        val first = session(acc) ?: renew(acc, null)
        val r = send(method, path, body, first)
        if (r.code != 401 && r.code != 403) return r
        // A 403 is also a missing permission: only a session Seerr no longer knows is renewed.
        if (r.code == 403 && me(first) != null) return r
        return send(method, path, body, renew(acc, first))
    }

    private fun send(method: String, path: String, body: JSONObject?, cookie: String?): Http.Response {
        val h = HashMap<String, String>()
        val cookies = ArrayList<String>()
        if (cookie != null) cookies += "$COOKIE=$cookie"
        csrf[CSRF_SECRET]?.let { cookies += "$CSRF_SECRET=$it" }
        if (cookies.isNotEmpty()) h["Cookie"] = cookies.joinToString("; ")
        if (method != "GET") csrf[CSRF_TOKEN]?.let { h["X-XSRF-TOKEN"] = it }
        val r = transport(method, "$base/api/v1$path", h, body?.toString()?.toByteArray())
        keepCsrf(r.header("set-cookie"))
        return r
    }

    private fun keepCsrf(setCookie: String?) {
        if (setCookie == null) return
        for (name in listOf(CSRF_SECRET, CSRF_TOKEN)) Regex("(?:^|[,;]\\s*)" + Regex.escape(name) + "=([^;,\\s]+)").find(setCookie)
            ?.let { csrf[name] = it.groupValues[1] }
    }

    /** The Seerr user behind [cookie] (`/auth/me`), null when the session is gone. */
    private fun me(cookie: String?): JSONObject? {
        if (cookie == null) return null
        val r = try { send("GET", "/auth/me", null, cookie) } catch (e: IOException) { return null }
        return if (r.ok) try { r.json() } catch (e: Exception) { null } else null
    }

    private fun public(): JSONObject {
        publicSettings?.let { (at, o) -> if (clock() - at < PUBLIC_MS) return o }
        val r = send("GET", "/settings/public", null, null)
        val o = if (r.ok) r.json() else JSONObject()
        publicSettings = clock() to o
        return o
    }

    private fun images() = SeerrParse.Images(base, public().optBoolean("cacheImages", false))

    private fun lang() = I18n.language.ifEmpty { "en" }.substringBefore('-')

    // ---- login ---------------------------------------------------------------------------------------------------

    /** The account's renewed session: Quick Connect, shared by every caller while it runs. [stale] is dropped first. */
    private fun renew(acc: String, stale: String?): String = renewals.getOrPut(acc) { Renewal() }.run {
        val now = session(acc)
        if (now != null && now != stale) now else signIn(acc)
    }

    /**
     * Zero-click login for [acc]: Seerr starts Jellyfin's Quick Connect, the library approves the code with [acc]'s own
     * login, Seerr signs in. Throws [AuthExpired] when Seerr cannot (an older version: 404) or refused the account.
     */
    internal fun signIn(acc: String): String {
        if (base.isEmpty() || acc.isEmpty()) throw AuthExpired("Seerr: not set up")
        if (acc != account) throw AuthExpired("Seerr: another profile is active")
        public() // a CSRF-protected server hands out its token with any answer
        val init = send("POST", "/auth/jellyfin/quickconnect/initiate", JSONObject(), null)
        if (init.code == 404) throw AuthExpired("Seerr: no Quick Connect login (Seerr before 3.4)")
        val start = Http.requireOk(init, "Seerr Quick Connect").json()
        val code = start.str("code") ?: throw IOException("Seerr Quick Connect: no code")
        val secret = start.str("secret") ?: throw IOException("Seerr Quick Connect: no secret")
        if (!host.approveLibraryLogin(code)) throw AuthExpired("Seerr Quick Connect: the library did not approve the code")
        val r = send("POST", "/auth/jellyfin/quickconnect/authenticate", JSONObject().put("secret", secret), null)
        if (r.code == 403 || r.code == 401) {
            refused += acc
            throw AuthExpired("Seerr Quick Connect: refused (HTTP ${r.code})")
        }
        Http.requireOk(r, "Seerr Quick Connect")
        val cookie = SeerrParse.sessionCookie(r.header("set-cookie")) ?: throw IOException("Seerr Quick Connect: no session")
        keep(acc, cookie, try { r.json().optInt("id", 0) } catch (e: Exception) { 0 })
        host.editSettings(id) { it.put(QUICK_CONNECT, true) }
        refused -= acc
        Log.i(TAG, "signed in (Quick Connect)")
        return cookie
    }

    /** The phone page's login: [user] and [password] go once to Seerr; only the session is kept. */
    private fun passwordLogin(user: String, password: String): String? {
        if (user.isBlank()) return t("seerr.phone.user_first")
        if (base.isEmpty()) return t("seerr.status.no_url")
        val r = try {
            public()
            send("POST", "/auth/jellyfin", JSONObject().put("username", user).put("password", password), null)
        } catch (e: IOException) { return t("seerr.phone.unreachable") }
        if (r.code == 401 || r.code == 403) return t("seerr.phone.refused")
        if (!r.ok) return t("seerr.phone.failed", r.code.toString())
        val cookie = SeerrParse.sessionCookie(r.header("set-cookie")) ?: return t("seerr.phone.failed", "cookie")
        val u = try { r.json() } catch (e: Exception) { JSONObject() }
        // The session belongs to the Jellyfin user who signed in: that account's, else the active one's.
        val owner = u.str("jellyfinUserId")?.replace("-", "")?.lowercase() ?: account
        if (owner.isEmpty()) return t("seerr.status.no_library")
        keep(owner, cookie, u.optInt("id", 0))
        refused -= owner
        return null
    }

    // ---- sessions (secret `seerr.sessions`: {account: {c: cookie, u: Seerr user id}}) --------------------------

    private fun sessions(): JSONObject = try { JSONObject(host.secret("$id.$SESSIONS").ifEmpty { "{}" }) } catch (e: Exception) { JSONObject() }

    private fun session(acc: String): String? = sessions().optJSONObject(norm(acc)).str("c")

    /** The account's Seerr user number (kept with its session; signs in first when there is none). */
    private fun userId(): Int {
        val raw = account
        if (base.isEmpty() || raw.isEmpty()) throw AuthExpired("Seerr: not set up")
        val cookie = session(raw) ?: renew(raw, null)
        val acc = norm(raw)
        sessions().optJSONObject(acc)?.optInt("u", 0)?.takeIf { it > 0 }?.let { return it }
        val u = me(cookie)?.optInt("id", 0) ?: 0
        if (u > 0) synchronized(this) {
            val all = sessions()
            all.optJSONObject(acc)?.let { it.put("u", u); host.setSecret("$id.$SESSIONS", all.toString()) }
        }
        return u
    }

    @Synchronized private fun keep(acc: String, cookie: String, user: Int) {
        val all = sessions()
        all.put(norm(acc), JSONObject().put("c", cookie).put("u", user))
        host.setSecret("$id.$SESSIONS", all.toString())
    }

    /** Jellyfin writes a user's id with and without dashes. */
    private fun norm(acc: String) = acc.replace("-", "").lowercase()

    // ---- titles ---------------------------------------------------------------------------------------------------

    private fun remember(t: RequestTitle) {
        if (titles.size > MAX_TITLES) titles.clear()
        titles[t.key] = t
    }

    /** A request's title: read before, else its details (one call; a failure leaves the number). */
    private fun titleOf(kind: MediaKind, tmdb: Int): RequestTitle? = titles[RequestTitle.keyOf(kind, tmdb)] ?: try {
        val o = get("/${SeerrParse.typeOf(kind)}/$tmdb?language=${lang()}")
        SeerrParse.title(o, images(), clock(), kind)?.also(::remember)
    } catch (e: IOException) { Log.d(TAG, "title $tmdb: ${e.message}"); null }

    companion object {
        private const val TAG = "NaviSeerr"
        const val URL = "url"
        const val SESSIONS = "sessions"
        /** Config: a Quick Connect login worked once, so every profile signs in by itself. */
        const val QUICK_CONNECT = "quickConnect"
        const val LOGIN_USER = "loginUser"
        const val LOGIN_PASSWORD = "loginPassword"
        const val SIGN_IN = "signIn"
        private const val COOKIE = "connect.sid"
        private const val CSRF_SECRET = "_csrf"
        private const val CSRF_TOKEN = "XSRF-TOKEN"
        private const val PAGE = 20
        /** Issues asked at once: everybody's for an admin, so more than the person's own [PAGE]. */
        private const val ISSUES = 50
        /** Requests asked at once for the bell: everybody's latest changes, so more than the person's own [PAGE]. */
        private const val AVAILABLE_PAGE = 50
        private const val PUBLIC_MS = 10 * 60_000L
        private const val MAX_TITLES = 500
        private const val MAX_VIDEOS = 200
    }
}
