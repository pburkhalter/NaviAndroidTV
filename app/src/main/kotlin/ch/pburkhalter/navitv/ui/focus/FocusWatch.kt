package ch.pburkhalter.navitv.ui.focus

import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.host.Crumb
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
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
 * ([FocusLivePage]), Apps ([FocusAppsPage]), Anfragen ([FocusRequestsPage]). The path leaves Ansehen out once a section
 * shows („Home · Serien · Nordlicht“, owner 2026-12-01); Back still goes through it.
 */
internal class FocusWatchScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "watch"
    private val rows = FocusAnsehenPage(this)

    init {
        begin(rows)
        // A section switched on or off while Ansehen shows (the API): the rows follow at once.
        Config.get(act).onChange(act) { if (act.current === this) rows.syncSections() }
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
        return if (section && all.size > 1) all.drop(1) else all
    }

    override fun showSection(section: String) {
        popToFirst()
        openSection(section)
        if (act.current === this) act.refreshBackground()
    }

    /** Pushes [section]'s view over the rows; Für dich (or Ansehen itself) is the rows. */
    fun openSection(section: String) {
        when (section) {
            MOVIES, SERIES -> focusOpenAll(this, if (section == SERIES) MediaKind.SERIES else MediaKind.MOVIE)
            LIVE -> push(page(FocusLivePage::class.java) { FocusLivePage(this) })
            APPS -> push(page(FocusAppsPage::class.java) { FocusAppsPage(this) })
            REQUESTS -> push(page(FocusRequestsPage::class.java) { FocusRequestsPage(this) })
            else -> rows.focusDefault()
        }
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
