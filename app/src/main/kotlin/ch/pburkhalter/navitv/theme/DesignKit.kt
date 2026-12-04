package ch.pburkhalter.navitv.theme

import android.widget.FrameLayout
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.RequestTitle
import ch.pburkhalter.navitv.data.Backgrounds
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.host.Ticker
import ch.pburkhalter.navitv.ui.kit.NotifyBell
import ch.pburkhalter.navitv.ui.stack.StackHost

/**
 * What differs per design (docs/designs.md → DesignKit): its pages and their layout, the background behind each page
 * and what samples it, and the design-wide chrome (the header's tools). The activity keeps the page stack, Back, the
 * Menu key, focus parking, API navigation, sounds and the fairy; the data comes from the same `content/` repositories
 * and `summary/` sources for every design, and the subpages (wizard, phone page, pairing, setup) are shared
 * ([ch.pburkhalter.navitv.host.Subpages]). A new design = one kit and one `assets/designs/<id>/design.json`, listed in
 * [Designs]. One kit per activity (it holds that activity's header).
 */
interface DesignKit {
    /** The design's tokens in the chosen mode ([Theme.get]). */
    val theme: Theme

    /** The Start page. */
    fun start(act: PageActivity): Screen

    /** The design's page for [key] (a destination's page, search, profile), or null: a subpage. */
    fun screen(act: PageActivity, key: String): Screen?

    /** The background key ([Backgrounds.load], [ThemeArt]) behind [s] (null: Start's). */
    fun backgroundKey(s: Screen?): String

    /** Over a bright background the fairy is drawn normally, over a dark one additively (she glows). */
    fun isBright(key: String?): Boolean

    /** Adds the design-wide views above the pages and below the fairy, once in onCreate; [ticker] drives a clock. */
    fun decorate(act: PageActivity, root: FrameLayout, ticker: Ticker) {}

    /** [s] is shown (header tools hide over full-screen views and the subpages). */
    fun onShow(s: Screen) {}

    /** [s] shows over [loaded]: what samples the background follows (a subpage's glass). */
    fun onBackground(s: Screen, loaded: Backgrounds.Loaded) {}

    /** The design's own view of [item]'s details pushed onto [host] (Fokus); false: the shared views. */
    fun openItem(host: StackHost, item: MediaItem): Boolean = false

    /** The design's own overview of every title of [kind] on [host]; false: the shared overview. */
    fun openAll(host: StackHost, kind: MediaKind): Boolean = false

    /** The design's own view of [series]' episodes on [host]; false: the shared episodes view. */
    fun openEpisodes(host: StackHost, series: MediaItem): Boolean = false

    /** The design's own page of [title], a title only the request service knows, on [host]; false: the shared page. */
    fun openRequestTitle(host: StackHost, title: RequestTitle): Boolean = false

    /** The views draw their own „‹ Zurück“ (Klar); false: the design leads back through its own header (Fokus's path). */
    val pageBack: Boolean get() = true

    /** The bell's behaviour ([NotifyBell]: one per activity), for a page with its own header to add its bell; null before [decorate]. */
    val notifications: NotifyBell? get() = null

    /** The profile tool shows the active profile's initial (after a profile change); nothing in a design without it. */
    fun profileInitial() {}

    /** Einstellungen at Dienste & Zugänge: the accounts (the picker's „Konten und Dienste“). */
    fun openServices(act: PageActivity) {
        if (act.navigate("settings")) act.current?.showSection("services")
    }

    /**
     * The header's section switch ([Screen.sections]) holds the focus: Back leaves the section's view (Fokus); false
     * in a design that draws no switch in its header.
     */
    fun sectionHasFocus(): Boolean = false

    /**
     * The header's active section entry while it shows ([Screen.sections]), where Back from a page's content goes
     * before it leaves the page (Fokus); null in a design that draws no switch in its header.
     */
    fun sectionPart(): android.view.View? = null

    /** Extra room of page [s] on each side (px; negative = wider): the shared subpages on the design's content edge. */
    fun pageInset(s: Screen): Int = 0
}
