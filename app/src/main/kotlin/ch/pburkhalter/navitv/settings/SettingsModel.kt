package ch.pburkhalter.navitv.settings

import ch.pburkhalter.navitv.BuildConfig
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.api.Pairing
import ch.pburkhalter.navitv.api.ServerTls
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.GameService
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.MusicService
import ch.pburkhalter.navitv.core.Plugin
import ch.pburkhalter.navitv.core.Tunnel
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.AppRef
import ch.pburkhalter.navitv.data.Apps
import ch.pburkhalter.navitv.content.AppsRepo
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.ExternalSource
import ch.pburkhalter.navitv.data.WeatherArt
import ch.pburkhalter.navitv.debug.HwuiDebug
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.keys.KeyGuardian
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.nav.Routes
import ch.pburkhalter.navitv.player.Langs
import ch.pburkhalter.navitv.player.PlayerText
import ch.pburkhalter.navitv.plugins.PluginRegistry
import ch.pburkhalter.navitv.settings.SettingItem.Action
import ch.pburkhalter.navitv.settings.SettingItem.Choice
import ch.pburkhalter.navitv.settings.SettingItem.Heading
import ch.pburkhalter.navitv.settings.SettingItem.Info
import ch.pburkhalter.navitv.settings.SettingItem.Note
import ch.pburkhalter.navitv.settings.SettingItem.Removable
import ch.pburkhalter.navitv.settings.SettingItem.Slider
import ch.pburkhalter.navitv.settings.SettingItem.Toggle
import ch.pburkhalter.navitv.system.HomeApp
import ch.pburkhalter.navitv.system.SystemSettings
import ch.pburkhalter.navitv.theme.Designs
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.Music
import ch.pburkhalter.navitv.ui.Sounds
import ch.pburkhalter.navitv.update.Updater

/**
 * Every setting of Navi (docs/design.md → Einstellungen), in one place. A category's rows are built when it is shown;
 * what does not apply to the box (live TV without its plugin) is left out. Every setting is also reachable through the
 * API (`/api/v1/config`).
 */
object SettingsModel {
    /** Every category's id in their order (the control API's `navigate` category; keep in step with [categories]). */
    val IDS = listOf("general", "look", "sounds", "watch", "music", "apps", "sources", "home", "services", "system")

    /**
     * The categories; each with its section headings as the builder below writes them (keep both in step: the headings
     * are read without building the rows, which may ask the network interfaces, secrets and every plugin's status).
     */
    fun categories(host: SettingsHost): List<SettingsCategory> = listOf(
        SettingsCategory("general", t("settings.cat.general"), R.drawable.ic_settings, {
            listOfNotNull(t("settings.section.language"), t("settings.section.controls"), t("settings.section.areas"),
                t("settings.section.box"), t("settings.section.profiles").takeIf { ch.pburkhalter.navitv.content.Profiles.known.isNotEmpty() },
                t("settings.cat.setup"))
        }) { general(host) },
        // Only the fairy (the design and its background are gone): named after her; the id stays for the API's navigate.
        SettingsCategory("look", t("settings.cat.look"), R.drawable.ic_auto_awesome, {
            listOf(t("settings.section.design"), t("settings.section.fairy"))
        }) { look(host) },
        SettingsCategory("sounds", t("settings.cat.sounds"), R.drawable.ic_volume_up, {
            listOf(t("settings.section.ui"), t("settings.section.start"))
        }) { sounds(host) },
        SettingsCategory("watch", t("settings.cat.watch"), R.drawable.ic_play_arrow, {
            listOfNotNull(t("settings.section.playback"), t("settings.section.subtitles"),
                t("settings.section.skip"), t("settings.section.pauses"),
                t("settings.section.for_you"))
        }) { watch(host) },
        SettingsCategory("music", t("settings.cat.music"), R.drawable.ic_music_note, { listOf(t("settings.apps.music")) }) { apps(host, "music") },
        // The Apps page (owner 2026-12-04): which apps it shows; „Ausblenden“ on the page hides one, this brings it back.
        SettingsCategory("apps", t("nav.apps"), R.drawable.ic_apps, { listOf(t("settings.apps.page")) }) { appsPage(host) },
        SettingsCategory("sources", t("settings.cat.sources"), R.drawable.ic_input, {
            listOfNotNull(t("settings.sources.title"), t("settings.section.play").takeIf { Theme.get(host.context).freeConsoles })
        }) { sources(host) },
        SettingsCategory("home", t("settings.cat.home"), R.drawable.ic_home, {
            val cfg = Config.get(host.context)
            listOfNotNull(t("settings.home.section"), t("settings.home.scenes").takeIf { cfg.homeScenes.isNotEmpty() })
        }) { home(host) },
        SettingsCategory("services", t("settings.cat.services_access"), R.drawable.ic_api, {
            listOfNotNull(t("settings.cat.services"), t("settings.tunnel.heading").takeIf { PluginRegistry.tunnel() != null },
                t("settings.outside.heading"), t("settings.cat.clients"))
        }) { services(host) },
        SettingsCategory("system", t("settings.cat.system"), R.drawable.ic_info, {
            listOfNotNull(t("settings.section.navi"), t("settings.section.android"), t("settings.section.api"),
                t("settings.section.development"), t("settings.info.licenses"))
        }) { system(host) },
    )

    // ---- Allgemein ---------------------------------------------------------------------------------------------

    /**
     * Language (Auto = the box's system language, or a bundle by its own name; texts are built once, so a change
     * applies after a restart, offered right below), Start's look and Navi's areas, the Menu key and power-on, the setup
     * wizard and the phone page.
     */
    private fun general(host: SettingsHost): List<SettingItem> {
        val cfg = Config.get(host.context)
        val out = ArrayList<SettingItem>()
        out += Heading(t("settings.section.language"))
        val options = listOf("" to t("settings.language_auto_is", I18n.nameOf(I18n.resolve("")))) + I18n.languages.map { it to I18n.nameOf(it) }
        out += Choice(t("settings.language.label"), options, { cfg.language.takeIf { c -> c.isEmpty() || c in I18n.languages } ?: "" }, { cfg.language = it })
        out += Action(t("settings.restart_now"), t("settings.restart_needed"), visible = { I18n.resolve(cfg.language) != I18n.language }) { host.restart() }

        out += Heading(t("settings.section.controls"))
        out += Choice(t("settings.start_style.label"), listOf(
            Config.START_DESIGN to t("settings.start_style.design"),
            Config.START_CARDS to t("settings.start_style.cards"),
            Config.START_FULLSCREEN to t("settings.start_style.fullscreen"),
        ), { cfg.startStyle }, { cfg.startStyle = it }) { k ->
            when (k) {
                Config.START_CARDS -> t("settings.start_style.cards_sub")
                Config.START_FULLSCREEN -> t("settings.start_style.fullscreen_sub")
                else -> t("settings.start_style.design_sub")
            }
        }
        if (cfg.startStyle != Config.START_FULLSCREEN) out += startCards(cfg)

        out += areas({ cfg.navHidden }) { cfg.navHidden = it }

        // The box's own rows: the Play build has neither the Menu key's service nor a start from the background.
        if (!BuildConfig.PLAY) {
            out += Heading(t("settings.section.box"))
            // Off: Navi stops putting its key service back (KeyGuardian) and removes it.
            out += Toggle(t("settings.menu_key"), t("settings.menu_key.sub"), { KeyGuardian.wanted(host.context) }) { on ->
                cfg.menuKey = on
                // Binder calls to the settings provider: on a worker.
                val app = host.context.applicationContext
                Bg.cpu.execute { if (on) KeyGuardian.ensure(app) else KeyGuardian.removePackage(app, app.packageName) }
            }
            out += Toggle(t("settings.power_on"), "", { cfg.showOnPower }) { on -> cfg.obj("power").put("showNavi", on); cfg.changed() }
        }

        out += profiles(host)

        out += Heading(t("settings.cat.setup"))
        out += Action(t("settings.setup.wizard")) { host.open(Routes.WIZARD) }
        // The demo's made-up content where no service is ready: the Play build's wizard offers it, so it can go again here.
        if (BuildConfig.PLAY || cfg.demo) out += Toggle(t("settings.demo"), t("settings.demo_sub"), { cfg.demo }) { cfg.demo = it }
        // Addresses and tokens are typed on a phone: QR code to the phone setup page.
        out += Action(t("phone.title")) { host.open(Routes.PHONE) }
        return out
    }

    /**
     * Profile (owner 2026-11-29, I1): „Beim Start fragen“, the guest (one of the accounts, or none) and the phone page,
     * where accounts are added, PINs set and accounts signed out. Shown once the library has an account.
     */
    private fun profiles(host: SettingsHost): List<SettingItem> {
        val cfg = Config.get(host.context)
        val known = ch.pburkhalter.navitv.content.Profiles.known
        if (known.isEmpty()) return emptyList()
        val out = ArrayList<SettingItem>()
        out += Heading(t("settings.section.profiles"))
        out += Toggle(t("settings.profiles.ask"), t("settings.profiles.ask_sub"), { cfg.profilesAsk }) { cfg.profilesAsk = it }
        out += Choice(t("settings.profiles.guest"), listOf("" to t("settings.profiles.guest_none")) + known.map { it.id to it.name },
            { cfg.profilesGuest.takeIf { g -> known.any { it.id == g } } ?: "" }, { cfg.profilesGuest = it; ch.pburkhalter.navitv.content.Profiles.list(host.context) {} }) { v ->
            if (v.isEmpty()) t("settings.profiles.guest_none_sub") else t("settings.profiles.guest_sub")
        }
        out += Action(t("settings.profiles.phone"), t("settings.profiles.phone_sub")) { host.open(Routes.phone(WebSetup.ANCHOR_PROFILES)) }
        return out
    }

    /**
     * Start's cards (config `start`, owner 2026-11-29): every page Start can show and Ansehen's Filme and Serien
     * ([Nav.startKeys]), on or off and in order like Für dich's rows; one that does not exist on this box says why.
     */
    private fun startCards(cfg: Config): SettingItem {
        fun get(): List<Pair<String, Boolean>> {
            val on = cfg.startPages.filter { it in Nav.startKeys }
            return on.map { it to true } + Nav.startKeys.filter { it !in on }.map { it to false }
        }
        return SettingItem.Order(t("settings.start_cards.label"), t("settings.start_cards.title"), t("settings.start_cards.text"), "",
            { k -> val d = Nav.get(k); (d?.title?.invoke() ?: k) to (if (d != null && !d.available()) d.missing() else "") },
            ::get, { rows -> cfg.setStartPages(rows?.filter { it.second }?.map { it.first }?.takeIf { it.isNotEmpty() }) },
            meta = { n, on -> t("settings.start_cards.meta", n, on) })
    }

    /**
     * Bereiche (docs/navigation.md → Areas, config `ui.navHide`): one switch per destination but Start and Einstellungen,
     * applied at once wherever the navigation model leads (Start, Ansehen's sections, the Menu key, the API).
     * One that does not exist anyway (no live TV, no media library) says why; it keeps its switch for when it comes.
     */
    internal fun areas(hidden: () -> List<String>, write: (List<String>) -> Unit): List<SettingItem> {
        val out = ArrayList<SettingItem>()
        out += Heading(t("settings.section.areas"))
        out += Note(t("settings.areas.note"))
        for (d in Nav.switchable()) {
            val section = d.parent == Nav.WATCH
            out += Toggle(d.title(), get = { Nav.shown(d.key, hidden()) }, describe = { _ ->
                if (!d.available()) d.missing() else if (section) t("settings.areas.in_watch") else ""
            }) { on -> write(Nav.withHidden(hidden(), d.key, on)) }
        }
        return out
    }

    // ---- Fee ---------------------------------------------------------------------------------------------------

    /** The fairy: shown or not, lively or calm (the category is hers: no heading of its own). */
    /**
     * Aussehen: the design (docs/designs.md) and its brightness where it has two, applied after a restart (offered right
     * below, like the language); the fairy (a design switch hands her back to the new design's default).
     */
    private fun look(host: SettingsHost): List<SettingItem> {
        val cfg = Config.get(host.context)
        val out = ArrayList<SettingItem>()
        out += Heading(t("settings.section.design"))
        out += Choice(t("settings.design.label"), Designs.all.map { it.id to it.name() }, { cfg.design }, { if (it != cfg.design) { cfg.design = it; host.restart() } }) { id ->
            Designs.byId(id).description()
        }
        // The brightness of the configured design (rows are built when the category shows: after a design switch, next time).
        val modes = Designs.byId(cfg.design).modes
        if (modes.size > 1) out += Choice(t("settings.design.mode"), modes.map { it to Designs.modeName(it) }, { cfg.designMode }, { if (it != cfg.designMode) { cfg.designMode = it; host.restart() } })
        out += Heading(t("settings.section.fairy"))
        out += listOf(
            Toggle(t("settings.fairy.show"), t("settings.fairy.sub"), { cfg.fairyEnabled }) { cfg.fairyEnabled = it },
            Choice(t("settings.fairy.motion"), listOf("lively" to t("settings.fairy.lively"), "calm" to t("settings.fairy.calm")),
                { if (cfg.fairyLively) "lively" else "calm" }, { cfg.fairyLively = it == "lively" }),
        )
        return out
    }

    // ---- Klänge ------------------------------------------------------------------------------------------------

    /** Effects, their volume, the tick, the fairy's call; background music on Start and its volume (config `sound`). */
    private fun sounds(host: SettingsHost): List<SettingItem> {
        val cfg = Config.get(host.context)
        val out = ArrayList<SettingItem>()
        out += Heading(t("settings.section.ui"))
        // The click sound plays before the change: switching the effects on is heard right after.
        out += Toggle(t("settings.sounds.effects"), "", { cfg.soundEffects }) { cfg.soundEffects = it; Sounds.play("select") }
        // Two volumes in 5 % steps (owner): effects (default 20 %) and background music (default 10 %).
        out += Slider(t("settings.sounds.effects_volume"), { cfg.soundVolume }) { cfg.soundVolume = it; Sounds.play("select") }
        out += Toggle(t("settings.sounds.tick"), "", { cfg.soundTick }) { cfg.soundTick = it }
        out += Toggle(t("settings.sounds.call"), if (cfg.fairyEnabled) "" else t("settings.sounds.call_fairy_off"), { cfg.soundCall }) {
            cfg.soundCall = it; if (it) Sounds.call(force = true)
        }
        out += Heading(t("settings.section.start"))
        out += Toggle(t("settings.sounds.music"), t("settings.sounds.music_sub"), { cfg.music }) { cfg.music = it }
        out += Slider(t("settings.sounds.music_volume"), { cfg.musicVolume }) {
            cfg.musicVolume = it; Music.volumeChanged(host.context)
        }
        return out
    }

    // ---- Ansehen, Musik ----------------------------------------------------------------------------------------

    private fun watch(host: SettingsHost): List<SettingItem> {
        val cfg = Config.get(host.context)
        val out = ArrayList<SettingItem>()
        // Which player plays movies and episodes (config watch.player, docs/design.md → player): Navi's own (default,
        // when the library can stream to it) or the library's app (Moonfin's deep link).
        out += Heading(t("settings.section.playback"))
        out += Choice(t("settings.watch.player"),
            listOf("navi" to t("settings.watch.player.navi"), "external" to t("settings.watch.player.external")),
            { cfg.watchPlayer }, { v -> cfg.watchPlayer = v }) { v ->
            if (v == "external") t("settings.watch.player.external_sub") else t("settings.watch.player.navi_sub")
        }
        // Navi's player chooses the tracks itself (docs/design.md → player → menu); nothing is written to the server.
        val langs = Langs.CHOICES.map { it to (Langs.name(it, I18n.locale) ?: it) }
        out += Choice(t("settings.watch.audio_language"), listOf("" to t("settings.watch.language.original")) + langs,
            { cfg.audioLanguage }, { v -> cfg.audioLanguage = v }) { v -> if (v.isEmpty()) t("settings.watch.language.original_sub") else "" }
        out += Toggle(t("settings.watch.remember"), t("settings.watch.remember_sub"), { cfg.rememberPerSeries }) { cfg.rememberPerSeries = it }
        out += Heading(t("settings.section.subtitles"))
        out += Choice(t("settings.watch.subtitle_mode"),
            listOf("default" to t("settings.watch.subtitles.default"), "always" to t("settings.watch.subtitles.always"),
                "forced" to t("settings.watch.subtitles.forced"), "off" to t("settings.watch.subtitles.off")),
            { cfg.subtitleMode }, { v -> cfg.subtitleMode = v }) { v ->
            when (v) {
                "always" -> t("settings.watch.subtitles.always_sub")
                "forced" -> t("settings.watch.subtitles.forced_sub")
                "off" -> ""
                else -> t("settings.watch.subtitles.default_sub")
            }
        }
        out += Choice(t("settings.watch.subtitle_language"), listOf("" to t("settings.watch.language.auto")) + langs,
            { cfg.subtitleLanguage }, { v -> cfg.subtitleLanguage = v })
        out += Choice(t("settings.watch.subtitle_size"), Config.SUBTITLE_SIZES.map { it to PlayerText.subtitleSize(it) },
            { cfg.subtitleSize }, { v -> cfg.subtitleSize = v })
        out += Choice(t("settings.watch.subtitle_background"), Config.SUBTITLE_BACKGROUNDS.map { it to PlayerText.subtitleBackground(it) },
            { cfg.subtitleBackground }, { v -> cfg.subtitleBackground = v })
        out += Choice(t("settings.watch.subtitle_position"), Config.SUBTITLE_POSITIONS.map { it to PlayerText.subtitlePosition(it) },
            { cfg.subtitlePosition }, { v -> cfg.subtitlePosition = v })
        out += skipping(host)
        out += forYou(host)
        return out
    }

    /**
     * The player's skippable parts and its pause (owner 2026-11-29, G1/G2, draft g1-g2-einstellungen): „Intro
     * überspringen · Fragen“ … for each kind of part the library has delivered (`watch.skipSeen`), and „Schaust du
     * noch? · nach 3 Folgen“.
     */
    private fun skipping(host: SettingsHost): List<SettingItem> {
        val cfg = Config.get(host.context)
        val out = ArrayList<SettingItem>()
        val seen = cfg.skipSeen
        out += Heading(t("settings.section.skip"))
        // One countdown for every automatic skip and the next episode (owner 2026-12-08, default 5 s).
        out += Choice(t("settings.watch.countdown"), Config.COUNTDOWNS.map { "$it" to t("settings.watch.countdown.s", it) },
            { cfg.countdown.toString() }, { v -> cfg.countdown = v.toIntOrNull() ?: 5 }) { t("settings.watch.countdown_sub") }
        if (seen.isNotEmpty()) {
            val modes = listOf("ask" to t("settings.watch.skip.ask"), "auto" to t("settings.watch.skip.auto"), "never" to t("settings.watch.skip.never"))
            for (type in Config.SKIP_TYPES.filter { it in seen }) {
                out += Choice(ch.pburkhalter.navitv.player.Marks.label(type), modes, { cfg.skipMode(type) }, { v -> cfg.setSkipMode(type, v) }) { v ->
                    when (v) {
                        "auto" -> t("settings.watch.skip.auto_sub")
                        "never" -> t("settings.watch.skip.never_sub")
                        else -> t("settings.watch.skip.ask_sub")
                    }
                }
            }
        }
        out += Heading(t("settings.section.pauses"))
        out += Choice(t("settings.watch.still"), (2..5).map { "$it" to t("settings.watch.still.after", it) } + ("0" to t("settings.watch.still.off")),
            { cfg.stillWatching.toString() }, { v -> cfg.stillWatching = v.toIntOrNull() ?: 3 }) { v ->
            if (v == "0") t("settings.watch.still.off_sub") else t("settings.watch.still_sub", v)
        }
        return out
    }

    /**
     * Für dich's rows of Filme and of Serien (owner 2026-11-29, A7): on or off and their order, kept per library account
     * (until there are profiles: the one account) in `watch.forYou`.
     */
    private fun forYou(host: SettingsHost): List<SettingItem> {
        val cfg = Config.get(host.context)
        val account = ch.pburkhalter.navitv.content.MediaRepo.account(host.context)
        fun names(kind: String): (String) -> Pair<String, String> = { id ->
            when (id) {
                "continue" -> (if (kind == "series") t("row.next_up") else t("row.continue_movies")) to ""
                "new" -> t("row.new") to ""
                "because" -> t("row.similar") to t("settings.for_you.because_hint")
                else -> t("row.again") to ""
            }
        }
        return listOf(Heading(t("settings.section.for_you"))) + listOf("movies" to t("watch.tab.movies"), "series" to t("watch.tab.series")).map { (kind, what) ->
            SettingItem.Order(t("settings.for_you.row", what), t("settings.for_you.title"), t("settings.for_you.text"), what, names(kind),
                { cfg.forYouRows(account, kind) }, set = { cfg.setForYouRows(account, kind, it) })
        }
    }

    /** The heading of an app list ([SettingItem.Apps.page]: `apps` the Apps page, `music` Musik's row). */
    fun appsTitle(page: String): String = if (page == APPS_PAGE) t("settings.apps.page") else t("settings.apps.music")

    /** What OK does in that list. */
    fun appsHint(page: String): String = if (page == APPS_PAGE) t("settings.apps.page_hint") else t("settings.apps.hint")

    private const val APPS_PAGE = "apps"

    /**
     * The Apps page's apps (every TV app of the box, [AppsRepo]): on = shown, OK hides it or brings it back (the page's
     * „Ausblenden“ is the other way to hide one).
     */
    private fun appsPage(host: SettingsHost): List<SettingItem> {
        val ctx = host.context
        return listOf(
            Heading(appsTitle(APPS_PAGE)),
            Note(appsHint(APPS_PAGE)),
            SettingItem.Apps(APPS_PAGE, { c, cb -> AppsRepo.load(c) { l -> cb((l.shown + l.hidden).map { it.entry }.sortedBy { it.label.lowercase() }) } },
                { e -> !AppsRepo.isHidden(ctx, e.ref.pkg) }) { e ->
                val show = AppsRepo.isHidden(ctx, e.ref.pkg)
                AppsRepo.setHidden(ctx, e.ref.pkg, !show)
                show
            },
        )
    }

    /** All apps; OK adds/removes an app from the page's row (order = order of adding). */
    private fun apps(host: SettingsHost, page: String): List<SettingItem> {
        val cfg = Config.get(host.context)
        return listOf(
            Heading(appsTitle(page)),
            Note(appsHint(page)),
            SettingItem.Apps(page, { ctx, cb -> Apps.all(ctx, cb) }, { e -> cfg.apps(page).any { it.pkg == e.ref.pkg } }) { e ->
                val refs = cfg.apps(page).toMutableList()
                val existing = refs.firstOrNull { it.pkg == e.ref.pkg }
                if (existing != null) refs.remove(existing) else refs += AppRef(e.ref.pkg)
                cfg.setApps(page, refs)
                existing == null
            },
        )
    }

    // ---- Quellen -----------------------------------------------------------------------------------------------

    /**
     * External sources: one switch per source (shown or hidden); consoles appear on Spielen. A design whose consoles
     * stand free (Fokus, [Theme.freeConsoles]) adds how Spielen shows them (owner 2026-12-06: „in den Einstellungen …
     * die Ansicht wechseln“; the page's own „Quellen“ button went, „das machen wir über die Einstellungen“).
     */
    private fun sources(host: SettingsHost): List<SettingItem> {
        val cfg = Config.get(host.context)
        val out = ArrayList<SettingItem>()
        out += Heading(t("settings.sources.title"))
        out += Note(t("settings.sources.note"))
        if (cfg.sources.isEmpty()) out += Note(t("settings.sources.none"))
        for (c in cfg.sources) {
            val input = if (c.source.isNotEmpty()) c.source.substringAfter(':') else t("settings.sources.input_unknown")
            val wakes = if (c.wake.isNotEmpty()) " · " + t("settings.sources.wakes", HomeRepo.name(c.wake)) else ""
            out += Toggle(c.name, "${ExternalSource.categoryName(c.category)} · $input$wakes", { cfg.sources.firstOrNull { it.id == c.id }?.enabled ?: false }) { on ->
                cfg.setSources(cfg.sources.map { if (it.id == c.id) it.copy(enabled = on) else it })
            }
        }
        // Which Home device wakes a source (a console that the TV cannot wake) is chosen on the phone, like Zuhause's tiles.
        if (cfg.sources.isNotEmpty() && HomeRepo.ready(host.context)) {
            out += Action(t("settings.sources.wake"), t("settings.sources.wake_sub")) { host.open(Routes.phone(WebSetup.ANCHOR_WAKE)) }
        }
        if (Theme.get(host.context).freeConsoles) {
            out += Heading(t("settings.section.play"))
            out += Choice(t("settings.play.look"), listOf(
                Config.PLAY_CAROUSEL to t("settings.play.look.carousel"),
                Config.PLAY_LIST to t("settings.play.look.list"),
            ), { cfg.playLook }, { cfg.playLook = it }) { k ->
                if (k == Config.PLAY_LIST) t("settings.play.look.list_sub") else t("settings.play.look.carousel_sub")
            }
        }
        return out
    }

    // ---- Zuhause -----------------------------------------------------------------------------------------------

    /**
     * Start's weather (one of the home's weather entities, `home.weather`; "Automatisch" = the first), the weather
     * pictures and the scenes of the Home page: OK twice removes one; choosing new ones is easier on the phone.
     */
    private fun home(host: SettingsHost): List<SettingItem> {
        val cfg = Config.get(host.context)
        val out = ArrayList<SettingItem>()
        out += Heading(t("settings.home.section"))
        out += Action(t("settings.home.phone"), t("settings.home.phone_sub")) { host.open(Routes.phone(WebSetup.ANCHOR_HOME)) }
        if (HomeRepo.ready(host.context)) {
            // The home's weather entities as asked last (asked again for the next time the category is built).
            val known = HomeRepo.weathers
            HomeRepo.weathers(host.context) {}
            val chosen = cfg.homeWeather
            val options = listOf("" to t("settings.home.weather_auto")) + known.map { it.id to it.name } +
                listOfNotNull((chosen to HomeRepo.name(chosen)).takeIf { chosen.isNotEmpty() && known.none { it.id == chosen } })
            out += Choice(t("settings.home.weather"), options, { cfg.homeWeather }, { cfg.homeWeather = it })
        }
        // Start's weather pictures: the default set or own ones (uploaded on the phone page, which OK opens there).
        val own = WeatherArt.ownIds().size
        out += Action(t("weather.art.title"), t("weather.art.hint"), if (own > 0) t("weather.art.own", own) else t("weather.art.default")) {
            host.open(Routes.phone(WebSetup.ANCHOR_WEATHER))
        }
        // It acts in place (opens nothing): no ›.
        out += Action(t("weather.art.reset"), chevron = false, visible = { WeatherArt.ownIds().isNotEmpty() }) { WeatherArt.remove(host.context) }
        val scenes = cfg.homeScenes
        if (scenes.isNotEmpty()) out += Heading(t("settings.home.scenes"))
        for (sc in scenes) out += Removable(sc.label, sc.entity) { cfg.setHomeScenes(cfg.homeScenes.filter { it.entity != sc.entity }) }
        return out
    }

    // ---- Dienste & Zugänge -------------------------------------------------------------------------------------

    /**
     * Plugins with their status (OK sets one up: login, pairing, permissions), the remote access (Tailscale), the
     * switches of the control API and the paired API clients.
     */
    private fun services(host: SettingsHost): List<SettingItem> {
        val out = ArrayList<SettingItem>()
        out += Heading(t("settings.cat.services"))
        for (a in accounts(withTunnel = false)) {
            // Not ready: the reason as the second line; ready with a login that runs out: when, so it is renewed in
            // time (Spotify every 6 months, PlayStation about every 2). "Einrichten" only where OK opens a setup.
            val value = if (a.ready) t("common.ready") else if (a.route != null) t("settings.services.set_up") else ""
            out += Action(a.name, a.line, value, chevron = a.route != null, run = a.route?.let { r -> { host.open(r) } })
        }
        val tunnel = PluginRegistry.tunnel()
        if (tunnel != null) out += remoteAccess(host, tunnel)
        out += outsideControl(host)
        out += Heading(t("settings.cat.clients"))
        out += Note(t("settings.clients.note"))
        val list = Pairing.clients(host.context)
        if (list.isEmpty()) out += Note(t("settings.clients.none"))
        for (c in list) out += Removable(c.optString("name"), t("settings.clients.since", I18n.date(c.optLong("created")))) {
            // Written durably (fsync): on a worker, the row shows „Entfernt“ at once.
            val app = host.context.applicationContext
            Bg.cpu.execute { Pairing.remove(app, c.optString("id")) }
        }
        return out
    }

    /**
     * Steuerung von aussen (docs/api.md → Switching the API off): the REST API and the MCP server, each on or off at
     * once; off, the second line says what stops. The phone page stays on and paired clients keep their tokens.
     */
    private fun outsideControl(host: SettingsHost): List<SettingItem> {
        val cfg = Config.get(host.context)
        return listOf(
            Heading(t("settings.outside.heading")),
            Note(t("settings.outside.note")),
            Toggle(t("settings.outside.rest"), get = { cfg.apiRest },
                describe = { on -> if (on) t("settings.outside.rest_on") else t("settings.outside.rest_off") }) { cfg.apiRest = it },
            Toggle(t("settings.outside.mcp"), get = { cfg.apiMcp },
                describe = { on -> if (on) t("settings.outside.mcp_on") else t("settings.outside.mcp_off") }) { cfg.apiMcp = it },
        )
    }

    /**
     * Fernzugang (Tailscale, docs/plugins.md → Tailscale): the tunnel with its status line as it was
     * when the page was built (it is built anew when Einstellungen shows again); OK opens the plugin's live page — on
     * and off, sign in with a key on the phone or a QR code, sign out — and the hosts that go through it.
     */
    private fun remoteAccess(host: SettingsHost, tunnel: Tunnel): List<SettingItem> {
        val st = tunnel.status()
        val hosts = tunnel.routedHosts()
        val value = when {
            !tunnel.enabled -> t("common.off")
            st.ready -> t("common.ready")
            else -> t("settings.services.set_up")
        }
        return listOfNotNull(
            Heading(t("settings.tunnel.heading")),
            Note(t("settings.tunnel.note")),
            Action(tunnel.name, st.text, value) { host.open(Routes.setup(tunnel)) },
            if (hosts.isEmpty() || !tunnel.enabled) null else Info(t("settings.tunnel.hosts"), hosts.joinToString(", ")),
        )
    }

    /**
     * One service as the account lists show it (Einstellungen → Dienste & Zugänge, Profil): [line] the whole state (not
     * ready: why; ready: when its login runs out, else ""), [short] the state alone for a list row („Nicht eingerichtet“,
     * „Anmeldung läuft in 12 Tagen ab“, „Verbunden“), [route] where OK sets it up (its guided flow, else its section of
     * the phone page; [Routes.setupOrNull]), null: nothing to set up.
     */
    class Account(val id: String, val name: String, val ready: Boolean, val line: String, val short: String, val route: String?)

    /**
     * Every plugin as an [Account], in the registry's order; the remote access (Tailscale) only [withTunnel] and while it
     * is in use (a TV at home never signs in to it).
     */
    fun accounts(withTunnel: Boolean = true): List<Account> {
        val tunnel = PluginRegistry.tunnel()
        return PluginRegistry.all().filter { it !== tunnel || (withTunnel && tunnel.inUse) }.map { p ->
            val st = p.status()
            val route = Routes.setupOrNull(p)
            val login = if (st.ready) loginLine(p) else ""
            val short = if (st.ready) login.ifEmpty { t("profile.connected") }
                else st.short ?: if (route != null) t("plugin.short.not_set_up") else t("profile.not_ready")
            Account(p.id, p.name, st.ready, if (st.ready) login else st.text, short, route)
        }
    }

    /**
     * "Anmeldung läuft in 12 Tagen ab" for a service whose login runs out ([MusicService.loginExpires] …), else "" (both
     * lists of services: Dienste & Zugänge, Profil).
     */
    fun loginLine(p: Plugin): String {
        val at = when (p) {
            is MusicService -> p.loginExpires()
            is GameService -> p.loginExpires()
            else -> null
        } ?: return ""
        val days = Math.floorDiv(at - System.currentTimeMillis(), 86_400_000L)
        return when {
            days < 0 -> t("settings.services.login_expired")
            days == 0L -> t("settings.services.login_today")
            days == 1L -> t("settings.services.login_day")
            else -> t("settings.services.login_days", days)
        }
    }

    // ---- System ------------------------------------------------------------------------------------------------

    private fun system(host: SettingsHost): List<SettingItem> {
        val ctx = host.context
        val p = host.platform()
        return listOfNotNull(
            Heading(t("settings.section.navi")),
            Info(t("settings.info.version"), built("Navi ${BuildConfig.VERSION_NAME}", BuildConfig.BUILD_TIME.takeIf { it > 0 })),
        ) + updates(host) + listOfNotNull(
            // Play wants the privacy policy reachable in the app (the Play build's `navi.privacyUrl`).
            BuildConfig.PRIVACY_URL.takeIf { it.isNotEmpty() }?.let { Info(t("settings.info.privacy"), it, stacked = true) },
            // Navi as the home app, where the vendor allows another one (the wizard offers it there): on asks Android
            // which home app to use, off withdraws Navi again.
            if (BuildConfig.PLAY || HomeApp.lockedByVendor(ctx)) null else Toggle(t("settings.home_app"), t("settings.home_app_sub"), { HomeApp.enabled(ctx) }) { on ->
                if (on) HomeApp.offer(ctx) else HomeApp.withdraw(ctx)
            },
            // The system under Navi (owner 2026-12-05: Android's version and the kernel's, each with its build date), then
            // Android's own settings (the vendor menu may be out of reach) and the developer options.
            Heading(t("settings.section.android")),
            Info(t("settings.info.version"), built(p.os, p.osBuilt)),
            p.patch?.let { Info(t("settings.info.patch"), I18n.date(it)) },
            Info(t("settings.info.kernel"), p.kernel?.let { built(it, p.kernelBuilt) } ?: t("settings.info.unknown")),
            Action(t("settings.setup.android_settings")) { SystemSettings.openAndroidSettings(ctx) },
            if (BuildConfig.PLAY) null else Action(t("settings.setup.developer_options")) { SystemSettings.openDeveloperOptions(ctx) },
            Heading(t("settings.section.api")),
            Info(t("settings.info.api"), "${WebSetup.baseUrlNow(ctx)}/api/v1", stacked = true),
            Info(t("settings.info.mcp"), "${WebSetup.baseUrlNow(ctx)}/mcp", stacked = true),
            // The fingerprint may break after any colon (zero-width spaces), not inside a byte.
            Info(t("settings.info.tls"), ServerTls.fingerprint.replace(":", ":​").ifEmpty { t("settings.info.no_tls") }, stacked = true),
        ) + development(host) + licenses()
    }

    /**
     * The self-update (the sideload build only, update/Updater; docs/install.md → Updates): „Update · Navi 1.53
     * verfügbar“ (OK installs) or „Aktuell“, „Nach Updates suchen“ and „Automatisch aktualisieren“. The rows follow a
     * check or a download by themselves ([SettingsLive]).
     */
    private fun updates(host: SettingsHost): List<SettingItem> {
        if (!Updater.supported) return emptyList()
        val cfg = Config.get(host.context)
        val act = host.context as? PageActivity
        return listOf(
            Action(t("settings.update"), Updater.detail(), Updater.status(), chevron = Updater.available != null,
                run = if (Updater.available != null && act != null) ({ Updater.installNow(act) }) else null),
            Action(t("settings.update.check"), Updater.checked()) { Updater.checkNow(host.context) },
            Toggle(t("settings.update.auto"), t("settings.update.auto_sub"), { cfg.updateAuto }) { on ->
                cfg.updateAuto = on
                Updater.autoChanged()
            },
        )
    }

    /** „Navi 1.52 · Build vom 5.12.2026“: a version with its build date ([at] epoch ms; null: not known). */
    private fun built(version: String, at: Long?): String =
        if (at == null) t("settings.info.built_unknown", version) else t("settings.info.built", version, I18n.date(at))

    /**
     * What Navi ships of others' open source, one line each (owner 2026-11-28: complete): Navi's own licence, the icons,
     * the Kotlin standard library, then each plugin's ([ch.pburkhalter.navitv.core.Plugin.licenses], e.g. Tailscale's Go modules). The full texts are
     * in the APK (`assets/licenses/navi.txt`, the plugins' own files). The fonts are the system's Roboto. The last
     * section, so the panel shows it whole with the last row in focus.
     */
    private fun licenses(): List<SettingItem> {
        val lines = listOf(t("settings.licenses.navi"), t("settings.licenses.icons"), t("settings.licenses.kotlin")) + PluginRegistry.all().flatMap { it.licenses }
        return listOf(Heading(t("settings.info.licenses"))) + lines.map { Note(it) }
    }

    /**
     * Entwicklung (debug/DevTools, all off by default): Navi's performance plate and its redrawn areas, and HWUI's
     * overdraw view for every app. Overdraw is a system property set through the box shell: without it the row only
     * says how to get it.
     */
    private fun development(host: SettingsHost): List<SettingItem> {
        val cfg = Config.get(host.context)
        return listOfNotNull(
            Heading(t("settings.section.development")),
            Toggle(t("settings.debug.perf"), t("settings.debug.perf_sub"), { cfg.debugPerfOverlay }) { cfg.debugPerfOverlay = it },
            Toggle(t("settings.debug.dirty"), t("settings.debug.dirty_sub"), { cfg.debugDirtyRegions }) { cfg.debugDirtyRegions = it },
            if (HwuiDebug.available) Toggle(t("settings.debug.overdraw"), t("settings.debug.overdraw_sub"), { cfg.debugOverdraw }) { cfg.debugOverdraw = it }
            else if (BuildConfig.PLAY) null // no box shell to ask for
            else Action(t("settings.debug.overdraw"), t("settings.debug.needs_shell"), t("common.off"), chevron = false, run = null),
        )
    }
}
