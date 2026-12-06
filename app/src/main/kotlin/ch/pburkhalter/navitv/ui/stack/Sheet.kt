package ch.pburkhalter.navitv.ui.stack

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.FocusFinder
import android.view.View
import ch.pburkhalter.navitv.ui.Ui
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.fillPaint

/**
 * A light sheet over a view (owner 2026-11-29, draft d1): the page dimmed except the item it belongs to ([from]), the
 * sheet beside it. The focus stays inside; Back closes it ([StackPage.closeSheet]) and the focus goes back to [from].
 * Built when it opens (a handful of views), dropped when it closes.
 */
@SuppressLint("ViewConstructor")
abstract class Sheet(protected val page: StackPage, private val from: View?) : FixedLayer(page.context) {
    protected val th = page.host.th
    protected fun px(v: Float) = th.px(v)
    private val dim = Paint().apply { color = th.dim }
    /** The sheet's panel: solid, so a design's white focus fill stands out in its light mode too ([ch.pburkhalter.navitv.theme.Theme.panelSolid]). */
    private val fill = fillPaint(th.panelSolid)
    private val dimPath = Path()
    /** The sheet's rectangle (page px), set by [place]. */
    protected val box = RectF()
    /**
     * The sheet stays open while its screen is hidden (s4 waits for the phone page's note); else hiding the screen
     * closes it.
     */
    open val keepOnHide: Boolean get() = false

    /** The sheet was closed (Back, an entry, its screen hidden): what it waits for ends. */
    open fun onClosed() {}

    /** [from] stays lit in the dimmed page (d1); false: all of the page is dimmed (s1, s4: a button whose label went). */
    protected open val lit: Boolean get() = true
    /** In the middle of the page whatever [from] is (Musik's „Gäste“, draft D); the focus still goes back to [from]. */
    protected open val centred: Boolean get() = false
    /** [from]'s shape on the page (page px); empty without one. */
    protected val hole = RectF()
    private var holeRadius = 0f

    init {
        setWillNotDraw(false)
        isClickable = true
        // Over the focused control's lift (Z 1) of the page below.
        translationZ = 4f
    }

    /** Where [from]'s shape lies on the page: its focus rectangle (the shape, without the rim's room). */
    fun measureHole() {
        val v = from ?: return
        val a = IntArray(2)
        val b = IntArray(2)
        Ui.layoutPos(v, a)
        Ui.layoutPos(page, b)
        val r = Rect()
        v.getFocusedRect(r)
        hole.set((a[0] - b[0] + r.left).toFloat(), (a[1] - b[1] + r.top).toFloat(), (a[0] - b[0] + r.right).toFloat(), (a[1] - b[1] + r.bottom).toFloat())
        holeRadius = (v as? FocusItem)?.radius ?: 0f
    }

    /**
     * The sheet of [w] × [h] beside the item, one card gap away (d1: right of it, its bottom on the item's bottom), else
     * left of it, else on the content's side away from the item; always inside the margins and above the overscan band.
     */
    protected fun place(w: Float, h: Float) {
        val m = th.margin
        val right = th.canvasW * th.scale - m
        val gap = th.cardGap
        val x = when {
            hole.isEmpty || centred -> (m + right - w) / 2
            hole.right + gap + w <= right -> hole.right + gap
            hole.left - gap - w >= m -> hole.left - gap - w
            hole.centerX() > (m + right) / 2 -> m
            else -> right - w
        }
        val bottom = if (hole.isEmpty || centred) (px(1080f) + h) / 2 else hole.bottom
        val y = (bottom - h).coerceIn(px(120f), px(CONTENT_BOTTOM) - h)
        box.set(x, y, x + w, y + h)
        dimPath.rewind()
        // After the rewind: it forgets the fill type (Skia's), and the item's hole needs even-odd.
        dimPath.fillType = Path.FillType.EVEN_ODD
        dimPath.addRect(0f, 0f, px(1920f), px(1080f), Path.Direction.CW)
        if (!hole.isEmpty && lit && !centred) dimPath.addRoundRect(hole, holeRadius, holeRadius, Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPath(dimPath, dim)
        canvas.drawRoundRect(box, th.panelRadius, th.panelRadius, fill)
    }

    /** The first focus when it opens. */
    abstract fun first(): View?

    /** The focus back on the item it belongs to (a recycled cell: its row's current item, wherever it scrolled). */
    fun restoreFocus() {
        val v = from ?: return page.focusDefault()
        (v.parent as? Recycling)?.let { if (it.focusCurrent()) return }
        if (v.isAttachedToWindow && v.isShown && v.requestFocus()) return
        page.focusDefault()
    }

    /** The focus stays inside the sheet. */
    override fun focusSearch(focused: View?, direction: Int): View? =
        FocusFinder.getInstance().findNextFocus(this, focused, direction) ?: focused

    override fun hasOverlappingRendering() = false
}
