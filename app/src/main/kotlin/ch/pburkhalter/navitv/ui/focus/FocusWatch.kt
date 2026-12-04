package ch.pburkhalter.navitv.ui.focus

import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.host.Crumb
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.pages.LibraryView
import ch.pburkhalter.navitv.ui.pages.StackHost
import ch.pburkhalter.navitv.ui.pages.StackScreen
import ch.pburkhalter.navitv.ui.pages.openDetails

/** Fokus's Ansehen (docs/designs.md → Fokus). */
internal fun focusWatch(act: PageActivity, th: Theme): Screen? = FocusWatchScreen(act, th)

/**
 * Ansehen in Fokus: its first view is the page of rows ([FocusAnsehenPage]) whose labels open the sections; a section
 * is a view of its own over it — Filme and Serien their titles by genre ([FocusAllPage]), Live-TV the guide
 * ([FocusLivePage]), Apps ([FocusAppsPage]), Anfragen ([FocusRequestsPage]). The header chooser switches between
 * sections. On their detail pages the breadcrumb path continues from the section.
 */
internal class FocusWatchScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "watch"
    private val rows = FocusAnsehenPage(this)

    init {
        begin(rows)
        // A section switched on or off while Ansehen shows (the API): the rows follow at once.
        Config.get(act).onChange(act) {
            if (act.current === this) {
                rows.syncSections()
                (top as? FocusAppsPage)?.loadApps()
                act.kit.onShow(this)
            }
        }
    }

    override fun prepare() = rows.load()

    override fun onShow() {
        super.onShow()
        rows.syncSections()
        rows.refresh()
    }

    /** A section over the rows stands for Ansehen in the path („Home · Serien · …“); a title opened from the rows keeps it. */
    override fun crumbs(): List<Crumb> {
        val all = super.crumbs()
        val section = stack.getOrNull(1).let { it is FocusAllPage || it is FocusLivePage || it is FocusAppsPage || it is FocusRequestsPage }
        return if (section && stack.size > 2 && all.size > 1) all.drop(1) else all
    }

    internal fun focusSelection(): FocusHeader.Selection? {
        if (stack.size > 2) return null
        val active = when (val page = top) {
            is FocusAnsehenPage -> null
            is FocusAllPage -> page.sectionKey
            is FocusLivePage -> LIVE
            is FocusAppsPage -> APPS
            is FocusRequestsPage -> REQUESTS
            else -> return null
        }
        val destinations = Nav.watchSections(Config.get(act))
        if (destinations.isEmpty()) return null
        val index = destinations.indexOfFirst { it.key == active } + 1
        val start = FocusHeader.Section(t("watch.tab.for_you")) {
            popToFirst()
            rows.focusDefault()
        }
        val items = listOf(start) + destinations.map { destination ->
            FocusHeader.Section(destination.title()) {
                if (destination.key == active) top.focusDefault()
                else switchSection(destination.key)
            }
        }
        return FocusHeader.Selection(items, index)
    }

    override fun headerDown() = top.headerDown() ?: top.defaultFocus()

    private fun switchSection(section: String) {
        val page = sectionPage(section) ?: return
        if (top === rows) push(page) else replace(page)
    }

    override fun showSection(section: String) {
        popToFirst()
        openSection(section)
        if (act.current === this) act.refreshBackground()
    }

    /** Opens a section from Ansehen or the API. */
    fun openSection(section: String) {
        val page = sectionPage(section)
        if (page != null) push(page) else rows.focusDefault()
    }

    private fun sectionPage(section: String) = when (section) {
        MOVIES, SERIES -> page(FocusAllPage::class.java) { FocusAllPage(this) }.also {
            it.show(if (section == SERIES) MediaKind.SERIES else MediaKind.MOVIE)
        }
        LIVE -> page(FocusLivePage::class.java) { FocusLivePage(this) }
        APPS -> page(FocusAppsPage::class.java) { FocusAppsPage(this) }
        REQUESTS -> page(FocusRequestsPage::class.java) { FocusRequestsPage(this) }
        else -> null
    }

    override fun home(section: String) = showSection(section)

    /** The API's view of Filme/Serien: their titles in that look. */
    override fun showView(view: String): Boolean {
        val look = LibraryView.Look.entries.firstOrNull { it.id == view } ?: return false
        val top = stack.lastOrNull() as? FocusAllPage ?: return false
        top.setLook(look)
        return true
    }

    /** The API's item: its details (an episode: its series' episodes) over the rows. */
    override fun showItem(itemId: String): Boolean {
        MediaRepo.details(act, itemId) { d ->
            val item = d?.item ?: return@details
            popToFirst()
            openDetails(this, item)
        }
        return true
    }

    companion object {
        const val MOVIES = "movies"
        const val SERIES = "series"
        const val LIVE = "live"
        const val APPS = "apps"
        const val REQUESTS = "requests"
    }
}

/** A title's Fokus view on any page's stack (Ansehen, Suche, Home …: [ch.pburkhalter.navitv.theme.DesignKit.openItem]). */
internal fun focusOpenItem(host: StackHost, item: MediaItem): Boolean = when (item.kind) {
    MediaKind.MOVIE, MediaKind.SERIES -> {
        host.push(host.page(FocusDetailsPage::class.java) { FocusDetailsPage(host) }.also { it.bind(item) })
        true
    }
    MediaKind.EPISODE -> item.seriesId?.let { sid ->
        host.push(host.page(FocusEpisodesPage::class.java) { FocusEpisodesPage(host) }.also { it.bind(sid, item.seriesName.orEmpty(), item) })
        true
    } ?: false
    else -> false
}

internal fun focusOpenEpisodes(host: StackHost, series: MediaItem): Boolean {
    host.push(host.page(FocusEpisodesPage::class.java) { FocusEpisodesPage(host) }.also { it.bind(series.id, series.title, null) })
    return true
}

internal fun focusOpenAll(host: StackHost, kind: MediaKind): Boolean {
    host.push(host.page(FocusAllPage::class.java) { FocusAllPage(host) }.also { it.show(kind) })
    return true
}
