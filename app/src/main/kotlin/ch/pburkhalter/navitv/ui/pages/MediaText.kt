package ch.pburkhalter.navitv.ui.pages

import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.SeriesStatus
import ch.pburkhalter.navitv.core.t
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import kotlin.math.roundToInt

/** The design's ways of writing media facts ("2025 · Drama · 2 Std. 36 Min.", "Staffel 2 · Folge 4 · 51 Min."). */
object MediaText {
    fun runtime(min: Int): String = when {
        min <= 0 -> ""
        min < 60 -> t("runtime.m", min)
        min % 60 == 0 -> t("runtime.h", min / 60)
        else -> t("runtime.hm", min / 60, min % 60)
    }

    /** A movie: year · first genre · running time (what is known). */
    fun movie(item: MediaItem, genres: List<String> = emptyList()): String =
        listOf(if (item.year > 0) item.year.toString() else "", genres.firstOrNull().orEmpty(), runtime(item.runtimeMinutes))
            .filter { it.isNotEmpty() }.joinToString(" · ")

    /** An episode: "Staffel 2 · Folge 4", with [minutes] its running time as well. */
    fun episode(item: MediaItem, minutes: Boolean = true): String {
        val parts = ArrayList<String>()
        if (item.seasonNumber > 0) parts += t("media.season", item.seasonNumber)
        if (item.episodeNumber > 0) parts += t("episode", item.episodeNumber)
        if (minutes) runtime(item.runtimeMinutes).takeIf { it.isNotEmpty() }?.let { parts += it }
        return parts.joinToString(" · ")
    }

    // ---- the overview views (design renderings 02–04) ----

    /** "1 h 48 min", "2 h 04 min", "47 min" (the overviews' lists and lines). */
    fun runtimeShort(min: Int): String = when {
        min <= 0 -> ""
        min < 60 -> t("runtime.short_m", min)
        else -> t("runtime.short_hm", min / 60, (min % 60).toString().padStart(2, '0'))
    }

    /** "3 Staffeln", "1 Staffel"; "" when unknown. */
    fun seasons(n: Int): String = when {
        n <= 0 -> ""
        n == 1 -> t("season_one")
        else -> t("seasons", n)
    }

    /** A series' seasons, else a movie's running time (the poster's line, the list's column). */
    fun length(item: MediaItem): String = if (item.kind == MediaKind.SERIES) seasons(item.seasonCount) else runtimeShort(item.runtimeMinutes)

    /** The poster's line: "2021 · 3 Staffeln", "2019 · 2 h 04 min". */
    fun posterLine(item: MediaItem): String = join(if (item.year > 0) item.year.toString() else "", length(item))

    /** "7,4" in the language's decimals; "" when unrated. */
    fun rating(r: Float): String {
        if (r <= 0f) return ""
        val tenths = (r * 10).roundToInt()
        return "${tenths / 10}${DecimalFormatSymbols.getInstance(I18n.locale).decimalSeparator}${tenths % 10}"
    }

    /** What is left of a started title: "noch 47 min" (a movie), "noch 3 Folgen" (a series). */
    fun remaining(item: MediaItem): String = when {
        item.kind == MediaKind.SERIES -> if (item.unplayedCount == 1) t("remaining_episode") else t("remaining_episodes", item.unplayedCount)
        item.remainingMinutes > 0 -> t("remaining", runtimeShort(item.remainingMinutes))
        else -> ""
    }

    /** The parts that are there, " · " between them. */
    fun join(vararg parts: String): String = parts.filter { it.isNotEmpty() }.joinToString(" · ")

    // ---- Ansehen phase 1 (owner 2026-11-29: drafts a1/a2, b, c1/c2, d1) ----

    /** "S2 · F4"; "" without numbers. */
    fun episodeCode(item: MediaItem): String =
        if (item.seasonNumber > 0 && item.episodeNumber > 0) t("media.episode_code", item.seasonNumber, item.episodeNumber) else ""

    /** An episode's card line: "S2 · F4 · Die verlorene Stadt". */
    fun episodeLine(item: MediaItem): String = join(episodeCode(item), item.name)

    /** What is left of a started movie or episode in the long form: "noch 42 Min.", "noch 1 Std. 12 Min."; "" when not started. */
    fun left(item: MediaItem): String = if (item.progress >= 0.01f && item.remainingMinutes > 0) t("remaining", runtime(item.remainingMinutes)) else ""

    /** A resume position as the player shows it: "39:10", "1:05:10". */
    fun clock(ms: Long): String {
        val s = ms / 1000
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "$h:${pad(m)}:${pad(sec)}" else "$m:${pad(sec)}"
    }

    private fun pad(v: Long) = if (v < 10) "0$v" else v.toString()

    /** Ratings that say nothing ("not rated"): shown as none. */
    private val UNRATED = setOf("nr", "not rated", "unrated", "ur", "n/a")
    /** An age as the rating boards write it: "CH-12", "FSK-16", "FSK 16", "DE-12", "12", "18+", "ab 12". */
    private val AGE = Regex("^(?:(?:fsk|fsf|ch|de|at|ab)[-\\s/]?)?(\\d{1,2})\\+?$", RegexOption.IGNORE_CASE)

    /**
     * An age rating in a calm form (owner 2026-11-29, E3): an age becomes „ab 12“ ("12+" in English), any other rating
     * stays as the library has it ("TV-MA", "PG-13"); "" for none or "not rated".
     */
    fun age(raw: String?): String {
        val r = raw?.trim().orEmpty()
        if (r.isEmpty() || r.lowercase() in UNRATED) return ""
        return AGE.matchEntire(r)?.let { t("media.age", it.groupValues[1].toInt()) } ?: r
    }

    /** A series' years: „2023–“ while it runs, „2019–2023“ when it ended, else the first year. */
    fun years(item: MediaItem): String = when {
        item.year <= 0 -> ""
        item.status == SeriesStatus.CONTINUING -> "${item.year}–"
        item.endYear > item.year -> "${item.year}–${item.endYear}"
        else -> item.year.toString()
    }

    /** A day as the badges write it: „14. Jan.“ ("Jan 14"). */
    fun day(ms: Long): String = try {
        SimpleDateFormat(t("format.day_month"), I18n.locale).format(Date(ms))
    } catch (e: IllegalArgumentException) { I18n.date(ms) }

    /** A movie's details line (c2): „2025 · ab 12 · 2 Std. 36 Min. · Drama“ (the ★ rating follows it, drawn). */
    fun movieLine(item: MediaItem, genres: List<String>): String =
        join(if (item.year > 0) item.year.toString() else "", age(item.ageRating), runtime(item.runtimeMinutes), genres.firstOrNull().orEmpty())

    /** A card of „Weil du … geschaut hast“ (a5): „Science-Fiction · 2 Staffeln“, „Drama · 2021“. */
    fun likeLine(item: MediaItem): String = join(item.genres.firstOrNull().orEmpty(),
        if (item.kind == MediaKind.SERIES) seasons(item.seasonCount) else if (item.year > 0) item.year.toString() else "")

    /**
     * A card of „Nochmals ansehen“ (a6): a series „alle 2 Staffeln gesehen“, a title watched more than once „zweimal
     * gesehen“, else when: „gesehen im Oktober“ this year, „gesehen 2025“ before.
     */
    fun watchedLine(item: MediaItem, now: Long = System.currentTimeMillis()): String = when {
        item.kind == MediaKind.SERIES && item.played && item.seasonCount > 1 -> t("media.all_seasons", item.seasonCount)
        item.kind == MediaKind.SERIES && item.played -> t("media.all_watched")
        item.playCount == 2 -> t("media.watched_twice")
        item.playCount > 2 -> t("media.watched_times", item.playCount)
        item.lastPlayedAt > 0 -> {
            val then = java.util.Calendar.getInstance().apply { timeInMillis = item.lastPlayedAt }
            val year = java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.YEAR)
            if (then.get(java.util.Calendar.YEAR) == year) t("media.watched_in", SimpleDateFormat("LLLL", I18n.locale).format(Date(item.lastPlayedAt)))
            else t("media.watched_year", then.get(java.util.Calendar.YEAR))
        }
        else -> ""
    }

    /** "5 Folgen", "1 Folge". */
    fun episodes(n: Int): String = if (n == 1) t("media.episode_one") else t("media.episodes", n)

    /** A season card's line: „5 Folgen · gesehen“, „5 Folgen · 2 ungesehen“. */
    fun seasonLine(episodeCount: Int, unplayed: Int): String = when {
        episodeCount <= 0 -> ""
        unplayed == 0 -> join(episodes(episodeCount), t("media.watched"))
        else -> join(episodes(episodeCount), t("media.unplayed", unplayed))
    }
}
