package ch.pburkhalter.navitv.core

/*
 * Requests (owner 2026-11-29, Ansehen phase 4, H2): a service that brings missing films and series into the library
 * (Seerr). Titles are numbered as TMDB numbers them, so they can be named before the library has them.
 */

/** Whether a title is in the library or on its way. */
enum class Availability { UNKNOWN, REQUESTED, PROCESSING, PARTIAL, AVAILABLE, BLOCKED }

/**
 * A title as the request service knows it: [kind] MOVIE or SERIES, its TMDB number, the pictures' addresses (any
 * size the service chose), its [status] (and [status4k]), [progress] 0..1 while it downloads (-1: nothing known) and
 * [libraryId], the library's own item when the library has it.
 */
class RequestTitle(
    val kind: MediaKind,
    val tmdbId: Int,
    val title: String,
    val year: Int = 0,
    val overview: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val status: Availability = Availability.UNKNOWN,
    val status4k: Availability = Availability.UNKNOWN,
    val progress: Float = -1f,
    val libraryId: String? = null,
) {
    /** "movie:603", "tv:1399". */
    val key: String get() = keyOf(kind, tmdbId)

    companion object {
        fun keyOf(kind: MediaKind, tmdbId: Int) = (if (kind == MediaKind.SERIES) "tv:" else "movie:") + tmdbId
    }
}

/** A series' season as the request service sees it: its episodes, whether the library has it, when it airs (ms, 0 = unknown). */
class RequestSeason(val number: Int, val episodes: Int, val status: Availability, val airDate: Long = 0L)

/**
 * A title's details for a request: its seasons (series), whether 4K can be asked for ([can4k]), whether single
 * seasons can ([partial]; else a series is asked for whole), [mediaId] the service's own number of it (0: it does not
 * know the title yet, so no issue can be reported).
 */
class RequestDetails(
    val title: RequestTitle,
    val seasons: List<RequestSeason> = emptyList(),
    val can4k: Boolean = false,
    val partial: Boolean = true,
    val mediaId: Int = 0,
)

/** A request's state at the service. */
enum class RequestState { PENDING, APPROVED, DECLINED, FAILED, COMPLETED }

/**
 * One of the person's requests: [seasons] asked for (empty: a film or every season), [progress] 0..1 while it
 * downloads (-1: nothing known) with [minutesLeft] (-1 unknown), [availableAt] when it became available (0 unknown).
 * Who asked ([MediaRequests.availableRequests] also lists other people's): [requestedBy] the service's name of the
 * person ("" unknown), [requesterAccount] the media-library account behind it ("" unknown), [mine] whether it is the
 * active profile's own.
 */
class MediaRequest(
    val id: Int,
    val title: RequestTitle,
    val seasons: List<Int> = emptyList(),
    val is4k: Boolean = false,
    val requestedAt: Long = 0L,
    val state: RequestState = RequestState.PENDING,
    val progress: Float = -1f,
    val minutesLeft: Int = -1,
    val availableAt: Long = 0L,
    val requestedBy: String = "",
    val requesterAccount: String = "",
    val mine: Boolean = true,
)

/** What a reported problem is about (Seerr's issue types 1–4). */
enum class IssueKind { VIDEO, AUDIO, SUBTITLES, OTHER }

/** A problem the person reported ([season]/[episode] 0: the whole title). */
class MediaIssue(
    val id: Int,
    val title: RequestTitle,
    val kind: IssueKind,
    val season: Int = 0,
    val episode: Int = 0,
    val createdAt: Long = 0L,
    val open: Boolean = true,
)

/** The service's suggestion lists. */
enum class DiscoverList(val kind: MediaKind?) {
    TRENDING(null), POPULAR_MOVIES(MediaKind.MOVIE), POPULAR_SERIES(MediaKind.SERIES),
    UPCOMING_MOVIES(MediaKind.MOVIE), UPCOMING_SERIES(MediaKind.SERIES)
}

class DiscoverPage(val titles: List<RequestTitle>, val hasMore: Boolean = false)

data class RequestGenre(val id: Int, val name: String, val backdrop: String?, val kind: MediaKind)

/**
 * A request service (Seerr). Every call is blocking (a worker) and per the active profile's own login. Errors throw
 * (network, an expired login the plugin could not renew); [request] and [reportIssue] answer null when done, else why
 * not in the person's words.
 */
interface MediaRequests : Plugin {
    /** Films and series by name, also those the library does not have. */
    fun search(query: String): List<RequestTitle>

    fun discover(list: DiscoverList, page: Int = 1, genreId: Int? = null): DiscoverPage

    fun genres(kind: MediaKind): List<RequestGenre>

    /** [kind] MOVIE or SERIES; null when the service does not know the title. */
    fun details(kind: MediaKind, tmdbId: Int): RequestDetails?

    /**
     * The title's trailer on the web (a YouTube address a view intent opens; owner 2026-12-05), null: none known. In the
     * display language first, else the title's original language, else English; in each a trailer before a teaser.
     * Asked only by a title's own page (it may take further calls); blocking.
     */
    fun trailer(kind: MediaKind, tmdbId: Int): String? = null

    /** Asks for a film, or for a series' [seasons] (null: every season); [is4k] the 4K version. */
    fun request(kind: MediaKind, tmdbId: Int, seasons: List<Int>?, is4k: Boolean): String?

    /** The person's own requests, the newest first. */
    fun myRequests(): List<MediaRequest>

    /** The problems the person reported, the newest first. */
    fun myIssues(): List<MediaIssue>

    /**
     * Whether the active profile's login may see everyone's requests (Seerr: an admin, „Manage requests“ or „View
     * requests“); the bell's filter „Alle“ shows only then. Blocking.
     */
    fun seesAllRequests(): Boolean = false

    /**
     * Requests whose titles the library has now (a film, or a series' asked-for seasons), the latest change first, one
     * page at most (the bell, owner 2026-12-04); [everyone] also other people's (only with [seesAllRequests]). [named]
     * says which request ids need their title's name and pictures (a lookup each where the service does not send them);
     * the others may come with the number alone. Their [RequestTitle.status] is [Availability.AVAILABLE]. Blocking.
     */
    fun availableRequests(everyone: Boolean, named: (Int) -> Boolean = { true }): List<MediaRequest> =
        myRequests().filter { it.title.status == Availability.AVAILABLE }

    /** Reports a problem with a title the service knows ([season]/[episode] 0: the whole title). */
    fun reportIssue(kind: MediaKind, tmdbId: Int, issue: IssueKind, season: Int, episode: Int, message: String): String?
}
