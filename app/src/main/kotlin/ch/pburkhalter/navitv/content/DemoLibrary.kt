package ch.pburkhalter.navitv.content

import android.content.Intent
import android.net.Uri
import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaDetails
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.MediaPage
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.Season
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Images

/**
 * A made-up library for the emulator (config `ui.demo`, adb/API only, never on by default): the movies and series of
 * the design's catalog (`Navi/Design/design-system/catalog.json`, with its art: landscape, aurora, lake) plus further
 * made-up titles, so the long lists (Alle, Genres) scroll. Pictures are art names the design resolves ([Images.ART]). Genres follow the design's example pages (55, 153 … 166),
 * Aurora's seasons and episodes its pages 58, 12 and 59; "Merken" works on local state. Nothing leaves the box.
 */
object DemoLibrary : MediaLibrary {
    override val id = "demo"
    override val name: String get() = t("demo.library.name")
    override val description: String get() = t("demo.library.name")

    override fun status() = PluginStatus(true, t("common.ready"))

    private class Item(
        override val id: String,
        override val title: String,
        override val kind: MediaKind,
        val art: String,
        override val year: Int,
        override val runtimeMinutes: Int,
        override val overview: String?,
        override val subtitle: String = "",
        override val progress: Float = 0f,
        override val seriesId: String? = null,
        override val seriesName: String? = null,
        override val seasonNumber: Int = 0,
        override val episodeNumber: Int = 0,
        override val genres: List<String> = emptyList(),
        override val rating: Float = 0f,
        override val addedAt: Long = 0L,
        override val played: Boolean = false,
        override val unplayedCount: Int = 0,
        override val seasonCount: Int = 0,
        /** A poster: a crop of the art, in the cycle of [POSTER_ART] (the art is landscape; the card crops it). */
        val poster: String = art,
        override val lastPlayedAt: Long = 0L,
    ) : MediaItem {
        override val remainingMinutes: Int get() = (runtimeMinutes * (1f - progress)).toInt()
        override val favorite: Boolean get() = id in favorites
        override fun image(kind: ImageKind, maxWidth: Int): String? = when (kind) {
            ImageKind.LOGO -> null
            ImageKind.POSTER -> Images.ART + poster
            else -> Images.ART + art
        }
        /** As the server's sort names: lowercase, accents on their base letter. */
        val sortName: String by lazy {
            java.text.Normalizer.normalize(title.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
        }
    }

    private val favorites: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private const val DAY_MS = 24 * 3600_000L
    /** "Now" for the made-up days added (the process's start: steady while it runs). */
    private val NOW = System.currentTimeMillis()

    /** The design's eight genres (23/24), in its order. */
    private val GENRES = listOf("Drama", "Abenteuer", "Science-Fiction", "Dokumentation", "Komödie", "Thriller", "Familie", "Animation")

    // catalog.json: film-* and serie-* in order, then made-up titles (the design's card cycle, tile_art).
    private val MOVIE_TITLES = listOf(
        "Echoes" to "landscape", "Orion" to "aurora", "Sturmküste" to "lake", "Morgenrot" to "landscape", "Nebelpfad" to "lake",
        "Horizont" to "lake", "Die Brücke" to "landscape", "Eiswind" to "aurora", "Lichtfall" to "lake", "Das Archiv" to "landscape",
    ) + listOf("Polarnacht", "Gezeiten", "Silberwald", "Nordwind", "Glutrot", "Mondsee", "Sternfall", "Weitblick", "Bergruf",
        "Kaltfront", "Seewind", "Talgrund", "Frühlicht", "Firnfeld", "Grenzland", "Hochmoor", "Inselzeit", "Lawinenwinter",
        "Nachtzug", "Ostwind", "Quellgrund", "Randzone", "Schneeblind", "Uferlos", "Wolkenbruch", "Zwielicht")
        .mapIndexed { i, n -> n to tile(i) }
    private val SERIES_TITLES = listOf(
        "Aurora" to "lake", "Nordlicht" to "aurora", "Still Water" to "lake", "Monolith" to "landscape", "Valley" to "lake",
        "Der Aufbruch" to "lake", "Zwischenwelten" to "landscape", "Hafenstadt" to "aurora", "Farnland" to "lake", "Rotfels" to "landscape",
    ) + listOf("Bergwacht", "Dünenland", "Eisgrenze", "Fjordnächte", "Gipfelsturm", "Heimathafen", "Kometen", "Leuchtfeuer",
        "Moorland", "Nebelinseln", "Passhöhe", "Sternwarte", "Tiefsee", "Wildwasser")
        .mapIndexed { i, n -> n to tile(i + 2) }
    /** The i-th picture of the design's card cycle (`tile_art`), as an art name ([Images.ART_TILE]). */
    private fun tile(i: Int) = Images.ART_TILE + i

    /**
     * Design 55/153…159 (65/160…166): every genre but Drama is a window of five along the ten catalog titles (wrapping),
     * Drama has its own five; the made-up titles get one genre each.
     */
    private fun genresOf(i: Int, kind: MediaKind): List<String> {
        if (i >= 10) return listOf(GENRES[i % GENRES.size])
        val drama = if (kind == MediaKind.SERIES) i < 5 else i in MOVIE_DRAMA
        val windows = (1 until GENRES.size).filter { g -> (i - (g - 1) + 10) % 10 < 5 }.map { GENRES[it] }
        return (if (drama) listOf(GENRES[0]) else emptyList()) + windows
    }
    private val MOVIE_DRAMA = setOf(0, 1, 3, 5, 6)

    private fun overview(i: Int): String = when (i % 5) {
        0 -> t("demo.media.overview_0")
        1 -> t("demo.media.overview_1")
        2 -> t("demo.media.overview_2")
        3 -> t("demo.media.overview_3")
        else -> t("demo.media.overview_4")
    }

    /**
     * The overviews' facts (design 02–04), made up but steady: a rating from 6.0 to 8.4, the days added in the catalog's
     * order (the newest first, so "Neu hinzugefügt" and Für dich's row keep the design's order; the first few within
     * two weeks: „Neu“), some movies started or watched, some series being watched.
     */
    private fun rating(i: Int) = 6f + (i * 37 % 25) / 10f
    private fun added(i: Int, days: Int) = NOW - (i * days + 1) * DAY_MS
    /** What was watched, [hours] apart in the catalog's order (the first a few hours ago); 0 = never. */
    private fun lastPlayed(i: Int, hours: Int, watched: Boolean) = if (watched) NOW - (i + 1) * hours * 3600_000L else 0L

    /** The poster crops cycle through the design's art (render 02 uses the rooms' pictures too). */
    private val POSTER_ART = listOf("landscape", "aurora", "lake", "bedroom", "kitchen", "living-room")

    private val movies: List<Item> by lazy {
        MOVIE_TITLES.mapIndexed { i, (title, art) ->
            val progress = when { i % 7 == 1 -> 0.62f; i % 9 == 4 -> 0.25f; else -> 0f }
            val played = progress == 0f && i % 4 == 2
            Item("m$i", title, MediaKind.MOVIE, art, if (i == 0) 2025 else 2025 - i % 8, if (i == 0) 156 else 88 + (i * 13) % 60,
                if (i == 0) t("demo.media.echoes") else overview(i), genres = genresOf(i, MediaKind.MOVIE), progress = progress,
                rating = rating(i), addedAt = added(i, 3), played = played, poster = POSTER_ART[i % POSTER_ART.size],
                lastPlayedAt = lastPlayed(i, 9, progress > 0f || played))
        }
    }

    private val series: List<Item> by lazy {
        SERIES_TITLES.mapIndexed { i, (title, art) ->
            // Aurora as its episodes say (8 of 15 watched); others: being watched, watched, or not begun (12 episodes).
            val (progress, left) = when {
                i == 0 -> 8f / 15f to 7
                i % 4 == 1 -> 0.4f to 3 + i % 5
                i % 5 == 2 -> 1f to 0
                else -> 0f to 12
            }
            Item("s$i", title, MediaKind.SERIES, art, 2025 - i % 6, 0,
                if (i == 0) t("demo.media.aurora") else overview(i + 2), genres = genresOf(i, MediaKind.SERIES), progress = progress,
                rating = rating(i + 3), addedAt = added(i, 4), played = left == 0, unplayedCount = left,
                seasonCount = if (i == 0) AURORA.size else 2, poster = POSTER_ART[(i + 2) % POSTER_ART.size],
                lastPlayedAt = lastPlayed(i, 7, progress > 0f))
        }
    }

    // Aurora's seasons from the design (58: Staffel 1, 12: Staffel 2, 59: Staffel 3): title, minutes, art, description.
    private val AURORA = listOf(
        listOf(Triple("Der Anfang", 47, "lake"), Triple("Das Signal", 44, "aurora"), Triple("Die Reise", 48, "landscape"),
            Triple("Ferne Sterne", 46, "aurora"), Triple("Ankunft", 49, "lake")),
        listOf(Triple("Ankunft", 48, "lake"), Triple("Ferne Welten", 46, "landscape"), Triple("Aufbruch", 49, "aurora"),
            Triple("Die verlorene Stadt", 51, "lake"), Triple("Heimkehr", 47, "landscape")),
        listOf(Triple("Neuer Horizont", 47, "lake"), Triple("Verborgene Signale", 46, "aurora"), Triple("Die Karte", 48, "landscape"),
            Triple("Fremde Spuren", 45, "lake"), Triple("Konvergenz", 47, "landscape")),
    )
    private val EPISODE_TITLES = listOf("Der Anfang", "Das Signal", "Die Reise", "Ferne Sterne", "Ankunft", "Heimkehr",
        "Neuer Horizont", "Die Karte")

    private val episodes: Map<String, List<Item>> by lazy {
        val m = HashMap<String, List<Item>>()
        series.forEachIndexed { si, s ->
            val seasons = if (si == 0) AURORA.size else 2
            for (season in 1..seasons) {
                m["${s.id}:$season"] = if (si == 0) AURORA[season - 1].mapIndexed { e, (title, min, art) ->
                    val progress = if (season == 2 && e == 3) 0.42f else if (season == 1 || season == 2 && e < 3) 1f else 0f
                    // The one being watched when the series was; the watched ones a day before.
                    val last = if (progress == 0f) 0L else s.lastPlayedAt - if (progress < 1f) 0L else DAY_MS
                    Item("${s.id}e$season.${e + 1}", title, MediaKind.EPISODE, art, s.year, min, episodeText(season, e),
                        progress = progress, seriesId = s.id, seriesName = s.title, seasonNumber = season, episodeNumber = e + 1,
                        lastPlayedAt = last)
                } else (0 until 6).map { e ->
                    val title = EPISODE_TITLES[(e + si + season) % EPISODE_TITLES.size]
                    Item("${s.id}e$season.${e + 1}", title, MediaKind.EPISODE, tile(e + si), s.year, 42 + (e * 3 + si) % 12,
                        overview(e + si), seriesId = s.id, seriesName = s.title, seasonNumber = season, episodeNumber = e + 1)
                }
            }
        }
        m
    }

    /** Aurora's episode texts from the design (season 2 as on page 12, the first of seasons 1 and 3). */
    private fun episodeText(season: Int, e: Int): String = when (season * 10 + e) {
        10 -> t("demo.media.aurora_1_1")
        20 -> t("demo.media.aurora_2_1")
        21 -> t("demo.media.aurora_2_2")
        22 -> t("demo.media.aurora_2_3")
        23 -> t("demo.media.aurora_2_4")
        24 -> t("demo.media.aurora_2_5")
        30 -> t("demo.media.aurora_3_1")
        else -> overview(season + e)
    }

    /** [kind]'s titles; any other kind (the API's search over both) the movies and the series. */
    private fun all(kind: MediaKind): List<Item> = when (kind) {
        MediaKind.SERIES -> series
        MediaKind.MOVIE -> movies
        else -> movies + series
    }

    private fun find(id: String): Item? = movies.firstOrNull { it.id == id } ?: series.firstOrNull { it.id == id }
        ?: episodes.values.firstNotNullOfOrNull { list -> list.firstOrNull { it.id == id } }

    // ---- MediaLibrary ----------------------------------------------------------------------------------------------

    override fun search(query: String, limit: Int): List<MediaItem> =
        (movies + series).filter { it.title.contains(query, ignoreCase = true) }.take(limit)

    /** No player app on the emulator: the deep link of today's player (Navi says when nothing can open it). */
    override fun playIntent(itemId: String, autoPlay: Boolean): Intent = Intent(Intent.ACTION_VIEW, Uri.parse("moonfin://play?id=$itemId"))

    override fun continueWatching(limit: Int): List<MediaItem> = listOfNotNull(nextUp(series[0].id)).take(limit)

    /** Like a library's server: filters, the sort (the name breaking ties; [MediaQuery.reversed]), the page. */
    override fun items(query: MediaQuery): MediaPage {
        var list: List<Item> = all(query.kind)
        if (query.genre != null) list = list.filter { query.genre in it.genres }
        if (query.favorites) list = list.filter { it.favorite }
        if (query.unplayed) list = list.filter { !it.played }
        if (query.resumable) list = list.filter { it.progress in 0.01f..0.99f && !it.played }
        if (query.year > 0) list = list.filter { it.year == query.year }
        query.search?.let { s -> list = list.filter { it.title.contains(s, ignoreCase = true) } }
        val byName = compareBy<Item> { it.sortName }
        list = when (query.sort) {
            MediaSort.NAME -> list.sortedWith(if (query.reversed) byName.reversed() else byName)
            MediaSort.ADDED -> list.sortedWith(compareBy<Item> { if (query.reversed) it.addedAt else -it.addedAt }.then(byName))
            MediaSort.RELEASED -> list.sortedWith(compareBy<Item> { if (query.reversed) it.year else -it.year }.then(byName))
            MediaSort.RATING -> list.sortedWith(compareBy<Item> { if (query.reversed) it.rating else -it.rating }.then(byName))
            MediaSort.PLAYED -> list.sortedWith(compareBy<Item> { if (query.reversed) it.lastPlayedAt else -it.lastPlayedAt }.then(byName))
        }
        // The A–Z jump's count: the titles whose sort name comes before the bound.
        query.nameLessThan?.let { b -> list = list.filter { it.sortName < b } }
        return MediaPage(list.drop(query.start).take(query.limit), list.size)
    }

    override fun genres(kind: MediaKind): List<Genre> =
        GENRES.mapIndexed { i, g -> Genre(g, g, Images.ART + tile(i)) }

    override fun years(kind: MediaKind): List<Int> = all(kind).map { it.year }.distinct().sortedDescending()

    override fun details(id: String): MediaDetails? {
        val item = find(id) ?: return null
        val list = all(item.kind)
        val i = list.indexOf(item)
        val similar = if (i < 0) emptyList() else (1..5).map { list[(i + it) % list.size] }
        return MediaDetails(item, item.genres, similar, if (item.kind == MediaKind.SERIES) seasons(id) else emptyList())
    }

    override fun seasons(seriesId: String): List<Season> {
        val s = series.firstOrNull { it.id == seriesId } ?: return emptyList()
        return (1..(if (s === series[0]) AURORA.size else 2)).map { n ->
            val eps = episodes["$seriesId:$n"].orEmpty()
            Season("$seriesId:$n", seriesId, n, t("media.season", n), eps.size, eps.count { it.progress < 1f })
        }
    }

    override fun episodes(seriesId: String, seasonId: String?): List<MediaItem> =
        // The player's own demo series (its test clips: the menu's Folgen and ⏮).
        if (seriesId == ch.pburkhalter.navitv.player.DemoMedia.SERIES) ch.pburkhalter.navitv.player.DemoMedia.episodes()
        else if (seasonId != null) episodes[seasonId].orEmpty()
        else episodes.keys.filter { it.startsWith("$seriesId:") }.sorted().flatMap { episodes[it].orEmpty() }

    override fun nextUp(seriesId: String): MediaItem? {
        val all = episodes(seriesId, null)
        return all.firstOrNull { it.progress in 0.01f..0.95f } ?: all.firstOrNull { it.progress < 0.01f } ?: all.firstOrNull()
    }

    override fun setFavorite(id: String, favorite: Boolean) {
        if (favorite) favorites += id else favorites -= id
    }

    // Navi's player plays local test clips (DemoMedia: emulator only).
    override val canStream: Boolean get() = true

    override fun playback(itemId: String, device: ch.pburkhalter.navitv.core.PlaybackDevice, startMs: Long, audioIndex: Int?,
                          subtitleIndex: Int?, fallback: ch.pburkhalter.navitv.core.PlaybackFallback,
    ): ch.pburkhalter.navitv.core.PlaybackSource =
        ch.pburkhalter.navitv.player.DemoMedia.playback(itemId, device, startMs, audioIndex, subtitleIndex, fallback)

    override fun report(report: ch.pburkhalter.navitv.core.PlaybackReport) = ch.pburkhalter.navitv.player.DemoMedia.report(report)
}
