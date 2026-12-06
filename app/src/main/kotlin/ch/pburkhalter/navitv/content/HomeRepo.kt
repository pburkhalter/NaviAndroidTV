package ch.pburkhalter.navitv.content

import android.content.Context
import android.os.SystemClock
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityInfo
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.HomeControl
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.Speaker
import ch.pburkhalter.navitv.core.SpeakerMedia
import ch.pburkhalter.navitv.core.Room
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.HomeScene
import ch.pburkhalter.navitv.debug.StrictChecks
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.util.Idle

/**
 * The home for the pages (docs/design.md → Layers): rooms, states and actions of the configured [HomeControl]
 * ([PluginRegistry.home]; with config `ui.demo` the [DemoHome] while no real home is ready). UI-free; the pages and
 * Start's Zuhause card read it, no page talks to the plugin. Requests run on worker threads ([Bg.io]) and
 * answer on the main thread; rooms and scenes are cached ([AsyncCache]).
 *
 * States are pushed, never polled: a page opens [watch] for the entities it shows while it is visible and closes it when
 * it is hidden (Home Assistant: one subscription on its shared WebSocket each). Pushes land in one cache that every page
 * reads ([state]). Only a plugin without push ([HomeControl.watch] = null) is polled, every 10 s while a page shows it and
 * a key was pressed in the last 10 minutes.
 *
 * Actions are optimistic: the cache takes the new value at once (the pages show it), the call runs on a worker thread,
 * and the pushed state corrects it. Pushes for an entity whose level or target was just set here wait [HOLD_MS] (a slider held
 * must not jump back to an intermediate value); then the newest one applies. A failed call reports its message and asks
 * the real state again.
 *
 * The API (remote frontends, agents) uses the same cache and actions through the blocking variants at the end
 * ([statesBlocking], [toggleBlocking], [runBlocking]) and the phone page's picker its lists ([entitiesBlocking]).
 *
 * Every function takes the caller's `ctx`, also where it needs none today (the plugins are context-free since the
 * registry is): one signature for the pages, Start and the API, and the ones that read the config need it.
 */
object HomeRepo {
    private const val TAG = "NaviHome"
    /** Rooms and scenes change rarely (Home Assistant's registries; the plugin caches them as long). */
    private const val ROOMS_TTL_MS = 10 * 60_000L
    /** How long pushes for an entity changed here wait before they apply. */
    private const val HOLD_MS = 1500L
    /** States a push did not bring this long after a watch opened are asked once. */
    private const val MISSING_MS = 1500L
    private const val POLL_MS = 10_000L

    /**
     * A scene or script to offer as "Szene": run through [HomeControl.runScene] with [action] (the plugin's own word, ""
     * = its natural action) on [target] ("" when the action needs none; [id] is then the action). [roomId] its room
     * (null = home-wide or unknown), [members] the entities it sets (empty = unknown).
     */
    class Scene(
        val id: String, val name: String, val action: String = "", val confirm: Boolean = false,
        val roomId: String? = null, val members: List<String> = emptyList(), val target: String = id,
    ) {
        /** A chosen scene (config `home.scenes`). */
        constructor(s: HomeScene) : this(s.id, s.label, s.action, s.confirm, target = s.entity)
    }

    /**
     * A room's own scenes among [list] (what [scenes] gives for the room: its own, then the home-wide ones), when the
     * home tells the scenes' rooms; else all of them.
     */
    fun roomScenes(list: List<Scene>, roomId: String): List<Scene> =
        if (list.any { it.roomId != null }) list.filter { it.roomId == roomId } else list

    private class Sub(val ids: Set<String>, val onChange: (EntityState) -> Unit) : AutoCloseable {
        var handle: AutoCloseable? = null
        var closed = false
        var poll: Runnable? = null
        override fun close() {
            if (closed) return
            closed = true
            subs.remove(this)
            Log.d(TAG, "watch closed (${subs.size} open)")
            poll?.let { Bg.main.removeCallbacks(it) }
            handle?.let { h -> Bg.io.execute { try { h.close() } catch (e: Exception) { Log.d(TAG, "close: ${e.message}") } } }
            handle = null
        }
    }

    private val states = HashMap<String, EntityState>()
    private val subs = ArrayList<Sub>()
    private val holdUntil = HashMap<String, Long>()
    private val held = HashMap<String, EntityState>()
    /** The home the cached states, rooms and scenes belong to (main thread). */
    private var source: HomeControl? = null
    /** Rooms and scenes change rarely (Home Assistant's registries; the plugin caches them as long). */
    private val cache = AsyncCache(TAG, ROOMS_TTL_MS, 32)

    /** Why the last rooms or scenes request failed, in the UI language ([AsyncCache.lastError]); null after one that answered. */
    val lastError: String? get() = cache.lastError

    /** The home in use ([PluginRegistry.home]: the demo one with `ui.demo` while no real home is ready), or null. Cheap, any thread. */
    private fun control(): HomeControl? = PluginRegistry.home()

    /** How the home stands (its name, set up or not, what to do), or null when there is no home plugin at all. Cheap. */
    fun status(ctx: Context): AreaStatus? = control()?.let { AreaStatus.of(it) }

    /** Whether OK can switch [id] (a tile, a mini tile on Start). Cheap, any thread. */
    fun canActivate(ctx: Context, id: String): Boolean = control()?.canActivate(id) == true

    /** The home in use, after checking it is the one the caches belong to (another home: they are dropped). Main thread. */
    private fun current(): HomeControl? {
        val h = control()
        if (h !== source) { source = h; states.clear(); cache.drop(); held.clear(); holdUntil.clear(); weathers = emptyList(); firstWeather = null }
        return h
    }

    /** Set up (no network, any thread). */
    fun ready(ctx: Context): Boolean = control()?.status()?.ready == true

    /**
     * Start's weather (config `home.weather`, chosen on the phone page or in Einstellungen → Zuhause), else the home's
     * first weather entity once [weather] (the callback) has asked for it; null = none known (yet). Any thread.
     */
    fun weather(ctx: Context): String? = Config.get(ctx).homeWeather.ifEmpty { null } ?: firstWeather

    /** The home's weather entities as they were asked last ([weather]; Einstellungen offers them). Any thread. */
    @Volatile var weathers: List<EntityInfo> = emptyList()
        private set

    @Volatile private var firstWeather: String? = null

    /**
     * [weather], asking the home for its weather entities when none is chosen nor known (cached like the rooms); [cb]
     * on the main thread with the entity, or null when the home has none or could not be asked. Main thread.
     */
    fun weather(ctx: Context, cb: (String?) -> Unit) {
        weather(ctx)?.let { return cb(it) }
        weathers(ctx) { cb(weather(ctx)) }
    }

    /** Asks the home's weather entities into [weathers] (cached like the rooms); [cb] on the main thread. Main thread. */
    fun weathers(ctx: Context, cb: (List<EntityInfo>) -> Unit) {
        val h = current() ?: return cb(emptyList())
        cache.get<List<EntityInfo>>("weathers", { list ->
            if (list != null && h === source) { weathers = list; firstWeather = list.firstOrNull()?.id }
            cb(weathers)
        }) { h.entities().filter { it.kind == DeviceKind.WEATHER } }
    }

    /** The owner's scene buttons (config `home.scenes`), the same way ([DemoHome.sampleScenes] in the demo). Any thread. */
    fun chosenScenes(ctx: Context): List<HomeScene> =
        Config.get(ctx).homeScenes.ifEmpty { if (control() === DemoHome) DemoHome.sampleScenes else emptyList() }

    /**
     * The chosen scene [id] names (a favourite: its label and how it runs, whatever state its entity has, e.g. a switch
     * used as „Gute Nacht“), or null. Any thread.
     */
    fun chosenScene(ctx: Context, id: String): Scene? = chosenScenes(ctx).firstOrNull { it.id == id }?.let { Scene(it) }

    /** The last known state of [id] (cached or pushed), or null. */
    fun state(id: String): EntityState? = states[id]

    /** A readable name for [id]: its state's name, else the home's [HomeControl.fallbackName] (no network). */
    fun name(id: String): String = states[id]?.name?.takeIf { it.isNotBlank() } ?: control()?.fallbackName(id) ?: id

    // ---- favourites (Zuhause, config `home.favorites`; main thread) ------------------------------------------

    /** The favourites in their order (at most [HomeFavorites.MAX]). */
    fun favorites(ctx: Context): List<String> = HomeFavorites.normalize(Config.get(ctx).homeFavorites)

    fun isFavorite(ctx: Context, id: String): Boolean = id in favorites(ctx)

    /** Adds [id] at the end; [HomeFavorites.Added.FULL] when there are [HomeFavorites.MAX] already. */
    fun addFavorite(ctx: Context, id: String): HomeFavorites.Added {
        val (list, r) = HomeFavorites.add(favorites(ctx), id)
        if (r == HomeFavorites.Added.ADDED) Config.get(ctx).homeFavorites = list
        return r
    }

    fun removeFavorite(ctx: Context, id: String) {
        val cur = favorites(ctx)
        if (id in cur) Config.get(ctx).homeFavorites = HomeFavorites.remove(cur, id)
    }

    /** Stores [list] as the favourites (the edit page's new order). */
    fun setFavorites(ctx: Context, list: List<String>) {
        val l = HomeFavorites.normalize(list)
        if (l != favorites(ctx)) Config.get(ctx).homeFavorites = l
    }

    /** The scene last run from Navi (Zuhause's Szenen card: "Filmabend zuletzt"); this process only. */
    var lastScene: String? = null
        private set

    /** The rooms in the home's order (cached [ROOMS_TTL_MS]); null when they could not be read (unreachable). */
    fun rooms(ctx: Context, force: Boolean = false, cb: (List<Room>?) -> Unit) {
        val h = current() ?: return cb(null)
        // A refresh that failed keeps the rooms there are.
        cache.get<List<Room>>("rooms", { r -> cb(r ?: cache.last<List<Room>>("rooms")?.takeIf { !force }) }, force) { StrictChecks.libraryDelay(); h.rooms() }
    }

    /**
     * Scenes: of [roomId] (the home's own order, the room's first), else the owner's chosen ones (config `home.scenes`,
     * the phone page; those this home can run) and, without those, every scene of the home. Null when they could not be
     * read.
     */
    fun scenes(ctx: Context, roomId: String?, cb: (List<Scene>?) -> Unit) {
        val h = current() ?: return cb(null)
        val chosen = if (roomId == null) chosenScenes(ctx).filter { it.entity.isEmpty() || h.canActivate(it.entity) } else emptyList()
        if (chosen.isNotEmpty()) return cb(chosen.map { Scene(it) })
        cache.get("scenes:${roomId.orEmpty()}", cb) { StrictChecks.libraryDelay(); h.scenes(roomId).map { Scene(it.id, it.name, roomId = it.roomId, members = it.members) } }
    }

    /**
     * The scene [id] (a favourite, a search hit): among the chosen ones (config `home.scenes`, with how they run), else
     * among every scene of the home; null when it is none (a device) or the home could not be asked.
     */
    fun scene(ctx: Context, id: String, cb: (Scene?) -> Unit) {
        val h = current() ?: return cb(null)
        chosenScene(ctx, id)?.let { return cb(it) }
        cache.get<List<Scene>>("scenes:", { all -> cb(all?.firstOrNull { it.id == id }) }) {
            h.scenes(null).map { Scene(it.id, it.name, roomId = it.roomId, members = it.members) }
        }
    }

    /**
     * What a scene sets, as lines: its members' names ("Deckenlicht"; their states are asked once when they are not
     * known yet, then [cb] comes again; until then the home's [HomeControl.fallbackName]). Empty when the home does not
     * tell (a script). [cb] on the main thread, at once with what is known.
     */
    fun sceneDevices(ctx: Context, scene: Scene, cb: (List<String>) -> Unit) {
        val ids = scene.members
        val h = current()
        fun names() = ids.map { id -> states[id]?.name ?: h?.fallbackName(id) ?: id }
        cb(names())
        val missing = ids.filter { it !in states }
        if (missing.isNotEmpty()) fetch(ctx, missing) { r, _ -> if (r != null) cb(names()) }
    }

    /**
     * Asks [ids] once (no watch), e.g. for the search; [cb] gets what arrived (also cached), or null and the error's
     * message when the home could not be asked.
     */
    fun fetch(ctx: Context, ids: List<String>, cb: (Map<String, EntityState>?, String?) -> Unit) {
        val h = current() ?: return cb(null, t("home.no_plugin"))
        if (ids.isEmpty()) return cb(emptyMap(), null)
        Bg.io.execute {
            var err: String? = null
            val r = try { h.states(ids) } catch (e: Exception) { Log.d(TAG, "states: ${e.message}"); err = Errors.text(e); null }
            Bg.main.post {
                if (r != null && h === source) for (s in r.values) apply(s)
                cb(r, err)
            }
        }
    }

    private val ignore: (Map<String, EntityState>?, String?) -> Unit = { _, _ -> }

    /**
     * Pushes every change of [ids] to [onChange] (main thread, after the cache took it) until the handle is closed.
     * Pages open it when they are shown and close it when they are hidden.
     */
    fun watch(ctx: Context, ids: Collection<String>, onChange: (EntityState) -> Unit): AutoCloseable {
        val sub = Sub(ids.toSet(), onChange)
        val h = current()
        if (h == null || ids.isEmpty() || h.status().ready != true) return sub.also { it.closed = true }
        subs += sub
        Log.d(TAG, "watch ${ids.size} entities (${subs.size} open)")
        val list = ids.toList()
        Bg.io.execute {
            val handle = try { h.watch(list) { st -> Bg.main.post { pushed(h, st) } } } catch (e: Exception) { Log.w(TAG, "watch: ${e.message}"); null }
            Bg.main.post {
                if (sub.closed) { handle?.let { Bg.io.execute { try { it.close() } catch (_: Exception) {} } }; return@post }
                sub.handle = handle
                if (handle == null) poll(ctx, sub, list)
                else Bg.main.postDelayed({ if (!sub.closed) list.filter { it !in states }.takeIf { it.isNotEmpty() }?.let { fetch(ctx, it, ignore) } }, MISSING_MS)
            }
        }
        return sub
    }

    /** No push from this home: ask while the page shows it (and a key was pressed lately). */
    private fun poll(ctx: Context, sub: Sub, ids: List<String>) {
        val r = object : Runnable {
            override fun run() {
                if (sub.closed) return
                val idle = Idle.isIdle()
                if (!idle) fetch(ctx, ids, ignore)
                Bg.main.postDelayed(this, POLL_MS)
            }
        }
        sub.poll = r
        r.run()
    }

    private fun pushed(h: HomeControl, st: EntityState) {
        if (h !== source) return
        val until = holdUntil[st.id]
        if (until != null && SystemClock.uptimeMillis() < until) { held[st.id] = st; return }
        apply(st)
    }

    /** Takes [st] into the cache and tells the watches that show it. */
    private fun apply(st: EntityState) {
        states[st.id] = st
        for (s in subs.toList()) if (st.id in s.ids && !s.closed) s.onChange(st)
    }

    /**
     * An optimistic change of [id]: shown at once. With [hold] (a level or target that is being adjusted) pushes for it
     * wait [HOLD_MS], then the newest applies; without (on/off) the next push applies at once.
     */
    private fun local(id: String, hold: Boolean, change: (EntityState) -> EntityState) {
        val cur = states[id] ?: return
        if (!hold) { holdUntil.remove(id); held.remove(id); apply(change(cur)); return }
        holdUntil[id] = SystemClock.uptimeMillis() + HOLD_MS
        apply(change(cur))
        Bg.main.removeCallbacks(release)
        Bg.main.postDelayed(release, HOLD_MS + 50)
    }

    private val release = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            var next = Long.MAX_VALUE
            for ((id, until) in holdUntil.toList()) {
                if (now >= until) { holdUntil.remove(id); held.remove(id)?.let { apply(it) } } else next = minOf(next, until)
            }
            if (next != Long.MAX_VALUE) Bg.main.postDelayed(this, next - now + 20)
        }
    }

    // ---- actions ----------------------------------------------------------------------------------------------------

    fun turn(ctx: Context, id: String, on: Boolean, onError: (String) -> Unit) {
        local(id, hold = false) { s ->
            // A dimmable light switched on shows its last level again when the push comes; until then "An".
            val lvl = if (s.kind == DeviceKind.COVER) (if (on) 100 else 0) else if (!on && s.level != null) 0 else s.level
            s.copy(active = on, level = lvl)
        }
        run(ctx, id, onError) { it.turn(id, on) }
    }

    /** The natural OK of a tile (toggle a light, run a script): [HomeControl.activate]. */
    fun toggle(ctx: Context, id: String, onError: (String) -> Unit) {
        val h = current() ?: return
        if (!h.canActivate(id)) return
        local(id, hold = false) { it.copy(active = !it.active) }
        run(ctx, id, onError) { it.activate(id) }
    }

    fun setLevel(ctx: Context, id: String, percent: Int, onError: (String) -> Unit) {
        local(id, hold = true) { s -> s.copy(active = if (s.kind == DeviceKind.MEDIA) s.active else percent > 0, level = percent) }
        run(ctx, id, onError) { it.setLevel(id, percent) }
    }

    fun setTarget(ctx: Context, id: String, value: Double, onError: (String) -> Unit) {
        local(id, hold = true) { it.copy(target = value) }
        run(ctx, id, onError) { it.setTarget(id, value) }
    }

    /** Runs a scene; [done] on the main thread with null, or the error's message. */
    fun activate(ctx: Context, scene: Scene, done: (String?) -> Unit) {
        val h = current() ?: return done(t("home.no_plugin"))
        Bg.io.execute {
            val err = try {
                h.runScene(scene.action, scene.target)
                null
            } catch (e: Exception) { Errors.text(e) }
            Bg.main.post {
                if (err == null) lastScene = scene.name
                done(err)
            }
        }
    }

    // ---- speakers (owner 2026-11-29: Musik's Audioausgabe, the hero while a speaker plays, Gäste) ----------------------

    /**
     * The home's speakers a music service plays on ([HomeControl.speakers]: Home Assistant's Sonos and their groups),
     * cached like the rooms; their states come through [watch] (media, volume = [EntityState.level]). Empty without a
     * home; null when it could not be asked.
     */
    fun speakers(ctx: Context, cb: (List<Speaker>?) -> Unit) {
        val h = current() ?: return cb(emptyList())
        if (h.status().ready != true) return cb(emptyList())
        cache.get("speakers:${h.id}", cb) { h.speakers() }
    }

    /** The speaker Navi last sent music to (Musik's hero shows it first while it plays). Main thread. */
    var sentTo: String? = null

    /** The speakers known from the last answer (Musik's hero looks for one that plays); empty before it. Main thread. */
    fun speakersNow(): List<Speaker> = current()?.let { h -> cache.last<List<Speaker>>("speakers:${h.id}") }.orEmpty()

    /**
     * Plays the share link [link] on [speaker] ([HomeControl.playLink]; a group joins its members first). [done] on the
     * main thread with null or the error's message.
     */
    fun playOn(ctx: Context, speaker: String, link: String, done: (String?) -> Unit) {
        val h = current() ?: return done(t("home.no_plugin"))
        local(speaker, hold = false) { s -> s.copy(active = true, media = (s.media ?: SpeakerMedia(true)).copy(playing = true)) }
        Bg.io.execute {
            val err = try { h.playLink(speaker, link); null } catch (e: Exception) { Log.w(TAG, "play on $speaker: ${e.message}"); Errors.text(e) }
            Bg.main.post { if (err != null) failed(ctx, speaker) else sentTo = speaker; done(err) }
        }
    }

    /** ⏯, ⏮, ⏭ of a speaker: the pages show play/pause at once. */
    fun speakerControl(ctx: Context, speaker: String, action: MusicControl, onError: (String) -> Unit) {
        val flip = when (action) { MusicControl.TOGGLE -> null; MusicControl.PLAY -> true; MusicControl.PAUSE -> false; else -> return run(ctx, speaker, onError) { it.speakerControl(speaker, action) } }
        local(speaker, hold = false) { s ->
            val m = s.media ?: return@local s
            s.copy(media = m.copy(playing = flip ?: !m.playing))
        }
        run(ctx, speaker, onError) { it.speakerControl(speaker, action) }
    }

    /**
     * The volume of [ids] together ([SpeakerVolume]: a group's members, a speaker alone) one step [up] or down from what
     * they show (the quietest one's): every one of them to the new value. Returns it, or null when none is known.
     */
    fun stepVolume(ctx: Context, ids: List<String>, up: Boolean, onError: (String) -> Unit): Int? {
        val cur = SpeakerVolume.of(ids, states) ?: return null
        val to = SpeakerVolume.step(cur, up)
        for (id in ids) if (states[id]?.level != to) setLevel(ctx, id, to, onError)
        return to
    }

    /** Main thread: the states the pages know (pushed), for [SpeakerVolume]'s rules. */
    fun statesNow(): Map<String, EntityState> = states

    /** [members] play with [leader] ([HomeControl.group]); the speakers' groups change by push. */
    fun group(ctx: Context, leader: String, members: List<String>, onError: (String) -> Unit) =
        run(ctx, leader, onError) { it.group(leader, members) }

    fun ungroup(ctx: Context, speaker: String, onError: (String) -> Unit) = run(ctx, speaker, onError) { it.ungroup(speaker) }

    /** Blocking (the API): the speakers, asked again. Throws when the home cannot be asked; empty without a home. */
    fun speakersBlocking(): List<Speaker> = control()?.takeIf { it.status().ready }?.speakers().orEmpty()

    /** Blocking (the API): [playOn] on the caller's thread; throws what the home threw. */
    fun playOnBlocking(speaker: String, link: String) {
        val h = speakerHome() ?: throw IllegalStateException("no home")
        h.playLink(speaker, link)
        Bg.main.post { sentTo = speaker }
    }

    /** Blocking (the API): the home in use for a speaker action, null without a ready one. */
    fun speakerHome(): HomeControl? = control()?.takeIf { it.status().ready }

    private fun run(ctx: Context, id: String, onError: (String) -> Unit, block: (HomeControl) -> Unit) {
        val h = current() ?: return
        Bg.io.execute {
            val err = try { block(h); null } catch (e: Exception) { Log.w(TAG, "$id: ${e.message}"); Errors.text(e) }
            if (err != null) Bg.main.post {
                onError(err)
                failed(ctx, id)
            }
        }
    }

    /** A change of [id] failed: the real state again (the optimistic one was wrong). Main thread. */
    private fun failed(ctx: Context, id: String) {
        holdUntil.remove(id)
        held.remove(id)
        fetch(ctx, listOf(id), ignore)
    }

    // ---- the API and the phone page (blocking, on their worker threads; never the main thread) --------------------

    /**
     * Blocking: the states of [ids] as the pages know them where a watch keeps them current (pushed), the rest asked once
     * and taken into the cache (the pages see them too). An id that is missing is unknown, or the home could not be asked.
     */
    fun statesBlocking(ctx: Context, ids: List<String>): Map<String, EntityState> {
        // A main thread that does not answer in time (a cold start): every state from the home.
        val (h, live) = try {
            Bg.onMain { current() to ids.mapNotNull { id -> states[id]?.takeIf { watched(id) } } }
        } catch (e: java.util.concurrent.TimeoutException) { control() to emptyList() }
        if (h == null) return emptyMap()
        val missing = ids.filter { id -> live.none { it.id == id } }
        val asked = if (missing.isEmpty()) emptyMap() else try { h.states(missing) } catch (e: Exception) { Log.d(TAG, "states: ${e.message}"); emptyMap() }
        if (asked.isNotEmpty()) Bg.main.post { for (st in asked.values) pushed(h, st) }
        return live.associateBy { it.id } + asked
    }

    /** Whether a push keeps [id] current (an open watch with a push handle shows it). Main thread. */
    private fun watched(id: String) = subs.any { !it.closed && it.handle != null && id in it.ids }

    /**
     * Blocking: [toggle] for the API: the pages show the change at once, the call runs on the caller's thread and throws
     * what the home threw (the real state is asked again then). False when there is no home or [id] cannot be switched.
     */
    fun toggleBlocking(ctx: Context, id: String): Boolean {
        val h = Bg.onMain {
            current()?.takeIf { it.canActivate(id) }?.also { local(id, hold = false) { s -> s.copy(active = !s.active) } }
        } ?: return false
        try {
            h.activate(id)
        } catch (e: Exception) {
            Bg.main.post { failed(ctx, id) }
            throw e
        }
        return true
    }

    /**
     * Blocking: the natural action of a source's wake device [id] (config `sources[].wake`), before Navi puts the source
     * on the TV. Never throws: a wake that fails must not keep the TV from switching (logged). False when there is no
     * ready home, [id] cannot be activated or the call failed.
     */
    fun wakeBlocking(id: String): Boolean {
        val h = control()?.takeIf { it.status().ready && it.canActivate(id) }
        if (h == null) { Log.w(TAG, "wake $id: no ready home for it"); return false }
        return try { h.activate(id); true } catch (e: Exception) { Log.w(TAG, "wake $id: ${e.message}"); false }
    }

    /** Blocking: runs a chosen scene (config `home.scenes`) like [run]; throws what the home threw. False without a home. */
    fun runBlocking(ctx: Context, scene: HomeScene): Boolean {
        val h = control() ?: return false
        Scene(scene).let { h.runScene(it.action, it.target) }
        return true
    }

    /**
     * Blocking: every entity the phone page offers for tiles and scenes ([HomeControl.entities]). Not cached (asked once
     * per page view or save). Throws when the home cannot be asked; null without a home.
     */
    fun entitiesBlocking(): List<EntityInfo>? = control()?.entities()

    /** Blocking: the home's own scenes for the phone page's picker (all rooms, not cached). Throws like [entitiesBlocking]. */
    fun offeredScenesBlocking(): List<EntityInfo>? = control()?.scenes()
}
