package ch.pburkhalter.navitv.host

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.FrameLayout

/**
 * A place on the way from Start to what shows ([Screen.crumbs]): its name and how to go back there. The Fokus design
 * draws them as its path („Home · Serien · Nordlicht“, docs/designs.md → Fokus).
 */
class Crumb(val label: String, val go: () -> Unit)

/**
 * One entry of a page's section switch ([Screen.sections]): its name and what choosing it does; [go] gets the view
 * that was chosen (a sheet opened from it returns its focus there). Design-neutral: Fokus draws the entries in the
 * middle of its header line, another design may draw them its own way or not at all.
 */
class Section(val label: String, val go: (View) -> Unit)

/** A page's section switch as it stands now: its [entries] and the [active] one's index (−1: none). */
class Sections(val entries: List<Section>, val active: Int)

/**
 * A full-screen page: a destination's page under the header's tools, or a subpage
 * ([ch.pburkhalter.navitv.ui.subpages.SubpageScreen]). Built lazily on first show (or ahead, [Prebuilder]), then kept.
 */
abstract class Screen(val act: PageActivity) : Navigator.Page {
    abstract override val key: String
    abstract val root: View
    var lastFocus: View? = null

    abstract fun defaultFocus(): View?

    /** Start opens with its primary action focused when the selected layout has one. */
    open val startFocused: Boolean get() = false

    /**
     * The art behind the page ([ch.pburkhalter.navitv.theme.ThemeArt]: an art name of the design, or `img:<url>`, an
     * item's picture), baked behind it; null = the page's own art ([ch.pburkhalter.navitv.theme.Theme.pages]).
     */
    open val art: String? get() = null
    /** A full-screen view (the music player, HDMI) or a subpage: no header tools over it. */
    open val fullscreen: Boolean get() = false
    /** Where Down from the header's tools goes; null: the nearest view below them. */
    open fun headerDown(): View? = null

    /** The way from Start to this page's current view, Start not included (a destination: its title). */
    open fun crumbs(): List<Crumb> = ch.pburkhalter.navitv.nav.Nav.get(key)?.let { d -> listOf(Crumb(d.title()) {}) }.orEmpty()

    /** The page's looks as they show now (a design's header opens them: Fokus's view tool); null = none. */
    open fun views(): (() -> Unit)? = null

    /**
     * The sections the page switches between as they stand now (Ansehen's Filme · Serien · …, Musik's library), for
     * a design's header to draw; null = none at this view (a details view, a design that draws its own switch).
     */
    open fun sections(): Sections? = null

    /** Built ahead of time (idle after start): load data now, so the first opening is instant. */
    open fun prepare() {}
    /**
     * Built ahead, after [prepare]: decodes the pictures the page's first steps show besides the first one (Spielen:
     * every console's art for its hero) and draws them once with the page's GPU frame ([Prebuilder]), so the
     * first move onto one neither waits for its decode nor pays its first draw. [done] on the main thread when they are
     * there (at once when there are none).
     */
    open fun warmPictures(done: () -> Unit) = done()
    /**
     * The page is opened by going to it (not by Back, not by Navi coming to the front again): a page with steps starts
     * over. Runs before [onShow].
     */
    override fun onOpen() {}
    /** On screen while Navi is in front (again after another app); [onHide] when it leaves the screen or Navi stops. */
    override fun onShow() {}
    override fun onHide() {}
    /** A page of one request (a pairing, a phone page for one service): dropped (views and all) once it is left. */
    override val oneShot = false
    /** Return true when the page handled Back itself (e.g. closing a tab). */
    override fun onBack(): Boolean = false
    /** Shows a section of the page (Ansehen: "for_you", "live" …). */
    override fun showSection(section: String) {}
    /**
     * The control API's navigate (docs/api.md → Navigation): a view of the page — Zuhause "overview"/"all",
     * Filme/Serien "poster", "wide", "list", "compact" (their Alle overview, which reads the look from the config).
     * False when the page has no such view.
     */
    open fun showView(view: String): Boolean = false
    /** The control API's navigate: library item [itemId]'s details page; false when the page has none. */
    open fun showItem(itemId: String): Boolean = false
    /**
     * Whether the page is still loading what its first frames show (Start: every card's first answer and its pictures,
     * drawn); then [whenLoaded] runs once, on the main thread. False: loaded now, [whenLoaded] is not kept.
     */
    open fun loading(whenLoaded: () -> Unit): Boolean = false
    /** The hour changed (Start's greeting follows the time of day). */
    open fun onHour(hour: Int) {}
    /**
     * Memory is short or the page is hidden for long: its decoded pictures go (they come again when it shows). Cheap;
     * main thread; nothing while the page is on screen.
     */
    open fun dropPictures() {}
}

/** Root container of a page: no overlapping-rendering layer, so fading it costs no offscreen buffer. */
@SuppressLint("ViewConstructor")
open class PageLayout(ctx: Context) : FrameLayout(ctx) {
    override fun hasOverlappingRendering() = false
}
