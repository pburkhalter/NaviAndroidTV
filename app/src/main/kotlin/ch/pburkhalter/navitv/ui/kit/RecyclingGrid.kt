package ch.pburkhalter.navitv.ui.kit

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * A grid for long lists (all movies, episodes …; docs/design.md → Efficiency), without AndroidX: fixed cells of
 * [cellW] × [cellH] in [columns] columns, [gapX] apart, rows [pitchY] apart. Only the rows on screen plus one buffer row
 * exist; scrolling rebinds cells that left the picture ([bind]; a cell for an index ≥ [count] is hidden).
 *
 * Focus: the D-pad moves by index (never geometrically into a row that is not on screen); the grid scrolls only when the
 * focused row would leave the visible rows (a short animated scroll of the grid's own scroll offset, no re-recording of
 * the cells). Leaving the grid (Up from the first row, Left from the first column, Right from the last, Down from the
 * last row) is the normal focus search. [focusIndex] survives everything, so Back restores the same item
 * ([focusCurrent]).
 */
@SuppressLint("ViewConstructor")
class RecyclingGrid<C : FocusItem>(
    ctx: Context,
    columns: Int,
    cellW: Float,
    cellH: Float,
    gapX: Float,
    pitchY: Float,
    private val make: () -> C,
    private val bind: (C, Int) -> Unit,
) : ViewGroup(ctx), Recycling {
    /** The shape ([reshape] changes it: the overview's cover size). */
    var columns = columns
        private set
    var cellW = cellW
        private set
    var cellH = cellH
        private set
    private var gapX = gapX
    private var pitchY = pitchY
    /**
     * Px at the grid's bottom where rows are seen but never focused: the overview grids reach the screen's edge like
     * the design's views (the next row peeks in under [CONTENT_BOTTOM]); the focus scrolls such a row up first.
     */
    var peek = 0
        set(v) { if (v == field) return; field = v; if (height > 0) fill() }
    override var count = 0
        private set
    override var focusIndex = 0
        private set
    /** The focused index changed (the episodes page shows the focused episode). */
    var onFocusIndex: ((Int) -> Unit)? = null

    private val cells = ArrayList<C>()
    private val rowOf = HashMap<C, Int>()
    /** The first visible row (scroll position in rows). */
    private var top = 0
    /** After a [reshape]: the row to keep in view once the new size is known; -1 when the person scrolled since. */
    private var pinRow = -1
    private var pad = -1
    private var scroll: ValueAnimator? = null

    private val rows: Int get() = (count + columns - 1) / columns
    /**
     * Rows that fit completely. The view's height is whole pixels while rows may not be (a cover size other than the
     * design's: 253.75 px cards): the height cut to an Int must not lose the last row (one pixel of slack).
     */
    private val fullRows: Int get() = rowsThatFit(height)

    private fun rowsThatFit(availableHeight: Int): Int =
        max(1, ((availableHeight - peek - 2 * pad - cellH + 1) / pitchY).toInt() + 1)
    /** Rows on screen: the full ones, the one partly under them, and those in the [peek] band. */
    private val shownRows: Int get() = max(fullRows + 1, ceil((height - pad) / pitchY).toInt())

    init {
        // The cells' focus rim draws into the pad around them; the grid clips at its own bounds (pad included).
        clipChildren = true
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
        isVerticalFadingEdgeEnabled = true
        setFadingEdgeLength((cellH / 12).toInt())
    }

    override fun getTopFadingEdgeStrength(): Float =
        if (scrollY > 0 && rowCutAt(scrollY.toFloat())) 1f else 0f

    override fun getBottomFadingEdgeStrength(): Float =
        if (rowCutAt(scrollY + height.toFloat())) 1f else 0f

    private fun rowCutAt(y: Float): Boolean {
        val relative = y - pad
        if (relative <= 0f || pitchY <= 0f) return false
        val row = (relative / pitchY).toInt()
        return row < rows && relative - row * pitchY in 1f..<cellH
    }

    override fun hasOverlappingRendering() = false

    /** New data: [n] items; keeps the focus index when it still exists, else the last one. */
    fun setCount(n: Int, keepFocus: Boolean = true) {
        val was = count
        count = n
        pinRow = -1
        if (!keepFocus) focusIndex = 0
        focusIndex = focusIndex.coerceIn(0, max(0, n - 1))
        if (was == 0 && n > 0) filled?.let { filled = null; it() }
        if (height == 0) return
        top = clampTop(top)
        scroll?.cancel()
        scrollTo(0, (top * pitchY).toInt())
        rebuild(top, top)
    }

    private var filled: (() -> Unit)? = null

    override fun whenFilled(action: () -> Unit) { filled = action }

    /** Binds the cells again (data for their indexes arrived). */
    override fun rebind() { for (c in cells) rowOf[c]?.let { r -> bindRow(c, r) } }

    /** The cell showing [index], if it exists now. */
    override fun cellFor(index: Int): C? = cells.firstOrNull { indexOf(it) == index && it.visibility == VISIBLE }

    /**
     * Focuses [index] (scrolled into view at once): restoring the focus after Back, the first item on entry. Before the
     * grid has its cells (just added to a page) the request waits for them.
     */
    override fun focusCurrent(index: Int): Boolean {
        if (count == 0) return false
        focusIndex = index.coerceIn(0, count - 1)
        // Not on screen (its page was popped or covered meanwhile: a late answer, a posted request): no focus.
        if (isAttachedToWindow && !isShown) return false
        // Not laid out, or its cells not bound yet (that runs right after the first layout): wait for them.
        if (cells.isEmpty() || height == 0 || rowOf.isEmpty()) { focusPending = true; return true }
        reveal(focusIndex / columns, animate = false)
        val c = cellFor(focusIndex)
        // A cell not measured yet (bound just now, before its layout pass) cannot take the focus: after the layout.
        if (c == null) return false
        if (c.width == 0) { focusPending = true; requestLayout(); return true }
        return c.requestFocus()
    }

    private var focusPending = false

    /**
     * Makes [index] the current item without the focus (the A–Z bar jumped there; the focus comes with
     * [focusCurrent]): its row scrolls to the top, as far as the grid scrolls.
     */
    fun moveTo(index: Int) {
        if (count == 0) return
        focusIndex = index.coerceIn(0, count - 1)
        if (height == 0 || rowOf.isEmpty()) return
        reveal(focusIndex / columns, animate = true, atTop = true)
    }

    override fun toStart() = moveTo(0)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val availableHeight = MeasureSpec.getSize(heightMeasureSpec)
        val measuredHeight = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.AT_MOST) {
            if (pad < 0) pad = make().pad
            val lastRow = rowsThatFit(availableHeight) - 1
            val wholeRowsHeight = (lastRow * pitchY).toInt() + cellH.toInt() + 2 * pad + peek
            min(availableHeight, wholeRowsHeight)
        } else availableHeight
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), measuredHeight)
        if (cells.isEmpty()) return
        val ws = MeasureSpec.makeMeasureSpec(cellW.toInt() + 2 * pad, MeasureSpec.EXACTLY)
        val hs = MeasureSpec.makeMeasureSpec(cellH.toInt() + 2 * pad, MeasureSpec.EXACTLY)
        for (c in cells) c.measure(ws, hs)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (h == 0) return
        if (h != oldh && oldh > 0 && hasFocus()) {
            scroll?.cancel()
            scroll = null
            pinRow = focusIndex / columns
        }
        fill()
    }

    /**
     * Another shape: [columns] cells of [cellW] × [cellH] a row, [gapX] apart, rows [pitchY] apart (an overview's view or
     * size changed). The cells are made anew for it ([make]: with [remake] even for the same shape, another kind of
     * cell) and bound again; the focused item stays the current one and in view. The caller sizes the grid for its
     * rows. Nothing happens when the shape is the same and nothing asks for new cells.
     */
    fun reshape(columns: Int, cellW: Float, cellH: Float, pitchY: Float, gapX: Float = this.gapX, remake: Boolean = false) {
        if (!remake && columns == this.columns && cellW == this.cellW && cellH == this.cellH && pitchY == this.pitchY) {
            // Only the gaps (an overview's A–Z bar switched): the cells stay and move at the next layout.
            if (gapX != this.gapX) { this.gapX = gapX; requestLayout() }
            return
        }
        this.columns = columns
        this.cellW = cellW
        this.cellH = cellH
        setFadingEdgeLength((cellH / 12).toInt())
        this.gapX = gapX
        this.pitchY = pitchY
        scroll?.cancel()
        scroll = null
        for (c in cells) c.request?.cancel()
        removeAllViews()
        cells.clear()
        pad = -1
        rowOf.clear()
        // The current item stays in view, scrolled only as far as needed (from the top when it fits there), once the
        // new height is known (the caller resizes the grid after this).
        pinRow = focusIndex / columns
        top = 0
        if (height > 0) fill()
    }

    /** The pool for the height and shape: cells made where missing, then the rows placed and bound (posted). */
    private fun fill() {
        // The pool: the rows on screen (full, partly visible, peeking) and one buffer row for scrolling.
        if (pad < 0) pad = make().pad // the rim's room decides how many rows fit
        val need = (shownRows + 1) * columns
        while (cells.size < need) {
            val c = make()
            c.onFocusChangeListener = OnFocusChangeListener { v, has ->
                @Suppress("UNCHECKED_CAST")
                if (has) indexOf(v as C).takeIf { it >= 0 }?.let { i -> focusIndex = i; onFocusIndex?.invoke(i) }
            }
            c.visibility = INVISIBLE
            cells += c
            addViewInLayout(c, -1, LayoutParams(cellW.toInt() + 2 * pad, cellH.toInt() + 2 * pad), true)
        }
        // Measure the new cells and place the rows (posted: a layout pass is running).
        post {
            requestLayout()
            top = clampTop(if (pinRow >= 0) max(0, pinRow - fullRows + 1) else top)
            scrollTo(0, (top * pitchY).toInt())
            rebuild(top, top)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (c in cells) rowOf[c]?.let { place(c, it) }
        if (focusPending && rowOf.isNotEmpty() && cells.first().measuredWidth > 0) { focusPending = false; post { if (isShown) focusCurrent() } }
    }

    private fun indexOf(c: C): Int {
        val r = rowOf[c] ?: return -1
        return r * columns + cells.indexOf(c) % columns
    }

    private fun place(c: C, row: Int) {
        val col = cells.indexOf(c) % columns
        val x = (col * (cellW + gapX)).toInt()
        val y = (row * pitchY).toInt()
        c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
    }

    private fun bindRow(c: C, row: Int) {
        val i = row * columns + cells.indexOf(c) % columns
        if (i < count) {
            bind(c, i)
            if (c.visibility != VISIBLE) c.visibility = VISIBLE
        } else if (c.visibility != INVISIBLE) c.visibility = INVISIBLE
    }

    private fun clampTop(t: Int): Int = t.coerceIn(0, max(0, rows - fullRows))

    /**
     * Gives cells to the rows shown from the top row [to] (first) and to those still on screen from [from] (while
     * scrolling there); cells of other rows are reused. Cells of one pool column (index % columns) always show that
     * column.
     */
    private fun rebuild(from: Int, to: Int) {
        val n = shownRows
        val lo = min(from, to)
        val hi = max(from, to) + n - 1
        val groups = cells.size / columns
        // Pool rows (groups of [columns] cells) by the row they show.
        // The target's rows first; the rows scrolling out only as far as the pool reaches.
        val wanted = ((to until to + n) + (lo..hi).filter { it < to || it >= to + n }).take(groups).toSet()
        val shown = HashSet<Int>()
        val free = ArrayList<Int>()
        for (g in 0 until groups) {
            val r = rowOf[cells[g * columns]]
            if (r != null && r in wanted && shown.add(r)) continue
            free += g
        }
        for (row in wanted) {
            if (row in shown) continue
            val g = free.removeFirstOrNull() ?: break
            for (k in 0 until columns) {
                val c = cells[g * columns + k]
                rowOf[c] = row
                place(c, row)
                bindRow(c, row)
            }
        }
        // Pool rows left over (short lists) show nothing.
        for (g in free) for (k in 0 until columns) {
            val c = cells[g * columns + k]
            rowOf.remove(c)
            if (c.visibility != INVISIBLE) c.visibility = INVISIBLE
        }
    }

    /** Scrolls so [row] is completely visible (only as far as needed; [atTop]: as the first row). */
    private fun reveal(row: Int, animate: Boolean, atTop: Boolean = false) {
        pinRow = -1
        val t = clampTop(when {
            atTop || row < top -> row
            row > top + fullRows - 1 -> row - fullRows + 1
            else -> top
        })
        if (t == top && scroll == null) return
        // Keep the rows still on screen while a previous scroll is under way.
        val old = min(top, (scrollY / pitchY).toInt())
        top = t
        rebuild(old, t)
        scroll?.cancel()
        val to = (t * pitchY).toInt()
        if (!animate || scrollY == to) { scroll = null; scrollTo(0, to); return }
        scroll = ValueAnimator.ofInt(scrollY, to).setDuration(SCROLL_MS).apply {
            interpolator = DECEL
            addUpdateListener { scrollTo(0, it.animatedValue as Int) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { if (scroll === animation) scroll = null }
            })
            start()
        }
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        @Suppress("UNCHECKED_CAST")
        val c = focused as? C
        val i = if (c != null && c.parent === this) indexOf(c) else -1
        if (i < 0) return super.focusSearch(focused, direction)
        val col = i % columns
        val row = i / columns
        val target = when (direction) {
            FOCUS_LEFT -> if (col > 0) i - 1 else -1
            FOCUS_RIGHT -> if (col < columns - 1 && i + 1 < count) i + 1 else -1
            FOCUS_UP -> if (row > 0) i - columns else -1
            FOCUS_DOWN -> if (row < rows - 1) min(i + columns, count - 1) else -2
            else -> -1
        }
        if (target == -2) return focused // the last row: stay
        if (target < 0) {
            // Leaving the grid: the normal search, but never into one of our own cells (they may be off screen).
            val v = super.focusSearch(focused, direction)
            return if (v != null && v.parent === this) focused else v
        }
        reveal(target / columns, animate = true)
        return cellFor(target) ?: focused
    }

    companion object {
        private const val SCROLL_MS = 180L
        private val DECEL = DecelerateInterpolator(1.6f)
    }
}
