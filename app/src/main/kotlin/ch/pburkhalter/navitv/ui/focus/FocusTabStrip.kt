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
 * tabs for every genre): clipped between [clipLeft] and [clipRight] (its own px), it scrolls with the focus so the
 * focused tab is whole and clear of the soft edges; an edge fades only while tabs pass under it, and „‹“ / „›“ in the
 * margins say there is more that way. Its tabs are a pool made with the page ([POOL]): [bind] gives them their labels
 * (more tabs only for a longer list), so a key never makes a view. OK on a tab chooses it ([onChoose]); the chosen one
 * keeps its line while the focus is below. Up and Down leave through [onUp] / [onDown]; the ends hold the focus.
 */
@SuppressLint("ViewConstructor")
internal class TabStrip(ctx: Context, private val th: Theme, private val clipLeft: Float, private val clipRight: Float) : FixedLayer(ctx) {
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
    private val arrow = textPaint(th.px(32f), th.muted, 500, Paint.Align.CENTER)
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

    init {
        clipChildren = false
        repeat(POOL) { make() }
    }

    private fun make(): TextTab {
        val tab = TextTab(context, th, "")
        val i = tabs.size
        tab.visibility = GONE
        tab.onClick = { choose(i); onChoose(i) }
        keys(tab) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> onUp()
                KeyEvent.KEYCODE_DPAD_DOWN -> onDown()
                // The row's ends: the focus stays (nothing beside the row may take it).
                KeyEvent.KEYCODE_DPAD_LEFT -> i == 0
                KeyEvent.KEYCODE_DPAD_RIGHT -> i == count - 1
                else -> false
            }
        }
        item(tab, 0f, tab.pad.toFloat(), 0f, tabH)
        tabs += tab
        return tab
    }

    /** The row's labels; [choose] the chosen one. Labels that did not change keep their tabs as they are. */
    fun bind(labels: List<String>, choose: Int) {
        while (tabs.size < labels.size) make()
        var x = clipLeft
        tabs.forEachIndexed { i, tab ->
            if (i < labels.size) {
                tab.label = labels[i]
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

    /** The chosen tab, else the first: where Up from the content and Down from the header land. */
    fun current(): View? = tabs.getOrNull(chosen.takeIf { it >= 0 } ?: 0)?.takeIf { count > 0 }

    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        val i = tabs.indexOf(child)
        if (i >= 0) reveal(i, animate = true)
    }

    private val maxScroll: Int get() = (end - clipRight).coerceAtLeast(0f).toInt()

    /**
     * Scrolls so the tab [i] is whole and clear of the faded edges; near an end the row goes all the way, so no sliver of
     * the first or last tab is left under the edge.
     */
    private fun reveal(i: Int, animate: Boolean) {
        val tab = tabs.getOrNull(i) ?: return
        val l = left(i)
        val r = l + tab.wantedWidth
        var to = target
        if (l - fade < to + clipLeft) to = (l - fade - clipLeft).toInt()
        else if (r + fade > to + clipRight) to = (r + fade - clipRight).toInt()
        val max = maxScroll
        if (to < endRoom(0)) to = 0
        else if (max - to < endRoom(count - 1)) to = max
        slide(to.coerceIn(0, max), animate)
    }

    private fun left(i: Int): Float = tabs[i].let { (it.layoutParams as LayoutParams).leftMargin + it.pad.toFloat() }

    /** A scroll this close to an end would leave the tab [i] there cut under the edge. */
    private fun endRoom(i: Int): Float = (tabs.getOrNull(i)?.wantedWidth ?: 0f) + gap + fade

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

    override fun dispatchDraw(canvas: Canvas) {
        val l = scrollX + clipLeft
        val r = scrollX + clipRight
        val cutLeft = scrollX > 0
        val cutRight = scrollX < maxScroll
        val first = if (cutLeft) l + fade else l
        val last = if (cutRight) r - fade else r
        canvas.save()
        canvas.clipRect(first, 0f, last, height.toFloat())
        super.dispatchDraw(canvas)
        canvas.restore()
        val mid = height / 2f - (arrow.ascent() + arrow.descent()) / 2
        if (cutLeft) {
            drawEdge(canvas, l, first, true)
            canvas.drawText("‹", l - th.px(ARROW_X), mid, arrow)
        }
        if (cutRight) {
            drawEdge(canvas, last, r, false)
            canvas.drawText("›", r + th.px(ARROW_X), mid, arrow)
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
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    companion object {
        /** Tabs made with the page: a library's genres fit (Jellyfin's TMDB genres: 19 for films). */
        const val POOL = 24
        const val TAB_H = 56f
        const val GAP = 12f
        const val FADE = 56f
        const val ARROW_X = 30f
        const val SCROLL_MS = 180L
    }
}
