package ch.pburkhalter.navitv.plugin.jellyfin

import android.content.Intent
import android.net.Uri
import android.os.Process
import android.util.Log
import ch.pburkhalter.navitv.core.AccountLogin
import ch.pburkhalter.navitv.core.CollectionRef
import ch.pburkhalter.navitv.core.Discoverable
import ch.pburkhalter.navitv.core.Field
import ch.pburkhalter.navitv.core.Found
import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.LibraryProfilePreferences
import ch.pburkhalter.navitv.core.LibraryAccount
import ch.pburkhalter.navitv.core.MediaDetails
import ch.pburkhalter.navitv.core.MediaFact
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.MediaPage
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSegment
import ch.pburkhalter.navitv.core.PhoneStep
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackDevice
import ch.pburkhalter.navitv.core.PlaybackFallback
import ch.pburkhalter.navitv.core.PlaybackReport
import ch.pburkhalter.navitv.core.PlaybackSource
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.core.PersonDetails
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.Season
import ch.pburkhalter.navitv.core.Studio
import ch.pburkhalter.navitv.core.SetupFlow
import ch.pburkhalter.navitv.core.net.LoginState
import ch.pburkhalter.navitv.core.net.objects
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.core.net.Http
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.Future

/**
 * Jellyfin as media library (docs/plugins.md → Jellyfin). Login with Quick Connect; the whole library (pages, genres,
 * details, seasons, episodes, favourites, played) and native playback in Navi's player (PlaybackInfo with a
 * DeviceProfile of the box, session reports for resume points). [playIntent] hands over to a player app via deep link
 * instead (default Moonfin: `moonfin://play?id=…` resumes at the saved position).
 *
 * Settings (`plugins.jellyfin`): url, userId (set by setup), deviceId (generated), playerPackage, playerScheme,
 * hlsVideoCodecs (HLS video codecs, default "h264"), tokenInUrl (stream URLs keep the server's ApiKey, default false),
 * nextUpHidden (the series taken out of "Als Nächstes", [hideNextUp]).
 * Secret: `jellyfin.token`. A 401 makes [status] "expired" until Quick Connect stores a new token (or a call succeeds).
 * Ids are checked before they go into a path (32 hex digits); anything else fails without a request.
 */
class JellyfinPlugin : MediaLibrary, LibraryProfilePreferences, Discoverable {
    override val id = "jellyfin"
    override val name = "Jellyfin"
    override val description get() = t("jellyfin.description")
    override val secretNames = listOf("token")
    override val fields get() = listOf(Field("url", t("jellyfin.field.url"), hint = t("jellyfin.field.url_hint"), address = true))

    private lateinit var host: PluginHost
    private val s get() = host.settings(id)

    /** The HTTP call (method, url, headers, body, timeout); tests answer with recorded responses. */
    internal var transport: (String, String, Map<String, String>, ByteArray?, Int) -> Http.Response =
        { method, url, headers, body, timeout -> Http.request(method, url, headers, body, timeoutMs = timeout) }

    /** No default address (2026-11-27): the household enters its own on the phone page; a stored one stays. */
    override fun init(host: PluginHost) {
        this.host = host
    }

    private val base get() = s.optString("url").trimEnd('/')
    private val token get() = host.secret("$id.token")
    private val userId get() = s.optString("userId")
    private val api get() = JfApi(userId)
    /** The token the server refused. */
    private val login = LoginState()

    override fun status() = when {
        base.isEmpty() -> PluginStatus(false, t("jellyfin.status.no_address"), t("plugin.short.not_set_up"))
        token.isEmpty() || userId.isEmpty() -> PluginStatus(false, t("jellyfin.status.not_connected"), t("plugin.short.not_connected"))
        login.refused(token) -> PluginStatus(false, t("jellyfin.status.login_expired"), t("plugin.short.login_expired"))
        else -> PluginStatus(true, t("jellyfin.status.connected", base))
    }

    /** Logged in: every Jellyfin server answers PlaybackInfo (the profile decides per file). */
    override val canStream get() = status().ready

    /** Made once; parallel first requests (genres, details) must not each make their own. */
    private fun deviceId(): String = s.optString("deviceId").ifEmpty {
        var made = ""
        host.editSettings(id) { st ->
            made = st.optString("deviceId").ifEmpty { UUID.randomUUID().toString().replace("-", "").also { st.put("deviceId", it) } }
        }
        made
    }

    private fun auth(withToken: Boolean = true): Map<String, String> = authWith(if (withToken) token else "")

    private fun authWith(t: String): Map<String, String> {
        // Device name as Jellyfin lists it (a fixed identifier, not UI text).
        return mapOf(
            "Authorization" to "MediaBrowser Client=\"Navi\", Device=\"TV-Box\", DeviceId=\"${deviceId()}\", Version=\"1\"" +
                if (t.isNotEmpty()) ", Token=\"$t\"" else "",
        )
    }

    // ---- HTTP (errors name the call and the status, never the URL: it may carry ids, never the token) ----

    private fun call(method: String, path: String, body: JSONObject? = null, timeoutMs: Int = 8000, what: String = "Jellyfin"): Http.Response =
        login.watch(token) { Http.requireOk(transport(method, base + path, auth(), body?.toString()?.toByteArray(), timeoutMs), what) }

    private fun json(path: String): JSONObject = call("GET", path).json()

    private fun items(path: String): List<JfItem> = JfParse.items(call("GET", path).text(), base)

    /** Own threads (not [ch.pburkhalter.navitv.core.Bg.io]: the caller runs there and waits for them). */
    private val pool = Executors.newCachedThreadPool { r ->
        Thread({ Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "navi-jellyfin").apply { isDaemon = true }
    }

    /** Runs [block] next to the caller's own request (details, genres, playback need two or three). */
    private fun <T> async(block: () -> T): Future<T> = pool.submit(Callable(block))

    private fun <T> Future<T>.await(): T = try { get() } catch (e: ExecutionException) { throw e.cause ?: e }

    // ---- continue watching, search (Für dich, Start's live card) ----

    /** One request (Start's live card asks this while Start is visible). */
    override fun continueWatching(limit: Int): List<MediaItem> = items(api.resume(limit))

    override fun search(query: String, limit: Int): List<MediaItem> = items(api.search(query, limit))

    // ---- the full library ----

    override fun items(query: MediaQuery): MediaPage {
        // An age limit no rating of the library meets: nothing (the server would read an empty list as no limit).
        if (query.ageRatings?.isEmpty() == true) return MediaPage(emptyList(), 0)
        val page = if (!query.resumable || query.kind != MediaKind.SERIES) JfParse.page(json(api.items(query)), base) else {
            // "Angefangen" for series: Jellyfin's IsResumable looks at an item's own position, which a series never has.
            // The series being watched are those with a next episode (Next Up); the other filters, the sort and the
            // paging run on that set on the server.
            val ids = items(api.watchingSeries()).mapNotNullTo(LinkedHashSet()) { it.seriesId }
            if (ids.isEmpty()) MediaPage(emptyList(), 0) else JfParse.page(json(api.items(query, ids.toList())), base)
        }
        return if (MediaFact.LAST_PLAYED in query.facts) withSeriesPlayed(page) else page
    }

    /**
     * The series of [page] with the date their episodes were last played (a series' own user data has none), from the
     * episodes played last (one request); a series none of them belongs to keeps none (not watched for a long time).
     * A nicety: when it fails, the page comes without these dates.
     */
    private fun withSeriesPlayed(page: MediaPage): MediaPage {
        if (page.items.none { it.kind == MediaKind.SERIES && it.lastPlayedAt == 0L }) return page
        val latest = HashMap<String, Long>()
        try {
            for (e in items(api.playedEpisodes())) if (e.lastPlayedAt > 0L) e.seriesId?.let { latest.merge(it, e.lastPlayedAt, ::maxOf) }
        } catch (e: Exception) { Log.w(TAG, "series last played: ${e.message}"); return page }
        return MediaPage(page.items.map { i ->
            latest[i.id]?.takeIf { i.kind == MediaKind.SERIES && i.lastPlayedAt == 0L }?.let { Played(i, it) } ?: i
        }, page.total)
    }

    /** A series with its episodes' last played date. */
    private class Played(item: MediaItem, override val lastPlayedAt: Long) : MediaItem by item

    /**
     * The years of release per library of [kind] (12.4's filters answer no years without a library), side by side when
     * there are several, merged; a server without such a library is asked as a whole. One request more than the
     * filters themselves: the libraries (the app's MediaRepo keeps the years per kind).
     */
    override fun years(kind: MediaKind): List<Int> {
        val libraries = JfParse.libraries(json(api.views()), JfApi.collectionTypes(kind))
        if (libraries.isEmpty()) return JfParse.years(json(api.filters(kind)))
        val answers = libraries.drop(1).map { id -> async { json(api.filters(kind, id)) } }
        val first = json(api.filters(kind, libraries[0]))
        return JfParse.years(first, *answers.map { it.await() }.toTypedArray())
    }

    /**
     * Two requests side by side: the genres, and the best rated items with a backdrop as their pictures. The pictures
     * are a nicety: when they fail, the genres come without them (like [details] without `similar`).
     */
    override fun genres(kind: MediaKind): List<Genre> {
        val sample = async { json(api.genreSample(kind)) }
        val genres = json(api.genres(kind))
        val pictures = try { sample.await() } catch (e: Exception) { Log.w(TAG, "genre pictures: ${e.message}"); JSONObject() }
        return JfParse.genres(genres, pictures, base, GENRE_IMAGE_WIDTH)
    }

    /**
     * The item and its similar ones side by side; a series' seasons and its next unaired episode follow (its type is
     * known only then), the trailers when the item has any. Similar titles, the unaired episode and the trailers are
     * niceties: when they fail, the details come without them.
     */
    override fun details(id: String): MediaDetails? {
        checkId(id)
        val similar = async { items(api.similar(id)) }
        val o = json(api.item(id)).optJSONArray("Items")?.objects()?.firstOrNull() ?: return null
        val type = o.optString("Type")
        val upcoming = if (type == "Series") async { items(api.upcoming(id)).firstOrNull() } else null
        val trailers = if (o.optInt("LocalTrailerCount", 0) > 0) async { items(api.localTrailers(id)) } else null
        val extras = if (o.optInt("SpecialFeatureCount", 0) > 0) async { items(api.specialFeatures(id)) } else null
        val collection = if (type == "Movie") async { collectionOf(id) } else null
        val seasons = if (type == "Series") seasons(id) else emptyList()
        val like = if (type == "Movie" || type == "Series" || type == "BoxSet") nicety("similar", emptyList()) { similar.await() } else emptyList()
        return JfParse.details(o, like, seasons, base, upcoming?.let { u -> nicety("upcoming", null) { u.await() } },
            trailers?.let { tr -> nicety("trailers", emptyList()) { tr.await() } }.orEmpty(),
            extras?.let { ex -> nicety("extras", emptyList()) { ex.await() } }.orEmpty(),
            collection?.let { c -> nicety("collection", null) { c.await() } })
    }

    // ---- Ansehen phase 2 (owner 2026-11-29) ----

    override val account: String? get() = userId.ifEmpty { null }

    override val preferencesServer: String? get() = base.ifEmpty { null }

    override fun syncPreferences(
        server: String, account: String, defaults: Map<String, String>, changes: Map<String, String>,
    ): Map<String, String> {
        val tok = synchronized(accountLock) {
            check(base == server && ID.matches(account)) { "Jellyfin preferences account changed" }
            tokens().optString(account).ifEmpty { if (userId == account) token else "" }
        }
        check(tok.isNotEmpty()) { "Jellyfin preferences account is signed out" }
        val url = server + JfApi(account).naviPreferences()
        val headers = authWith(tok)
        val dto = Http.requireOk(transport("GET", url, headers, null, 8000), "Jellyfin preferences").json()
        val prefs = dto.optJSONObject("CustomPrefs") ?: JSONObject()
        val values = mutableMapOf<String, String>()
        var modified = false
        for (key in LibraryProfilePreferences.KEYS) {
            val field = "navi.$key"
            val existing = prefs.opt(field) as? String
            val value = changes[key] ?: existing ?: defaults[key] ?: continue
            if (existing != value) {
                prefs.put(field, value)
                modified = true
            }
            values[key] = value
        }
        if (modified) {
            dto.put("CustomPrefs", prefs)
            Http.requireOk(transport("POST", url, headers, dto.toString().toByteArray(), 8000), "Jellyfin preferences")
        }
        return values
    }

    /** A movie: the one watched to its end last; series: the series of the episode watched to its end last (two requests). */
    override fun lastFinished(kind: MediaKind): MediaItem? {
        if (kind == MediaKind.MOVIE) return items(api.lastFinished("Movie")).firstOrNull()
        val episode = items(api.lastFinished("Episode")).firstOrNull() ?: return null
        val sid = episode.seriesId?.takeIf { ID.matches(it) } ?: return null
        return items(api.item(sid, fields = "Overview,Genres,ChildCount")).firstOrNull()
    }

    override fun similar(id: String, limit: Int): List<MediaItem> = items(api.similarCards(checkId(id), limit))

    /** The person and their titles side by side; the role comes from the titles' people. */
    override fun person(id: String): PersonDetails? {
        checkId(id)
        val titles = async { items(api.personTitles(id)) }
        val o = try { json(api.person(id)) } catch (e: Http.StatusError) { return null }
        if (o.optString("Id").isEmpty()) return null
        return JfParse.person(o, nicety("person titles", emptyList()) { titles.await() }, base, null)
    }

    override fun collection(id: String): List<MediaItem> = items(api.collectionItems(checkId(id)))

    /** Movie id → its collection, made from every collection's children (one request each), kept [BOX_SETS_MS]. */
    @Volatile private var boxSets: Pair<Long, Map<String, CollectionRef>>? = null
    private val boxSetLock = Any()

    /** The collection [movieId] is part of, null = none (a library without collections asks one request per 10 min). */
    private fun collectionOf(movieId: String): CollectionRef? {
        val now = System.currentTimeMillis()
        boxSets?.takeIf { now - it.first < BOX_SETS_MS }?.let { return it.second[movieId] }
        synchronized(boxSetLock) {
            boxSets?.takeIf { now - it.first < BOX_SETS_MS }?.let { return it.second[movieId] }
            val map = HashMap<String, CollectionRef>()
            for (b in items(api.boxSets())) {
                if (!ID.matches(b.id)) continue
                val children = JfParse.items(call("GET", api.collectionItems(b.id)).text(), base).filter { it.type == "Movie" }
                children.forEachIndexed { i, c -> map.putIfAbsent(c.id, CollectionRef(b.id, b.name, i + 1, children.size)) }
            }
            boxSets = now to map
            return map[movieId]
        }
    }

    /** The studios with their counts and the stills from one sample request (a nicety: without it, no stills). */
    override fun studios(kind: MediaKind): List<Studio> {
        val sample = async { json(api.studioSample(kind)) }
        val list = json(api.studios(kind))
        return JfParse.studios(list, nicety("studio stills", JSONObject()) { sample.await() }, kind, base, STUDIO_IMAGE_WIDTH)
    }

    /** Per library like [years] (12.4's filters answer no ratings without one). */
    override fun ageRatings(kind: MediaKind): List<String> {
        val libraries = JfParse.libraries(json(api.views()), JfApi.collectionTypes(kind))
        if (libraries.isEmpty()) return JfParse.ratings(json(api.filters(kind)))
        return JfParse.ratings(*libraries.map { id -> async { json(api.filters(kind, id)) } }.map { it.await() }.toTypedArray())
    }

    /** [block]'s answer, or [fallback] when it failed (logged as [what]). */
    private fun <T> nicety(what: String, fallback: T, block: () -> T): T =
        try { block() } catch (e: Exception) { Log.w(TAG, "$what: ${e.message}"); fallback }

    override fun seasons(seriesId: String): List<Season> = JfParse.seasons(json(api.seasons(checkId(seriesId))), seriesId, base)

    override fun episodes(seriesId: String, seasonId: String?): List<MediaItem> =
        items(api.episodes(checkId(seriesId), seasonId?.let(::checkId)))

    override fun nextUp(seriesId: String): MediaItem? = items(api.nextUp(checkId(seriesId))).firstOrNull()

    override fun setFavorite(id: String, favorite: Boolean) {
        call(if (favorite) "POST" else "DELETE", api.favorite(checkId(id)), if (favorite) JSONObject() else null)
    }

    /** One call for a movie, an episode, a season or a series (Jellyfin marks a folder's episodes itself). */
    override fun setPlayed(id: String, played: Boolean) {
        call(if (played) "POST" else "DELETE", api.played(checkId(id)), if (played) JSONObject() else null)
    }

    /** The resume position goes; played and the play count stay (Jellyfin's resume list is position > 0). */
    override fun resetProgress(id: String) {
        call("POST", api.userData(checkId(id)), JSONObject().put("PlaybackPositionTicks", 0))
    }

    /**
     * Next Up of every series, without those hidden here: Jellyfin has no way to take a series out of Next Up, so
     * [hideNextUp] keeps `plugins.jellyfin.nextUpHidden` = {seriesId: the episode that was next}. A series whose next
     * episode is another one now comes back, and its entry goes.
     */
    override fun nextUpList(limit: Int): List<MediaItem> {
        val list = items(api.nextUpList(limit))
        val hidden = s.optJSONObject(HIDDEN) ?: return list
        if (hidden.length() == 0) return list
        val shown = list.mapTo(HashSet()) { it.id }
        val stale = list.mapNotNull { it.seriesId }.distinct().filter { hidden.has(it) && hidden.optString(it) !in shown }
        if (stale.isNotEmpty()) host.editSettings(id) { st -> st.optJSONObject(HIDDEN)?.let { h -> stale.forEach { h.remove(it) } } }
        return list.filter { e -> e.seriesId?.let { hidden.optString(it) } != e.id }
    }

    override fun hideNextUp(seriesId: String, episodeId: String) {
        checkId(seriesId); checkId(episodeId)
        host.editSettings(id) { st ->
            val h = st.optJSONObject(HIDDEN) ?: JSONObject().also { st.put(HIDDEN, it) }
            h.put(seriesId, episodeId)
            // A household watches a few series at a time: the oldest entries go beyond that.
            while (h.length() > MAX_HIDDEN) h.remove(h.keys().next())
        }
    }

    // ---- native playback ----

    /**
     * The item (title, resume point, series), its skip segments and PlaybackInfo side by side, then for an episode the
     * next one (a second PlaybackInfo only to avoid a burn-in, see [JfPlayback.textAlternative]). Resuming
     * ([startMs] < 0) needs the item's saved position before PlaybackInfo; a known start does not wait for it. Null
     * when the item is unknown or the server offers no stream for this box (→ [playIntent]). Conventions for the
     * player: [JfPlayback.source]. [fallback] after a stream that did not play: [JfPlayback.playbackInfoBody].
     */
    override fun playback(
        itemId: String, device: PlaybackDevice, startMs: Long, audioIndex: Int?, subtitleIndex: Int?, fallback: PlaybackFallback,
    ): PlaybackSource? {
        checkId(itemId)
        val segments = async { segments(itemId) }
        // The chapters and the trickplay tiles come with the item (the player's Kapitel, G3); PlaybackInfo has neither.
        val lookup = async { items(api.item(itemId, fields = "Chapters,Trickplay")).firstOrNull() }
        val resumed = if (startMs >= 0) null else lookup.await() ?: return null
        val start = resumed?.let { it.positionTicks / TICKS_PER_MS } ?: startMs
        // The next episode as soon as the item tells the series; its failure only costs the "next" button.
        val next = async {
            try { lookup.await()?.takeIf { it.type == "Episode" }?.let { it.seriesId?.let { sid -> nextEpisode(sid, itemId) } } }
            catch (e: Exception) { null }
        }
        val hls = s.optString("hlsVideoCodecs").split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            .ifEmpty { JfPlayback.HLS_VIDEO_DEFAULT }
        val profile = JfPlayback.deviceProfile(device, hls)
        fun info(sub: Int?) = call("POST", api.playbackInfo(itemId),
            JfPlayback.playbackInfoBody(userId, device, profile, start * TICKS_PER_MS, audioIndex, sub, fallback),
            timeoutMs = 20_000, what = "PlaybackInfo").json()
        var sub = subtitleIndex
        var info = info(sub)
        // The person chose nothing and the server's default is a picture subtitle (burnt in = the video encoded): its
        // text twin (same language, same "forced") shows the same without a transcode.
        if (sub == null) JfPlayback.textAlternative(info)?.let { alt -> sub = alt; info = info(alt) }
        val item = resumed ?: lookup.await() ?: return null
        val src = JfPlayback.source(
            info, item, base, deviceId(), auth(), start, audioIndex, sub,
            segments = segments.await(), next = next.await(), tokenInUrl = s.optBoolean("tokenInUrl"), deviceHdr = device.hdr,
            fallback = fallback,
        )
        if (src == null) {
            Log.i(TAG, "no stream for this device: ${info.optString("ErrorCode", "no media source")} (fallback $fallback)")
        } else if (src.method != PlayMethod.DIRECT_PLAY || fallback != PlaybackFallback.NONE) {
            // Why the server streams it (the box's logcat tells a fallback's outcome); the reasons name no title.
            val reasons = JfPlayback.transcodeReasons(src.url).joinToString(",").ifEmpty { "none" }
            Log.i(TAG, "stream ${src.method} (fallback $fallback), reasons $reasons")
        }
        return src
    }

    /** Skip segments (Intro Skipper and the like); none when the server has none for the item. */
    private fun segments(itemId: String): List<MediaSegment> = try {
        val r = transport("GET", base + api.segments(itemId), auth(), null, 8000)
        if (r.ok) JfParse.segments(r.json()) else emptyList()
    } catch (e: Exception) { Log.w(TAG, "segments: ${e.message}"); emptyList() }

    private fun nextEpisode(seriesId: String, episodeId: String): MediaItem? = try {
        items(api.nextEpisode(seriesId, episodeId)).dropWhile { it.id != episodeId }.getOrNull(1)
    } catch (e: Exception) { Log.w(TAG, "next episode: ${e.message}"); null }

    /** Start, progress (every 10 s, pause, resume) and stop: resume points and "played" for every Jellyfin app. */
    override fun report(report: PlaybackReport) {
        val (path, body) = JfPlayback.report(report)
        try { call("POST", path, body, what = "Report") } catch (e: Exception) { Log.w(TAG, "report ${report.event}: ${e.message}") }
    }

    // ---- an external player app ----

    override fun playIntent(itemId: String, autoPlay: Boolean): Intent {
        val scheme = s.optString("playerScheme", "moonfin")
        val pkg = s.optString("playerPackage", "org.moonfin.androidtv")
        return Intent(Intent.ACTION_VIEW, Uri.parse("$scheme://${if (autoPlay) "play" else "item"}?id=${Uri.encode(itemId)}"))
            .setPackage(pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * Quick Connect: show a code, wait until it is approved in another Jellyfin client, store the token. Already
     * connected: the account and two choices, „Neu verbinden“ (sign out, then Quick Connect at once: another account)
     * and „Abmelden“.
     */
    override fun setup() = SetupFlow { ui ->
        if (status().ready) {
            val who = try { if (ID.matches(userId)) json("/Users/$userId").optString("Name") else "" } catch (e: Exception) { "" }
            val title = if (who.isEmpty()) t("jellyfin.setup.already") else t("jellyfin.quick_connect.done", who)
            ui.show(title, null, t("jellyfin.setup.already_hint"))
            when (ui.choose(title, listOf(t("jellyfin.setup.reconnect"), t("jellyfin.setup.sign_out")))) {
                0 -> signOut()
                1 -> { signOut(); ui.show(t("jellyfin.setup.signed_out"), null, t("jellyfin.setup.signed_out_hint")); return@SetupFlow }
                else -> return@SetupFlow
            }
        }
        if (base.isEmpty()) {
            ui.show(t("jellyfin.setup.no_address"), null, t("jellyfin.setup.no_address_hint"))
            return@SetupFlow
        }
        ui.show(t("jellyfin.quick_connect.requesting"))
        val (code, secret) = initiate()
        ui.show(t("jellyfin.quick_connect.waiting"), code, t("jellyfin.quick_connect.hint"))
        val until = System.currentTimeMillis() + 5 * 60_000
        while (!ui.cancelled && System.currentTimeMillis() < until) {
            Thread.sleep(2000)
            val (user, tok) = (try { connected(secret) } catch (e: AccountLogin.Expired) { break }) ?: continue
            // A login beside the others (profiles, I1), and the active one.
            activate(user.getString("Id"), tok)
            ui.show(t("jellyfin.quick_connect.done", user.optString("Name")), "✓")
            return@SetupFlow
        }
        if (!ui.cancelled) ui.show(t("jellyfin.quick_connect.expired"), null, t("jellyfin.quick_connect.expired_hint"))
    }

    /** Quick Connect's code and secret (`POST /QuickConnect/Initiate`); a 401 is Quick Connect switched off on the server. */
    private fun initiate(): Pair<String, String> {
        if (base.isEmpty()) throw AccountLogin.Unavailable(t("jellyfin.setup.no_address"))
        val r = transport("POST", "$base/QuickConnect/Initiate", auth(false), ByteArray(0), 8000)
        if (r.code == 401 || r.code == 403) throw AccountLogin.Unavailable(t("jellyfin.profiles.quick_connect_off"))
        val init = Http.requireOk(r, "Quick Connect").json()
        return init.getString("Code") to init.getString("Secret")
    }

    /**
     * One look at Quick Connect's [secret]: once approved, the login (`AuthenticateWithQuickConnect`) kept beside the
     * others ([keep]; the active one unchanged) with its user and token; null while it waits. Jellyfin answers 404 for a
     * secret it no longer knows: [AccountLogin.Expired].
     */
    private fun connected(secret: String): Pair<JSONObject, String>? {
        val st = transport("GET", "$base/QuickConnect/Connect?secret=" + URLEncoder.encode(secret, "UTF-8"), auth(false), null, 8000)
        if (st.code == 404) throw AccountLogin.Expired()
        if (!st.ok || !st.json().optBoolean("Authenticated")) return null
        val body = JSONObject().put("Secret", secret).toString().toByteArray()
        val r = Http.requireOk(transport("POST", "$base/Users/AuthenticateWithQuickConnect", auth(false), body, 8000), "Login").json()
        val tok = r.getString("AccessToken")
        val user = r.getJSONObject("User")
        keep(user, tok)
        return user to tok
    }

    /**
     * Signs out: the server forgets this device's token (`/Sessions/Logout`, best effort), the box forgets the token
     * and the user; the status reads not connected until Quick Connect connects an account again.
     */
    private fun signOut() {
        if (userId.isNotEmpty()) return signOutAccount(userId)
        host.setSecret("$id.token", null)
    }

    // ---- profiles (owner 2026-11-29, I1) ----

    /** Every account's login (secret `jellyfin.tokens`: {userId: token}); the active one is also `jellyfin.token`. */
    private fun tokens(): JSONObject = try { JSONObject(host.secret("$id.tokens").ifEmpty { "{}" }) } catch (e: Exception) { JSONObject() }

    private fun saveTokens(o: JSONObject) = host.setSecret("$id.tokens", if (o.length() == 0) null else o.toString())

    /** The accounts' names and picture tags (config `accounts`: {userId: {name, imageTag}}). */
    private fun known(): JSONObject = s.optJSONObject("accounts") ?: JSONObject()

    private val accountLock = Any()

    /** A login from before profiles becomes the first account. */
    private fun adopt() {
        val uid = userId
        val tok = token
        if (uid.isEmpty() || tok.isEmpty()) return
        synchronized(accountLock) {
            val t = tokens()
            if (t.has(uid)) return
            t.put(uid, tok)
            saveTokens(t)
        }
        if (!known().has(uid)) try {
            val u = json("/Users/$uid")
            remember(uid, u.optString("Name"), u.optString("PrimaryImageTag"))
        } catch (e: Exception) { Log.w(TAG, "account: ${e.message}") }
    }

    private fun remember(uid: String, name: String, tag: String?) = host.editSettings(id) { st ->
        val a = st.optJSONObject("accounts") ?: JSONObject().also { st.put("accounts", it) }
        a.put(uid, JSONObject().put("name", name).put("imageTag", tag.orEmpty()))
    }

    /**
     * [user]'s login kept beside the others; the first one is the active one too, and the active account signed in
     * again keeps its new login (a known account is renewed, never added twice).
     */
    private fun keep(user: JSONObject, tok: String) {
        adopt()
        val uid = user.getString("Id")
        synchronized(accountLock) { saveTokens(tokens().put(uid, tok)) }
        remember(uid, user.optString("Name"), user.optString("PrimaryImageTag"))
        if (userId.isEmpty() || token.isEmpty() || userId == uid) activate(uid, tok)
    }

    /** The user first, then the token: status() is ready only once both belong to this login. */
    private fun activate(uid: String, tok: String) = synchronized(accountLock) {
        host.editSettings(id) { it.put("userId", uid) }
        host.setSecret("$id.token", tok)
        login.succeeded()
    }

    private fun avatar(uid: String, tag: String?): String? =
        if (tag.isNullOrEmpty() || base.isEmpty()) null else "$base/Users/$uid/Images/Primary?tag=$tag&maxWidth=$AVATAR_WIDTH"

    override fun accounts(): List<LibraryAccount> {
        adopt()
        val k = known()
        return tokens().keys().asSequence().map { uid ->
            val o = k.optJSONObject(uid)
            LibraryAccount(uid, o?.optString("name").orEmpty().ifEmpty { "?" }, avatar(uid, o?.optString("imageTag")))
        }.toList()
    }

    override fun publicAccounts(): List<LibraryAccount> {
        if (base.isEmpty()) return emptyList()
        val r = Http.requireOk(transport("GET", "$base/Users/Public", auth(false), null, 8000), "Users")
        return r.jsonArray().objects().mapNotNull { u ->
            val uid = u.optString("Id").takeIf { ID.matches(it) } ?: return@mapNotNull null
            LibraryAccount(uid, u.optString("Name"), avatar(uid, u.optString("PrimaryImageTag")))
        }
    }

    override fun signIn(name: String, password: String): String? {
        if (base.isEmpty()) return t("jellyfin.setup.no_address")
        val body = JSONObject().put("Username", name).put("Pw", password).toString().toByteArray()
        val r = try { transport("POST", "$base/Users/AuthenticateByName", auth(false), body, 10_000) }
            catch (e: Exception) { return t("jellyfin.profiles.unreachable") }
        if (r.code == 401 || r.code == 400) return t("jellyfin.profiles.wrong")
        if (!r.ok) return t("jellyfin.profiles.failed", r.code)
        val j = r.json()
        keep(j.getJSONObject("User"), j.getString("AccessToken"))
        return null
    }

    override val addsAccounts: Boolean get() = true

    /**
     * „Profil hinzufügen“ on the TV (owner 2026-12-05): Quick Connect's code, approved in a Jellyfin app signed in with
     * the account that is to come; [AccountLogin.poll] keeps that login beside the others and leaves the active one.
     */
    override fun beginAccountLogin(): AccountLogin {
        val (code, secret) = initiate()
        return object : AccountLogin {
            override val code = code
            override val hint: String get() = t("jellyfin.profiles.add_hint")
            override fun poll(): LibraryAccount? = connected(secret)?.let { (user, _) ->
                val uid = user.getString("Id")
                LibraryAccount(uid, user.optString("Name").ifEmpty { "?" }, avatar(uid, user.optString("PrimaryImageTag")))
            }
        }
    }

    /** Seerr's Quick Connect (H2): the code approved with the active account's login; true when Jellyfin agreed. */
    override fun approveLogin(code: String): Boolean {
        if (!status().ready || !Regex("^[A-Za-z0-9]{4,16}$").matches(code)) return false
        val r = try { transport("POST", base + api.authorizeQuickConnect(code), auth(), ByteArray(0), 8000) }
            catch (e: Exception) { Log.w(TAG, "approve login: ${e.message}"); return false }
        // Jellyfin answers true (10.9+: a boolean body) or 204; "false" when the code is unknown or expired.
        return r.ok && r.text().trim() != "false"
    }

    override fun switchAccount(id: String): Boolean {
        adopt()
        val tok = tokens().optString(id).ifEmpty { return false }
        activate(id, tok)
        return true
    }

    /** The server forgets this device's login of [id] (`/Sessions/Logout`, best effort), the box forgets it too. */
    override fun signOutAccount(id: String) {
        adopt()
        val left = synchronized(accountLock) {
            val t = tokens()
            val tok = t.optString(id)
            if (tok.isNotEmpty() && base.isNotEmpty()) {
                try { transport("POST", "$base/Sessions/Logout", authWith(tok), ByteArray(0), 5000) } catch (e: Exception) { Log.w(TAG, "logout: ${e.message}") }
            }
            t.remove(id)
            saveTokens(t)
            t
        }
        host.editSettings(this.id) { st -> st.optJSONObject("accounts")?.remove(id) }
        if (userId != id && userId.isNotEmpty()) return
        val next = left.keys().asSequence().firstOrNull()
        if (next != null) activate(next, left.getString(next))
        else {
            host.setSecret("${this.id}.token", null)
            host.editSettings(this.id) { it.remove("userId") }
        }
    }

    /** The phone page: the address, and while connected the account with „Abmelden“ (Quick Connect runs on the TV). */
    override fun phoneSteps(): List<PhoneStep> = super.phoneSteps() +
        if (status().ready) listOf(PhoneStep.Done(t("jellyfin.status.connected", base)), PhoneStep.Action(SIGN_OUT, t("jellyfin.phone.sign_out")))
        else listOf(PhoneStep.Text(t("jellyfin.phone.connect_on_tv")))

    override fun phoneInput(key: String, value: String): String? {
        if (key == SIGN_OUT) signOut()
        return null
    }

    /** Servers that answer Jellyfin's UDP discovery ([JfDiscovery]); blocking. */
    override fun discover(timeoutMs: Long): List<Found> = JfDiscovery.find(timeoutMs)

    /** [found]'s address as the library's, like the phone page's field: a new server drops the stored login. */
    override fun useFound(found: Found): String? {
        val url = JfDiscovery.cleanUrl(found.address) ?: return t("jellyfin.discovery.bad_address")
        var moved = false
        host.editSettings(id) { st -> moved = st.optString("url").trimEnd('/') != url; st.put("url", url) }
        if (moved) secretNames.forEach { host.setSecret("$id.$it", null) }
        return phoneInput("url", url)
    }

    /** [id] when it is a Jellyfin id (32 hex digits, a GUID without dashes); else nothing is asked. */
    private fun checkId(id: String): String {
        require(ID.matches(id)) { "Jellyfin: not an item id" }
        return id
    }

    private companion object {
        const val TAG = "NaviJellyfin"
        /** The phone page's action that signs out. */
        const val SIGN_OUT = "sign_out"
        val ID = Regex("^[0-9a-f]{32}$")
        /** Genre cards are a fifth of the 1696 px content row; twice that stays sharp. */
        const val GENRE_IMAGE_WIDTH = 640
        /** The settings key of the series hidden from Next Up ([nextUpList]). */
        const val HIDDEN = "nextUpHidden"
        const val MAX_HIDDEN = 200
        /** How long the movie → collection map is kept. */
        const val BOX_SETS_MS = 10 * 60_000L
        /** A profile's picture (the picker's circles are 200 px). */
        const val AVATAR_WIDTH = 400
        /** A studio tile's stills are 64 px; twice that stays sharp. */
        const val STUDIO_IMAGE_WIDTH = 160
    }
}
