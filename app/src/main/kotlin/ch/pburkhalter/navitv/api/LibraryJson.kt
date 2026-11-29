package ch.pburkhalter.navitv.api

import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.MediaDetails
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaPage
import ch.pburkhalter.navitv.core.SeriesStatus
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * The library tools' answers (docs/api.md → Library), for agents and the small language model of a voice assistant:
 * flat, no pictures, ids to play or show, and the facts a wish asks about (watched, started, episodes not watched,
 * when last played). Unknown values are `null`. Dates are ISO 8601 in the box's time zone ("2026-11-23T21:15:00+01:00"),
 * so "yesterday" needs no conversion. Pure (JVM-tested).
 */
internal object LibraryJson {
    /** A list's overviews are cut to this many characters (whole words, "…"); the details carry the whole text. */
    const val OVERVIEW = 200

    private val SPACES = Regex("\\s+")

    /** `GET /library`: `{total, items}`. */
    fun page(p: MediaPage, zone: ZoneId = ZoneId.systemDefault()): JSONObject = JSONObject().put("total", p.total)
        .put("items", JSONArray().apply { for (i in p.items) put(item(i, zone, OVERVIEW)) })

    /** `GET /library/genres`: `{genres: [{id, name}]}`. */
    fun genres(list: List<Genre>): JSONObject =
        JSONObject().put("genres", JSONArray().apply { for (g in list) put(JSONObject().put("id", g.id).put("name", g.name)) })

    /** `GET /library/continue`: the "Weiterschauen" list; a movie has no series, season or episode. */
    fun continueList(list: List<MediaItem>, zone: ZoneId = ZoneId.systemDefault()): JSONArray = JSONArray().apply {
        for (i in list) {
            val o = JSONObject().put("itemId", i.id).put("kind", kind(i.kind)).put("title", i.name)
            episodeFacts(o, i, always = true)
            put(o.put("progressPercent", percent(i) ?: JSONObject.NULL).put("lastPlayed", date(i.lastPlayedAt, zone)))
        }
    }

    /**
     * `GET /library/item/<id>`: [item]'s facts with the whole overview; a series also its seasons (with `played`), its
     * status and last year, [nextUp] (the episode `/play` plays for it) and `upcoming` (its next episode not aired yet,
     * with its date); others `null` there. No `lastPlayed`: a series' details do not know it (the library search does).
     */
    fun details(d: MediaDetails, nextUp: MediaItem?, zone: ZoneId = ZoneId.systemDefault()): JSONObject {
        val i = d.item
        val o = item(i, zone, overviewMax = null)
        o.remove("lastPlayed")
        if (d.genres.isNotEmpty()) o.put("genres", JSONArray(d.genres))
        val series = i.kind == MediaKind.SERIES
        o.put("seasons", if (!series) JSONObject.NULL else JSONArray().apply {
            for (s in d.seasons) {
                val counted = s.episodeCount > 0
                put(JSONObject().put("id", s.id).put("number", s.number)
                    .put("episodeCount", if (counted) s.episodeCount else JSONObject.NULL)
                    .put("unplayed", if (counted) s.unplayedCount else JSONObject.NULL)
                    .put("played", if (counted) s.played else JSONObject.NULL))
            }
        })
        o.put("status", when (i.status) {
            SeriesStatus.CONTINUING -> "continuing"
            SeriesStatus.ENDED -> "ended"
            SeriesStatus.UNKNOWN -> JSONObject.NULL
        }.takeIf { series } ?: JSONObject.NULL)
        o.put("endYear", i.endYear.takeIf { series && it > 0 } ?: JSONObject.NULL)
        o.put("nextUp", nextUp?.takeIf { series }?.let { n -> episodeRef(n) } ?: JSONObject.NULL)
        o.put("upcoming", d.upcoming?.takeIf { series }?.let { u -> episodeRef(u).put("date", date(u.premiereAt, zone)) } ?: JSONObject.NULL)
        // Phase 2 (E2, E4, E5, E6): the first of the cast, the collection it is part of, its extras and trailers.
        o.put("cast", JSONArray().apply {
            for (p in d.people.take(CAST)) put(JSONObject().put("personId", p.id).put("name", p.name)
                .put("role", p.role?.takeIf { it.isNotEmpty() } ?: JSONObject.NULL).put("kind", p.kind.name.lowercase()))
        })
        o.put("collection", d.collection?.let { c -> JSONObject().put("id", c.id).put("name", c.name).put("part", c.index).put("of", c.count) }
            ?: JSONObject.NULL)
        o.put("extras", d.extras.size)
        o.put("trailer", when {
            d.trailers.isNotEmpty() -> "local"
            d.trailerUrls.isNotEmpty() -> "web"
            else -> JSONObject.NULL
        })
        return o
    }

    /** The cast a details answer names (the rest is on the person's and the title's pages). */
    const val CAST = 10

    /** An episode named by its id, numbers and title (a series' next-up or upcoming episode). */
    private fun episodeRef(n: MediaItem): JSONObject = JSONObject().put("itemId", n.id)
        .put("season", n.seasonNumber.takeIf { it > 0 } ?: JSONObject.NULL)
        .put("episode", n.episodeNumber.takeIf { it > 0 } ?: JSONObject.NULL).put("title", n.name)

    /** One title; [overviewMax] null = the whole overview. An episode also names its series, season and episode. */
    fun item(i: MediaItem, zone: ZoneId, overviewMax: Int?): JSONObject {
        val o = JSONObject().put("itemId", i.id).put("kind", kind(i.kind)).put("title", i.name)
        episodeFacts(o, i, always = false)
        val overview = i.overview?.trim()?.ifEmpty { null }
        return o.put("year", i.year.takeIf { it > 0 } ?: JSONObject.NULL)
            .put("genres", JSONArray(i.genres))
            .put("rating", if (i.rating > 0f) (i.rating * 10f).roundToInt() / 10.0 else JSONObject.NULL)
            .put("runtimeMinutes", i.runtimeMinutes.takeIf { it > 0 } ?: JSONObject.NULL)
            .put("overview", overview?.let { if (overviewMax == null) it else cut(it, overviewMax) } ?: JSONObject.NULL)
            .put("ageRating", i.ageRating?.trim()?.ifEmpty { null } ?: JSONObject.NULL)
            .put("played", i.played)
            .put("favorite", i.favorite)
            .put("progressPercent", percent(i) ?: JSONObject.NULL)
            .put("remainingMinutes", i.remainingMinutes.takeIf { it > 0 && percent(i) != null && i.kind != MediaKind.SERIES } ?: JSONObject.NULL)
            .put("unplayedEpisodes", if (i.kind == MediaKind.SERIES) i.unplayedCount else JSONObject.NULL)
            .put("lastPlayed", date(i.lastPlayedAt, zone))
    }

    /** `POST /library/item/<id>/played|favorite`: what is now so, `{ok, itemId, title, <key>: value}`. */
    fun changed(i: MediaItem, key: String, value: Boolean): JSONObject =
        JSONObject().put("ok", true).put("itemId", i.id).put("title", i.name).put(key, value)

    /** series, season, episode: for an episode; [always] also for the others (as `null`). */
    private fun episodeFacts(o: JSONObject, i: MediaItem, always: Boolean) {
        val episode = i.kind == MediaKind.EPISODE
        if (!episode && !always) return
        o.put("series", i.seriesName?.takeIf { episode } ?: JSONObject.NULL)
            .put("season", i.seasonNumber.takeIf { episode && it > 0 } ?: JSONObject.NULL)
            .put("episode", i.episodeNumber.takeIf { episode && it > 0 } ?: JSONObject.NULL)
    }

    fun kind(k: MediaKind): String = k.name.lowercase()

    /** How far it is watched (a series: its episodes), 0–100; null = not started (or watched and reset). */
    private fun percent(i: MediaItem): Int? = if (i.progress > 0f) (i.progress * 100f).roundToInt().coerceIn(0, 100) else null

    /** ISO 8601 with the zone's offset, to the second; `null` for 0 (never or unknown). */
    fun date(ms: Long, zone: ZoneId): Any = if (ms <= 0L) JSONObject.NULL else
        OffsetDateTime.ofInstant(Instant.ofEpochMilli(ms), zone).truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    /** [s] on one line, at most [max] characters: cut after a whole word with "…". */
    fun cut(s: String, max: Int): String {
        val t = s.replace(SPACES, " ").trim()
        if (t.length <= max) return t
        var head = t.substring(0, max - 1)
        val space = head.lastIndexOf(' ')
        if (space > max / 2) head = head.substring(0, space)
        if (head.isNotEmpty() && Character.isHighSurrogate(head.last())) head = head.dropLast(1)
        return head.trimEnd(' ', ',', ';', ':', '-', '–') + "…"
    }
}
