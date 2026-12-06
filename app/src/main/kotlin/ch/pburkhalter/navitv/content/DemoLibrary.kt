package ch.pburkhalter.navitv.content

import android.content.Intent
import android.net.Uri
import ch.pburkhalter.navitv.core.CollectionRef
import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaDetails
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.MediaPage
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.core.Person
import ch.pburkhalter.navitv.core.PersonDetails
import ch.pburkhalter.navitv.core.PersonKind
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.Season
import ch.pburkhalter.navitv.core.SeriesStatus
import ch.pburkhalter.navitv.core.Studio
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Images

/**
 * A made-up library for the emulator (config `ui.demo`, adb/API only, never on by default): the movies and series of
 * the design's catalog (`Navi/Design/design-system/catalog.json`, with its art: landscape, aurora, lake) plus further
 * made-up titles, so the long lists (Alle, Genres) scroll. Pictures are art names the design resolves ([Images.ART]). Genres follow the design's example pages (55, 153 … 166),
 * Aurora's seasons and episodes its pages 58, 12 and 59; "Merken", watched marks, "Aus Weiterschauen entfernen" and
 * "Aus „Als Nächstes“ entfernen" work on local state (gone with the process). Nothing leaves the box.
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
        /** As made up (a movie or episode: 1 = watched); marks and resets go over it ([progress], [played]). */
        private val baseProgress: Float = 0f,
        override val seriesId: String? = null,
        override val seriesName: String? = null,
        override val seasonNumber: Int = 0,
        override val episodeNumber: Int = 0,
        override val genres: List<String> = emptyList(),
        override val rating: Float = 0f,
        override val addedAt: Long = 0L,
        private val basePlayed: Boolean = false,
        override val seasonCount: Int = 0,
        /** A poster: a crop of the art, in the cycle of [POSTER_ART] (the art is landscape; the card crops it). */
        val poster: String = art,
        override val lastPlayedAt: Long = 0L,
        override val ageRating: String? = null,
        override val status: SeriesStatus = SeriesStatus.UNKNOWN,
        override val endYear: Int = 0,
        override val premiereAt: Long = 0L,
        override val trailerCount: Int = 0,
        /** Phase 2's facts: a studio or network (index), 4K, subtitles, sound tracks (ISO 639-2). */
        val studio: Int = -1,
        val uhd: Boolean = false,
        val subs: Boolean = false,
        val langs: List<String> = emptyList(),
        private val basePlayCount: Int = 0,
    ) : MediaItem {
        private val series get() = kind == MediaKind.SERIES
        /** A series' episodes (made up once; empty while they are being made). */
        private val own: List<Item> get() = if (series) seriesEpisodes(id) else emptyList()

        override val played: Boolean get() = if (series) own.isNotEmpty() && own.all { it.played }
            else marks[id] ?: (basePlayed || baseProgress >= 0.999f)
        /** A series: the share of its episodes watched; else where it stands (0 once marked or reset, like Jellyfin). */
        override val progress: Float get() = when {
            series -> own.takeIf { it.isNotEmpty() }?.let { e -> e.count { it.played }.toFloat() / e.size } ?: baseProgress
            marks.containsKey(id) || id in resets -> 0f
            else -> baseProgress.takeIf { it < 0.999f } ?: 0f
        }
        override val unplayedCount: Int get() = if (series) own.count { !it.played } else 0
        override val remainingMinutes: Int get() = (runtimeMinutes * (1f - progress)).toInt()
        override val positionMs: Long get() = if (series) 0L else (runtimeMinutes * 60_000L * progress).toLong()
        override val favorite: Boolean get() = id in favorites
        override val playCount: Int get() = if (played) maxOf(1, basePlayCount) else 0
        /** Made-up TMDB numbers (H2's requests, [DemoRequests]): films 10000 + n, series 20000 + n. */
        override val tmdbId: Int get() = when (kind) {
            MediaKind.MOVIE -> id.removePrefix("m").toIntOrNull()?.plus(10_000) ?: 0
            MediaKind.SERIES -> id.removePrefix("s").toIntOrNull()?.plus(20_000) ?: 0
            else -> 0
        }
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

    /** Watched marks ([setPlayed]): id → watched; a mark also forgets the position (Jellyfin does). */
    private val marks = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    /** Positions forgotten ([resetProgress]). */
    private val resets: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** Series out of "Als Nächstes" ([hideNextUp]): series id → the episode that was next. */
    private val hiddenNextUp = java.util.concurrent.ConcurrentHashMap<String, String>()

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
        "Nachtzug", "Ostwind", "Quellgrund", "Randzone", "Schneeblind", "Uferlos", "Wolkenbruch", "Zwielicht",
        // e5's collection „Die Orion-Reihe“: Orion and its two sequels.
        "Orion – Das Echo", "Orion – Heimkehr")
        .mapIndexed { i, n -> n to tile(i) }
    /** The years the catalog's rule would give the Orion films differently (e5: 2021, 2023, 2025). */
    private val YEARS = mapOf(1 to 2021, 36 to 2023, 37 to 2025)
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
            // Started: the five of the design's "Weiterschauen" row (Orion, Nebelpfad, Eiswind, Lichtfall, Das Archiv) and
            // a few made-up ones; watched: every fourth of the others.
            val progress = STARTED[i] ?: if (i >= 10 && i % 11 == 3) 0.33f else 0f
            val played = progress == 0f && i % 4 == 2
            Item("m$i", title, MediaKind.MOVIE, art, YEARS[i] ?: if (i == 0) 2025 else 2025 - i % 8, if (i == 0) 156 else 88 + (i * 13) % 60,
                if (i == 0) t("demo.media.echoes") else overview(i), genres = genresOf(i, MediaKind.MOVIE), baseProgress = progress,
                rating = rating(i), addedAt = added(i, 3), basePlayed = played, poster = POSTER_ART[i % POSTER_ART.size],
                lastPlayedAt = lastPlayed(i, 9, progress > 0f || played), ageRating = AGES[i % AGES.size],
                trailerCount = if (i == 0) 1 else 0, studio = (i * 7) % STUDIOS.size, uhd = i % 6 == 0, subs = i % 3 != 1,
                langs = if (i % 2 == 0) listOf("ger", "eng") else listOf("ger"), basePlayCount = if (i % 8 == 2) 2 else 1)
        }
    }
    private val STARTED = mapOf(1 to 0.62f, 4 to 0.25f, 7 to 0.86f, 8 to 0.41f, 9 to 0.58f)
    private val AGES = listOf("CH-12", "CH-16", "CH-6", "TV-14", "CH-12", "PG-13", "CH-0", "CH-16")

    /** Echoes' trailer (design 11's film; the Trailer button under „Mehr“). */
    private val trailer: Item by lazy {
        Item("m0:trailer", t("demo.media.trailer", MOVIE_TITLES[0].first), MediaKind.OTHER, MOVIE_TITLES[0].second, 2025, 2, null)
    }

    /**
     * Episodes watched per series (12 each, 2 seasons of 6): the design's "Als Nächstes" (Nordlicht S1 · F3, Still
     * Water S2 · F1 started, Monolith S1 · F6, Hafenstadt S2 · F2) and made-up ones; every fifth from 4 on watched whole.
     * Aurora's own episodes say its state (design 12: season 1 and three of season 2, the fourth started).
     */
    private fun watchedOf(i: Int): Int = when {
        i in WATCHING -> WATCHING.getValue(i)
        // The long series: four seasons watched, two of the fifth, its third started.
        i == LONG -> 4 * 6 + 2
        i % 5 == 4 -> 12
        i >= 10 && i % 4 == 1 -> 3 + i % 5
        else -> 0
    }
    private val WATCHING = mapOf(1 to 2, 2 to 6, 3 to 5, 7 to 7)

    /**
     * The series with many seasons („Leuchtfeuer“: Fokus's Staffeln shows more than fit at once, owner 2026-12-06);
     * Aurora has its three from the design, every other series two.
     */
    private const val LONG = 17
    private const val LONG_SEASONS = 12
    private fun seasonsOf(i: Int): Int = when (i) { 0 -> AURORA.size; LONG -> LONG_SEASONS; else -> 2 }

    private val series: List<Item> by lazy {
        SERIES_TITLES.mapIndexed { i, (title, art) ->
            val watching = i == 0 || watchedOf(i) in 1..11
            Item("s$i", title, MediaKind.SERIES, art, 2023 - i % 6, 0,
                if (i == 0) t("demo.media.aurora") else overview(i + 2), genres = genresOf(i, MediaKind.SERIES),
                rating = rating(i + 3), addedAt = added(i, 4),
                seasonCount = seasonsOf(i), poster = POSTER_ART[(i + 2) % POSTER_ART.size],
                // The design's order of "Als Nächstes": Aurora, Nordlicht, Still Water, Monolith, Hafenstadt.
                lastPlayedAt = lastPlayed(i, 7, watching || watchedOf(i) > 0), ageRating = AGES[(i + 4) % AGES.size],
                status = if (i % 3 == 2) SeriesStatus.ENDED else SeriesStatus.CONTINUING,
                endYear = if (i % 3 == 2) 2025 - i % 3 else 0, studio = i % NETWORKS.size, uhd = i % 5 == 0, subs = i % 3 != 2,
                langs = if (i % 2 == 1) listOf("ger", "eng") else listOf("ger"))
        }
    }

    /** Aurora's next episode, not aired yet (c1's badge line: „Nächste Folge: 14. Jan. (S4 · F1)“). */
    private val auroraNext: Item by lazy {
        val s = series[0]
        Item("${s.id}e4.1", t("demo.media.aurora_next"), MediaKind.EPISODE, "lake", s.year, 48, null, seriesId = s.id,
            seriesName = s.title, seasonNumber = AURORA.size + 1, episodeNumber = 1, premiereAt = NOW + 46 * DAY_MS)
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
    private val SEASON_ART = listOf("lake", "landscape", "aurora")
    private val EPISODE_TITLES = listOf("Der Anfang", "Das Signal", "Die Reise", "Ferne Sterne", "Ankunft", "Heimkehr",
        "Neuer Horizont", "Die Karte")

    private val episodes: Map<String, List<Item>> by lazy {
        val m = HashMap<String, List<Item>>()
        series.forEachIndexed { si, s ->
            val seasons = seasonsOf(si)
            val watched = watchedOf(si)
            for (season in 1..seasons) {
                m["${s.id}:$season"] = if (si == 0) AURORA[season - 1].mapIndexed { e, (title, min, art) ->
                    val progress = if (season == 2 && e == 3) 0.76f else if (season == 1 || season == 2 && e < 3) 1f else 0f
                    // The one being watched when the series was; the watched ones a day before.
                    val last = if (progress == 0f) 0L else s.lastPlayedAt - if (progress < 1f) 0L else DAY_MS
                    Item("${s.id}e$season.${e + 1}", title, MediaKind.EPISODE, art, s.year, min, episodeText(season, e),
                        baseProgress = progress, seriesId = s.id, seriesName = s.title, seasonNumber = season, episodeNumber = e + 1,
                        lastPlayedAt = last)
                } else (0 until 6).map { e ->
                    val k = (season - 1) * 6 + e
                    // Still Water's next one is started (the design's bar on its card).
                    val progress = if (k < watched) 1f else if (k == watched && si == 2) 0.12f else if (k == watched && si == LONG) 0.45f else 0f
                    val title = EPISODE_TITLES[(e + si + season) % EPISODE_TITLES.size]
                    Item("${s.id}e$season.${e + 1}", title, MediaKind.EPISODE, tile(e + si), s.year, 42 + (e * 3 + si) % 12,
                        overview(e + si), baseProgress = progress, seriesId = s.id, seriesName = s.title, seasonNumber = season,
                        episodeNumber = e + 1, lastPlayedAt = if (progress > 0f) s.lastPlayedAt - (watched - k).coerceAtLeast(0) * DAY_MS else 0L)
                }
            }
        }
        m
    }

    /** [seriesId]'s episodes in order (none while they are being made up: the series' facts ask them). */
    private fun seriesEpisodes(seriesId: String): List<Item> =
        episodes.keys.filter { it.startsWith("$seriesId:") }.sortedBy { it.substringAfter(':').toInt() }.flatMap { episodes[it].orEmpty() }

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

    private fun find(id: String): Item? = movies.firstOrNull { it.id == id } ?: series.firstOrNull { it.id == id } ?: orionSet.takeIf { id == it.id }
        ?: episodes.values.firstNotNullOfOrNull { list -> list.firstOrNull { it.id == id } } ?: trailer.takeIf { it.id == id }
        ?: (extras + orionExtras + auroraExtras).firstOrNull { it.id == id }

    // ---- MediaLibrary ----------------------------------------------------------------------------------------------

    override fun search(query: String, limit: Int): List<MediaItem> =
        (movies + series).filter { it.title.contains(query, ignoreCase = true) }.take(limit)

    /** No player app on the emulator: the deep link of today's player (Navi says when nothing can open it). */
    override fun playIntent(itemId: String, autoPlay: Boolean): Intent = Intent(Intent.ACTION_VIEW, Uri.parse("moonfin://play?id=$itemId"))

    /** Like Jellyfin's resume list: every started movie and episode, the last watched first. */
    override fun continueWatching(limit: Int): List<MediaItem> =
        (movies + episodes.values.flatten()).filter { it.progress in 0.01f..0.95f && !it.played }
            .sortedByDescending { it.lastPlayedAt }.take(limit)

    /** Like a library's server: filters, the sort (the name breaking ties; [MediaQuery.reversed]), the page. */
    override fun items(query: MediaQuery): MediaPage {
        var list: List<Item> = all(query.kind)
        if (query.genre != null) list = list.filter { query.genre in it.genres }
        if (query.favorites) list = list.filter { it.favorite }
        if (query.unplayed) list = list.filter { !it.played }
        if (query.played) list = list.filter { it.played }
        query.studio?.let { st -> list = list.filter { studioId(it) == st } }
        if (query.uhd) list = list.filter { it.uhd }
        if (query.subtitles) list = list.filter { it.subs }
        query.audioLanguage?.let { l -> list = list.filter { l in it.langs } }
        query.ageRatings?.let { r -> list = list.filter { it.ageRating in r } }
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
        val isSeries = item.kind == MediaKind.SERIES
        return MediaDetails(item, item.genres, similar, if (isSeries) seasons(id) else emptyList(),
            upcoming = auroraNext.takeIf { id == series[0].id }, trailers = if (item.trailerCount > 0) listOf(trailer) else emptyList(),
            // The Orion films' trailer is on the web (E4): row 2 under „Mehr“ beside the collection's pill.
            trailerUrls = if (collectionRef(item) != null) listOf("https://www.example.com/trailer/orion") else emptyList(),
            people = castOf(item), extras = extrasOf(item), collection = collectionRef(item))
    }

    // ---- phase 2: similar, the last finished, people, collections, studios, ratings -------------------------------------

    override val account: String get() = activeAccount

    // ---- profiles (I1): three demo accounts, one with the design's picture ----

    @Volatile private var activeAccount = "demo"
    private val demoAccounts = mutableListOf(
        // A user name as Jellyfin keeps them (owner 2026-11-29): Navi shows „Anna Keller“, greets „Anna“.
        ch.pburkhalter.navitv.core.LibraryAccount("demo", "anna.keller"),
        ch.pburkhalter.navitv.core.LibraryAccount("demo-ben", "Ben"),
        ch.pburkhalter.navitv.core.LibraryAccount("demo-kids", t("demo.profile.kids"), Images.ART + "aurora"),
    )

    override fun accounts(): List<ch.pburkhalter.navitv.core.LibraryAccount> = synchronized(demoAccounts) { demoAccounts.toList() }

    override fun publicAccounts(): List<ch.pburkhalter.navitv.core.LibraryAccount> =
        accounts() + ch.pburkhalter.navitv.core.LibraryAccount(DEMO_VISIT, t("demo.profile.visit"))

    override fun signIn(name: String, password: String): String? {
        val a = publicAccounts().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return t("demo.profile.unknown")
        synchronized(demoAccounts) { if (demoAccounts.none { it.id == a.id }) demoAccounts += a }
        return null
    }

    override val addsAccounts: Boolean get() = true

    /** „Profil hinzufügen“ in the demo (owner 2026-12-05): a code that approves itself after a moment (the visit), no network. */
    override fun beginAccountLogin(): ch.pburkhalter.navitv.core.AccountLogin {
        val at = System.currentTimeMillis() + DEMO_APPROVE_MS
        val shown = (100_000 + java.util.Random().nextInt(900_000)).toString()
        return object : ch.pburkhalter.navitv.core.AccountLogin {
            override val code = shown
            override val hint: String get() = t("demo.profile.add_hint")
            override fun poll(): ch.pburkhalter.navitv.core.LibraryAccount? {
                if (System.currentTimeMillis() < at) return null
                val visit = ch.pburkhalter.navitv.core.LibraryAccount(DEMO_VISIT, t("demo.profile.visit"))
                synchronized(demoAccounts) { if (demoAccounts.none { it.id == visit.id }) demoAccounts += visit }
                return visit
            }
        }
    }

    override fun switchAccount(id: String): Boolean {
        if (accounts().none { it.id == id }) return false
        activeAccount = id
        return true
    }

    override fun signOutAccount(id: String) {
        synchronized(demoAccounts) { demoAccounts.removeAll { it.id == id } }
        if (activeAccount == id) activeAccount = accounts().firstOrNull()?.id ?: "demo"
    }

    override fun lastFinished(kind: MediaKind): MediaItem? = if (kind == MediaKind.MOVIE)
        movies.filter { it.played }.maxByOrNull { it.lastPlayedAt }
    else episodes.values.flatten().filter { it.played }.maxByOrNull { it.lastPlayedAt }?.seriesId?.let { sid -> series.firstOrNull { it.id == sid } }

    override fun similar(id: String, limit: Int): List<MediaItem> {
        val item = find(id) ?: return emptyList()
        val list = all(item.kind)
        val i = list.indexOf(item)
        return if (i < 0) emptyList() else (1..minOf(limit, list.size - 1)).map { list[(i + it * 3) % list.size] }.distinct()
    }

    /** e2's cast (Aurora's and, from a pool, every other title's): six people each, Aurora twelve more. */
    private val PEOPLE = listOf("Lena Varga", "Jon Aellig", "Mira Solano", "Theo Brandt", "Ida Kessler", "Elias Moor",
        "Noa Frei", "Sami Keller", "Lou Berger", "Rafi Odermatt", "Tessa Lind", "Jakob Imhof")
    private val ROLES = listOf("Mara Venn", "Ilan Brook", "Dr. Ada Kern", "Kapitän Roe", "Juno", "Tavi", "Pilotin Sera", "Funker Ode",
        "Lotsin Ivy", "Arzt Neel", "Kartografin Una", "Wächter Bo")
    private val PORTRAITS = listOf("lake", "aurora", "landscape")

    private fun person(i: Int, role: String?, kind: PersonKind = PersonKind.ACTOR) =
        Person("p$i", PEOPLE[i], role, kind, Images.ART + PORTRAITS[i % PORTRAITS.size])

    private fun castOf(item: Item): List<Person> {
        if (item.kind != MediaKind.MOVIE && item.kind != MediaKind.SERIES) return emptyList()
        if (item.id == series[0].id) return (0 until 6).map { person(it, ROLES[it]) } +
            (0 until 12).map { person((it + 6) % PEOPLE.size, ROLES[(it + 6) % ROLES.size]) } + person(4, null, PersonKind.DIRECTOR)
        val n = item.id.drop(1).toIntOrNull() ?: 0
        return (0 until 6).map { k -> ((n + k * 5) % PEOPLE.size).let { person(it, ROLES[(it + n) % ROLES.size]) } }
    }

    override fun person(id: String): PersonDetails? {
        val i = id.removePrefix("p").toIntOrNull()?.takeIf { it in PEOPLE.indices } ?: return null
        val titles = (movies + series).filter { t -> castOf(t).any { it.id == id } }.sortedByDescending { it.year }
        val roles = titles.associate { t -> t.id to castOf(t).first { it.id == id }.role.orEmpty() }.filterValues { it.isNotEmpty() }
        return PersonDetails(person(i, null), t("demo.person.bio", PEOPLE[i]), NOW - (37L + i * 3) * 365 * DAY_MS,
            CITIES[i % CITIES.size], titles, roles)
    }
    private val CITIES = listOf("Bern", "Luzern", "Chur", "Sitten")

    /** e5: „Die Orion-Reihe“ (Orion and its two sequels). */
    private val ORION get() = listOf(movies[1], movies[36], movies[37])

    override fun collection(id: String): List<MediaItem> = if (id == ORION_ID) ORION else emptyList()

    private fun collectionRef(item: Item): CollectionRef? =
        ORION.indexOf(item).takeIf { it >= 0 }?.let { CollectionRef(ORION_ID, t("demo.media.orion_series"), it + 1, ORION.size) }

    private const val ORION_ID = "c:orion"
    /** The visit's account: on the phone page's list, added by the demo's code ([beginAccountLogin]). */
    private const val DEMO_VISIT = "demo-guest"
    private const val DEMO_APPROVE_MS = 8_000L
    /** The collection as an item (its overview, „Merken“). */
    private val orionSet: Item by lazy {
        Item(ORION_ID, t("demo.media.orion_series"), MediaKind.COLLECTION, MOVIE_TITLES[1].second, 2021, 0, t("demo.media.orion_overview"))
    }

    /** e6: Echoes' extras. */
    private val extras: List<Item> by lazy {
        listOf(t("demo.media.extra_making_of") to 24, t("demo.media.extra_behind") to 12, t("demo.media.extra_deleted") to 9,
            t("demo.media.extra_talk") to 8).mapIndexed { k, (name, min) ->
            Item("m0:extra$k", name, MediaKind.OTHER, PORTRAITS[k % PORTRAITS.size], 2025, min, null)
        }
    }

    /**
     * Fokus's details in variant E (owner 2026-12-06) show the extras as a tab of their own: Aurora (the series with its
     * seasons) and Orion (the started film) have some too, each with its kind as the line under it.
     */
    private val orionExtras: List<Item> by lazy {
        listOf(t("demo.media.extra_making_of") to 18, t("demo.media.extra_behind") to 9, t("demo.media.extra_deleted") to 7)
            .mapIndexed { k, (name, min) ->
                Item("m1:extra$k", name, MediaKind.OTHER, POSTER_ART[(k + 1) % POSTER_ART.size], 2021, min, null, subtitle = t("demo.media.extra_kind"))
            }
    }

    private val auroraExtras: List<Item> by lazy {
        listOf(Triple(t("demo.media.trailer_season", 3), t("action.trailer"), 2), Triple(t("demo.media.trailer_season", 2), t("action.trailer"), 2),
            Triple(t("demo.media.extra_behind"), t("demo.media.extra_kind"), 13), Triple(t("demo.media.extra_talk"), t("demo.media.extra_interview"), 18))
            .mapIndexed { k, (name, kind, min) ->
                Item("s0:extra$k", name, MediaKind.OTHER, SEASON_ART[k % SEASON_ART.size], 2024, min, null, subtitle = kind)
            }
    }

    private fun extrasOf(item: Item): List<Item> = when (item.id) {
        movies[0].id -> extras
        movies[1].id -> orionExtras
        series[0].id -> auroraExtras
        else -> emptyList()
    }

    /** f5's studios (movies) and made-up networks (series). */
    private val STUDIOS = listOf("Studio Seeland", "Alpenfilm", "Lumen & Co.", "Föhn Studios", "Bergwerk Film", "Glarner Filmhaus",
        "Weitblick Media", "Silberfaden", "Kino Aare", "Nordwand Film")
    private val NETWORKS = listOf("Kanal Seeland", "Alpen TV", "Nordwelle", "Talfunk")

    private fun studioId(item: Item) = if (item.studio < 0) null else (if (item.kind == MediaKind.SERIES) "nw" else "st") + item.studio

    override fun studios(kind: MediaKind): List<Studio> {
        val names = if (kind == MediaKind.SERIES) NETWORKS else STUDIOS
        val list = all(kind)
        return names.indices.mapNotNull { k ->
            val of = list.filter { it.studio == k }
            if (of.isEmpty()) null else Studio(studioId(of[0])!!, names[k], of.size, of.take(3).map { Images.ART + it.art })
        }.sortedWith(compareByDescending<Studio> { it.count }.thenBy { it.name })
    }

    override fun ageRatings(kind: MediaKind): List<String> = all(kind).mapNotNull { it.ageRating }.distinct()

    override fun seasons(seriesId: String): List<Season> {
        val s = series.firstOrNull { it.id == seriesId } ?: return emptyList()
        return (1..seasonsOf(series.indexOf(s))).map { n ->
            val eps = episodes["$seriesId:$n"].orEmpty()
            // c1's season cards: lake, landscape, aurora (other series: the card cycle).
            Season("$seriesId:$n", seriesId, n, t("media.season", n), eps.size, eps.count { !it.played },
                image = Images.ART + if (s === series[0]) SEASON_ART[(n - 1) % SEASON_ART.size] else tile(n + series.indexOf(s)),
                // c1's seasons have descriptions of their own (the others show their next episode's).
                overview = if (s === series[0]) t("demo.media.aurora_season", n) else "")
        }
    }

    override fun episodes(seriesId: String, seasonId: String?): List<MediaItem> =
        // The player's own demo series (its test clips: the menu's Folgen and ⏮).
        if (seriesId == ch.pburkhalter.navitv.player.DemoMedia.SERIES) ch.pburkhalter.navitv.player.DemoMedia.episodes()
        else if (seasonId != null) episodes[seasonId].orEmpty()
        else seriesEpisodes(seriesId)

    /**
     * Like Jellyfin's Next Up: the started episode, else the one after the last watched (the first when none was);
     * null when every episode is watched.
     */
    override fun nextUp(seriesId: String): MediaItem? {
        val all = seriesEpisodes(seriesId)
        all.firstOrNull { it.progress in 0.01f..0.95f && !it.played }?.let { return it }
        val last = all.indexOfLast { it.played }
        return all.drop(last + 1).firstOrNull { !it.played }
    }

    /** Every series with a watched or started episode and one to come, the last watched first, without the hidden. */
    override fun nextUpList(limit: Int): List<MediaItem> = series
        .filter { s -> seriesEpisodes(s.id).any { it.played || it.progress >= 0.01f } }
        .sortedByDescending { it.lastPlayedAt }
        .mapNotNull { s -> nextUp(s.id)?.takeIf { e -> shown(s.id, e.id) } }
        .take(limit)

    /** Whether [episodeId] shows for [seriesId] in "Als Nächstes": hidden while it is the one hidden; another one ends that. */
    private fun shown(seriesId: String, episodeId: String): Boolean {
        val hidden = hiddenNextUp[seriesId] ?: return true
        if (hidden == episodeId) return false
        hiddenNextUp.remove(seriesId)
        return true
    }

    override fun hideNextUp(seriesId: String, episodeId: String) { hiddenNextUp[seriesId] = episodeId }

    override fun setFavorite(id: String, favorite: Boolean) {
        if (favorite) favorites += id else favorites -= id
    }

    /** A series or season marks its episodes; every mark forgets the position. */
    override fun setPlayed(id: String, played: Boolean) {
        val targets = when {
            series.any { it.id == id } -> seriesEpisodes(id)
            episodes.containsKey(id) -> episodes.getValue(id)
            else -> listOfNotNull(find(id))
        }
        for (t in targets) { marks[t.id] = played; resets -= t.id }
    }

    override fun resetProgress(id: String) { resets += id }

    /** Back to the catalog as made up (tests). */
    internal fun forget() { marks.clear(); resets.clear(); hiddenNextUp.clear(); favorites.clear() }

    // Navi's player plays local test clips (DemoMedia: emulator only).
    override val canStream: Boolean get() = true

    override fun playback(itemId: String, device: ch.pburkhalter.navitv.core.PlaybackDevice, startMs: Long, audioIndex: Int?,
                          subtitleIndex: Int?, fallback: ch.pburkhalter.navitv.core.PlaybackFallback,
    ): ch.pburkhalter.navitv.core.PlaybackSource =
        ch.pburkhalter.navitv.player.DemoMedia.playback(itemId, device, startMs, audioIndex, subtitleIndex, fallback)

    override fun report(report: ch.pburkhalter.navitv.core.PlaybackReport) = ch.pburkhalter.navitv.player.DemoMedia.report(report)
}
