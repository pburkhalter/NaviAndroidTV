package ch.pburkhalter.navitv.summary

import android.content.Context
import ch.pburkhalter.navitv.content.Console
import ch.pburkhalter.navitv.content.GamesRepo
import ch.pburkhalter.navitv.content.HomeBoard
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.HomeText
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.content.MusicEntry
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.content.MusicSource
import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.ui.pages.MediaText
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.WeatherCondition
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Sun
import ch.pburkhalter.navitv.data.WeatherArt
import ch.pburkhalter.navitv.host.UserActions
import ch.pburkhalter.navitv.util.TimeText
import java.util.Calendar

/**
 * The live summary of one destination behind Start's cards (docs/navigation.md → Start). It is made
 * from the content repositories ([MediaRepo], [MusicRepo], [GamesRepo], [HomeRepo]): their caches (no second request
 * for what a page asked already), their demo stand-ins (`ui.demo`) and their one rule per area. Asked on the main
 * thread; the repositories answer on the main thread.
 */
interface SummarySource {
    /** How often Start asks again while it is visible (ms). */
    val refreshMs: Long

    /**
     * Asks; [cb] on the main thread, possibly twice (what is known, then a fresh answer): the summary (null = nothing to
     * show: the card shows its title and subtitle), or [failed] true (offline: the card keeps what it shows).
     */
    fun load(cb: (summary: DestinationSummary?, failed: Boolean) -> Unit)

    /** A control of the card ([SummaryAction.id]); [say] gets a message for the person (main thread), if there is one. */
    fun perform(actionId: String, say: (String?) -> Unit) = say(null)

    /** While Start shows the card: changes pushed to [onChange] (main thread). Null = no pushes (the rhythm asks). */
    fun watch(onChange: () -> Unit): AutoCloseable? = null
}

object Summaries {
    /** The source of a Start entry, or null (the card shows its title and subtitle). Cheap: no network. */
    fun source(ctx: Context, key: String): SummarySource? {
        val app = ctx.applicationContext
        return when (key) {
            "watch" -> WatchSummary(app)
            "movies" -> SectionSummary(app, MediaKind.MOVIE)
            "series" -> SectionSummary(app, MediaKind.SERIES)
            "music" -> MusicSummary(app)
            "play" -> PlaySummary(app)
            "home" -> HomeSummary(app)
            "apps" -> AppsSummary(app)
            else -> null
        }
    }
}

/**
 * Ansehen: what to continue watching (artwork, episode, progress), from the library's "Weiterschauen" ([MediaRepo]), and
 * "Weiter ansehen ›" to resume it at once (the player without the "Fortsetzen ab …" question).
 */
class WatchSummary(private val ctx: Context) : SummarySource {
    // The resume list changes only after watching (MediaRepo drops it then); Start asks again when it is shown anyway,
    // and when the player's STOP reached the library after Start came back (the Menu key during playback).
    override val refreshMs = 5 * 60_000L

    override fun watch(onChange: () -> Unit): AutoCloseable = MediaRepo.listen(onChange)

    override fun load(cb: (DestinationSummary?, Boolean) -> Unit) {
        if (!MediaRepo.ready(ctx)) return cb(null, false)
        MediaRepo.continueWatching(ctx) { list ->
            list ?: return@continueWatching cb(null, true)
            val item = list.firstOrNull() ?: return@continueWatching cb(null, false)
            cb(DestinationSummary(
                status = t("start.card.watch.resume"),
                title = item.title,
                detail = item.subtitle,
                image = item.image(ImageKind.BACKDROP, 480),
                progress = item.progress,
                actions = listOf(SummaryAction(RESUME + item.id, t("start.card.watch.action"), "chevron_right")),
            ), false)
        }
    }

    companion object {
        /**
         * The resume button: [SummaryAction.id] = this + the item's id. Start plays it the pages' own way (its activity's
         * playMedia: Navi's player or the library's app); the summary only names it.
         */
        const val RESUME = "resume:"

        /** „Ansehen ›“: [SummaryAction.id] = this + the item's id; Start opens its details on the card's section. */
        const val DETAILS = "details:"
    }
}

/**
 * Filme or Serien as a card of their own (owner 2026-11-29, beside Ansehen's): Filme the film to continue („noch 42
 * Min.“ and its bar, „Weiterschauen ›“ resumes at once), else the newest film („Ansehen ›“ opens its details); Serien the
 * next episode of „Als Nächstes“ („S2 · F4 · Titel“, „Weiterschauen ›“), else the series with the newest episodes. The
 * picture is the item's backdrop. Für dich's own answers ([MediaRepo.continueRow], [MediaRepo.newest]).
 */
class SectionSummary(private val ctx: Context, private val kind: MediaKind) : SummarySource {
    override val refreshMs = 5 * 60_000L

    override fun watch(onChange: () -> Unit): AutoCloseable = MediaRepo.listen(onChange)

    override fun load(cb: (DestinationSummary?, Boolean) -> Unit) {
        if (!MediaRepo.ready(ctx)) return cb(null, false)
        val series = kind == MediaKind.SERIES
        MediaRepo.continueRow(ctx, kind) { cont ->
            val next = cont?.firstOrNull()
            if (next != null) return@continueRow cb(DestinationSummary(
                status = t(if (series) "start.card.series.next" else "start.card.movies.resume"),
                title = if (series) next.seriesName ?: next.title else next.title,
                detail = if (series) MediaText.episodeLine(next) else MediaText.left(next),
                image = next.image(ImageKind.BACKDROP, 480),
                progress = if (next.progress in 0.01f..0.95f) next.progress else -1f,
                actions = listOf(SummaryAction(WatchSummary.RESUME + next.id, t("start.card.section.resume"), "chevron_right")),
            ), false)
            MediaRepo.newest(ctx, kind) { list ->
                // Neither answered (the library is down): the card keeps what it shows.
                list ?: return@newest cb(null, cont == null)
                val item = list.firstOrNull() ?: return@newest cb(null, false)
                cb(DestinationSummary(
                    status = t(if (series) "start.card.series.new" else "start.card.movies.new"),
                    title = item.title,
                    detail = item.subtitle,
                    image = item.image(ImageKind.BACKDROP, 480),
                    actions = listOf(SummaryAction(WatchSummary.DETAILS + item.id, t("start.card.section.open"), "chevron_right")),
                ), false)
            }
        }
    }
}

/**
 * Musik: what plays (album cover, title, artist, prev / play-pause / next), else what played last; over every ready
 * music service by [MusicRepo]'s rule (the first that plays, else the first that has something).
 */
class MusicSummary(private val ctx: Context, private val highResolution: Boolean = false) : SummarySource {
    // The Musik page asks every 5 s while visible; Start is calmer.
    override val refreshMs = 10_000L
    private var recent: MusicEntry? = null
    private var playing = false
    /** The service the card shows (its controls go there). */
    private var shown: MusicSource? = null

    override fun load(cb: (DestinationSummary?, Boolean) -> Unit) {
        if (!MusicRepo.ready(ctx)) return cb(null, false)
        MusicRepo.glance(ctx) { g ->
            // Nobody answered (offline): the card keeps what it shows.
            g ?: return@glance cb(null, true)
            val n = g.now
            if (n != null) {
                val np = n.np
                recent = null
                shown = n.service
                playing = np.playing
                return@glance cb(DestinationSummary(
                    status = t("start.card.music.album"),
                    title = np.title,
                    detail = if (np.playing) np.artist else t("start.card.music.paused", np.artist),
                    image = (if (highResolution) np.largeImageUrl else null) ?: np.imageUrl, imageShape = ArtShape.ALBUM,
                    progress = if (np.durationMs > 0) (np.progressMs.toFloat() / np.durationMs).coerceIn(0f, 1f) else -1f,
                    actions = controls(np.playing),
                ), false)
            }
            playing = false
            recent = g.last
            shown = g.last?.service
            val item = g.last?.item ?: return@glance cb(null, false)
            cb(DestinationSummary(
                status = t("start.card.music.last"), title = item.title, detail = item.subtitle,
                image = (if (highResolution) item.largeImageUrl else null) ?: item.imageUrl, imageShape = ArtShape.ALBUM, actions = controls(false),
            ), false)
        }
    }

    override fun perform(actionId: String, say: (String?) -> Unit) {
        val done: (String?) -> Unit = { err -> say(err?.ifEmpty { t("common.error") }) }
        val r = recent
        // Nothing active on any device: "play" starts the last played track (on the box) instead of a dead toggle.
        val c = MusicControl.of(actionId) ?: return say(null)
        if (c == MusicControl.TOGGLE && r != null && !playing) MusicRepo.play(r, done)
        else (shown ?: MusicRepo.sources(ctx).firstOrNull())?.let { MusicRepo.control(it, c, done) } ?: say(null)
    }

    companion object {
        fun controls(playing: Boolean) = listOf(
            SummaryAction(MusicControl.PREVIOUS.id, t("music.previous"), "skip_previous"),
            SummaryAction(MusicControl.TOGGLE.id, t("music.play_pause"), if (playing) "pause" else "play_fill"),
            SummaryAction(MusicControl.NEXT.id, t("music.next"), "skip_next"),
        )
    }
}

/**
 * Spielen: the console that matters now (the one online, else the one of the last played game, else the first) with
 * its card art, and "›" to put it on the TV ([GamesRepo]: the same consoles and game data as the Spielen pages).
 */
class PlaySummary(private val ctx: Context, private val fullscreen: Boolean = false) : SummarySource {
    // GamesRepo asks the game accounts at most every 5 minutes for every page and card together.
    override val refreshMs = 5 * 60_000L

    override fun load(cb: (DestinationSummary?, Boolean) -> Unit) = GamesRepo.consoles(ctx) { list -> cb(summary(list), false) }

    private fun summary(consoles: List<Console>): DestinationSummary? {
        if (consoles.isEmpty()) return null
        val online = consoles.firstOrNull { it.online }
        val last = consoles.mapNotNull { c -> c.recent.firstOrNull()?.let { c to it } }.maxByOrNull { it.second.lastPlayed ?: 0 }
        val c = online ?: last?.first ?: consoles.first()
        val game = c.playing?.takeIf { online === c }
        val played = last?.second?.takeIf { last.first === c }
        return DestinationSummary(
            status = t("start.card.play.ready"),
            title = when {
                fullscreen -> c.name
                online === c -> t("start.card.play.online", c.short)
                played != null -> played.name
                else -> c.name
            },
            detail = when {
                fullscreen -> game?.name ?: c.sourceRef.substringAfter(':')
                game != null -> t("start.card.play.playing", game.name)
                online === c && played != null -> t("start.card.play.last_game", played.name)
                played?.lastPlayed != null -> t("start.card.play.last_played", TimeText.ago(played.lastPlayed ?: 0L))
                c.sourceRef.isEmpty() -> t("start.card.play.not_detected")
                else -> c.sourceRef.substringAfter(':')
            },
            // Full screen the whole 1920 picture, on a card the small one.
            image = if (fullscreen) GamesRepo.wallUrl(ctx, c.id) else GamesRepo.artUrl(ctx, c.id),
            // The console stands at the right of its art (art/sources): a narrow card keeps that side.
            imageAlignX = 1f,
            actions = listOf(SummaryAction("start:${c.id}", t("start.card.play.action"), "chevron_right")),
        )
    }

    override fun perform(actionId: String, say: (String?) -> Unit) {
        val c = GamesRepo.console(ctx, actionId.removePrefix("start:")) ?: return say(null)
        UserActions.startConsole(c, leave = null) { err -> say(err?.ifEmpty { null }) }
    }
}

/**
 * Zuhause: the weather (config `home.weather`, else the home's first weather entity, [HomeRepo.weather]: its picture for
 * the condition by day or night ([WeatherArt], night by the home's own word or Navi's sun at config `location`), the
 * temperature, the place and the condition in the plugin's words) and two mini tiles, the first two favourites (config
 * `home.favorites`) with their live values; OK opens their control page ([SummaryAction.opens], id [OPEN] + entity: the
 * Start page opens it, nothing is switched here). Without favourites one wide button „Favoriten wählen ›“ ([PICK]: the
 * Start page opens Zuhause's favourites page), with or without a weather (owner 2026-11-28: every live card has its
 * action row). States from [HomeRepo], pushed while the card shows.
 *
 * [fullscreen] (the full-screen Start's last slide, owner 2026-12-05): „Zuhause“ over the temperature, the place and the
 * condition below, the weather picture or else Zuhause's own art as the backdrop; the favourites as buttons with their
 * device kind's sign ([KIND] + [DeviceKind] name in [SummaryAction.icon]) and the value in their label's [SummaryAction.state].
 */
class HomeSummary(
    private val ctx: Context,
    private val featureScene: Boolean = false,
    private val fullscreen: Boolean = false,
) : SummarySource {
    private var featured: HomeRepo.Scene? = null
    // Changes are pushed ([watch]); the rhythm is only a fallback for a home without push.
    override val refreshMs = 10 * 60_000L

    /** The favourites the mini tiles show. */
    private fun favs(): List<String> = HomeRepo.favorites(ctx).take(2)

    /** What the card shows: the weather (when known) and the favourites. */
    private fun ids(): List<String> = (listOfNotNull(HomeRepo.weather(ctx)) + favs()).distinct()

    override fun watch(onChange: () -> Unit): AutoCloseable? {
        if (!HomeRepo.ready(ctx)) return null
        val states = HomeRepo.watch(ctx, ids()) { onChange() }
        // A new own weather picture (the phone page while Start shows) is a change too.
        val art = WeatherArt.listen(onChange)
        return AutoCloseable { states.close(); art.close() }
    }

    override fun load(cb: (DestinationSummary?, Boolean) -> Unit) {
        if (!HomeRepo.ready(ctx)) return cb(null, false)
        if (featureScene) {
            HomeRepo.scenes(ctx, null) { found ->
                val allowed = found.orEmpty().filterNot { it.id in Config.get(ctx).hiddenHomeItems(Config.HomeShelf.SCENES) }
                val scene = allowed.firstOrNull { it.id in favs() } ?: allowed.firstOrNull()
                featured = scene
                if (scene == null) weather(cb) else cb(DestinationSummary(
                    status = t("home.scene"), title = scene.name, detail = t("home.scene"),
                    image = "asset:designs/clear/living-room.jpg",
                    actions = listOf(SummaryAction(SCENE + scene.id, t("start.card.home.start_scene"), "play_fill")),
                ), false)
            }
        } else weather(cb)
    }

    private fun weather(cb: (DestinationSummary?, Boolean) -> Unit) {
        // Which entity is the weather may have to be asked first (none chosen: the home's first one).
        HomeRepo.weather(ctx) {
            val ids = ids()
            if (ids.isEmpty()) return@weather cb(summary(), false)
            // Pushed states are in HomeRepo's cache; those not known yet are asked once.
            val missing = ids.filter { HomeRepo.state(it) == null }
            if (missing.isEmpty()) return@weather cb(summary(), false)
            HomeRepo.fetch(ctx, missing) { r, _ -> if (r == null) cb(null, true) else cb(summary(), false) }
        }
    }

    private fun summary(): DestinationSummary {
        val favs = favs()
        // An unreachable weather shows like none (Zuhause's own art, no lines).
        val w = HomeRepo.weather(ctx)?.let { HomeRepo.state(it) }?.takeIf { it.available && it.kind == DeviceKind.WEATHER }
        val unavailable = favs.count { HomeRepo.state(it)?.available == false }
        val cfg = Config.get(ctx)
        val place = cfg.locationName
        // The temperature is the main line; the condition comes in the home plugin's own words (not cut out of its display).
        val condition = w?.weatherText.orEmpty().replaceFirstChar { it.titlecase(I18n.locale) }
        val image = w?.let { s ->
            val night = s.weatherNight || Sun.isNight(Calendar.getInstance(), cfg.locationLat, cfg.locationLon)
            WeatherArt.url(WeatherArt.id(s.weather ?: WeatherCondition.CLOUDY, night))
        }
        if (fullscreen) return slide(w, favs, unavailable, place, condition, image)
        return DestinationSummary(
            // The place goes with the weather; without one the card says how the home is (with nothing to show: the
            // Start subtitle).
            status = when {
                unavailable > 0 -> t("start.card.home.attention")
                w != null && place.isNotEmpty() -> place
                w == null && favs.isEmpty() -> ""
                else -> t("start.card.home.balance")
            },
            title = w?.value.orEmpty(),
            detail = listOf(place.takeIf { w != null }.orEmpty(), condition).filter { it.isNotEmpty() }.joinToString(" · "),
            image = image,
            actions = if (favs.isEmpty()) listOf(SummaryAction(PICK, t("start.card.home.pick_favorites"), "chevron_right"))
            else favs.map { id ->
                val s = HomeRepo.state(id)
                // A scene (no state of its own in most homes) reads its name and "Szene", a chosen one by its label whatever
                // state its entity has (a switch used as „Gute Nacht“); a device its live value ("75 %").
                val scene = HomeRepo.chosenScene(ctx, id)
                if (scene != null || s == null || s.kind == DeviceKind.SCENE || s.kind == DeviceKind.SCRIPT)
                    SummaryAction(OPEN + id, scene?.name ?: HomeRepo.name(id), "", t("home.scene"), false, tile = true, opens = true)
                else SummaryAction(OPEN + id, HomeRepo.name(id), "", if (!s.available) t("home.offline") else HomeText.value(s),
                    HomeBoard.isOn(s), tile = true, opens = true)
            },
        )
    }

    /**
     * The full-screen slide: the temperature as its title (without a weather „Zuhause in Balance“, or „Zuhause“ when
     * something is unreachable or nothing is chosen), the favourites' buttons (a scene by its name, a device by its name
     * and live value) or „Favoriten wählen ›“; the same ids as the live card's.
     */
    private fun slide(w: EntityState?, favs: List<String>, unavailable: Int, place: String, condition: String, image: String?): DestinationSummary {
        val temperature = w?.value?.takeIf { it.isNotEmpty() }
        return DestinationSummary(
            status = when {
                unavailable > 0 -> t("start.card.home.attention")
                temperature == null && favs.isEmpty() -> ""
                else -> t("nav.home")
            },
            title = temperature ?: if (favs.isEmpty() || unavailable > 0) t("nav.home") else t("start.card.home.balance"),
            detail = when {
                w != null -> listOf(place, condition).filter { it.isNotEmpty() }.joinToString(" · ")
                favs.isEmpty() -> t("nav.home.start")
                else -> ""
            },
            image = image ?: "asset:designs/clear/living-room.jpg",
            actions = if (favs.isEmpty()) listOf(SummaryAction(PICK, t("start.card.home.pick_favorites"), "open"))
            else favs.map { id ->
                val s = HomeRepo.state(id)
                val scene = HomeRepo.chosenScene(ctx, id)
                if (scene != null || s == null || s.kind == DeviceKind.SCENE || s.kind == DeviceKind.SCRIPT)
                    SummaryAction(OPEN + id, scene?.name ?: HomeRepo.name(id), KIND + DeviceKind.SCENE.name, opens = true)
                else SummaryAction(OPEN + id, HomeRepo.name(id), KIND + s.kind.name,
                    if (!s.available) t("home.offline") else HomeText.value(s), HomeBoard.isOn(s), opens = true)
            },
        )
    }

    /** A favourite and „Favoriten wählen ›“ open (the Start page does that); nothing to switch here. */
    override fun perform(actionId: String, say: (String?) -> Unit) {
        val scene = featured?.takeIf { actionId == SCENE + it.id } ?: return say(null)
        HomeRepo.activate(ctx, scene) { error -> say(error ?: t("home.scene_done", scene.name)) }
    }

    companion object {
        private const val SCENE = "scene-start:"
        /** A favourite's mini tile: [SummaryAction.id] = this + its entity id. */
        const val OPEN = "open:"
        /** „Favoriten wählen ›“ (no favourites yet): Zuhause's favourites page. */
        const val PICK = "pick-favorites"
        /** The full-screen slide's favourite buttons: [SummaryAction.icon] = this + the [DeviceKind]'s name. */
        const val KIND = "kind:"

        /** The device kind of a [KIND] icon (an unknown one: [DeviceKind.OTHER]). */
        fun kindOf(icon: String): DeviceKind =
            DeviceKind.entries.firstOrNull { KIND + it.name == icon } ?: DeviceKind.OTHER
    }
}
