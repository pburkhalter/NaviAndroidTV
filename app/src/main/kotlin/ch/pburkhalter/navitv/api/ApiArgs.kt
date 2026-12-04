package ch.pburkhalter.navitv.api

import android.view.KeyEvent
import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaFact
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.MusicItem
import ch.pburkhalter.navitv.player.Fit
import ch.pburkhalter.navitv.player.Quality
import ch.pburkhalter.navitv.player.Speeds
import org.json.JSONObject
import java.text.Normalizer
import kotlin.math.abs

/**
 * A refusal with its HTTP status (answered as `{"ok":false,"error":…}`): 400 a bad argument, 404 nothing found, 409 not
 * possible now (no player, Navi not in front). MCP tool calls report the same message as an error.
 */
class ApiError(val status: Int, message: String) : Exception(message)

/** A track the API asks for: the track's index (as `GET /player` lists it), a language (ISO 639 code), or off. */
internal sealed interface TrackArg {
    data class Index(val index: Int) : TrackArg
    data class Language(val code: String) : TrackArg
    data object Off : TrackArg
}

/** What `POST /play` plays. */
internal sealed interface PlayTarget {
    data class Query(val text: String) : PlayTarget
    data class Item(val id: String) : PlayTarget
    /** The first "Weiterschauen" item. */
    data object Continue : PlayTarget
    /** A series' next-up episode. */
    data class SeriesNext(val series: String) : PlayTarget
}

internal class PlayArgs(val target: PlayTarget, val fromStart: Boolean, val audio: TrackArg?, val subtitle: TrackArg?, val autoPlay: Boolean)

internal enum class PlayerAction(val id: String) {
    PAUSE("pause"), RESUME("resume"), TOGGLE("toggle"), STOP("stop"), NEXT("next"), PREVIOUS("previous"),
    FORWARD("forward"), BACK("back");

    companion object {
        fun of(id: String): PlayerAction? = entries.firstOrNull { it.id == id }
    }
}

/** One command of `POST /player`. */
internal sealed interface PlayerCommand {
    /** [seconds]: forward/back only (default 30 / 10). */
    data class Act(val action: PlayerAction, val seconds: Int = 0) : PlayerCommand
    data class SeekTo(val ms: Long) : PlayerCommand
    data class SeekPercent(val percent: Double) : PlayerCommand
    data class Audio(val track: TrackArg) : PlayerCommand
    data class Subtitle(val track: TrackArg) : PlayerCommand
    data class Speed(val speed: Float) : PlayerCommand
    /** [Quality.ORIGINAL], [Quality.AUTO] or a limit in bit/s. */
    data class SetQuality(val quality: Int) : PlayerCommand
    data class SetFit(val fit: Fit) : PlayerCommand
}

/** `POST /navigate`: a screen (with a view or a settings category), an item's details, Back, or Start like the Menu key. */
internal class NavigateArgs(val screen: String?, val view: String? = null, val itemId: String? = null, val category: String? = null,
                   val back: Boolean = false, val home: Boolean = false)

internal class OmniArgs(val kind: String?, val query: String?, val itemId: String?, val play: Boolean)

/** A key of `POST /keys`: [code] the remote's key code, or [MENU] (Navi's Start, like the Menu key). */
internal class RemoteKey(val name: String, val code: Int)

/** `GET /tv/guide`: [from] epoch ms (null = now), [hours] (null = 3). */
internal class GuideArgs(val from: Long?, val hours: Int?)

/** `POST /music/play`: what plays, on which Connect device ([device] null = the active one) and service. */
internal class MusicArgs(val item: MusicItem, val device: String?, val service: String?)

/** `POST /music/speakers`: a speaker of the home, the action and its value. */
internal class SpeakerArgs(val speaker: String, val action: String, val volume: Int?, val members: List<String>, val uri: String?)

/** `GET /image`: the address and the wanted size. */
internal class ImageArgs(val url: String, val w: Int, val h: Int, val fit: String?, val format: String?)

/** `POST /tv/volume`: exactly one of the three. */
internal class VolumeArgs(val level: Int? = null, val step: Int? = null, val muted: Boolean? = null)

/**
 * `GET /library` (MCP `navi_library_search`): [kind] null = movies and series; [text] the search (`query`); [genre] as
 * given (an id or a name, [ApiArgs.genreOf] finds it); [year] 0 = any.
 */
internal class LibraryArgs(
    val kind: MediaKind?, val text: String?, val genre: String?, val unplayed: Boolean, val resumable: Boolean,
    val sort: MediaSort, val reversed: Boolean, val year: Int, val limit: Int,
) {
    /** The library's query, with [genreId] the library's id of [genre]: the facts the answer shows, the smallest picture. */
    fun mediaQuery(genreId: String?) = MediaQuery(kind ?: MediaKind.OTHER, sort, genre = genreId, limit = limit, reversed = reversed,
        unplayed = unplayed, resumable = resumable, year = year, search = text,
        facts = setOf(MediaFact.OVERVIEW, MediaFact.GENRES, MediaFact.LAST_PLAYED), image = ImageKind.POSTER)
}

/**
 * Reads and checks the arguments of the control API's commands (docs/api.md), the same for REST bodies and MCP tool
 * arguments. Pure (JVM-tested): every value is checked for its type, range, length or allowed names before anything
 * runs; a bad one is an [ApiError] 400 that says what is allowed. Lenient only where Home Assistant's templates send
 * text: numbers and booleans may come as strings ("30", "true").
 */
internal object ApiArgs {
    const val MENU = -1
    const val MAX_KEYS = 16
    /** The TV's own keys per `POST /tv/keys`, and how they look (the Tizen app's rule). */
    const val MAX_TV_KEYS = 20
    private val TV_KEY = Regex("^(KEY_[A-Z0-9_]{1,40}|WAIT:[0-9]{1,4})$")
    const val MAX_SAY_SECONDS = 60
    const val MAX_GUIDE_HOURS = 6
    const val MAX_SETUP_VALUE = 4096
    const val MAX_TEXT = 200
    const val MAX_NAME = 40
    private const val MAX_SECONDS = 3600
    private const val MAX_SEEK_MS = 48 * 3600_000L
    private const val MAX_STEP = 20
    /** Items the library tools answer at most, and by default. */
    const val LIBRARY_MAX = 30
    const val LIBRARY_DEFAULT = 10
    const val MIN_YEAR = 1870
    const val MAX_YEAR = 2100
    private val ID = Regex("^[A-Za-z0-9:_.-]{1,128}$")
    private val LANGUAGE = Regex("^[A-Za-z]{2,3}$")
    private val MARKS = Regex("\\p{M}+")
    private val CLIENT_ID = Regex("^[A-Za-z0-9_-]{1,32}$")

    /** The keys `POST /keys` knows, by name (the remote's buttons). */
    val KEYS: Map<String, Int> = linkedMapOf(
        "up" to KeyEvent.KEYCODE_DPAD_UP, "down" to KeyEvent.KEYCODE_DPAD_DOWN,
        "left" to KeyEvent.KEYCODE_DPAD_LEFT, "right" to KeyEvent.KEYCODE_DPAD_RIGHT,
        "ok" to KeyEvent.KEYCODE_DPAD_CENTER, "back" to KeyEvent.KEYCODE_BACK, "menu" to MENU,
        "play_pause" to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "play" to KeyEvent.KEYCODE_MEDIA_PLAY,
        "pause" to KeyEvent.KEYCODE_MEDIA_PAUSE, "stop" to KeyEvent.KEYCODE_MEDIA_STOP,
        "next" to KeyEvent.KEYCODE_MEDIA_NEXT, "previous" to KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        "rewind" to KeyEvent.KEYCODE_MEDIA_REWIND, "fast_forward" to KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        "info" to KeyEvent.KEYCODE_INFO, "captions" to KeyEvent.KEYCODE_CAPTIONS,
    )

    /** The views `navigate` opens per screen (Zuhause and the overviews; docs/design.md). */
    val VIEWS: Map<String, List<String>> = mapOf(
        "home" to listOf("overview", "all"),
        "movies" to listOf("poster", "wide", "list", "compact"),
        "series" to listOf("poster", "wide", "list", "compact"),
    )

    val FITS: List<String> = Fit.entries.map { it.name.lowercase() }

    /** The library tools' kinds and sorts, as the API writes them. */
    val KINDS: List<String> = listOf("movie", "series")
    val SORTS: List<String> = MediaSort.entries.map { it.name.lowercase() }

    /** The speeds the player offers ([Speeds.ALL]), as the API writes them. */
    val SPEEDS: List<Float> = Speeds.ALL.toList()

    /** The quality limits the player offers besides "original" and "auto", in Mbit/s ([Quality.STEPS]). */
    val QUALITY_MBIT: List<Int> = Quality.STEPS.map { it / 1_000_000 }

    // ---- play -------------------------------------------------------------------------------------------------------

    fun play(o: JSONObject): PlayArgs {
        known(o, "query", "itemId", "continue", "series", "next", "fromStart", "audio", "subtitle", "autoPlay")
        val query = text(o, "query")
        val itemId = text(o, "itemId")?.also { if (!ID.matches(it)) bad("itemId: letters, digits and : _ . - only (at most 128)") }
        val cont = bool(o, "continue")
        val series = text(o, "series")
        val next = bool(o, "next")
        if (cont == false) bad("continue: only true")
        if (next == false) bad("next: only true (the series' next episode)")
        if (next == true && series == null) bad("next needs series")
        val targets = listOfNotNull(query?.let { PlayTarget.Query(it) }, itemId?.let { PlayTarget.Item(it) },
            if (cont == true) PlayTarget.Continue else null, series?.let { PlayTarget.SeriesNext(it) })
        if (targets.size != 1) bad("give one of query, itemId, continue (true) or series (with next true)")
        val audio = track(o, "audio", off = false)
        val subtitle = track(o, "subtitle", off = true)
        return PlayArgs(targets[0], bool(o, "fromStart") ?: false, audio, subtitle, bool(o, "autoPlay") ?: true)
    }

    // ---- player -----------------------------------------------------------------------------------------------------

    fun player(o: JSONObject): PlayerCommand {
        known(o, "action", "seconds", "seekMs", "seekPercent", "audio", "subtitle", "speed", "quality", "fit")
        val given = listOf("action", "seekMs", "seekPercent", "audio", "subtitle", "speed", "quality", "fit").filter { o.has(it) && !o.isNull(it) }
        if (given.size != 1) bad("give exactly one of action, seekMs, seekPercent, audio, subtitle, speed, quality or fit")
        if (o.has("seconds") && given[0] != "action") bad("seconds goes with action forward or back")
        return when (given[0]) {
            "action" -> {
                val id = o.opt("action") as? String ?: bad("action: a text")
                val a = PlayerAction.of(id.trim().lowercase()) ?: bad("action: one of ${PlayerAction.entries.joinToString { it.id }}")
                val sec = int(o, "seconds")
                if (sec != null && a != PlayerAction.FORWARD && a != PlayerAction.BACK) bad("seconds goes with action forward or back")
                if (sec != null && sec !in 1..MAX_SECONDS) bad("seconds: 1 to $MAX_SECONDS")
                PlayerCommand.Act(a, sec ?: if (a == PlayerAction.FORWARD) 30 else if (a == PlayerAction.BACK) 10 else 0)
            }
            "seekMs" -> {
                val ms = long(o, "seekMs")!!
                if (ms !in 0..MAX_SEEK_MS) bad("seekMs: 0 to $MAX_SEEK_MS")
                PlayerCommand.SeekTo(ms)
            }
            "seekPercent" -> {
                val p = number(o, "seekPercent")!!
                if (p.isNaN() || p < 0.0 || p > 100.0) bad("seekPercent: 0 to 100")
                PlayerCommand.SeekPercent(p)
            }
            "audio" -> PlayerCommand.Audio(track(o, "audio", off = false)!!)
            "subtitle" -> PlayerCommand.Subtitle(track(o, "subtitle", off = true)!!)
            "speed" -> {
                val v = number(o, "speed")!!
                val s = SPEEDS.firstOrNull { abs(it - v) < 0.001 } ?: bad("speed: one of ${SPEEDS.joinToString { fmt(it) }}")
                PlayerCommand.Speed(s)
            }
            "quality" -> PlayerCommand.SetQuality(quality(o.opt("quality")))
            else -> {
                val f = (o.opt("fit") as? String)?.trim()?.lowercase()
                val fit = Fit.entries.firstOrNull { it.name.lowercase() == f } ?: bad("fit: one of ${FITS.joinToString()}")
                PlayerCommand.SetFit(fit)
            }
        }
    }

    private fun quality(v: Any?): Int {
        val s = (v as? String)?.trim()?.lowercase()
        if (s == "original") return Quality.ORIGINAL
        if (s == "auto") return Quality.AUTO
        val mbit = when (v) {
            is Int, is Long -> (v as Number).toLong()
            is Double -> v.takeIf { it == Math.floor(it) }?.toLong()
            is String -> s?.toLongOrNull()
            else -> null
        }
        if (mbit == null || QUALITY_MBIT.none { it.toLong() == mbit }) bad("quality: original, auto or one of ${QUALITY_MBIT.joinToString()} (Mbit/s)")
        return mbit.toInt() * 1_000_000
    }

    // ---- navigate ---------------------------------------------------------------------------------------------------

    /**
     * [categories]: the settings' category ids. The screen itself is checked where it opens (destinations change with
     * the plugins: [Actions.open]).
     */
    fun omni(o: JSONObject): OmniArgs {
        known(o, "kind", "query", "itemId", "play")
        val kind = text(o, "kind")?.lowercase()
        val query = text(o, "query")
        val itemId = text(o, "itemId")
        if ((query == null) == (itemId == null)) bad("Give exactly one of query or itemId")
        if (itemId != null && !ID.matches(itemId)) bad("Invalid library itemId")
        if (query != null && kind == null) bad("kind is required with query")
        if (kind != null && kind !in listOf("movie", "series", "music")) bad("kind: movie, series or music")
        if (kind == "music" && itemId != null) bad("music uses query")
        return OmniArgs(kind, query, itemId, bool(o, "play") ?: false)
    }

    fun navigate(o: JSONObject, categories: List<String>): NavigateArgs {
        known(o, "screen", "view", "itemId", "category", "back", "home")
        val back = bool(o, "back") ?: false
        val home = bool(o, "home") ?: false
        val screen = text(o, "screen")?.lowercase()
        val view = text(o, "view")?.lowercase()
        val itemId = text(o, "itemId")?.also { if (!ID.matches(it)) bad("itemId: letters, digits and : _ . - only (at most 128)") }
        val category = text(o, "category")?.lowercase()
        val others = listOfNotNull(screen, view, itemId, category)
        if (back || home) {
            if (back && home || others.isNotEmpty()) bad("back and home stand alone")
            return NavigateArgs(null, back = back, home = home)
        }
        if (itemId != null) {
            if (screen == "omni" && view == null && category == null) return NavigateArgs(screen, itemId = itemId)
            if (others.size > 1) bad("itemId stands alone or goes with screen omni")
            return NavigateArgs(null, itemId = itemId)
        }
        val s = screen ?: if (view != null || category != null) bad("view and category need a screen") else "start"
        if (view != null) {
            val views = VIEWS[s] ?: bad("view goes with screen ${VIEWS.keys.joinToString()}")
            if (view !in views) bad("view for $s: one of ${views.joinToString()}")
        }
        if (category != null) {
            if (s != "settings") bad("category goes with screen settings")
            if (category !in categories) bad("category: one of ${categories.joinToString()}")
        }
        return NavigateArgs(s, view = view, category = category)
    }

    // ---- keys -------------------------------------------------------------------------------------------------------

    fun keys(o: JSONObject): List<RemoteKey> {
        known(o, "keys", "key")
        val arr = o.optJSONArray("keys")
        val names = when {
            arr != null -> (0 until arr.length()).map { arr.opt(it) as? String ?: bad("keys: a list of key names") }
            o.opt("key") is String -> listOf(o.getString("key"))
            else -> bad("keys: a list of key names (${KEYS.keys.joinToString()})")
        }
        if (names.isEmpty() || names.size > MAX_KEYS) bad("keys: 1 to $MAX_KEYS keys")
        return names.map { n ->
            val k = n.trim().lowercase()
            RemoteKey(k, KEYS[k] ?: bad("unknown key '$n'; keys: ${KEYS.keys.joinToString()}"))
        }
    }

    // ---- TV ---------------------------------------------------------------------------------------------------------

    fun power(o: JSONObject): Boolean {
        known(o, "on")
        return bool(o, "on") ?: bad("on: true or false")
    }

    fun volume(o: JSONObject): VolumeArgs {
        known(o, "level", "step", "mute")
        val given = listOf("level", "step", "mute").filter { o.has(it) && !o.isNull(it) }
        if (given.size != 1) bad("give exactly one of level (0-100), step (±1-$MAX_STEP) or mute (true/false)")
        return when (given[0]) {
            "level" -> VolumeArgs(level = int(o, "level")!!.also { if (it !in 0..100) bad("level: 0 to 100") })
            "step" -> VolumeArgs(step = int(o, "step")!!.also { if (it == 0 || abs(it) > MAX_STEP) bad("step: -$MAX_STEP to $MAX_STEP, not 0") })
            else -> VolumeArgs(muted = bool(o, "mute") ?: bad("mute: true or false"))
        }
    }

    // ---- library (REST query parameters or MCP arguments; an empty value is "not given") ------------------------------

    fun library(raw: JSONObject): LibraryArgs {
        known(raw, "kind", "query", "genre", "unplayed", "resumable", "sort", "reversed", "year", "limit")
        val o = given(raw)
        val kind = kind(o)
        val sort = text(o, "sort")?.lowercase()?.let { s ->
            MediaSort.entries.firstOrNull { it.name.lowercase() == s } ?: bad("sort: one of ${SORTS.joinToString()}")
        } ?: MediaSort.NAME
        val resumable = bool(o, "resumable") ?: false
        // A movie's progress and a series' are different things; the library has no one list of both.
        if (kind == null && resumable) bad("resumable needs kind (movie or series); navi_continue_watching lists what was started of both")
        if (kind == null && sort == MediaSort.PLAYED) bad("sort played needs kind (movie or series); navi_continue_watching lists what was watched last of both")
        val year = int(o, "year")?.also { if (it !in MIN_YEAR..MAX_YEAR) bad("year: $MIN_YEAR to $MAX_YEAR") } ?: 0
        return LibraryArgs(kind, text(o, "query"), text(o, "genre"), bool(o, "unplayed") ?: false, resumable, sort,
            bool(o, "reversed") ?: false, year, limit(o))
    }

    /** `GET /library/genres`: null = the genres of movies and series. */
    fun libraryKind(raw: JSONObject): MediaKind? {
        known(raw, "kind")
        return kind(given(raw))
    }

    /** `GET /library/continue`: how many items. */
    fun continueLimit(raw: JSONObject): Int {
        known(raw, "limit")
        return limit(given(raw))
    }

    /** `GET /library/item/<itemId>` (MCP: the argument itemId). */
    fun libraryItem(raw: JSONObject): String {
        known(raw, "itemId")
        return itemId(raw)
    }

    private fun itemId(raw: JSONObject): String {
        val id = text(raw, "itemId") ?: bad("itemId: the item's id (from navi_library_search or navi_continue_watching)")
        if (!ID.matches(id)) bad("itemId: letters, digits and : _ . - only (at most 128)")
        return id
    }

    /**
     * `POST /library/item/<itemId>/played` (body `{played}`) and MCP `navi_set_played` (itemId, played), likewise
     * [flag] "favorite": the item and the wanted state, both required.
     */
    fun itemFlag(raw: JSONObject, flag: String): Pair<String, Boolean> {
        known(raw, "itemId", flag)
        val id = itemId(raw)
        return id to (bool(raw, flag) ?: bad("$flag: true or false"))
    }

    /**
     * The genre [wanted] means: one of [genres] by its id, else by its name in any case, umlauts as they come
     * ("komödie", "Komoedie" and "komodie" find „Komödie“); null = none.
     */
    fun genreOf(wanted: String, genres: List<Genre>): Genre? {
        genres.firstOrNull { it.id == wanted }?.let { return it }
        val w = fold(wanted)
        return genres.firstOrNull { fold(it.name) == w }
    }

    /** The genres of movies and series together: each name once (the first list's genre where both have it). */
    fun genreUnion(movies: List<Genre>, series: List<Genre>): List<Genre> = (movies + series).distinctBy { fold(it.name) }

    /** A name as it compares: lowercase, without accents, "ae"/"oe"/"ue" as the umlaut's base letter, "ß" as "ss". */
    private fun fold(s: String) = Normalizer.normalize(s.trim().lowercase(), Normalizer.Form.NFD).replace(MARKS, "")
        .replace("ae", "a").replace("oe", "o").replace("ue", "u").replace("ß", "ss")

    private fun kind(o: JSONObject): MediaKind? = when (text(o, "kind")?.lowercase()) {
        null -> null
        "movie" -> MediaKind.MOVIE
        "series" -> MediaKind.SERIES
        else -> bad("kind: ${KINDS.joinToString(" or ")} (leave it out for both)")
    }

    private fun limit(o: JSONObject): Int =
        int(o, "limit")?.also { if (it !in 1..LIBRARY_MAX) bad("limit: 1 to $LIBRARY_MAX") } ?: LIBRARY_DEFAULT

    /** [o] without null and blank values: Home Assistant's templates send `genre=` for a genre not asked for. */
    private fun given(o: JSONObject): JSONObject = JSONObject().also { c ->
        for (k in o.keys()) {
            val v = o.opt(k)
            if (v != null && v != JSONObject.NULL && !(v is String && v.isBlank())) c.put(k, v)
        }
    }

    // ---- apps, the TV's inputs and keys, the fairy, the home, music (REST bodies and MCP arguments alike) --------------

    /** `POST /launch` (`app`, or `package` as REST took it before), MCP `navi_launch_app`. */
    fun launch(o: JSONObject): String {
        known(o, "app", "package")
        return text(o, "app") ?: text(o, "package") ?: bad("app missing")
    }

    /** `POST /tv/source`, MCP `navi_tv_source`: "box", a source's id or name, HDMI1-4 or TV ([Actions.tvSource]). */
    fun tvSource(o: JSONObject): String {
        known(o, "target")
        return text(o, "target") ?: bad("target missing")
    }

    /** `POST /tv/keys`: the TV's own key names (`KEY_…`, Samsung's remote) or a pause `WAIT:<ms>`, at most [MAX_TV_KEYS]. */
    fun tvKeys(o: JSONObject): List<String> {
        known(o, "keys", "key")
        val arr = o.optJSONArray("keys")
        val keys = when {
            arr != null -> (0 until arr.length()).map { arr.opt(it) as? String ?: bad("keys: a list of key names") }
            o.has("key") && !o.isNull("key") -> listOf(o.opt("key") as? String ?: bad("key: a key name"))
            else -> emptyList()
        }.map { it.trim() }.filter { it.isNotEmpty() }
        if (keys.isEmpty()) bad("keys missing")
        if (keys.size > MAX_TV_KEYS) bad("at most $MAX_TV_KEYS keys")
        keys.firstOrNull { !TV_KEY.matches(it) }?.let { bad("Not a Samsung key: $it") }
        return keys
    }

    /** `POST /fairy/say`, MCP `navi_fairy_say`: the text (at most [MAX_TEXT]) and how long it shows. */
    fun fairySay(o: JSONObject): Pair<String, Int> {
        known(o, "text", "seconds")
        val text = text(o, "text") ?: bad("text missing")
        val seconds = int(o, "seconds")?.also { if (it !in 1..MAX_SAY_SECONDS) bad("seconds: 1 to $MAX_SAY_SECONDS") } ?: 6
        return text to seconds
    }

    /** `POST /home/scene`, MCP `navi_home_scene`: a chosen scene's label or entity. */
    fun homeScene(o: JSONObject): String {
        known(o, "name")
        return text(o, "name") ?: bad("name missing")
    }

    /** `POST /home/activate`: an entity id ("light.kitchen"). */
    fun homeEntity(o: JSONObject): String {
        known(o, "entity")
        val e = text(o, "entity") ?: bad("entity missing")
        if (!ID.matches(e)) bad("entity: letters, digits and : _ . - only (at most 128)")
        return e
    }

    /** `GET /tv/guide` (query parameters), MCP `navi_tv_guide`: [GuideArgs.from] epoch ms (null = now), [GuideArgs.hours] 1–6. */
    fun guide(raw: JSONObject): GuideArgs {
        known(raw, "from", "hours")
        val o = given(raw)
        return GuideArgs(long(o, "from"), int(o, "hours")?.also { if (it !in 1..MAX_GUIDE_HOURS) bad("hours: 1 to $MAX_GUIDE_HOURS") })
    }

    /** `POST /music/play`: a music item as `GET /music` lists it; `uri` is what plays. */
    fun musicItem(o: JSONObject): MusicArgs {
        known(o, "id", "title", "subtitle", "image", "uri", "context", "device", "service")
        val uri = text(o, "uri") ?: bad("uri missing")
        return MusicArgs(MusicItem(text(o, "id").orEmpty(), text(o, "title").orEmpty(), text(o, "subtitle").orEmpty(), text(o, "image"),
            uri, text(o, "context")), text(o, "device"), text(o, "service"))
    }

    /** `POST /music/control`: an action ([MusicControl]) and optionally the service's plugin id. */
    fun musicControl(o: JSONObject): Pair<MusicControl, String?> {
        known(o, "action", "service")
        val a = text(o, "action") ?: bad("action missing")
        val c = MusicControl.of(a.lowercase()) ?: bad("action: one of ${MusicControl.entries.joinToString { it.id }}")
        return c to text(o, "service")
    }

    /**
     * `POST /music/speakers`, MCP `navi_speaker` (owner 2026-11-29): a speaker of the home ([SpeakerArgs.speaker], an id
     * from `GET /music/speakers`) and what to do: `send` (what plays now, or [SpeakerArgs.uri], plays there), the
     * transport, `volume` (0–100), `group` ([SpeakerArgs.members] play with it), `ungroup`.
     */
    fun speaker(o: JSONObject): SpeakerArgs {
        known(o, "speaker", "action", "volume", "members", "uri")
        val id = text(o, "speaker") ?: bad("speaker missing")
        if (!ID.matches(id)) bad("speaker: letters, digits and : _ . - only (at most 128)")
        val action = text(o, "action")?.lowercase() ?: bad("action missing")
        if (action !in SPEAKER_ACTIONS) bad("action: one of ${SPEAKER_ACTIONS.joinToString()}")
        val volume = int(o, "volume")
        if (action == "volume" && (volume == null || volume !in 0..100)) bad("volume: 0 to 100")
        val m = o.opt("members")
        val members = when (m) {
            null, JSONObject.NULL -> emptyList()
            is org.json.JSONArray -> (0 until m.length()).map { i -> (m.opt(i) as? String)?.takeIf { ID.matches(it) } ?: bad("members: speaker ids") }
            else -> bad("members: a list of speaker ids")
        }
        if (action == "group" && members.isEmpty()) bad("members missing")
        val uri = text(o, "uri")?.also { if (action != "send") bad("uri only with send"); if (it.length > 256) bad("uri: at most 256 characters") }
        return SpeakerArgs(id, action, volume, members, uri)
    }

    /** What `POST /music/speakers` may do with a speaker. */
    val SPEAKER_ACTIONS = listOf("send", "play", "pause", "toggle", "next", "previous", "volume", "group", "ungroup")

    /** `POST /music/transfer`: a Connect device's id and optionally the service's plugin id. */
    fun musicTransfer(o: JSONObject): Pair<String, String?> {
        known(o, "device", "service")
        return (text(o, "device") ?: bad("device missing")) to text(o, "service")
    }

    /** `GET /image` (query parameters): `url`, the size `w`/`h`, `fit`, `format` ([ImageProxy.get] checks their ranges). */
    fun image(raw: JSONObject): ImageArgs {
        known(raw, "url", "w", "h", "fit", "format")
        val o = given(raw)
        return ImageArgs(text(o, "url") ?: bad("url missing"), int(o, "w") ?: 0, int(o, "h") ?: 0, text(o, "fit"), text(o, "format"))
    }

    /** MCP `navi_setup_input`: a plugin's id, the key of a field, input or action, and its value (a token may be long). */
    fun setupInput(o: JSONObject): Triple<String, String, String> {
        known(o, "plugin", "key", "value")
        val plugin = text(o, "plugin") ?: bad("plugin missing")
        val key = text(o, "key") ?: bad("key missing")
        val v = o.opt("value")
        val value = when {
            v == null || v == JSONObject.NULL -> ""
            v is String -> v.trim()
            else -> bad("value: a text")
        }
        if (value.length > MAX_SETUP_VALUE) bad("value: at most $MAX_SETUP_VALUE characters")
        return Triple(plugin, key, value)
    }

    // ---- clients (admin) --------------------------------------------------------------------------------------------

    fun clientName(o: JSONObject): String {
        known(o, "name")
        val n = text(o, "name") ?: bad("name: the client's name (1-$MAX_NAME characters)")
        if (n.length > MAX_NAME || n.any { it.isISOControl() }) bad("name: 1-$MAX_NAME characters, no control characters")
        return n
    }

    fun clientId(raw: String): String = raw.takeIf { CLIENT_ID.matches(it) } ?: bad("unknown client id")

    /** `POST /profiles/active` (I1): `{"id": "<account>"}`, one of `GET /profiles`. */
    fun profileId(raw: JSONObject): String {
        known(raw, "id")
        val id = raw.optString("id").trim()
        if (id.isEmpty() || id.length > 64 || !PROFILE_ID.matches(id)) bad("id: a profile's id from GET /api/v1/profiles")
        return id
    }
    private val PROFILE_ID = Regex("^[A-Za-z0-9_-]+$")

    // ---- requests (H2) -------------------------------------------------------------------------------------------------

    /** `POST /requests`, MCP `navi_request_media`: a title by [query] or by [tmdbId] with [kind]; a series' [seasons] (null: every missing one). */
    class RequestArgs(val query: String?, val kind: MediaKind?, val tmdbId: Int, val seasons: List<Int>?, val is4k: Boolean)

    const val MAX_SEASONS = 100

    fun request(o: JSONObject): RequestArgs {
        known(o, "query", "kind", "tmdbId", "seasons", "is4k")
        val query = text(o, "query")
        val kind = kind(o)
        val tmdb = int(o, "tmdbId")
        if ((query == null) == (tmdb == null)) bad("give one of query or tmdbId (with kind)")
        if (tmdb != null && tmdb <= 0) bad("tmdbId: a positive number (from GET /api/v1/requests or the title's page)")
        if (tmdb != null && kind == null) bad("tmdbId needs kind (movie or series)")
        val seasons = if (!o.has("seasons") || o.isNull("seasons")) null else {
            val a = o.opt("seasons") as? org.json.JSONArray ?: bad("seasons: a list of season numbers")
            if (a.length() == 0 || a.length() > MAX_SEASONS) bad("seasons: 1 to $MAX_SEASONS season numbers (leave it out for every missing one)")
            (0 until a.length()).map { i ->
                val v = a.opt(i)
                val n = (v as? Number)?.toDouble()?.takeIf { it == Math.floor(it) }?.toInt() ?: (v as? String)?.trim()?.toIntOrNull()
                if (n == null || n !in 1..999) bad("seasons: season numbers from 1")
                n
            }.distinct().sorted()
        }
        if (seasons != null && kind == MediaKind.MOVIE) bad("seasons: only for a series")
        return RequestArgs(query, kind, tmdb ?: 0, seasons, bool(o, "is4k") ?: false)
    }

    // ---- notifications (the bell, owner 2026-12-04) ---------------------------------------------------------------------

    /** `GET/DELETE /notifications`, MCP `navi_notifications`: [profile] null = the active one; [clear] the titles go. */
    class NotifyArgs(val profile: String?, val clear: Boolean)

    /** [raw]: the query (`?profile=`) or the MCP arguments ([mcp]: also `action` list or clear). */
    fun notifications(raw: JSONObject, mcp: Boolean = false): NotifyArgs {
        if (mcp) known(raw, "profile", "action") else known(raw, "profile")
        val profile = text(raw, "profile")
        if (profile != null && (profile.length > 64 || !PROFILE_ID.matches(profile))) bad("profile: a profile's id from GET /api/v1/profiles")
        val action = text(raw, "action") ?: "list"
        if (action != "list" && action != "clear") bad("action: list or clear")
        return NotifyArgs(profile, action == "clear")
    }

    // ---- values -----------------------------------------------------------------------------------------------------

    /** Unknown keys are refused (a typo must not pass as "nothing to change"). */
    private fun known(o: JSONObject, vararg keys: String) {
        for (k in o.keys()) if (k !in keys) bad("unknown argument '$k'; arguments: ${keys.joinToString()}")
    }

    /** A trimmed text of 1..[MAX_TEXT] characters, or null when absent (or empty). */
    private fun text(o: JSONObject, key: String): String? {
        if (!o.has(key) || o.isNull(key)) return null
        val v = o.opt(key) as? String ?: bad("$key: a text")
        val s = v.trim()
        if (s.length > MAX_TEXT) bad("$key: at most $MAX_TEXT characters")
        return s.ifEmpty { null }
    }

    private fun bool(o: JSONObject, key: String): Boolean? {
        if (!o.has(key) || o.isNull(key)) return null
        return when (val v = o.opt(key)) {
            is Boolean -> v
            is String -> when (v.trim().lowercase()) { "true" -> true; "false" -> false; else -> bad("$key: true or false") }
            else -> bad("$key: true or false")
        }
    }

    private fun long(o: JSONObject, key: String): Long? {
        if (!o.has(key) || o.isNull(key)) return null
        return when (val v = o.opt(key)) {
            is Int, is Long -> (v as Number).toLong()
            is Double -> v.takeIf { it == Math.floor(it) && !it.isInfinite() }?.toLong()
            is String -> v.trim().removePrefix("+").toLongOrNull()
            else -> null
        } ?: bad("$key: a whole number")
    }

    private fun int(o: JSONObject, key: String): Int? = long(o, key)?.let {
        if (it < Int.MIN_VALUE || it > Int.MAX_VALUE) bad("$key: out of range")
        it.toInt()
    }

    private fun number(o: JSONObject, key: String): Double? {
        if (!o.has(key) || o.isNull(key)) return null
        return when (val v = o.opt(key)) {
            is Number -> v.toDouble()
            is String -> v.trim().toDoubleOrNull()
            else -> null
        } ?: bad("$key: a number")
    }

    /** A track: an index (number or digits), a language code (2–3 letters) or, where [off] allows it, "off". */
    private fun track(o: JSONObject, key: String, off: Boolean): TrackArg? {
        if (!o.has(key) || o.isNull(key)) return null
        val hint = if (off) "a track index, a language code (de, en …) or off" else "a track index or a language code (de, en …)"
        return when (val v = o.opt(key)) {
            is Int, is Long -> (v as Number).toLong().takeIf { it in 0..999 }?.let { TrackArg.Index(it.toInt()) } ?: bad("$key: $hint")
            is String -> {
                val s = v.trim().lowercase()
                when {
                    s == "off" -> if (off) TrackArg.Off else bad("$key: $hint")
                    s.isNotEmpty() && s.all { it.isDigit() } && s.length <= 3 -> TrackArg.Index(s.toInt())
                    LANGUAGE.matches(s) -> TrackArg.Language(s)
                    else -> bad("$key: $hint")
                }
            }
            else -> bad("$key: $hint")
        }
    }

    /** "1.5", "1", "0.75". */
    fun fmt(v: Float): String = if (v == Math.floor(v.toDouble()).toFloat()) v.toInt().toString() else v.toString()

    private fun bad(msg: String): Nothing = throw ApiError(400, msg)
}
