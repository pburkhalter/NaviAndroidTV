package ch.pburkhalter.navitv.content

import android.content.Context
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.GameService
import ch.pburkhalter.navitv.core.PlayedTitle
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.plugins.PluginRegistry
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** How a console stands: the TV can switch to it ([READY]), it is online ([ONLINE]), off, or its input is not known. */
enum class ConsoleState { READY, ONLINE, OFF, UNKNOWN }

/**
 * A console as the pages show it: config `sources[]` (name, input, colour, caption), the state from the source plugin
 * and the game account ([ch.pburkhalter.navitv.core.GameService]: online, what was played). [input] "HDMI 3" or ""
 * (not detected); [color] its configured colour; [hint] what to do when its input is not
 * known; [online] the account is online (also without a game); [account] the name of its game account while that is
 * not set up yet; [error] why its account's games could not be read.
 */
class Console(
    val id: String,
    val name: String,
    val short: String,
    val input: String,
    val color: Int,
    val state: ConsoleState,
    val playing: PlayedTitle? = null,
    val recent: List<PlayedTitle> = emptyList(),
    val hint: String = "",
    val sourceRef: String = "",
    val caption: String = short,
    val online: Boolean = playing != null,
    val account: String? = null,
    val error: String? = null,
    /** The Home device that wakes it before the TV switches (config `sources[].wake`), "" = none. */
    val wake: String = "",
)

/**
 * What one game account played, for the API ([GamesRepo.playedBlocking]): [ready] false = not set up (nothing else
 * known); [playing] what runs now; [recent] newest first, without what runs now; [error] why its games could not be read.
 */
class AccountGames(val name: String, val ready: Boolean, val playing: PlayedTitle?, val recent: List<PlayedTitle>, val error: String?)

/**
 * The consoles for the pages and Start's Spielen card (docs/design.md → Layers): UI-free, built from config
 * `sources[]` (enabled consoles), the source plugins (can the TV switch to it?) and the game accounts (online, recently
 * played; asked on a worker thread, at most every 5 minutes for every page, card and API call together: Sony asks to
 * keep requests low). With `ui.demo` and neither a source nor a game plugin ready ([PluginRegistry.demoConsoles]),
 * [DemoGames] stands in. "Zuletzt gespielt" is information only; starting a console puts it on the TV.
 */
object GamesRepo {
    private const val PREFS = "navi_games"
    private const val LAST = "lastConsole"
    private const val LAST_AT = "lastConsoleAt"

    private const val TAG = "NaviGames"
    private const val TTL_MS = 5 * 60_000L
    /** Titles asked per account (the API's list); the pages show the newest [PAGE_RECENT]. */
    private const val RECENT = 14
    private const val PAGE_RECENT = 10

    /** "HDMI3", "hdmi 3" in a source id (compiled once: [build] runs per console on the main thread). */
    private val HDMI = Regex("(?i)hdmi\\s*(\\d+)")

    /** What a game account says (by account id). */
    private class Played(val online: Boolean, val playing: PlayedTitle?, val recent: List<PlayedTitle>, val error: String?)

    private val cache = AsyncCache(TAG, TTL_MS, 4)

    /**
     * The consoles: at once from the config (and the last game data), then again when fresh game data arrived (at most
     * every [TTL_MS]).
     */
    fun consoles(ctx: Context, cb: (List<Console>) -> Unit) {
        if (PluginRegistry.demoConsoles()) return cb(DemoGames.shown(ctx))
        cb(build(ctx))
        val gs = PluginRegistry.games().filter { it.status().ready }
        if (gs.isEmpty() || cache.fresh(KEY)) return
        val app = ctx.applicationContext
        cache.get<Map<String, Played>>(KEY, { cb(build(app)) }) { ask(gs) }
    }

    private const val KEY = "games"

    /**
     * Blocking: what the ready accounts [gs] say (by account id), each asked at the same time on [Bg.flows] (two
     * unreachable services: one time limit, not one after the other).
     */
    private fun ask(gs: List<GameService>): Map<String, Played> =
        gs.map { g -> g to Bg.flows.submit(Callable { ask(g) }) }.associate { (g, f) -> g.id to f.get() }

    /** Blocking: what account [g] says; a failure is its reason in the UI language ([Errors.text]). */
    private fun ask(g: GameService): Played {
        val p = try { g.presence() } catch (e: Exception) { Log.d(TAG, "${g.id} presence: ${e.message}"); null }
        var error: String? = null
        val recent = try { g.recent(RECENT) } catch (e: Exception) { Log.d(TAG, "${g.id} recent: ${e.message}"); error = "${g.name}: ${Errors.text(e)}"; emptyList() }
        return Played(p?.online == true, p?.playing, recent.filter { it.name != p?.playing?.name }, error)
    }

    /**
     * Blocking (the API, a worker thread): what the game accounts of console [source] (every account when null) played,
     * through the same cache as the pages (a fresh answer is not asked again). Real accounts only, never the demo.
     */
    fun playedBlocking(source: String?): List<AccountGames> {
        val accounts = PluginRegistry.games().filter { source == null || source in it.sourceIds }
        val played = if (accounts.none { it.status().ready }) emptyMap() else {
            val latch = CountDownLatch(1)
            var answer: Map<String, Played>? = null
            Bg.main.post {
                val gs = PluginRegistry.games().filter { it.status().ready }
                cache.get<Map<String, Played>>(KEY, { answer = it; latch.countDown() }) { ask(gs) }
            }
            if (!latch.await(BLOCKING_WAIT_S, TimeUnit.SECONDS)) Log.w(TAG, "game accounts did not answer in $BLOCKING_WAIT_S s")
            answer.orEmpty()
        }
        return accounts.map { g ->
            val p = played[g.id]
            AccountGames(g.name, g.status().ready, p?.playing, p?.recent.orEmpty(), p?.error)
        }
    }

    private const val BLOCKING_WAIT_S = 30L

    private fun build(ctx: Context): List<Console> {
        val played = cache.last<Map<String, Played>>(KEY)
        return Config.get(ctx).consoles.map { c ->
            val src = PluginRegistry.source(c.source)
            val accounts = PluginRegistry.games().filter { c.id in it.sourceIds }
            val g = played?.let { m -> accounts.firstNotNullOfOrNull { m[it.id] } }
            val presence = accounts.firstOrNull { it.status().ready }
            val input = c.source.substringAfter(':', "").let { id -> HDMI.find(id)?.let { "HDMI ${it.groupValues[1]}" } }
                ?: if (c.hdmi > 0) "HDMI ${c.hdmi}" else ""
            val state = when {
                g?.playing != null -> ConsoleState.ONLINE
                src != null && src.first.status().ready -> ConsoleState.READY
                presence != null && g != null -> ConsoleState.OFF
                else -> ConsoleState.UNKNOWN
            }
            Console(c.id, c.name, c.short, input, c.color, state, g?.playing, g?.recent.orEmpty().take(PAGE_RECENT), c.hint, c.source,
                caption = c.caption, online = g?.online == true || g?.playing != null,
                account = if (presence == null) accounts.firstOrNull()?.name else null, error = g?.error, wake = c.wake)
        }
    }

    /**
     * The card picture shipped for console [id] (`sources/<id>_card.jpg`, 640 × 344, made by tools/consolecards), or
     * null: for cards, tiles and colour fields. Cheap after the first call.
     */
    fun artUrl(ctx: Context, id: String): String? =
        if ("${id}_card.jpg" in cards(ctx)) "${Images.ASSET}sources/${id}_card.jpg" else null

    /**
     * The same picture whole at 1920 × 1080 (`sources/<id>_wall.jpg`, tools/consolecards) for a console that fills the
     * screen or a stage larger than the card (owner 2026-12-05: the card stretched over the screen was pixelated);
     * without one the card ([artUrl]). Loaded at the display size like every picture.
     */
    fun wallUrl(ctx: Context, id: String): String? =
        if ("${id}_wall.jpg" in cards(ctx)) "${Images.ASSET}sources/${id}_wall.jpg" else artUrl(ctx, id)

    /** The product picture staged for Spielen (`sources/<id>_shot.png`, made by tools/consoleshot), or null. */
    fun shotUrl(ctx: Context, id: String): String? =
        if ("${id}_shot.png" in cards(ctx)) "${Images.ASSET}sources/${id}_shot.png" else null

    /**
     * The game account that reads console [c]'s games, as a status for the page (ready, and where it is set up), or
     * null when no plugin reads this console's games (or the demo stands in). Cheap: no network.
     */
    fun account(c: Console): AreaStatus? =
        if (PluginRegistry.demoConsoles()) null else PluginRegistry.games().firstOrNull { c.id in it.sourceIds }?.let { AreaStatus.of(it) }

    @Volatile private var cardFiles: Set<String>? = null
    private fun cards(ctx: Context): Set<String> =
        cardFiles ?: (ctx.assets.list("sources")?.toSet() ?: emptySet()).also { cardFiles = it }

    /**
     * Lists the console pictures and reads the console last started on a worker at process start (Spielen's pages ask
     * for both while built: [lastStartedNow]).
     */
    fun warm(ctx: Context) {
        val app = ctx.applicationContext
        Bg.cpu.execute { cards(app); lastStarted(app) }
    }

    /**
     * Wakes [c] through its wake device, if it has one, then puts it on the TV. The blocking work runs on [Bg.flows],
     * since a TV may take seconds. [cb] runs on the main thread: null = the TV switched, else what went wrong in the UI
     * language ([Errors.text], never the platform's English; "" = nothing to say; [Console.hint] while its input is
     * unknown, after the wake). A console that switched is kept as the one last used ([lastStarted]).
     */
    fun start(ctx: Context, c: Console, cb: (String?) -> Unit) {
        val src = PluginRegistry.source(c.sourceRef)
        if (src == null && c.wake.isEmpty()) return cb(c.hint)
        val app = ctx.applicationContext
        Bg.flows.execute {
            // The wake comes first: a console needs seconds for a picture, and the TV can switch meanwhile.
            if (c.wake.isNotEmpty()) HomeRepo.wakeBlocking(c.wake)
            val err = if (src == null) c.hint else try { src.first.activate(src.second); null } catch (e: Exception) {
                Log.w(TAG, "start ${c.id}: ${e.message}"); Errors.text(e)
            }
            if (err == null) {
                val at = System.currentTimeMillis()
                started = c.id to at
                startedRead = true
                app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(LAST, c.id).putLong(LAST_AT, at).commit()
            }
            Bg.main.post { cb(err) }
        }
    }

    /**
     * The console last put on the TV through Navi and when (ms), or null (owner 2026-12-06: Vollbild's Spielen shows
     * the console used last). Blocking (its first read loads the preferences file): a worker thread.
     */
    fun lastStarted(ctx: Context): Pair<String, Long>? {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val id = p.getString(LAST, null)
        val last = id?.let { it to p.getLong(LAST_AT, 0L) }
        // A start since the read is newer than the file's answer.
        if (startedRead) return started
        started = last
        startedRead = true
        return last
    }

    /**
     * [lastStarted] as far as it is known without the disk (read by [warm] at process start, kept by [start]): for the
     * main thread (Fokus's Spielen orders its consoles while it is built). Null before the first read too.
     */
    fun lastStartedNow(): Pair<String, Long>? = started

    @Volatile private var started: Pair<String, Long>? = null
    @Volatile private var startedRead = false

    /** The consoles as they stand now: the config and the last game data (no network). */
    fun current(ctx: Context): List<Console> = if (PluginRegistry.demoConsoles()) DemoGames.shown(ctx) else build(ctx)

    /** The console [id] of config `sources[]` as it stands now (no network), or null. */
    fun console(ctx: Context, id: String): Console? = current(ctx).firstOrNull { it.id == id }

    /**
     * Whether [c] delivers a picture now ([ch.pburkhalter.navitv.core.SourceControl.signal], blocking work on a worker
     * thread); [cb] on the main thread: true, false, or null when its source plugin cannot tell.
     */
    fun signal(c: Console, cb: (Boolean?) -> Unit) {
        val src = PluginRegistry.source(c.sourceRef) ?: return cb(null)
        Bg.flows.execute {
            val s = try { src.first.signal(src.second) } catch (e: Exception) { Log.d(TAG, "signal ${c.id}: ${e.message}"); null }
            Bg.main.post { cb(s) }
        }
    }
}
