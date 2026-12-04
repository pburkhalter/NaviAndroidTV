package ch.pburkhalter.navitv.ui.pages

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import ch.pburkhalter.navitv.core.Season
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Marks
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.kit.weight
import kotlin.math.max

/**
 * A season's pill (owner 2026-11-29, draft b): „Staffel 2“ and, muted after it, „2 ungesehen“, or the ✓ disc when every
 * episode is watched; chosen with the `chosen` fill, else calm. Its width follows its texts (at least 155, render.py's).
 */
@SuppressLint("ViewConstructor")
class SeasonPill(ctx: Context, th: Theme) : FocusItem(ctx, th, seam = true) {
    private val name = textPaint(th.px(21f), th.ink, 600)
    private val count = textPaint(th.px(21f), th.muted)
    private val chosenFill = fillPaint(th.chosen)
    private val calm = fillPaint(th.calm)
    private val marks = Marks(th)
    var chosen = false
        set(v) { if (v == field) return; field = v; invalidate() }
    private var label = ""
    private var unplayed = ""
    private var played = false

    init {
        fairyX = 0.92f; fairyY = 0f; fairyScale = 0.36f
    }

    /** Shows [s]: its name, and its unwatched episodes or the ✓. */
    fun bind(s: Season) {
        label = s.title.ifEmpty { t("media.season", s.number) }
        played = s.played
        unplayed = if (s.episodeCount > 0 && !played) t("media.unplayed", s.unplayedCount) else ""
        contentDescription = MediaText.join(label, unplayed)
        invalidate()
    }

    /** The shape's width (b: 26 in, the name, 14 and the count or 12 and the ✓, 26 out; at least 155). */
    fun widthFor(): Float = max(th.px(155f), th.px(26f) + name.measureText(label) +
        (if (played) th.px(12f + 22f) else if (unplayed.isNotEmpty()) th.px(14f) + count.measureText(unplayed) else 0f) + th.px(26f))

    override fun sized() { radius = box.height() / 2 }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, if (chosen) chosenFill else calm)
        name.typeface = weight(if (chosen || focused) 600 else 400)
        val base = r.centerY() + name.textSize * 0.36f
        val x = r.left + th.px(26f)
        canvas.drawText(label, x, base, name)
        val end = x + name.measureText(label)
        if (played) marks.check(canvas, end + th.px(12f + 11f), r.centerY(), th.px(11f), dark = true)
        else if (unplayed.isNotEmpty()) canvas.drawText(unplayed, end + th.px(14f), base, count)
    }
}

/**
 * A row of pills of their own widths (the seasons, draft b), [gap] apart, that scrolls sideways when they do not fit:
 * all pills exist (a series has a few seasons), only those fully in view take the focus from outside; Left/Right move
 * by index. [cellH] the pills' height; the view has the seam's room around them.
 */
@SuppressLint("ViewConstructor")
class PillRow<C : FocusItem>(
    ctx: Context,
    private val cellH: Float,
    private val gap: Float,
    private val make: () -> C,
    private val bind: (C, Int) -> Unit,
    private val widthOf: (C) -> Float,
) : ViewGroup(ctx), Recycling {
    override var count = 0
        private set
    override var focusIndex = 0
        private set
    private val cells = ArrayList<C>()
    private val xs = ArrayList<Float>()
    private val ws = ArrayList<Float>()
    private var pad = 0
    private var scroll: ValueAnimator? = null
    private var filled: (() -> Unit)? = null

    init {
        clipChildren = true
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
    }

    override fun hasOverlappingRendering() = false

    /** [n] pills, bound now; [keepFocus]: the focus index stays when it still exists. */
    fun setCount(n: Int, keepFocus: Boolean = true) {
        val was = count
        count = n
        if (!keepFocus) focusIndex = 0
        focusIndex = focusIndex.coerceIn(0, max(0, n - 1))
        while (cells.size < n) {
            val c = make()
            if (pad == 0) pad = c.pad
            c.onFocusChangeListener = OnFocusChangeListener { _, has -> if (has) { focusIndex = cells.indexOf(c).coerceAtLeast(0); reveal(focusIndex) } }
            cells += c
            addView(c, LayoutParams(0, 0))
        }
        rebind()
        if (was == 0 && n > 0) filled?.let { filled = null; it() }
    }

    override fun rebind() {
        xs.clear(); ws.clear()
        var x = pad.toFloat()
        for ((i, c) in cells.withIndex()) {
            if (i < count) {
                bind(c, i)
                val w = widthOf(c)
                xs += x; ws += w
                x += w + gap
                c.visibility = VISIBLE
            } else c.visibility = GONE
        }
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        val hs = MeasureSpec.makeMeasureSpec(cellH.toInt() + 2 * pad, MeasureSpec.EXACTLY)
        for (i in 0 until minOf(count, cells.size)) cells[i].measure(MeasureSpec.makeMeasureSpec(ws[i].toInt() + 2 * pad, MeasureSpec.EXACTLY), hs)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until minOf(count, cells.size)) {
            val x = (xs[i] - pad).toInt()
            cells[i].layout(x, 0, x + cells[i].measuredWidth, cells[i].measuredHeight)
        }
        focusable()
    }

    /** Only the pills fully in view take the focus from outside. */
    private fun focusable() {
        for (i in 0 until minOf(count, cells.size)) cells[i].isFocusable = xs[i] - scrollX >= 0 && xs[i] + ws[i] - scrollX <= width
    }

    override fun cellFor(index: Int): View? = cells.getOrNull(index)?.takeIf { index < count }

    override fun focusCurrent(index: Int): Boolean {
        if (count == 0) return false
        focusIndex = index.coerceIn(0, count - 1)
        if (width == 0) { post { if (isShown) focusCurrent(focusIndex) }; return true }
        reveal(focusIndex, animate = false)
        val c = cells[focusIndex]
        c.isFocusable = true
        return c.requestFocus()
    }

    override fun toStart() {
        focusIndex = 0
        reveal(0)
    }

    override fun whenFilled(action: () -> Unit) { filled = action }

    override fun ready(): Boolean = cellFor(focusIndex)?.let { it.isLaidOut && it.width > 0 } == true

    /** Scrolls only as far as pill [i] needs to be whole. */
    private fun reveal(i: Int, animate: Boolean = true) {
        if (i !in xs.indices || width == 0) return
        val to = when {
            xs[i] - pad < scrollX -> (xs[i] - pad).toInt()
            xs[i] + ws[i] + pad > scrollX + width -> (xs[i] + ws[i] + pad - width).toInt()
            else -> return
        }.coerceAtLeast(0)
        scroll?.cancel()
        if (!animate) { scrollTo(to, 0); focusable(); return }
        scroll = ValueAnimator.ofInt(scrollX, to).setDuration(180).apply {
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { scrollTo(it.animatedValue as Int, 0) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { focusable() }
            })
            start()
        }
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        val i = cells.indexOf(focused)
        if (i < 0 || direction != FOCUS_LEFT && direction != FOCUS_RIGHT) return super.focusSearch(focused, direction)
        val j = if (direction == FOCUS_LEFT) i - 1 else i + 1
        if (j !in 0 until count) return focused
        cells[j].isFocusable = true
        return cells[j]
    }
}
