package ch.pburkhalter.navitv.ui.kit

import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.content.Notifications
import ch.pburkhalter.navitv.content.NotifyEntry
import ch.pburkhalter.navitv.content.NotifyFilter
import ch.pburkhalter.navitv.content.ProblemKind
import ch.pburkhalter.navitv.content.Profiles
import ch.pburkhalter.navitv.content.ServiceProblem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.host.Ticker
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.update.Updater

/**
 * The bell's behaviour, the same in every design (owner 2026-12-04): a design's header makes the [BellTool] and its
 * [NotifyPanel] and hands both here ([attach]); this keeps the dot on the bell, polls through the activity's minute
 * ([Ticker]: only while Navi is in front), opens the list over the page (above the pages, under the header: the header
 * stays bright), marks it read, and acts on its rows: a title opens its details in the library, a problem runs its one
 * action. Back closes the list with the focus back on the bell; another page shown (the Menu key, the API) closes it.
 * Nothing pops up by itself.
 */
class NotifyBell private constructor(
    private val act: PageActivity,
    private val root: FrameLayout,
    private val header: View,
    val bell: BellTool,
    private val make: () -> NotifyPanel,
) : NotifyPanel.Actions {
    private var panel: NotifyPanel? = null
    private var openedOn: Screen? = null
    /** Every bell of this activity: the header's, and a page's own header (the full-screen Start, [addBell]). */
    private val bells = mutableListOf(bell)
    /** The bell that opened the list (the focus returns to it). */
    private var openedBy: BellTool = bell
    /** What was unread when the list opened (its rows keep their dots while it shows). */
    private val dots = HashSet<String>()

    init {
        wire(bell)
        Notifications.listen(this) { changed() }
        changed()
    }

    /** A page's own bell (a page with its own header: the full-screen Start) does the same as the header's. Once each. */
    fun addBell(b: BellTool) {
        if (b in bells) return
        bells += b
        wire(b)
        b.dot = bell.dot
    }

    private fun wire(b: BellTool) {
        b.onClick = { if (panel == null) open(b) else close(focusBell = true) }
    }

    /** The activity's minute (also at its start): the polling rule ([Notifications.tick]). */
    fun tick() = Notifications.tick(act)

    /** The header's profile initial was refreshed: perhaps another profile, whose bell is asked for at once. */
    fun profileMaybeChanged() {
        if (Notifications.profileMaybeChanged(act)) changed()
    }

    /** [s] is shown: a list opened over another page closes (the Menu key, a page opened through the API). */
    fun onShow(s: Screen) {
        if (panel != null && s !== openedOn) close(focusBell = false)
    }

    private fun changed() {
        val dot = Notifications.unread(act) > 0
        for (b in bells) b.dot = dot
        val p = panel ?: return
        val s = Notifications.snapshot(act)
        // New while the list shows: their rows get the dot too, and they are read at once.
        var fresh = false
        for (e in s.available) if (e.mine && !e.read && dots.add("r:${e.requestId}")) fresh = true
        p.bind(s, dots, p.focusedIndex().takeIf { it >= 0 } ?: NotifyPanel.FIRST_ROW)
        if (fresh || s.unread > 0) Notifications.markRead(act)
    }

    private fun open(by: BellTool) {
        val s = Notifications.snapshot(act)
        dots.clear()
        for (e in s.available) if (e.mine && !e.read) dots += "r:${e.requestId}"
        val p = make()
        p.actions = this
        p.names = { account -> nameOf(account) }
        root.addView(p, root.indexOfChild(header), FrameLayout.LayoutParams(-1, -1))
        panel = p
        openedOn = act.current
        openedBy = by
        by.open = true
        p.bind(s, dots, NotifyPanel.FIRST_ROW)
        Notifications.markRead(act)
        Notifications.refresh(act, "open")
    }

    private fun close(focusBell: Boolean) {
        val p = panel ?: return
        panel = null
        openedOn = null
        openedBy.open = false
        val hadFocus = p.hasFocus()
        root.removeView(p)
        if (focusBell || hadFocus) openedBy.requestFocus()
    }

    // ---- the rows ---------------------------------------------------------------------------------------------------

    /** OK on a title: its details in the library (the path a search hit takes); the list closes. */
    override fun openTitle(e: NotifyEntry) {
        val id = e.libraryId
        if (id == null || !MediaRepo.ready(act)) { act.toast(t("notify.not_in_library", e.title)); return }
        close(focusBell = false)
        val section = if (e.kind == MediaKind.SERIES) "series" else "movies"
        if (!act.navigate(section)) act.navigate(Nav.WATCH)
        act.current?.showItem(id)
    }

    /** OK on a problem: a login opens its setup, anything else is asked again now (the row goes once it answers). */
    override fun problem(p: ServiceProblem) {
        val route = p.setupRoute
        if (p.kind == ProblemKind.LOGIN && route != null) {
            close(focusBell = false)
            act.open(route)
            return
        }
        Notifications.refresh(act, "retry")
    }

    /** OK on a new Navi: the list closes and the update installs the best way it can (update/Updater). */
    override fun update() {
        close(focusBell = false)
        Updater.installNow(act)
    }

    override fun filter(f: NotifyFilter) = Notifications.setFilter(act, f)

    override fun clear() { Notifications.clear(act) }

    override fun close() = close(focusBell = true)

    /** A library account's Navi profile name (the header's own list of profiles; no network). */
    private fun nameOf(account: String): String? {
        if (account.isEmpty()) return null
        val norm = account.replace("-", "").lowercase()
        return Profiles.known.firstOrNull { it.id.replace("-", "").lowercase() == norm }?.firstName
    }

    companion object {
        /**
         * Wires [bell] (in [header], a child of [root]) with the panel [make] builds; [ticker] drives the polling. One
         * per activity.
         */
        fun attach(act: PageActivity, root: FrameLayout, header: View, bell: BellTool, ticker: Ticker, make: () -> NotifyPanel): NotifyBell =
            NotifyBell(act, root, header, bell, make).also { b -> ticker.listen { b.tick() } }
    }
}
