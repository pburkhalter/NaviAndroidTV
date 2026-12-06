package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.Sheet
import ch.pburkhalter.navitv.ui.stack.StackPage

/** One entry of an [OptionsSheet]: its icon ([Glyphs] kind, -1 = none), label, a hint at the right, a link's ›. */
class SheetEntry(val icon: Int, var label: String, val hint: String = "", val link: Boolean = false, val run: () -> Unit)

/**
 * A row of a sheet (d1): its line icon, the label (body, semibold), a muted hint at the right or a › for a link; focused
 * the light fill with the rim. A design whose controls fill solid (Fokus, owner 2026-12-06's mockups `details-e`): the
 * focused row white with dark text and no rim, like its buttons and the „Darstellung“ panel's rows.
 */
@SuppressLint("ViewConstructor")
class SheetRow(ctx: android.content.Context, th: ch.pburkhalter.navitv.theme.Theme, val entry: SheetEntry) : FocusItem(ctx, th) {
    private val text = textPaint(th.body, th.ink, 600)
    private val hint = textPaint(th.px(21f), th.mutedSurface, 400, Paint.Align.RIGHT)
    private val focusFill = fillPaint(th.primary)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2.5f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }
    private val icon = Path()
    private val chevron = Path()
    private val fitted = Fitted(text)
    private val solid = th.focusSolid
    private val solidFill = fillPaint(solid ?: 0)

    init {
        contentDescription = entry.label
        fairyX = 0.97f; fairyY = 0.1f; fairyScale = 0.4f
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        if (solid != null) {
            val ink = if (gainFocus) ch.pburkhalter.navitv.ui.kit.INK_ON_LIGHT else th.ink
            text.color = ink
            stroke.color = ink
            hint.color = if (gainFocus) DARK_MUTED else th.mutedSurface
        }
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onDraw(canvas: Canvas) {
        if (solid == null) return super.onDraw(canvas)
        if (isFocused) canvas.drawRoundRect(box, th.px(12f), th.px(12f), solidFill)
        drawOver(canvas, box, false)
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

    private companion object {
        /** The muted hint on the white fill. */
        const val DARK_MUTED = 0xFF3A3D44.toInt()
    }
}

/**
 * The options of a card or row (owner 2026-11-29, D1, draft d1): its title and a line about it, the actions, a hairline,
 * the links (›). An entry runs after the sheet closed (the focus back on the card first). [groups]: more than two groups
 * of entries, a hairline between each (Fokus's details' ⋯, owner 2026-12-06: Von vorne … | the marks | Problem melden).
 */
@SuppressLint("ViewConstructor")
class OptionsSheet(page: StackPage, from: View?, title: String, meta: String, groups: List<List<SheetEntry>>) :
    Sheet(page, from) {
    constructor(page: StackPage, from: View?, title: String, meta: String, actions: List<SheetEntry>, links: List<SheetEntry>) :
        this(page, from, title, meta, listOf(actions, links))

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
        val shown = groups.filter { it.isNotEmpty() }
        // d1: the head (56) and 20 to the hairline, 10 to the rows; each further group after 10, a hairline and 10 more.
        val h = pad + head + 1 + px(10f) + shown.withIndex().sumOf { (k, g) ->
            ((if (k == 0) 0f else px(10f) + 1 + px(10f)) + block(g.size)).toDouble() }.toFloat() + pad
        place(rowW + 2 * pad, h)
        val x = box.left + pad
        var y = box.top + pad
        text(textPaint(px(26f), th.ink, 700), x + px(28f), y + px(24f), rowW - px(56f), text = title)
        text(textPaint(th.caption, th.mutedSurface), x + px(28f), y + px(54f), rowW - px(56f), text = meta)
        y += head
        lines += RectF(x + px(28f), y, x + rowW - px(28f), y + 1)
        y += 1 + px(10f)
        val made = ArrayList<SheetRow>()
        for ((k, g) in shown.withIndex()) {
            if (k > 0) {
                y += px(10f)
                lines += RectF(x + px(28f), y, x + rowW - px(28f), y + 1)
                y += 1 + px(10f)
            }
            for ((i, e) in g.withIndex()) {
                made += row(e, x, y, rowW, rowH)
                y += rowH + if (i < g.size - 1) gap else 0f
            }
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
        text(textPaint(th.caption, th.mutedSurface), box.left + pad + px(8f), box.top + pad + px(62f), w - 2 * pad, text = meta)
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
