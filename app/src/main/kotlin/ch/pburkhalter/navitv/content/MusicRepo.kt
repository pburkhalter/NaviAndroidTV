package ch.pburkhalter.navitv.content

import android.content.Context
import android.os.SystemClock
import android.util.Log
import ch.pburkhalter.navitv.core.ArtistPage
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.LastPlayed
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.MusicDevice
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicItem
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.MusicService
import ch.pburkhalter.navitv.core.NowPlaying
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.util.Idle

/**
 * A music service as the pages see it: its id, name and what it offers now. Never the plugin itself ([MusicRepo] acts
 * for it: play, controls, seek, queue, devices); one per plugin, so pages may compare them.
 */
class MusicSource internal constructor(private val plugin: MusicService) {
    val id: String get() = plugin.id
    val name: String get() = plugin.name
    /** What it offers now (a service that is not ready offers nothing). */
    val features: Set<MusicFeature> get() = plugin.features
}

/** A music item and the service it comes from (several services may be ready at once). */
class MusicEntry(val service: MusicSource, val item: MusicItem)

/** What plays now and on which service; [at] the uptime of the answer (the page runs the progress on from there). */
class MusicNow(val service: MusicSource, val np: NowPlaying, val at: Long) {
    /** The position now, estimated from the answer while it plays. */
    fun positionMs(now: Long = SystemClock.uptimeMillis()): Long =
        if (np.playing) (np.progressMs + (now - at)).coerceAtMost(maxOf(np.durationMs, np.progressMs)) else np.progressMs
}

/** One look at the music (Start's card): what plays now, else what played last ([last], null = nothing known). */
class MusicGlance(val now: MusicNow?, val last: MusicEntry?)

/**
 * The music for the pages (docs/design.md → Layers): UI-free, every ready [MusicService] merged (Spotify today; a radio
 * or a Jellyfin music library later), or one of them ([selected], Musik's service switch). It is the only place that
 * picks among the services ([PluginRegistry.musicServices] only lists them; with `ui.demo` and none ready, [DemoMusic]):
 * the pages, Start's card, the background music's "never over other music" and the API ask here. Library requests run
 * on worker threads ([Bg.io]) and answer on the main thread; playback (play, controls, seek, shuffle, device) runs on
 * [Bg.flows], so a service that first wakes its player (Spotify: up to 30 s) never blocks the image threads. Library
 * lists are cached for [TTL_MS] ([AsyncCache], at most [MAX_ENTRIES]); what plays is asked only while a page watches it
 * ([watch]: every [POLL_MS], not after [Idle.IDLE_MS] without a key).
 *
 * Every function takes the caller's `ctx`, also where it needs none today (the plugins are context-free since the
 * registry is): one signature for the pages, Start and the API, and the ones that read the config need it.
 */
object MusicRepo {
    private const val TAG = "NaviMusic"
    private const val TTL_MS = 5 * 60_000L
    private const val POLL_MS = 5_000L
    private const val MAX_ENTRIES = 120
    /** Items per request (Spotify's limit). */
    const val PAGE = 50
    /** Cards a Für dich row asks for. */
    private const val FOR_YOU_ROW = 20

    private val cache = AsyncCache(TAG, TTL_MS, MAX_ENTRIES)

    /** Why the last library request failed, in the UI language ([AsyncCache.lastError]); null after one that answered. Main thread. */
    val lastError: String? get() = cache.lastError

    /** The chosen service's id (the switch on Musik), null = all merged. */
    var selected: String? = null
        set(v) { if (v != field) { field = v; cache.drop() } }

    /**
     * The ready services ([PluginRegistry.musicServices]; the demo one with `ui.demo`), for the repositories and the API.
     * Pages get them as [sources]. Cheap, any thread.
     */
    fun services(ctx: Context): List<MusicService> = PluginRegistry.musicServices().filter { it.status().ready }

    /** The ready services as the pages see them. Cheap, any thread. */
    fun sources(ctx: Context): List<MusicSource> = services(ctx).map(::sourceOf)

    /** Some music service is ready. Cheap, any thread. */
    fun ready(ctx: Context): Boolean = services(ctx).isNotEmpty()

    /** [item] of service [s] as the pages get it (search hits). */
    fun entry(s: MusicService, item: MusicItem) = MusicEntry(sourceOf(s), item)

    /** One [MusicSource] per plugin (made on any thread, the library lists are built on workers). */
    private val sources = java.util.IdentityHashMap<MusicService, MusicSource>(2)

    private fun sourceOf(s: MusicService): MusicSource = synchronized(sources) { sources.getOrPut(s) { MusicSource(s) } }

    /** The plugin behind [src]; throws when it is gone (the caller's worker turns that into a failed answer). */
    private fun plugin(src: MusicSource): MusicService =
        synchronized(sources) { sources.entries.firstOrNull { it.value === src }?.key } ?: throw java.io.IOException("music service gone")

    /**
     * While no music service is ready: how the first one stands (the page's status view), else null; null too when there
     * is none at all. Cheap.
     */
    fun toConnect(): AreaStatus? = PluginRegistry.musicServices().takeIf { l -> l.none { it.status().ready } }?.firstOrNull()?.let { AreaStatus.of(it) }

    private var warmedAt = 0L
    private const val WARM_MS = 60_000L

    /**
     * A Musik view shows: every ready service gets its player ready without showing anything (Spotify wakes its app on
     * the box), on a worker thread, at most once per [WARM_MS], so the first ▷ does not wait for it.
     */
    fun warmUp(ctx: Context) {
        val now = SystemClock.uptimeMillis()
        if (warmedAt != 0L && now - warmedAt < WARM_MS) return
        warmedAt = now
        for (s in services(ctx)) Bg.flows.execute { try { s.warmUp() } catch (e: Exception) { Log.d(TAG, "warm up ${s.id}: ${e.message}") } }
    }

    /** How many [kind] items the services in scope have ("42 Alben"), or -1 when one of them cannot tell; [cb] main thread. */
    fun count(ctx: Context, kind: MusicKind, cb: (Int) -> Unit) {
        val svcs = scope(ctx)
        cache.get<Int>("count:$kind:${svcs.joinToString(",") { it.id }}", { n -> cb(n ?: -1) }) {
            var sum = 0
            for (s in svcs) { val n = s.count(kind); if (n < 0) { sum = -1; break }; sum += n }
            sum
        }
    }

    /** Memory is short (onTrimMemory): every cached list goes. */
    fun trim() = cache.drop()

    /** Whose lists are cached: every music service's id, ready state and account ([MusicService.accountId]). */
    private var accounts: String? = null

    /**
     * Drops the cached lists (and what played) when the music accounts changed: another Spotify login, a service that
     * became ready or stopped being so. Cheap (config and status reads); the Musik pages check when they show.
     */
    fun checkAccounts(ctx: Context) {
        val k = PluginRegistry.musicServices().joinToString(",") { s -> s.id + ":" + s.status().ready + ":" + s.accountId }
        if (k == accounts) return
        if (accounts != null) { cache.drop(); now = null; Log.d(TAG, "music accounts changed: cached lists dropped") }
        accounts = k
    }

    /** The services the page shows now (the selected one, else all). */
    fun scope(ctx: Context): List<MusicService> = services(ctx).let { all -> all.filter { it.id == selected }.ifEmpty { all } }

    /** What some service in scope offers (the page's tabs). */
    fun features(ctx: Context): Set<MusicFeature> = scope(ctx).flatMap { it.features }.toSet()

    /** One page of albums, artists, playlists or stations of every service in scope, merged in service order. */
    fun list(ctx: Context, feature: MusicFeature, start: Int, limit: Int, cb: (List<MusicEntry>?) -> Unit) {
        val svcs = scope(ctx)
        cache.get("list:$feature:$start:$limit:${svcs.joinToString(",") { it.id }}", cb) {
            svcs.flatMap { s ->
                if (feature !in s.features) emptyList() else when (feature) {
                    MusicFeature.ALBUMS -> s.albums(start, limit)
                    MusicFeature.ARTISTS -> s.artists(start, limit)
                    MusicFeature.PLAYLISTS -> s.playlists(start, limit)
                    MusicFeature.STATIONS -> if (start == 0) s.stations() else emptyList()
                    else -> emptyList()
                }.map { entry(s, it) }
            }
        }
    }

    // ---- Für dich (owner 2026-11-29, Musik variant A) ---------------------------------------------------------------

    /** What was listened to as its albums, playlists and artists (each once), of every service in scope. */
    fun recent(ctx: Context, cb: (List<MusicEntry>?) -> Unit) {
        val svcs = scope(ctx)
        cache.get("recent:${svcs.joinToString(",") { it.id }}", cb) { svcs.flatMap { s -> s.recentContexts(FOR_YOU_ROW).map { entry(s, it) } } }
    }

    /** The most listened artists of every service in scope. */
    fun topArtists(ctx: Context, cb: (List<MusicEntry>?) -> Unit) {
        val svcs = scope(ctx)
        cache.get("top:${svcs.joinToString(",") { it.id }}", cb) { svcs.flatMap { s -> s.topArtists(FOR_YOU_ROW).map { entry(s, it) } } }
    }

    /** What played last on the first service in scope that knows it (the hero when nothing plays); null: nothing. */
    fun lastPlayed(ctx: Context, cb: (Pair<MusicSource, LastPlayed>?) -> Unit) {
        val svcs = scope(ctx)
        cache.get("last:${svcs.joinToString(",") { it.id }}", cb) { svcs.firstNotNullOfOrNull { s -> s.lastPlayed()?.let { sourceOf(s) to it } } }
    }

    /** Continues [last] on [src] where it stopped. */
    fun resume(src: MusicSource, last: LastPlayed, cb: (String?) -> Unit = {}) =
        perform({ err -> dropRecent(); cb(err) }) { plugin(src).resume(last) }

    /**
     * The link a speaker's own player plays for [uri] on [src] (Spotify: open.spotify.com/…; owner 2026-11-29: what
     * plays goes to a Sonos); null when the service has none.
     */
    fun shareLink(src: MusicSource, uri: String?): String? = uri?.let { plugin(src).shareLink(it) }

    /** Forgets Für dich's rows (after playback they change). Main thread. */
    fun dropRecent() = cache.drop { it.startsWith("last:") || it.startsWith("recent:") }

    /** One page of an album's or playlist's tracks. */
    fun tracks(e: MusicEntry, start: Int, limit: Int, cb: (List<MusicEntry>?) -> Unit) =
        cache.get("tracks:${e.service.id}:${e.item.uri}:$start:$limit", cb) { plugin(e.service).tracks(e.item, start, limit).map { MusicEntry(e.service, it) } }

    /** An artist's page; [e] may also be a track or album (its first artist). */
    fun artist(e: MusicEntry, cb: (ArtistPage?) -> Unit) = cache.get("artist:${e.service.id}:${e.item.artistUri ?: e.item.uri}", cb) { plugin(e.service).artist(e.item) }

    /** Plays [e] (its container continues), on the service's preferred device; [cb] gets an error text or null. */
    fun play(e: MusicEntry, cb: (String?) -> Unit = {}) = perform(cb) { plugin(e.service).play(e.item) }

    /** Plays [e] (an album or playlist) shuffled: shuffle on, then the container; [cb] gets an error text or null. */
    fun shuffle(e: MusicEntry, cb: (String?) -> Unit = {}) = perform(cb) { val p = plugin(e.service); p.shuffle(true); p.play(e.item) }

    fun control(s: MusicSource, action: MusicControl, cb: (String?) -> Unit = {}) = perform(cb) { plugin(s).control(action) }

    fun seek(s: MusicSource, ms: Long, cb: (String?) -> Unit = {}) = perform(cb) { plugin(s).seek(ms) }

    /** The volume of the device [s] plays on (owner 2026-11-29: Musik's volume of the active output). */
    fun setVolume(s: MusicSource, percent: Int, cb: (String?) -> Unit = {}) = perform(cb) { plugin(s).setVolume(percent) }

    /** The output devices of [src] (the player's Audioausgabe); null when they could not be asked. */
    fun devices(src: MusicSource, cb: (List<MusicDevice>?) -> Unit) {
        Bg.io.execute {
            val list = try { plugin(src).devices() } catch (e: Exception) { Log.d(TAG, "devices: ${e.message}"); null }
            Bg.main.post { cb(list) }
        }
    }

    /** Moves playback on [src] to [deviceId]; [cb] gets an error text or null. */
    fun transfer(src: MusicSource, deviceId: String, cb: (String?) -> Unit = {}) = perform(cb) { plugin(src).transfer(deviceId) }

    /** What plays after the current track (not cached: it changes with every track). */
    fun queue(s: MusicSource, cb: (List<MusicEntry>?) -> Unit) {
        Bg.io.execute {
            val q = try { plugin(s).queue().map { MusicEntry(s, it) } } catch (e: Exception) { Log.d(TAG, "queue: ${e.message}"); null }
            Bg.main.post { cb(q) }
        }
    }

    /** Whether [e] plays live (a station: no seeking, no queue). */
    fun live(e: MusicItem?) = e?.kind == MusicKind.STATION

    // ---- what plays: polled only while someone watches -----------------------------------------------------------

    private val watchers = LinkedHashMap<Any, (MusicNow?) -> Unit>()
    private var appCtx: Context? = null
    /** The last answer about what plays (main thread writes; the API reads it to pick a service). */
    @Volatile var now: MusicNow? = null
        private set
    private var asking = false
    /** Asked again as soon as the running request is answered (a control's refresh came while it ran). */
    private var again = false
    /**
     * Counts playback requests (at their start and at their end): an answer to a question asked before the latest one
     * describes what played until then and is dropped.
     */
    private var gen = 0

    /**
     * [cb] gets what plays now (at once with the last answer, then every 5 s while a key was pressed in the last 10
     * minutes, [Idle]) until [unwatch].
     */
    fun watch(ctx: Context, owner: Any, cb: (MusicNow?) -> Unit) {
        appCtx = ctx.applicationContext
        watchers[owner] = cb
        cb(now)
        Bg.main.removeCallbacks(poll)
        poll.run()
    }

    fun unwatch(owner: Any) {
        watchers.remove(owner)
        if (watchers.isEmpty()) { Bg.main.removeCallbacks(poll); Bg.main.removeCallbacks(soon) }
    }

    /** Asks again soon (after a control: the real state follows the optimistic one). */
    fun refreshSoon() { Bg.main.removeCallbacks(poll); Bg.main.removeCallbacks(soon); Bg.main.postDelayed(soon, 700) }

    /** The refresh after a control: asked even while an older question runs (then right after its answer). */
    private val soon = Runnable {
        if (watchers.isNotEmpty()) { ask(queue = true); Bg.main.removeCallbacks(poll); Bg.main.postDelayed(poll, POLL_MS) }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (watchers.isEmpty()) return
            // Idle: no request; the tick stays (no network), so the first key after a long pause asks within 5 s.
            if (!Idle.isIdle()) ask()
            Bg.main.postDelayed(this, POLL_MS)
        }
    }

    private fun ask(queue: Boolean = false) {
        val ctx = appCtx ?: return
        if (asking) { if (queue) again = true; return }
        asking = true
        again = false
        val g = gen
        val svcs = services(ctx)
        Bg.io.execute {
            val answer = look(svcs).now
            Bg.main.post {
                asking = false
                // Asked before the latest play or control request: what played until then, not now.
                if (g == gen) {
                    now = answer
                    watchers.values.toList().forEach { it(answer) }
                }
                if (again && watchers.isNotEmpty()) ask()
            }
        }
    }

    /**
     * One look for Start's card (not polled: the card asks at its own rhythm): what plays, else what played last.
     * [cb] on the main thread; null when no service answered (offline: the card keeps what it shows).
     */
    fun glance(ctx: Context, cb: (MusicGlance?) -> Unit) {
        val svcs = services(ctx)
        if (svcs.isEmpty()) return cb(MusicGlance(null, null))
        val g = gen
        Bg.io.execute {
            val l = look(svcs)
            val last = if (l.now != null || !l.answered) null else svcs.firstNotNullOfOrNull { s ->
                try { s.recentlyPlayed(1).firstOrNull()?.let { entry(s, it) } } catch (e: Exception) { null }
            }
            Bg.main.post {
                if (!l.answered) return@post cb(null)
                if (g == gen) now = l.now
                cb(MusicGlance(l.now, last))
            }
        }
    }

    /** Whether music plays on any ready service (any device of the account). Blocking (network); worker thread. */
    fun playingBlocking(ctx: Context): Boolean = look(services(ctx)).now?.np?.playing == true

    /** What plays now (the same rule as the pages). Blocking (network); worker thread (the API). */
    fun nowBlocking(ctx: Context): MusicNow? = look(services(ctx)).now

    /**
     * The service an action is for (the API): [id] when given, else the one that played at the last answer, else the
     * first ready one. Cheap, any thread.
     */
    fun service(ctx: Context, id: String? = null): MusicService? {
        val all = services(ctx)
        if (!id.isNullOrEmpty()) return all.firstOrNull { it.id == id }
        return now?.service?.id?.let { playing -> all.firstOrNull { it.id == playing } } ?: all.firstOrNull()
    }

    private class Look(val now: MusicNow?, val answered: Boolean)

    /**
     * The one rule for "what plays" over several services: the first that plays, else the first that has something.
     * [Look.answered] false when every service failed (offline). Blocking.
     */
    private fun look(svcs: List<MusicService>): Look {
        var first: MusicNow? = null
        var answered = false
        for (s in svcs) {
            val np = try { s.nowPlaying().also { answered = true } } catch (e: Exception) { Log.d(TAG, "now playing ${s.id}: ${e.message}"); null } ?: continue
            val n = MusicNow(sourceOf(s), np, SystemClock.uptimeMillis())
            if (np.playing) return Look(n, true)
            if (first == null) first = n
        }
        return Look(first, answered)
    }

    // ---- plumbing -------------------------------------------------------------------------------------------------

    /** [cb] gets null, or what went wrong in the UI language ([Errors.text]: never the platform's English, never empty). */
    private fun perform(cb: (String?) -> Unit, block: () -> Unit) {
        gen++
        Bg.flows.execute {
            val err = try { block(); null } catch (e: Exception) { Log.w(TAG, "music: ${e.message}"); Errors.text(e) }
            Bg.main.post { gen++; cb(err); refreshSoon() }
        }
    }
}
