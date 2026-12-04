package ch.pburkhalter.navitv.content

import android.content.Context
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.MusicItem
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.MusicService
import ch.pburkhalter.navitv.core.Room
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.core.t
import org.json.JSONArray

/**
 * The search across Navi's areas (docs/design.md → Suche): media ([MediaRepo]'s library), music (every ready
 * [ch.pburkhalter.navitv.core.MusicService], [MusicRepo]) and the home (rooms and devices by name, [HomeRepo]). UI-free.
 * A [Session] takes the query as it is typed: it waits [DEBOUNCE_MS] after the last change, asks every source on a
 * worker thread at once and hands each answer to the page as it comes (main thread); answers to an older query are
 * dropped. The last [RECENT] searches that led somewhere are kept on the box ("Zuletzt gesucht").
 */
object SearchRepo {
    private const val TAG = "NaviSearch"
    const val DEBOUNCE_MS = 300L
    const val RECENT = 5
    private const val PER_SOURCE = 20
    private const val PREFS = "navi_search"

    enum class Kind { MEDIA, MUSIC, ROOM, DEVICE, REQUEST }

    /** One hit: [title], a kind word ("Film", "Album", "Raum"), an image URL, and what it is ([media], [music] …). */
    class Hit(
        val kind: Kind, val title: String, val what: String, val image: String?,
        val media: MediaItem? = null, val music: MusicEntry? = null, val room: Room? = null, val device: String? = null,
        /** A title the library does not have, as the request service knows it (H2: „Nicht in der Bibliothek“). */
        val request: ch.pburkhalter.navitv.core.RequestTitle? = null,
    )

    /**
     * What a query found so far: the hits in the order media, music, home; [done] when every source answered;
     * [failures] why the sources that could not be asked failed, in the UI language ([Errors.text]; each reason once), so
     * a search that found nothing because the library is down says so instead of „Keine Treffer“.
     */
    class Results(val query: String, val hits: List<Hit>, val done: Boolean, val failures: List<String> = emptyList())

    /**
     * One search page's typing: [query] on every change, [onResults] with every partial answer. [requestsOnly]: the
     * request service alone, every title it finds (Anfragen's search, H2); else its titles the library lacks come last.
     */
    class Session(private val ctx: Context, private val onResults: (Results) -> Unit) {
        @Volatile private var gen = 0
        private var q = ""
        var requestsOnly = false
        private val parts = arrayOfNulls<List<Hit>>(4)
        /** Per source: why it failed (UI language), null = it answered. */
        private val errors = arrayOfNulls<String>(4)
        private var waiting = 0
        /** Devices the home was asked for in this session and did not know: not asked again at every keystroke. */
        private val unknown = HashSet<String>()

        private val run = Runnable { start() }

        /** The query changed: asked [DEBOUNCE_MS] after the last change; "" clears at once. */
        fun query(text: String) {
            q = text.trim()
            gen++
            Bg.main.removeCallbacks(run)
            if (q.isEmpty()) { onResults(Results("", emptyList(), true)); return }
            Bg.main.postDelayed(run, DEBOUNCE_MS)
        }

        /** The page closed: nothing more arrives. */
        fun cancel() { gen++; Bg.main.removeCallbacks(run) }

        private fun start() {
            val g = gen
            val query = q
            parts.fill(null)
            errors.fill(null)
            // The sources are picked here, on the main thread; the workers only ask them.
            val rq = RequestsRepo.service(ctx)
            if (requestsOnly) {
                waiting = 1
                ask(g, 3) { requests(rq, query, all = true) }
                return
            }
            waiting = 4
            val lib = MediaRepo.library(ctx)?.takeIf { it.status().ready }
            val services = MusicRepo.services(ctx)
            ask(g, 0) { media(lib, query) }
            ask(g, 1) { music(services, query) }
            home(ctx, query, unknown) { hits, error -> deliver(g, 2, hits, error) }
            ask(g, 3) { requests(rq, query, all = false) }
        }

        private fun ask(g: Int, i: Int, block: () -> List<Hit>) {
            Bg.io.execute {
                // A newer query started meanwhile: this one is not asked at all.
                if (g != gen) return@execute
                var error: String? = null
                val r = try { block() } catch (e: Exception) { Log.d(TAG, "source $i: ${e.message}"); error = Errors.text(e); emptyList() }
                Bg.main.post { deliver(g, i, r, error) }
            }
        }

        private fun deliver(g: Int, i: Int, hits: List<Hit>, error: String?) {
            if (g != gen) return
            parts[i] = hits
            errors[i] = error
            waiting--
            onResults(Results(q, parts.flatMap { it.orEmpty() }, waiting <= 0, errors.filterNotNull().distinct()))
        }
    }

    private fun media(lib: MediaLibrary?, q: String): List<Hit> {
        lib ?: return emptyList()
        return lib.search(q, PER_SOURCE).map { m ->
            val what = when (m.kind) {
                MediaKind.MOVIE -> t("search.kind.movie")
                MediaKind.SERIES -> t("search.kind.series")
                MediaKind.EPISODE -> t("search.kind.episode")
                else -> t("search.kind.video")
            }
            Hit(Kind.MEDIA, m.seriesName?.takeIf { m.kind == MediaKind.EPISODE }?.let { "$it · ${m.name}" } ?: m.title, what, m.image(ImageKind.CARD, 320), media = m)
        }
    }

    /**
     * The request service's titles (H2): [all] of them (Anfragen's own search), else only those the library lacks
     * („Nicht in der Bibliothek“; its own titles are the media hits already).
     */
    private fun requests(rq: ch.pburkhalter.navitv.core.MediaRequests?, q: String, all: Boolean): List<Hit> {
        rq ?: return emptyList()
        return rq.search(q).filter { all || it.libraryId == null && it.status != ch.pburkhalter.navitv.core.Availability.AVAILABLE }.map { r ->
            val kind = t(if (r.kind == MediaKind.SERIES) "search.kind.series" else "search.kind.movie")
            // Beside the library's hits the kind alone (the state's chip needs the room); Anfragen's own search the year too.
            Hit(Kind.REQUEST, r.title, if (all && r.year > 0) "$kind · ${r.year}" else kind, r.poster, request = r)
        }
    }

    /** The music catalogue for a foreground command, reusing the TV search's service selection. */
    fun musicBlocking(ctx: Context, query: String): List<MusicEntry> =
        music(MusicRepo.services(ctx), query, limit = Int.MAX_VALUE).mapNotNull { it.music }

    private fun music(services: List<MusicService>, q: String, limit: Int = PER_SOURCE): List<Hit> =
        merged(services) { s -> s.search(q).take(limit).map { item -> musicHit(s, item) } }

    /**
     * The hits of every one of [sources] that answered ([search]); when none did, the first failure is thrown: the
     * source failed (its reason shows), it did not find nothing.
     */
    internal fun <S> merged(sources: List<S>, search: (S) -> List<Hit>): List<Hit> {
        var failed: Exception? = null
        var answered = sources.isEmpty()
        val hits = sources.flatMap { s ->
            try { search(s).also { answered = true } } catch (e: Exception) { Log.d(TAG, "search: ${e.message}"); if (failed == null) failed = e; emptyList() }
        }
        failed?.let { if (!answered) throw it }
        return hits
    }

    private fun musicHit(s: MusicService, item: MusicItem): Hit {
        val what = when (item.kind) {
            MusicKind.ALBUM -> t("search.kind.album")
            MusicKind.ARTIST -> t("search.kind.artist")
            MusicKind.PLAYLIST -> t("search.kind.playlist")
            MusicKind.STATION -> t("search.kind.station")
            else -> t("search.kind.track")
        }
        return Hit(Kind.MUSIC, item.title, what, item.imageUrl, music = MusicRepo.entry(s, item))
    }

    /**
     * Rooms and devices whose name contains [q]; the rooms (and the devices' names) are asked once if not known.
     * Devices the home did not answer for go to [unknown] and are not asked again in this session. [cb] gets the hits
     * and, when the rooms could not be read, why (UI language).
     */
    private fun home(ctx: Context, q: String, unknown: MutableSet<String>, cb: (List<Hit>, String?) -> Unit) {
        if (!HomeRepo.ready(ctx)) return cb(emptyList(), null)
        HomeRepo.rooms(ctx) { rooms ->
            rooms ?: return@rooms cb(emptyList(), HomeRepo.lastError ?: t("status.unreachable_text"))
            val ids = rooms.flatMap { it.entityIds }
            val missing = ids.filter { HomeRepo.state(it) == null && it !in unknown }
            fun match() {
                val out = ArrayList<Hit>()
                for (r in rooms) if (r.name.contains(q, ignoreCase = true)) out += Hit(Kind.ROOM, r.name, t("search.kind.room"), null, room = r)
                for (r in rooms) for (id in r.entityIds) {
                    val s = HomeRepo.state(id) ?: continue
                    val name = s.name ?: continue
                    if (name.contains(q, ignoreCase = true)) {
                        out += Hit(Kind.DEVICE, "$name · ${r.name}", HomeText.kindLabel(r.kind(id)), null, room = r, device = id)
                    }
                }
                cb(out, null)
            }
            if (missing.isEmpty()) match() else HomeRepo.fetch(ctx, missing) { r, _ ->
                // Answered without them (or not at all): those ids are not asked again while the page is open.
                unknown += missing.filter { r == null || it !in r }
                match()
            }
        }
    }

    // ---- recent searches ----------------------------------------------------------------------------------------

    /** [cur] with [q] first (trimmed; an equal one, ignoring case, moves up), at most [RECENT]. */
    internal fun remembered(cur: List<String>, q: String): List<String> {
        val v = q.trim().ifEmpty { return cur }
        return (listOf(v) + cur.filter { !it.equals(v, ignoreCase = true) }).take(RECENT)
    }

    // Kept in memory (main thread); the preferences are read and written on [Bg.cpu] only, in order (a commit there,
    // never apply(): its pending write is waited for on the main thread when an activity stops).
    private var recentList: List<String>? = null
    private val recentWaiting = ArrayList<(List<String>) -> Unit>()

    /** [cb] gets the last searches that led somewhere, newest first: at once once read, else after the first read. Main thread. */
    fun recent(ctx: Context, cb: (List<String>) -> Unit) {
        recentList?.let { return cb(it) }
        recentWaiting += cb
        if (recentWaiting.size > 1) return
        val app = ctx.applicationContext
        Bg.cpu.execute {
            val read = try {
                val a = JSONArray(app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("recent", "[]"))
                (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }
            } catch (e: Exception) { emptyList() }
            Bg.main.post {
                val list = recentList ?: read.also { recentList = it }
                recentWaiting.toList().also { recentWaiting.clear() }.forEach { it(list) }
            }
        }
    }

    /** [q] led to a result: first in the list, at most [RECENT] kept. Main thread. */
    fun remember(ctx: Context, q: String) {
        if (q.isBlank()) return
        val app = ctx.applicationContext
        recent(app) { cur ->
            val list = remembered(cur, q)
            recentList = list
            val text = JSONArray(list).toString()
            Bg.cpu.execute { app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("recent", text).commit() }
        }
    }
}
