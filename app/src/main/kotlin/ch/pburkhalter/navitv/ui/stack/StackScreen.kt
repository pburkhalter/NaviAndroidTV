package ch.pburkhalter.navitv.ui.stack

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.host.Crumb
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.GlassCard
import ch.pburkhalter.navitv.ui.Sounds
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.Recycling

/**
 * A page made of a stack of views (Ansehen, Musik, Spielen): the first view stays, a card or an action pushes
 * one, Back pops it and restores its focus (a grid cell: its item, wherever the grid scrolled), Back on the first
 * view leaves the page. Views are reused from a pool of at most one spare per type (never one that is on the stack); a
 * popped view becomes the spare without its pictures (it is bound anew before it shows again), or, when its type has a
 * spare already, leaves the page; so going details → similar → details … and back never piles up hidden views or
 * pictures. A view of a moment ([StackPage.transient]: the HDMI view, a scene's confirmation) leaves the stack when the
 * page is left. The page's background and header follow the top view ([art], [fullscreen]).
 */
abstract class StackScreen(act: PageActivity, override val th: Theme) : Screen(act), StackHost {
    override val main: PageActivity get() = act
    protected val stack = ArrayList<StackPage>()
    private val spare = SparePool<StackPage>()
    private val layer = FixedLayer(act)
    override val root: View = layer
    override val art: String? get() = stack.lastOrNull()?.art
    override val fullscreen: Boolean get() = stack.lastOrNull()?.fullscreen == true
    protected val top: StackPage get() = stack.last()
    /** Views of a moment left the stack while the page was hidden: its header and focus follow when it shows. */
    private var unwound = false
    /** While the page shows: a change in the library reaches the view on top ([StackPage.libraryChanged]). */
    private var library: AutoCloseable? = null

    /** Puts the first view in place (from the subclass's init, once its view exists). */
    protected fun begin(first: StackPage) {
        layer.addView(first, FrameLayout.LayoutParams(-1, -1))
        stack += first
    }

    override fun defaultFocus(): View? = top.defaultFocus()

    override fun views(): (() -> Unit)? = top.looks

    /** The first view names the destination (its own [StackPage.crumb], else the destination's title), then every view above it that names itself. */
    override fun crumbs(): List<Crumb> {
        val out = ArrayList<Crumb>()
        val first = stack.firstOrNull()?.crumb ?: super.crumbs().firstOrNull()?.label
        first?.let { out += Crumb(it) { popToIndex(0) } }
        for (i in 1 until stack.size) stack[i].crumb?.let { l -> out += Crumb(l) { popToIndex(i) } }
        return out
    }

    /** Back to the [i]-th view of the stack (a part of the path chosen), one animated step. */
    fun popToIndex(i: Int) {
        if (i !in 0 until stack.size - 1) return
        while (stack.size > i + 2) retire(stack.removeAt(stack.size - 2))
        pop(animate = true)
    }

    override fun headerDown(): View? = top.headerDown()

    override fun onShow() {
        library?.close()
        library = MediaRepo.listen { top.libraryChanged() }
        shown(top)
        if (unwound) { unwound = false; changed(); restoreFocus(top) }
        // The activity puts the focus on [defaultFocus] (or where it was) right after this, and the page's data may bind
        // after this too: then a row not laid out yet takes the focus over from its stand-in.
        val placed = top.defaultFocus()
        layer.post { if (act.current === this) top.claimFocus(placed) }
    }

    override fun onHide() {
        library?.close()
        library = null
        if (top.sheet?.keepOnHide != true) top.closeSheet(focusBack = false)
        top.onHidden()
        // A view of a moment does not wait for the next visit (the HDMI view after the console started, a scene's
        // confirmation after the Menu key): it leaves with the views opened from it, the view below shows then, nothing
        // runs for those in between.
        val first = stack.indexOfFirst { it.transient }
        if (first < 1) return
        while (stack.size > first) retire(stack.removeAt(stack.size - 1))
        reveal(top)
        // The activity restores the page's focus from here when it shows the page again.
        lastFocus = top.lastFocus
        unwound = true
    }

    /** Close overlays first. From content, back focuses the header's section chooser before leaving the page. */
    override fun onBack(): Boolean {
        if (top.closeSheet()) return true
        if (act.kit.sectionHasFocus()) return pop(animate = true)
        if (top.dismiss()) return true
        if (top.hasFocus() && act.kit.sectionPart()?.requestFocus() == true) return true
        return top.backToTop() || pop(animate = true)
    }

    override fun push(page: StackPage) {
        val old = top
        old.closeSheet(focusBack = false)
        old.lastFocus = act.root.findFocus()
        old.onHidden()
        spare.take(page)
        if (page.parent == null) layer.addView(page, FrameLayout.LayoutParams(-1, -1))
        stack += page
        page.lastFocus = null
        reveal(page)
        enter(page)
        conceal(old)
        shown(page)
        page.focusDefault()
        changed()
        Sounds.play("page")
    }

    /**
     * Replaces the top view by [page]: a scene's confirmation replaces the scene's page, so Back from it goes to the
     * scenes. The view below keeps the focus it had. [page] may be the top view itself, bound anew (a section switch that
     * shows another section in its view), or the spare; the replaced view becomes the spare of its type unless that is
     * taken.
     */
    fun replace(page: StackPage) {
        if (stack.size <= 1) return push(page)
        val old = stack.removeAt(stack.size - 1)
        old.onHidden()
        // [page] leaves the pool first, so the replaced view of the same type can take its place there (two views of one
        // type alternate). Before, the replaced view became the spare and was then removed with it by type: hidden in the
        // layer for good, a whole overview per switch of Fokus's Filme ↔ Serien (2026-12-05).
        spare.take(page)
        if (old !== page) retire(old)
        if (page.parent == null) layer.addView(page, FrameLayout.LayoutParams(-1, -1))
        stack += page
        page.lastFocus = null
        reveal(page)
        enter(page)
        shown(page)
        page.focusDefault()
        changed()
        Sounds.play("page")
    }

    /** Back to the nearest view of type [cls] on the stack (one animated step); false when there is none. */
    fun popTo(cls: Class<out StackPage>): Boolean {
        val i = stack.indexOfLast { cls.isInstance(it) }
        if (i < 0 || i == stack.size - 1) return i >= 0
        // The views between leave without showing (they were hidden when covered).
        while (stack.size > i + 2) retire(stack.removeAt(stack.size - 2))
        return pop(animate = true)
    }

    /**
     * Back to the first view (a destination opened again, an empty list's "Filme entdecken") without passing the views
     * between: they leave silently, only the first one shows (its watches, its background); the caller places the focus.
     */
    protected fun popToFirst() {
        if (stack.size <= 1) return
        val on = act.current === this
        if (on) top.onHidden()
        while (stack.size > 1) retire(stack.removeAt(stack.size - 1))
        reveal(top)
        if (on) { shown(top); changed() }
    }

    protected fun pop(animate: Boolean): Boolean {
        if (stack.size <= 1) return false
        val page = stack.removeAt(stack.size - 1)
        page.onHidden()
        retire(page)
        val back = top
        reveal(back)
        if (animate) enter(back)
        shown(back)
        restoreFocus(back)
        if (animate) { changed(); Sounds.play("back") }
        return true
    }

    /** [p] shows (again): the pictures it dropped meanwhile come back, then its own start (watches, data). */
    private fun shown(p: StackPage) {
        p.restorePictures()
        p.onShown()
    }

    /**
     * [p] left the stack: hidden; the spare of its type (without its pictures: it is bound anew before it shows again)
     * unless there is one already, then it leaves the page for good.
     */
    private fun retire(p: StackPage) {
        p.closeSheet(focusBack = false)
        p.animate().cancel()
        conceal(p)
        p.lastFocus = null
        p.dropPictures()
        if (!spare.keep(p)) layer.removeView(p)
    }

    /**
     * A view goes out of sight: hidden, and no focus may land in it any more (a late answer's focus request into a
     * view that was popped or covered: Android hands focus to views whose parent is GONE).
     */
    private fun conceal(p: StackPage) {
        p.visibility = View.GONE
        p.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    private fun reveal(p: StackPage) {
        p.descendantFocusability = ViewGroup.FOCUS_BEFORE_DESCENDANTS
        p.visibility = View.VISIBLE
    }

    /** The top view changed: its background and the header (tools hidden over full-screen views). */
    private fun changed() {
        if (act.current !== this) return
        act.refreshBackground()
        act.kit.onShow(this)
    }

    /** The view's last focus (a grid or row cell: its item, wherever it scrolled), else its default. */
    private fun restoreFocus(p: StackPage) {
        val f = p.lastFocus
        (f?.parent as? Recycling)?.let { if (it.focusCurrent()) return }
        if (f != null && f.isAttachedToWindow && f.isShown && f.requestFocus()) return
        p.focusDefault()
    }

    /** A view comes in: a short fade and rise (RenderNode properties only). */
    private fun enter(p: View) {
        p.animate().cancel()
        p.alpha = 0f
        p.translationY = th.px(14f)
        p.animate().alpha(1f).translationY(0f).setDuration(200).setInterpolator(GlassCard.DECEL).start()
    }

    /**
     * Builds a view of type [cls] ahead as the spare ([page] hands it out at its first push), so that push makes no views
     * (the prebuild: the series details). Nothing when a spare of that type exists.
     */
    protected fun <T : StackPage> buildAhead(cls: Class<T>, make: () -> T) {
        if (spare[cls] != null) return
        val p = make()
        layer.addView(p, FrameLayout.LayoutParams(-1, -1))
        conceal(p)
        spare.add(p)
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : StackPage> page(cls: Class<T>, make: () -> T): T =
        (spare[cls] as? T)?.takeIf { it !in stack }?.also { it.rebound() } ?: make()

    override fun artChanged(page: StackPage) { if (page === stack.lastOrNull() && act.current === this) act.refreshBackground() }

    override fun home(section: String) {
        popToFirst()
        if (act.current === this) top.focusDefault()
    }

    /** Memory: every view's pictures go while the page is not on screen; a view loads them again when it shows. */
    override fun dropPictures() {
        if (act.current === this && act.isVisible) return
        for (p in stack) p.dropPictures()
        for (p in spare.views) p.dropPictures()
    }
}
