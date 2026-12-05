package ch.pburkhalter.navitv.plugin.seerr

import ch.pburkhalter.navitv.core.Availability
import ch.pburkhalter.navitv.core.IssueKind
import ch.pburkhalter.navitv.core.MediaIssue
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaRequest
import ch.pburkhalter.navitv.core.RequestDetails
import ch.pburkhalter.navitv.core.RequestSeason
import ch.pburkhalter.navitv.core.RequestState
import ch.pburkhalter.navitv.core.RequestTitle
import ch.pburkhalter.navitv.core.net.isoMillis
import ch.pburkhalter.navitv.core.net.objects
import ch.pburkhalter.navitv.core.net.str
import org.json.JSONArray
import org.json.JSONObject

/**
 * Seerr's answers (API v1, checked against the v3.5.2 source) into the core's request models. Defensive throughout:
 * fields missing in older versions read as "unknown"; `mediaInfo.downloadStatus` is in the source, not the docs.
 */
internal object SeerrParse {
    /** Seerr's MediaStatus: 1 unknown, 2 pending, 3 processing, 4 partially available, 5 available, 6 blocklisted, 7 deleted. */
    fun availability(code: Int): Availability = when (code) {
        2 -> Availability.REQUESTED
        3 -> Availability.PROCESSING
        4 -> Availability.PARTIAL
        5 -> Availability.AVAILABLE
        6 -> Availability.BLOCKED
        else -> Availability.UNKNOWN
    }

    /** MediaRequestStatus: 1 pending, 2 approved, 3 declined, 4 failed, 5 completed. */
    fun state(code: Int): RequestState = when (code) {
        2 -> RequestState.APPROVED
        3 -> RequestState.DECLINED
        4 -> RequestState.FAILED
        5 -> RequestState.COMPLETED
        else -> RequestState.PENDING
    }

    fun issueKind(code: Int): IssueKind = when (code) {
        1 -> IssueKind.VIDEO
        2 -> IssueKind.AUDIO
        3 -> IssueKind.SUBTITLES
        else -> IssueKind.OTHER
    }

    fun issueCode(k: IssueKind): Int = when (k) {
        IssueKind.VIDEO -> 1
        IssueKind.AUDIO -> 2
        IssueKind.SUBTITLES -> 3
        IssueKind.OTHER -> 4
    }

    fun kindOf(mediaType: String?): MediaKind? = when (mediaType) {
        "movie" -> MediaKind.MOVIE
        "tv" -> MediaKind.SERIES
        else -> null
    }

    fun typeOf(kind: MediaKind): String = if (kind == MediaKind.SERIES) "tv" else "movie"

    /**
     * The download of [info] (`mediaInfo`; [k4] the 4K one): 1 − bytes left / bytes, and the minutes until the
     * estimated end ([now] ms); (-1, -1) when nothing downloads.
     */
    fun download(info: JSONObject?, k4: Boolean, now: Long): Pair<Float, Int> {
        val list = info?.optJSONArray(if (k4) "downloadStatus4k" else "downloadStatus")?.objects().orEmpty()
        var size = 0.0
        var left = 0.0
        var end = 0L
        for (d in list) {
            val s = d.optDouble("size", 0.0).takeIf { !it.isNaN() && it > 0 } ?: continue
            size += s
            left += d.optDouble("sizeLeft", 0.0).takeIf { !it.isNaN() }?.coerceIn(0.0, s) ?: s
            isoMillis(d.str("estimatedCompletionTime"))?.let { if (it > end) end = it }
        }
        if (size <= 0) return -1f to -1
        val minutes = if (end > now) ((end - now + 59_999) / 60_000).toInt() else -1
        return (1 - left / size).toFloat().coerceIn(0f, 1f) to minutes
    }

    /** A search or discover result, a movie's or a series' details; null for a person or a collection. */
    fun title(o: JSONObject, images: Images, now: Long = System.currentTimeMillis(), fallbackKind: MediaKind? = null): RequestTitle? {
        val kind = kindOf(o.str("mediaType")) ?: fallbackKind ?: return null
        val tmdb = o.optInt("id", 0).takeIf { it > 0 } ?: return null
        val info = o.optJSONObject("mediaInfo")
        val (progress, _) = download(info, false, now)
        val name = (if (kind == MediaKind.SERIES) o.str("name") else o.str("title")) ?: o.str("title") ?: o.str("name") ?: return null
        val date = if (kind == MediaKind.SERIES) o.str("firstAirDate") else o.str("releaseDate")
        return RequestTitle(
            kind = kind,
            tmdbId = tmdb,
            title = name,
            year = date?.take(4)?.toIntOrNull() ?: 0,
            overview = o.str("overview"),
            poster = o.str("posterPath")?.let { images.poster(it) },
            backdrop = o.str("backdropPath")?.let { images.backdrop(it) },
            status = availability(info?.optInt("status", 1) ?: 1),
            status4k = availability(info?.optInt("status4k", 1) ?: 1),
            progress = progress,
            libraryId = info.str("jellyfinMediaId"),
        )
    }

    /** `{results: [...]}` of search and discover: the films and series (people and collections left out). */
    fun titles(o: JSONObject, images: Images, now: Long = System.currentTimeMillis(), kind: MediaKind? = null): List<RequestTitle> =
        (o.optJSONArray("results") ?: JSONArray()).objects().mapNotNull { title(it, images, now, kind) }

    /**
     * `/movie/{id}` or `/tv/{id}`: the title, its seasons (season 0, the specials, left out) with the library's state of
     * each from `mediaInfo.seasons`, and the server's settings ([can4k], [partial]).
     */
    fun details(o: JSONObject, kind: MediaKind, images: Images, can4k: Boolean, partial: Boolean, now: Long = System.currentTimeMillis()): RequestDetails? {
        val t = title(o, images, now, kind) ?: return null
        val info = o.optJSONObject("mediaInfo")
        val states = HashMap<Int, Int>()
        info?.optJSONArray("seasons")?.objects()?.forEach { s -> states[s.optInt("seasonNumber", -1)] = s.optInt("status", 1) }
        val seasons = if (kind != MediaKind.SERIES) emptyList() else (o.optJSONArray("seasons") ?: JSONArray()).objects()
            .filter { it.optInt("seasonNumber", 0) > 0 }
            .map { s ->
                val n = s.optInt("seasonNumber")
                RequestSeason(n, s.optInt("episodeCount", 0), availability(states[n] ?: 1), day(s.str("airDate")))
            }
        return RequestDetails(t, seasons, can4k, partial, info?.optInt("id", 0) ?: 0)
    }

    /** A video Seerr names for a title (TMDB's, YouTube only): its YouTube [key], a [trailer] or else a teaser. */
    class Video(val key: String, val trailer: Boolean) {
        val url: String get() = YOUTUBE + key
    }

    /** A title's videos as one answer lists them, and the title's original language (ISO 639-1, null unknown). */
    class Videos(val list: List<Video>, val original: String?)

    const val YOUTUBE = "https://www.youtube.com/watch?v="

    /**
     * `relatedVideos` of `/movie/{id}` or `/tv/{id}` (Seerr's `mapVideos`: site, key, name, size, type, url from TMDB's
     * `videos`, without TMDB's language or `official`): the YouTube trailers and teasers in the answer's order, and
     * `originalLanguage`.
     */
    fun videos(o: JSONObject): Videos {
        val list = (o.optJSONArray("relatedVideos") ?: JSONArray()).objects().mapNotNull { v ->
            val key = v.str("key")?.takeIf { it.matches(VIDEO_KEY) } ?: return@mapNotNull null
            if (v.str("site") != "YouTube") return@mapNotNull null
            when (v.str("type")) {
                "Trailer" -> Video(key, true)
                "Teaser" -> Video(key, false)
                else -> null
            }
        }
        return Videos(list, o.str("originalLanguage")?.lowercase())
    }

    /**
     * The trailer to show (owner 2026-12-05: „vorzugsweise den Trailer auf die Anzeigesprache, Fallback die
     * Originalsprache bzw. Englisch“): [first] is the answer asked in the [display] language; [fetch] asks the title's
     * videos in another language (only when needed). Seerr asks TMDB for the answer's language only and, since v3.3,
     * adds English trailers to an answer that has no trailer of its own — so an answer's teasers are its language's,
     * its trailers are either all its language's or all English: they are the language's own unless English lists them
     * too, which is asked only when it matters (a teaser of the language or another language before English waits).
     * In each language a trailer comes before a teaser; null: none at all.
     */
    fun trailer(display: String, first: Videos, fetch: (String) -> List<Video>): Video? {
        var english: List<Video>? = if (display == "en") first.list else null
        fun english(): List<Video> = english ?: fetch("en").also { english = it }
        val original = first.original?.takeIf { it.isNotEmpty() && it != display && it != "en" }
        fun own(lang: String, list: List<Video>, englishNext: Boolean): Video? {
            val trailers = list.filter { it.trailer }
            val teasers = list.filter { !it.trailer }
            if (lang == "en") return trailers.firstOrNull() ?: teasers.firstOrNull()
            if (trailers.isNotEmpty()) {
                if (englishNext && teasers.isEmpty()) return trailers.first()
                val en = english().mapTo(HashSet()) { it.key }
                if (trailers.none { it.key in en }) return trailers.first()
            }
            return teasers.firstOrNull()
        }
        own(display, first.list, englishNext = original == null)?.let { return it }
        if (original != null) own(original, fetch(original), englishNext = true)?.let { return it }
        val en = english()
        return en.firstOrNull { it.trailer } ?: en.firstOrNull()
    }

    /** A YouTube video's id (11 characters today; anything that is safe in the address). */
    private val VIDEO_KEY = Regex("[A-Za-z0-9_-]{1,64}")

    /**
     * One request of `/request` ([titleOf]: the title of its media, which a request does not carry; [now] for the
     * download's minutes; [me] the person's Seerr user number, 0 unknown: who asked and whether it is theirs;
     * [available]: it is known to be in the library ([requestAvailable]), with the time it got there).
     */
    fun request(o: JSONObject, now: Long, titleOf: (MediaKind, Int) -> RequestTitle?, me: Int = 0, available: Boolean = false): MediaRequest? {
        val media = o.optJSONObject("media") ?: return null
        val kind = kindOf(media.str("mediaType") ?: o.str("type")) ?: return null
        val tmdb = media.optInt("tmdbId", 0).takeIf { it > 0 } ?: return null
        val is4k = o.optBoolean("is4k", false)
        val (progress, minutes) = download(media, is4k, now)
        val status = if (available) Availability.AVAILABLE else availability(media.optInt(if (is4k) "status4k" else "status", 1))
        val title = titleOf(kind, tmdb) ?: RequestTitle(kind, tmdb, "#$tmdb")
        val by = o.optJSONObject("requestedBy")
        val withStatus = RequestTitle(title.kind, title.tmdbId, title.title, title.year, title.overview, title.poster, title.backdrop,
            status, title.status4k, progress, media.str("jellyfinMediaId") ?: title.libraryId)
        return MediaRequest(
            id = o.optInt("id", 0),
            title = withStatus,
            seasons = (o.optJSONArray("seasons") ?: JSONArray()).objects().map { it.optInt("seasonNumber", 0) }.filter { it > 0 }.sorted(),
            is4k = is4k,
            requestedAt = isoMillis(o.str("createdAt")) ?: 0L,
            state = state(o.optInt("status", 1)),
            progress = progress,
            minutesLeft = minutes,
            availableAt = when {
                available -> availableAt(o)
                status == Availability.AVAILABLE -> isoMillis(media.str("mediaAddedAt")) ?: isoMillis(media.str("updatedAt")) ?: 0L
                else -> 0L
            },
            requestedBy = by.str("displayName") ?: by.str("jellyfinUsername") ?: by.str("username") ?: "",
            requesterAccount = by.str("jellyfinUserId")?.replace("-", "")?.lowercase().orEmpty(),
            mine = me <= 0 || by == null || by.optInt("id", 0) == me,
        )
    }

    /** The asked-for seasons of request [o] (empty: a film, or a series asked for whole). */
    private fun askedSeasons(o: JSONObject): List<Int> =
        (o.optJSONArray("seasons") ?: JSONArray()).objects().map { it.optInt("seasonNumber", 0) }.filter { it > 0 }

    /**
     * Whether request [o] is in the library now: Seerr marked it completed (v3: when its media became available), its
     * media is available (in 4K for a 4K request), or every season it asked for is.
     */
    fun requestAvailable(o: JSONObject): Boolean {
        val media = o.optJSONObject("media") ?: return false
        if (o.optInt("status", 1) == 5) return true
        val key = if (o.optBoolean("is4k", false)) "status4k" else "status"
        if (media.optInt(key, 1) == 5) return true
        val asked = askedSeasons(o)
        if (asked.isEmpty()) return false
        val have = HashMap<Int, Int>()
        media.optJSONArray("seasons")?.objects()?.forEach { have[it.optInt("seasonNumber", -1)] = it.optInt(key, 1) }
        return asked.all { have[it] == 5 }
    }

    /**
     * When request [o] got into the library: the latest change of its asked-for seasons, else its media's
     * `mediaAddedAt` (or last change); 0 unknown.
     */
    fun availableAt(o: JSONObject): Long {
        val media = o.optJSONObject("media") ?: return 0L
        val asked = askedSeasons(o).toSet()
        if (asked.isNotEmpty()) {
            val latest = media.optJSONArray("seasons")?.objects().orEmpty()
                .filter { it.optInt("seasonNumber", -1) in asked }.mapNotNull { isoMillis(it.str("updatedAt")) }.maxOrNull()
            if (latest != null) return latest
        }
        return isoMillis(media.str("mediaAddedAt")) ?: isoMillis(media.str("updatedAt")) ?: isoMillis(o.str("updatedAt")) ?: 0L
    }

    /**
     * Seerr's permission bits that show everyone's requests (server/lib/permissions.ts): ADMIN 2, MANAGE_REQUESTS 16,
     * REQUEST_VIEW 16384.
     */
    fun seesAll(permissions: Long): Boolean = permissions and (2L or 16L or 16384L) != 0L

    /** One issue of `/issue` (status 1 open, 2 resolved). */
    fun issue(o: JSONObject, titleOf: (MediaKind, Int) -> RequestTitle?): MediaIssue? {
        val media = o.optJSONObject("media") ?: return null
        val kind = kindOf(media.str("mediaType")) ?: return null
        val tmdb = media.optInt("tmdbId", 0).takeIf { it > 0 } ?: return null
        return MediaIssue(
            id = o.optInt("id", 0),
            title = titleOf(kind, tmdb) ?: RequestTitle(kind, tmdb, "#$tmdb"),
            kind = issueKind(o.optInt("issueType", 4)),
            season = o.optInt("problemSeason", 0),
            episode = o.optInt("problemEpisode", 0),
            createdAt = isoMillis(o.str("createdAt")) ?: 0L,
            open = o.optInt("status", 1) != 2,
        )
    }

    /** "2026-01-14" as ms at midnight UTC; 0 for none. */
    fun day(s: String?): Long = s?.takeIf { it.length >= 10 }?.let { isoMillis(it.take(10) + "T00:00:00Z") } ?: 0L

    /** The session cookie in a `Set-Cookie` header (the connection joins several with ", "). */
    fun sessionCookie(setCookie: String?): String? =
        setCookie?.let { Regex("connect\\.sid=([^;,\\s]+)").find(it)?.groupValues?.get(1) }

    /** Picture addresses: Seerr's own image cache when it keeps one ([proxy]), else TMDB's. */
    class Images(private val base: String, private val proxy: Boolean) {
        fun poster(path: String) = url("w342", path)
        fun backdrop(path: String) = url("w1280", path)
        private fun url(size: String, path: String): String? {
            if (!path.startsWith("/") || path.startsWith("//") || path.contains("..") || path.contains("://")) return null
            return if (proxy) "$base/imageproxy/tmdb/t/p/$size$path" else "https://image.tmdb.org/t/p/$size$path"
        }
    }
}
