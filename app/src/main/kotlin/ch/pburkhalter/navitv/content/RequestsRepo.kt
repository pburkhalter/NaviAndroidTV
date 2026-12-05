package ch.pburkhalter.navitv.content

import android.content.Context
import ch.pburkhalter.navitv.core.Availability
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.DiscoverList
import ch.pburkhalter.navitv.core.DiscoverPage
import ch.pburkhalter.navitv.core.RequestGenre
import ch.pburkhalter.navitv.core.IssueKind
import ch.pburkhalter.navitv.core.MediaIssue
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaRequest
import ch.pburkhalter.navitv.core.MediaRequests
import ch.pburkhalter.navitv.core.RequestDetails
import ch.pburkhalter.navitv.core.RequestState
import ch.pburkhalter.navitv.core.RequestTitle
import ch.pburkhalter.navitv.plugins.PluginRegistry
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Requests for the pages (owner 2026-11-29, Ansehen phase 4, H2; docs/design.md → Anfragen): the request service
 * ([PluginRegistry.requests]: Seerr, with `ui.demo` [DemoRequests] while none is ready) behind one [AsyncCache] like
 * [MediaRepo]. Nothing of it shows unless [ready]. A request or a reported problem drops what it changes ("rq.mine",
 * "rq.details:"), and [changes] counts up so a page shown again asks anew. Another profile drops everything
 * ([accountChanged]: each profile has its own Seerr login).
 */
object RequestsRepo {
    private const val TAG = "NaviRequests"
    private const val TTL_MS = 2 * 60_000L
    private const val MAX_ENTRIES = 60
    private const val WAIT_S = 30L

    /** The person's requests and reported problems, the newest first. */
    class Mine(val requests: List<MediaRequest>, val issues: List<MediaIssue>)

    private val cache = AsyncCache(TAG, TTL_MS, MAX_ENTRIES)
    private var source: MediaRequests? = null

    /** Counts the requests and reports made (a page that showed an older count asks again). Main thread. */
    var changes = 0
        private set

    val lastError: String? get() = cache.lastError

    /** The service in use, or null (none set up, or not ready). Cheap, any thread. */
    fun service(ctx: Context): MediaRequests? = service()

    private fun service(): MediaRequests? = PluginRegistry.requests()?.takeIf { it.status().ready }

    /** Requests can be made now: their section, buttons and search row show only then. Cheap, any thread. */
    fun ready(): Boolean = service() != null

    private fun current(ctx: Context): MediaRequests? {
        val s = service(ctx)
        if (s !== source) { source = s; cache.drop() }
        return s
    }

    private fun <T> fetch(ctx: Context, key: String, cb: (T?) -> Unit, force: Boolean = false, block: (MediaRequests) -> T?) {
        val s = current(ctx) ?: return cb(null)
        cache.get(key, cb, force) { block(s) }
    }

    /** Films and series by name, also outside the library ([cb] null: failed). */
    fun search(ctx: Context, query: String, cb: (List<RequestTitle>?) -> Unit) {
        val q = query.trim()
        if (q.isEmpty()) return cb(emptyList())
        fetch(ctx, "rq.search:" + q.lowercase(), cb) { it.search(q) }
    }

    fun discover(ctx: Context, list: DiscoverList, page: Int, genreId: Int?, cb: (DiscoverPage?) -> Unit) =
        fetch(ctx, "rq.discover:$list:$page:$genreId", cb) { it.discover(list, page, genreId) }

    fun genres(ctx: Context, kind: MediaKind, cb: (List<RequestGenre>?) -> Unit) =
        fetch(ctx, "rq.genres:$kind", cb) { it.genres(kind) }

    fun details(ctx: Context, kind: MediaKind, tmdbId: Int, cb: (RequestDetails?) -> Unit) {
        if (tmdbId <= 0) return cb(null)
        fetch(ctx, "rq.details:" + RequestTitle.keyOf(kind, tmdbId), cb) { it.details(kind, tmdbId) }
    }

    /** A title's trailer on the web (its own page asks: it may take the service further calls); [cb] null: none. */
    fun trailer(ctx: Context, kind: MediaKind, tmdbId: Int, cb: (String?) -> Unit) {
        if (tmdbId <= 0) return cb(null)
        fetch(ctx, "rq.trailer:" + RequestTitle.keyOf(kind, tmdbId), cb) { it.trailer(kind, tmdbId) }
    }

    /** The person's requests and problems; [force] asks again (the list opened, a pull). */
    fun mine(ctx: Context, cb: (Mine?) -> Unit, force: Boolean = false) =
        fetch(ctx, "rq.mine", cb, force) { Mine(it.myRequests(), it.myIssues()) }

    /** The last answer of [mine], also an old one (Start, the details' chips), or null. Main thread. */
    fun lastMine(): Mine? = cache.last("rq.mine")

    /** Asks for a title; [cb] null when done, else why not in the person's words. */
    fun request(ctx: Context, kind: MediaKind, tmdbId: Int, seasons: List<Int>?, is4k: Boolean, cb: (String?) -> Unit) =
        change(ctx, cb) { it.request(kind, tmdbId, seasons, is4k) }

    fun report(ctx: Context, kind: MediaKind, tmdbId: Int, issue: IssueKind, season: Int, episode: Int, message: String, cb: (String?) -> Unit) =
        change(ctx, cb) { it.reportIssue(kind, tmdbId, issue, season, episode, message) }

    private fun change(ctx: Context, cb: (String?) -> Unit, block: (MediaRequests) -> String?) {
        val s = current(ctx) ?: return cb(ch.pburkhalter.navitv.core.t("requests.unavailable"))
        Bg.io.execute {
            val answer = try { block(s) } catch (e: Exception) {
                android.util.Log.w(TAG, "change: ${e.message}")
                ch.pburkhalter.navitv.core.net.Errors.text(e)
            }
            Bg.main.post {
                if (answer == null) changed()
                cb(answer)
            }
        }
    }

    /** What a request or report changes goes; the pages ask again. Main thread. */
    private fun changed() {
        cache.drop { it == "rq.mine" || it.startsWith("rq.details:") || it.startsWith("rq.search:") || it.startsWith("rq.discover:") }
        changes++
    }

    /** Another profile is active: its own login, its own requests. Main thread. */
    fun accountChanged() { cache.drop(); changes++ }

    fun trim() = cache.drop()

    // ---- words shared by the pages and the API -----------------------------------------------------------------------

    /** Whether the library has [t] in full (its own item is enough when the service has no word yet). */
    fun available(t: RequestTitle): Boolean = t.status == Availability.AVAILABLE

    /** A title the person can still ask for (nothing of it on the way or there). */
    fun requestable(t: RequestTitle): Boolean = t.status == Availability.UNKNOWN || t.status == Availability.PARTIAL

    /** A request that is still under way (Meine Anfragen → Laufend). */
    fun running(r: MediaRequest): Boolean =
        r.state != RequestState.DECLINED && r.state != RequestState.FAILED && r.title.status != Availability.AVAILABLE

    /** A request that went wrong (Probleme, with the reported problems). */
    fun failed(r: MediaRequest): Boolean = r.state == RequestState.DECLINED || r.state == RequestState.FAILED

    // ---- blocking, for the API (a worker thread) -------------------------------------------------------------------------

    fun searchBlocking(ctx: Context, query: String): List<RequestTitle>? = await { cb -> search(ctx, query, cb) }

    fun detailsBlocking(ctx: Context, kind: MediaKind, tmdbId: Int): RequestDetails? = await { cb -> details(ctx, kind, tmdbId, cb) }

    fun mineBlocking(ctx: Context): Mine? = await { cb -> mine(ctx, cb, force = true) }

    /** [request] waited for: null when done, else why not. */
    fun requestBlocking(ctx: Context, kind: MediaKind, tmdbId: Int, seasons: List<Int>?, is4k: Boolean): String? =
        awaitChange { cb -> request(ctx, kind, tmdbId, seasons, is4k, cb) }

    private fun <T> await(ask: ((T?) -> Unit) -> Unit): T? {
        val done = CountDownLatch(1)
        var answer: T? = null
        Bg.main.post { ask { answer = it; done.countDown() } }
        if (!done.await(WAIT_S, TimeUnit.SECONDS)) throw IOException("The request service did not answer in $WAIT_S s.")
        return answer
    }

    private fun awaitChange(ask: ((String?) -> Unit) -> Unit): String? {
        val done = CountDownLatch(1)
        var answer: String? = null
        Bg.main.post { ask { answer = it; done.countDown() } }
        if (!done.await(WAIT_S, TimeUnit.SECONDS)) throw IOException("The request service did not answer in $WAIT_S s.")
        return answer
    }
}
