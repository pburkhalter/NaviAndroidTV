package ch.pburkhalter.navitv.ui.kit

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import ch.pburkhalter.navitv.theme.Theme

/** The fade's length at a surface's top edge (design px; Fokus's Musik, the reference). */
const val EDGE_FADE_TOP = 28f
/** The fade's length at a surface's bottom edge (design px). */
const val EDGE_FADE_BOTTOM = 38f

/**
 * The one fade of every surface whose content scrolls (owner 2026-12-05: „wenn Content overflowt, weil wir scrollen
 * müssen, den gleichen Fade-Effekt überall“; Fokus's Musik was the reference): content cut by the surface's top or
 * bottom edge dissolves over [EDGE_FADE_TOP] / [EDGE_FADE_BOTTOM]. It is an alpha mask, so it matches whatever lies
 * behind (a colour field, Klar's art, dark or light) without knowing it.
 *
 * An edge fades only while visible content crosses it (more lies that way; the top only once scrolled, the surface
 * says so), and never further than the top (at the top edge: the bottom) of the content it cuts: a whole row next to
 * it — the focused one — stays opaque. The opacity depends only on the distance from the edge, so a thin sliver of a
 * cut row is as faint as the end of the full fade. A [FocusItem] counts by its shape, not by the room its rim draws
 * in. Only the strip at a cut edge goes through an offscreen layer (its own height × the surface's width); the rest
 * draws as before. Nothing is allocated while drawing: the surface hands its `super.dispatchDraw` once as [content].
 *
 * [ScrollLayer], [ScrollList] and [RecyclingGrid] draw through it; a design's own scrolling view does the same.
 */
class EdgeFade(th: Theme, private val group: ViewGroup, private val content: (Canvas) -> Unit) {
    private val topLength = th.px(EDGE_FADE_TOP)
    private val bottomLength = th.px(EDGE_FADE_BOTTOM)
    private val shader = LinearGradient(0f, 0f, 0f, 1f, 0, -1, Shader.TileMode.CLAMP)
    private val matrix = Matrix()
    private val paint = Paint().apply {
        shader = this@EdgeFade.shader
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }

    /**
     * Draws the surface's children between [from] and [to] (its own coordinates, the scroll included), fading the
     * bottom edge where content crosses it and the top edge too when [top] (scrolled).
     */
    fun draw(canvas: Canvas, from: Float, to: Float, top: Boolean) {
        val first = if (top) cutTop(from) else from
        val last = cutBottom(to)
        val w = group.width.toFloat()
        canvas.save()
        canvas.clipRect(0f, first, w, last)
        content(canvas)
        canvas.restore()
        if (first > from) strip(canvas, from, first, from, topLength)
        if (last < to) strip(canvas, last, to, to, -bottomLength)
    }

    /** Where the opaque part starts below the top edge [y]: [y] when nothing crosses it. */
    private fun cutTop(y: Float): Float {
        var end = y
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i)
            if (c.visibility != View.VISIBLE) continue
            val b = c.bottom - inset(c)
            if (c.top + inset(c) < y && b > y) end = maxOf(end, minOf(y + topLength, b.toFloat()))
        }
        return end
    }

    /** Where the opaque part ends above the bottom edge [y]: [y] when nothing crosses it. */
    private fun cutBottom(y: Float): Float {
        var start = y
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i)
            if (c.visibility != View.VISIBLE) continue
            val t = c.top + inset(c)
            if (t < y && c.bottom - inset(c) > y) start = minOf(start, maxOf(y - bottomLength, t.toFloat()))
        }
        return start
    }

    private fun inset(v: View): Int = (v as? FocusItem)?.pad ?: 0

    /**
     * The strip [from]–[to] drawn once more into a layer of its own size, transparent at the [edge] and opaque [length]
     * px from it (negative: above it).
     */
    private fun strip(canvas: Canvas, from: Float, to: Float, edge: Float, length: Float) {
        val w = group.width.toFloat()
        canvas.save()
        canvas.clipRect(0f, from, w, to)
        canvas.saveLayer(0f, from, w, to, null)
        content(canvas)
        matrix.setScale(1f, length)
        matrix.postTranslate(0f, edge)
        shader.setLocalMatrix(matrix)
        canvas.drawRect(0f, from, w, to, paint)
        canvas.restore()
        canvas.restore()
    }
}
