package ch.pburkhalter.navitv.ui.kit

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.ui.GlassCard

/** One line of text in a list slot, on its baseline [baseline] px below the slot's top (a section heading, a note). */
@SuppressLint("ViewConstructor")
class SlotText(ctx: Context, paint: android.text.TextPaint, baseline: Float, private val inset: Float = 0f) : View(ctx) {
    var text = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var baseline = baseline
        set(v) { if (v == field) return; field = v; invalidate() }
    private val fitted = Fitted(paint)

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        if (text.isNotEmpty()) canvas.drawText(fitted.of(text, width - inset), inset, baseline, fitted.paint)
    }

    override fun hasOverlappingRendering() = false
}

/**
 * A short list of rows and headings that scrolls with the focus (settings categories, search results, accounts): each
 * child has its slot (the row's height plus the gap); the list scrolls only as far as the focused row needs (animated,
 * its own scroll offset). Up/Down go to the previous/next focusable child in order, never geometrically; Left/Right
 * leave the list by the normal search. Children are given with [set] (views are kept by the page and reused); only
 * whole rows show (one cut by an edge waits until it scrolls in: the design shows no cut rows).
 */
@SuppressLint("ViewConstructor")
class ScrollList(ctx: Context) : ViewGroup(ctx) {
    private val slots = ArrayList<Int>()
    private var anim: ValueAnimator? = null
    /**
     * Room above the first slot, for children that do not carry their focus rim themselves. A row whose view holds its
     * rim (a [FocusItem] sized with its pad, the list put a pad above the shapes' line) needs none: a pad here would push
     * every row down by it and cut the last whole row (Meine Anfragen showed 5 of 6).
     */
    var pad = 0
    /**
     * Children that belong to the one after them (a section heading and its first row; null: none). Such a child counts
     * as whole only together with the next one: a heading whose first row is cut by the bottom edge waits with it (no
     * heading alone at the list's end), and focusing that row scrolls the heading in with it where both fit.
     */
    var keepWithNext: ((View) -> Boolean)? = null

    init {
        clipChildren = true
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
    }

    override fun hasOverlappingRendering() = false

    /**
     * The children and their slot heights (px); keeps the scroll position when [keepScroll]. Children that stay are only
     * put in their new order, never removed: a focused row keeps its focus (removing it would hand the focus to
     * "‹ Zurück" for a moment, the fairy flying there and back).
     */
    fun set(items: List<Pair<View, Int>>, keepScroll: Boolean = false) {
        val next = HashSet<View>(items.size * 2)
        for ((v, _) in items) next += v
        for (i in childCount - 1 downTo 0) getChildAt(i).let { if (it !in next) removeViewInLayout(it) }
        val kept = HashSet<View>(childCount * 2)
        for (i in 0 until childCount) kept += getChildAt(i)
        detachAllViewsFromParent()
        slots.clear()
        for ((v, h) in items) {
            val lp = v.layoutParams ?: LayoutParams(-1, -2)
            if (v in kept) attachViewToParent(v, -1, lp)
            else {
                (v.parent as? ViewGroup)?.removeView(v)
                addViewInLayout(v, -1, lp, true)
            }
            slots += h
        }
        if (!keepScroll) { anim?.cancel(); scrollTo(0, 0) }
        requestLayout()
        invalidate()
    }

    private fun content(): Int = slots.sum() + 2 * pad

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, MeasureSpec.getSize(heightMeasureSpec))
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val lp = c.layoutParams
            val cw = if (lp.width > 0) lp.width else w
            val ch = if (lp.height > 0) lp.height else slots.getOrElse(i) { 0 }
            c.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var y = pad
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.layout(0, y, c.measuredWidth, y + c.measuredHeight)
            y += slots.getOrElse(i) { 0 }
        }
        scrollY = scrollY.coerceIn(0, maxOf(0, content() - height))
    }

    /**
     * Only whole children: the drawing ends above one cut by the bottom edge (a [keepWithNext] child above its cut next
     * one) and starts below one cut by the top.
     */
    override fun dispatchDraw(canvas: Canvas) {
        var top = scrollY
        var bottom = scrollY + height
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.top < top && c.bottom > top) top = c.bottom
            val end = if (i + 1 < childCount && keepWithNext?.invoke(c) == true) getChildAt(i + 1).bottom else c.bottom
            if (c.top < bottom && end > bottom) { bottom = c.top; break }
        }
        canvas.save()
        canvas.clipRect(0, top, width, bottom)
        super.dispatchDraw(canvas)
        canvas.restore()
    }

    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        if (child != null) { if (isLaidOut && child.isLaidOut) reveal(child) else post { reveal(child) } }
    }

    /**
     * Scrolls so [v] lies inside the list (with its rim), and the [keepWithNext] child above it where both fit; the first
     * and last rows scroll all the way.
     */
    private fun reveal(v: View) {
        val max = maxOf(0, content() - height)
        var target = scrollY
        val k = indexOfChild(v)
        val head = if (k > 0) getChildAt(k - 1).takeIf { keepWithNext?.invoke(it) == true && v.bottom + pad - it.top <= height } else null
        val top = head?.top ?: v.top
        if (top - pad < target) target = top - pad
        if (v.bottom + pad > target + height) target = v.bottom + pad - height
        if (k <= 1) target = 0
        target = target.coerceIn(0, max)
        if (target == scrollY) return
        anim?.cancel()
        anim = ValueAnimator.ofInt(scrollY, target).apply {
            duration = 180
            interpolator = GlassCard.DECEL
            addUpdateListener { scrollTo(0, it.animatedValue as Int) }
            start()
        }
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        if (focused == null || focused.parent !== this || (direction != FOCUS_UP && direction != FOCUS_DOWN)) return super.focusSearch(focused, direction)
        val k = indexOfChild(focused)
        val range = if (direction == FOCUS_DOWN) (k + 1 until childCount) else (k - 1 downTo 0)
        for (i in range) { val c = getChildAt(i); if (c.isFocusable && c.visibility == VISIBLE) return c }
        // Up from the first row leaves the list (the header); Down from the last stays.
        return if (direction == FOCUS_UP) super.focusSearch(focused, direction) else focused
    }

    /** The first focusable row. */
    fun first(): View? = (0 until childCount).map { getChildAt(it) }.firstOrNull { it.isFocusable && it.visibility == VISIBLE }
}
