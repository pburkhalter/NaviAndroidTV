package ch.pburkhalter.navitv.ui.stack

import android.annotation.SuppressLint
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.Ui
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.BellTool
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.HeaderTool
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.dropPicturesUnder
import ch.pburkhalter.navitv.ui.kit.focusLater
import ch.pburkhalter.navitv.ui.kit.rebindUnder
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.BackButton
import ch.pburkhalter.navitv.ui.pages.ChoicePill
import ch.pburkhalter.navitv.ui.pages.PanelSurface
import ch.pburkhalter.navitv.ui.pages.TabGroup
import ch.pburkhalter.navitv.util.Idle

/** What a [StackPage] needs from the screen that shows it (its stack of views). */
interface StackHost {
    val main: PageActivity
    val th: Theme
    /** Shows [page] on top; Back returns to the page below with its focus. */
    fun push(page: StackPage)
    /** A page of type [cls] to bind and [push]: a spare one that is not on the stack, else a new one from [make]. */
    fun <T : StackPage> page(cls: Class<T>, make: () -> T): T
    /** The top page wants another background (its selected item changed). */
    fun artChanged(page: StackPage)
    /** Back to the screen's first page, showing [section] (an empty list's "Filme entdecken"). */
    fun home(section: String)
    /**
     * A design's own view of [item]'s details (Fokus, from any page: [ch.pburkhalter.navitv.theme.DesignKit.openItem]);
     * false: the shared views ([ch.pburkhalter.navitv.ui.pages.openDetails]).
     */
    fun openItem(item: MediaItem): Boolean = main.kit.openItem(this, item)
    /** A design's own overview of every title of [kind] (Fokus); false: [ch.pburkhalter.navitv.ui.pages.OverviewPage]. */
    fun openAll(kind: MediaKind): Boolean = main.kit.openAll(this, kind)
    /** A design's own view of [series]' episodes (Fokus); false: [ch.pburkhalter.navitv.ui.pages.EpisodesPage]. */
    fun openEpisodes(series: MediaItem): Boolean = main.kit.openEpisodes(this, series)
}

/**
 * One view of a page (the design's views: library, all movies, details …), drawn on the design's canvas:
 * "‹ Zurück" at the top left, the page title and subtitle on one left axis (render.py: baselines 176 and 218).
 *
 * The stack itself (focus, sheets, pictures, Back to the top) names no design. Still Klar's: the helpers [back],
 * [tabGroup] and [heading] build Klar's views (`ui/pages`: [BackButton], [ChoicePill] in a [PanelSurface], Klar's title
 * baselines) and [unchosen] knows its „‹ Zurück“; a design of its own (Fokus) builds its chrome itself and only meets
 * them where it shows Klar's views.
 */
@SuppressLint("ViewConstructor")
abstract class StackPage(val host: StackHost) : FixedLayer(host.main) {
    protected val th: Theme = host.th
    protected val act: PageActivity get() = host.main
    /** The design's margin and content edges (px). */
    protected val m = th.margin
    protected val right = th.canvasW * th.scale - th.margin
    protected val contentW = right - m
    /** The focused view when the page was covered by another one (Back restores it). */
    var lastFocus: View? = null

    /** The view's own heading ([heading]): its title names the view in a path ([crumb]). */
    private var headingText: BaselineText? = null

    /**
     * The view's name in the way back ([StackScreen.crumbs], the Fokus design's path): its heading's title by default;
     * null = the view adds no place of its own.
     */
    open val crumb: String? get() = headingText?.text?.takeIf { it.isNotBlank() }

    /** The view's own looks (the Fokus header's view tool opens them, its „Darstellung“); null = none. */
    open val looks: (() -> Unit)? get() = null

    /** The background art of this view (see [ch.pburkhalter.navitv.host.Screen.art]). */
    open val art: String? get() = null
    /** A full-screen view without the header tools (see [ch.pburkhalter.navitv.host.Screen.fullscreen]). */
    open val fullscreen: Boolean get() = false

    /**
     * The view that takes the focus when this view comes up. A query: it moves nothing and changes nothing (callers ask
     * it more than once). When the real first focus is a cell of [content] that cannot take the focus yet (its cells are
     * laid out a frame or two after the view shows), a stand-in that can; [claimFocus] lets the cell take over.
     */
    abstract fun defaultFocus(): View?

    /** The recycling row or grid whose current cell is this view's first focus, if any. */
    protected open val content: Recycling? get() = null

    /**
     * Where Down from the header's tools goes: the chosen pill under them (the geometry picks whichever pill lies below
     * the tool, e.g. "Playlists" while "Alben" is chosen); null: the nearest view below.
     */
    open fun headerDown(): View? = null

    /** What held the focus while [content] was not ready ([claimFocus]). */
    private var standIn: View? = null

    /** Focuses [defaultFocus]; [content]'s current cell takes the focus over as soon as it can ([claimFocus]). */
    fun focusDefault() {
        val v = defaultFocus()
        (v ?: this).requestFocus()
        claimFocus(v)
    }

    /**
     * The focus was put on [placed] (here or by the activity, from [defaultFocus]): [content]'s current cell takes it
     * over as soon as it can take it (at once when it is laid out; when its items come later, as they arrive), unless
     * the person moved it meanwhile.
     */
    fun claimFocus(placed: View?) {
        standIn = placed
        claimKeyAt = Idle.lastKeyAt
        val c = content ?: return
        fun still() = content === c && isShown && unchosen() && unmoved()
        // An asynchronous first answer (the apps on a cold start) arrives after the view showed: the cell takes over then.
        if (c.count > 0) focusLater(c) { still() } else c.whenFilled { if (still()) focusLater(c) { still() } }
    }

    /** The last key when [claimFocus] placed the first focus. */
    private var claimKeyAt = 0L

    /**
     * The person has not taken the focus over since the view placed its first one ([claimFocus]): no key since (the press
     * that opened the view came before), or the focus still on the stand-in, or lost. Data that arrives later places the
     * first focus only then — not after the person went on to the header's search, its path or Back's way (2026-12-06).
     */
    protected fun unmoved(): Boolean {
        val f = act.root.findFocus()
        return Idle.lastKeyAt == claimKeyAt || f === standIn || f == null || !f.isShown
    }

    /**
     * The person has not placed the focus here yet: it is nowhere, in a hidden view, on the stand-in of [claimFocus], or
     * on "‹ Zurück" or a header tool (where Android puts it when the focused view goes away; since the bell stands first
     * among the tools, on the bell: a view opened before its grid was laid out kept the focus there, Zuhause's Szenen).
     */
    protected fun unchosen(): Boolean {
        val f = act.root.findFocus()
        return f == null || !f.isShown || f === standIn || f is BackButton || f is HeaderTool || f is BellTool
    }

    /** A view of a moment (the HDMI view, a scene's confirmation): it leaves the stack when its page is left. */
    open val transient: Boolean get() = false

    open fun onShown() {}
    open fun onHidden() {}

    /**
     * The library changed while this view is on top (the player's stop reached it after Navi came back, a mark from
     * elsewhere): what it shows of the library is asked again, in place. A view below sees it in [onShown].
     */
    open fun libraryChanged() {}

    /** Back on this view: true when it closed something of its own (a panel), so the view stays. */
    open fun dismiss(): Boolean = false

    /** The sheet open over this view (a card's options, a confirmation), null = none. */
    var sheet: Sheet? = null
        private set

    /** Opens [s] over this view (one at a time) with the focus on its first entry. */
    fun openSheet(s: Sheet) {
        closeSheet(focusBack = false)
        sheet = s
        addView(s, LayoutParams(-1, -1))
        (s.first() ?: s).requestFocus()
    }

    /**
     * Closes the open sheet ([focusBack]: the focus back on the item it belongs to); false when none is open. Back closes
     * it first ([StackScreen.onBack]); a view that is covered or leaves closes it without the focus.
     */
    fun closeSheet(focusBack: Boolean = true): Boolean {
        val s = sheet ?: return false
        sheet = null
        val had = s.findFocus() != null
        // The focus goes back before the sheet leaves: removed with the focus inside, Android would hand it to the
        // first focusable view meanwhile (a row's first card, whose row then forgot the card the sheet belongs to).
        if (focusBack && had && isShown) s.restoreFocus()
        removeView(s)
        s.onClosed()
        return true
    }

    /** The view's chooser that [backToTop] goes to: the chosen section, tab, season or view; null: none. */
    protected open fun chooser(): View? = headerDown()

    private val focusPos = IntArray(2)
    private val chooserPos = IntArray(2)

    /**
     * Back from deep in the view (owner 2026-11-25, „Zurück führt zuerst nach oben“): with the focus below the view's
     * [chooser], its list goes back to the start ([Recycling.toStart]) and the chooser takes the focus; true then. With
     * the focus on the chooser's line or above it, false: Back leaves the view as before.
     */
    fun backToTop(): Boolean {
        val to = chooser()?.takeIf { it.isShown } ?: return false
        val f = act.root.findFocus()?.takeIf { it !== to } ?: return false
        Ui.layoutPos(f, focusPos)
        Ui.layoutPos(to, chooserPos)
        if (focusPos[1] < chooserPos[1] + to.height) return false
        content?.toStart()
        return to.requestFocus()
    }

    /** Its pictures were dropped ([dropPictures]); they are loaded again when it shows ([restorePictures]). */
    private var picturesDropped = false

    /**
     * Drops the pictures of its items (it left the screen for good, became the pool's spare, or memory is trimmed), so
     * their HARDWARE bitmaps can be freed. Late answers may still bind into it; they find it hidden and request no focus.
     */
    fun dropPictures() {
        dropPicturesUnder(this)
        picturesDropped = true
    }

    /** It is bound anew (a spare handed out): its pictures come with the new data. */
    internal fun rebound() { picturesDropped = false }

    /** Before it shows: the pictures dropped meanwhile are loaded again ([reloadPictures]). */
    internal fun restorePictures() {
        if (!picturesDropped) return
        picturesDropped = false
        reloadPictures()
    }

    /** Loads the pictures again: every recycling row and grid rebinds; a view with pictures of its own adds them. */
    protected open fun reloadPictures() = rebindUnder(this)

    /**
     * Left/Right never jump up to "‹ Zurück": its pill starts left of the margin, so for Android it lies "left of"
     * everything on the margin (DESIGN.md: the arrows go to the spatially nearest element). Up reaches it.
     */
    override fun focusSearch(focused: View?, direction: Int): View? {
        val v = super.focusSearch(focused, direction)
        val sideways = direction == FOCUS_LEFT || direction == FOCUS_RIGHT
        return if (sideways && v is BackButton && focused != null && focused !is BackButton) focused else v
    }

    protected fun px(v: Float) = th.px(v)

    /**
     * "‹   Zurück" (render.py: baseline 80 at the margin); OK = the remote's Back. Full-screen views name what they show
     * instead ([label], "‹ Jetzt läuft") in [light] text.
     */
    protected fun back(label: String = t("common.back"), light: Boolean = false): BackButton {
        val b = BackButton(context, th, label)
        b.light = light
        b.onClick = { act.goBack() }
        // A design with a path of its own (Fokus) leads back there; the view keeps no „‹ Zurück“ of its own.
        if (!act.kit.pageBack) { b.visibility = View.GONE; b.isFocusable = false }
        val h = px(48f)
        val cy = px(80f) - b.text.textSize * 0.36f
        return item(b, m - px(BackButton.INSET), cy - h / 2, b.widthFor(), h)
    }

    /**
     * Tabs at the right end of the title line in one calm capsule (like Zuhause's switch, design 07) that ends at the
     * content's right edge, so the group's visible edge is the margin whatever is chosen (owner 2026-11-25: „rechts alle
     * Elemente auf einer Linie wie links“; idle tabs alone are only their label, which ended short of it). The tabs sit
     * side by side, each its bold label + 40 wide (nothing moves when one is chosen), the label centred.
     */
    protected fun tabGroup(labels: List<String>, y: Float = px(130f), left: Boolean = false, layer: FixedLayer = this): TabGroup {
        val bold = textPaint(th.caption, th.ink, 600)
        val ws = labels.map { bold.measureText(it) + px(40f) }
        // [left]: from the content's left edge (the series details' tabs under the actions, c1).
        var x = if (left) m else right - ws.sum()
        val back = layer.put(PanelSurface(context, th.calm, px(24f)), x, y, ws.sum(), px(48f))
        val pills = labels.mapIndexed { i, l -> layer.item(ChoicePill(context, th, l, th.chosen), x, y, ws[i], px(48f)).also { x += ws[i] } }
        return TabGroup(back, pills) {
            val now = pills.map { bold.measureText(it.label) + px(40f) }
            var at = if (left) m else right - now.sum()
            (back.layoutParams as FrameLayout.LayoutParams).let { lp -> lp.leftMargin = at.toInt(); lp.width = now.sum().toInt(); back.layoutParams = lp }
            pills.forEachIndexed { i, p -> layer.move(p, at, y); layer.resize(p, now[i]); at += now[i] }
        }
    }

    /**
     * The left edges of a row of [widths], [gap] apart, centred on the page whatever number there are (owner 2026-11-27:
     * Ansehen's switch was off-centre without Live-TV; render.py put its two pills from x 650): the switch on the title
     * line between the title and the tabs.
     */
    protected fun centred(widths: List<Float>, gap: Float = px(18f)): List<Float> {
        var x = (m + right - widths.sum() - gap * (widths.size - 1)) / 2
        return widths.map { w -> x.also { x += w + gap } }
    }

    /** The page title (title size, bold) and its subtitle (body, muted) at the design's baselines. */
    protected fun heading(title: String, subtitle: String, subBase: Float = 218f): Pair<BaselineText, BaselineText> =
        (text(textPaint(th.title, th.ink, 700), m, px(176f), contentW * 0.55f, text = title).also { headingText = it }) to
            text(textPaint(th.body, th.muted), m, px(subBase), contentW * 0.55f, text = subtitle)
}
