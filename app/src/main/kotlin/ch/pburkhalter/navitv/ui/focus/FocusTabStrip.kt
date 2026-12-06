package ch.pburkhalter.navitv.ui.focus

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.GlassCard
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint

/**
 * A row of [TextTab]s that is wider than the page (Fokus's genre row on Filme and Serien, owner 2026-12-05: Anfragen's
 * tabs for every genre), flush with the content between [edgeLeft] and [edgeRight] (its own px; owner 2026-12-05:
 * „soll bündig sein“): at the start the first tab's text stands on [edgeLeft] like Anfragen's tabs, at the end the last
 * tab (its focused pill too) ends on [edgeRight], so nothing passes the clock's edge. While more lies one way, „‹“ / „›“ stand at that edge and the tabs are clipped just
 * inside it with a soft fade. It scrolls with the focus so the focused tab is whole and clear of the fade. Its tabs are a pool made with the page ([POOL]): [bind] gives them their labels
 * (more tabs only for a longer list), so a key never makes a view. OK on a tab chooses it ([onChoose]); the chosen one
 * keeps its line while the focus is below. Up and Down leave through [onUp] / [onDown]; the ends hold the focus.
 */
@SuppressLint("ViewConstructor")
internal class TabStrip(ctx: Context, private val th: Theme, private val edgeLeft: Float, private val edgeRight: Float) : FixedLayer(ctx) {
    /** The tabs' room for the focus above and below them (the strip is the tabs' height and twice this). */
    val pad: Float = rimPad(th).toFloat()
    private val tabs = ArrayList<TextTab>()
    private var count = 0
    private var end = 0f
    private var anim: ValueAnimator? = null
    private var target = 0
    private val fade = th.px(FADE)
    private val tabH = th.px(TAB_H)
    private val gap = th.px(GAP)
    /** A tab's text starts this far into its box (TextTab's padding; a focused tab's pill fills it). */
    private val inset = th.px(TEXT_INSET)
    /** The room an arrow takes at its edge: the clip starts after it. */
    private val arrowRoom = th.px(ARROW_ROOM)
    private val arrowLeft = textPaint(th.px(32f), th.muted, 500, Paint.Align.LEFT)
    private val arrowRight = textPaint(th.px(32f), th.muted, 500, Paint.Align.RIGHT)
    private val edgeShader = LinearGradient(0f, 0f, 1f, 0f, 0, -1, Shader.TileMode.CLAMP)
    private val edgeMatrix = Matrix()
    private val edgePaint = Paint().apply {
        shader = edgeShader
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }

    /** The chosen tab's index (-1: none). */
    var chosen = -1
        private set
    var onChoose: (Int) -> Unit = {}
    var onUp: () -> Boolean = { false }
    var onDown: () -> Boolean = { false }
    /** Right on the last tab (the details' tabs before their data came: Besetzung, Ähnliche and Extras follow). */
    var onPastEnd: () -> Unit = {}
    /**
     * A tab is chosen when the focus rests on it (the details' tabs, owner 2026-12-06: „Links/Rechts wechselt den Reiter,
     * sein Inhalt steht sofort da“), not by OK: 120 ms after it came, so a run of Left/Right shows only the last one.
     */
    var chooseOnFocus = false
    private var resting = -1
    private val settle = Runnable {
        val i = resting
        if (i in 0 until count && tabs[i].isFocused && i != chosen) { choose(i); onChoose(i) }
    }

    init {
        clipChildren = false
        repeat(POOL) { make() }
    }

    /** [chooseOnFocus]: tab [i] is chosen now, without waiting for the focus to rest on it. */
    fun settleNow(i: Int) {
        if (!chooseOnFocus || i == chosen || i !in 0 until count) return
        removeCallbacks(settle)
        choose(i)
        onChoose(i)
    }

    private fun make(): TextTab {
        val tab = TextTab(context, th, "")
        val i = tabs.size
        tab.visibility = GONE
        tab.onClick = { choose(i); onChoose(i) }
        keys(tab) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> onUp()
                // Down before the focus rested on the tab (Right, Down at once): this tab's content, not the one before.
                KeyEvent.KEYCODE_DPAD_DOWN -> { settleNow(i); onDown() }
                // The row's ends: the focus stays (nothing beside the row may take it); Right past the end is told
                // ([onPastEnd]: tabs that come with the data).
                KeyEvent.KEYCODE_DPAD_LEFT -> i == 0
                KeyEvent.KEYCODE_DPAD_RIGHT -> (i == count - 1).also { end -> if (end) onPastEnd() }
                else -> false
            }
        }
        tab.onFocusChangeListener = OnFocusChangeListener { _, has ->
            if (!chooseOnFocus) return@OnFocusChangeListener
            removeCallbacks(settle)
            if (has) { resting = i; postDelayed(settle, SETTLE_MS) }
        }
        item(tab, 0f, tab.pad.toFloat(), 0f, tabH)
        tabs += tab
        return tab
    }

    /**
     * The row's labels (with a small [counts] after them, "" none); [choose] the chosen one. Labels that did not change
     * keep their tabs as they are.
     */
    fun bind(labels: List<String>, choose: Int, counts: List<String> = emptyList()) {
        while (tabs.size < labels.size) make()
        var x = edgeLeft - inset
        tabs.forEachIndexed { i, tab ->
            if (i < labels.size) {
                tab.label = labels[i]
                tab.count = counts.getOrElse(i) { "" }
                tab.visibility = VISIBLE
                move(tab, x, tab.pad.toFloat())
                resize(tab, tab.wantedWidth)
                x += tab.wantedWidth + gap
            } else {
                if (tab.isFocused) tabs.firstOrNull()?.requestFocus()
                tab.visibility = GONE
            }
        }
        count = labels.size
        end = x - gap
        choose(choose)
        reveal(chosen.coerceAtLeast(0), animate = false)
    }

    /** Marks [i] as chosen (no [onChoose]): the page's own choice, e.g. its filters reset. */
    fun choose(i: Int) {
        chosen = if (i in 0 until count) i else -1
        tabs.forEachIndexed { j, t -> t.chosen = j == chosen }
    }

    /** The tab with the focus (-1: none). */
    fun focusedIndex(): Int = (0 until count).firstOrNull { tabs[it].isFocused } ?: -1

    /** Tab [i] takes the focus (chosen as the focus rests on it, [chooseOnFocus]); false when there is none. */
    fun focusTab(i: Int): Boolean = i in 0 until count && tabs[i].requestFocus()

    /** The chosen tab, else the first: where Up from the content and Down from the header land. */
    fun current(): View? = tabs.getOrNull(chosen.takeIf { it >= 0 } ?: 0)?.takeIf { count > 0 }

    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        val i = tabs.indexOf(child)
        if (i >= 0) reveal(i, animate = true)
    }

    /** Scrolled all the way, the last tab ends on [edgeRight]. */
    private val maxScroll: Int get() = (end - edgeRight).coerceAtLeast(0f).toInt()

    /**
     * Scrolls so the tab [i] is whole and clear of an arrow and its fade; near an end the row goes all the way, so no
     * sliver of the first or last tab is left under the edge.
     */
    private fun reveal(i: Int, animate: Boolean) {
        val tab = tabs.getOrNull(i) ?: return
        val l = left(i)
        val r = l + tab.wantedWidth
        val lo = edgeLeft + arrowRoom + fade
        val hi = edgeRight - arrowRoom - fade
        var to = target
        if (l < to + lo) to = (l - lo).toInt()
        else if (r > to + hi) to = (r - hi).toInt()
        val max = maxScroll
        if (to < endRoom(0)) to = 0
        else if (max - to < endRoom(count - 1)) to = max
        slide(to.coerceIn(0, max), animate)
    }

    private fun left(i: Int): Float = tabs[i].let { (it.layoutParams as LayoutParams).leftMargin + it.pad.toFloat() }

    /** A scroll this close to an end would leave the tab [i] there cut under the arrow. */
    private fun endRoom(i: Int): Float = (tabs.getOrNull(i)?.wantedWidth ?: 0f) + gap + arrowRoom + fade

    private fun slide(x: Int, animate: Boolean) {
        if (x == target && (anim != null || scrollX == x)) return
        target = x
        anim?.cancel()
        anim = null
        if (!animate || !isShown || scrollX == x) { scrollTo(x, 0); return }
        anim = ValueAnimator.ofInt(scrollX, x).setDuration(SCROLL_MS).apply {
            interpolator = GlassCard.DECEL
            addUpdateListener { scrollTo(it.animatedValue as Int, 0) }
            start()
        }
    }

    /**
     * Within [edgeLeft]…[edgeRight] (only the first tab's pill reaches its text inset left of it, as Anfragen's do):
     * a cut side gets its arrow at the edge, the clip after the arrow's room and the fade inside the clip.
     */
    override fun dispatchDraw(canvas: Canvas) {
        val s = scrollX
        val cutLeft = s > 0
        val cutRight = s < maxScroll
        val l = s + if (cutLeft) edgeLeft + arrowRoom else edgeLeft - inset
        val r = s + if (cutRight) edgeRight - arrowRoom else edgeRight
        val first = if (cutLeft) l + fade else l
        val last = if (cutRight) r - fade else r
        canvas.save()
        canvas.clipRect(first, 0f, last, height.toFloat())
        super.dispatchDraw(canvas)
        canvas.restore()
        val mid = height / 2f - (arrowLeft.ascent() + arrowLeft.descent()) / 2
        if (cutLeft) {
            drawEdge(canvas, l, first, true)
            canvas.drawText("‹", s + edgeLeft, mid, arrowLeft)
        }
        if (cutRight) {
            drawEdge(canvas, last, r, false)
            canvas.drawText("›", s + edgeRight, mid, arrowRight)
        }
    }

    /** The tabs under an edge, fading out towards it (only that narrow strip is composited offscreen). */
    private fun drawEdge(canvas: Canvas, left: Float, right: Float, atLeft: Boolean) {
        canvas.save()
        canvas.clipRect(left, 0f, right, height.toFloat())
        canvas.saveLayer(left, 0f, right, height.toFloat(), null)
        super.dispatchDraw(canvas)
        edgeMatrix.setScale(if (atLeft) right - left else left - right, 1f)
        edgeMatrix.postTranslate(if (atLeft) left else right, 0f)
        edgeShader.setLocalMatrix(edgeMatrix)
        canvas.drawRect(left, 0f, right, height.toFloat(), edgePaint)
        canvas.restore()
        canvas.restore()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(settle)
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    companion object {
        /** Tabs made with the page: a library's genres fit (Jellyfin's TMDB genres: 19 for films). */
        const val POOL = 24
        const val TAB_H = 56f
        const val GAP = 12f
        const val FADE = 40f
        const val TEXT_INSET = 16f
        const val ARROW_ROOM = 32f
        const val SCROLL_MS = 180L
        const val SETTLE_MS = 120L
    }
}
