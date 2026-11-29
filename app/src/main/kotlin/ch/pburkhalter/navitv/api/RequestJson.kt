package ch.pburkhalter.navitv.api

import ch.pburkhalter.navitv.content.RequestsRepo
import ch.pburkhalter.navitv.core.MediaIssue
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaRequest
import ch.pburkhalter.navitv.core.RequestTitle
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * The requests' answers (H2, docs/api.md → Requests): flat like the library's ([LibraryJson]), no pictures; a title by
 * its kind and TMDB number (what `POST /requests` takes), the library's itemId when it has the title. Pure (JVM-tested).
 */
internal object RequestJson {
    fun title(t: RequestTitle): JSONObject = JSONObject()
        .put("kind", if (t.kind == MediaKind.SERIES) "series" else "movie")
        .put("tmdbId", t.tmdbId)
        .put("title", t.title)
        .put("year", if (t.year > 0) t.year else JSONObject.NULL)
        .put("status", t.status.name.lowercase())
        .put("progressPercent", percent(t.progress))
        .put("itemId", t.libraryId ?: JSONObject.NULL)

    fun request(r: MediaRequest, zone: ZoneId): JSONObject = JSONObject()
        .put("id", r.id)
        .put("title", title(r.title))
        .put("seasons", JSONArray(r.seasons))
        .put("is4k", r.is4k)
        .put("state", r.state.name.lowercase())
        .put("running", RequestsRepo.running(r))
        .put("progressPercent", percent(r.progress))
        .put("minutesLeft", if (r.minutesLeft >= 0) r.minutesLeft else JSONObject.NULL)
        .put("requestedAt", LibraryJson.date(r.requestedAt, zone))
        .put("availableAt", LibraryJson.date(r.availableAt, zone))

    fun issue(i: MediaIssue, zone: ZoneId): JSONObject = JSONObject()
        .put("id", i.id)
        .put("title", title(i.title))
        .put("kind", i.kind.name.lowercase())
        .put("season", if (i.season > 0) i.season else JSONObject.NULL)
        .put("episode", if (i.episode > 0) i.episode else JSONObject.NULL)
        .put("open", i.open)
        .put("createdAt", LibraryJson.date(i.createdAt, zone))

    /** `GET /requests`: `{requests, issues}`, the newest first. */
    fun mine(m: RequestsRepo.Mine, zone: ZoneId = ZoneId.systemDefault()): JSONObject = JSONObject()
        .put("requests", JSONArray().apply { for (r in m.requests) put(request(r, zone)) })
        .put("issues", JSONArray().apply { for (i in m.issues) put(issue(i, zone)) })

    private fun percent(p: Float): Any = if (p < 0f) JSONObject.NULL else (p.coerceIn(0f, 1f) * 100).roundToInt()
}
