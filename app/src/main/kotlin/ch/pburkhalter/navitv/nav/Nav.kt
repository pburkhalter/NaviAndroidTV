package ch.pburkhalter.navitv.nav

import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.plugins.PluginRegistry

/**
 * One place in Navi the user can go to (docs/navigation.md): a page, or a section of a page (Ansehen's sections).
 * The same list feeds Start's entries, Ansehen's section switch, Einstellungen → Bereiche, the Menu key (`navi:<key>`)
 * and the API's navigate, so a destination added or hidden here is added or hidden everywhere.
 */
class Destination(
    val key: String,
    /** The page that shows it ([ch.pburkhalter.navitv.host.Screen.key]). */
    val screen: String,
    /** The section of that page (one of Ansehen's sections); null = the page itself. */
    val section: String?,
    /** Texts are getters: they are read where they are shown (built once per process, like every UI text). */
    val title: () -> String,
    val subtitle: () -> String,
    /** The destination it belongs to (Ansehen for its sections). */
    val parent: String? = null,
    /** Whether it exists right now (plugins: live TV only with a usable live TV plugin, …). */
    val available: () -> Boolean = { true },
    /** Why it does not exist when [available] says no (a short line for Einstellungen → Bereiche); "" = nothing to say. */
    val missing: () -> String = { "" },
    /** One short line for Start's cards ("Filme, Serien und Live-TV"); pages on Start only. */
    val startSubtitle: () -> String = subtitle,
)

/** One entry of Start (docs/navigation.md → Start): a top-level destination with the texts its card draws from. */
class StartEntry(val key: String, val title: String, val subtitle: String)

object Nav {
    const val START = "start"
    const val WATCH = "watch"
    /** Not a section of its own: Für dich is the first tab of Filme and Serien, so it stands for Ansehen. */
    const val WATCH_DEFAULT = "for_you"

    /** Ansehen's own sections in the order its switch shows them (the design's): Für dich is none of them. */
    val WATCH_SECTIONS = listOf("movies", "series", "requests", "live")

    /** The Apps page (owner 2026-12-04: out of Ansehen, a page of its own; docs/navigation.md → Apps). */
    const val APPS = "apps"

    /** The pages that are always there (`ui.navHide` cannot hide them, Einstellungen → Bereiche does not list them). */
    val FIXED = setOf(START, "settings")

    private val hasLibrary = { PluginRegistry.media() != null }
    private val noLibrary = { t("settings.areas.no_library") }

    /** Every destination. Sections follow their page. */
    val all: List<Destination> by lazy {
        listOf(
            Destination(START, "start", null, { t("nav.start") }, { t("nav.start.subtitle") }),
            Destination(WATCH, "watch", null, { t("nav.watch") }, { t("watch.subtitle") },
                startSubtitle = { t("nav.watch.start") }),
            Destination("for_you", "watch", "for_you", { t("watch.tab.for_you") }, { t("nav.for_you.subtitle") },
                parent = WATCH),
            Destination("live", "watch", "live", { t("watch.tab.live") }, { t("nav.live.subtitle") },
                parent = WATCH, available = { PluginRegistry.liveTvReady() != null }, missing = { t("settings.areas.no_live") }),
            Destination("movies", "watch", "movies", { t("watch.tab.movies") }, { t("nav.movies.subtitle") },
                parent = WATCH, available = hasLibrary, missing = noLibrary),
            Destination("series", "watch", "series", { t("watch.tab.series") }, { t("nav.series.subtitle") },
                parent = WATCH, available = hasLibrary, missing = noLibrary),
            // H2 (owner 2026-11-29): only while the request service (Seerr) is set up and ready.
            Destination("requests", "watch", "requests", { t("watch.tab.requests") }, { t("nav.requests.subtitle") },
                parent = WATCH, available = { ch.pburkhalter.navitv.content.RequestsRepo.ready() },
                missing = { t("settings.areas.no_requests") }),
            Destination("music", "music", null, { t("nav.music") }, { t("music.subtitle") },
                startSubtitle = { t("nav.music.start") }),
            Destination("play", "play", null, { t("nav.play") }, { t("play.subtitle") },
                startSubtitle = { t("nav.play.start") }),
            // Apps between Spielen and Zuhause (owner 2026-12-04).
            Destination(APPS, APPS, null, { t("nav.apps") }, { t("apps.subtitle") },
                startSubtitle = { t("nav.apps.start") }),
            Destination("home", "home", null, { t("nav.home") }, { t("home.subtitle") },
                startSubtitle = { t("nav.home.start") }),
            Destination("settings", "settings", null, { t("settings.title") }, { t("settings.subtitle") },
                startSubtitle = { t("nav.settings.start") }),
        )
    }

    /** All keys, for the API (navigate) and the MCP tool's options. */
    val keys: List<String> get() = all.map { it.key }

    fun get(key: String): Destination? = all.firstOrNull { it.key == key }

    /**
     * Usable now (docs/navigation.md → Areas): its plugin is there and the config hides neither it nor the page it
     * belongs to (`ui.navHide`; Start and Einstellungen cannot be hidden). A page with sections exists while one of its
     * own sections does: Ansehen with all of them switched off is gone. Für dich stands for its page.
     */
    fun available(d: Destination, cfg: Config): Boolean = available(d, cfg.navHidden)

    /** [available] with the hidden keys [hidden] (config `ui.navHide`). */
    fun available(d: Destination, hidden: Collection<String>): Boolean {
        if (d.key in FIXED) return true
        if (!d.available() || d.key in hidden) return false
        val page = d.parent?.let { get(it) }
        if (page != null) return page.key !in hidden && (ownSection(d) || available(page, hidden))
        val sections = all.filter { it.parent == d.key }
        return sections.isEmpty() || sections.any { ownSection(it) && available(it, hidden) }
    }

    /** Not Für dich ([WATCH_DEFAULT], it stands for Ansehen). */
    private fun ownSection(d: Destination) = d.parent != WATCH || d.key in WATCH_SECTIONS

    /**
     * What Einstellungen → Allgemein → Bereiche switches, in this order: Ansehen's own sections, then the pages. Not
     * Start and Einstellungen, nor a page with sections (Ansehen goes when all of its sections are off).
     */
    fun switchable(): List<Destination> = all.filter { d -> d.key !in FIXED && all.none { it.parent == d.key } && ownSection(d) }

    /** Whether [key] is switched on: neither it nor its page is in [hidden] (whether it exists is [available]'s). */
    fun shown(key: String, hidden: Collection<String>): Boolean = key !in hidden && get(key)?.parent?.let { it !in hidden } != false

    /**
     * `ui.navHide` after switching [key] on or off. On also brings back the page it belongs to (an API client may have
     * hidden all of Ansehen); Start and Einstellungen stay as they are.
     */
    fun withHidden(hidden: List<String>, key: String, on: Boolean): List<String> {
        if (key in FIXED) return hidden
        val parent = get(key)?.parent
        return when {
            on -> hidden.filter { it != key && it != parent }
            key in hidden -> hidden
            else -> hidden + key
        }
    }

    /** Ansehen's own sections that exist now, in the order of its switch ([WATCH_SECTIONS]). */
    fun watchSections(cfg: Config): List<Destination> = WATCH_SECTIONS.mapNotNull { get(it) }.filter { available(it, cfg) }

    /**
     * Ansehen's sections Start may show as cards of their own (owner 2026-11-29: Filme and Serien beside the Ansehen
     * card, chosen by the person; off by default).
     */
    val START_SECTIONS = setOf("movies", "series")

    /**
     * What config `start` may list: the top-level pages but Start, and [START_SECTIONS] (a `PATCH` with anything else
     * is refused).
     */
    val startKeys: List<String> get() = all.filter { it.parent == null && it.key != START || it.key in START_SECTIONS }.map { it.key }

    /** Start's entries (its cards, config `ui.startStyle`): config `start`, top-level pages and [START_SECTIONS] only. */
    fun startEntries(cfg: Config): List<StartEntry> =
        cfg.startPages.mapNotNull { k -> get(k)?.takeIf { it.key in startKeys && available(it, cfg) } }
            .map { StartEntry(it.key, it.title(), it.startSubtitle()) }
}
