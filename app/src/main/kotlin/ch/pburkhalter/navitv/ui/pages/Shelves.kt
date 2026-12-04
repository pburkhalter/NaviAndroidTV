package ch.pburkhalter.navitv.ui.pages

import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.ScrollLayer
import ch.pburkhalter.navitv.ui.kit.rimPad

/**
 * Rows of a details page under its head (owner 2026-11-29, drafts e5/e6: Extras, Besetzung, Ähnliche Filme), from
 * [firstTitle], each [Row.pitch] (300) above the next, in a [ScrollLayer] that follows the focus like Für dich (a5/a6): in a lower row it shows that
 * row and up to two above it from y 190, and [onScrolled] lets the page hide its head. Each row is a title, its content
 * (a recycling row) 28 below the title, optionally a link at the title's right („Alle ansehen ›“).
 */
internal class Shelves(private val layer: ScrollLayer, private val th: Theme, private val onScrolled: (Boolean) -> Unit) {
    class Row(val title: BaselineText, val content: View, val link: FocusItem? = null, val pitch: Float = PITCH) {
        internal var top = Float.NaN
    }

    /** The rows placed now, in order. */
    var shown: List<Row> = emptyList()
        private set
    var scrolled = false
        private set
    /** Places [rows] from [firstTitle] (design px); a row moves only when its place changed. Hidden rows go. */
    fun place(all: List<Row>, rows: List<Row>, firstTitle: Float) {
        shown = rows
        var y = firstTitle
        for (r in all) {
            val k = rows.indexOf(r)
            val v = if (k < 0) View.GONE else View.VISIBLE
            if (r.title.visibility != v) { r.title.visibility = v; r.content.visibility = v; r.link?.visibility = v }
            if (k < 0) continue
            val at = y
            y += r.pitch
            if (at == r.top) continue
            r.top = at
            layer.moveY(r.title, th.px(at) - r.title.ascent)
            layer.moveY(r.content, th.px(at + CONTENT) - rimPad(th))
            r.link?.let { l -> layer.move(l, (l.layoutParams as FrameLayout.LayoutParams).leftMargin + l.pad.toFloat(), th.px(at - 27f)) }
        }
        if (layer.findFocus() == null) scroll(0)
    }

    /** The row [v] (a cell of its content, or its link) belongs to, or null. */
    fun rowOf(v: View?): Row? = shown.firstOrNull { v != null && (v.parent === it.content || v === it.link) }

    /** The layer follows the focus [v]: above the rows or in the first one it rests at the top. */
    fun follow(v: View?) {
        val k = rowOf(v)?.let { shown.indexOf(it) } ?: 0
        if (k <= 0) return scroll(0)
        scroll(th.px(shown[maxOf(0, k - 2)].top - SCROLLED_TITLE).toInt())
    }

    /** Up from [r]: the row above (true), false for the first row (the page decides). */
    fun up(r: Row): Boolean {
        val k = shown.indexOf(r)
        return k > 0 && (shown[k - 1].content as Recycling).focusCurrent()
    }

    /** Down from [r]: the row below; the last row keeps the focus. */
    fun down(r: Row): Boolean {
        val k = shown.indexOf(r)
        return k + 1 >= shown.size || (shown[k + 1].content as Recycling).focusCurrent()
    }

    /** Back to the top (Back from a lower row, a new item). */
    fun top() {
        shown.forEach { (it.content as Recycling).toStart() }
        scroll(0)
    }

    private fun scroll(y: Int) {
        layer.to(y, animate = y != layer.scrollY && layer.isShown)
        val now = y > 0
        if (now != scrolled) { scrolled = now; onScrolled(now) }
    }

    companion object {
        const val PITCH = 300f
        /** A row's content lies this far under its title's baseline. */
        const val CONTENT = 28f
        /** Scrolled (a5/a6): the first row shown has its title here. */
        const val SCROLLED_TITLE = 190f
        /** Scrolled, nothing draws above this line (under the header's „‹ Zurück“ and tools). */
        const val CLIP = 120f
    }
}
