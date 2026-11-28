package ch.pburkhalter.navitv.content

import android.content.Context
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.MediaDetails
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.MediaPage
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.core.Season
import ch.pburkhalter.navitv.plugins.PluginRegistry
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The media library for the pages (docs/design.md → Layers): UI-free, the pages and Start's Ansehen card read it, no
 * page talks to a plugin. It wraps the configured [MediaLibrary] capability ([PluginRegistry.media]; with config
 * `ui.demo` the [DemoLibrary] while no real library is ready). Every request runs on a worker thread ([Bg.io]) and
 * answers on the main thread; answers are cached for [TTL_MS] ([AsyncCache]: one request per key at a time, at most
 * [MAX_ENTRIES]). Pages ask only while they are visible; nothing here polls. Back from playback ([playing],
 * [afterPlayback]) the answers about progress are dropped and [changes] tells the pages to ask again. The API's library
 * tools wait for the same requests and cache ([pageBlocking] …).
 *
 * Every function takes the caller's `ctx`, also where it needs none today (the plugins are context-free since the
 * registry is): one signature for the pages, Start and the API, and the ones that read the config need it.
 */
object MediaRepo {
    private const val TAG = "NaviMedia"
    /** How long an answer stays fresh; the library changes only when something was watched or added. */
    private const val TTL_MS = 5 * 60_000L
    private const val MAX_ENTRIES = 160

    /**
     * What a library page shows under "Für dich": the hero (the item to continue, else a new one), a row, and for an
     * episode to continue its series (title, overview, picture of the hero).
     */
    class ForYou(val hero: MediaItem?, val resume: Boolean, val row: List<MediaItem>, val series: MediaItem? = null)

    private val cache = AsyncCache(TAG, TTL_MS, MAX_ENTRIES)

    /** Why the last request failed, in the UI language ([AsyncCache.lastError]); null after one that answered. Main thread. */
    val lastError: String? get() = cache.lastError

    /** The library the cached answers belong to (main thread). */
    private var source: MediaLibrary? = null
    /** The item last handed to the player; Navi in front again means it was (partly) watched (the API sets it too). */
    @Volatile private var played: String? = null

    /**
     * Counts the times the library's progress may have changed (back from playback): a page that showed an older
     * count asks its data again.
     */
    var changes = 0
        private set

    /**
     * The library in use, or null when there is none. Cheap, any thread (nothing cached changes here). For playback and
     * the API; pages ask [status] and the functions below.
     */
    fun library(ctx: Context): MediaLibrary? = PluginRegistry.media()

    /** The library is set up (no network). */
    fun ready(ctx: Context): Boolean = library(ctx)?.status()?.ready == true

    /** How the library stands (its name, set up or not, what to do), or null when there is none at all. Cheap. */
    fun status(ctx: Context): AreaStatus? = library(ctx)?.let { AreaStatus.of(it) }

    /** The library's own app at [itemId]'s details page (a long press), or null without a library. Cheap. */
    fun detailsIntent(ctx: Context, itemId: String): android.content.Intent? = library(ctx)?.playIntent(itemId, autoPlay = false)

    /**
     * The library in use, after checking it is the one the cache belongs to: another library (demo switched,
     * `watch.library` changed) drops every answer. Main thread.
     */
    private fun current(ctx: Context): MediaLibrary? {
        val lib = library(ctx)
        if (lib !== source) { source = lib; cache.drop() }
        return lib
    }

    /** Memory is short (onTrimMemory): every answer goes. */
    fun trim() = cache.drop()

    /** [itemId] goes to the player (Navi's or the library's app). */
    fun playing(itemId: String) { played = itemId }

    /**
     * Navi is in front again: after playback, what was continued, the next episode, progress and "Weiterschauen" are
     * asked again (true = something was played, [changes] counted up).
     */
    fun afterPlayback(): Boolean {
        played ?: return false
        played = null
        cache.drop { k -> STALE.any { k.startsWith(it) } }
        changes++
        return true
    }

    /**
     * The player's STOP reached the library (main thread). What Navi asked before it is stale: the Menu key during
     * playback brings Start back before the player stops and reports. The answers go, [changes] counts up and the
     * [listen]ers (Start's Ansehen card) ask again.
     */
    fun stopReported() {
        cache.drop { k -> STALE.any { k.startsWith(it) } }
        changes++
        listeners.toList().forEach { it() }
    }

    private val listeners = ArrayList<() -> Unit>()

    /** [l] on the main thread after [stopReported], until [AutoCloseable.close]. Main thread. */
    fun listen(l: () -> Unit): AutoCloseable {
        listeners += l
        return AutoCloseable { listeners.remove(l) }
    }

    /** The answers that playback makes stale. */
    private val STALE = listOf("resume", "foryou:", "nextup:", "details:", "items:", "episodes:")

    /** What to continue watching, most recent first (one request for the library's "Für dich" and Start's card). */
    fun continueWatching(ctx: Context, cb: (List<MediaItem>?) -> Unit) = fetch(ctx, "resume", cb) { it.continueWatching(CONTINUE) }

    fun forYou(ctx: Context, kind: MediaKind, cb: (ForYou?) -> Unit) = continueWatching(ctx) { all ->
        // The library did not answer: neither does "Für dich" (the page says so and offers to try again).
        all ?: return@continueWatching cb(null)
        val resume = all.filter { it.kind == kind || kind == MediaKind.SERIES && it.kind == MediaKind.EPISODE }
        fetch(ctx, "foryou:$kind", cb) { lib ->
            val row = lib.items(MediaQuery(kind, sort = MediaSort.ADDED, limit = ROW)).items
            val hero = resume.firstOrNull() ?: row.firstOrNull()
            val series = hero?.takeIf { it.kind == MediaKind.EPISODE }?.seriesId?.let { id -> row.firstOrNull { it.id == id } ?: lib.details(id)?.item }
            ForYou(hero, hero != null && resume.firstOrNull() === hero, row, series)
        }
    }

    /** One page of [q], cached per query (every field: sort, filters, facts, picture; the A–Z jump's counts too). */
    fun page(ctx: Context, q: MediaQuery, cb: (MediaPage?) -> Unit) = fetch(ctx, itemsKey(q), cb) { it.items(q) }

    /**
     * [q]'s cache key; a search's text only as a digest (the cache logs the key of a request that failed, and what the
     * household searches for stays out of the log).
     */
    private fun itemsKey(q: MediaQuery): String {
        val text = q.search ?: return "items:$q"
        return "items:${q.copy(search = null)}:" + digest(text)
    }

    private fun digest(text: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    fun genres(ctx: Context, kind: MediaKind, cb: (List<Genre>?) -> Unit) = fetch(ctx, "genres:$kind", cb) { it.genres(kind) }

    /** The years of release of [kind]'s titles, the newest first (the overviews' year filter). */
    fun years(ctx: Context, kind: MediaKind, cb: (List<Int>?) -> Unit) = fetch(ctx, "years:$kind", cb) { it.years(kind) }

    fun details(ctx: Context, id: String, cb: (MediaDetails?) -> Unit) = fetch(ctx, "details:$id", cb) { it.details(id) }

    fun seasons(ctx: Context, seriesId: String, cb: (List<Season>?) -> Unit) = fetch(ctx, "seasons:$seriesId", cb) { it.seasons(seriesId) }

    fun episodes(ctx: Context, seriesId: String, seasonId: String?, cb: (List<MediaItem>?) -> Unit) =
        fetch(ctx, "episodes:$seriesId:$seasonId", cb) { it.episodes(seriesId, seasonId) }

    fun nextUp(ctx: Context, seriesId: String, cb: (MediaItem?) -> Unit) = fetch(ctx, "nextup:$seriesId", cb) { it.nextUp(seriesId) }

    /** Adds or removes [id] from the person's list ("Merken"); [cb] gets whether it worked. */
    fun setFavorite(ctx: Context, id: String, favorite: Boolean, cb: (Boolean) -> Unit) {
        val lib = current(ctx) ?: return cb(false)
        Bg.io.execute {
            val ok = try { lib.setFavorite(id, favorite); true } catch (e: Exception) { Log.w(TAG, "favorite: ${e.message}"); false }
            Bg.main.post {
                // Lists and details show the new state at their next request.
                cache.drop { it.startsWith("items:") || it.startsWith("details:") }
                cb(ok)
            }
        }
    }

    // ---- blocking, for the API's library tools (a worker thread; docs/api.md → Library) --------------------------------

    /** [page], waited for. */
    fun pageBlocking(ctx: Context, q: MediaQuery): MediaPage? = await(ctx, itemsKey(q)) { it.items(q) }

    fun genresBlocking(ctx: Context, kind: MediaKind): List<Genre>? = await(ctx, "genres:$kind") { it.genres(kind) }

    /** Up to [limit] items to continue: the pages' own answer while that has enough ([CONTINUE]). */
    fun continueBlocking(ctx: Context, limit: Int): List<MediaItem>? =
        if (limit <= CONTINUE) await(ctx, "resume") { it.continueWatching(CONTINUE) }?.take(limit)
        else await(ctx, "resume:$limit") { it.continueWatching(limit) }

    fun detailsBlocking(ctx: Context, id: String): MediaDetails? = await(ctx, "details:$id") { it.details(id) }

    fun nextUpBlocking(ctx: Context, seriesId: String): MediaItem? = await(ctx, "nextup:$seriesId") { it.nextUp(seriesId) }

    /** The library's search, up to [limit] hits (`POST /play` with a query; the text only as a digest in the key). */
    fun searchBlocking(ctx: Context, text: String, limit: Int): List<MediaItem>? =
        await(ctx, "search:$limit:" + digest(text)) { it.search(text, limit) }

    /**
     * [block] through the cache like the pages' requests, waited for on the caller's thread (never the main thread):
     * the answer, null without a library (or when the same request of a page failed); what the library threw comes
     * through as itself, no answer within [WAIT_S] is an IOException.
     */
    private fun <T> await(ctx: Context, key: String, block: (MediaLibrary) -> T?): T? {
        val done = CountDownLatch(1)
        var answer: T? = null
        var failure: Exception? = null
        Bg.main.post {
            fetch<T>(ctx, key, { answer = it; done.countDown() }) { lib ->
                try { block(lib) } catch (e: Exception) { failure = e; throw e }
            }
        }
        if (!done.await(WAIT_S, TimeUnit.SECONDS)) throw IOException("The media library did not answer in $WAIT_S s.")
        failure?.let { throw it }
        return answer
    }

    /** [block] on the library in use through the cache; [cb] on the main thread (null = failed or no library). */
    private fun <T> fetch(ctx: Context, key: String, cb: (T?) -> Unit, block: (MediaLibrary) -> T?) {
        val lib = current(ctx) ?: return cb(null)
        cache.get(key, cb) { block(lib) }
    }

    /** Cards in a row ("Deine Auswahl"): five on screen, the rest scroll sideways. */
    const val ROW = 20

    /** Items to continue that one request asks for (Für dich, Start's card, the API's short lists). */
    private const val CONTINUE = 6

    /** How long the API waits for the library (a series' details are up to three requests of 8 s). */
    private const val WAIT_S = 30L
}
