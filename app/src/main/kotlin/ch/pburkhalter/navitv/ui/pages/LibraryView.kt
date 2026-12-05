package ch.pburkhalter.navitv.ui.pages

import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaFact
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSort
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.CoverSize

/**
 * How one library's overview grids look (Alle, a genre's titles, Liste; docs/design.md → Overview views): the view
 * ([look]), its [size], the sort and the filters. Kept per library (config `watch.views.<key>`, key "movies" or
 * "series"), so Filme and Serien each keep theirs. Pure (JVM-tested): its JSON, its query, the geometry of each view.
 */
data class LibraryView(
    val look: Look = Look.POSTER,
    val size: Size = Size.MEDIUM,
    val sort: MediaSort = MediaSort.NAME,
    val reversed: Boolean = false,
    val unplayed: Boolean = false,
    val favorites: Boolean = false,
    val resumable: Boolean = false,
    /** A genre as a filter (its id and the name the chip shows); a genre's own page has its genre instead. */
    val genreId: String? = null,
    val genreName: String = "",
    /** Released in this year; 0 = any. */
    val year: Int = 0,
    /** F1 (owner 2026-11-29): 4K only, only with subtitles. */
    val uhd: Boolean = false,
    val subtitles: Boolean = false,
    /** A sound track in this language (ISO 639-2/B as libraries name it: "ger"); null = any. */
    val audio: String? = null,
    /** Only titles rated for this age or younger („bis 12“); -1 = any. */
    val ageMax: Int = -1,
    /** A studio (series: a network) as a filter, its id and the name the row shows. */
    val studioId: String? = null,
    val studioName: String = "",
    val selectionInfo: Boolean = true,
    /**
     * The genres as a row of tabs under the header (owner 2026-12-05, Fokus: „Genres · Als Leiste“), choosing [genreId]
     * there; false: the panel's „Genre“ row chooses it (the default).
     */
    val genreRow: Boolean = false,
    /**
     * Where Fokus's A–Z bar stands while sorted by name (owner 2026-12-05: „über das Einstellungsmenü ein- und
     * ausschaltbar“), [BarSide.RIGHT] the default; [BarSide.OFF] the grid takes the whole width.
     */
    val letters: BarSide = BarSide.RIGHT,
) {
    /** Breitbild (16:10 cards), Poster (2:3 with two lines under them), Liste (one row each), Kompakt (posters only). */
    enum class Look(val id: String) { WIDE("wide"), POSTER("poster"), LIST("list"), COMPACT("compact") }

    enum class Size(val id: String) { LARGE("large"), MEDIUM("medium"), SMALL("small") }

    /**
     * The A–Z bar's place beside the grid. A bar at the left is one more entry, `LEFT("left", atLeft = true)`: [fit]
     * places it already (the panel then names the sides).
     */
    enum class BarSide(val id: String, val shown: Boolean = true, val atLeft: Boolean = false) { RIGHT("right"), OFF("off", shown = false) }

    /**
     * The filters that are on, as the toolbar counts them: on a genre's page ([genrePage]) its genre is no filter, on
     * Liste ([listPage]) the favourites are none.
     */
    fun filterCount(genrePage: Boolean, listPage: Boolean): Int =
        listOf(unplayed, favorites && !listPage, resumable, genreId != null && !genrePage, year > 0, uhd, subtitles,
            audio != null, ageMax >= 0, studioId != null).count { it }

    /** Without any filter (the empty result's „Filter zurücksetzen“, the panel's „Zurücksetzen“). */
    fun unfiltered() = copy(unplayed = false, favorites = false, resumable = false, genreId = null, genreName = "", year = 0,
        uhd = false, subtitles = false, audio = null, ageMax = -1, studioId = null, studioName = "")

    /**
     * The query for [kind]'s titles in this look, from [start]: [genre] the page's own genre (else the filter's),
     * [list] Liste (the favourites); [ratings] the library's age ratings (for [ageMax]: those up to it).
     */
    fun query(kind: MediaKind, start: Int, limit: Int, genre: String? = null, list: Boolean = false,
              ratings: List<String> = emptyList()): MediaQuery =
        MediaQuery(kind, sort, genre ?: genreId, favorites || list, start, limit, reversed, unplayed, resumable, year,
            facts = facts(look, kind), image = image(look), studio = studioId, uhd = uhd, subtitles = subtitles,
            audioLanguage = audio, ageRatings = if (ageMax < 0) null else upTo(ratings, ageMax))

    fun toJson(): JSONObject = JSONObject()
        .put("view", look.id).put("size", size.id).put("sort", sort.name.lowercase()).put("reverse", reversed)
        .put("filters", JSONArray().apply {
            if (unplayed) put(UNPLAYED)
            if (favorites) put(FAVORITES)
            if (resumable) put(RESUMABLE)
            if (uhd) put(UHD)
            if (subtitles) put(SUBTITLES)
        })
        .apply {
            genreId?.let { put("genre", JSONObject().put("id", it).put("name", genreName)) }
            if (!selectionInfo) put("selectionInfo", false)
            if (genreRow) put("genres", "row")
            if (letters != BarSide.RIGHT) put("letters", letters.id)
            if (year > 0) put("year", year)
            audio?.let { put("audio", it) }
            if (ageMax >= 0) put("age", ageMax)
            studioId?.let { put("studio", JSONObject().put("id", it).put("name", studioName)) }
        }

    /** One view's grid in screen px (see [shape]). */
    class Shape(
        val columns: Int,
        val cellW: Float,
        /** A cell's height: a poster's picture and its two lines. */
        val cellH: Float,
        /** A cell's picture height (a poster 2:3; else the cell). */
        val pictureH: Float,
        val gapX: Float,
        val pitch: Float,
        /** The first row's top. */
        val top: Float,
        /** The grid's width from the margin. */
        val width: Float,
        /** [CONTENT_BOTTOM] in screen px. */
        private val bottom: Float,
    ) {
        /** Rows that fit whole above the content's bottom line (the panel's „9 Zeilen sichtbar“). */
        val wholeRows: Int get() = max(1, ((bottom - top - cellH) / pitch).toInt() + 1)
    }

    /** Where an overview's grid and its A–Z bar go ([fit]): the grid's left edge and width, a cell's width, the gap. */
    data class GridFit(val x: Float, val width: Float, val cellW: Float, val gapX: Float, val barX: Float)

    companion object {
        const val UNPLAYED = "unplayed"
        const val FAVORITES = "favorites"
        const val RESUMABLE = "resumable"
        const val UHD = "uhd"
        const val SUBTITLES = "subtitles"
        /** The sound languages the filter offers (ISO 639-2/B, as libraries name them), in this order. */
        val AUDIO = listOf("ger", "eng", "fre", "ita", "spa", "jpn")
        /** A title this new is „Neu“ (design 02–04: a badge, a dot). */
        const val NEW_MS = 14 * 24 * 3600_000L

        /** The defaults (Poster, Mittel, Name A–Z, no filter) with what [o] sets; unknown values keep the default. */
        fun from(o: JSONObject?): LibraryView {
            o ?: return LibraryView()
            val f = o.optJSONArray("filters")
            val on = HashSet<String>()
            if (f != null) for (i in 0 until f.length()) on += f.optString(i)
            val g = o.optJSONObject("genre")
            val st = o.optJSONObject("studio")
            return LibraryView(
                look = Look.entries.firstOrNull { it.id == o.optString("view") } ?: Look.POSTER,
                size = Size.entries.firstOrNull { it.id == o.optString("size") } ?: Size.MEDIUM,
                sort = MediaSort.entries.firstOrNull { it.name.equals(o.optString("sort"), ignoreCase = true) } ?: MediaSort.NAME,
                reversed = o.optBoolean("reverse", false),
                unplayed = UNPLAYED in on,
                favorites = FAVORITES in on,
                resumable = RESUMABLE in on,
                genreId = g?.optString("id")?.ifEmpty { null },
                genreName = g?.optString("name").orEmpty(),
                year = o.optInt("year", 0).coerceAtLeast(0),
                uhd = UHD in on,
                subtitles = SUBTITLES in on,
                audio = o.optString("audio").takeIf { it in AUDIO },
                ageMax = o.optInt("age", -1).takeIf { it in 0..21 } ?: -1,
                studioId = st?.optString("id")?.ifEmpty { null },
                studioName = st?.optString("name").orEmpty(),
                selectionInfo = o.optBoolean("selectionInfo", true),
                genreRow = o.optString("genres") == "row",
                letters = BarSide.entries.firstOrNull { it.id == o.optString("letters") } ?: BarSide.RIGHT,
            )
        }

        /** The age a rating stands for („FSK 12“, „CH-12“, „12+“: 12; US ratings by the age they suit), null: unknown. */
        fun ageOf(rating: String?): Int? {
            val r = rating?.trim().orEmpty()
            AGE_RATING.matchEntire(r)?.let { return it.groupValues[1].toInt() }
            return US[r.uppercase()]
        }

        /** The ages [ratings] stand for, youngest first (the filter's „bis 6“, „bis 12“ …). */
        fun ages(ratings: List<String>): List<Int> = ratings.mapNotNull { ageOf(it) }.distinct().sorted()

        /** Of [ratings], those for [max] or younger; an unknown rating never passes a limit. */
        fun upTo(ratings: List<String>, max: Int): List<String> = ratings.filter { r -> ageOf(r)?.let { it <= max } == true }

        /** An age as the rating boards write it: "CH-12", "FSK-16", "FSK 16", "DE-12", "12", "18+", "ab 12". */
        internal val AGE_RATING = Regex("^(?:(?:fsk|fsf|ch|de|at|ab)[-\\s/]?)?(\\d{1,2})\\+?$", RegexOption.IGNORE_CASE)
        /** US ratings at the age they suit, on the safe side (PG at 12: a limit „bis 12“ keeps PG-13 out). */
        private val US = mapOf("G" to 0, "TV-Y" to 0, "TV-G" to 0, "TV-Y7" to 7, "PG" to 12, "TV-PG" to 12, "PG-13" to 13,
            "TV-14" to 14, "R" to 17, "TV-MA" to 17, "NC-17" to 18)

        /** What [look] shows beyond the title (the request asks only for that). */
        fun facts(look: Look, kind: MediaKind): Set<MediaFact> {
            val seasons = if (kind == MediaKind.SERIES) setOf(MediaFact.SEASONS) else emptySet()
            return when (look) {
                Look.WIDE -> emptySet()
                Look.POSTER -> seasons + MediaFact.ADDED
                Look.LIST, Look.COMPACT -> seasons + MediaFact.GENRES + MediaFact.ADDED
            }
        }

        /** The picture [look] shows: the poster (2:3), else the landscape card picture (thumb, backdrop). */
        fun image(look: Look): ImageKind = if (look == Look.POSTER || look == Look.COMPACT) ImageKind.POSTER else ImageKind.CARD

        /** Cells a row per size: Breitbild 4/5/6, Poster 6/7/8, Kompakt 8/10/12; Liste one (its size is the row height). */
        fun columns(look: Look, size: Size): Int = when (look) {
            Look.WIDE -> 4 + size.ordinal
            Look.POSTER -> 6 + size.ordinal
            Look.LIST -> 1
            Look.COMPACT -> 8 + 2 * size.ordinal
        }

        /**
         * The grid of [look] at [size] (design renderings 01–04, design px × [scale]): across [contentW] (the margins'
         * width), [gap] apart (Kompakt 20); [bar] the A–Z bar takes the right 56 + 24 px (Kompakt sorted by name).
         * Breitbild: render.py's grid (320 × 200 at five, rows 70 apart, from y 350); Poster: 2:3 from y 270, the two
         * lines under each (36 and 66 below), rows 96 apart; Liste: rows 84/68/56 high, 10 apart, from y 266; Kompakt:
         * 2:3 from y 328, 20 apart both ways.
         */
        fun shape(look: Look, size: Size, contentW: Float, gap: Float, scale: Float, bar: Boolean = false): Shape {
            fun px(v: Float) = v * scale
            val bottom = px(CONTENT_BOTTOM)
            val c = columns(look, size)
            return when (look) {
                Look.WIDE -> {
                    val w = CoverSize.cellWidth(contentW, gap, c)
                    val h = CoverSize.cellHeight(contentW, gap, c, px(200f))
                    Shape(c, w, h, h, gap, h + px(70f), px(350f), contentW, bottom)
                }
                Look.POSTER -> {
                    val w = CoverSize.cellWidth(contentW, gap, c)
                    val h = w * 1.5f
                    Shape(c, w, h + px(CAPTION), h, gap, h + px(96f), px(270f), contentW, bottom)
                }
                Look.LIST -> {
                    val h = px(LIST_ROWS[size.ordinal])
                    Shape(1, contentW, h, h, 0f, h + px(10f), px(266f), contentW, bottom)
                }
                Look.COMPACT -> {
                    val width = if (bar) contentW - px(BAR_W + 24f) else contentW
                    val g = px(20f)
                    val w = CoverSize.cellWidth(width, g, c)
                    val h = w * 1.5f
                    Shape(c, w, h, h, g, h + g, px(328f), width, bottom)
                }
            }
        }

        /**
         * The grid of a Fokus overview and its A–Z bar across the content ([contentX], [contentW]): the cells keep the
         * size they have beside the bar ([columns] of them in [contentW] less the bar's room, [gap] apart; a list row the
         * width), whichever side the bar is on or whether it shows, and the room the grid has is shared out between the
         * columns, so the last one ends on the content's edge — beside the bar on its gap, without it on the right edge
         * (owner 2026-12-05: „das Spacing muss dynamisch wechseln“). A side [BarSide.atLeft] puts the bar at [contentX]
         * and the grid after it, ending on the right edge. Pure (JVM-tested).
         */
        fun fit(side: BarSide, columns: Int, contentX: Float, contentW: Float, gap: Float, scale: Float, list: Boolean): GridFit {
            val room = (BAR_W + BAR_GAP) * scale
            val beside = contentW - room
            val width = if (side.shown) beside else contentW
            val cellW = if (list) width else CoverSize.cellWidth(beside, gap, columns)
            val gapX = if (list || columns < 2) 0f else (width - columns * cellW) / (columns - 1)
            val x = contentX + if (side.shown && side.atLeft) room else 0f
            val barX = if (side.atLeft) contentX else contentX + contentW - BAR_W * scale
            return GridFit(x, width, cellW, gapX, barX)
        }

        /** A list row's height per size. */
        private val LIST_ROWS = floatArrayOf(84f, 68f, 56f)
        /** Under a poster: its title (baseline 36 below) and its line (66), with the descent. */
        const val CAPTION = 76f
        /** The A–Z bar's width (design 04) and the gap between it and the grid. */
        const val BAR_W = 56f
        const val BAR_GAP = 24f

        /** A title added within [NEW_MS] of [now] and not started. */
        fun isNew(item: MediaItem, now: Long): Boolean =
            item.addedAt > 0 && now - item.addedAt in 0..NEW_MS && item.progress < 0.01f && !item.played

        /** Watched part way: a movie between 1 and 95 %, a series with some episodes watched and some left. */
        fun started(item: MediaItem): Boolean =
            if (item.kind == MediaKind.SERIES) item.progress >= 0.01f && item.unplayedCount > 0 && !item.played
            else item.progress in 0.01f..0.95f
    }
}

/**
 * The A–Z bar's letters and the jump (design 04): the index of a letter's first title in a paged list comes from one
 * count (the library's titles whose sort name is below a bound: Jellyfin's `NameLessThan`). Pure (JVM-tested).
 */
object Letters {
    /** '#' (digits and signs) and A–Z, top to bottom. */
    val ALL: CharArray = ("#" + ('A'..'Z').joinToString("")).toCharArray()

    /**
     * The letter [title] files under: its first letter (English articles skipped, as the server's sort names do;
     * accented letters under their base letter), '#' for anything else. No allocation (it runs per key).
     */
    fun of(title: String): Char {
        var i = 0
        while (i < title.length && title[i] == ' ') i++
        for (a in ARTICLES) if (title.regionMatches(i, a, 0, a.length, ignoreCase = true) && title.length > i + a.length) { i += a.length; break }
        val c = title.getOrNull(i)?.uppercaseChar() ?: return '#'
        return when (c) {
            in 'A'..'Z' -> c
            'À', 'Á', 'Â', 'Ã', 'Ä', 'Å', 'Æ' -> 'A'
            'Ç' -> 'C'
            'È', 'É', 'Ê', 'Ë' -> 'E'
            'Ì', 'Í', 'Î', 'Ï' -> 'I'
            'Ñ' -> 'N'
            'Ò', 'Ó', 'Ô', 'Õ', 'Ö', 'Ø' -> 'O'
            'Ù', 'Ú', 'Û', 'Ü' -> 'U'
            'Ý' -> 'Y'
            else -> '#'
        }
    }

    /** The position of [c] in [ALL]. */
    fun position(c: Char): Int = ALL.indexOf(c).coerceAtLeast(0)

    /**
     * The bound to count below for [letter]'s first title (lowercase, like the server's sort names), or null when it is
     * the first title (A–Z: '#'). A–Z ([reversed] false): the titles before it are those below the letter; Z–A: the
     * titles from the next letter on come first, so it counts those below the next letter ([index]).
     */
    fun bound(letter: Char, reversed: Boolean): String? {
        if (!reversed) return if (letter == '#') null else letter.lowercaseChar().toString()
        return when (letter) {
            '#' -> "a"
            // After 'z' in the sort names' order: '{'.
            'Z' -> "{"
            else -> (letter.lowercaseChar() + 1).toString()
        }
    }

    /** The index of the letter's first title from the count [below] its [bound], of [total] titles. */
    fun index(below: Int, total: Int, reversed: Boolean): Int = if (reversed) max(0, total - below) else below

    private val ARTICLES = arrayOf("the ", "an ", "a ")
}
