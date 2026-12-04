package ch.pburkhalter.navitv.api

import android.app.Instrumentation
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import ch.pburkhalter.navitv.BuildConfig
import ch.pburkhalter.navitv.MainActivity
import ch.pburkhalter.navitv.content.AppsRepo
import ch.pburkhalter.navitv.content.GamesRepo
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.SpeakerVolume
import ch.pburkhalter.navitv.content.LiveTvRepo
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.content.ProfilePreferences
import ch.pburkhalter.navitv.content.Profiles
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.content.SearchRepo
import ch.pburkhalter.navitv.host.OmniContent
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.TvState
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.player.Player
import ch.pburkhalter.navitv.player.PlayerActivity
import ch.pburkhalter.navitv.player.PlayerRemote
import ch.pburkhalter.navitv.settings.SettingsModel
import ch.pburkhalter.navitv.system.TvControl
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeoutException
import ch.pburkhalter.navitv.data.AppEntry
import ch.pburkhalter.navitv.fairy.OverlayFairy
import ch.pburkhalter.navitv.data.Apps
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.WeatherArt
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.nav.Routes
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.system.TvRouting
import ch.pburkhalter.navitv.host.UserActions
import org.json.JSONArray
import org.json.JSONObject

/**
 * What the launcher can do, shared by the REST API and the MCP tools. Data and actions of the pages' areas (home,
 * music, games, live TV, media) go through the same `content/` repositories as the pages (their blocking variants), so
 * the API shares their caches and optimistic changes; plugin status and setup, TV keys and sources use [PluginRegistry]
 * and [TvRouting]. All calls block; run them off the main thread.
 *
 * Messages and errors are English (agents and scripts read them). Fields that a remote frontend shows on screen
 * (plugin status, tile states, hints) come from the plugins in the box's UI language.
 */
class Actions(private val app: Context) {

    class ActionError(msg: String) : Exception(msg)

    /**
     * Where navigate can go: every destination of the navigation model (pages and Ansehen's sections such as "series",
     * docs/navigation.md) and the subpage "phone"; plus `setup:<plugin>`.
     */
    val screens: List<String> = Nav.keys + listOf("phone")

    /** The settings' categories (`navigate` with screen settings). */
    val categories: List<String> = SettingsModel.IDS

    /**
     * [block] on the main thread (≤ 3 s, [Bg.onMain]); what it throws comes through as itself (an [ApiError] keeps its
     * status), a main thread that does not answer in time is 503.
     */
    internal fun <T> ui(block: () -> T): T = try { Bg.onMain(block) } catch (e: ExecutionException) {
        throw e.cause ?: e
    } catch (e: TimeoutException) {
        throw ApiError(503, "Navi is busy; try again in a moment.")
    }

    /** [text] without any stored secret (a service's error may echo the token it was sent). */
    fun scrub(text: String): String = ch.pburkhalter.navitv.data.Secrets.scrub(app, text)

    fun state(): JSONObject {
        val tv = TvControl.state(maxAgeMs = 5000, waitMs = 1500)
        val ui = ui {
            val a = MainActivity.live
            JSONObject()
                .put("visible", a?.isVisible == true)
                .put("screen", a?.current?.key ?: JSONObject.NULL)
                .put("focused", a?.root?.findFocus()?.contentDescription?.toString() ?: JSONObject.NULL)
                .put("player", PlayerActivity.live?.remote?.state(short = true) ?: JSONObject().put("active", false))
        }
        val plugins = JSONObject()
        for (p in PluginRegistry.all()) {
            val st = p.status()
            plugins.put(p.id, JSONObject().put("name", p.name).put("ready", st.ready).put("status", st.text))
        }
        return ui.put("tv", tvJson(tv)).put("version", BuildConfig.VERSION_NAME).put("plugins", plugins)
    }

    /** Brings Navi to the front on [screen] (MainActivity also puts the TV onto the box via HDMI-CEC); [extras] for the page. */
    fun open(screen: String, extras: Intent.() -> Unit = {}): String {
        val s = screen.lowercase()
        val setup = (Routes.parse(s) as? Routes.Route.Setup)?.let { PluginRegistry.get(it.pluginId)?.hasSetup } == true
        if (s !in screens && !setup) throw ActionError("Unknown screen '$screen'. Possible: ${screens.joinToString()}, setup:<plugin>")
        Nav.get(s)?.let { d -> if (!Nav.available(d, Config.get(app))) throw ActionError("'$s' is not available on this box (no plugin for it, or hidden).") }
        app.startActivity(
            MainActivity.internal(app).putExtra(MainActivity.EXTRA_SCREEN, s).apply(extras)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        return "Navi shows '$s'."
    }

    /**
     * `POST /navigate` (docs/api.md → Navigation): a screen (with a view of its page or a settings category), a library
     * item's details page, Back like the remote, or Start like the Menu key.
     */
    internal fun navigate(a: NavigateArgs): String {
        if (a.back) { keys(listOf(RemoteKey("back", KeyEvent.KEYCODE_BACK))); return "Back." }
        if (a.home) { menuKey(); return "Navi shows Start." }
        a.itemId?.let { id ->
            if (a.screen == Routes.OMNI) return omni(OmniArgs(null, null, id, false)).getString("message")
            readyLibrary()
            val item = details(id)?.item ?: throw ApiError(404, t("api.play.unknown_item"))
            open(Nav.WATCH) { putExtra(MainActivity.EXTRA_ITEM, id) }
            return "Navi shows the details of '${item.title}'."
        }
        val screen = a.screen ?: Nav.START
        val view = a.view
        if (view != null && (screen == "movies" || screen == "series")) {
            // The library's look (as its Darstellung panel keeps it); its Alle overview opens in it.
            ui { ProfilePreferences.selectView(app, screen, view) }
        }
        return open(screen) {
            view?.let { putExtra(MainActivity.EXTRA_VIEW, it) }
            a.category?.let { putExtra(MainActivity.EXTRA_CATEGORY, it) }
        }
    }

    /**
     * Navi to Start with nothing selected, like the Menu key (the player, if any, ends: Navi comes to the front). Also
     * from the setup wizard, which keeps the Menu key itself for its key test: the answer says Start, so Start it is.
     */
    private fun menuKey() {
        app.startActivity(Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_HOME, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    /** Setup steps of every plugin (same as the phone page), for agents. */
    fun setupList(): JSONArray = JSONArray().apply {
        for (p in PluginRegistry.all()) {
            val steps = try { p.phoneSteps() } catch (e: Exception) { Log.w(HttpServer.TAG, "${p.id}: phone steps failed: ${e.message}"); emptyList() }
            if (steps.isEmpty()) continue
            val st = p.status()
            put(JSONObject().put("plugin", p.id).put("name", p.name).put("ready", st.ready).put("status", st.text).put("steps", JSONArray().apply {
                for (s in steps) put(when (s) {
                    is ch.pburkhalter.navitv.core.PhoneStep.Text -> JSONObject().put("type", "text").put("text", s.text)
                    is ch.pburkhalter.navitv.core.PhoneStep.Link -> JSONObject().put("type", "link").put("label", s.label).put("url", s.url)
                    is ch.pburkhalter.navitv.core.PhoneStep.Copy -> JSONObject().put("type", "copy").put("label", s.label).put("value", s.value)
                    is ch.pburkhalter.navitv.core.PhoneStep.Input -> JSONObject().put("type", "input").put("key", s.key).put("label", s.label).put("secret", s.secret).put("hint", s.hint)
                    is ch.pburkhalter.navitv.core.PhoneStep.Done -> JSONObject().put("type", "done").put("text", s.text)
                    is ch.pburkhalter.navitv.core.PhoneStep.Action -> JSONObject().put("type", "action").put("key", s.key).put("label", s.label)
                })
            }))
        }
    }

    /**
     * `navi_setup_input`: a key of [plugin]'s setup, as on the phone page. Secrets, addresses and protected keys only with
     * the [admin] token ([Access.setupInputRefusal]); a paired client sets the rest.
     */
    internal fun setupInput(plugin: String, key: String, value: String, admin: Boolean): String {
        val p = PluginRegistry.get(plugin) ?: throw ActionError("Unknown service '$plugin'.")
        val (offered, guarded) = PluginRegistry.setupKeys(p)
        Access.setupInputRefusal(admin, p.id, key, offered, guarded)?.let { throw it }
        val err = PluginRegistry.applyInput(p, key, value)
        if (err != null) throw ActionError(err)
        return "${p.name}: saved (${p.status().text})."
    }

    /** Brings Navi to the front with the pairing request [id] (case-sensitive, so not through [open]). */
    fun openPairing(id: String) {
        app.startActivity(
            MainActivity.internal(app).putExtra(MainActivity.EXTRA_SCREEN, Routes.pair(id))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    private fun apps(): List<AppEntry> = Apps.allBlocking(app)

    /**
     * The installed apps: the Apps page's first, in its order (`page`: true), then its hidden ones (`hidden`: true), then
     * the other launchable ones (phone launcher entries).
     */
    fun listApps(): JSONArray = JSONArray().apply {
        val lists = AppsRepo.loadBlocking(app)
        val seen = HashSet<String>()
        for (a in lists.shown) if (seen.add(a.pkg)) put(JSONObject().put("package", a.pkg).put("label", a.label).put("page", true))
        for (a in lists.hidden) if (seen.add(a.pkg)) put(JSONObject().put("package", a.pkg).put("label", a.label).put("page", false).put("hidden", true))
        for (e in apps()) if (seen.add(e.ref.pkg)) put(JSONObject().put("package", e.ref.pkg).put("label", e.label).put("page", false))
    }

    /** Finds an app by package, exact label or label substring (case-insensitive); the Apps page's names first („Live-TV“). */
    private fun findApp(query: String): AppEntry? {
        val q = query.trim().lowercase()
        val all = AppsRepo.loadBlocking(app).let { l -> (l.shown + l.hidden).map { it.entry } } + apps()
        return all.firstOrNull { it.ref.pkg.lowercase() == q }
            ?: all.firstOrNull { it.label.lowercase() == q }
            ?: all.firstOrNull { it.label.lowercase().contains(q) }
    }

    /** [query] (non-empty, [ApiArgs.launch]): a package, a label or a part of one. */
    fun launchApp(query: String): String {
        val e = findApp(query) ?: throw ActionError("No app '$query' found.")
        // The operator's TV app: live TV on the last channel (TV on the box first), like its tile on Watch.
        val live = try { UserActions.launchAppBlocking(app, e.ref) } catch (x: IllegalStateException) { throw ActionError("${e.label} could not be started.") }
        return if (live) "${e.label}: live TV." else "${e.label} started."
    }

    /**
     * Brings "box", a source, or a plain input (HDMI1..4, TV) onto the TV through local source plugins. [target]
     * (non-empty, [ApiArgs.tvSource]) is a source's id, name or short name, else a part of its name (3 letters or more:
     * a voice assistant says "PlayStation" for "PlayStation 5"); the same rule as the Tizen app.
     */
    fun tvSource(target: String): String {
        val t = target.trim().lowercase()
        // Names people use for the box (incl. the German "Kabelbox"; agents pass on what they hear). The box is live TV.
        if (t in BOX_NAMES) {
            TvRouting.showBox(app)
            return "The TV shows the TV box."
        }
        val cfg = Config.get(app)
        val c = cfg.sources.firstOrNull { it.id == t || it.name.lowercase() == t || it.short.lowercase() == t }
            ?: t.takeIf { it.length >= 3 }?.let { q -> cfg.sources.firstOrNull { it.name.lowercase().contains(q) } }
        // Its wake device first (config `sources[].wake`), like a console started from Spielen; also while its input is unknown.
        if (c != null && c.wake.isNotEmpty()) HomeRepo.wakeBlocking(c.wake)
        val ref = c?.source?.ifEmpty { null }
            ?: Regex("^(hdmi\\s*[1-4]|tv)$").find(t)?.let { m -> PluginRegistry.tv()?.let { "${it.id}:" + m.value.replace(" ", "").uppercase() } }
            ?: if (c != null) throw ActionError("${c.name}: ${c.hint}") else
                throw ActionError("No source '$target'. Possible: box, ${cfg.sources.filter { it.enabled }.joinToString { it.id }}, HDMI1-4, TV")
        if (!UserActions.showSourceBlocking(ref) { MainActivity.live }) throw ActionError("No plugin for '$ref'.")
        return "The TV shows ${c?.name ?: ref.substringAfter(':')}."
    }

    /** [keys]: the TV's own key names, checked by [ApiArgs.tvKeys]. */
    fun tvKeys(keys: List<String>): String {
        val tv = PluginRegistry.tv() ?: throw ActionError("No TV plugin active.")
        if (!tv.status().ready) throw ActionError("${tv.name}: ${tv.status().text}")
        tv.keys(*keys.toTypedArray())
        return "Keys sent: ${keys.joinToString()}"
    }

    // ---- media and the player (docs/api.md → Playback, Player) ------------------------------------------------------

    /** The media library in use when it is set up; 409 otherwise. */
    private fun readyLibrary(): MediaLibrary {
        val lib = MediaRepo.library(app) ?: throw ApiError(409, "No media library is set up.")
        if (!lib.status().ready) throw ApiError(409, "${lib.name}: ${lib.status().text}")
        return lib
    }

    /**
     * `POST /play`: finds what to play (a search's first hit, an item, the first "Weiterschauen" item, a series' next-up
     * episode; a series found by search or id plays its next-up episode) and plays it in Navi's player, at the saved
     * position without the resume question unless [PlayArgs.fromStart]. What is not found is a 404 in the box's UI
     * language (a voice assistant may say it). Answers `{ok, title, itemId, message}`.
     */
    internal fun play(a: PlayArgs): JSONObject {
        readyLibrary()
        var item: MediaItem = when (val tg = a.target) {
            is PlayTarget.Query -> MediaRepo.searchBlocking(app, tg.text, 1)?.firstOrNull() ?: throw ApiError(404, t("api.play.not_found", tg.text))
            is PlayTarget.Item -> details(tg.id)?.item ?: throw ApiError(404, t("api.play.unknown_item"))
            PlayTarget.Continue -> MediaRepo.continueBlocking(app, 1)?.firstOrNull() ?: throw ApiError(404, t("api.play.no_continue"))
            is PlayTarget.SeriesNext -> {
                val hits = MediaRepo.searchBlocking(app, tg.series, 10).orEmpty().filter { it.kind == MediaKind.SERIES }
                hits.firstOrNull { it.title.equals(tg.series, ignoreCase = true) } ?: hits.firstOrNull()
                    ?: throw ApiError(404, t("api.play.no_series", tg.series))
            }
        }
        // A series does not play itself: its next-up episode does.
        if (item.kind == MediaKind.SERIES) item = MediaRepo.nextUpBlocking(app, item.id) ?: throw ApiError(404, t("api.play.no_next", item.title))
        val start = if (a.fromStart) 0L else Player.RESUME
        try {
            UserActions.playMedia(app, item.id, a.autoPlay, start, PlayerRemote.extra(a.audio), PlayerRemote.extra(a.subtitle),
                play = { id, ms, audio, subtitle -> MainActivity.playIntent(app, id, ms, audio, subtitle) }) { MainActivity.live }
        } catch (e: ActivityNotFoundException) {
            throw ApiError(409, "Navi is not running and the library's app is missing.")
        }
        val title = titleOf(item)
        return JSONObject().put("ok", true).put("title", title).put("itemId", item.id)
            .put("message", if (a.autoPlay) "Playing '$title'." else "Details of '$title' in the library's app.")
    }

    /** Resolves explicit foreground commands before leaving the current screen. */
    internal fun omni(a: OmniArgs): JSONObject {
        if (a.kind == "music") {
            if (!MusicRepo.ready(app)) throw ApiError(409, "No music service is ready.")
            val query = requireNotNull(a.query)
            val hits = SearchRepo.musicBlocking(app, query)
            val tracks = hits.filter { it.item.kind == MusicKind.TRACK }
            val words = query.split(Regex("\\s+"))
            val entry = tracks.firstOrNull { it.item.title.equals(query, ignoreCase = true) }
                ?: hits.firstOrNull { it.item.title.equals(query, ignoreCase = true) }
                ?: tracks.firstOrNull { hit ->
                    words.all { word -> hit.item.title.contains(word, true) || hit.item.subtitle.contains(word, true) }
                }
                ?: tracks.firstOrNull() ?: hits.firstOrNull()
                ?: throw ApiError(404, t("api.play.not_found", query))
            MainActivity.showOmni(app, OmniContent.Audio(entry, a.play))
            return JSONObject().put("ok", true).put("title", entry.item.title)
                .put("message", if (a.play) "Opening the music player." else "Navi shows '${entry.item.title}' in Omni.")
        }
        readyLibrary()
        val accepted = when (a.kind) {
            "movie" -> setOf(MediaKind.MOVIE)
            "series" -> setOf(MediaKind.SERIES, MediaKind.EPISODE)
            else -> setOf(MediaKind.MOVIE, MediaKind.SERIES, MediaKind.EPISODE)
        }
        val id = a.itemId ?: run {
            val query = requireNotNull(a.query)
            val hits = MediaRepo.searchBlocking(app, query, 25).orEmpty().filter { it.kind in accepted }
            (hits.firstOrNull { it.title.equals(query, ignoreCase = true) } ?: hits.firstOrNull())?.id
                ?: throw ApiError(404, t("api.play.not_found", query))
        }
        val detail = details(id)?.takeIf { it.item.kind in accepted } ?: throw ApiError(404, t("api.play.unknown_item"))
        val item = detail.item
        val episode = when (item.kind) {
            MediaKind.SERIES -> MediaRepo.episodeForOmni(app, detail)
            MediaKind.EPISODE -> item
            else -> null
        }
        if (a.play) {
            val playableId = if (item.kind != MediaKind.SERIES) id
                else episode?.id ?: throw ApiError(404, t("api.play.no_next", item.title))
            return play(PlayArgs(PlayTarget.Item(playableId), fromStart = false, audio = null, subtitle = null, autoPlay = true))
        }
        MainActivity.showOmni(app, OmniContent.Video(detail, episode))
        return JSONObject().put("ok", true).put("title", item.title).put("itemId", id)
            .put("message", "Navi shows '${item.title}' in Omni.")
    }

    /** "Slow Horses S2E3 · Name" for an episode, else the title. */
    private fun titleOf(i: MediaItem): String {
        val series = i.seriesName
        if (i.kind != MediaKind.EPISODE || series.isNullOrEmpty()) return i.title
        val num = if (i.seasonNumber > 0 && i.episodeNumber > 0) " S${i.seasonNumber}E${i.episodeNumber}" else ""
        return "$series$num · ${i.name}"
    }

    /** `GET /player`: the player's state, or `{"active":false}` when none plays. */
    fun playerState(): JSONObject = ui { PlayerActivity.live?.remote?.state() } ?: JSONObject().put("active", false)

    /** `POST /player`: 409 when no player plays (or it cannot now), 404 for a track it does not have. */
    internal fun playerControl(c: PlayerCommand): String =
        ui { PlayerActivity.live?.remote?.run(c) } ?: throw ApiError(409, "No video plays in Navi's player.")

    // ---- the library for agents (docs/api.md → Library): read only, through MediaRepo (the pages' cache, the demo) ----

    /**
     * `GET /library`: a page of titles by the agent's filters ([LibraryArgs.mediaQuery]); a genre by its id or name, found
     * in the genre list (404 in the box's UI language when there is none of that name).
     */
    internal fun library(a: LibraryArgs): JSONObject {
        readyLibrary()
        val genre = a.genre?.let { g -> ApiArgs.genreOf(g, genreList(a.kind)) ?: throw ApiError(404, t("api.library.no_genre", g)) }
        val page = MediaRepo.pageBlocking(app, a.mediaQuery(genre?.id)) ?: throw noAnswer()
        return LibraryJson.page(page)
    }

    /** `GET /library/genres`: [kind]'s genres; null = those of movies and series, each name once. */
    internal fun libraryGenres(kind: MediaKind?): JSONObject {
        readyLibrary()
        return LibraryJson.genres(genreList(kind))
    }

    /** The pages' own genre lists (one per kind, so the cache serves both). */
    private fun genreList(kind: MediaKind?): List<Genre> {
        fun of(k: MediaKind) = MediaRepo.genresBlocking(app, k) ?: throw noAnswer()
        return if (kind != null) of(kind) else ApiArgs.genreUnion(of(MediaKind.MOVIE), of(MediaKind.SERIES))
    }

    /** `GET /library/continue`: the "Weiterschauen" list, up to [limit] items. */
    internal fun continueWatching(limit: Int): JSONArray {
        readyLibrary()
        return LibraryJson.continueList(MediaRepo.continueBlocking(app, limit) ?: throw noAnswer())
    }

    /** `GET /library/item/<id>`: an item's details; a series with its seasons and next-up episode. 404 when unknown. */
    internal fun libraryItem(id: String): JSONObject {
        readyLibrary()
        val d = details(id) ?: throw ApiError(404, t("api.play.unknown_item"))
        val next = if (d.item.kind == MediaKind.SERIES) MediaRepo.nextUpBlocking(app, d.item.id) else null
        return LibraryJson.details(d, next)
    }

    /**
     * `POST /library/item/<id>/played`: marks the item watched or not (a series or a season: all its episodes) on the
     * server, as the pages' „Als gesehen markieren“ does; the pages show it at their next look. 404 when unknown.
     */
    internal fun setPlayed(id: String, played: Boolean): JSONObject {
        readyLibrary()
        val item = details(id)?.item ?: throw ApiError(404, t("api.play.unknown_item"))
        MediaRepo.changeBlocking(app) { it.setPlayed(item.id, played) }
        return LibraryJson.changed(item, "played", played)
    }

    /** `POST /library/item/<id>/favorite`: puts the item on the person's list („Merken“) or takes it off. 404 when unknown. */
    internal fun setFavorite(id: String, favorite: Boolean): JSONObject {
        readyLibrary()
        val item = details(id)?.item ?: throw ApiError(404, t("api.play.unknown_item"))
        MediaRepo.changeBlocking(app) { it.setFavorite(item.id, favorite) }
        return LibraryJson.changed(item, "favorite", favorite)
    }

    private fun noAnswer() = IOException("The media library did not answer.")

    // ---- requests (H2, docs/api.md → Requests) ----------------------------------------------------------------------

    private fun readyRequests() {
        if (!ch.pburkhalter.navitv.content.RequestsRepo.ready()) throw ApiError(409, t("api.requests.unavailable"))
    }

    /** `GET /requests`: the active profile's requests and reported problems. */
    internal fun requests(): JSONObject {
        readyRequests()
        val m = ch.pburkhalter.navitv.content.RequestsRepo.mineBlocking(app) ?: throw IOException("The request service did not answer.")
        return RequestJson.mine(m)
    }

    /**
     * `GET /notifications` (MCP `navi_notifications`): the bell of [a]'s profile (the active one by default), as last
     * polled while Navi was in front (the API never polls by itself); `DELETE` / action clear removes its titles first
     * (`cleared`: how many). Problems stay until their service is back.
     */
    internal fun notifications(a: ApiArgs.NotifyArgs): JSONObject {
        ch.pburkhalter.navitv.content.Notifications.awaitLoaded(app)
        return ui {
            val cleared = if (a.clear) ch.pburkhalter.navitv.content.Notifications.clear(app, a.profile) else -1
            val names = { account: String ->
                val norm = account.replace("-", "").lowercase()
                Profiles.known.firstOrNull { account.isNotEmpty() && it.id.replace("-", "").lowercase() == norm }?.name
            }
            NotifyJson.of(ch.pburkhalter.navitv.content.Notifications.snapshot(app, a.profile), names)
                .apply { if (cleared >= 0) put("ok", true).put("cleared", cleared) }
        }
    }

    /**
     * `POST /requests`: asks for a title (by name: the best hit of the request service's search, a title of the name
     * first); the answer's message is in the box's UI language (a voice assistant says it). 404 nothing found, 409 the
     * service said no (it is there already, asked already …).
     */
    internal fun requestMedia(a: ApiArgs.RequestArgs): JSONObject {
        readyRequests()
        val title = if (a.query != null) {
            val hits = ch.pburkhalter.navitv.content.RequestsRepo.searchBlocking(app, a.query).orEmpty().filter { a.kind == null || it.kind == a.kind }
            hits.firstOrNull { it.title.equals(a.query, ignoreCase = true) } ?: hits.firstOrNull()
                ?: throw ApiError(404, t("api.requests.none", a.query))
        } else ch.pburkhalter.navitv.content.RequestsRepo.detailsBlocking(app, a.kind!!, a.tmdbId)?.title
            ?: throw ApiError(404, t("api.requests.unknown"))
        if (title.status == ch.pburkhalter.navitv.core.Availability.AVAILABLE && !a.is4k) throw ApiError(409, t("api.requests.available", title.title))
        val err = ch.pburkhalter.navitv.content.RequestsRepo.requestBlocking(app, title.kind, title.tmdbId, a.seasons, a.is4k)
        if (err != null) throw ApiError(409, err)
        return JSONObject().put("ok", true).put("message", t("api.requests.done", title.title)).put("title", RequestJson.title(title))
    }

    /**
     * [id]'s details through the pages' cache; null when the library has no such item. A library refuses an id that is
     * not one of its own before it asks (Jellyfin: 32 hex digits), which is "unknown" too (play, navigate and the
     * library tools answer 404 then, not 500).
     */
    private fun details(id: String): ch.pburkhalter.navitv.core.MediaDetails? =
        try { MediaRepo.detailsBlocking(app, id) } catch (e: IllegalArgumentException) { null }

    // ---- keys (docs/api.md → Keys) ----------------------------------------------------------------------------------

    /** Sends key events to Navi's own windows (never another app's: the system refuses that without INJECT_EVENTS). */
    private val instrumentation by lazy { Instrumentation() }

    /** Navi's player or its pages have the screen. */
    private fun inFront(): Boolean = ui { PlayerActivity.live != null || MainActivity.live?.isVisible == true }

    /**
     * `POST /keys`: each key pressed and released in the window in front, like the remote (focus moves, Back, the
     * player's keys), [KEY_GAP_MS] apart; "menu" is Navi's Start like the Menu key (that key itself is the system's).
     * 409 when Navi is not in front.
     */
    internal fun keys(keys: List<RemoteKey>): String {
        for (k in keys) {
            if (k.code == ApiArgs.MENU) { menuKey(); awaitFront(); continue }
            if (!inFront()) throw ApiError(409, "Navi is not in front (another app has the screen): keys go only to Navi.")
            try {
                val down = SystemClock.uptimeMillis()
                instrumentation.sendKeySync(KeyEvent(down, down, KeyEvent.ACTION_DOWN, k.code, 0))
                instrumentation.sendKeySync(KeyEvent(down, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, k.code, 0))
            } catch (e: SecurityException) {
                // The window with the input focus is not Navi's (a system dialog, another app on top).
                throw ApiError(409, "Another window has the focus: keys go only to Navi.")
            }
            Thread.sleep(KEY_GAP_MS)
        }
        return "Keys: ${keys.joinToString { it.name }}"
    }

    /** After the Menu key: until Navi's Start is in front (at most 2 s), so the next keys reach it. */
    private fun awaitFront() {
        val until = SystemClock.uptimeMillis() + 2000
        while (SystemClock.uptimeMillis() < until) {
            if (ui { PlayerActivity.live == null && MainActivity.live?.let { it.isVisible && it.hasWindowFocus() } == true }) return
            Thread.sleep(50)
        }
    }

    // ---- the TV (docs/api.md → TV) ----------------------------------------------------------------------------------

    fun tvPower(on: Boolean): String = tv { TvControl.power(app, on) }

    internal fun tvVolume(v: VolumeArgs): String = tv {
        when {
            v.level != null -> TvControl.setVolume(v.level)
            v.step != null -> TvControl.stepVolume(v.step)
            else -> TvControl.setMuted(v.muted == true)
        }
    }

    /** `GET /tv/state`: an answer at most [maxAgeMs] old (0 = ask the TV now). */
    fun tvState(maxAgeMs: Long): JSONObject = tvJson(TvControl.state(maxAgeMs, waitMs = 9000))

    private fun tvJson(s: TvState) = JSONObject().put("power", s.power ?: JSONObject.NULL).put("input", s.input ?: JSONObject.NULL)
        .put("volume", s.volume ?: JSONObject.NULL).put("muted", s.muted ?: JSONObject.NULL)

    private fun tv(block: () -> String): String = try { block() } catch (e: TvControl.Unavailable) { throw ApiError(409, e.message ?: "not possible") }

    // ---- clients (admin token only, docs/api.md → Authentication) ---------------------------------------------------

    /** The paired clients (the TV's list under Einstellungen → Dienste & Zugänge): id, name, created (epoch ms). */
    fun clients(): JSONArray = JSONArray().apply {
        for (c in Pairing.clients(app)) put(JSONObject().put("id", c.optString("id")).put("name", c.optString("name")).put("created", c.optLong("created")))
    }

    /** A paired client without the TV's prompt: `{ok, id, name, token}` (the token is shown this once). */
    fun mintClient(name: String): JSONObject {
        if (Pairing.clients(app).size >= MAX_CLIENTS) throw ApiError(409, "Too many clients ($MAX_CLIENTS); remove one first.")
        val (id, token) = Pairing.mint(app, name)
        return JSONObject().put("ok", true).put("id", id).put("name", name).put("token", token)
    }

    fun removeClient(id: String): String {
        if (Pairing.clients(app).none { it.optString("id") == id }) throw ApiError(404, "unknown client")
        Pairing.remove(app, id)
        if (Pairing.clients(app).any { it.optString("id") == id }) throw java.io.IOException("the client list could not be written")
        return "Client $id removed."
    }

    /** Start's weather pictures: every id and those with an own picture. */
    fun weatherArt(): JSONObject = JSONObject().put("ok", true).put("ids", JSONArray(WeatherArt.IDS))
        .put("own", JSONArray(WeatherArt.IDS.filter { it in WeatherArt.ownIds() }))

    /** [upload]: a JPEG or PNG on disk (see [HttpServer]), taken over as the own weather picture [id]. */
    fun saveWeather(id: String, upload: java.io.File): String {
        if (id !in WeatherArt.IDS) throw ActionError("Unknown weather picture '$id'. Ids: ${WeatherArt.IDS.joinToString()}")
        if (!WeatherArt.save(app, id, upload)) throw ActionError("Not a JPEG or PNG picture (at most 10 MB).")
        return "Own weather picture $id saved."
    }

    /** Removes the own weather picture [id], or every own one ([id] null): the default pictures again. */
    fun removeWeather(id: String?): String {
        if (id != null && id !in WeatherArt.IDS) throw ActionError("Unknown weather picture '$id'. Ids: ${WeatherArt.IDS.joinToString()}")
        WeatherArt.remove(app, id)
        return if (id == null) "Default weather pictures in use." else "Weather picture $id is the default again."
    }

    /** In Navi: the fairy's bubble. Over other apps: the overlay fairy. [text] and [seconds] as [ApiArgs.fairySay] checks them. */
    // ---- profiles (I1) ----

    /** `GET /profiles`: the profiles (id, name: the user name, displayName: Navi's, active, pin, guest) and whether Navi asks at a start. */
    fun profiles(): JSONObject {
        val list = try { Profiles.read(app) } catch (e: Exception) { throw ApiError(503, scrub(e.message ?: "the library does not answer")) }
        val active = Profiles.active(app)
        return JSONObject().put("ask", Config.get(app).profilesAsk).put("profiles", org.json.JSONArray().apply {
            for (p in list) put(JSONObject().put("id", p.id).put("name", p.account.name).put("displayName", p.name).put("active", p.id == active)
                .put("pin", p.pin).put("guest", p.guest))
        })
    }

    /** `POST /profiles/active` (admin token: it passes the PIN): [id]'s account becomes the library's; every page asks anew. */
    fun useProfile(id: String): String {
        val lib = MediaRepo.library(app) ?: throw ApiError(409, "No media library is set up.")
        val p = Profiles.read(app).firstOrNull { it.id == id } ?: throw ApiError(404, "No such profile.")
        if (lib.account != id) {
            if (!lib.switchAccount(id)) throw ApiError(409, "The profile has no login on this box.")
            ui { MediaRepo.accountChanged(); MainActivity.live?.kit?.profileInitial() }
        }
        return "Profile '${p.name}' is active."
    }

    fun fairySay(text: String, seconds: Int = 6): String {
        ui {
            val a = MainActivity.live
            if (a != null && a.isVisible) a.say(text, seconds) else OverlayFairy.show(app, text, seconds)
        }
        return "Navi says: $text"
    }

    /** [name] (non-empty, [ApiArgs.homeScene]): a chosen scene's label or entity. */
    fun homeScene(name: String): String {
        if (HomeRepo.status(app) == null) throw ActionError("No home plugin active.")
        val q = name.trim().lowercase()
        val scenes = HomeRepo.chosenScenes(app)
        val scene = scenes.firstOrNull { it.label.lowercase() == q || it.entity.lowercase() == q }
            ?: throw ActionError("No scene '$name'. Scenes: ${scenes.joinToString { it.label }}")
        if (!HomeRepo.runBlocking(app, scene)) throw ActionError("No home plugin active.")
        return "${scene.label} triggered."
    }

    // ---- data for other frontends (a dashboard, a script; the Tizen app no longer asks the box) ----------------------

    /**
     * Zuhause for other frontends and agents: Start's weather (config `home.weather`, else the home's first weather
     * entity) and the favourites with their current state (the pages' pushed states, the rest asked), and the scenes.
     */
    fun homeData(): JSONObject {
        val weather = HomeRepo.weather(app) ?: try { HomeRepo.entitiesBlocking()?.firstOrNull { it.kind == ch.pburkhalter.navitv.core.DeviceKind.WEATHER }?.id }
            catch (e: Exception) { Log.w(HttpServer.TAG, "home entities: ${e.message}"); null }
        val favs = HomeRepo.favorites(app)
        val ids = listOfNotNull(weather) + favs
        val states = HomeRepo.statesBlocking(app, ids)
        // The names as the pages show them (HomeRepo's cache lives on the main thread).
        val names = ui { ids.associateWith { HomeRepo.name(it) } }
        fun entity(id: String): JSONObject {
            val st = states[id]
            return JSONObject().put("entity", id).put("label", names[id] ?: id).put("display", st?.display ?: "")
                .put("active", st?.active ?: false).put("available", st?.available ?: false).put("canActivate", HomeRepo.canActivate(app, id))
        }
        return JSONObject().put("ready", HomeRepo.ready(app))
            .put("weather", weather?.let { id -> entity(id).apply { states[id]?.value?.let { put("value", it) } } } ?: JSONObject.NULL)
            .put("favorites", JSONArray().apply { for (id in favs) put(entity(id)) })
            .put("scenes", JSONArray().apply { for (sc in HomeRepo.chosenScenes(app)) put(JSONObject().put("label", sc.label).put("icon", sc.icon)) })
    }

    /** Switches an entity like OK on its control: the pages show the change at once ([HomeRepo.toggleBlocking]). */
    fun homeActivate(entity: String): String {
        if (HomeRepo.status(app) == null) throw ActionError("No home plugin active.")
        if (!HomeRepo.toggleBlocking(app, entity)) throw ActionError("$entity cannot be switched.")
        return "ok"
    }

    /**
     * Music: now playing, shelves with covers and the Connect devices, of the service that plays (MusicRepo's rule over
     * every ready service), else the first ready one.
     */
    fun musicData(shelves: Boolean = true): JSONObject {
        val now = MusicRepo.nowBlocking(app)
        val m = MusicRepo.service(app, now?.service?.id)
            ?: return JSONObject().put("ready", false).apply { MusicRepo.toConnect()?.let { put("status", it.text) } }
        val o = JSONObject().put("ready", true).put("service", m.name)
        now?.np?.let { n ->
            o.put("nowPlaying", JSONObject().put("title", n.title).put("artist", n.artist).put("image", n.imageUrl ?: "")
                .put("playing", n.playing).put("progressMs", n.progressMs).put("durationMs", n.durationMs)
                .put("device", n.device ?: "").put("deviceId", n.deviceId ?: ""))
        }
        // A failure is said in the UI language (a frontend shows it), and the lists stay empty.
        fun failed(what: String, e: Exception) { Log.w(HttpServer.TAG, "music $what: ${e.message}"); o.put("error", ch.pburkhalter.navitv.core.net.Errors.text(e)) }
        if (shelves) o.put("shelves", JSONArray().apply {
            for (sh in try { m.shelves() } catch (e: Exception) { failed("shelves", e); emptyList() }) put(JSONObject().put("title", sh.title).put("items", JSONArray().apply {
                for (it in sh.items) put(JSONObject().put("id", it.id).put("title", it.title).put("subtitle", it.subtitle)
                    .put("image", it.imageUrl ?: "").put("uri", it.uri).put("context", it.contextUri ?: ""))
            }))
        })
        o.put("devices", JSONArray().apply {
            for (d in try { m.devices() } catch (e: Exception) { failed("devices", e); emptyList() })
                put(JSONObject().put("id", d.id).put("name", d.name).put("type", d.type).put("active", d.active))
        })
        return o
    }

    /** Only the Connect devices (cheap; for clients that wait for a device to appear). */
    fun musicDevices(): JSONObject {
        val m = MusicRepo.service(app) ?: return JSONObject().put("devices", JSONArray())
        return JSONObject().put("devices", JSONArray().apply {
            for (d in try { m.devices() } catch (e: Exception) { Log.w(HttpServer.TAG, "music devices: ${e.message}"); emptyList() })
                put(JSONObject().put("id", d.id).put("name", d.name).put("type", d.type).put("active", d.active))
        })
    }

    /**
     * The home's speakers (owner 2026-11-29): id, name, a group with its members, and their state as the pages know it
     * (pushed) or as the home tells now: available, playing, the track, the volume and who plays together.
     */
    fun musicSpeakers(): JSONObject {
        val list = HomeRepo.speakersBlocking()
        val states = HomeRepo.statesBlocking(app, list.map { it.id })
        return JSONObject().put("speakers", JSONArray().apply {
            for (s in list) {
                // A group: playing when any member plays (that member's track), its volume the quietest member's.
                val st = SpeakerVolume.state(s, states)
                val md = st?.media
                put(JSONObject().put("id", s.id).put("name", s.name).put("group", s.group)
                    .apply { if (s.group) put("members", JSONArray(s.members)) }
                    .put("available", st?.available ?: false).put("playing", SpeakerVolume.playing(s, states))
                    .put("title", md?.title ?: JSONObject.NULL).put("artist", md?.artist ?: JSONObject.NULL).put("album", md?.album ?: JSONObject.NULL)
                    .put("volume", SpeakerVolume.of(SpeakerVolume.members(s, states), states) ?: JSONObject.NULL)
                    .put("grouped", JSONArray(if (s.group) emptyList() else md?.grouped.orEmpty())))
            }
        })
    }

    /**
     * A speaker action ([ApiArgs.speaker]). `send` plays [SpeakerArgs.uri] (a music service's uri) or what plays now —
     * its album or playlist, else the track — there through the home, and pauses the service's own playback.
     */
    internal fun musicSpeaker(a: SpeakerArgs): String {
        val home = HomeRepo.speakerHome() ?: throw ActionError("No home with speakers ready.")
        val speakers = home.speakers()
        val sp = speakers.firstOrNull { it.id == a.speaker } ?: throw ApiError(404, "unknown speaker '${a.speaker}' (see GET /api/v1/music/speakers)")
        when (a.action) {
            "send" -> {
                val m = MusicRepo.service(app) ?: throw ActionError("No music service active.")
                val now = if (a.uri == null) try { m.nowPlaying() } catch (e: Exception) { null } else null
                val uri = a.uri ?: now?.contextUri ?: now?.trackUri ?: m.lastPlayed()?.context?.uri ?: throw ActionError("Nothing plays that could continue there.")
                val link = m.shareLink(uri) ?: now?.trackUri?.let { m.shareLink(it) } ?: throw ActionError("The music service has no link a speaker can play for '$uri'.")
                HomeRepo.playOnBlocking(sp.id, link)
                if (now?.playing == true) m.control(MusicControl.PAUSE)
                return "Playing on ${sp.name}"
            }
            // A group: every member to the value (it stays aligned).
            "volume" -> for (id in SpeakerVolume.members(sp, emptyMap())) home.setLevel(id, a.volume!!)
            "group" -> {
                val unknown = a.members.filter { id -> speakers.none { it.id == id && !it.group } }
                if (unknown.isNotEmpty()) throw ApiError(404, "unknown speakers: ${unknown.joinToString()}")
                home.group(sp.id, a.members)
            }
            "ungroup" -> home.ungroup(sp.id)
            else -> home.speakerControl(sp.id, MusicControl.of(a.action) ?: throw ApiError(400, "action"))
        }
        return "ok"
    }

    /** Plays an item; `service` (a music plugin's id) picks the service, else the one playing or the first ready. */
    internal fun musicPlay(a: MusicArgs): String {
        val m = MusicRepo.service(app, a.service) ?: throw ActionError("No music service active.")
        m.play(a.item, a.device)
        return "Playing: ${a.item.title.ifEmpty { a.item.uri }}"
    }

    /** Controls the service that plays ([MusicRepo.service]), or [service] (a music plugin's id) when given. */
    fun musicControl(c: MusicControl, service: String? = null): String {
        val m = MusicRepo.service(app, service) ?: throw ActionError("No music service active.")
        m.control(c)
        return "ok"
    }

    /** Moves playback to [device], on the service that plays or [service] when given. */
    fun musicTransfer(device: String, service: String? = null): String {
        val m = MusicRepo.service(app, service) ?: throw ActionError("No music service active.")
        m.transfer(device)
        return "ok"
    }

    /**
     * Live TV programme guide for other frontends and agents: the channels shown in Navi with their
     * broadcasts overlapping [from] … [from] + [hours] (epoch ms, UTC). Stable format, see docs/api.md.
     */
    internal fun tvGuide(a: GuideArgs): JSONObject {
        val from = a.from
        val hours = a.hours
        val now = System.currentTimeMillis()
        val f = (from ?: now).coerceIn(now - 24 * 3600_000L, now + 7 * 24 * 3600_000L)
        val h = (hours ?: 3).coerceIn(1, 6)
        val to = f + h * 3600_000L
        val (chans, guide) = LiveTvRepo.guideBlocking(f, to) ?: throw ActionError("No live TV plugin ready.")
        val out = JSONObject().put("from", f).put("to", to)
        // The channel watched last (frontends start their guide there); absent when unknown.
        LiveTvRepo.lastBlocking()?.let { out.put("last", it.id) }
        return out.put("channels", JSONArray().apply {
            for (c in chans) {
                val o = JSONObject().put("id", c.id).put("number", c.number).put("name", c.name)
                // Only addresses a remote client can load (a content:// logo exists only on the box).
                LiveTvRepo.logo(c)?.takeIf { it.startsWith("http") }?.let { o.put("logo", it) }
                o.put("programs", JSONArray().apply {
                    for (p in guide[c.id].orEmpty()) put(JSONObject().put("title", p.title).put("start", p.start).put("end", p.end)
                        .apply { p.subtitle?.let { put("subtitle", it) } })
                })
                put(o)
            }
        })
    }

    /**
     * Recently played on the account(s) of an external source (e.g. "ps5"), newest first, with what runs now; from
     * [GamesRepo] (the pages' data, asked at most every 5 minutes).
     */
    fun gamesRecent(source: String?): JSONObject {
        val o = JSONObject()
        val list = JSONArray()
        for (g in GamesRepo.playedBlocking(source)) {
            // Shown by remote frontends: in the UI language.
            if (!g.ready) { o.put("hint", t("games.not_connected", g.name)); continue }
            g.playing?.let { list.put(JSONObject().put("name", it.name).put("image", it.imageUrl ?: "").put("playing", true)) }
            for (t in g.recent) list.put(JSONObject().put("name", t.name).put("image", t.imageUrl ?: "")
                .put("lastPlayed", t.lastPlayed ?: 0).put("minutes", t.playMinutes ?: -1).put("playing", false))
            g.error?.let { o.put("error", it) }
        }
        return o.put("titles", list)
    }

    private companion object {
        /** Between two keys of `POST /keys`: the page settles like after a real press. */
        const val KEY_GAP_MS = 200L
        const val MAX_CLIENTS = 50
        /** Names people use for the box (incl. the German "Kabelbox"; "live" as the Tizen app has it): its live TV. */
        val BOX_NAMES = setOf("box", "tv-box", "tvbox", "kabelbox", "wingo", "navi", "live", "livetv")
    }
}
