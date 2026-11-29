package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.view.FocusFinder
import android.view.View
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.ui.Ui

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
    private val fill = fillPaint(th.sheet)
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

/** One entry of an [OptionsSheet]: its icon ([Glyphs] kind, -1 = none), label, a hint at the right, a link's ›. */
class SheetEntry(val icon: Int, var label: String, val hint: String = "", val link: Boolean = false, val run: () -> Unit)

/**
 * A row of a sheet (d1): its line icon, the label (body, semibold), a muted hint at the right or a › for a link; focused
 * the light fill with the rim.
 */
@SuppressLint("ViewConstructor")
class SheetRow(ctx: android.content.Context, th: ch.pburkhalter.navitv.theme.Theme, val entry: SheetEntry) : FocusItem(ctx, th) {
    private val text = textPaint(th.body, th.ink, 600)
    private val hint = textPaint(th.px(21f), th.muted, 400, Paint.Align.RIGHT)
    private val focusFill = fillPaint(th.primary)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2.5f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }
    private val icon = Path()
    private val chevron = Path()
    private val fitted = Fitted(text)

    init {
        contentDescription = entry.label
        fairyX = 0.97f; fairyY = 0.1f; fairyScale = 0.4f
    }

    /** The label changed (an entry corrected when its answer came). */
    fun relabel(label: String) {
        entry.label = label
        contentDescription = label
        invalidate()
    }

    override fun sized() {
        radius = box.height() / 2
        val s = th.px(24f)
        icon.rewind()
        if (entry.icon >= 0) Glyphs.add(icon, entry.icon, box.left + th.px(46f) - s / 2, box.centerY() - s / 2, s)
        chevron.rewind()
        if (entry.link) Glyphs.add(chevron, Glyphs.CHEVRON, box.right - th.px(40f) - s / 2, box.centerY() - s / 2, s)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        if (focused) canvas.drawRoundRect(r, radius, radius, focusFill)
        canvas.drawPath(icon, stroke)
        val base = r.centerY() + text.textSize * 0.36f
        var end = r.right - th.px(32f)
        if (entry.link) { canvas.drawPath(chevron, stroke); end = r.right - th.px(64f) }
        else if (entry.hint.isNotEmpty()) { canvas.drawText(entry.hint, end, base, hint); end -= hint.measureText(entry.hint) + th.px(24f) }
        val x = r.left + th.px(84f)
        canvas.drawText(fitted.of(entry.label, end - x), x, base, text)
    }
}

/**
 * The options of a card or row (owner 2026-11-29, D1, draft d1): its title and a line about it, the actions, a hairline,
 * the links (›). An entry runs after the sheet closed (the focus back on the card first).
 */
@SuppressLint("ViewConstructor")
class OptionsSheet(page: StackPage, from: View?, title: String, meta: String, actions: List<SheetEntry>, links: List<SheetEntry>) :
    Sheet(page, from) {
    val rows: List<SheetRow>
    private val line = fillPaint(th.divider)
    private val lines = ArrayList<RectF>()

    init {
        measureHole()
        val pad = px(PAD)
        val rowW = px(ROW_W)
        val rowH = px(ROW_H)
        val gap = px(2f)
        fun block(n: Int) = if (n == 0) 0f else n * rowH + (n - 1) * gap
        val head = px(56f) + px(20f)
        // d1: the head (56) and 20 to the hairline, 10 to the rows; the links after 10, a hairline and 10 more.
        val h = pad + head + 1 + px(10f) + block(actions.size) + (if (links.isEmpty()) 0f else px(10f) + 1 + px(10f) + block(links.size)) + pad
        place(rowW + 2 * pad, h)
        val x = box.left + pad
        var y = box.top + pad
        text(textPaint(px(26f), th.ink, 700), x + px(28f), y + px(24f), rowW - px(56f), text = title)
        text(textPaint(th.caption, th.muted), x + px(28f), y + px(54f), rowW - px(56f), text = meta)
        y += head
        lines += RectF(x + px(28f), y, x + rowW - px(28f), y + 1)
        y += 1 + px(10f)
        val made = ArrayList<SheetRow>()
        for ((i, e) in actions.withIndex()) {
            made += row(e, x, y, rowW, rowH)
            y += rowH + if (i < actions.size - 1) gap else 0f
        }
        if (links.isNotEmpty()) {
            y += px(10f)
            lines += RectF(x + px(28f), y, x + rowW - px(28f), y + 1)
            y += 1 + px(10f)
            for (e in links) { made += row(e, x, y, rowW, rowH); y += rowH + gap }
        }
        rows = made
    }

    private fun row(e: SheetEntry, x: Float, y: Float, w: Float, h: Float): SheetRow =
        item(SheetRow(context, th, e).apply { onClick = { page.closeSheet(); e.run() } }, x, y, w, h)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (i in lines.indices) canvas.drawRect(lines[i], line)
    }

    override fun first(): View? = rows.firstOrNull()

    private companion object {
        const val PAD = 24f
        const val ROW_W = 600f
        const val ROW_H = 64f
    }
}

/**
 * A small confirmation (owner 2026-11-29, B3: a season's watched state on a long OK): the question, a line about it and
 * „Abbrechen“ · [confirm] at the bottom right, the focus on [confirm].
 */
@SuppressLint("ViewConstructor")
class ConfirmSheet(page: StackPage, from: View?, question: String, meta: String, confirm: String, onConfirm: () -> Unit) :
    Sheet(page, from) {
    private val yes = TextButton(context, th, confirm, primary = true)
    private val no = TextButton(context, th, t("action.cancel"), primary = false)

    init {
        measureHole()
        val pad = px(28f)
        val w = px(640f)
        val h = pad + px(90f) + th.buttonHeight + pad
        place(w, h)
        text(textPaint(px(26f), th.ink, 700), box.left + pad + px(8f), box.top + pad + px(30f), w - 2 * pad, text = question)
        text(textPaint(th.caption, th.muted), box.left + pad + px(8f), box.top + pad + px(62f), w - 2 * pad, text = meta)
        val by = box.bottom - pad - th.buttonHeight
        val yw = yes.widthFor()
        val nw = no.widthFor()
        item(yes, box.right - pad - yw, by, yw, th.buttonHeight)
        item(no, box.right - pad - yw - px(16f) - nw, by, nw, th.buttonHeight)
        yes.onClick = { page.closeSheet(); onConfirm() }
        no.onClick = { page.closeSheet() }
    }

    override fun first(): View = yes
}
