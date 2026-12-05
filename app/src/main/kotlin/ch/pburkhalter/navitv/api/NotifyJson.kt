package ch.pburkhalter.navitv.api

import ch.pburkhalter.navitv.content.Notifications
import ch.pburkhalter.navitv.content.NotifyEntry
import ch.pburkhalter.navitv.content.NotifyText
import ch.pburkhalter.navitv.content.ProblemKind
import ch.pburkhalter.navitv.content.ServiceProblem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.t
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId

/**
 * The bell's answer (docs/api.md → Notifications): the profile, what the dot counts, the filter the TV shows, the
 * problems (first: they are current) and every requested title now in the library, the newest first; each with its
 * `text` in the box's UI language (a voice assistant says it). Main thread ([NotifyText] reads the clock).
 */
internal object NotifyJson {
    fun of(s: Notifications.Snapshot, names: (String) -> String?, zone: ZoneId = ZoneId.systemDefault()): JSONObject = JSONObject()
        .put("profile", s.profile)
        .put("unread", s.unread)
        .put("filter", s.filter.id)
        .put("seesAll", s.seesAll)
        .put("problems", JSONArray().apply { for (p in s.problems) put(problem(p, zone)) })
        .put("available", JSONArray().apply { for (e in s.all) put(entry(e, names, zone)) })
        .apply { s.update?.let { u -> put("update", JSONObject().put("version", u.version).put("text", t("notify.update", u.version))) } }

    fun problem(p: ServiceProblem, zone: ZoneId): JSONObject = JSONObject()
        .put("id", p.id)
        .put("kind", p.kind.id)
        .put("service", p.service)
        .put("area", p.area)
        .put("text", NotifyText.title(p))
        .put("since", LibraryJson.date(p.since, zone))
        .put("action", if (p.kind == ProblemKind.LOGIN && p.setupRoute != null) "setup" else "retry")

    fun entry(e: NotifyEntry, names: (String) -> String?, zone: ZoneId): JSONObject = JSONObject()
        .put("requestId", e.requestId)
        .put("kind", if (e.kind == MediaKind.SERIES) "series" else "movie")
        .put("tmdbId", e.tmdbId)
        .put("title", e.title)
        .put("seasons", JSONArray(e.seasons))
        .put("text", NotifyText.title(e))
        .put("itemId", e.libraryId ?: JSONObject.NULL)
        .put("requestedBy", if (e.mine) JSONObject.NULL else (names(e.requesterAccount) ?: e.requestedBy.ifEmpty { null } ?: JSONObject.NULL))
        .put("mine", e.mine)
        .put("at", LibraryJson.date(e.at, zone))
        .put("read", e.read)
}
