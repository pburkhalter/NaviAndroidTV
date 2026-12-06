package ch.pburkhalter.navitv.ui.kit

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import ch.pburkhalter.navitv.theme.Theme
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A list of lines of different heights that recycles its cells (Fokus's Folgen as Liste, owner 2026-12-06: every
 * season's episodes with the season's head between them). Each line has its shape's height ([setLines]: `shape`) and its
 * slot (the shape and the gap after it); only the lines in view plus a buffer have a cell, bound by [bind] when they
 * come in; a cell is one full-width [FocusItem] that draws whatever its line is. Cells are made as the view needs them
 * (a handful, once), never per key.
 *
 * Focus moves by line (Up/Down, never geometrically into a line off screen); the list scrolls only as far as the focused
 * line needs (with [keepPrevious] the line before it too: a season's first episode keeps its head in view), animated on
 * its own scroll offset. Left/Right ask [sideways] for a line to go to (Liste's season jump); without it they leave the
 * list. Leaving: Up from the first line, Left/Right without [sideways]. A line cut by an edge fades there ([EdgeFade]).
 */
@SuppressLint("ViewConstructor")
class RecyclingList<C : FocusItem>(
    ctx: Context,
    private val make: () -> C,
    private val bind: (C, Int) -> Unit,
) : ViewGroup(ctx), Recycling {
    override var count = 0
        private set
    override var focusIndex = 0
        private set
    /** The focused line changed. */
    var onFocusIndex: ((Int) -> Unit)? = null
    /** Left ([dir] −1) or Right (+1) from line [i]: the line to go to, −1 to stay; null: Left/Right leave the list. */
    var sideways: ((i: Int, dir: Int) -> Int)? = null
    /** A line that brings the one before it into view with it (a season's first episode its head). */
    var keepPrevious: ((Int) -> Boolean)? = null

    /** The slots' tops (px from the list's top; `tops[count]` the whole length) and the shapes' heights. */
    private var tops = FloatArray(1)
    private var shapes = FloatArray(0)
    private val cells = ArrayList<C>()
    private val lineOf = HashMap<C, Int>()
    private var pad = -1
    private var scroll: ValueAnimator? = null
    /** Where the list scrolls to (px; the animation's end). */
    private var target = 0
    private var focusPending = false
    private var filled: (() -> Unit)? = null

    init {
        clipChildren = true
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
    }

    private val edges = EdgeFade(Theme.get(ctx), this) { super.dispatchDraw(it) }

    override fun dispatchDraw(canvas: Canvas) = edges.draw(canvas, scrollY.toFloat(), (scrollY + height).toFloat(), scrollY > 0)

    override fun hasOverlappingRendering() = false

    /**
     * New lines: [n] of them, line i's shape [shape] (i) px high in a slot of [slot] (i) px. The focused line stays when
     * [keepFocus] and it still exists (its cell is bound anew), else the first.
     */
    fun setLines(n: Int, shape: (Int) -> Float, slot: (Int) -> Float, keepFocus: Boolean = true) {
        val was = count
        val hadFocus = hasFocus()
        count = n
        tops = FloatArray(n + 1)
        shapes = FloatArray(n)
        for (i in 0 until n) { shapes[i] = shape(i); tops[i + 1] = tops[i] + slot(i) }
        if (!keepFocus) { focusIndex = 0; pendingTop = -1; pendingReveal = false }
        focusIndex = focusIndex.coerceIn(0, max(0, n - 1))
        if (was == 0 && n > 0) filled?.let { filled = null; it() }
        scroll?.cancel()
        scroll = null
        target = clamp(if (keepFocus) scrollY else 0)
        scrollTo(0, target)
        for (c in cells) lineOf.remove(c)
        if (height > 0) rebuild() else requestLayout()
        // The cell that had the focus may show another line now: the current line's cell takes it.
        if (hadFocus) cellFor(focusIndex)?.requestFocus()
    }

    override fun whenFilled(action: () -> Unit) { filled = action }

    override fun rebind() { for (c in cells) lineOf[c]?.let { bind(c, it) } }

    override fun cellFor(index: Int): C? = cells.firstOrNull { lineOf[it] == index && it.visibility == VISIBLE }

    /** The line at the list's top edge (where it shows from). */
    val firstShown: Int get() = lineAt(scrollY.toFloat())

    override fun focusCurrent(index: Int): Boolean {
        if (count == 0) return false
        focusIndex = index.coerceIn(0, count - 1)
        if (isAttachedToWindow && !isShown) return false
        if (height == 0 || pad < 0) { waitForCells(); return true }
        reveal(focusIndex, animate = false)
        // Laid out just now (a key's layout ran before the frame's): the cells its first size posts are made here.
        if (cellFor(focusIndex) == null) rebuild()
        val c = cellFor(focusIndex) ?: return false
        if (c.width == 0) { waitForCells(); requestLayout(); return true }
        return c.requestFocus()
    }

    /**
     * [focusCurrent] came before the list had its cells (a tab shown in the same key: Fokus's Folgen, Right then Down at
     * once): its line takes the focus once they are made ([takePending]), as long as the focus is still where it was.
     */
    private fun waitForCells() {
        focusPending = true
        pendingFrom = rootView.findFocus()
    }

    /** Where the focus was when [focusCurrent] had to wait: the person may have gone on meanwhile, then it lapses. */
    private var pendingFrom: View? = null

    private fun takePending() {
        if (!focusPending || lineOf.isEmpty()) return
        focusPending = false
        val from = pendingFrom
        pendingFrom = null
        val now = rootView.findFocus()
        if (isShown && (now == null || now === from)) focusCurrent()
    }

    /** Makes [index] the current line without the focus, shown from the list's top ([atTop]) or as far as it needs. */
    fun moveTo(index: Int, atTop: Boolean = true, animate: Boolean = false) {
        if (count == 0) return
        focusIndex = index.coerceIn(0, count - 1)
        if (height == 0) { if (atTop) pendingTop = focusIndex else pendingReveal = true; return }
        if (atTop) slide(clamp(tops[focusIndex].toInt()), animate) else reveal(focusIndex, animate)
    }

    /** [moveTo]s that came before the list had its height (a hidden tab's list): the top line, then the current one. */
    private var pendingTop = -1
    private var pendingReveal = false

    override fun toStart() = moveTo(0, atTop = true, animate = true)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        for (c in cells) lineOf[c]?.let { measureCell(c, it) }
    }

    private fun measureCell(c: C, line: Int) {
        c.measure(MeasureSpec.makeMeasureSpec(width.coerceAtLeast(measuredWidth), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec((shapes[line] + 2 * pad).toInt(), MeasureSpec.EXACTLY))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (h == 0) return
        if (pad < 0) pad = make().pad
        post {
            if (pendingTop >= 0) { target = clamp(tops[pendingTop.coerceAtMost(count)].toInt()); pendingTop = -1 }
            target = clamp(target)
            scrollTo(0, target)
            if (pendingReveal) { pendingReveal = false; reveal(focusIndex, animate = false) }
            rebuild()
            // The first cells are made here, after the layout that gave the list its size: a request that waited for
            // them is served now (no further layout may come to serve it, and a late one took the focus out of turn).
            takePending()
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (c in cells) lineOf[c]?.let { place(c, it) }
        if (focusPending && lineOf.isNotEmpty()) post { takePending() }
    }

    private fun place(c: C, line: Int) {
        if (c.measuredWidth != width || c.measuredHeight != (shapes[line] + 2 * pad).toInt()) measureCell(c, line)
        val y = tops[line].toInt()
        c.layout(0, y, c.measuredWidth, y + c.measuredHeight)
    }

    /** The line whose slot holds [y] (px from the list's top). */
    private fun lineAt(y: Float): Int {
        if (count == 0) return 0
        var lo = 0
        var hi = count - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (tops[mid] <= y) lo = mid else hi = mid - 1
        }
        return lo
    }

    /** How far the list scrolls: its last line's shape (and rim) ends on its bottom edge. */
    private fun clamp(y: Int): Int {
        if (count == 0) return 0
        val end = tops[count - 1] + shapes[count - 1] + 2 * max(pad, 0)
        return y.coerceIn(0, max(0, (end - height).toInt()))
    }

    /**
     * Cells for every line between where the list is and where it scrolls to, and one line beyond either end; the cells
     * of other lines are free again (never the focused one: it keeps its line).
     */
    private fun rebuild() {
        if (height == 0 || pad < 0) return
        val lo = min(scrollY, target).toFloat()
        val hi = (max(scrollY, target) + height).toFloat()
        val first = max(0, lineAt(lo) - 1)
        val last = min(count - 1, lineAt(hi) + 1)
        val free = ArrayList<C>()
        for (c in cells) {
            val l = lineOf[c]
            if (l == null || l < first || l > last) {
                if (l != null && c.isFocused && l < count) continue
                lineOf.remove(c)
                free += c
            }
        }
        val shown = HashSet<Int>()
        for (c in cells) lineOf[c]?.let { shown += it }
        if (count > 0) for (line in first..last) {
            if (line in shown) continue
            val c = free.removeLastOrNull() ?: newCell()
            lineOf[c] = line
            bind(c, line)
            measureCell(c, line)
            place(c, line)
            if (c.visibility != VISIBLE) c.visibility = VISIBLE
        }
        for (c in free) if (c.visibility != INVISIBLE) c.visibility = INVISIBLE
        invalidate()
    }

    private fun newCell(): C {
        val c = make()
        c.onFocusChangeListener = OnFocusChangeListener { v, has ->
            @Suppress("UNCHECKED_CAST")
            if (has) lineOf[v as C]?.let { i -> focusIndex = i; onFocusIndex?.invoke(i) }
        }
        cells += c
        addViewInLayout(c, -1, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT), true)
        return c
    }

    /** Scrolls so line [i]'s shape (and its rim) is wholly in view, the line before it too where asked and it fits. */
    private fun reveal(i: Int, animate: Boolean) {
        if (i !in 0 until count) return
        val top = tops[i]
        val bottom = top + shapes[i] + 2 * pad
        var from = if (keepPrevious?.invoke(i) == true && i > 0) tops[i - 1] else top
        if (bottom - from > height) from = top
        var to = target
        if (from < to) to = from.toInt()
        else if (bottom > to + height) to = (bottom - height).toInt()
        slide(clamp(to), animate)
    }

    private fun slide(to: Int, animate: Boolean) {
        if (to == target && scroll == null && scrollY == to) return
        target = to
        scroll?.cancel()
        scroll = null
        // A jump farther than the list is high (a season's jump) does not animate: no cells for all that lies between.
        if (!animate || !isShown || abs(to - scrollY) > height) { scrollTo(0, to); rebuild(); return }
        rebuild()
        scroll = ValueAnimator.ofInt(scrollY, to).setDuration(SCROLL_MS).apply {
            interpolator = DECEL
            addUpdateListener { scrollTo(0, it.animatedValue as Int) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (scroll !== animation) return
                    scroll = null
                    rebuild()
                }
            })
            start()
        }
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        @Suppress("UNCHECKED_CAST")
        val c = focused as? C
        val i = if (c != null && c.parent === this) lineOf[c] ?: -1 else -1
        if (i < 0) return super.focusSearch(focused, direction)
        val side = sideways
        val to = when (direction) {
            FOCUS_UP -> if (i > 0) i - 1 else LEAVE
            FOCUS_DOWN -> if (i < count - 1) i + 1 else STAY
            FOCUS_LEFT, FOCUS_RIGHT -> side?.invoke(i, if (direction == FOCUS_LEFT) -1 else 1)?.let { if (it < 0) STAY else it } ?: LEAVE
            else -> LEAVE
        }
        if (to == STAY) return focused
        if (to == LEAVE) {
            val v = super.focusSearch(focused, direction)
            return if (v != null && v.parent === this) focused else v
        }
        focusIndex = to
        reveal(to, animate = true)
        return cellFor(to) ?: focused
    }

    private companion object {
        const val STAY = -2
        const val LEAVE = -3
        const val SCROLL_MS = 180L
        val DECEL = DecelerateInterpolator(1.6f)
    }
}
