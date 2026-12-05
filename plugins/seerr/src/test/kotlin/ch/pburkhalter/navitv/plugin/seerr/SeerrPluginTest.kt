package ch.pburkhalter.navitv.plugin.seerr

import android.content.Context
import ch.pburkhalter.navitv.core.Availability
import ch.pburkhalter.navitv.core.DiscoverList
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.IssueKind
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.RequestState
import ch.pburkhalter.navitv.core.net.AuthExpired
import ch.pburkhalter.navitv.core.net.Http
import ch.pburkhalter.navitv.core.t
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections

private const val BASE = "http://seerr.test:5055"

/**
 * Seerr's query parameters per call (seerr-api.yml v3.5.2): name → its allowed values (null: any). POSTs and the calls
 * without parameters take none.
 */
private val SPEC: Map<String, Map<String, List<String>?>> = mapOf(
    "GET /settings/public" to emptyMap(),
    "GET /auth/me" to emptyMap(),
    "GET /search" to mapOf("query" to null, "page" to null, "language" to null),
    "GET /discover/movies" to mapOf("page" to null, "language" to null, "sortBy" to listOf("popularity.desc")),
    "GET /discover/tv" to mapOf("page" to null, "language" to null, "sortBy" to listOf("popularity.desc")),
    "GET /discover/trending" to mapOf("page" to null, "language" to null, "mediaType" to listOf("all", "movie", "tv"), "timeWindow" to listOf("day", "week")),
    "GET /discover/movies" to mapOf("page" to null, "language" to null, "sortBy" to listOf("popularity.desc"), "genre" to null),
    "GET /discover/tv" to mapOf("page" to null, "language" to null, "sortBy" to listOf("popularity.desc"), "genre" to null),
    "GET /discover/genreslider/movie" to mapOf("language" to null),
    "GET /discover/genreslider/tv" to mapOf("language" to null),
    "GET /discover/movies/upcoming" to mapOf("page" to null, "language" to null),
    "GET /discover/tv/upcoming" to mapOf("page" to null, "language" to null),
    "GET /movie/{id}" to mapOf("language" to null),
    "GET /tv/{id}" to mapOf("language" to null),
    "GET /request" to mapOf("take" to null, "skip" to null, "sortDirection" to listOf("asc", "desc"), "requestedBy" to null,
        "mediaType" to listOf("movie", "tv", "all"), "sort" to listOf("added", "modified"),
        "filter" to listOf("all", "approved", "available", "pending", "processing", "unavailable", "failed", "deleted", "completed")),
    "GET /issue" to mapOf("take" to null, "skip" to null, "requestedBy" to null, "sort" to listOf("added", "modified"),
        "filter" to listOf("all", "open", "resolved")),
    "POST /request" to emptyMap(),
    "POST /issue" to emptyMap(),
    "POST /auth/jellyfin" to emptyMap(),
    "POST /auth/jellyfin/quickconnect/initiate" to emptyMap(),
    "POST /auth/jellyfin/quickconnect/authenticate" to emptyMap(),
)
private const val ACCOUNT = "11111111111111111111111111111111"
private const val OTHER = "22222222222222222222222222222222"

class FakeHost : PluginHost {
    val config = JSONObject().put("url", BASE)
    val secrets = HashMap<String, String>()
    var account = ACCOUNT
    val approved = ArrayList<String>()
    var approve = true
    override val context: Context get() = throw UnsupportedOperationException("no Android context in JVM tests")
    override fun settings(pluginId: String) = config
    override fun save() {}
    override fun secret(name: String) = secrets[name].orEmpty()
    override fun setSecret(name: String, value: String?) { if (value == null) secrets.remove(name) else secrets[name] = value }
    override val shellReady = false
    override fun shell(command: String, authWaitMs: Int) = ""
    override val baseUrl = "https://navi.test"
    override fun phoneSetupUrl(pluginId: String) = ""
    override fun launchInBackground(pkg: String, returnAfterMs: Long) {}
    override fun returnToNavi() {}
    override val libraryAccount get() = account
    override fun approveLibraryLogin(code: String): Boolean { approved += "$account:$code"; return approve }
}

class Req(val method: String, val url: String, val headers: Map<String, String>, val body: String?) {
    val path: String get() = url.removePrefix("$BASE/api/v1").substringBefore('?')
    val query: String get() = url.substringAfter('?', "")
    val json: JSONObject get() = JSONObject(body ?: "{}")
}

/** Seerr as its v3.5.2 source answers: Quick Connect, sessions by cookie, a 403 without one. */
class FakeSeerr {
    val requests: MutableList<Req> = Collections.synchronizedList(ArrayList())
    /** Valid session cookies → Seerr user id. */
    val sessions = HashMap<String, Int>()
    var quickConnect = true
    var nextSession = 1
    val routes = HashMap<String, Pair<Int, String>>()

    fun on(method: String, path: String, body: Any, code: Int = 200) = apply { routes["$method $path"] = code to body.toString() }

    fun handle(method: String, url: String, headers: Map<String, String>, body: ByteArray?): Http.Response {
        val r = Req(method, url, headers, body?.let { String(it) })
        requests += r
        val cookie = headers["Cookie"]?.let { Regex("connect\\.sid=([^;]+)").find(it)?.groupValues?.get(1) }
        when (r.path) {
            "/settings/public" -> return Http.Response(200, JSONObject().put("movie4kEnabled", false).put("series4kEnabled", true)
                .put("partialRequestsEnabled", true).put("cacheImages", true).toString().toByteArray())
            "/auth/jellyfin/quickconnect/initiate" -> return if (!quickConnect) Http.Response(404, ByteArray(0))
                else Http.Response(200, """{"code":"123456","secret":"${"s".repeat(32)}"}""".toByteArray())
            "/auth/jellyfin/quickconnect/authenticate" -> {
                val sid = "s%3Asession${nextSession++}.sig"
                sessions[sid] = 7
                return Http.Response(200, """{"id":7,"jellyfinUserId":"$ACCOUNT"}""".toByteArray(),
                    mapOf("set-cookie" to "connect.sid=$sid; Path=/; Expires=Wed, 29 Dec 2026 10:00:00 GMT; HttpOnly; SameSite=Lax"))
            }
            "/auth/jellyfin" -> {
                if (r.json.optString("password") != "geheim") return Http.Response(401, ByteArray(0))
                val sid = "s%3Apw${nextSession++}.sig"
                sessions[sid] = 9
                return Http.Response(200, """{"id":9,"jellyfinUserId":"$OTHER"}""".toByteArray(), mapOf("set-cookie" to "connect.sid=$sid; Path=/"))
            }
        }
        val user = sessions[cookie] ?: return Http.Response(403, """{"status":403,"error":"You do not have permission to access this endpoint"}""".toByteArray())
        if (r.path == "/auth/me") return Http.Response(200, """{"id":$user}""".toByteArray())
        val (code, text) = routes["$method ${r.path}?${r.query}"] ?: routes["$method ${r.path}"] ?: (404 to "{}")
        return Http.Response(code, text.toByteArray())
    }
}

class SeerrPluginTest {
    private lateinit var host: FakeHost
    private lateinit var seerr: FakeSeerr
    private lateinit var p: SeerrPlugin

    @Before fun setUp() {
        english()
        host = FakeHost()
        seerr = FakeSeerr()
        p = SeerrPlugin().apply {
            init(host)
            transport = seerr::handle
            clock = { 1_790_000_000_000L }
        }
    }

    private fun movie(id: Int, title: String, status: Int? = null) = JSONObject().put("id", id).put("mediaType", "movie").put("title", title)
        .put("releaseDate", "2024-03-01").put("posterPath", "/p$id.jpg").apply { if (status != null) put("mediaInfo", JSONObject().put("id", id * 10).put("status", status)) }

    @Test fun theFirstCallSignsInByQuickConnectAndKeepsTheSessionPerAccount() {
        seerr.on("GET", "/search", JSONObject().put("results", JSONArray().put(movie(603, "Matrix", 5)).put(JSONObject().put("id", 1).put("mediaType", "person").put("name", "X"))))
        assertFalse(p.status().ready)
        val hits = p.search("die matrix")
        assertEquals(listOf("Matrix"), hits.map { it.title })
        assertEquals(Availability.AVAILABLE, hits[0].status)
        // Seerr's own image cache, at a poster's size.
        assertEquals("$BASE/imageproxy/tmdb/t/p/w342/p603.jpg", hits[0].poster)
        assertEquals(listOf("$ACCOUNT:123456"), host.approved)
        assertTrue(seerr.requests.first { it.path == "/search" }.query.startsWith("query=die%20matrix&"))
        assertTrue(host.secrets["seerr.sessions"]!!.contains(ACCOUNT))
        assertTrue(p.status().ready)
        // Another profile signs in by itself, with its own session.
        host.account = OTHER
        assertTrue(p.status().ready)
        p.search("x")
        assertEquals(2, host.approved.size)
        val all = JSONObject(host.secrets["seerr.sessions"]!!)
        assertTrue(all.getJSONObject(ACCOUNT).getString("c") != all.getJSONObject(OTHER).getString("c"))
    }

    @Test fun anExpiredSessionIsRenewedOnce() {
        seerr.on("GET", "/discover/trending", JSONObject().put("results", JSONArray().put(movie(1, "A"))))
        p.discover(DiscoverList.TRENDING)
        seerr.sessions.clear()
        assertEquals(1, p.discover(DiscoverList.TRENDING).titles.size)
        assertEquals(2, host.approved.size)
    }

    @Test fun aRefusedQuickConnectIsNotReady() {
        host.approve = false
        try { p.search("x"); throw AssertionError("signed in") } catch (e: AuthExpired) {}
        assertFalse(p.status().ready)
        // An old Seerr (no Quick Connect): the phone page's login with user and password.
        host.approve = true
        seerr.quickConnect = false
        try { p.search("x"); throw AssertionError("signed in") } catch (e: AuthExpired) {}
        assertEquals(t("seerr.phone.user_first"), p.phoneInput(SeerrPlugin.LOGIN_PASSWORD, "geheim"))
        p.phoneInput(SeerrPlugin.LOGIN_USER, "ben")
        assertEquals(t("seerr.phone.refused"), p.phoneInput(SeerrPlugin.LOGIN_PASSWORD, "falsch"))
        assertNull(p.phoneInput(SeerrPlugin.LOGIN_PASSWORD, "geheim"))
        // The session is the Jellyfin user's who signed in; the password is nowhere.
        assertTrue(JSONObject(host.secrets["seerr.sessions"]!!).has(OTHER))
        assertFalse(host.secrets.values.any { it.contains("geheim") } || host.config.toString().contains("geheim"))
        host.account = OTHER
        assertTrue(p.status().ready)
    }

    @Test fun aSeriesIsRequestedWithItsSeasons() {
        seerr.on("POST", "/request", "{}", 201)
        assertNull(p.request(MediaKind.SERIES, 1399, listOf(3, 2, 3), true))
        val body = seerr.requests.last { it.path == "/request" }.json
        assertEquals("tv", body.getString("mediaType"))
        assertEquals(1399, body.getInt("mediaId"))
        assertEquals("[2,3]", body.getJSONArray("seasons").toString())
        assertTrue(body.getBoolean("is4k"))
        assertNull(p.request(MediaKind.SERIES, 1399, null, false))
        assertEquals("all", seerr.requests.last { it.path == "/request" }.json.getString("seasons"))
        assertNull(p.request(MediaKind.MOVIE, 603, null, false))
        assertFalse(seerr.requests.last { it.path == "/request" }.json.has("seasons"))
        seerr.on("POST", "/request", """{"message":"exists"}""", 409)
        assertEquals(t("seerr.error.exists"), p.request(MediaKind.MOVIE, 603, null, false))
        seerr.on("POST", "/request", """{"message":"No seasons available to request"}""", 202)
        assertEquals(t("seerr.error.nothing_left"), p.request(MediaKind.SERIES, 1399, null, false))
    }

    @Test fun detailsNameTheSeasonsAndWhat4kAllows() {
        seerr.on("GET", "/tv/1399", JSONObject().put("id", 1399).put("name", "Drachen").put("firstAirDate", "2011-04-17")
            .put("seasons", JSONArray().put(season(0, 3)).put(season(1, 10)).put(season(2, 10)).put(season(3, 8)))
            .put("mediaInfo", JSONObject().put("id", 44).put("status", 4)
                .put("seasons", JSONArray().put(JSONObject().put("seasonNumber", 1).put("status", 5)).put(JSONObject().put("seasonNumber", 2).put("status", 3)))))
        val d = p.details(MediaKind.SERIES, 1399)!!
        assertEquals(Availability.PARTIAL, d.title.status)
        assertEquals(listOf(1, 2, 3), d.seasons.map { it.number })
        assertEquals(listOf(Availability.AVAILABLE, Availability.PROCESSING, Availability.UNKNOWN), d.seasons.map { it.status })
        assertTrue(d.can4k)
        assertEquals(44, d.mediaId)
        assertEquals(2011, d.title.year)
        // Not at Seerr.
        assertNull(p.details(MediaKind.MOVIE, 5))
    }

    /** Seerr's `relatedVideos` as its `mapVideos` writes them (site, key, name, size, type, url). */
    private fun video(key: String, type: String, site: String = "YouTube") = JSONObject().put("site", site).put("key", key)
        .put("name", "$type $key").put("size", 1080).put("type", type).put("url", "https://www.youtube.com/watch?v=$key")

    private fun withVideos(o: JSONObject, original: String, vararg v: JSONObject) =
        JSONObject(o.toString()).put("originalLanguage", original).put("relatedVideos", JSONArray().apply { v.forEach { put(it) } })

    @Test fun aTrailerInTheDisplayLanguageNeedsNoFurtherCall() {
        language("de")
        try {
            // A German trailer and teaser of an English film: the trailer, and the teaser proves the answer is German.
            seerr.on("GET", "/movie/603", withVideos(movie(603, "Matrix"), "en", video("deTeaser01", "Teaser"),
                video("clip", "Clip"), video("deTrailer1", "Trailer"), video("vimeo", "Trailer", site = "Vimeo")))
            seerr.on("GET", "/movie/603?language=en", withVideos(movie(603, "Matrix"), "en", video("enTrailer1", "Trailer")))
            p.details(MediaKind.MOVIE, 603)
            val before = seerr.requests.size
            assertEquals("https://www.youtube.com/watch?v=deTrailer1", p.trailer(MediaKind.MOVIE, 603))
            // The details' own answer is kept; English is asked once to tell German trailers from Seerr's English ones.
            assertEquals(listOf("language=en"), seerr.requests.drop(before).map { it.query })
        } finally { language("en") }
    }

    @Test fun seerrsEnglishTrailersComeAfterTheOriginalLanguage() {
        language("de")
        try {
            // A French film without a German trailer: Seerr adds the English one; French has its own.
            seerr.on("GET", "/movie/77?language=de", withVideos(movie(77, "Amélie"), "fr", video("enTrailer1", "Trailer")))
            seerr.on("GET", "/movie/77?language=en", withVideos(movie(77, "Amélie"), "fr", video("enTrailer1", "Trailer")))
            seerr.on("GET", "/movie/77?language=fr", withVideos(movie(77, "Amélie"), "fr", video("frTrailer1", "Trailer")))
            assertEquals("https://www.youtube.com/watch?v=frTrailer1", p.trailer(MediaKind.MOVIE, 77))
            // No French video either: English.
            seerr.on("GET", "/movie/78?language=de", withVideos(movie(78, "Delicatessen"), "fr", video("enTrailer2", "Trailer")))
            seerr.on("GET", "/movie/78?language=en", withVideos(movie(78, "Delicatessen"), "fr", video("enTrailer2", "Trailer")))
            seerr.on("GET", "/movie/78?language=fr", withVideos(movie(78, "Delicatessen"), "fr", video("enTrailer2", "Trailer")))
            assertEquals("https://www.youtube.com/watch?v=enTrailer2", p.trailer(MediaKind.MOVIE, 78))
            // Nothing at all: no trailer, no button.
            seerr.on("GET", "/tv/5?language=de", withVideos(JSONObject().put("id", 5).put("name", "Stille"), "de"))
            seerr.on("GET", "/tv/5?language=en", withVideos(JSONObject().put("id", 5).put("name", "Stille"), "de"))
            assertNull(p.trailer(MediaKind.SERIES, 5))
        } finally { language("en") }
    }

    @Test fun choosingTheTrailer() {
        fun v(key: String, trailer: Boolean) = SeerrParse.Video(key, trailer)
        fun pick(display: String, original: String?, first: List<SeerrParse.Video>, other: Map<String, List<SeerrParse.Video>>): Pair<String?, List<String>> {
            val asked = ArrayList<String>()
            val got = SeerrParse.trailer(display, SeerrParse.Videos(first, original)) { l -> asked += l; other[l].orEmpty() }
            return got?.key to asked
        }
        val en = listOf(v("e1", true), v("e2", false))
        // English display: the answer as it is, a trailer before a teaser, nothing asked.
        assertEquals("e1" to emptyList<String>(), pick("en", "fr", listOf(v("e2", false), v("e1", true)), emptyMap()))
        // Only trailers, the original is the display language or English: whichever they are, they are next. No call.
        assertEquals("x" to emptyList<String>(), pick("de", "en", listOf(v("x", true)), mapOf("en" to en)))
        // A German teaser beats Seerr's English trailers (English lists them too).
        assertEquals("t" to listOf("en"), pick("de", "en", listOf(v("t", false), v("e1", true)), mapOf("en" to en)))
        // German teaser and German trailer: the trailer.
        assertEquals("g" to listOf("en"), pick("de", "en", listOf(v("t", false), v("g", true)), mapOf("en" to en)))
        // Nothing German, a Japanese film: Japanese before English, its teaser too.
        assertEquals("j" to listOf("ja"), pick("de", "ja", emptyList(), mapOf("ja" to listOf(v("j", false)), "en" to en)))
        // Nothing anywhere but an English teaser.
        assertEquals("e2" to listOf("ja", "en"), pick("de", "ja", emptyList(), mapOf("en" to listOf(v("e2", false)))))
        assertEquals(null to listOf("en"), pick("de", null, emptyList(), emptyMap()))
    }

    @Test fun videosAreYouTubesTrailersAndTeasers() {
        val v = SeerrParse.videos(withVideos(JSONObject(), "FR", video("a", "Featurette"), video("b", "Teaser"),
            video("c", "Trailer", site = "Vimeo"), video("d e", "Trailer"), video("dQw4w9WgXcQ", "Trailer")))
        assertEquals(listOf("b", "dQw4w9WgXcQ"), v.list.map { it.key })
        assertEquals(listOf(false, true), v.list.map { it.trailer })
        assertEquals("fr", v.original)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", v.list.last().url)
        // An older Seerr without videos.
        assertTrue(SeerrParse.videos(JSONObject().put("id", 1)).list.isEmpty())
    }

    @Test fun myRequestsReadTheProgressAndNameTheirTitles() {
        val media = JSONObject().put("id", 12).put("mediaType", "movie").put("tmdbId", 603).put("status", 3)
            .put("downloadStatus", JSONArray().put(JSONObject().put("size", 1000).put("sizeLeft", 250).put("estimatedCompletionTime", "2026-09-21T14:33:20.000Z"))
                .put(JSONObject().put("size", "?")))
        val tv = JSONObject().put("id", 13).put("mediaType", "tv").put("tmdbId", 1399).put("status", 5).put("mediaAddedAt", "2026-09-01T10:00:00.000Z")
        seerr.on("GET", "/request", JSONObject().put("results", JSONArray()
            .put(JSONObject().put("id", 1).put("status", 2).put("is4k", false).put("createdAt", "2026-09-20T10:00:00.000Z").put("media", media))
            .put(JSONObject().put("id", 2).put("status", 5).put("media", tv).put("seasons", JSONArray().put(JSONObject().put("seasonNumber", 2)).put(JSONObject().put("seasonNumber", 1))))
            .put(JSONObject().put("id", 3).put("status", 2))))
        seerr.on("GET", "/movie/603", movie(603, "Matrix"))
        seerr.on("GET", "/tv/1399", JSONObject().put("id", 1399).put("name", "Drachen"))
        val mine = p.myRequests()
        assertEquals(listOf("Matrix", "Drachen"), mine.map { it.title.title })
        assertEquals(0.75f, mine[0].progress, 0.001f)
        assertEquals(RequestState.APPROVED, mine[0].state)
        assertEquals(Availability.PROCESSING, mine[0].title.status)
        // 1 790 000 000 000 → 1 790 001 200 000: 20 minutes.
        assertEquals(20, mine[0].minutesLeft)
        assertEquals(listOf(1, 2), mine[1].seasons)
        assertTrue(mine[1].availableAt > 0)
        assertEquals(-1f, mine[1].progress)
        // The person's own: Seerr's user number from the login.
        assertTrue(seerr.requests.last { it.path == "/request" }.query.contains("requestedBy=7"))
    }

    @Test fun anIssueNeedsSeerrsOwnNumberOfTheTitle() {
        seerr.on("GET", "/movie/603", movie(603, "Matrix", 5))
        seerr.on("POST", "/issue", "{}", 201)
        assertNull(p.reportIssue(MediaKind.MOVIE, 603, IssueKind.SUBTITLES, 0, 0, ""))
        val body = seerr.requests.last { it.path == "/issue" }.json
        assertEquals(6030, body.getInt("mediaId"))
        assertEquals(3, body.getInt("issueType"))
        assertEquals(t("seerr.issue.no_note"), body.getString("message"))
        assertFalse(body.has("problemSeason"))
        seerr.on("GET", "/movie/604", movie(604, "Neu"))
        assertEquals(t("seerr.error.unknown_title"), p.reportIssue(MediaKind.MOVIE, 604, IssueKind.VIDEO, 0, 0, "x"))
    }

    @Test fun aCsrfProtectedServerGetsItsToken() {
        val inner = seerr::handle
        p.transport = { m, u, h, b ->
            if (m == "POST" && h["X-XSRF-TOKEN"] != "tok" ) Http.Response(403, """{"error":"invalid csrf token"}""".toByteArray())
            else inner(m, u, h, b).let { r ->
                if (u.endsWith("/settings/public")) Http.Response(r.code, r.body, mapOf("set-cookie" to "_csrf=sec; Path=/; HttpOnly, XSRF-TOKEN=tok; Path=/"))
                else r
            }
        }
        seerr.on("GET", "/search", JSONObject().put("results", JSONArray()))
        p.search("x")
        val init = seerr.requests.first { it.path == "/auth/jellyfin/quickconnect/initiate" }
        assertTrue(init.headers["Cookie"]!!.contains("_csrf=sec"))
    }

    @Test fun downloadsWithoutSizesReadAsUnknown() {
        assertEquals(-1f to -1, SeerrParse.download(JSONObject().put("downloadStatus", JSONArray().put(JSONObject().put("sizeLeft", 5))), false, 0))
        assertEquals(-1f to -1, SeerrParse.download(null, false, 0))
        assertEquals("s%3Aabc.def", SeerrParse.sessionCookie("x=1; Path=/, connect.sid=s%3Aabc.def; Path=/; Expires=Wed, 29 Dec 2026 10:00:00 GMT"))
        // A picture path that leaves TMDB's tree is refused.
        assertNull(SeerrParse.Images(BASE, false).poster("//evil.test/x.jpg"))
        assertEquals("https://image.tmdb.org/t/p/w342/a.jpg", SeerrParse.Images(BASE, false).poster("/a.jpg"))
    }

    @Test fun popularListsAcceptResultsWithoutMediaType() {
        seerr.on("GET", "/discover/movies", JSONObject().put("results", JSONArray().put(JSONObject().put("id", 603).put("title", "Matrix"))))
        seerr.on("GET", "/discover/tv", JSONObject().put("results", JSONArray().put(JSONObject().put("id", 1399).put("name", "Drachen"))))
        assertEquals(MediaKind.MOVIE, p.discover(DiscoverList.POPULAR_MOVIES).titles.single().kind)
        assertEquals(MediaKind.SERIES, p.discover(DiscoverList.POPULAR_SERIES).titles.single().kind)
    }

    /**
     * Seerr's OpenAPI validator answers 400 to a query parameter its spec does not name (live 2026-11-29: `/issue?
     * createdBy=` broke Meine Anfragen). Every call the plugin makes, against the query parameters and values of
     * seerr-api.yml v3.5.2 (embedded here: the spec is not in the repo).
     */
    @Test fun everyQueryParameterIsInSeerrsSpec() {
        seerr.on("GET", "/search", JSONObject().put("results", JSONArray()))
        for (d in listOf("/discover/trending", "/discover/movies", "/discover/tv", "/discover/movies/upcoming", "/discover/tv/upcoming")) seerr.on("GET", d, JSONObject().put("results", JSONArray()))
        seerr.on("GET", "/movie/603", movie(603, "Matrix", 5))
        seerr.on("GET", "/tv/1399", JSONObject().put("id", 1399).put("name", "Drachen"))
        seerr.on("GET", "/request", JSONObject().put("results", JSONArray()))
        seerr.on("GET", "/issue", JSONObject().put("results", JSONArray()))
        seerr.on("POST", "/request", "{}", 201)
        seerr.on("POST", "/issue", "{}", 201)
        p.search("die matrix")
        DiscoverList.entries.forEach { p.discover(it) }
        seerr.on("GET", "/discover/genreslider/movie", """[{"id":878,"name":"Science Fiction","backdrops":["/scifi.jpg"]}]""")
        seerr.on("GET", "/discover/genreslider/tv", "[]")
        assertEquals(878, p.genres(MediaKind.MOVIE).single().id)
        assertTrue(p.genres(MediaKind.SERIES).isEmpty())
        seerr.on("GET", "/discover/movies", JSONObject().put("totalPages", 3).put("results",
            JSONArray().put(movie(99, "Science Fiction").apply { remove("mediaType") })))
        val filtered = p.discover(DiscoverList.POPULAR_MOVIES, page = 2, genreId = 878)
        assertEquals(MediaKind.MOVIE, filtered.titles.single().kind)
        assertTrue(filtered.hasMore)
        p.details(MediaKind.MOVIE, 603)
        p.details(MediaKind.SERIES, 1399)
        p.myRequests()
        p.myIssues()
        p.request(MediaKind.SERIES, 1399, listOf(1), false)
        p.reportIssue(MediaKind.MOVIE, 603, IssueKind.AUDIO, 0, 0, "x")
        assertTrue(seerr.requests.size > 10)
        for (r in seerr.requests) {
            val path = r.path.replace(Regex("^/(movie|tv)/\\d+$"), "/$1/{id}")
            val allowed = SPEC["${r.method} $path"] ?: throw AssertionError("${r.method} $path is not in Seerr's spec")
            for (pair in r.query.split('&').filter { it.isNotEmpty() }) {
                val name = pair.substringBefore('=')
                val value = java.net.URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
                assertTrue("${r.method} $path: unknown query parameter '$name'", name in allowed.keys)
                allowed.getValue(name)?.let { values -> assertTrue("${r.method} $path: $name=$value not one of $values", value in values) }
            }
        }
    }

    @Test fun onlyTheirOwnIssues() {
        fun issue(id: Int, by: Int) = JSONObject().put("id", id).put("issueType", 2).put("status", 1).put("createdBy", JSONObject().put("id", by))
            .put("media", JSONObject().put("mediaType", "movie").put("tmdbId", 603))
        seerr.on("GET", "/movie/603", movie(603, "Matrix", 5))
        seerr.on("GET", "/issue", JSONObject().put("results", JSONArray().put(issue(1, 7)).put(issue(2, 3)).put(issue(3, 7))))
        // The signed-in user is Seerr's user 7 (the fake's Quick Connect login).
        assertEquals(listOf(1, 3), p.myIssues().map { it.id })
    }

    private fun season(n: Int, episodes: Int) = JSONObject().put("seasonNumber", n).put("episodeCount", episodes).put("airDate", "2012-04-01")

    /** The display language the plugin asks Seerr in (I18n's is set once per process in the app). */
    private fun language(l: String) = I18n::class.java.getDeclaredField("language").apply { isAccessible = true }.set(null, l)

    private fun english() {
        val o = JSONObject(java.io.File("src/main/assets/i18n/seerr/en.json").readText())
        val map = HashMap<String, String>()
        for (k in o.keys()) map[k] = o.getString(k)
        for (field in listOf("texts", "fallback")) I18n::class.java.getDeclaredField(field).apply { isAccessible = true }.set(null, map)
    }
}
