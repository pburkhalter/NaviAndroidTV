package ch.pburkhalter.navitv.host

import ch.pburkhalter.navitv.nav.Destination
import ch.pburkhalter.navitv.nav.Nav

/**
 * The launcher's page stack (docs/navigation.md): the pages built so far, the one shown, and the history Back walks
 * (pages open on top of each other, Back returns). It decides what shows; what that looks like (fades, background,
 * focus, sounds) is its [Display]'s. Pages hear when they are opened, shown and hidden, shown only while Navi is in front ([started] …
 * [stopped]): a page switched to while Navi is behind another app starts nothing until Navi is back. Main thread;
 * unit-tested with fake pages.
 */
class Navigator<P : Navigator.Page>(
    private val display: Display<P>,
    private val build: (String) -> P,
    /** Whether a destination exists now (its plugin, `ui.navHide`): [Nav.available]. */
    private val available: (Destination) -> Boolean,
) {
    /** What the navigator needs of a page. */
    interface Page {
        val key: String
        /** Leaves for good once hidden (a pairing request): dropped from [pages] and the history. */
        val oneShot: Boolean
        /** Opened by going to it (not by Back, not by Navi coming back to the front). */
        fun onOpen()
        fun onShow()
        fun onHide()
        /** True when the page handled Back itself (closing a tab). */
        fun onBack(): Boolean
        fun showSection(section: String)
    }

    /** Where the focus goes when a page is shown: its last focus, its default focus, or nowhere (it stays where it is). */
    enum class Focus { LAST, DEFAULT, NONE }

    /** What showing a page means on screen. */
    interface Display<P> {
        /** [p]'s default focus. */
        fun focusIn(p: P)
        /** [old] is about to leave the screen: where its focus was is kept. */
        fun leaving(old: P)
        /** [old] leaves the screen (a fade with [animate]); [remove]: its views go for good. */
        fun hide(old: P, animate: Boolean, remove: Boolean)
        /** [p] comes onto the screen (a fade with [animate]). */
        fun reveal(p: P, animate: Boolean)
        /** [p] is the current page now: the header, the sound ([back]: Back's), music, background. */
        fun shown(p: P, first: Boolean, animate: Boolean, back: Boolean)
        /** Puts the focus into [p] as [focus] says. */
        fun focus(p: P, focus: Focus)
        /** Start with nothing selected (the fairy at her home point). */
        fun park()
    }

    lateinit var start: P
        private set
    private val built = HashMap<String, P>()
    /** Every page built so far (shown, hidden, built ahead). */
    val pages: Collection<P> get() = built.values
    private val history = ArrayList<P>()
    /** The pages Back walks through, oldest first (a test seam: NavigatorTest reads the history through it). */
    val backStack: List<P> get() = history
    var current: P? = null
        private set
    /** Navi is in front: pages are shown and hidden only then. */
    var visible = false
        private set
    private var goingBack = false

    /** Shows [start] as the first page. */
    fun begin(start: P) {
        this.start = start
        built[start.key] = start
        show(start, animate = false)
    }

    fun isBuilt(key: String) = built.containsKey(key)

    /** Builds page [key] without showing it ([add] keeps it). */
    fun make(key: String): P = build(key)

    /** Keeps [p] (built ahead) as page [key]. */
    fun add(key: String, p: P) { built[key] = p }

    private fun page(key: String): P = built.getOrPut(key) { make(key) }

    /** Opens a page; Back returns to the page we came from. [focus]: where it was (default), or its default focus. */
    fun open(key: String, focus: Focus = Focus.LAST) {
        val s = page(key)
        val c = current
        if (c != null && c !== s) {
            history.remove(s)
            history += c
        }
        show(s, focus = focus)
    }

    /** One page back (Start when there is no history), without asking the page. */
    fun back() {
        goingBack = true
        val prev = if (history.isEmpty()) start else history.removeAt(history.size - 1)
        show(prev)
    }

    /**
     * Goes to a destination of the navigation model ([Nav]): a page or one of Ansehen's sections, like [open] (Back
     * returns); a section is shown on its page. A destination that is not available (live TV without its plugin,
     * switched off) falls back to its parent, else to Start. False when [key] is no destination (subpages: [open]).
     */
    fun navigate(key: String, focus: Focus = Focus.DEFAULT): Boolean {
        var d = Nav.get(key) ?: return false
        if (!available(d)) d = d.parent?.let { Nav.get(it) }?.takeIf { available(it) } ?: Nav.get(Nav.START) ?: return false
        go(d, focus)
        return true
    }

    /** Shows [d] (known to be available). */
    private fun go(d: Destination, focus: Focus) {
        if (d.key == Nav.START) return goHome()
        val s = page(d.screen)
        d.section?.let { s.showSection(it) }
        if (current !== s) {
            // A section shows other content than the page was left with: its default focus (the page's last focus
            // belongs to the section shown before, V8).
            open(d.screen, if (d.section != null && focus != Focus.NONE) Focus.DEFAULT else Focus.LAST)
        } else if (focus != Focus.NONE) display.focusIn(s)
    }

    fun goHome() {
        history.clear()
        show(start)
    }

    /** From outside (API, Menu key mapping, a deep link): [key] without the way that led to the current page. */
    fun enter(key: String) {
        if (key == Nav.START) goHome()
        else { history.clear(); if (!navigate(key)) open(key) }
    }

    fun show(s: P, animate: Boolean = true, focus: Focus = Focus.LAST) {
        val old = current
        val first = old == null
        if (old === s) {
            if (focus != Focus.NONE) display.focusIn(s)
            return
        }
        if (old != null) {
            display.leaving(old)
            // While Navi is stopped its page was hidden in [stopped] already (the next one shows in [started]).
            if (visible) old.onHide()
            // A page of one request (a pairing, a phone page for one service) leaves for good once hidden.
            val gone = old.oneShot
            if (gone) { if (built[old.key] === old) built.remove(old.key); history.remove(old) }
            display.hide(old, animate, remove = gone)
        }
        display.reveal(s, animate)
        current = s
        val back = goingBack
        goingBack = false
        display.shown(s, first, animate, back)
        if (!back) s.onOpen()
        if (visible) s.onShow()
        display.focus(s, focus)
    }

    /** What the remote's Back does: the page's own Back first, then one page back. */
    fun goBack() {
        val c = current ?: return
        if (c.onBack()) return
        if (c !== start) back()
        // On Start, Back deselects: nothing focused, the fairy returns to her home point.
        else display.park()
    }

    /**
     * Navi came to the front: the current page shows (also one switched to while Navi was stopped). The activity calls
     * this once the intent that brought it there was handled (the Menu key goes to Start first), so only the page that
     * really shows starts its work.
     */
    fun started() {
        if (visible) return
        visible = true
        current?.onShow()
    }

    /**
     * Navi left the front: the current page hides (its polling stops; the foreground service keeps the process). Not
     * when it never showed.
     */
    fun stopped() {
        if (!visible) return
        visible = false
        current?.onHide()
    }
}
