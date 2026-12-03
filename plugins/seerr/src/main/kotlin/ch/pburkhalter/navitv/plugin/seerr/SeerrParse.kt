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
    fun titles(o: JSONObject, images: Images, now: Long = System.currentTimeMillis(), fallbackKind: MediaKind? = null): List<RequestTitle> =
        (o.optJSONArray("results") ?: JSONArray()).objects().mapNotNull { title(it, images, now, fallbackKind) }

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

    /**
     * One request of `/request` ([titleOf]: the title of its media, which a request does not carry; [now] for the
     * download's minutes).
     */
    fun request(o: JSONObject, now: Long, titleOf: (MediaKind, Int) -> RequestTitle?): MediaRequest? {
        val media = o.optJSONObject("media") ?: return null
        val kind = kindOf(media.str("mediaType") ?: o.str("type")) ?: return null
        val tmdb = media.optInt("tmdbId", 0).takeIf { it > 0 } ?: return null
        val is4k = o.optBoolean("is4k", false)
        val (progress, minutes) = download(media, is4k, now)
        val status = availability(media.optInt(if (is4k) "status4k" else "status", 1))
        val title = titleOf(kind, tmdb) ?: RequestTitle(kind, tmdb, "#$tmdb")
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
            availableAt = if (status == Availability.AVAILABLE) isoMillis(media.str("mediaAddedAt")) ?: isoMillis(media.str("updatedAt")) ?: 0L else 0L,
        )
    }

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
