package ch.pburkhalter.navitv.ui.pages

import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.t
import java.text.DecimalFormatSymbols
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
}
