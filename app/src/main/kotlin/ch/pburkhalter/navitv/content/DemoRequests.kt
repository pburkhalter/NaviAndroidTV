package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.Availability
import ch.pburkhalter.navitv.core.DiscoverList
import ch.pburkhalter.navitv.core.DiscoverPage
import ch.pburkhalter.navitv.core.RequestGenre
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.IssueKind
import ch.pburkhalter.navitv.core.MediaIssue
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaRequest
import ch.pburkhalter.navitv.core.MediaRequests
import ch.pburkhalter.navitv.core.PluginStatus
import ch.pburkhalter.navitv.core.RequestDetails
import ch.pburkhalter.navitv.core.RequestSeason
import ch.pburkhalter.navitv.core.RequestState
import ch.pburkhalter.navitv.core.RequestTitle
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Images

/**
 * Made-up requests (config `ui.demo`, H2 drafts s1–s4): the demo library's titles as the service sees them (available;
 * Aurora's season 4 still to come, Nordlicht's season 3 missing and 4 to come), titles only the service knows
 * („Nordkap“, „Nordstern“ …), the requests of s3 and the person's own new ones, approved at once like the owner's
 * server. Steady while the process runs.
 */
object DemoRequests : MediaRequests {
    override val id = "demo-requests"
    override val name: String get() = t("demo.requests.name")
    override val description: String get() = t("demo.requests.name")

    override fun status() = PluginStatus(true, t("common.ready"))

    private const val DAY_MS = 24 * 3600_000L
    private const val MIN_MS = 60_000L
    private val NOW = System.currentTimeMillis()

    /** Titles only the service knows: name, kind, year, art of the card cycle, availability, download. */
    private class Extra(val tmdb: Int, val title: String, val kind: MediaKind, val year: Int, val art: Int,
                        val status: Availability, val progress: Float = -1f, val seasons: Int = 0)

    private val EXTRAS = listOf(
        Extra(30001, "Nordkap", MediaKind.MOVIE, 2025, 3, Availability.PROCESSING),
        Extra(30002, "Nordstern", MediaKind.SERIES, 2023, 1, Availability.PROCESSING, 0.45f, seasons = 2),
        Extra(30003, "Nordwärts", MediaKind.MOVIE, 2024, 4, Availability.UNKNOWN),
        Extra(30004, "Der Nordpfad", MediaKind.MOVIE, 2021, 5, Availability.UNKNOWN),
        Extra(30005, "Weissgrat", MediaKind.SERIES, 2022, 6, Availability.REQUESTED, seasons = 4),
        Extra(30006, "Gletscherzeit", MediaKind.MOVIE, 2026, 7, Availability.UNKNOWN),
        Extra(30007, "Talwärts", MediaKind.SERIES, 2026, 8, Availability.UNKNOWN, seasons = 1),
        Extra(30008, "Polarlicht", MediaKind.MOVIE, 2026, 9, Availability.UNKNOWN),
        Extra(30009, "Seeblick", MediaKind.SERIES, 2024, 2, Availability.UNKNOWN, seasons = 3),
        Extra(30010, "Bergfeuer", MediaKind.MOVIE, 2026, 0, Availability.UNKNOWN),
    )

    /** The person's own requests and reports (new ones first); s3's to begin with. */
    private val requests = ArrayList<MediaRequest>()
    private val issues = ArrayList<MediaIssue>()
    /** Seasons asked for per title key (their cards then say so); a film: {0}. */
    private val asked = HashMap<String, MutableSet<Int>>()
    /** Films asked for in 4K. */
    private val asked4k = HashSet<String>()
    /** The library's 4K films: the service has their 4K version. */
    private val uhd: Set<String> by lazy {
        DemoLibrary.items(ch.pburkhalter.navitv.core.MediaQuery(MediaKind.MOVIE, uhd = true, limit = 200)).items.map { it.id }.toSet()
    }
    private var nextId = 100

    init {
        requests += MediaRequest(1, extra(30002), listOf(2), requestedAt = NOW - 5 * DAY_MS, state = RequestState.APPROVED,
            progress = 0.62f, minutesLeft = 14)
        requests += MediaRequest(2, extra(30005), listOf(3, 4), requestedAt = NOW - 5 * MIN_MS, state = RequestState.PENDING)
        requests += MediaRequest(4, extra(30001), is4k = true, requestedAt = NOW - 11 * DAY_MS, state = RequestState.APPROVED)
        asked["tv:30002"] = mutableSetOf(2)
        asked["tv:30005"] = mutableSetOf(3, 4)
    }

    /** The library's own titles as the service sees them (Lichtfall's request of s3 among them). */
    private fun libraryTitles(): List<MediaItem> =
        DemoLibrary.items(ch.pburkhalter.navitv.core.MediaQuery(MediaKind.MOVIE, limit = 200)).items +
            DemoLibrary.items(ch.pburkhalter.navitv.core.MediaQuery(MediaKind.SERIES, limit = 200)).items

    /**
     * A library title as the service sees it: Aurora and Nordlicht partly there, Still Water too although the library has
     * both its seasons (the service's scan lags: the details must still show it whole), every other one available; a
     * film's 4K version only for the library's 4K films („4K anfragen“ on the others).
     */
    private fun fromLibrary(i: MediaItem): RequestTitle {
        val key = RequestTitle.keyOf(i.kind, i.tmdbId)
        val status = when (i.tmdbId) {
            AURORA, NORDLICHT, STILL_WATER -> Availability.PARTIAL
            else -> Availability.AVAILABLE
        }
        val status4k = when {
            i.kind != MediaKind.MOVIE -> Availability.UNKNOWN
            i.id in uhd -> Availability.AVAILABLE
            key in asked4k -> Availability.PROCESSING
            else -> Availability.UNKNOWN
        }
        return RequestTitle(i.kind, i.tmdbId, i.title, i.year, i.overview, i.image(ImageKind.POSTER, 400), i.image(ImageKind.BACKDROP, 1280),
            status = status, status4k = status4k, libraryId = i.id)
    }

    private fun extra(tmdb: Int): RequestTitle {
        val e = EXTRAS.first { it.tmdb == tmdb }
        val art = Images.ART + Images.ART_TILE + e.art
        val key = RequestTitle.keyOf(e.kind, e.tmdb)
        val status = if (e.status == Availability.UNKNOWN && asked.containsKey(key)) Availability.PROCESSING else e.status
        return RequestTitle(e.kind, e.tmdb, e.title, e.year, t("demo.requests.overview"), art, art, status,
            progress = if (status == Availability.PROCESSING) e.progress else -1f)
    }

    private fun all(): List<RequestTitle> = EXTRAS.map { extra(it.tmdb) } + libraryTitles().filter { it.tmdbId > 0 }.map(::fromLibrary)

    override fun search(query: String): List<RequestTitle> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        return all().filter { it.title.contains(q, ignoreCase = true) }.sortedBy { !it.title.startsWith(q, ignoreCase = true) }.take(20)
    }

    override fun discover(list: DiscoverList, page: Int, genreId: Int?): DiscoverPage {
        if (page > 1) return DiscoverPage(emptyList())
        val lib = libraryTitles().filter { it.tmdbId > 0 }.map(::fromLibrary)
        val extras = EXTRAS.map { extra(it.tmdb) }
        return DiscoverPage(when (list) {
            DiscoverList.TRENDING -> listOf(lib[2], extras[3], extras[0], extras[2], lib.first { it.kind == MediaKind.SERIES }, lib[5], extras[8], lib[9])
            DiscoverList.POPULAR_MOVIES, DiscoverList.POPULAR_SERIES -> (lib + extras).filter { it.kind == list.kind }
            DiscoverList.UPCOMING_MOVIES -> extras.filter { it.kind == MediaKind.MOVIE && it.year >= 2026 }
            DiscoverList.UPCOMING_SERIES -> extras.filter { it.kind == MediaKind.SERIES && it.status == Availability.UNKNOWN }
        })
    }

    override fun genres(kind: MediaKind): List<RequestGenre> = listOf(
        28 to t("requests.genre.action"), 18 to t("requests.genre.drama"),
        878 to t("requests.genre.scifi"), 99 to t("requests.genre.documentary"),
    ).mapIndexed { index, (id, name) -> RequestGenre(id, name, "art:tile/$index", kind) }


    override fun details(kind: MediaKind, tmdbId: Int): RequestDetails? {
        val t = all().firstOrNull { it.kind == kind && it.tmdbId == tmdbId } ?: return null
        val key = t.key
        val seasons = if (kind != MediaKind.SERIES) emptyList() else seasonsOf(t, asked[key].orEmpty())
        return RequestDetails(t, seasons, can4k = true, partial = true, mediaId = tmdbId)
    }

    /**
     * Every second title only the service knows has a trailer on the web (an address of the demo library's kind: the
     * TV's view intent opens it where an app takes it, else Navi says no app can).
     */
    override fun trailer(kind: MediaKind, tmdbId: Int): String? =
        EXTRAS.firstOrNull { it.tmdb == tmdbId && it.kind == kind && it.tmdb % 2 == 0 }?.let { "https://www.example.com/trailer/${it.tmdb}" }

    /**
     * A series' seasons: the library's (available), Aurora's season 4 from the date of its next episode, Nordlicht's
     * missing season 3 and coming season 4; titles only the service knows have theirs.
     */
    private fun seasonsOf(t: RequestTitle, asked: Set<Int>): List<RequestSeason> {
        fun s(n: Int, episodes: Int, have: Boolean, air: Long = NOW - 400 * DAY_MS) = RequestSeason(n, episodes,
            when { have -> Availability.AVAILABLE; n in asked -> Availability.PROCESSING; else -> Availability.UNKNOWN }, air)
        val own = t.libraryId?.let { id -> DemoLibrary.seasons(id) }.orEmpty()
        return when (t.tmdbId) {
            AURORA -> own.map { s(it.number, it.episodeCount, true) } + s(own.size + 1, 8, false, NOW + 46 * DAY_MS)
            NORDLICHT -> own.map { s(it.number, it.episodeCount, true) } + s(own.size + 1, 5, false) + s(own.size + 2, 6, false, NOW + 60 * DAY_MS)
            // The service has not seen the library's season 2 yet.
            STILL_WATER -> own.map { s(it.number, it.episodeCount, it.number < 2) }
            else -> if (own.isNotEmpty()) own.map { s(it.number, it.episodeCount, true) }
                else (1..(EXTRAS.firstOrNull { it.tmdb == t.tmdbId }?.seasons ?: 1)).map { s(it, 6 + it, false) }
        }
    }

    override fun request(kind: MediaKind, tmdbId: Int, seasons: List<Int>?, is4k: Boolean): String? = synchronized(this) {
        val d = details(kind, tmdbId) ?: return t("demo.requests.unknown")
        val key = d.title.key
        val open = d.seasons.filter { it.status == Availability.UNKNOWN }.map { it.number }
        val want = if (kind == MediaKind.SERIES) (seasons ?: open).filter { it in open } else emptyList()
        if (kind == MediaKind.SERIES && want.isEmpty()) return t("demo.requests.nothing_left")
        if (kind == MediaKind.MOVIE && is4k) {
            if (d.title.status4k != Availability.UNKNOWN) return t("demo.requests.exists")
            asked4k += key
        } else {
            if (kind == MediaKind.MOVIE && d.title.status != Availability.UNKNOWN) return t("demo.requests.exists")
            asked.getOrPut(key) { HashSet() } += want.ifEmpty { listOf(0) }
        }
        requests.add(0, MediaRequest(nextId++, details(kind, tmdbId)!!.title, want, is4k, System.currentTimeMillis(), RequestState.APPROVED))
        null
    }

    override fun myRequests(): List<MediaRequest> = synchronized(this) {
        // Lichtfall (s3): available since yesterday, in the library.
        val lichtfall = libraryTitles().firstOrNull { it.title == "Lichtfall" }?.let(::fromLibrary)
        val list = requests.map { r ->
            val now = if (r.title.libraryId == null && EXTRAS.any { it.tmdb == r.title.tmdbId }) extra(r.title.tmdbId) else r.title
            MediaRequest(r.id, RequestTitle(now.kind, now.tmdbId, now.title, now.year, now.overview, now.poster, now.backdrop,
                if (r.progress >= 0f) Availability.PROCESSING else now.status, progress = r.progress), r.seasons, r.is4k, r.requestedAt, r.state,
                r.progress, r.minutesLeft)
        }
        val avail = lichtfall?.let { listOf(MediaRequest(3, it, requestedAt = NOW - 9 * DAY_MS, state = RequestState.COMPLETED, availableAt = NOW - DAY_MS)) }.orEmpty()
        // s3's order: what downloads first, then the newest.
        (list + avail).sortedWith(compareByDescending<MediaRequest> { it.progress >= 0f }.thenByDescending { it.requestedAt })
    }

    /** The demo's household may see everyone's requests (the bell's „Meine · Alle“). */
    override fun seesAllRequests(): Boolean = true

    /**
     * The bell's titles (owner 2026-12-04): Lichtfall (available since yesterday: the first sync takes it as known), then
     * two of the person's own and one of Leo's arrive [ARRIVE_MS] after the start, so the list shows „Jetzt verfügbar“
     * once the bell is opened.
     */
    override fun availableRequests(everyone: Boolean, named: (Int) -> Boolean): List<MediaRequest> = synchronized(this) {
        val now = System.currentTimeMillis()
        val films = libraryTitles().filter { it.kind == MediaKind.MOVIE && it.tmdbId > 0 && it.title != "Lichtfall" }
        val series = libraryTitles().firstOrNull { it.kind == MediaKind.SERIES && it.tmdbId > 0 && DemoLibrary.seasons(it.id).size >= 2 }
        val out = ArrayList<MediaRequest>()
        myRequests().filter { it.state == RequestState.COMPLETED }.forEach { out += it }
        fun arriving(id: Int, i: MediaItem?, delay: Long, seasons: List<Int> = emptyList(), by: String = "", mine: Boolean = true) {
            if (i == null || now < NOW + delay) return
            out += MediaRequest(id, fromLibrary(i).let { t -> RequestTitle(t.kind, t.tmdbId, t.title, t.year, t.overview, t.poster, t.backdrop,
                Availability.AVAILABLE, libraryId = t.libraryId) }, seasons, requestedAt = NOW - 3 * DAY_MS, state = RequestState.COMPLETED,
                availableAt = NOW + delay, requestedBy = by, requesterAccount = if (mine) "" else "demo-leo", mine = mine)
        }
        arriving(501, films.getOrNull(0), ARRIVE_MS)
        arriving(502, series, ARRIVE_MS + 5_000, listOf(2))
        if (everyone) arriving(503, films.getOrNull(1), ARRIVE_MS + 10_000, by = "Leo", mine = false)
        out.sortedByDescending { it.availableAt }
    }

    override fun myIssues(): List<MediaIssue> = synchronized(this) {
        val aurora = libraryTitles().firstOrNull { it.tmdbId == AURORA }?.let(::fromLibrary)
        issues + listOfNotNull(aurora?.let { MediaIssue(1, it, IssueKind.AUDIO, 2, 4, NOW - 2 * MIN_MS) })
    }

    override fun reportIssue(kind: MediaKind, tmdbId: Int, issue: IssueKind, season: Int, episode: Int, message: String): String? = synchronized(this) {
        val d = details(kind, tmdbId) ?: return t("demo.requests.unknown")
        issues.add(0, MediaIssue(nextId++, d.title, issue, season, episode, System.currentTimeMillis()))
        null
    }

    /** When the bell's demo titles arrive after the start. */
    private const val ARRIVE_MS = 20_000L
    private const val AURORA = 20_000
    private const val NORDLICHT = 20_001
    /** Still Water (s2): the service's scan has not seen its season 2. */
    private const val STILL_WATER = 20_002
}
