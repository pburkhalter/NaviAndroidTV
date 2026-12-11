package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaRequest
import org.json.JSONArray
import org.json.JSONObject

/*
 * The bell's data (owner 2026-12-04, docs/design/benachrichtigungen): what [Notifications] keeps per Navi profile and how
 * it changes. Plain objects and rules only (no Android, no service), so the JVM tests check them.
 */

/** The list's filter: the profile's own titles, or everyone's (only where the request login may see them). */
enum class NotifyFilter(val id: String) {
    MINE("mine"), ALL("all");

    companion object {
        fun of(id: String?): NotifyFilter = entries.firstOrNull { it.id == id } ?: MINE
    }
}

/**
 * A requested title that is in the library now („Jetzt verfügbar“): [requestId] the request service's number, the
 * title's [kind], TMDB number, name, [seasons] asked for (a series' part), [poster], the library's [libraryId] (null:
 * not known yet), who asked ([requestedBy], [requesterAccount], [mine]: the profile's own), [at] when Navi saw it there
 * (ms), [read] once the list was opened.
 */
class NotifyEntry(
    val requestId: Int,
    val kind: MediaKind,
    val tmdbId: Int,
    val title: String,
    val seasons: List<Int> = emptyList(),
    val poster: String? = null,
    val libraryId: String? = null,
    val requestedBy: String = "",
    val requesterAccount: String = "",
    val mine: Boolean = true,
    val at: Long = 0L,
    var read: Boolean = false,
)

/** What is wrong with a service: no answer at all, a login that ran out, the remote access cut off while signed in. */
enum class ProblemKind(val id: String) { UNREACHABLE("unreachable"), LOGIN("login"), DISCONNECTED("disconnected") }

/**
 * A problem of a configured service („Dienste“): [id] its plugin, [service] its name, [area] the part of Navi it serves
 * (UI words: „Zuhause“), [library] whether it is the media library (its own wording), [since] when Navi first saw it
 * (ms), [setupRoute] where „Einrichten ›“ leads (a login).
 */
class ServiceProblem(
    val id: String,
    val kind: ProblemKind,
    val service: String,
    val area: String,
    val since: Long,
    val setupRoute: String? = null,
    val library: Boolean = false,
)

/**
 * One profile's bell: [baselineAt] the first sync (0: none yet; what was available then is taken as known, no flood of
 * old titles), [baselineAll] everyone's requests taken as known too, [seen] the request numbers handled (an entry made,
 * or known at the baseline; cleared entries stay seen), [entries] („Jetzt verfügbar“), the chosen [filter], [readAt]
 * when the list was last opened (a problem since then is unread).
 */
class ProfileNotes {
    var baselineAt = 0L
    var baselineAll = false
    val seen = LinkedHashSet<Int>()
    val entries = ArrayList<NotifyEntry>()
    var filter = NotifyFilter.MINE
    var readAt = 0L
}

object NotifyModel {
    /** Entries are kept 30 days per profile (owner 2026-12-04). */
    const val KEEP_MS = 30L * 24 * 3600_000L
    const val MAX_ENTRIES = 100
    const val MAX_SEEN = 1000

    /**
     * The requests in the library now ([fetched], [everyone]: other people's among them) into [p] at [now]: the first
     * sync only notes them; later, each request not seen yet becomes an entry, dated when it got there (not before the
     * baseline, not after now). True when something changed.
     */
    fun merge(p: ProfileNotes, fetched: List<MediaRequest>, now: Long, everyone: Boolean): Boolean {
        if (p.baselineAt == 0L) {
            for (r in fetched) p.seen += r.id
            p.baselineAt = now
            p.baselineAll = everyone
            trimSeen(p)
            return true
        }
        var changed = false
        val quietOthers = everyone && !p.baselineAll
        for (r in fetched) {
            if (r.id in p.seen) continue
            p.seen += r.id
            changed = true
            if (quietOthers && !r.mine) continue
            p.entries += entryOf(r, dated(r.availableAt, p.baselineAt, now))
        }
        if (everyone && !p.baselineAll) { p.baselineAll = true; changed = true }
        trimSeen(p)
        return prune(p, now) || changed
    }

    /** [availableAt] within [baselineAt] … [now]; [now] when unknown. */
    fun dated(availableAt: Long, baselineAt: Long, now: Long): Long =
        if (availableAt <= 0L) now else maxOf(minOf(availableAt, now), minOf(baselineAt, now))

    fun entryOf(r: MediaRequest, at: Long): NotifyEntry = NotifyEntry(
        r.id, r.title.kind, r.title.tmdbId, r.title.title, if (r.title.kind == MediaKind.SERIES) r.seasons else emptyList(),
        r.title.poster, r.title.libraryId, r.requestedBy, r.requesterAccount, r.mine, at,
    )

    private fun trimSeen(p: ProfileNotes) {
        val over = p.seen.size - MAX_SEEN
        if (over <= 0) return
        val oldest = p.seen.iterator()
        repeat(over) { oldest.next(); oldest.remove() }
    }

    /** Entries older than [KEEP_MS] go, and beyond [MAX_ENTRIES] the oldest. True when any went. */
    fun prune(p: ProfileNotes, now: Long): Boolean {
        val before = p.entries.size
        p.entries.removeAll { now - it.at > KEEP_MS }
        if (p.entries.size > MAX_ENTRIES) {
            p.entries.sortByDescending { it.at }
            while (p.entries.size > MAX_ENTRIES) p.entries.removeAt(p.entries.lastIndex)
        }
        return p.entries.size != before
    }

    /**
     * The bell's mark: the unread titles the list shows — the profile's own, and other people's too while its filter
     * is „Alle“ and it [seesAll] (owner 2026-12-11: a list of others' titles showed nothing on the bell) — and problems
     * since the list was opened.
     */
    fun unread(p: ProfileNotes, problems: List<ServiceProblem>, seesAll: Boolean = false): Int =
        p.entries.count { !it.read && (it.mine || (seesAll && p.filter == NotifyFilter.ALL)) } + problems.count { it.since > p.readAt }

    /** The titles the list shows for [filter] (everyone's only when [seesAll]), the newest first. */
    fun shown(p: ProfileNotes, filter: NotifyFilter, seesAll: Boolean): List<NotifyEntry> =
        (if (filter == NotifyFilter.ALL && seesAll) p.entries else p.entries.filter { it.mine }).sortedByDescending { it.at }

    /** The list was opened at [now]: everything in it is read. */
    fun markRead(p: ProfileNotes, now: Long): Boolean {
        val changed = p.entries.any { !it.read } || p.readAt < now
        for (e in p.entries) e.read = true
        p.readAt = now
        return changed
    }

    /** „Alle löschen“: every title of the profile goes (they stay seen, so they never come back); problems stay. */
    fun clear(p: ProfileNotes): Int = p.entries.size.also { p.entries.clear() }

    // ---- the file (files/notifications.json) --------------------------------------------------------------------------

    fun toJson(profiles: Map<String, ProfileNotes>, problemSince: Map<String, Long>): JSONObject {
        val ps = JSONObject()
        for ((id, p) in profiles) ps.put(id, JSONObject()
            .put("baselineAt", p.baselineAt).put("baselineAll", p.baselineAll).put("readAt", p.readAt).put("filter", p.filter.id)
            .put("seen", JSONArray().apply { p.seen.forEach { put(it) } })
            .put("entries", JSONArray().apply { p.entries.forEach { put(entryJson(it)) } }))
        val since = JSONObject()
        for ((id, at) in problemSince) since.put(id, at)
        return JSONObject().put("v", 1).put("profiles", ps).put("problems", since)
    }

    private fun entryJson(e: NotifyEntry) = JSONObject().put("id", e.requestId).put("kind", if (e.kind == MediaKind.SERIES) "series" else "movie")
        .put("tmdbId", e.tmdbId).put("title", e.title).put("seasons", JSONArray(e.seasons)).put("poster", e.poster ?: JSONObject.NULL)
        .put("libraryId", e.libraryId ?: JSONObject.NULL).put("by", e.requestedBy).put("byAccount", e.requesterAccount)
        .put("mine", e.mine).put("at", e.at).put("read", e.read)

    /** The file's profiles and problem times; anything unreadable is left out (a bell starts afresh, never fails). */
    fun fromJson(o: JSONObject?, profiles: MutableMap<String, ProfileNotes>, problemSince: MutableMap<String, Long>) {
        o ?: return
        val ps = o.optJSONObject("profiles")
        ps?.keys()?.forEach { id ->
            val j = ps.optJSONObject(id) ?: return@forEach
            val p = ProfileNotes()
            p.baselineAt = j.optLong("baselineAt", 0L)
            p.baselineAll = j.optBoolean("baselineAll", false)
            p.readAt = j.optLong("readAt", 0L)
            p.filter = NotifyFilter.of(j.optString("filter"))
            j.optJSONArray("seen")?.let { a -> for (i in 0 until a.length()) p.seen += a.optInt(i) }
            j.optJSONArray("entries")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let(::entryOf)?.let { p.entries += it } }
            profiles[id] = p
        }
        val since = o.optJSONObject("problems")
        since?.keys()?.forEach { id -> since.optLong(id, 0L).takeIf { it > 0 }?.let { problemSince[id] = it } }
    }

    private fun entryOf(j: JSONObject): NotifyEntry? {
        val id = j.optInt("id", 0).takeIf { it != 0 } ?: return null
        val title = j.optString("title").ifEmpty { return null }
        fun opt(k: String) = if (j.isNull(k)) null else j.optString(k).ifEmpty { null }
        val seasons = j.optJSONArray("seasons")?.let { a -> (0 until a.length()).map { a.optInt(it) }.filter { it > 0 } }.orEmpty()
        return NotifyEntry(id, if (j.optString("kind") == "series") MediaKind.SERIES else MediaKind.MOVIE, j.optInt("tmdbId", 0), title,
            seasons, opt("poster"), opt("libraryId"), j.optString("by"), j.optString("byAccount"), j.optBoolean("mine", true),
            j.optLong("at", 0L), j.optBoolean("read", false))
    }
}
