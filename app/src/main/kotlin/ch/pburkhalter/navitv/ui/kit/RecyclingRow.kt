package ch.pburkhalter.navitv.ui.kit

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import kotlin.math.max
import kotlin.math.min

/**
 * One row of cards that scrolls sideways when it has more than fit (a library row with more than five cards): fixed
 * cells of [cellW] × [cellH], [gap] apart, only the cells on screen plus one buffer exist ([bind] rebinds a cell that
 * comes in). The focus moves by index and the row scrolls only when the focused card would leave it (a short animated
 * scroll of the row's own offset: no layout, no re-recording of the cards). Cards outside the visible window are not
 * focusable, so focus search from outside (Up/Down) never lands on one off screen. The view is as wide as the content
 * plus the rim's room on both sides, so the focus rim stays inside it.
 */
@SuppressLint("ViewConstructor")
class RecyclingRow<C : FocusItem>(
    ctx: Context,
    private val cellW: Float,
    private val cellH: Float,
    private val gap: Float,
    private val make: () -> C,
    private val bind: (C, Int) -> Unit,
) : ViewGroup(ctx), Recycling {
    override var count = 0
        private set
    override var focusIndex = 0
        private set
    /** The focused index changed. */
    var onFocusIndex: ((Int) -> Unit)? = null
    /**
     * Room (px) around the cells inside the row, for a focused card that comes up larger than its cell (Fokus's Apps
     * lift): the row clips its children, so without it the lifted card's rim would be cut at the row's edges.
     */
    var inset = 0

    private val cells = ArrayList<C>()
    private val indexOf = HashMap<C, Int>()
    /** The first visible card (scroll position in cards). */
    private var first = 0
    private var pad = 0
    private var scroll: ValueAnimator? = null
    private val pitch: Float get() = cellW + gap
    /** Cards that fit completely. */
    private val visible: Int get() = max(1, ((width - 2 * pad - 2 * inset + gap) / pitch).toInt())

    init {
        clipChildren = true
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
    }

    override fun hasOverlappingRendering() = false

    /** New data: [n] items (the focus index stays when it still exists). */
    fun setCount(n: Int, keepFocus: Boolean = true) {
        val was = count
        count = n
        if (!keepFocus) { focusIndex = 0; first = 0 }
        focusIndex = focusIndex.coerceIn(0, max(0, n - 1))
        if (was == 0 && n > 0) filled?.let { filled = null; it() }
        if (width == 0) return
        first = clampFirst(first)
        scroll?.cancel(); scroll = null
        scrollTo((first * pitch).toInt(), 0)
        rebuild(first, first)
    }

    private var filled: (() -> Unit)? = null

    override fun whenFilled(action: () -> Unit) { filled = action }

    /** Binds the cells again (their data changed). */
    override fun rebind() { for (c in cells) indexOf[c]?.let { bindCell(c, it) } }

    /** The cell showing [index], if it exists now. */
    override fun cellFor(index: Int): C? = cells.firstOrNull { indexOf[it] == index && it.visibility == VISIBLE }

    override fun toStart() {
        focusIndex = 0
        if (count > 0 && width > 0 && indexOf.isNotEmpty()) reveal(0, animate = true)
    }

    /**
     * Makes [index] the current card without the focus (Fokus's Folgen as Bilder: each season's row at its episode to
     * continue), scrolled into view once the row has its cells.
     */
    fun moveTo(index: Int) {
        if (count == 0) return
        focusIndex = index.coerceIn(0, count - 1)
        if (width > 0 && indexOf.isNotEmpty()) reveal(focusIndex, animate = false) else first = focusIndex
    }

    /** Focuses [index] (scrolled into view at once); before the row has its cells the request waits for them. */
    override fun focusCurrent(index: Int): Boolean {
        if (count == 0) return false
        focusIndex = index.coerceIn(0, count - 1)
        // Not on screen (its page was popped or covered meanwhile: a late answer, a posted request): no focus.
        if (isAttachedToWindow && !isShown) return false
        // Not laid out, or its cells not bound yet (that runs right after the first layout): wait for them.
        if (cells.isEmpty() || width == 0 || indexOf.isEmpty()) { focusPending = true; return true }
        reveal(focusIndex, animate = false)
        val c = cellFor(focusIndex)
        // A cell not measured yet (bound just now, before its layout pass) cannot take the focus: after the layout.
        if (c == null) return false
        if (c.width == 0) { focusPending = true; requestLayout(); return true }
        return c.requestFocus()
    }

    private var focusPending = false

    /** The centre of card [index] in this row's coordinates, with the row where it scrolls to (Up/Down by place). */
    fun centreX(index: Int): Float = inset + pad + (index - first) * pitch + cellW / 2

    /** The card on screen whose centre lies nearest [x] (this row's coordinates, as [centreX]); -1 without cards. */
    fun nearestTo(x: Float): Int = RowMath.nearest(x - inset - pad, first, visible, count, pitch, cellW)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        val ws = MeasureSpec.makeMeasureSpec(cellW.toInt() + 2 * pad, MeasureSpec.EXACTLY)
        val hs = MeasureSpec.makeMeasureSpec(cellH.toInt() + 2 * pad, MeasureSpec.EXACTLY)
        for (c in cells) c.measure(ws, hs)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w == 0) return
        if (cells.isEmpty()) pad = make().pad
        // The visible cards, the one scrolling in and one buffer.
        val need = visible + 2
        while (cells.size < need) {
            val c = make()
            c.onFocusChangeListener = OnFocusChangeListener { v, has ->
                @Suppress("UNCHECKED_CAST")
                if (has) indexOf[v as C]?.let { i -> focusIndex = i; onFocusIndex?.invoke(i) }
            }
            c.visibility = INVISIBLE
            cells += c
            addViewInLayout(c, -1, LayoutParams(cellW.toInt() + 2 * pad, cellH.toInt() + 2 * pad), true)
        }
        post {
            requestLayout()
            first = clampFirst(first)
            scrollTo((first * pitch).toInt(), 0)
            rebuild(first, first)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (c in cells) indexOf[c]?.let { place(c, it) }
        if (focusPending && indexOf.isNotEmpty() && cells.first().measuredWidth > 0) { focusPending = false; post { if (isShown) focusCurrent() } }
    }

    private fun place(c: C, i: Int) {
        val x = inset + (i * pitch).toInt()
        c.layout(x, inset, x + c.measuredWidth, inset + c.measuredHeight)
    }

    private fun bindCell(c: C, i: Int) {
        if (i < count) {
            bind(c, i)
            if (c.visibility != VISIBLE) c.visibility = VISIBLE
        } else if (c.visibility != INVISIBLE) c.visibility = INVISIBLE
        // Only the cards on screen take the focus from outside.
        c.isFocusable = i in first until first + visible
    }

    private fun clampFirst(f: Int): Int = f.coerceIn(0, max(0, count - visible))

    /** Cells for the cards visible from [to] (first) and those still on screen from [from] (while scrolling). */
    private fun rebuild(from: Int, to: Int) {
        val lo = min(from, to)
        val hi = max(from, to) + visible
        val wanted = ((to..to + visible) + (lo..hi).filter { it < to || it > to + visible }).filter { it >= 0 }.take(cells.size).toSet()
        val shown = HashSet<Int>()
        val free = ArrayList<C>()
        for (c in cells) {
            val i = indexOf[c]
            if (i != null && i in wanted && shown.add(i)) continue
            free += c
        }
        for (i in wanted) {
            if (i in shown) continue
            val c = free.removeFirstOrNull() ?: break
            indexOf[c] = i
            place(c, i)
            bindCell(c, i)
        }
        for (c in free) { indexOf.remove(c); if (c.visibility != INVISIBLE) c.visibility = INVISIBLE; c.isFocusable = false }
        for (c in cells) indexOf[c]?.let { c.isFocusable = it < count && it in first until first + visible }
    }

    /** Scrolls so card [i] is completely visible (only as far as needed). */
    private fun reveal(i: Int, animate: Boolean) {
        val f = clampFirst(when {
            i < first -> i
            i > first + visible - 1 -> i - visible + 1
            else -> first
        })
        if (f == first && scroll == null) return
        val old = min(first, (scrollX / pitch).toInt())
        first = f
        rebuild(old, f)
        scroll?.cancel()
        val to = (f * pitch).toInt()
        if (!animate || scrollX == to) { scroll = null; scrollTo(to, 0); return }
        scroll = ValueAnimator.ofInt(scrollX, to).setDuration(SCROLL_MS).apply {
            interpolator = DECEL
            addUpdateListener { scrollTo(it.animatedValue as Int, 0) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { if (scroll === animation) scroll = null }
            })
            start()
        }
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        @Suppress("UNCHECKED_CAST")
        val c = focused as? C
        val i = if (c != null && c.parent === this) indexOf[c] ?: -1 else -1
        if (i < 0) return super.focusSearch(focused, direction)
        val target = when (direction) {
            FOCUS_LEFT -> if (i > 0) i - 1 else -1
            FOCUS_RIGHT -> if (i + 1 < count) i + 1 else -2
            else -> -1
        }
        if (target == -2) return focused // the last card: stay
        if (target < 0) {
            val v = super.focusSearch(focused, direction)
            return if (v != null && v.parent === this) focused else v
        }
        reveal(target, animate = true)
        return cellFor(target)?.also { it.isFocusable = true } ?: focused
    }

    companion object {
        private const val SCROLL_MS = 180L
        private val DECEL = DecelerateInterpolator(1.6f)
    }
}

/** A row's arithmetic without views (JVM-tested). */
object RowMath {
    /**
     * The card nearest [x] among those on screen of a row whose card [first] is the first visible one, [visible] fit,
     * [count] exist, [pitch] apart and [cellW] wide; [x] is measured from the first visible card's left edge. A row
     * shorter than the place: its last card. -1 without cards.
     */
    fun nearest(x: Float, first: Int, visible: Int, count: Int, pitch: Float, cellW: Float): Int {
        if (count <= 0) return -1
        val last = min(count, first + max(1, visible)) - 1
        val k = first + Math.round((x - cellW / 2) / pitch)
        return k.coerceIn(min(first, last), last)
    }
}
