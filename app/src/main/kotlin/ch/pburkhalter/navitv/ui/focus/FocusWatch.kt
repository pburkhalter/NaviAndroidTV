package ch.pburkhalter.navitv.ui.focus

import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.host.Crumb
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.host.Section
import ch.pburkhalter.navitv.host.Sections
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.pages.LibraryView
import ch.pburkhalter.navitv.ui.pages.openDetails
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackScreen

/** Fokus's Ansehen (docs/designs.md → Fokus). */
internal fun focusWatch(act: PageActivity, th: Theme): Screen? = FocusWatchScreen(act, th)

/**
 * Ansehen in Fokus: its first view is the page of rows ([FocusAnsehenPage]) whose labels open the sections; a section
 * is a view of its own over it — Filme and Serien their titles by genre ([FocusAllPage]), Live-TV the guide
 * ([FocusLivePage]), Anfragen ([FocusRequestsPage]). The header chooser switches between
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
        val section = stack.getOrNull(1).let { it is FocusAllPage || it is FocusLivePage || it is FocusRequestsPage }
        return if (section && stack.size > 2 && all.size > 1) all.drop(1) else all
    }

    /** Fokus's header switches between the sections: For you, then every section Ansehen shows (only above a title). */
    override fun sections(): Sections? {
        if (stack.size > 2) return null
        val active = when (val page = top) {
            is FocusAnsehenPage -> null
            is FocusAllPage -> page.sectionKey
            is FocusLivePage -> LIVE
            is FocusRequestsPage -> REQUESTS
            else -> return null
        }
        val destinations = Nav.watchSections(Config.get(act))
        if (destinations.isEmpty()) return null
        val index = destinations.indexOfFirst { it.key == active } + 1
        val start = Section(t("watch.tab.for_you")) {
            popToFirst()
            rows.focusDefault()
        }
        val items = listOf(start) + destinations.map { destination ->
            Section(destination.title()) {
                if (destination.key == active) top.focusDefault()
                else switchSection(destination.key)
            }
        }
        return Sections(items, index)
    }

    override fun headerDown() = top.headerDown() ?: top.defaultFocus()

    private fun switchSection(section: String) {
        // Filme ↔ Serien: the overview on top shows the other library itself (replace takes the same view), so no second
        // overview is made in the key's frame nor left behind (2026-12-05).
        val all = top as? FocusAllPage
        if (all != null && (section == MOVIES || section == SERIES)) {
            all.show(if (section == SERIES) MediaKind.SERIES else MediaKind.MOVIE)
            replace(all)
            return
        }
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

    /** The API's item: its details (an episode: its series' details on Folgen, at that episode) over the rows. */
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
        const val REQUESTS = "requests"
    }
}

/**
 * A title's Fokus view on any page's stack (Ansehen, Suche, Home …: [ch.pburkhalter.navitv.theme.DesignKit.openItem]): a
 * film's or series' details; an episode its series' details on Folgen at that episode (owner 2026-12-06, variant E: the
 * episodes page of its own went into the details), once the series is known.
 */
internal fun focusOpenItem(host: StackHost, item: MediaItem): Boolean = when (item.kind) {
    MediaKind.MOVIE, MediaKind.SERIES -> {
        host.push(host.page(FocusDetailsPage::class.java) { FocusDetailsPage(host) }.also { it.bind(item) })
        true
    }
    MediaKind.EPISODE -> item.seriesId?.let { sid ->
        MediaRepo.details(host.main, sid) { d ->
            val series = d?.item ?: return@details
            host.push(host.page(FocusDetailsPage::class.java) { FocusDetailsPage(host) }.also { it.bind(series, FocusDetailsPage.Tab.EPISODES, item) })
        }
        true
    } ?: false
    else -> false
}

/** A series' episodes ([ch.pburkhalter.navitv.theme.DesignKit.openEpisodes]): its details on Folgen. */
internal fun focusOpenEpisodes(host: StackHost, series: MediaItem): Boolean {
    host.push(host.page(FocusDetailsPage::class.java) { FocusDetailsPage(host) }.also { it.bind(series, FocusDetailsPage.Tab.EPISODES) })
    return true
}

internal fun focusOpenAll(host: StackHost, kind: MediaKind): Boolean {
    host.push(host.page(FocusAllPage::class.java) { FocusAllPage(host) }.also { it.show(kind) })
    return true
}
