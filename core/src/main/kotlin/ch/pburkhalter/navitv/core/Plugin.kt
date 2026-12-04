package ch.pburkhalter.navitv.core

import android.content.Context
import android.content.Intent
import org.json.JSONObject

/**
 * Plugin API of Navi. The launcher UI and the control API only know these interfaces; every external service
 * (media server, smart home, TV, consoles) lives in its own Gradle module under `plugins/` and implements one or
 * more capabilities. A new client (e.g. Plex instead of Jellyfin) is a new module plus one line in the registry.
 *
 * Threading: methods marked "blocking" do network I/O and are only called from worker threads.
 *
 * "None" in the models: an optional text or URL is null when there is none (never ""); texts a page always shows (a
 * title, a subtitle, a label, a setup hint) are non-null and "" when empty. Counts, sizes and times are 0 when unknown
 * unless the field says otherwise (-1 where 0 is a real value, e.g. [MusicService.count]; null in [PlayedTitle]).
 */
interface Plugin {
    /** Stable id, also the config section `plugins.<id>` and the secret prefix `<id>.`. */
    val id: String
    val name: String
    val description: String

    /** Secret names this plugin reads (written via API/adb, never readable). Full name: "<id>.<name>". */
    val secretNames: List<String> get() = emptyList()

    /**
     * Text settings a person fills in once (server address, token). The launcher renders them on its phone setup
     * page; plain values go to `plugins.<id>.<key>`, secret ones to the secret "<id>.<key>" (list it in [secretNames]).
     */
    val fields: List<Field> get() = emptyList()

    /**
     * Keys of `plugins.<id>` an API client may not change (`PATCH /api/v1/config`): where the plugin sends its tokens
     * and which certificates it trusts. They change only on the TV, on the phone setup page or over adb. Default: the
     * [Field.address] fields; add certificate pins and ports.
     */
    val protectedKeys: Set<String> get() = fields.filter { it.address }.mapTo(HashSet()) { it.key }

    /**
     * Open-source code the plugin ships besides Navi's own: one line each (what, under which licences, where the full
     * texts are: the plugin's assets). Einstellungen → System lists them. Cheap.
     */
    val licenses: List<String> get() = emptyList()

    /** Called once at start. Keep it cheap: no network. */
    fun init(host: PluginHost) {}

    /** Configured/paired and ready to use. Cheap, no network. */
    fun status(): PluginStatus

    /** Guided setup (login, pairing). Null if the plugin needs none. */
    fun setup(): SetupFlow? = null

    /**
     * Whether [setup] offers a guided setup; the launcher asks this to choose a page (the flow is built only when it
     * opens). Cheap. The default asks [setup]; a plugin may answer directly.
     */
    val hasSetup: Boolean get() = setup() != null

    /** Extra tools for the control API / MCP. */
    fun tools(): List<Tool> = emptyList()

    /**
     * The plugin's section on the phone setup page (and for agents via MCP `navi_setup_*`): explanations, buttons
     * that open pages, values to copy, fields. Default: one field per entry of [fields]. May depend on the state
     * (e.g. a login button once a client id is set). Cheap, no network.
     */
    fun phoneSteps(): List<PhoneStep> = fields.map { PhoneStep.Input(it.key, it.label, it.secret, it.hint) }

    /**
     * A value from the phone page or an agent. Values of [fields] are stored by the launcher before this is called
     * ([Field.address] values only when they are an address; a new address removes the plugin's secrets).
     * Returns null when fine, else a message for the person. Blocking (may log in).
     */
    fun phoneInput(key: String, value: String): String? = null
}

/** One element of a plugin's phone setup section (rendered by the launcher; no HTML in plugins). */
sealed class PhoneStep {
    class Text(val text: String) : PhoneStep()
    /** A button that opens [url] (in a new tab). */
    class Link(val label: String, val url: String) : PhoneStep()
    /** A value with a copy button (e.g. a redirect URI). */
    class Copy(val label: String, val value: String) : PhoneStep()
    /** A field; saved through [Plugin.phoneInput]. [button]: its button's label ("" = „Speichern“). */
    class Input(val key: String, val label: String, val secret: Boolean = false, val hint: String = "", val button: String = "") : PhoneStep()
    /** Set up (shown in green). */
    class Done(val text: String) : PhoneStep()
    /** A button that runs something on the box (sent to [Plugin.phoneInput] with [key]). */
    class Action(val key: String, val label: String) : PhoneStep()
}

/**
 * [text] the whole status for Einstellungen → Dienste („Nicht eingerichtet · am Handy einrichten“); [short] the state
 * alone for a list row such as Profil's („Nicht eingerichtet“, at most ≈ 24 characters; core's `plugin.short.*` words
 * where they fit), null = none (a ready plugin, or [text] is short already).
 */
class PluginStatus(val ready: Boolean, val text: String, val short: String? = null)

/**
 * [address]: where the plugin sends its tokens (a server URL, the TV's host). The launcher stores only a valid address
 * (normalized: no trailing slash), removes the plugin's secrets when it changes (log in again), and keeps API clients
 * from changing it ([Plugin.protectedKeys]).
 */
class Field(val key: String, val label: String, val secret: Boolean = false, val hint: String = "", val address: Boolean = false)

/** What a plugin gets from the launcher. */
interface PluginHost {
    val context: Context

    /**
     * The plugin's own config section (`plugins.<id>`), mutable from any thread (each single read or write is safe:
     * the launcher guards the whole config with one lock); call [save] after changes. Several changes that belong
     * together, or a check followed by a write, go through [editSettings].
     */
    fun settings(pluginId: String): JSONObject

    /** Saves the config (any thread, returns at once: the launcher writes it shortly after, changes coalesced). */
    fun save()

    /**
     * Changes the plugin's settings in one step, then saves: no other access to the config (the main thread's reads,
     * a save) runs in between. [block] must be quick (no I/O, no waiting).
     */
    fun editSettings(pluginId: String, block: (JSONObject) -> Unit) { block(settings(pluginId)); save() }

    fun secret(name: String): String

    fun setSecret(name: String, value: String?)

    /** The box's own shell (via local adb) has been allowed once by the user. */
    val shellReady: Boolean

    /**
     * Blocking. Runs a shell command on the box with shell rights (e.g. `cmd hdmi_control onetouchplay`).
     * The first call asks the user on the TV ("Allow debugging?"), waiting up to [authWaitMs].
     */
    fun shell(command: String, authWaitMs: Int = 4000): String

    /** Public base URL of Navi's server (e.g. https://navi.example.com), for OAuth redirects. */
    val baseUrl: String

    /** Opens the phone setup page (fresh PIN if needed) and returns its URL with the PIN, scrolled to [pluginId]. */
    fun phoneSetupUrl(pluginId: String): String

    /**
     * Starts the app [pkg] (e.g. a music player that must run to be reachable) and brings Navi back to the front
     * after [returnAfterMs] (0: stay in the app); the app keeps running in the background.
     */
    fun launchInBackground(pkg: String, returnAfterMs: Long)

    /** Brings Navi back to the front now (and cancels the pending return of [launchInBackground]). */
    fun returnToNavi()

    /**
     * Blocking. Makes the TV show the box (TV input API, else HDMI-CEC; nothing is sent when it already does).
     * False when no plugin could do it.
     */
    fun showBox(): Boolean = false

    /** The media library's active account (profiles, I1), "" when none: a plugin keeps a login per account (H2). */
    val libraryAccount: String get() = ""

    /** Blocking. Approves another app's login [code] with the media library's active account ([MediaLibrary.approveLogin]). */
    fun approveLibraryLogin(code: String): Boolean = false
}

/** A plugin that receives a browser redirect (OAuth) at `<baseUrl>/callback/<id>`; returns a short message. */
interface HttpCallback : Plugin {
    fun onCallback(query: Map<String, String>): String
}

// ---- capabilities ---------------------------------------------------------------------------------------------

/** Optional server storage for the current Navi profile and media display preferences. All sync calls are blocking. */
interface LibraryProfilePreferences {
    /** Identifies the configured server. The caller keeps a separate cache for each server and account. */
    val preferencesServer: String?

    /** Reads the account's values, fills missing defaults and applies explicit changes. */
    fun syncPreferences(server: String, account: String, defaults: Map<String, String>, changes: Map<String, String>): Map<String, String>

    companion object {
        const val NAME = "displayName"
        val KEYS = setOf(NAME, "movies.view", "movies.size", "series.view", "series.size")
    }
}

/**
 * A media library (Jellyfin, Plex, …): what to show on "Watch" and how to play it. A new library implements one model,
 * the full library ([items] … [nextUp], [continueWatching]).
 */
interface MediaLibrary : Plugin {
    /** Blocking. */
    fun search(query: String, limit: Int = 5): List<MediaItem>

    /** Intent that starts playback (or the details page) of [itemId] in the player app. */
    fun playIntent(itemId: String, autoPlay: Boolean = true): Intent

    /** Blocking. What to continue watching, most recent first ("Für dich", Start's live card); none by default. */
    fun continueWatching(limit: Int = 1): List<MediaItem> = emptyList()

    // ---- full library (docs/design.md → Layers; every method blocking, defaults = "not offered") ----

    /** One page of the library: all movies or series, a genre, the favourites ("Liste"); sorted by [MediaQuery.sort]. */
    fun items(query: MediaQuery): MediaPage = MediaPage(emptyList(), 0)

    /** The genres of [kind] (MOVIE or SERIES), each with a representative image when the server has one. */
    fun genres(kind: MediaKind): List<Genre> = emptyList()

    /** The years of release of [kind]'s titles, the newest first (a filter's choices; empty = not offered). */
    fun years(kind: MediaKind): List<Int> = emptyList()

    /** Everything a details page shows about [id] (movie, series or episode); null when unknown. */
    fun details(id: String): MediaDetails? = null

    fun seasons(seriesId: String): List<Season> = emptyList()

    /** The episodes of a season (all of the series when [seasonId] is null), in order; [MediaItem.kind] EPISODE. */
    fun episodes(seriesId: String, seasonId: String?): List<MediaItem> = emptyList()

    /** The episode to continue [seriesId] with (resume or next unwatched), or null. */
    fun nextUp(seriesId: String): MediaItem? = null

    /** The person's list ("Merken"): favourites on Jellyfin. */
    fun setFavorite(id: String, favorite: Boolean) {}

    /** Marks [id] watched or not: a movie or an episode, a season or a whole series (all its episodes, one call). */
    fun setPlayed(id: String, played: Boolean) {}

    /** Forgets [id]'s resume position, so it leaves "Weiterschauen" ("Aus Weiterschauen entfernen"); played stays. */
    fun resetProgress(id: String) {}

    /**
     * The next episode of every series being watched ("Als Nächstes", Jellyfin's Next Up), the series watched last
     * first, without those [hideNextUp] hid.
     */
    fun nextUpList(limit: Int = 100): List<MediaItem> = emptyList()

    /**
     * Hides [seriesId] from [nextUpList] while [episodeId] is its next episode ("Aus „Als Nächstes“ entfernen"); once
     * another episode is next, the series comes back. [nextUp] of the series is not affected.
     */
    fun hideNextUp(seriesId: String, episodeId: String) {}

    // ---- Ansehen phase 2 (owner 2026-11-29) ----

    /** Whose library this is (Jellyfin: the user's id), for settings kept per account (Für dich's rows); null = none. */
    val account: String? get() = null

    // ---- Profiles (owner 2026-11-29, I1): each person their own account and login on this box ----

    /** The accounts signed in on this box, in the order they were added; [account] is the active one. */
    fun accounts(): List<LibraryAccount> = emptyList()

    /** The server's accounts a profile can be added for (its login page's list: names and pictures). */
    fun publicAccounts(): List<LibraryAccount> = emptyList()

    /** Signs [name] in with [password] (the phone page); kept beside the others. Null when done, else why not. */
    fun signIn(name: String, password: String): String? = t("core.profiles.unsupported")

    /** Makes [id] (one of [accounts]) the active account; false when the box has no login for it. */
    fun switchAccount(id: String): Boolean = false

    /** Forgets [id]'s login on this box (the active one: another becomes active, else none). */
    fun signOutAccount(id: String) {}

    /**
     * Approves another app's login code with the active account (H2: Seerr's Jellyfin Quick Connect, so the request
     * service signs the profile in without a click). Blocking; false when the library cannot or refused.
     */
    fun approveLogin(code: String): Boolean = false

    /**
     * The title of [kind] finished last („Weil du … geschaut hast“): a movie watched to its end; for series the series
     * of the episode finished last. Null when none.
     */
    fun lastFinished(kind: MediaKind): MediaItem? = null

    /** Titles like [id] with their genres and seasons (a row's cards). */
    fun similar(id: String, limit: Int = 20): List<MediaItem> = emptyList()

    /** A person's page (E2): biography, birth, the library's titles with them. Null when unknown. */
    fun person(id: String): PersonDetails? = null

    /** The movies of the collection [id] (E5), in their order (release). */
    fun collection(id: String): List<MediaItem> = emptyList()

    /** The studios (movies) or networks (series) of [kind] with their counts and a few stills (F5); empty = not offered. */
    fun studios(kind: MediaKind): List<Studio> = emptyList()

    /** The age ratings [kind]'s titles have, as the library writes them (the overview's „Altersfreigabe“). */
    fun ageRatings(kind: MediaKind): List<String> = emptyList()

    /** Whether [playback] can stream to Navi's player at all (cheap; decides whether the player opens). */
    val canStream: Boolean get() = false

    /**
     * Native playback in Navi's own player (docs/design.md → player). Resolves [itemId] for this [device]: direct play
     * when it can decode the file, else a stream the server remuxes or transcodes. [startMs] < 0 resumes at the saved
     * position. [fallback]: a stream of this item did not play, ask for one that keeps less of the file (a library
     * without server streams may ignore it). Null = this library cannot stream to Navi; the launcher falls back to
     * [playIntent].
     */
    fun playback(
        itemId: String, device: PlaybackDevice, startMs: Long = -1, audioIndex: Int? = null, subtitleIndex: Int? = null,
        fallback: PlaybackFallback = PlaybackFallback.NONE,
    ): PlaybackSource? = null

    /** Playback state for the server (resume position, "played", the server's session list). Cheap to call often. */
    fun report(report: PlaybackReport) {}
}


/** BACKDROP 16:9 scene, CARD the landscape card image (thumb, else backdrop), LOGO transparent title logo, POSTER 2:3. */
enum class ImageKind { BACKDROP, CARD, LOGO, POSTER }

interface MediaItem {
    val id: String
    val title: String
    /** Second line, e.g. "S2 · E3 · Name" or the year. */
    val subtitle: String
    val overview: String?
    /** 0..1 watched. */
    val progress: Float
    val remainingMinutes: Int
    /** URL of an image at roughly [maxWidth] px, or null. */
    fun image(kind: ImageKind, maxWidth: Int): String?

    // Optional facts (defaults = unknown); a details page asks [MediaLibrary.details] for the rest.
    /** The item's own name: an episode's title where [title] is its series. */
    val name: String get() = title
    val kind: MediaKind get() = MediaKind.OTHER
    /** Year of release, 0 = unknown. */
    val year: Int get() = 0
    /** Running time, 0 = unknown. */
    val runtimeMinutes: Int get() = 0
    /** The series of an episode or season. */
    val seriesId: String? get() = null
    val seriesName: String? get() = null
    /** Season and episode number of an episode, 0 = unknown. */
    val seasonNumber: Int get() = 0
    val episodeNumber: Int get() = 0
    val favorite: Boolean get() = false
    val played: Boolean get() = false
    /** The community rating, 0..10; 0 = unknown. */
    val rating: Float get() = 0f
    /** A series' episodes not watched yet; 0 = none or unknown. */
    val unplayedCount: Int get() = 0
    /** A series' seasons ([MediaFact.SEASONS]); 0 = unknown. */
    val seasonCount: Int get() = 0
    /** When it came into the library, ms since 1970 ([MediaFact.ADDED]); 0 = unknown. */
    val addedAt: Long get() = 0L
    /** Its genres' names ([MediaFact.GENRES]). */
    val genres: List<String> get() = emptyList()
    /** When the person last played it, ms since 1970; 0 = never or unknown. */
    val lastPlayedAt: Long get() = 0L
    /** The age rating as the library has it ("CH-12", "FSK-16", "TV-MA", "PG-13"); null = unknown. */
    val ageRating: String? get() = null
    /** The saved resume position, ms; 0 = from the start. */
    val positionMs: Long get() = 0L
    /** A series: whether new episodes still come ([SeriesStatus.UNKNOWN] for the other kinds). */
    val status: SeriesStatus get() = SeriesStatus.UNKNOWN
    /** A series that ended: the year of its last episode; 0 = unknown or still running. */
    val endYear: Int get() = 0
    /** When it was (or will be) first aired or released, ms since 1970; 0 = unknown. */
    val premiereAt: Long get() = 0L
    /** Its own trailers in the library ([MediaDetails.trailers]); 0 = none or unknown. */
    val trailerCount: Int get() = 0
    /** How often the person watched it to the end; 0 = never or unknown. */
    val playCount: Int get() = 0
    /** The title's TMDB number (H2: the request service's numbering), 0 = unknown (asked with the details). */
    val tmdbId: Int get() = 0
}

/**
 * A speaker of the home ([HomeControl.speakers]): [name] as the music service names it (Sonos: its room); a [group] of
 * [members] (the home's own group of speakers) plays on all of them.
 */
class Speaker(val id: String, val name: String, val group: Boolean = false, val members: List<String> = emptyList())

/**
 * What a speaker plays ([EntityState.media]): [playing] or not, the track's words and picture (an address the launcher
 * loads as it is), the position at [at] (ms since 1970; 0 unknown), the speakers it plays together with ([grouped],
 * its group's leader first; empty = alone).
 */
data class SpeakerMedia(
    val playing: Boolean,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val image: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val at: Long = 0L,
    val grouped: List<String> = emptyList(),
)

/** A smart home (Home Assistant, …): status tiles and actions. */
interface HomeControl : Plugin {
    /** Blocking. */
    fun states(ids: List<String>): Map<String, EntityState>

    /** Whether [activate] does something for this entity. */
    fun canActivate(id: String): Boolean

    /** Blocking. The natural OK action (toggle a light, run a script). */
    fun activate(id: String)

    /**
     * Blocking. Runs a scene the owner chose (config `home.scenes[]`, kept as given there): [action] is the plugin's own
     * word for how, opaque to the launcher (Home Assistant: a service such as "script.turn_on"); "" = the natural
     * [activate] of [target]. [target] may be "" when the action needs none. Refuses what [sceneProblem] refuses.
     */
    fun runScene(action: String, target: String)

    /**
     * Why [action] on [entity] is no scene (English, agents read it), null = it is. A scene only activates a scene-like
     * entity its natural way, so a chosen scene (an API client may write `home.scenes`) cannot unlock a door or restart
     * the home. The plugin's one rule: [runScene] and the launcher's config check both ask it.
     */
    fun sceneProblem(action: String, entity: String): String? = null

    /** Blocking. Entities for the settings picker. */
    fun entities(): List<EntityInfo>

    /**
     * A readable name for [id] while its state is not known (a scene's member before it was asked, or one the home no
     * longer has); the launcher never reads the id's format itself. Cheap, no network.
     */
    fun fallbackName(id: String): String = id

    // ---- rooms and controls (docs/design.md → Layers; blocking, defaults = "not offered") ----

    /** The home's rooms (Home Assistant areas) with their entities, in the home's order. */
    fun rooms(): List<Room> = emptyList()

    /**
     * Switches [id] on or off (light, switch, fan, cover open/close, climate on/off). The default asks the state and
     * runs [activate] (a toggle) only when it differs from [on]; nothing happens while the state is unknown. Homes
     * with real on and off actions override it.
     */
    fun turn(id: String, on: Boolean) {
        if (!canActivate(id)) return
        val st = states(listOf(id))[id] ?: return
        if (st.active != on) activate(id)
    }

    /** Sets a 0..100 level: light brightness, cover position (0 = closed), fan speed, volume. */
    fun setLevel(id: String, percent: Int) {}

    /** Sets a target value: the temperature of a climate entity. */
    fun setTarget(id: String, value: Double) {}

    /** Scenes and scripts to offer as "Szenen" (of [roomId] when given and the home knows it, else all). */
    fun scenes(roomId: String? = null): List<EntityInfo> = emptyList()

    /**
     * Pushes every change of [ids] to [onChange] (any thread) while the returned handle is open (Home Assistant: one
     * WebSocket subscription). Null = no push; the launcher then polls [states] while a page shows them.
     * [onChange] runs on the plugin's socket thread: it must return quickly and must not call blocking methods of the
     * plugin (post to the main thread).
     */
    fun watch(ids: List<String>, onChange: (EntityState) -> Unit): AutoCloseable? = null

    // ---- speakers (owner 2026-11-29: Musik's Audioausgabe and Gäste; blocking, defaults = "none") ----

    /**
     * The home's speakers a music service can play on (Home Assistant: the Sonos players, named as their device: the
     * name Spotify shows), and the groups of them the home has. Their states come through [watch] ([EntityState.media],
     * [EntityState.level] the volume).
     */
    fun speakers(): List<Speaker> = emptyList()

    /**
     * Plays a music service's share link ([MusicService.shareLink]: open.spotify.com/…) on [speaker]; a group's members
     * are joined first (its first one leads).
     */
    fun playLink(speaker: String, link: String) {}

    /** Play, pause, toggle, next, previous on [speaker]. */
    fun speakerControl(speaker: String, action: MusicControl) {}

    /** [members] play together with [leader] (their own music stops). */
    fun group(leader: String, members: List<String>) {}

    /** [speaker] leaves its group and plays alone. */
    fun ungroup(speaker: String) {}
}

/**
 * [display] the state as shown on a tile ("3 an", "12 °C · Bewölkt"); [value] its short main value when the display
 * says more (the temperature of a weather entity); [icon] a Material Symbols name that shows the state (weather
 * condition), null = the tile's own icon. A data class: an optimistic change is a [copy], and a state equal to the one
 * shown need not be pushed again.
 */
data class EntityState(
    val id: String, val display: String, val active: Boolean, val available: Boolean,
    val value: String? = null, val icon: String? = null,
    /** The entity's own name without its room in front ("Deckenlicht", not "Wohnzimmer Deckenlicht"); null = unknown. */
    val name: String? = null,
    /** 0..100 level when the entity has one: light brightness, cover position, fan speed, volume. */
    val level: Int? = null,
    /** Climate: target and current temperature, the target's range and step, its unit ("°C"). */
    val target: Double? = null,
    val current: Double? = null,
    val min: Double? = null,
    val max: Double? = null,
    val step: Double? = null,
    val unit: String? = null,
    /** One short extra line ("Warmweiß", "Heizen", "Position"); null = none. */
    val detail: String? = null,
    /** What the entity can do (which control page fits). */
    val controls: Set<HomeFeature> = emptySet(),
    /** What it is (the words and icons the launcher uses for it). */
    val kind: DeviceKind = DeviceKind.OTHER,
    /** A weather entity's condition (null = not a weather entity, or the home cannot tell). */
    val weather: WeatherCondition? = null,
    /** The home's own weather says it is night (Home Assistant: clear-night); the launcher also asks the sun. */
    val weatherNight: Boolean = false,
    /** A weather entity's condition in words, in the UI language („Bewölkt“, without the temperature); null = none. */
    val weatherText: String? = null,
    /** A speaker's media (owner 2026-11-29: the Musik page's speakers): what it plays; null = no speaker or nothing known. */
    val media: SpeakerMedia? = null,
)

/**
 * An entity for pickers and scene lists. [roomId] its room (null = home-wide or unknown); [members] the entities a scene
 * sets (empty = unknown, e.g. a script); [kind] what it is.
 */
class EntityInfo(
    val id: String, val name: String, val roomId: String? = null, val members: List<String> = emptyList(),
    val kind: DeviceKind = DeviceKind.OTHER,
)

/** Brings a source (the box itself, a console) onto the TV screen through a local API or standard (TV input API, HDMI-CEC). */
interface SourceControl : Plugin {
    fun sources(): List<SourceInfo>

    /** Blocking. */
    fun activate(sourceId: String)

    /** Blocking. The source currently on screen, if this plugin can tell (e.g. the TV's input). */
    fun current(): String? = null

    /** Blocking. Whether [sourceId] delivers a picture right now (the "Kein Signal" view); null = cannot tell. */
    fun signal(sourceId: String): Boolean? = null
}

class SourceInfo(val id: String, val name: String)

/**
 * A TV remote over the network (volume, mute, power, …). Besides raw [keys], the control API (docs/api.md → TV) uses the
 * direct calls below where the TV's local API has them; each answers false when this plugin cannot do it (the launcher
 * then tries its own fallback, e.g. HDMI-CEC to switch the TV on) and throws when the TV refused or did not answer.
 */
interface TvRemote : Plugin {
    /** Blocking. */
    fun keys(vararg keys: String)

    /** Blocking. Switches the TV on or to standby. */
    fun power(on: Boolean): Boolean = false

    /** Blocking. Sets the volume to [level] (0–100). */
    fun setVolume(level: Int): Boolean = false

    /** Blocking. Changes the volume by [delta] steps (negative: quieter). */
    fun stepVolume(delta: Int): Boolean = false

    /** Blocking. Mutes or unmutes the TV. */
    fun setMuted(muted: Boolean): Boolean = false

    /** Blocking (network). What the TV tells about itself now; null when this plugin cannot read anything. */
    fun state(): TvState? = null
}

/** The TV's state as far as its API tells: every field null when unknown; [volume] 0–100, [input] e.g. "HDMI4". */
class TvState(val power: Boolean?, val input: String?, val volume: Int?, val muted: Boolean?)

// ---- live TV ------------------------------------------------------------------------------------------------------

/**
 * Live TV of the box's operator (Swisscom/Wingo today): the channel lineup, switching channels in the operator's
 * player app and, where a public programme guide exists, what is on.
 */
interface LiveTv : Plugin {
    /** Package of the operator's TV app; its app tile on Watch resumes live TV through [resumeLive]. */
    val appPackage: String? get() = null

    /** The channels to show, in lineup order. Cheap (config). */
    fun channels(): List<TvChannel>

    /** Logo of [channel]: an http(s) or content:// URL, or null. Cheap. */
    fun logo(channel: TvChannel): String?

    /** Blocking. Puts the TV on the box and starts [channel] in the operator's app. */
    fun play(channel: TvChannel)

    /** Blocking. Back to live TV on the last channel. */
    fun resumeLive()

    /** Blocking (network). What runs now and next on the channels [ids]; empty when there is no programme guide. */
    fun nowNext(ids: List<String>): Map<String, NowNext> = emptyMap()

    /**
     * Blocking (network). The broadcasts overlapping [from] … [to] (epoch ms) per channel id, sorted by start; empty
     * when there is no programme guide. Implementations cache and keep only a few hours.
     */
    fun guide(ids: List<String>, from: Long, to: Long): Map<String, List<TvProgram>> = emptyMap()
}

/** [id] the operator's channel id, [number] the position in its lineup. */
class TvChannel(val id: String, val number: Int, val name: String)

/** A broadcast; [start] and [end] in epoch ms; [subtitle] e.g. an episode title. */
class TvProgram(val title: String, val start: Long, val end: Long, val subtitle: String? = null)

class NowNext(val now: TvProgram?, val next: TvProgram?) {
    /** The broadcast running at [time] (the next one once the current one is over), or null. */
    fun at(time: Long): TvProgram? = when {
        now != null && time < now.end -> now
        next != null && time >= next.start && time < next.end -> next
        else -> null
    }
}

// ---- music --------------------------------------------------------------------------------------------------------

/**
 * A music service (Spotify today; others later): shelves to browse on the Music page and playback on an output
 * device (the service's own app on the box, speakers …). All methods are blocking.
 */
interface MusicService : Plugin {
    /**
     * The account the service is signed in with (any stable id; "" = none or unknown). The launcher's cached lists
     * belong to it: another account drops them. Cheap, no network.
     */
    val accountId: String get() = ""

    /** The Music page opened: get the playback device ready without showing anything (e.g. wake the box app). */
    fun warmUp() {}

    /** Rows for the Music page: recently played, own playlists, top tracks … */
    fun shelves(): List<MusicShelf>

    /** What is playing now (on any device of the account), or null. */
    fun nowPlaying(): NowPlaying?

    /** Plays [item] on [deviceId], or on the preferred device (the box) when null. */
    fun play(item: MusicItem, deviceId: String? = null)

    fun control(action: MusicControl)

    fun setVolume(percent: Int)

    fun devices(): List<MusicDevice>

    /** Moves playback to [deviceId]. */
    fun transfer(deviceId: String)

    fun search(query: String): List<MusicItem> = emptyList()

    /** Recently played tracks, newest first (Start's live card when nothing plays). */
    fun recentlyPlayed(limit: Int = 1): List<MusicItem> = emptyList()

    // ---- library (docs/design.md → Layers; defaults = "not offered", the Music page hides what [features] lacks) ----

    val features: Set<MusicFeature> get() = emptySet()

    /** Saved albums, newest first; [MusicItem.kind] ALBUM. */
    fun albums(start: Int = 0, limit: Int = 50): List<MusicItem> = emptyList()

    /** Followed artists; kind ARTIST. */
    fun artists(start: Int = 0, limit: Int = 50): List<MusicItem> = emptyList()

    /** Own and followed playlists; kind PLAYLIST. */
    fun playlists(start: Int = 0, limit: Int = 50): List<MusicItem> = emptyList()

    /** Live stations ("Radio"); kind STATION. */
    fun stations(): List<MusicItem> = emptyList()

    /** The tracks of an album or playlist, in order (each with [MusicItem.contextUri] = the container's uri). */
    fun tracks(container: MusicItem): List<MusicItem> = emptyList()

    /** One page of [tracks] for long playlists; the default slices the full list. */
    fun tracks(container: MusicItem, start: Int, limit: Int): List<MusicItem> = tracks(container).drop(start).take(limit)

    /** When the login runs out (epoch ms), if it does (Spotify: 6 months); Navi reminds ahead of time. */
    fun loginExpires(): Long? = null

    /** An artist's page: top tracks, albums, related artists; null when unknown. */
    fun artist(artist: MusicItem): ArtistPage? = null

    /** What plays after the current track. */
    fun queue(): List<MusicItem> = emptyList()

    fun seek(positionMs: Long) {}

    /** Shuffle on or off ([MusicFeature.SHUFFLE]); [NowPlaying.shuffle] tells the state. */
    fun shuffle(on: Boolean) {}

    /** How many items of [kind] (ALBUM, ARTIST, PLAYLIST) the library has, for "42 Alben" and grid sizes; -1 = unknown. */
    fun count(kind: MusicKind): Int = -1

    // ---- Für dich (owner 2026-11-29, Musik variant A) ----

    /**
     * What was listened to lately as its containers, newest first, each once: albums, playlists, artists ([MusicItem.kind];
     * Musik's „Zuletzt gehört“).
     */
    fun recentContexts(limit: Int = 20): List<MusicItem> = emptyList()

    /** The person's most listened artists (Musik's „Deine Top-Künstler“). */
    fun topArtists(limit: Int = 20): List<MusicItem> = emptyList()

    /** What played last, to continue when nothing plays (Musik's hero); null = nothing known. */
    fun lastPlayed(): LastPlayed? = null

    /** Continues [last] where it stopped (its context from its track and position), on [deviceId] like [play]. */
    fun resume(last: LastPlayed, deviceId: String? = null) = play(last.track, deviceId)

    /**
     * A link another player understands for [uri] (a speaker's own app: Spotify's open.spotify.com/…), null when there
     * is none.
     */
    fun shareLink(uri: String): String? = null
}

/** What played last: its [context] (album, playlist, artist), the [track], when, and where it stopped (0 = unknown). */
class LastPlayed(val context: MusicItem, val track: MusicItem, val playedAt: Long, val positionMs: Long = 0L)

/** [uri] what to play; [contextUri] the playlist/album it came from (playback continues there). */
class MusicItem(
    val id: String, val title: String, val subtitle: String, val imageUrl: String?, val uri: String,
    val contextUri: String? = null,
    val kind: MusicKind = MusicKind.TRACK,
    /** A track's length, 0 = unknown. */
    val durationMs: Long = 0,
    /** One extra line (album of a track, "12 Titel", genre); null = none. */
    val detail: String? = null,
    /** The (first) artist of a track or album, to open the artist page directly; null = unknown. */
    val artistUri: String? = null,
    /** A large image (≈ 640 px) for headers and the player; null = only [imageUrl]. */
    val largeImageUrl: String? = null,
    /** An album/playlist whose tracks the service will not list (someone else's playlist): it plays as a whole. */
    val tracksHidden: Boolean = false,
)

class MusicShelf(val title: String, val items: List<MusicItem>)

class MusicDevice(val id: String, val name: String, val type: String, val active: Boolean, val volume: Int?)

class NowPlaying(
    val title: String, val artist: String, val imageUrl: String?, val playing: Boolean,
    val progressMs: Long, val durationMs: Long, val device: String?, val deviceId: String?, val volume: Int?,
    /** The album of the track, when the service knows it. */
    val album: String? = null,
    /** The track and the album/playlist it plays from. */
    val trackUri: String? = null,
    val contextUri: String? = null,
    /** A large cover (≈ 640 px) for the full-screen player; null = only [imageUrl]. */
    val largeImageUrl: String? = null,
    /** Shuffle state, null = unknown. */
    val shuffle: Boolean? = null,
)

// ---- games ---------------------------------------------------------------------------------------------------------

/**
 * A game platform account (PlayStation Network, Nintendo …): recently played titles for the Play page and, where
 * the platform offers it, what is being played right now. All methods are blocking.
 */
interface GameService : Plugin {
    /** External sources (config `sources[].id`, e.g. "ps5", "switch") this account belongs to. */
    val sourceIds: List<String>

    fun recent(limit: Int = 12): List<PlayedTitle>

    fun presence(): GamePresence? = null

    /** When the login runs out (epoch ms), if it does; Navi reminds ahead of time. */
    fun loginExpires(): Long? = null
}

class PlayedTitle(val id: String, val name: String, val imageUrl: String?, val lastPlayed: Long?, val playMinutes: Long?)

class GamePresence(val online: Boolean, val playing: PlayedTitle?, val device: String?)

// ---- network tunnel -------------------------------------------------------------------------------------------------

/**
 * A network tunnel (Tailscale: remote access): Navi's own connections to some hosts — its media library outside the
 * home — go through it, every other connection goes directly. The plugin routes by itself (it installs its proxy rule
 * while it is on and [inUse], see `core/net/SocketProxy`); the launcher only shows and switches it (Einstellungen →
 * Dienste & Zugänge → Fernzugang, the wizard's media library step when its server cannot be reached) and names the
 * hosts it wants through it. [status] is the status line ("Verbunden · 100.64.0.3 · tailnet").
 */
interface Tunnel : Plugin {
    /** Switched on by the person (the plugin's config); off = nothing runs, every connection goes direct. Cheap. */
    var enabled: Boolean

    /**
     * Signed in, or a sign-in under way (a key waiting, a browser login), on or off. Not in use, nothing of it runs or
     * is loaded (every TV at home), and lists of accounts (Profil) leave it out. Cheap.
     */
    val inUse: Boolean

    /**
     * Whether [address] (a server's URL or host) could go through the tunnel: a name, or an address in the tunnel's
     * range; never a literal address of another network (the home's own). By the text alone, nothing is looked up.
     */
    fun mayCarry(address: String): Boolean

    /** The hosts that go through the tunnel by name while it is on (its own list and [routeAlso]'s), for display. */
    fun routedHosts(): List<String>

    /**
     * Hosts the launcher wants through the tunnel while it is on, asked again now and then (any thread, cheap): the
     * media library's server, so a name only the tunnel knows works too.
     */
    fun routeAlso(hosts: () -> List<String>)
}

// ---- setup flows (UI-free; the launcher renders them) -----------------------------------------------------------

/** A guided setup. [run] executes on a worker thread and talks to the user through [SetupUi]. */
fun interface SetupFlow {
    fun run(ui: SetupUi)
}

interface SetupUi {
    /** Shows a status: a title line, an optional big code, and a hint. */
    fun show(status: String, code: String? = null, hint: String = "")

    /** Asks for text (e.g. a PIN); blocks; null when cancelled. */
    fun ask(prompt: String, numeric: Boolean): String?

    /** Offers buttons; blocks; returns the chosen index, -1 when cancelled. */
    fun choose(prompt: String, options: List<String>): Int

    /**
     * Shows [url] as a QR code to open on a phone (logins, the phone setup page), with [caption]; it stays until the
     * next [show]/[link] or until the flow ends. The launcher may also print the URL.
     */
    fun link(url: String, caption: String = "") {}

    val cancelled: Boolean
}

// ---- tools (control API / MCP) ------------------------------------------------------------------------------

class ToolParam(val name: String, val description: String, val required: Boolean = true, val options: List<String>? = null)

/** A callable tool. [run] gets the JSON arguments and returns text or JSON; it may throw [ToolError]. */
class Tool(val name: String, val description: String, val params: List<ToolParam>, val run: (JSONObject) -> Any)

class ToolError(message: String) : Exception(message)
