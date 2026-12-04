package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme

/**
 * One button of the [ActionBar] (owner 2026-11-29, K1, drafts c1/c2): a 64 px circle with its line icon, the primary
 * light like the design's primary pill and always a pill with its whole label (owner's refinement: „▷ Weiterschauen S2 ·
 * F4“ reads wherever the focus is); focused a circle grows into a pill with its whole label (never cut) and the light
 * seam. [on] shows a state the action turns off (saved: the bookmark filled; watched: an ink disc with a light tick).
 * Its view is as wide as the grown pill; the bar moves the circles with translationX, so a focus step lays out nothing.
 */
@SuppressLint("ViewConstructor")
class BarButton(ctx: Context, th: Theme) : FocusItem(ctx, th, seam = true) {
    var icon = Glyphs.PLAY
        set(v) { if (v == field) return; field = v; shapeIcon(); invalidate() }
    var label = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; full = round + text.measureText(v) + th.px(30f); shape(); invalidate() }
    var primary = false
        set(v) { if (v == field) return; field = v; shape(); invalidate() }
    var showLabel = false
        set(v) { if (v == field) return; field = v; shape(); invalidate() }
    var quiet = false
        set(v) { if (v == field) return; field = v; invalidate() }
    var on = false
        set(v) { if (v == field) return; field = v; invalidate() }
    private val round = th.buttonHeight
    private val text = textPaint(th.body, th.ink, 600)
    private val light = fillPaint(th.primary)
    private val calm = fillPaint(th.surface)
    private val quietFill = fillPaint(withAlpha(th.surface, 0x36))
    private val ink = fillPaint(th.ink)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2.5f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }
    private val filled = Paint(stroke).apply { style = Paint.Style.FILL_AND_STROKE }
    private val path = Path()
    private val marks = Marks(th)
    /** The shape's width when grown (its label's whole width). */
    var full = round
        private set

    init {
        fairyX = 0.5f; fairyY = 0f; fairyScale = 0.4f
    }

    /** Its label shows: the primary always, the others while focused. */
    val wide: Boolean get() = showLabel || primary || isFocused

    /** The shape: the circle, or the pill with the label ([wide]). */
    private fun shape() {
        if (width == 0) return
        box.right = box.left + if (wide) full else round
        shapeIcon()
    }

    private fun shapeIcon() {
        path.rewind()
        val s = th.px(25f)
        Glyphs.add(path, icon, box.left + round / 2 - s / 2, box.centerY() - s / 2, s)
    }

    override fun sized() {
        radius = round / 2
        shape()
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        box.right = box.left + if (gainFocus || primary || showLabel) full else round
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, if (primary) light else if (quiet && !focused) quietFill else calm)
        val cx = r.left + round / 2
        when {
            on && icon == Glyphs.TICK -> marks.check(canvas, cx, r.centerY(), th.px(15f), dark = true)
            on -> canvas.drawPath(path, filled)
            else -> canvas.drawPath(path, stroke)
        }
        if (focused || primary || showLabel) canvas.drawText(label, r.left + round - th.px(4f), r.centerY() + text.textSize * 0.36f, text)
    }

    /** The fairy finds the circle where it is drawn (moved by translationX, which the layout position leaves out). */
    override fun fairyAnchor(pos: IntArray, out: FloatArray) {
        super.fairyAnchor(pos, out)
        out[0] += translationX
    }
}

/**
 * The compact action bar of the details pages (owner 2026-11-29, K1): row 1 the item's actions, „⌄ Mehr“ opens row 2
 * („⌃ Weniger“ closes it) when it has any; Left/Right step along a row, Up/Down between the rows and out ([up], [down]).
 * The views are made once per page ([set] reuses them); the primary always shows its label, a focused circle grows into
 * its pill and the others move aside.
 */
class ActionBar(private val layer: FixedLayer, private val th: Theme, private val x: Float, private val y: Float) {
    /**
     * One button; [step] makes it a value that Up/Down change (Musik's volume, variant A:
     * „🔈 ↑ 35 % ↓“; true = up).
     */
    class Action(val icon: Int, val label: String, val primary: Boolean = false, val on: Boolean = false,
                 val step: ((Boolean) -> Unit)? = null, val quiet: Boolean = false, val showLabel: Boolean = false, val run: () -> Unit)

    private val rows = listOf(ArrayList<BarButton>(), ArrayList<BarButton>())
    private val actions = listOf(ArrayList<Action>(), ArrayList<Action>())
    /** The index each row was left at (the focus comes back there). */
    private val current = intArrayOf(0, 0)
    private val bh = th.buttonHeight
    private val gap = th.px(16f)
    /** Row 2 shows. */
    var open = false
        private set
    /** Row 2 opened or closed (the page moves what lies under the bar). */
    var onOpen: ((Boolean) -> Unit)? = null
    /** Up from row 1, Down from the last row shown, Right past row 1's end: where the page sends the focus (true = done). */
    var up: () -> Boolean = { false }
    var down: () -> Boolean = { false }
    var right: () -> Boolean = { false }

    /** The bar's lower edge (page px): row 1, or row 2 when it shows. */
    val bottom: Float get() = y + bh + if (open) th.px(20f) + bh else 0f

    /** Row 1 [first] (plus „Mehr“ when [more] has any) and row 2 [more]; the focus stays where it was when it is in the bar. */
    fun set(first: List<Action>, more: List<Action>) {
        val focused = rows.flatten().indexOfFirst { it.isFocused }
        actions[0].clear(); actions[0] += first
        actions[1].clear(); actions[1] += more
        if (more.isNotEmpty()) actions[0] += Action(if (open) Glyphs.UP else Glyphs.DOWN, t(if (open) "action.less" else "action.more")) { toggle() }
        else if (open) { open = false; onOpen?.invoke(false) }
        for (r in 0..1) {
            val list = rows[r]
            while (list.size < actions[r].size) list += make(r)
            list.forEachIndexed { i, b ->
                val a = actions[r].getOrNull(i)
                b.visibility = if (a != null && (r == 0 || open)) View.VISIBLE else View.INVISIBLE
                if (a != null) {
                    b.icon = a.icon; b.label = a.label; b.primary = a.primary
                    b.on = a.on; b.quiet = a.quiet; b.showLabel = a.showLabel; b.payload = a
                }
            }
            current[r] = current[r].coerceIn(0, maxOf(0, actions[r].size - 1))
        }
        fit()
        arrange()
        if (focused >= 0 && rows.flatten().none { it.isFocused }) focus()
    }

    /** Focuses row 1's current button (the primary at first). */
    fun focus(): Boolean = rows[0].getOrNull(current[0])?.takeIf { it.visibility == View.VISIBLE }?.requestFocus() == true

    /** Row 1's current button (a page's [StackPage.defaultFocus]: a query), null when it has none. */
    fun current(): View? = rows[0].getOrNull(current[0])?.takeIf { current[0] < actions[0].size }

    /** Focuses the lowest row's current button (Up from under the bar). */
    fun focusLast(): Boolean = if (open && actions[1].isNotEmpty()) focusRow(1) else focus()

    /** The bar's first focus again (a new item); [at] row 1's button that takes it (Musik's hero: ⏯ after ⏮). */
    fun reset(at: Int = 0) { current[0] = at; current[1] = 0 }

    /** Row 1's first button (the page's first focus), once [set] made it. */
    fun first(): View? = rows[0].firstOrNull()

    private fun make(r: Int): BarButton {
        val b = BarButton(layer.context, th)
        layer.item(b, x, y + r * (bh + th.px(20f)), bh, bh)
        b.onClick = { (b.payload as? Action)?.run?.invoke() }
        b.onFocusChangeListener = View.OnFocusChangeListener { _, has -> if (has) { current[r] = rows[r].indexOf(b); arrange() } else arrange() }
        keys(b) { code ->
            val i = rows[r].indexOf(b)
            val step = (b.payload as? Action)?.step
            if (step != null && (code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN)) {
                step(code == KeyEvent.KEYCODE_DPAD_UP)
                return@keys true
            }
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { if (i > 0) rows[r][i - 1].requestFocus(); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (i + 1 < actions[r].size) { rows[r][i + 1].requestFocus(); true } else r == 0 && right() || true
                KeyEvent.KEYCODE_DPAD_UP -> if (r == 1) focusRow(0) else up()
                KeyEvent.KEYCODE_DPAD_DOWN -> if (r == 0 && open) focusRow(1) else down()
                else -> false
            }
        }
        return b
    }

    private fun focusRow(r: Int): Boolean = rows[r].getOrNull(current[r].coerceAtMost(actions[r].size - 1))?.requestFocus() == true

    /** Every button's view as wide as its grown pill (a longer label widens it once; a focus step lays out nothing). */
    private fun fit() {
        for (r in 0..1) for (b in rows[r]) {
            val w = (b.layoutParams as? android.widget.FrameLayout.LayoutParams)?.width ?: continue
            if (w < b.full + 2 * b.pad) layer.resize(b, b.full)
        }
    }

    /** Each row from the left: the primary and the focused button grown, the others as circles, 16 apart (translationX only). */
    private fun arrange() {
        for (r in 0..1) {
            var at = 0f
            for ((i, b) in rows[r].withIndex()) {
                if (i >= actions[r].size) continue
                b.translationX = at
                at += (if (b.wide) b.full else bh) + gap
            }
        }
    }

    private fun toggle() {
        open = !open
        val mehr = rows[0].getOrNull(actions[0].size - 1)
        val a = Action(if (open) Glyphs.UP else Glyphs.DOWN, t(if (open) "action.less" else "action.more")) { toggle() }
        actions[0][actions[0].size - 1] = a
        mehr?.let { it.icon = a.icon; it.label = a.label; it.payload = a }
        rows[1].forEachIndexed { i, b -> b.visibility = if (open && i < actions[1].size) View.VISIBLE else View.INVISIBLE }
        fit()
        arrange()
        onOpen?.invoke(open)
    }
}

/** A part of a [MetaLine]: plain text (the line's colour), a chip, or a line icon with its label (ink; [bold] the rating). */
sealed class MetaPart {
    class Text(val s: String) : MetaPart()
    /** A light chip; [icon] ([Glyphs], -1 none) before its text (◐ „Teilweise verfügbar“, H2). */
    class Chip(val s: String, val icon: Int = -1) : MetaPart()
    class Icon(val kind: Int, val s: String, val bold: Boolean = false, val fill: Boolean = false) : MetaPart()
    /** Room between two groups (c1: 28 px between the next episode and the rating). */
    class Gap(val px: Float) : MetaPart()
}

/**
 * A line of facts with chips and icons (owner 2026-11-29, drafts c1/c2: „2023– · ab 12 · 3 Staffeln · [Fortlaufend] ·
 * Drama“, „📅 Nächste Folge: 14. Jan. (S4 · F1)   ★ 7.8“). Measured when it is set, drawn from that; text at [size] in
 * [color], icon labels in ink. Its first baseline is at [ascent] from its top.
 */
@SuppressLint("ViewConstructor")
class MetaLine(ctx: Context, private val th: Theme, size: Float, color: Int) : View(ctx) {
    private val plain = textPaint(size, color)
    private val label = textPaint(size, th.ink)
    private val bold = textPaint(size, th.ink, 700)
    private val chipText = textPaint(th.px(18f), th.ink, 600)
    private val chipFill = fillPaint(th.chipLight)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2.3f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; this.color = th.ink
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = th.ink }
    private val strokes = Path()
    private val fills = Path()
    /** Texts with their x and paint, chips' rectangles: made by [set]. */
    private val texts = ArrayList<Triple<String, Float, Paint>>()
    private val chips = ArrayList<RectF>()
    private val fm = Paint.FontMetrics().also { plain.getFontMetrics(it) }
    val ascent: Float = -fm.ascent
    /** The line's height: its text and a chip around the middle. */
    val lineHeight: Int = (-fm.ascent + fm.descent + th.px(8f)).toInt()

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** The parts, left to right (an empty list: nothing). */
    fun set(parts: List<MetaPart>) {
        texts.clear(); chips.clear(); strokes.rewind(); fills.rewind()
        val base = ascent + th.px(4f)
        val mid = base - plain.textSize * 0.36f
        var x = 0f
        for (p in parts) when (p) {
            is MetaPart.Text -> { texts += Triple(p.s, x, plain); x += plain.measureText(p.s) }
            is MetaPart.Chip -> {
                val h = th.px(34f)
                val icon = if (p.icon >= 0) th.px(24f) else 0f
                val w = th.px(28f) + icon + chipText.measureText(p.s)
                chips += RectF(x + th.px(10f), mid - h / 2, x + th.px(10f) + w, mid + h / 2)
                if (p.icon >= 0) {
                    val s = th.px(18f)
                    Glyphs.add(strokes, p.icon, x + th.px(22f), mid - s / 2, s)
                    Glyphs.addFill(fills, p.icon, x + th.px(22f), mid - s / 2, s)
                }
                texts += Triple(p.s, x + th.px(24f) + icon, chipText)
                x += w + th.px(20f)
            }
            is MetaPart.Icon -> {
                val s = th.px(21f)
                Glyphs.add(if (p.fill) fills else strokes, p.kind, x + th.px(11f) - s / 2, mid - s / 2, s)
                val paint = if (p.bold) bold else label
                texts += Triple(p.s, x + th.px(28f), paint)
                x += th.px(28f) + paint.measureText(p.s)
            }
            is MetaPart.Gap -> x += p.px
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val base = ascent + th.px(4f)
        for (i in chips.indices) { val c = chips[i]; canvas.drawRoundRect(c, c.height() / 2, c.height() / 2, chipFill) }
        canvas.drawPath(strokes, stroke)
        canvas.drawPath(fills, fill)
        for (i in texts.indices) {
            val (s, x, p) = texts[i]
            // A chip's text sits on the chip's middle, the others on the line's baseline.
            val y = if (p === chipText) base - plain.textSize * 0.36f + chipText.textSize * 0.36f else base
            canvas.drawText(s, x, y, p)
        }
    }

    override fun hasOverlappingRendering() = false
}

/** Places a [MetaLine] on [layer] with its baseline at [baseline] (page px). */
internal fun FixedLayer.metaLine(th: Theme, x: Float, baseline: Float, width: Float, size: Float, color: Int): MetaLine {
    val l = MetaLine(context, th, size, color)
    put(l, x, baseline - l.ascent - th.px(4f), width, l.lineHeight.toFloat())
    return l
}
