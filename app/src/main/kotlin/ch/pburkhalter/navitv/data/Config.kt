package ch.pburkhalter.navitv.data

import android.content.Context
import android.os.SystemClock
import android.util.Log
import ch.pburkhalter.navitv.content.HomeFavorites
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.net.str
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Designs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * Launcher configuration: one JSON document in app storage, readable and patchable through the API.
 * Secrets (tokens) live in a separate file and are never returned by the API.
 *
 * Threads: plugins change their sections from worker threads while the main thread reads and the writer serialises,
 * so every object of the document holds [lock] for each access ([Locked]; loading, [obj], [plugin] and [patch] make
 * them so). Arrays are not guarded: they are replaced as a whole, never changed in place.
 *
 * Saving: [save] (and [changed]) only ask for a write; one background thread writes the newest state shortly after the
 * last request (a held slider writes once), durably ([JsonFiles]). [flush] writes at once, before the process is killed.
 */
class Config private constructor(private val file: File, src: JSONObject) {
    /** Held by every access to the document's objects; hold it yourself for several steps that belong together. */
    val lock = Any()
    val json: JSONObject = locked(src)
    private val changes = AtomicLong()
    /** Generation of the state on disk ([write] never lets an older state overwrite a newer one). */
    private var written = 0L
    private val fileLock = Any()
    private val pendingLock = Any()
    private var pending: ScheduledFuture<*>? = null
    private var burstStart = 0L

    /** Grows with every [save] request: a cache built from the config is valid while this stays the same. */
    val generation: Long get() = changes.get()

    private val listeners = ArrayList<Pair<Any, () -> Unit>>()

    /** [l] runs on the main thread after every change; [owner] (the activity) drops it with [clearListeners]. */
    fun onChange(owner: Any, l: () -> Unit) { listeners += owner to l }

    /**
     * All listeners are UI (an activity and its screens): dropped when that activity is destroyed. Only its own: a
     * finishing activity is destroyed only after its successor was created, and clearing everything then left the
     * new pages without updates (settings changed, cards stayed).
     */
    fun clearListeners(owner: Any) { listeners.removeAll { it.first === owner } }

    fun changed() {
        save()
        // A copy: a listener may register another one (a page built while handling the change).
        Bg.main.post { listeners.toList().forEach { it.second() } }
    }

    // ---- typed accessors ------------------------------------------------------------------------------------

    /** UI language override ("en", "de" …); "" = the system language. Takes effect at the next start. */
    var language: String
        get() = obj("ui").optString("language")
        set(v) { obj("ui").put("language", v); changed() }

    /**
     * Destinations switched off (`ui.navHide`, keys like "play"; Einstellungen → Allgemein → Bereiche writes it through
     * [ch.pburkhalter.navitv.nav.Nav.withHidden]); Start and Einstellungen cannot be hidden. Applies at once.
     */
    var navHidden: List<String>
        get() = strings(obj("ui").optJSONArray("navHide"))
        set(v) { obj("ui").put("navHide", JSONArray(v)); changed() }

    /** The selected Start layout. Older, unknown style names still map to picture cards. */
    var startStyle: String
        get() = startStyleValue(obj("ui").optString("startStyle"))
        set(v) { obj("ui").put("startStyle", startStyleValue(v)); changed() }

    /**
     * The design (`ui.design`, docs/designs.md): an id of [Designs] ([Designs.CLEAR] by default and for an unknown id).
     * Applies at the next start. Switching it hands the fairy back to the new design's default ([fairyEnabled]).
     */
    var design: String
        get() = Designs.byId(obj("ui").optString("design")).id
        set(v) {
            val id = Designs.byId(v).id
            if (id != design) fairy.remove("enabled")
            obj("ui").put("design", id); changed()
        }

    /** The design's brightness (`ui.designMode`: dark/light where the design has both; "" = its default). Next start. */
    var designMode: String
        get() = Designs.mode(Designs.byId(design), obj("ui").optString("designMode"))
        set(v) { obj("ui").put("designMode", v); changed() }

    /**
     * Demo content for Start's live cards (`ui.demo`, adb/API only, never on by default): realistic made-up data
     * without any login, for reviewing the cards on the emulator.
     */
    val demo: Boolean get() = obj("ui").optBoolean("demo", false)

    val fairy: JSONObject get() = obj("fairy")
    var fairyEnabled: Boolean
        get() = fairy.optBoolean("enabled", Designs.byId(design).fairyByDefault)
        set(v) { fairy.put("enabled", v); changed() }
    var fairyLively: Boolean
        get() = fairy.optBoolean("lively", true)
        set(v) { fairy.put("lively", v); changed() }
    /** Seconds without a key until she gets bored (`fairy.boredAfter`, default 60, at least 5) and flies away (`fairy.awayAfter`, 120, at least 10). */
    val fairyBoredMs: Long get() = fairy.optLong("boredAfter", 60).coerceAtLeast(5) * 1000
    val fairyAwayMs: Long get() = fairy.optLong("awayAfter", 120).coerceAtLeast(10) * 1000

    /** Entries on Start (its cards), in order: watch, music, play, home. */
    val startPages: List<String> get() = strings(json.optJSONArray("start")) .ifEmpty { START_DEFAULT }

    /** Start's entries in order (Einstellungen → Allgemein → Bedienung → Karten auf der Startseite); null: the default. */
    fun setStartPages(keys: List<String>?) {
        synchronized(lock) { if (keys == null) json.remove("start") else json.put("start", JSONArray(keys)) }
        changed()
    }

    /**
     * Video player (`watch.player`, docs/design.md → player): "navi" = Navi's own player (default; used when the
     * library can stream to it), "external" = the library's own app (Moonfin deep link).
     */
    var watchPlayer: String
        get() = if (obj("watch").optString("player") == "external") "external" else "navi"
        set(v) { obj("watch").put("player", if (v == "external") "external" else "navi"); changed() }

    /** The media library shown on Ansehen (`watch.library`, a plugin id; "" = the first one). */
    val watchLibrary: String get() = obj("watch").optString("library")

    /** The live TV plugin (`watch.liveTv`, a plugin id; "" = the first one). */
    val watchLiveTv: String get() = obj("watch").optString("liveTv")

    /**
     * How the overview grids show the library [key] ("movies", "series"; `watch.views.<key>`: view, size, sort,
     * filters — docs/design.md → Overview views), or null while it was never set. A copy: the caller only reads it.
     */
    fun libraryView(key: String): JSONObject? = synchronized(lock) {
        obj("watch").optJSONObject("views")?.optJSONObject(key)?.let { JSONObject(it.toString()) }
    }

    internal data class ProfilePreferences(
        val values: Map<String, String> = emptyMap(), val pending: Map<String, String> = emptyMap(),
    ) {
        fun confirmed(sent: Map<String, String>, remote: Map<String, String>): ProfilePreferences {
            val unconfirmed = pending.filter { (key, value) -> sent[key] != value }
            return ProfilePreferences(values + remote + unconfirmed, unconfirmed)
        }
    }

    /** A local cache and unconfirmed edits, stored together so a restart can retry an offline change. */
    internal fun profilePreferences(
        key: String, edit: ((ProfilePreferences) -> ProfilePreferences)? = null,
    ): ProfilePreferences {
        var updated = false
        val next = synchronized(lock) {
            val profiles = obj("profiles")
            val entry = profiles.optJSONObject("serverPreferences")?.optJSONObject(key)
            fun read(name: String): Map<String, String> {
                val o = entry?.optJSONObject(name) ?: return emptyMap()
                return o.keys().asSequence().mapNotNull { k -> (o.opt(k) as? String)?.let { k to it } }.toMap()
            }
            val old = ProfilePreferences(read("values"), read("pending"))
            val result = edit?.invoke(old) ?: old
            if (result != old) {
                child(profiles, "serverPreferences").put(key, locked(JSONObject()
                    .put("values", JSONObject(result.values)).put("pending", JSONObject(result.pending))))
                updated = true
            }
            result
        }
        if (updated) changed()
        return next
    }

    /** Keeps [v] as the library [key]'s look (written shortly after; no listeners: only the page that set it reads it). */
    fun setLibraryView(key: String, v: JSONObject) {
        synchronized(lock) { child(obj("watch"), "views").put(key, locked(v)) }
        save()
    }

    /**
     * Für dich's rows of [kind] ("movies" or "series") for the library account [account] (owner 2026-11-29, A7: per
     * account until there are profiles): their ids in order, each on or off (`watch.forYou.<account>.<kind>` =
     * [{row, on}]). Unknown ids are left out, missing ones added (on) at the end; default [FOR_YOU_ROWS], all on.
     */
    fun forYouRows(account: String, kind: String): List<Pair<String, Boolean>> = synchronized(lock) {
        val a = obj("watch").optJSONObject("forYou")?.optJSONObject(account)?.optJSONArray(kind)
        val out = ArrayList<Pair<String, Boolean>>()
        if (a != null) for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val id = o.optString("row")
            if (id in FOR_YOU_ROWS && out.none { it.first == id }) out += id to o.optBoolean("on", true)
        }
        for (id in FOR_YOU_ROWS) if (out.none { it.first == id }) out += id to true
        out
    }

    /** Keeps Für dich's rows of [kind] for [account] (null: back to the standard); the pages follow at their next show. */
    fun setForYouRows(account: String, kind: String, rows: List<Pair<String, Boolean>>?) {
        synchronized(lock) {
            val acc = child(child(obj("watch"), "forYou"), account)
            if (rows == null) acc.remove(kind)
            else acc.put(kind, org.json.JSONArray().apply { for ((id, on) in rows) put(JSONObject().put("row", id).put("on", on)) })
        }
        changed()
    }

    /** What the player does at a skippable part ([SKIP_TYPES]): `watch.skip.<type>` = ask (default) | auto | never. */
    fun skipMode(type: String): String = obj("watch").optJSONObject("skip")?.optString(type)?.takeIf { it in SKIP_MODES } ?: "ask"

    fun setSkipMode(type: String, mode: String) {
        synchronized(lock) { child(obj("watch"), "skip").put(type, mode.takeIf { it in SKIP_MODES } ?: "ask") }
        changed()
    }

    /** The skippable parts the player has met (`watch.skipSeen`): the settings offer rows only for these. */
    val skipSeen: Set<String> get() = synchronized(lock) {
        obj("watch").optJSONArray("skipSeen")?.let { a -> (0 until a.length()).map { a.optString(it) }.filter { it in SKIP_TYPES }.toSet() }.orEmpty()
    }

    /** The player met [types] (kept once each; written shortly after). */
    fun sawSkips(types: Collection<String>) {
        val add = types.filter { it in SKIP_TYPES && it !in skipSeen }
        if (add.isEmpty()) return
        synchronized(lock) {
            val all = (skipSeen + add).sortedBy { SKIP_TYPES.indexOf(it) }
            obj("watch").put("skipSeen", org.json.JSONArray(all))
        }
        save()
    }

    /** Profiles (I1): „Wer sieht gerade fern?“ at a cold start and after standby (`profiles.ask`, default on). */
    var profilesAsk: Boolean
        get() = obj("profiles").optBoolean("ask", true)
        set(v) { obj("profiles").put("ask", v); changed() }

    /**
     * The Wi-Fi guests join for Musik's „Gäste“ (owner 2026-11-29, draft D: `guests.ssid`; its password is the secret
     * [GuestWifi.SECRET], set on the phone page), "" = not set.
     */
    var guestSsid: String
        get() = obj("guests").optString("ssid")
        set(v) { obj("guests").put("ssid", v); changed() }

    /** The account shown as „Gast“ (`profiles.guest`), "" = none. */
    var profilesGuest: String
        get() = obj("profiles").optString("guest")
        set(v) { obj("profiles").put("guest", v); changed() }

    /**
     * A profile's own name in Navi (`profiles.names`: account id → name; owner 2026-11-29: Jellyfin keeps only a user
     * name), null when none was given ([ch.pburkhalter.navitv.content.Profiles.displayName] derives one then).
     */
    fun profileName(account: String): String? = synchronized(lock) {
        obj("profiles").optJSONObject("names")?.optString(account)?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** Sets [account]'s name; null or blank: the one derived from its user name again. */
    fun setProfileName(account: String, name: String?) {
        synchronized(lock) {
            val names = child(obj("profiles"), "names")
            if (name.isNullOrBlank()) names.remove(account) else names.put(account, name.trim())
        }
        changed()
    }

    /** „Schaust du noch?“ after this many episodes in a row without a key (`watch.stillWatching`, 0 = off, default 3). */
    var stillWatching: Int
        get() = obj("watch").optInt("stillWatching", 3).takeIf { it == 0 || it in 2..5 } ?: 3
        set(v) { obj("watch").put("stillWatching", if (v == 0 || v in 2..5) v else 3); changed() }

    /** The emulator's demo media server (`ui.demoMedia`, adb/API only; default tools/demo_media on the host), ending in "/". */
    val demoMedia: String get() = obj("ui").optString("demoMedia").ifEmpty { "http://10.0.2.2:8642/" }.let { if (it.endsWith("/")) it else "$it/" }

    /** The setup wizard was finished once (`setup.done`); until then it opens on Start. */
    var setupDone: Boolean
        get() = obj("setup").optBoolean("done", false)
        set(v) { obj("setup").put("done", v); save() }

    /** Where the box stands (`location`: lat/lon for the sun's phases, default Zurich; `name` for Zuhause's card, "" = none). */
    val locationLat: Double get() = obj("location").optDouble("lat", 47.37)
    val locationLon: Double get() = obj("location").optDouble("lon", 8.54)
    val locationName: String get() = obj("location").optString("name")

    fun apps(page: String): List<AppRef> {
        val arr = obj(page).optJSONArray("apps") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { AppRef.from(arr.optJSONObject(it)) }
    }

    fun setApps(page: String, refs: List<AppRef>) {
        obj(page).put("apps", JSONArray().apply { refs.forEach { put(it.toJson()) } })
        changed()
    }

    /** External sources on TV inputs (consoles, players, …); config key `sources`. */
    val sources: List<ExternalSource>
        get() {
            val arr = json.optJSONArray("sources") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { ExternalSource.from(arr.optJSONObject(it)) }
        }

    /** The consoles Spielen shows: the enabled [sources] of category console. */
    val consoles: List<ExternalSource> get() = sources.filter { it.enabled && it.category == ExternalSource.CONSOLE }

    fun setSources(list: List<ExternalSource>) {
        json.put("sources", JSONArray().apply { list.forEach { put(it.toJson()) } })
        changed()
    }

    /**
     * Start's weather (`home.weather`, owner 2026-11-28: the Zuhause card's weather, the tiles are gone): an entity id of
     * the home; "" = the home's first weather entity ([ch.pburkhalter.navitv.content.HomeRepo.weather]).
     */
    var homeWeather: String
        get() = obj("home").optString("weather")
        set(v) { obj("home").put("weather", v); changed() }

    val homeScenes: List<HomeScene>
        get() {
            val arr = obj("home").optJSONArray("scenes") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { HomeScene.from(arr.optJSONObject(it)) }
        }

    fun setHomeScenes(scenes: List<HomeScene>) {
        obj("home").put("scenes", JSONArray().apply { scenes.forEach { put(it.toJson()) } })
        changed()
    }

    /**
     * Zuhause's favourites (`home.favorites`, docs/design.md → Zuhause favourites): entity ids of devices and scenes
     * in their order, at most [ch.pburkhalter.navitv.content.HomeFavorites.MAX]; none by default.
     */
    var homeFavorites: List<String>
        get() = strings(obj("home").optJSONArray("favorites")).distinct()
        set(v) { obj("home").put("favorites", JSONArray(v)); changed() }

    /** Overrides for the two Zuhause shelves. New items appear until explicitly hidden. */
    enum class HomeShelf(val key: String) { SCENES("scenes"), ROOMS("rooms") }

    fun hiddenHomeItems(shelf: HomeShelf): Set<String> = synchronized(lock) {
        strings(obj("home").optJSONObject("hiddenOverview")?.optJSONArray(shelf.key)).toSet()
    }

    fun setHomeItemVisible(shelf: HomeShelf, id: String, visible: Boolean) {
        synchronized(lock) {
            val hidden = hiddenHomeItems(shelf).toMutableSet()
            if (if (visible) !hidden.remove(id) else !hidden.add(id)) return
            child(obj("home"), "hiddenOverview").put(shelf.key, JSONArray(hidden))
        }
        changed()
    }

    // ---- settings read in several places: each key's default and validation live here ------------------------------

    // The video player's defaults (docs/design.md → player → menu): applied when a stream opens, never sent to the
    // server's user settings. Languages are ISO 639-1 codes; "" = the file's default audio / Navi's language.
    var audioLanguage: String
        get() = obj("watch").optString("audioLanguage")
        set(v) { obj("watch").put("audioLanguage", v); changed() }
    /** `watch.subtitleMode`: "default" (the server's choice), "always", "forced" (only forced tracks) or "off". */
    var subtitleMode: String
        get() = obj("watch").optString("subtitleMode").takeIf { it in SUBTITLE_MODES } ?: "default"
        set(v) { obj("watch").put("subtitleMode", v.takeIf { it in SUBTITLE_MODES } ?: "default"); changed() }
    var subtitleLanguage: String
        get() = obj("watch").optString("subtitleLanguage")
        set(v) { obj("watch").put("subtitleLanguage", v); changed() }
    /** `watch.rememberPerSeries`: an episode's audio and subtitle choice applies to the series' other episodes. */
    var rememberPerSeries: Boolean
        get() = obj("watch").optBoolean("rememberPerSeries", true)
        set(v) { obj("watch").put("rememberPerSeries", v); changed() }
    /** `watch.subtitleSize` "small"/"medium"/"large", `…Background` "none"/"shadow"/"box", `…Position` "bottom"/"raised". */
    var subtitleSize: String
        get() = obj("watch").optString("subtitleSize").takeIf { it in SUBTITLE_SIZES } ?: "medium"
        set(v) { obj("watch").put("subtitleSize", v.takeIf { it in SUBTITLE_SIZES } ?: "medium"); changed() }
    var subtitleBackground: String
        get() = obj("watch").optString("subtitleBackground").takeIf { it in SUBTITLE_BACKGROUNDS } ?: "none"
        set(v) { obj("watch").put("subtitleBackground", v.takeIf { it in SUBTITLE_BACKGROUNDS } ?: "none"); changed() }
    var subtitlePosition: String
        get() = obj("watch").optString("subtitlePosition").takeIf { it in SUBTITLE_POSITIONS } ?: "bottom"
        set(v) { obj("watch").put("subtitlePosition", v.takeIf { it in SUBTITLE_POSITIONS } ?: "bottom"); changed() }

    /** Navi handles the Menu key (`keys.enabled`: its accessibility service; off until it is set up). */
    var menuKey: Boolean
        get() = obj("keys").optBoolean("enabled", false)
        set(v) { obj("keys").put("enabled", v); changed() }

    /** The TV plugin (`tv.plugin`): "" = the first TV plugin, [TV_NONE] = no pairing (HDMI-CEC only), else its id. */
    var tvPlugin: String
        get() = obj("tv").optString("plugin")
        set(v) { obj("tv").put("plugin", v); changed() }

    /** The control API's TV off (`POST /api/v1/tv/power`) also sends the box to standby (`tv.powerOffBox`, default off). */
    val tvPowerOffBox: Boolean get() = obj("tv").optBoolean("powerOffBox", false)

    /** The TV input the box is on (`box.source`, "<plugin>:<input>" such as "samsungtv:HDMI4"); "" = not known. */
    var boxSource: String
        get() = obj("box").optString("source")
        set(v) { obj("box").put("source", v); changed() }

    /** Opening Navi (Menu key, API) puts the TV on the box (`box.showOnOpen`, default on). */
    val showBoxOnOpen: Boolean get() = obj("box").optBoolean("showOnOpen", true)

    /**
     * The owner allowed Navi's own adb key on the box (`box.shellAuthorized`, set by system/BoxShell): only then may a
     * shell command run without asking "Debugging zulassen?" on the TV. Any thread; a change is saved, not announced.
     */
    var shellAuthorized: Boolean
        get() = obj("box").optBoolean("shellAuthorized", false)
        set(v) { if (shellAuthorized != v) { obj("box").put("shellAuthorized", v); save() } }

    /** Navi switches network debugging back on when the box turned it off (`box.keepDebugging`, default on). */
    val keepDebugging: Boolean get() = obj("box").optBoolean("keepDebugging", true)

    /** The box's adbd port for Navi's shell (`box.adbPort`, default 5555). */
    val adbPort: Int get() = obj("box").optInt("adbPort", 5555)

    /** Sound effects (`sound.effects`, default on), their volume 0..100 (`sound.volume`, default 5; owner 2026-11-27). */
    var soundEffects: Boolean
        get() = obj("sound").optBoolean("effects", true)
        set(v) { obj("sound").put("effects", v); changed() }
    var soundVolume: Int
        get() = obj("sound").optInt("volume", 5).coerceIn(0, 100)
        set(v) { obj("sound").put("volume", v.coerceIn(0, 100)); changed() }

    /** The tick on every focus move (`sound.tick`, default on since 2026-11-27) and the fairy's call (`sound.call`, default on). */
    var soundTick: Boolean
        get() = obj("sound").optBoolean("tick", true)
        set(v) { obj("sound").put("tick", v); changed() }
    var soundCall: Boolean
        get() = obj("sound").optBoolean("call", true)
        set(v) { obj("sound").put("call", v); changed() }

    /** Background music on Start (`sound.music`, default off), its volume 0..100 (`sound.musicVolume`, default 10). */
    var music: Boolean
        get() = obj("sound").optBoolean("music", false)
        set(v) { obj("sound").put("music", v); changed() }
    var musicVolume: Int
        get() = obj("sound").optInt("musicVolume", 10).coerceIn(0, 100)
        set(v) { obj("sound").put("musicVolume", v.coerceIn(0, 100)); changed() }

    /** The name of the own music file uploaded on the phone page (`sound.musicName`), null = none. */
    var musicName: String?
        get() = obj("sound").str("musicName")
        set(v) { obj("sound").let { s -> if (v.isNullOrEmpty()) s.remove("musicName") else s.put("musicName", v.take(80)) }; changed() }

    /** Settings section of a plugin (`plugins.<id>`); safe from any thread (see [lock]). */
    fun plugin(id: String): JSONObject = child(obj("plugins"), id)

    fun pluginEnabled(id: String): Boolean = plugin(id).optBoolean("enabled", true)

    /** The API's port (`api.port`, adb only): a user port, else 8765 (the Tizen app's rule, whose 8765 is its own). */
    val apiPort: Int get() = obj("api").optInt("port", 8765).takeIf { it in 1025..65535 } ?: 8765
    /** The API's server (`api.enabled`, adb only, read when the service starts): off, not even the phone page answers. */
    val apiEnabled: Boolean get() = obj("api").optBoolean("enabled", true)

    /**
     * The REST API and the MCP server (`api.rest`, `api.mcp`, default on; Einstellungen → Dienste & Zugänge; docs/api.md
     * → Switching the API off): off, their routes answer "disabled" from the next request on. Changed on the TV or over
     * adb, never through the API itself (`api.*` is a protected key).
     */
    var apiRest: Boolean
        get() = obj("api").optBoolean("rest", true)
        set(v) { obj("api").put("rest", v); changed() }
    var apiMcp: Boolean
        get() = obj("api").optBoolean("mcp", true)
        set(v) { obj("api").put("mcp", v); changed() }

    /** Navi comes to the front after the box booted or woke up (config `power.showNavi`, default on). */
    val showOnPower: Boolean get() = obj("power").optBoolean("showNavi", true)
    /** HTTPS with the box's own key (see api/ServerTls); false = plain HTTP (only for debugging). */
    val apiTls: Boolean get() = obj("api").optBoolean("tls", true)
    /** Optional public base URL in front of Navi (e.g. a reverse proxy with a valid certificate). */
    val apiUrl: String get() = obj("api").optString("url").trimEnd('/')
    /** Client IPs that may call the API without a token (e.g. Home Assistant). */
    val apiAllow: List<String> get() = strings(obj("api").optJSONArray("allow"))

    /** Navi's performance overlay (`debug.perfOverlay`, Einstellungen → System → Entwicklung, debug/PerfOverlay). */
    var debugPerfOverlay: Boolean
        get() = obj("debug").optBoolean("perfOverlay", false)
        set(v) { obj("debug").put("perfOverlay", v); changed() }
    /** Navi flashes what each frame redraws (`debug.dirtyRegions`, debug/DirtyRegions). */
    var debugDirtyRegions: Boolean
        get() = obj("debug").optBoolean("dirtyRegions", false)
        set(v) { obj("debug").put("dirtyRegions", v); changed() }
    /** HWUI tints overdrawn pixels in every app (`debug.overdraw`, through the box shell: debug/HwuiDebug). */
    var debugOverdraw: Boolean
        get() = obj("debug").optBoolean("overdraw", false)
        set(v) { obj("debug").put("overdraw", v); changed() }
    /**
     * StrictMode on the main thread (`debug.strictMode`, adb/API only, read once at process start, debug/StrictChecks):
     * every disk access, network call and slow call there is logged with its stack.
     */
    val debugStrictMode: Boolean get() = obj("debug").optBoolean("strictMode", false)

    fun obj(key: String): JSONObject = child(json, key)

    /** The object at [key] of [parent], created when missing; one put there by hand becomes a guarded one. */
    private fun child(parent: JSONObject, key: String): JSONObject = synchronized(lock) {
        when (val cur = parent.opt(key)) {
            is Locked -> cur
            is JSONObject -> locked(cur).also { parent.put(key, it) }
            else -> Locked(lock).also { parent.put(key, it) }
        }
    }

    /**
     * Deep-merges [patch] into the config (objects merge, everything else replaces, null removes). Throws
     * [IllegalArgumentException] for a patch [ConfigPatch.problem] refuses; nothing is changed then.
     */
    fun patch(patch: JSONObject) {
        ConfigPatch.problem(patch)?.let { throw IllegalArgumentException(it) }
        synchronized(lock) { ConfigPatch.merge(json, patch) { locked(it) } }
        changed()
    }

    /**
     * Asks for the config file to be written (any thread, never waits for the disk): on the writer thread
     * [SAVE_DELAY_MS] after the last request, at most [SAVE_MAX_DELAY_MS] after the first one of a burst.
     */
    fun save() {
        changes.incrementAndGet()
        synchronized(pendingLock) {
            val now = SystemClock.uptimeMillis()
            val p = pending
            if (p == null) burstStart = now else p.cancel(false)
            val delay = minOf(SAVE_DELAY_MS, maxOf(0L, burstStart + SAVE_MAX_DELAY_MS - now))
            // Assigned before the task can take the lock, so it knows whether it is still the pending one.
            lateinit var task: ScheduledFuture<*>
            task = WRITER.schedule({
                synchronized(pendingLock) { if (pending === task) pending = null }
                write()
            }, delay, TimeUnit.MILLISECONDS)
            pending = task
        }
    }

    /** Writes a pending change now and waits for it (before the process is killed: a restart, adb provisioning). */
    fun flush() {
        synchronized(pendingLock) { pending?.cancel(false); pending = null }
        write()
    }

    /**
     * The document is serialised under [lock], so no writer is halfway through a change; the file is written outside
     * it (readers never wait for the disk). A state that is on disk already, or older than it, is not written again.
     */
    private fun write() {
        val text: String
        val gen: Long
        synchronized(lock) {
            gen = changes.get()
            text = json.toString(2)
        }
        synchronized(fileLock) {
            if (gen <= written) return
            try {
                JsonFiles.write(file, text)
                written = gen
            } catch (e: Exception) {
                Log.w(TAG, "config save failed", e)
            }
        }
    }

    /** A guarded copy of [src] and of every object in it (sharing [lock]). */
    private fun locked(src: JSONObject): Locked {
        val out = Locked(lock)
        val keys = src.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = src.opt(k)
            out.put(k, if (v is JSONObject) locked(v) else v)
        }
        return out
    }

    /**
     * A config object whose every access holds [lock] (reentrant: nested objects share it, so serialising the root
     * holds it for all of them). Iterating [keys] walks a copy.
     */
    private class Locked(private val lock: Any) : JSONObject() {
        override fun accumulate(name: String?, value: Any?): JSONObject = synchronized(lock) { super.accumulate(name, value) }
        override fun append(name: String?, value: Any?): JSONObject = synchronized(lock) { super.append(name, value) }
        override fun get(name: String?): Any = synchronized(lock) { super.get(name) }
        override fun getBoolean(name: String?): Boolean = synchronized(lock) { super.getBoolean(name) }
        override fun getDouble(name: String?): Double = synchronized(lock) { super.getDouble(name) }
        override fun getInt(name: String?): Int = synchronized(lock) { super.getInt(name) }
        override fun getJSONArray(name: String?): JSONArray = synchronized(lock) { super.getJSONArray(name) }
        override fun getJSONObject(name: String?): JSONObject = synchronized(lock) { super.getJSONObject(name) }
        override fun getLong(name: String?): Long = synchronized(lock) { super.getLong(name) }
        override fun getString(name: String?): String = synchronized(lock) { super.getString(name) }
        override fun has(name: String?): Boolean = synchronized(lock) { super.has(name) }
        override fun isNull(name: String?): Boolean = synchronized(lock) { super.isNull(name) }
        override fun length(): Int = synchronized(lock) { super.length() }
        override fun names(): JSONArray? = synchronized(lock) { super.names() }
        override fun opt(name: String?): Any? = synchronized(lock) { super.opt(name) }
        override fun optBoolean(name: String?): Boolean = synchronized(lock) { super.optBoolean(name) }
        override fun optBoolean(name: String?, fallback: Boolean): Boolean = synchronized(lock) { super.optBoolean(name, fallback) }
        override fun optDouble(name: String?): Double = synchronized(lock) { super.optDouble(name) }
        override fun optDouble(name: String?, fallback: Double): Double = synchronized(lock) { super.optDouble(name, fallback) }
        override fun optInt(name: String?): Int = synchronized(lock) { super.optInt(name) }
        override fun optInt(name: String?, fallback: Int): Int = synchronized(lock) { super.optInt(name, fallback) }
        override fun optJSONArray(name: String?): JSONArray? = synchronized(lock) { super.optJSONArray(name) }
        override fun optJSONObject(name: String?): JSONObject? = synchronized(lock) { super.optJSONObject(name) }
        override fun optLong(name: String?): Long = synchronized(lock) { super.optLong(name) }
        override fun optLong(name: String?, fallback: Long): Long = synchronized(lock) { super.optLong(name, fallback) }
        override fun optString(name: String?): String = synchronized(lock) { super.optString(name) }
        override fun optString(name: String?, fallback: String?): String = synchronized(lock) { super.optString(name, fallback) }
        override fun put(name: String?, value: Boolean): JSONObject = synchronized(lock) { super.put(name, value) }
        override fun put(name: String?, value: Double): JSONObject = synchronized(lock) { super.put(name, value) }
        override fun put(name: String?, value: Int): JSONObject = synchronized(lock) { super.put(name, value) }
        override fun put(name: String?, value: Long): JSONObject = synchronized(lock) { super.put(name, value) }
        override fun put(name: String?, value: Any?): JSONObject = synchronized(lock) { super.put(name, value) }
        override fun putOpt(name: String?, value: Any?): JSONObject = synchronized(lock) { super.putOpt(name, value) }
        override fun remove(name: String?): Any? = synchronized(lock) { super.remove(name) }
        override fun toJSONArray(names: JSONArray?): JSONArray? = synchronized(lock) { super.toJSONArray(names) }
        override fun toString(): String = synchronized(lock) { super.toString() }
        override fun toString(indentSpaces: Int): String = synchronized(lock) { super.toString(indentSpaces) }

        override fun keys(): MutableIterator<String> {
            val copy = synchronized(lock) { ArrayList<String>(super.length()).also { l -> super.keys().forEach { l += it } } }
            return object : MutableIterator<String> {
                private val it = copy.iterator()
                private var last: String? = null
                override fun hasNext() = it.hasNext()
                override fun next(): String = it.next().also { last = it }
                override fun remove() { this@Locked.remove(last ?: throw IllegalStateException()); last = null }
            }
        }
    }

    companion object {
        /** Für dich's rows (A7): the one to continue, „Neu hinzugefügt“, „Weil du … geschaut hast“, „Nochmals ansehen“. */
        val FOR_YOU_ROWS = listOf("continue", "new", "because", "again")
        /** The parts the player can skip (G1) and what it does there. */
        val SKIP_TYPES = listOf("intro", "recap", "outro", "preview")
        val SKIP_MODES = listOf("ask", "auto", "never")
        const val TAG = "NaviConfig"
        @Volatile private var instance: Config? = null

        const val START_CARDS = "cards"
        const val START_DESIGN = "design"
        const val START_FULLSCREEN = "fullscreen"

        private fun startStyleValue(v: String): String = when (v) {
            "", START_CARDS -> START_CARDS
            START_FULLSCREEN -> START_FULLSCREEN
            else -> START_DESIGN
        }

        /** The player's subtitle defaults ([subtitleMode] … [subtitlePosition]), in the order the settings list them. */
        val SUBTITLE_MODES = listOf("default", "always", "forced", "off")
        val SUBTITLE_SIZES = listOf("small", "medium", "large")
        val SUBTITLE_BACKGROUNDS = listOf("none", "shadow", "box")
        val SUBTITLE_POSITIONS = listOf("bottom", "raised")

        /** [tvPlugin]: no TV pairing, HDMI-CEC only. */
        const val TV_NONE = "none"

        fun get(ctx: Context): Config = instance ?: synchronized(this) {
            instance ?: load(ctx.applicationContext).also { instance = it }
        }

        private fun load(ctx: Context): Config {
            val f = File(ctx.filesDir, "config.json")
            var read = JsonFiles.read(f)
            // Texts first: the defaults below carry localized labels and hints.
            I18n.init(ctx, read?.optJSONObject("ui")?.optString("language").orEmpty())
            // Every install is at the current version since 2026-11-21 (the steps from v1..v5 are gone): an older file
            // is kept aside, not guessed at.
            if (read != null && read.optInt("version", 1) < VERSION) {
                JsonFiles.keepAside(f, "version ${read.optInt("version", 1)}")
                read = null
            }
            var dirty = read == null
            val json = read ?: defaults()
            if (seedFromTiles(json)) dirty = true
            // Fill keys added in later versions; the defaults are built only when one is missing.
            if (DEFAULT_KEYS.any { !json.has(it) }) {
                val d = defaults()
                for (k in d.keys()) if (!json.has(k)) { json.put(k, d.get(k)); dirty = true }
            }
            return Config(f, json).also { if (dirty) it.save() }
        }

        /** A config of [json] that is never loaded or written (a test seam: the accessors' defaults and checks). */
        internal fun of(json: JSONObject): Config = Config(File("config-of-test.json"), json)

        /**
         * `home.tiles` (until 2026-11-28, owner: „Kacheln“ go): read once, its first weather tile becomes Start's weather
         * ([homeWeather]) unless one is chosen, its other tiles in their order the favourites ([homeFavorites], at most
         * [HomeFavorites.MAX]) unless there are some (Start's mini tiles stay), and the tiles go. True when [json] changed.
         */
        internal fun seedFromTiles(json: JSONObject): Boolean {
            val home = json.optJSONObject("home") ?: return false
            val tiles = home.optJSONArray("tiles") ?: return false
            val list = (0 until tiles.length()).mapNotNull { tiles.optJSONObject(it) }.filter { it.optString("entity").isNotEmpty() }
            val (weathers, others) = list.partition { it.optString("entity").startsWith("weather.") || it.optString("icon") == "partly_cloudy_day" }
            if (home.optString("weather").isEmpty()) weathers.firstOrNull()?.let { home.put("weather", it.optString("entity")) }
            if (strings(home.optJSONArray("favorites")).isEmpty() && others.isNotEmpty()) {
                home.put("favorites", JSONArray(HomeFavorites.normalize(others.map { it.optString("entity") })))
            }
            home.remove("tiles")
            return true
        }

        /** The config format; [ConfigPatch] keeps API clients from changing it. */
        const val VERSION = 6
        const val SAVE_DELAY_MS = 350L
        const val SAVE_MAX_DELAY_MS = 2000L

        /** The top-level keys of [defaults] (a test keeps them equal), so a complete file needs no defaults built. */
        internal val DEFAULT_KEYS = listOf("version", "fairy", "sound", "ui", "start", "watch", "music",
            "sources", "box", "tv", "home", "plugins", "api")

        /** One thread writes every config change, in order and off the main thread. */
        private val WRITER: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "navi-config").apply { isDaemon = true }
        }

        /**
         * Defaults of a fresh install; labels and hints in the current language ([I18n] is loaded before). Nothing of one
         * household (2026-11-27): no inputs, no box input (the wizard detects it), no Zuhause tiles or scenes, no service
         * address; an existing config keeps its own (only missing top-level sections are filled).
         */
        fun defaults(): JSONObject {
            fun q(key: String, vararg args: Any?) = JSONObject.quote(t(key, *args))
            return JSONObject(
            """
            {
              "version": $VERSION,
              "fairy": {"lively": true},
              "sound": {"effects": true, "volume": 5, "call": true, "tick": true, "music": false, "musicVolume": 10},
              "ui": {"language": ""},
              "start": ["watch", "music", "play", "home"],
              "watch": {"apps": [
                {"pkg": "com.swisscom.aot.ui", "activity": "com.swisscom.aot.ui.app.activities.MainActivity", "label": ${q("watch.live_tv")}},
                {"pkg": "com.netflix.ninja"},
                {"pkg": "org.moonfin.androidtv"},
                {"pkg": "com.google.android.youtube.tv"}
              ]},
              "music": {"apps": [
                {"pkg": "com.spotify.tv.android"},
                {"pkg": "com.google.android.youtube.tvmusic"}
              ]},
              "sources": [],
              "box": {"source": "", "showOnOpen": true},
              "tv": {"plugin": ""},
              "home": {"scenes": []},
              "plugins": {},
              "api": {"enabled": true, "rest": true, "mcp": true, "port": 8765, "allow": []}
            }
            """
            )
        }

        /** Start's entries when config `start` names none. */
        val START_DEFAULT = listOf("watch", "music", "play", "home")

        fun strings(a: JSONArray?): List<String> =
            if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optString(it).takeIf { s -> s.isNotEmpty() } }
    }
}

/** An app shortcut: package, optional explicit activity and label override. */
data class AppRef(val pkg: String, val activity: String? = null, val label: String? = null) {
    fun toJson(): JSONObject = JSONObject().put("pkg", pkg).apply {
        if (activity != null) put("activity", activity)
        if (label != null) put("label", label)
    }

    companion object {
        fun from(o: JSONObject?): AppRef? {
            val pkg = o?.optString("pkg").orEmpty()
            if (pkg.isEmpty()) return null
            return AppRef(pkg, o!!.optString("activity").ifEmpty { null }, o.optString("label").ifEmpty { null })
        }
    }
}

/**
 * An external source on a TV input (console, player, …). [category] decides where the UI shows it ("console" →
 * Play; "live": a live TV receiver, owner 2026-11-27, switched to like a player). [source] = "<plugin>:<sourceId>" of a SourceControl that brings it onto the screen locally; empty = not
 * detected yet, the card shows [hint] instead. hdmi 0 = unknown.
 */
data class ExternalSource(
    val id: String, val name: String, val short: String, val hdmi: Int, val color: Int, val enabled: Boolean,
    val source: String = "", val hint: String = "",
    /** Text under the logo on the card ("" when the logo already carries the name). */
    val caption: String = short,
    val category: String = CONSOLE,
    /**
     * A Home device whose natural action wakes this source before Navi puts it on the TV (the Switch 2's ESP32 waker:
     * `button.switch_2_wake`; chosen on the phone page), "" = none.
     */
    val wake: String = "",
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("category", category).put("name", name).put("short", short).put("hdmi", hdmi)
        .put("color", String.format("#%06X", color and 0xFFFFFF)).put("enabled", enabled).put("source", source).put("hint", hint)
        .put("caption", caption).put("wake", wake)

    companion object {
        fun from(o: JSONObject?): ExternalSource? {
            o ?: return null
            val id = o.optString("id").ifEmpty { return null }
            val color = try { android.graphics.Color.parseColor(o.optString("color", "#333A55")) } catch (e: Exception) { 0xFF333A55.toInt() }
            val short = o.optString("short", o.optString("name", id))
            return ExternalSource(id, o.optString("name", id), short, o.optInt("hdmi", 0), color,
                o.optBoolean("enabled", true), o.optString("source"), o.optString("hint"), o.optString("caption", short),
                o.optString("category", CONSOLE).ifEmpty { CONSOLE }, o.optString("wake"))
        }

        const val CONSOLE = "console"
        const val PLAYER = "player"
        const val OTHER = "other"
        const val LIVE = "live"
        val CATEGORIES = listOf(CONSOLE, PLAYER, OTHER, LIVE)

        /** The category's name in the UI language. */
        fun categoryName(category: String): String = when (category) {
            CONSOLE -> t("source.category.console")
            PLAYER -> t("source.category.player")
            OTHER -> t("source.category.other")
            LIVE -> t("source.category.live")
            else -> category
        }
    }
}

/**
 * A scene the owner chose (config `home.scenes[]`, Zuhause's scenes): runs [entity] through
 * [ch.pburkhalter.navitv.core.HomeControl.runScene]. [action] is the home plugin's own word for how (JSON `service`,
 * opaque here; Home Assistant: "script.turn_on"), "" = the entity's natural action. Needs an entity or an action.
 */
data class HomeScene(val label: String, val icon: String, val action: String, val entity: String, val confirm: Boolean) {
    /** What names it as a favourite (`home.favorites`): its entity, else its action. */
    val id: String get() = entity.ifEmpty { action }

    fun toJson(): JSONObject = JSONObject().put("label", label).put("icon", icon).put("service", action).put("entity", entity).put("confirm", confirm)

    companion object {
        fun from(o: JSONObject?): HomeScene? {
            o ?: return null
            val action = o.optString("service")
            val entity = o.optString("entity")
            if (action.isEmpty() && entity.isEmpty()) return null
            return HomeScene(o.optString("label", entity.ifEmpty { action }), o.optString("icon", "auto_awesome"), action, entity, o.optBoolean("confirm", false))
        }
    }
}

/**
 * Tokens, kept apart from the config and never exposed by the API (write-only). Names: "api" and
 * "<plugin>.<name>" for names a plugin declares (e.g. "jellyfin.token").
 *
 * Copy-on-write: [set] writes a changed copy and publishes it only once it is on disk, so readers ([get], any thread,
 * no lock) always see one complete state, and memory never claims a token the file does not hold.
 */
object Secrets {
    private const val FILE = "secrets.json"
    @Volatile private var cache: JSONObject? = null

    @Synchronized
    private fun load(ctx: Context): JSONObject {
        cache?.let { return it }
        val o = JsonFiles.read(File(ctx.filesDir, FILE)) ?: JSONObject()
        cache = o
        return o
    }

    fun get(ctx: Context, name: String): String = (cache ?: load(ctx)).optString(name, "")

    /** Reads the file on a worker at process start, so the first [get] on the main thread (a plugin's status) finds it read. */
    fun warm(ctx: Context) {
        if (cache != null) return
        val app = ctx.applicationContext
        Bg.cpu.execute { load(app) }
    }

    fun has(ctx: Context, name: String): Boolean = get(ctx, name).isNotEmpty()

    /**
     * [text] without any stored secret's value (each becomes "…"), for answers and logs that carry a service's own
     * error text: a server may echo the token it was sent. Values shorter than 6 characters are left (no secret is).
     */
    fun scrub(ctx: Context, text: String): String {
        val o = cache ?: load(ctx)
        var out = text
        for (k in o.keys()) {
            val v = o.optString(k)
            if (v.length >= 6 && out.contains(v)) out = out.replace(v, "…")
        }
        return out
    }

    /** Stores [value] (null or empty removes it). Throws [java.io.IOException] when it cannot be written; nothing changes then. */
    @Synchronized
    fun set(ctx: Context, name: String, value: String?) {
        val next = JSONObject(load(ctx).toString())
        if (value.isNullOrEmpty()) next.remove(name) else next.put(name, value)
        JsonFiles.write(File(ctx.filesDir, FILE), next.toString())
        cache = next
    }
}
