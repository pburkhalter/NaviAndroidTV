package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.ScrollList
import ch.pburkhalter.navitv.ui.kit.SlotText
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.textPaint

/**
 * Fokus's „Darstellung“ panel under the header's view tool (owner 2026-12-06: „das Ansichts-Optionsmenü … mit Buttons
 * etc gestaltet, mach das auch für die anderen Optionsmenüs für Ansichtseinstellungen, damit diese sauber und effektiv
 * nutzbar sind“; mockups `details-e/11_darstellung`, docs/designs/fokus/filme_darstellung.html): on a dark panel
 * [Line]s from top to bottom — a section's muted label, a segmented row of pills for the look (the chosen one lighter,
 * the focused one white), switches for what is on or off (the track in the accent when on), choices „Name … Wert ›“,
 * chips (jump to a season), hairlines and an action (Zurücksetzen). Every change applies at once and the panel stays
 * open; it reads its state again after each ([refresh]).
 *
 * Keys: Up/Down go from line to line (a row of pills: to its chosen pill), Left/Right walk the pills of a row and step a
 * choice's value; OK toggles a switch, runs an action, steps a short choice or opens a long one's list
 * ([Line.Choice.list]: Sortieren, Genre, Jahr — its values with ✓ on the current one, OK picks it and comes back, Back
 * comes back without). The focus never leaves the panel; Back closes it ([back] first closes a list), the page puts the
 * focus back where it came from. Built when it opens (a few views; a list's rows are kept and reused).
 */
@SuppressLint("ViewConstructor")
internal class LooksPanel(ctx: Context, private val th: Theme, width: Float) : FixedLayer(ctx) {
    sealed class Line {
        /** A section's name („Darstellung“, „Springen zu“). */
        class Label(val text: String) : Line()
        /** One of a few looks as pills side by side ([chosen] the current one's index). */
        class Segments(val labels: List<String>, val chosen: () -> Int, val pick: (Int) -> Unit) : Line()
        class Toggle(val label: String, val on: () -> Boolean, val set: (Boolean) -> Unit) : Line()
        /**
         * A value among [values] (their names; [current] the index): Left/Right step it, OK steps it too or, with
         * [list], opens the values as a list.
         */
        class Choice(val label: String, val values: () -> List<String>, val current: () -> Int, val list: Boolean = false,
                     val pick: (Int) -> Unit) : Line()
        /** Small pills that do something at once (Springen zu: a season); [chosen] marks one (-1: none). */
        class Chips(val labels: List<String>, val chosen: () -> Int, val pick: (Int) -> Unit) : Line()
        object Separator : Line()
        class Action(val label: String, val run: () -> Unit) : Line()
    }

    private val panelW = th.px(width)
    private val pad = th.px(PAD)
    private val innerW = panelW - 2 * pad
    private val back = fillPaint(th.panelSolid)
    private val line = fillPaint(th.divider)
    private val hairlines = ArrayList<Float>()
    private var lines: List<Line> = emptyList()
    /** The focusable views of each line (a row of pills: its pills), in order. */
    private val stops = ArrayList<Pair<Line, List<FocusItem>>>()
    /** A long choice's list, while it shows (its rows kept for the next one). */
    private var listOf: Line.Choice? = null
    private val listRows = ArrayList<FRow>()
    private val list = ScrollList(context)
    private val listTitle = SlotText(context, textPaint(th.px(20f), th.mutedSurface, 500), th.px(26f), th.px(8f))
    /** The panel's height for its lines (px). */
    var wantedHeight = 0f
        private set
    /** The panel changed its height (a list opened or closed): the page resizes it. */
    var onResize: () -> Unit = {}

    init { setWillNotDraw(false); defaultFocusHighlightEnabled = false }

    /**
     * Builds the panel for [lines] with the focus on [focus]'s line (else the first that takes it); called again while
     * it shows, the lines change in place (another look brings its own group).
     */
    fun show(lines: List<Line>, focus: Line? = null) = parked {
        this.lines = lines
        listOf = null
        build()
        val target = stops.firstOrNull { it.first === focus } ?: stops.firstOrNull()
        target?.let { (l, views) -> chosenOf(l, views).requestFocus() }
    }

    /**
     * Runs [change], which removes the focused line, with the focus parked on the panel itself: a focused view taken
     * out hands the focus to the window's first view (a header part, a tab that chooses itself on focus).
     */
    private inline fun parked(change: () -> Unit) {
        val park = hasFocus()
        if (park) { isFocusable = true; requestFocus() }
        change()
        if (park) isFocusable = false
    }

    /** Back inside the panel: an open list closes (true); else false (the page closes the panel). */
    fun back(): Boolean {
        val c = listOf ?: return false
        closeList(c)
        return true
    }

    /** Every line reads its state again (after a change, the page's own changes too). */
    fun refresh() {
        for ((l, views) in stops) when (l) {
            is Line.Segments -> views.forEachIndexed { i, v -> (v as Pill).chosen = i == l.chosen() }
            is Line.Chips -> views.forEachIndexed { i, v -> (v as Pill).chosen = i == l.chosen() }
            is Line.Toggle -> (views[0] as FRow).toggle = l.on()
            is Line.Choice -> (views[0] as FRow).value = l.values().getOrElse(l.current()) { "" }
            else -> {}
        }
    }

    private fun build() {
        removeAllViews()
        stops.clear()
        hairlines.clear()
        var y = pad
        for (l in lines) when (l) {
            is Line.Label -> {
                val t = SlotText(context, textPaint(th.px(20f), th.mutedSurface, 500), th.px(26f), th.px(8f))
                t.text = l.text
                put(t, pad, y, innerW, th.px(LABEL_H))
                y += th.px(LABEL_H)
            }
            is Line.Segments -> {
                val gap = th.px(8f)
                val w = (innerW - gap * (l.labels.size - 1)) / l.labels.size
                val pills = l.labels.mapIndexed { i, s ->
                    item(Pill(context, th, s, th.px(21f)), pad + i * (w + gap), y, w, th.px(SEG_H)).also { p -> p.onClick = { l.pick(i); refresh() } }
                }
                stops += l to pills
                y += th.px(SEG_H + 14f)
            }
            is Line.Chips -> {
                val gap = th.px(8f)
                var x = pad + th.px(6f)
                val pills = l.labels.mapIndexed { i, s ->
                    val p = Pill(context, th, s, th.px(19f))
                    val w = p.wantedWidth
                    if (x + w > pad + innerW && i > 0) { x = pad + th.px(6f); y += th.px(CHIP_H + 8f) }
                    item(p, x, y + th.px(4f), w, th.px(CHIP_H)).also { it.onClick = { l.pick(i); refresh() } }
                        .also { x += w + gap }
                }
                stops += l to pills
                y += th.px(CHIP_H + 12f)
            }
            is Line.Toggle -> {
                val r = row(l.label, y)
                r.toggle = l.on()
                r.onClick = { l.set(!l.on()); refresh() }
                stops += l to listOf(r)
                y += th.px(ROW_H)
            }
            is Line.Choice -> {
                val r = row(l.label, y)
                r.value = l.values().getOrElse(l.current()) { "" }
                r.link = true
                r.onClick = { if (l.list) openList(l) else step(l, 1) }
                stops += l to listOf(r)
                y += th.px(ROW_H)
            }
            is Line.Action -> {
                val r = row(l.label, y)
                r.onClick = { l.run(); refresh() }
                stops += l to listOf(r)
                y += th.px(ROW_H)
            }
            Line.Separator -> {
                hairlines += y + th.px(10f)
                y += th.px(21f)
            }
        }
        wantedHeight = y + pad
        stops.forEachIndexed { k, (l, views) -> views.forEachIndexed { i, v -> keys(v) { code -> key(k, l, views, i, code) } } }
        refresh()
        invalidate()
    }

    private fun row(label: String, y: Float): FRow {
        val r = FRow(context, th, surface = true)
        r.title = label
        return item(r, pad, y, innerW, th.px(ROW_H))
    }

    /** Up/Down between the lines, Left/Right inside a row of pills or on a choice; the focus stays in the panel. */
    private fun key(k: Int, l: Line, views: List<FocusItem>, i: Int, code: Int): Boolean = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> { stops.getOrNull(k - 1)?.let { (pl, pv) -> chosenOf(pl, pv).requestFocus() }; true }
        KeyEvent.KEYCODE_DPAD_DOWN -> { stops.getOrNull(k + 1)?.let { (nl, nv) -> chosenOf(nl, nv).requestFocus() }; true }
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
            val d = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
            when (l) {
                is Line.Segments, is Line.Chips -> views.getOrNull(i + d)?.requestFocus()
                is Line.Choice -> step(l, d)
                else -> {}
            }
            true
        }
        else -> false
    }

    /** Where Up/Down into a line land: a row of pills on its chosen pill (the first when none). */
    private fun chosenOf(l: Line, views: List<FocusItem>): View = when (l) {
        is Line.Segments -> views.getOrNull(l.chosen()) ?: views[0]
        is Line.Chips -> views.getOrNull(l.chosen()) ?: views[0]
        else -> views[0]
    }

    private fun step(l: Line.Choice, d: Int) {
        val n = l.values().size
        if (n == 0) return
        l.pick((l.current().coerceAtLeast(0) + d + n) % n)
        refresh()
    }

    // ---- a long choice's list ---------------------------------------------------------------------------------------

    private fun openList(c: Line.Choice) {
        listOf = c
        // The focused row goes with the lines: the focus waits on the panel until a row of the list takes it (else
        // Android hands it to the window's first view meanwhile, a header part or a tab that chooses itself on focus).
        val park = hasFocus()
        if (park) { isFocusable = true; requestFocus() }
        removeAllViews()
        hairlines.clear()
        listTitle.text = c.label
        put(listTitle, pad, pad, innerW, th.px(LABEL_H))
        val values = c.values()
        while (listRows.size < values.size) listRows += FRow(context, th, surface = true).also { r -> r.isFocusable = true }
        val room = FRow.room(th)
        val rows = values.indices.map { i ->
            val r = listRows[i]
            r.title = values[i]
            r.checked = i == c.current()
            r.onClick = { c.pick(i); closeList(c) }
            keys(r) { code -> code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT }
            // The rows stand [ROW_H] apart like the panel's; each view carries its rim's room above and below.
            r.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, (th.px(ROW_H) + 2 * room).toInt())
            r to th.px(ROW_H).toInt()
        }
        list.set(rows)
        val top = pad + th.px(LABEL_H)
        // As many rows as fit above the content's bottom line; the rest scrolls in the list.
        val h = minOf(values.size * th.px(ROW_H), th.px(CONTENT_BOTTOM - TOP) - top - pad)
        put(list, pad - room, top - room, innerW + 2 * room, h + 2 * room)
        wantedHeight = top + h + pad
        onResize()
        invalidate()
        val row = listRows.getOrNull(c.current()) ?: listRows.firstOrNull()
        post {
            if (listOf === c) row?.requestFocus()
            if (park) isFocusable = false
        }
    }

    private fun closeList(c: Line.Choice) = parked {
        list.set(emptyList())
        listOf = null
        build()
        onResize()
        stops.firstOrNull { it.first === c }?.let { (l, v) -> chosenOf(l, v).requestFocus() }
    }

    override fun onDraw(canvas: Canvas) {
        val r = th.px(RADIUS)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, back)
        for (y in hairlines) canvas.drawRect(pad + th.px(8f), y, width - pad - th.px(8f), y + th.px(1f), line)
    }

    /** The panel takes every key that would let the focus out (a pill's row end, the first line's Up). */
    override fun focusSearch(focused: View?, direction: Int): View? = focused

    /**
     * A pill of a segmented row or a chip: idle the calm fill with the muted label, chosen a lighter fill with the label
     * in ink, focused white with dark text (the design's focus for controls).
     */
    @SuppressLint("ViewConstructor")
    private class Pill(ctx: Context, th: Theme, val label: String, size: Float) : FocusItem(ctx, th) {
        private val idle = textPaint(size, th.mutedSurface, 400, android.graphics.Paint.Align.CENTER)
        private val on = textPaint(size, th.ink, 500, android.graphics.Paint.Align.CENTER)
        private val lit = textPaint(size, FocusHeader.FOCUS_INK, 500, android.graphics.Paint.Align.CENTER)
        private val calm = fillPaint(th.calm)
        private val chosenFill = fillPaint(th.focusFill)
        private val focusFill = fillPaint(th.focusSolid ?: th.ink)
        val wantedWidth = on.measureText(label) + th.px(36f)
        var chosen = false
            set(v) { if (v == field) return; field = v; contentDescription = if (v) "$label ✓" else label; invalidate() }

        init { contentDescription = label }

        override fun onDraw(canvas: Canvas) {
            val f = isFocused
            val r = box.height() / 2
            canvas.drawRoundRect(box, r, r, if (f) focusFill else if (chosen) chosenFill else calm)
            val p = if (f) lit else if (chosen) on else idle
            canvas.drawText(label, box.centerX(), box.centerY() - (p.ascent() + p.descent()) / 2, p)
        }

        override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
    }

    companion object {
        const val PAD = 22f
        const val LABEL_H = 38f
        const val SEG_H = 52f
        const val CHIP_H = 44f
        const val ROW_H = 56f
        const val RADIUS = 18f
        /** Where the panel's top stands under the header (the mockups': 118). */
        const val TOP = 118f
        /** The page's content under an open panel (the mockups' `.dimc`): readable, clearly behind. */
        const val DIM = 0.38f
    }
}
