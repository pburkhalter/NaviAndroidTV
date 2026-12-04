package ch.pburkhalter.navitv.ui.pages

import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackScreen

/**
 * Ansehen (docs/design.md → Ansehen; design views 01/02 library, 21/22 all, 23/24 genres, 55… genre results,
 * 11 details, 12/58/59 episodes, 19 empty list, 43 loading): one screen with a stack of views. The first is the library
 * with the section switch (Filme · Serien · Anfragen · Live-TV, those available) and the tabs (Für dich · Alle · Genres ·
 * Liste); a tab, a card or "Details" pushes a view, Back pops it and restores its focus, Back on the library leaves
 * Ansehen. Data only through [MediaRepo]; the background follows the view's selected item (baked by the kit).
 */
open class WatchScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "watch"
    private val library = LibraryPage(this)

    init {
        begin(library)
        // A section switched on or off while Ansehen shows (the API): the switch follows at once.
        Config.get(act).onChange(act) { if (act.current === this) library.syncSections() }
    }

    /** Built ahead: Für dich's data, and the series details' view (made now, so its first push makes no views). */
    override fun prepare() {
        library.load()
        buildAhead(SeriesPage::class.java) { SeriesPage(this) }
    }

    override fun onShow() {
        super.onShow()
        // The sections follow what is set up meanwhile (a library connected, live TV, `ui.navHide`).
        library.syncSections()
        library.refresh()
    }

    override fun showSection(section: String) {
        popToFirst()
        // A section that came since the page was last shown (Seerr signed in, live TV set up): the switch knows it first.
        library.syncSections()
        library.showSection(if (section == Nav.WATCH_DEFAULT || section == Nav.WATCH) null else section)
        if (act.current === this) { library.focusDefault(); act.refreshBackground() }
    }

    override fun home(section: String) = showSection(section)

    /** The API's view of Filme/Serien: their Alle overview (it opens in the look the config keeps for the library). */
    override fun showView(view: String): Boolean = view in LibraryView.Look.entries.map { it.id } && library.openAll()

    /** The API's item: a movie's details, a series' details (c1), an episode in its series' episodes, over the library. */
    override fun showItem(itemId: String): Boolean {
        MediaRepo.details(act, itemId) { d ->
            val item = d?.item ?: return@details
            popToFirst()
            openDetails(this, item)
        }
        return true
    }
}

/** A card opens: a movie its details, a series its details (owner 2026-11-29, E1), an episode (or anything else) plays. */
internal fun openItem(host: StackHost, item: MediaItem) {
    if (item.kind == MediaKind.MOVIE && host.openItem(item)) return
    when (item.kind) {
        MediaKind.MOVIE -> host.push(host.page(DetailsPage::class.java) { DetailsPage(host) }.also { it.bind(item) })
        MediaKind.SERIES -> openSeries(host, item)
        else -> host.main.playMedia(item.id, null)
    }
}
