package ch.pburkhalter.navitv.content

import android.content.Context
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.MediaDetails
import ch.pburkhalter.navitv.core.MediaFact
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.MediaPage
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.core.PersonDetails
import ch.pburkhalter.navitv.core.Season
import ch.pburkhalter.navitv.core.Studio
import ch.pburkhalter.navitv.debug.StrictChecks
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
     * What a library page shows under "Für dich" (owner 2026-11-29, drafts a1/a2): the hero (the first item to continue,
     * else the newest), [continueRow] (movies: every started one, "Weiterschauen"; series: the next episode of each being
     * watched, "Als Nächstes"), [row] ("Neu hinzugefügt"), and for an episode as hero its series (title, overview, picture).
     */
    class ForYou(val hero: MediaItem?, val resume: Boolean, val continueRow: List<MediaItem>, val row: List<MediaItem>,
                 val series: MediaItem? = null, val because: Because? = null, val again: List<MediaItem> = emptyList())

    /** „Weil du <[source]> geschaut hast“ (A5): the title finished last and titles like it. */
    class Because(val source: MediaItem, val items: List<MediaItem>)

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
    fun stopReported() = changed()

    private val listeners = ArrayList<() -> Unit>()

    /** [l] on the main thread after [stopReported], until [AutoCloseable.close]. Main thread. */
    fun listen(l: () -> Unit): AutoCloseable {
        listeners += l
        return AutoCloseable { listeners.remove(l) }
    }

    /** The answers that playback (or a mark, [change]) makes stale. */
    private val STALE = listOf("resume", "continue:", "new:", "because:", "again:", "nextup:", "details:", "items:", "episodes:",
        "seasons:", "person:", "collection:")

    /** What to continue watching, most recent first (one request for the library's "Für dich" and Start's card). */
    fun continueWatching(ctx: Context, cb: (List<MediaItem>?) -> Unit) = fetch(ctx, "resume", cb) { it.continueWatching(CONTINUE) }

    /**
     * Für dich of [kind]: the row to continue and "Neu hinzugefügt" side by side (two requests), then, when the hero is
     * an episode, its series (from the new row, else its details: cached for the series page). Null when "Neu
     * hinzugefügt" did not answer (the library is down: the page says so and offers to try again); a row to continue
     * that failed is empty.
     */
    fun forYou(ctx: Context, kind: MediaKind, rows: Set<String> = ALL_ROWS, cb: (ForYou?) -> Unit) {
        var cont: List<MediaItem>? = null
        var news: List<MediaItem>? = null
        var because: Because? = null
        var again: List<MediaItem>? = null
        // Rows switched off (A7) are not asked; „Neu hinzugefügt“ always is (the hero falls back to it).
        var left = 2 + (if ("because" in rows) 1 else 0) + (if ("again" in rows) 1 else 0)
        fun all() {
            val row = news ?: return cb(null)
            val c = cont.orEmpty()
            val hero = c.firstOrNull() ?: row.firstOrNull()
            val resume = hero != null && hero === c.firstOrNull()
            val a = again.orEmpty()
            val sid = hero?.takeIf { it.kind == MediaKind.EPISODE }?.seriesId ?: return cb(ForYou(hero, resume, c, row, null, because, a))
            row.firstOrNull { it.id == sid }?.let { return cb(ForYou(hero, resume, c, row, it, because, a)) }
            details(ctx, sid) { d -> cb(ForYou(hero, resume, c, row, d?.item, because, a)) }
        }
        continueRow(ctx, kind) { cont = it; if (--left == 0) all() }
        newest(ctx, kind) { news = it; if (--left == 0) all() }
        if ("because" in rows) fetch(ctx, "because:$kind", { b: Because? -> because = b; if (--left == 0) all() }) { lib ->
            lib.lastFinished(kind)?.let { src -> Because(src, lib.similar(src.id, ROW).filter { it.id != src.id }) }?.takeIf { it.items.isNotEmpty() }
        }
        if ("again" in rows) fetch(ctx, "again:$kind", { a -> again = a; if (--left == 0) all() }) { lib ->
            lib.items(MediaQuery(kind, sort = MediaSort.PLAYED, played = true, limit = ROW,
                facts = setOf(MediaFact.SEASONS, MediaFact.LAST_PLAYED))).items
        }
    }

    /** „Neu hinzugefügt“ of [kind] (Für dich's row; Start's Filme and Serien cards share its answer). */
    fun newest(ctx: Context, kind: MediaKind, cb: (List<MediaItem>?) -> Unit) =
        fetch(ctx, "new:$kind", cb) { it.items(MediaQuery(kind, sort = MediaSort.ADDED, limit = ROW)).items }

    /** Titles like [id] (a details page's „Ähnlich“ beyond its row, A5's row). */
    fun similar(ctx: Context, id: String, cb: (List<MediaItem>?) -> Unit) = fetch(ctx, "similar:$id", cb) { it.similar(id, ROW) }

    /** A person's page (E2). */
    fun person(ctx: Context, id: String, cb: (PersonDetails?) -> Unit) = fetch(ctx, "person:$id", cb) { it.person(id) }

    /** A collection's movies in order (E5). */
    fun collection(ctx: Context, id: String, cb: (List<MediaItem>?) -> Unit) = fetch(ctx, "collection:$id", cb) { it.collection(id) }

    /** The studios (movies) or networks (series) of [kind] (F5). */
    fun studios(ctx: Context, kind: MediaKind, cb: (List<Studio>?) -> Unit) = fetch(ctx, "studios:$kind", cb) { it.studios(kind) }

    /** The age ratings [kind]'s titles have (F1's „Altersfreigabe“). */
    fun ageRatings(ctx: Context, kind: MediaKind, cb: (List<String>?) -> Unit) = fetch(ctx, "ratings:$kind", cb) { it.ageRatings(kind) }

    /** Whose library this is (A7's settings per account); "" without a library or account. Cheap, any thread. */
    fun account(ctx: Context): String = library(ctx)?.account.orEmpty()

    /** Movies: every started one, the last watched first ("Weiterschauen"); series: "Als Nächstes" ([MediaLibrary.nextUpList]). */
    fun continueRow(ctx: Context, kind: MediaKind, cb: (List<MediaItem>?) -> Unit) = fetch(ctx, "continue:$kind", cb) { lib ->
        if (kind == MediaKind.SERIES) lib.nextUpList(CONTINUE_ROW)
        else lib.items(MediaQuery(kind, sort = MediaSort.PLAYED, resumable = true, limit = CONTINUE_ROW)).items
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
    fun setFavorite(ctx: Context, id: String, favorite: Boolean, cb: (Boolean) -> Unit) =
        change(ctx, "favorite", cb) { it.setFavorite(id, favorite) }

    /** Marks [id] watched or not (a season or a series: all its episodes); [cb] gets whether it worked. */
    fun setPlayed(ctx: Context, id: String, played: Boolean, cb: (Boolean) -> Unit) =
        change(ctx, "played", cb) { it.setPlayed(id, played) }

    /**
     * Marks every one of [ids] (episodes and seasons; Fokus's „Bis hier gesehen“, a season's question) watched or not on
     * one worker, then one change for the pages; [cb] gets whether all of them worked.
     */
    fun setPlayedAll(ctx: Context, ids: List<String>, played: Boolean, cb: (Boolean) -> Unit) =
        change(ctx, "played", cb) { lib -> for (id in ids) lib.setPlayed(id, played) }

    /** "Aus Weiterschauen entfernen": [id]'s resume position goes. */
    fun resetProgress(ctx: Context, id: String, cb: (Boolean) -> Unit) = change(ctx, "progress", cb) { it.resetProgress(id) }

    /** "Aus „Als Nächstes“ entfernen": [seriesId] leaves the row while [episodeId] is its next episode. */
    fun hideNextUp(ctx: Context, seriesId: String, episodeId: String, cb: (Boolean) -> Unit) =
        change(ctx, "next up", cb) { it.hideNextUp(seriesId, episodeId) }

    /**
     * [block] changes the library on a worker; then (main thread) the answers it makes stale go, [changes] counts up and
     * the [listen]ers ask again (Start's card); [cb] gets whether it worked. The page that asked updates itself in [cb].
     */
    private fun change(ctx: Context, what: String, cb: (Boolean) -> Unit, block: (MediaLibrary) -> Unit) {
        val lib = current(ctx) ?: return cb(false)
        Bg.io.execute {
            val ok = try { block(lib); true } catch (e: Exception) { Log.w(TAG, "$what: ${e.message}"); false }
            Bg.main.post { changed(); cb(ok) }
        }
    }

    /** Something the pages show changed: the stale answers go, [changes] counts up, the [listen]ers ask again. Main thread. */
    private fun changed() {
        cache.drop { k -> STALE.any { k.startsWith(it) } }
        changes++
        listeners.toList().forEach { it() }
    }

    /** Another profile's account is active (I1): every answer belonged to the one before. Main thread. */
    fun accountChanged() {
        cache.drop()
        RequestsRepo.accountChanged()
        changes++
        listeners.toList().forEach { it() }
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

    /** Prefer an in-progress episode, then the library's next episode, then an episode in the first regular season. */
    fun episodeForOmni(ctx: Context, series: MediaDetails): MediaItem? {
        val id = series.item.id
        continueBlocking(ctx, CONTINUE)?.firstOrNull { it.kind == MediaKind.EPISODE && it.seriesId == id }?.let { return it }
        nextUpBlocking(ctx, id)?.let { return it }
        val seasons = series.seasons.ifEmpty { await(ctx, "seasons:$id") { it.seasons(id) }.orEmpty() }
        val season = seasons.filter { it.number > 0 }.minByOrNull { it.number } ?: seasons.firstOrNull()
        val seasonId = season?.id
        val episodes = await(ctx, "episodes:$id:$seasonId") { it.episodes(id, seasonId) }.orEmpty()
        return episodes.firstOrNull { !it.played } ?: episodes.firstOrNull()
    }

    /**
     * [MediaLibrary.setPlayed] or [MediaLibrary.setFavorite] for the API, on the caller's worker thread (never the main
     * thread); what it throws comes through. The pages' answers about it go afterwards, as for theirs.
     */
    fun changeBlocking(ctx: Context, block: (MediaLibrary) -> Unit) {
        val lib = library(ctx) ?: throw IOException("No media library.")
        block(lib)
        Bg.main.post { changed() }
    }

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
        cache.get(key, cb) { StrictChecks.libraryDelay(); block(lib) }
    }

    /** Cards in a row ("Neu hinzugefügt"): five on screen, the rest scroll sideways. */
    const val ROW = 20

    /** Für dich's rows (A7: every one asked unless switched off). */
    val ALL_ROWS = setOf("continue", "new", "because", "again")

    /** "Weiterschauen" and "Als Nächstes" show every title to continue (owner 2026-11-29: „alle, nicht nur 6“), up to this. */
    const val CONTINUE_ROW = 100

    /** Items to continue that one request asks for (Für dich, Start's card, the API's short lists). */
    private const val CONTINUE = 6

    /** How long the API waits for the library (a series' details are up to three requests of 8 s). */
    private const val WAIT_S = 30L
}
