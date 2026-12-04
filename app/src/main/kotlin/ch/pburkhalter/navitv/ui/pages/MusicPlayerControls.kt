package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.textPaint

/**
 * The player's volume (owner 2026-11-29, variant A, vol-a-player-gruppe): a round 🔈 at the end of ⏮ ⏯ ⏭ that grows
 * into „🔈 ↑ 35 % ↓“ on the veil with the rim when focused; Up/Down ask [onStep]. Its view is as wide as the grown
 * pill (nothing lays out on a focus step).
 */
@SuppressLint("ViewConstructor")
class VolumeButton(ctx: android.content.Context, th: Theme) : FocusItem(ctx, th) {
    var value = 0
        set(v) {
            if (v == field) return
            field = v
            label = "↑  " + t("format.percent", v) + "  ↓"
            grown = round + text.measureText(label) + th.px(26f)
            contentDescription = t("music.volume") + " " + t("format.percent", v)
            if (isFocused && width > 0) box.right = box.left + grown
            invalidate()
        }
    var onStep: ((up: Boolean) -> Unit)? = null
    private val round = th.px(76f)
    private val text = textPaint(th.px(24f), th.light, 600)
    private val veil = fillPaint(th.veil)
    private val stroke = Glyphs.paint(th.px(30f), th.light)
    private val path = android.graphics.Path()
    private var label = "↑  " + t("format.percent", 0) + "  ↓"
    /** The view's width: the grown pill with the widest value („100 %“). */
    val full: Float = round + text.measureText("↑  " + t("format.percent", 100) + "  ↓") + th.px(26f)
    /** The grown pill around the value it shows. */
    private var grown = round + text.measureText(label) + th.px(26f)

    init { fairyX = 0.5f; fairyY = 0.1f; fairyScale = 0.38f }

    override fun sized() {
        radius = round / 2
        box.right = box.left + if (isFocused) grown else round
        path.rewind()
        val s = th.px(30f)
        Glyphs.add(path, Glyphs.SPEAKER, box.left + round / 2 - s / 2, box.centerY() - s / 2, s)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        if (width > 0) box.right = box.left + if (gainFocus) grown else round
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            onStep?.invoke(keyCode == KeyEvent.KEYCODE_DPAD_UP)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun drawOver(canvas: android.graphics.Canvas, r: android.graphics.RectF, focused: Boolean) {
        if (focused) canvas.drawRoundRect(r, radius, radius, veil)
        canvas.drawPath(path, stroke)
        if (focused) canvas.drawText(label, r.left + round - th.px(6f), r.centerY() + text.textSize * 0.36f, text)
    }
}

/** ⏮ ⏯ ⏭ of the player: light glyphs like the design's, a round focus shape. */
@SuppressLint("ViewConstructor")
class PlayerButton(ctx: android.content.Context, th: Theme, kind: Int) : FocusItem(ctx, th) {
    var kind = kind
        set(v) { if (v == field) return; field = v; contentDescription = desc(); invalidate() }
    private val glyph = fillPaint(th.light)
    private val focusFill = fillPaint(th.veil)
    private val path = android.graphics.Path()

    init {
        contentDescription = desc()
        fairyX = 0.82f
        fairyY = 0.12f
        fairyScale = 0.38f
    }

    private fun desc() = when (kind) { PREVIOUS -> t("music.previous"); NEXT -> t("music.next"); else -> t("music.play_pause") }

    override fun sized() { radius = box.height() / 2 }

    override fun drawOver(canvas: android.graphics.Canvas, r: android.graphics.RectF, focused: Boolean) {
        if (focused) canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2, focusFill)
        val cx = r.centerX()
        val cy = r.centerY()
        val h = th.px(26f)
        path.reset()
        fun tri(x0: Float, dir: Float) { path.moveTo(x0, cy - h / 2); path.lineTo(x0 + dir * h * 0.8f, cy); path.lineTo(x0, cy + h / 2); path.close() }
        when (kind) {
            PREVIOUS -> { tri(cx + th.px(1f), -1f); tri(cx + h * 0.8f + th.px(1f), -1f) }
            NEXT -> { tri(cx - th.px(1f), 1f); tri(cx - h * 0.8f - th.px(1f), 1f) }
            PLAY -> tri(cx - h * 0.32f, 1f)
            else -> {
                val w = th.px(7f)
                canvas.drawRect(cx - th.px(9f), cy - h / 2, cx - th.px(9f) + w, cy + h / 2, glyph)
                canvas.drawRect(cx + th.px(2f), cy - h / 2, cx + th.px(2f) + w, cy + h / 2, glyph)
                return
            }
        }
        canvas.drawPath(path, glyph)
    }

    companion object {
        const val PREVIOUS = 0
        const val PAUSE = 1
        const val PLAY = 2
        const val NEXT = 3
    }
}

/**
 * The player's progress (render.py: 750 × 8 at y 674, track '#ffffff55', the elapsed time below on the left, the
 * length on the right). Focusable when the service can seek: Left/Right jump −10 / +30 s.
 */
@SuppressLint("ViewConstructor")
class PlayerSeek(ctx: android.content.Context, th: Theme) : FocusItem(ctx, th) {
    var duration = 0L
        set(v) { if (v == field) return; field = v; invalidate() }
    var seekable = false
        set(v) { field = v; isFocusable = v }
    var onSeek: ((Long) -> Unit)? = null
    private var posMs = 0L
    private val track = fillPaint(th.calm)
    private val bar = fillPaint(th.light)
    private val l = textPaint(th.caption, th.light)
    private val rr = textPaint(th.caption, th.light, 400, android.graphics.Paint.Align.RIGHT)
    private var leftText = ""
    private var rightText = ""

    init { isFocusable = false; contentDescription = t("music.position") }

    fun position(ms: Long) {
        val l2 = ch.pburkhalter.navitv.util.TimeText.duration(ms)
        val r2 = if (duration > 0) ch.pburkhalter.navitv.util.TimeText.duration(duration) else ""
        if (ms == posMs && l2 == leftText && r2 == rightText) return
        posMs = ms; leftText = l2; rightText = r2
        invalidate()
    }

    override fun sized() { radius = th.px(4f) }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val d = when (keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> -10_000L; KeyEvent.KEYCODE_DPAD_RIGHT -> 30_000L; else -> 0L }
        if (d == 0L || !seekable) return super.onKeyDown(keyCode, event)
        onSeek?.invoke(d)
        return true
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        // render.py: the bar 8 px high at y 674, the times' baseline at 725; the focus is a knob with the rim (37).
        val h = th.px(8f)
        val y = box.top + th.px(10f)
        val w = box.width()
        val f = if (duration > 0) (posMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
        canvas.drawRoundRect(box.left, y, box.right, y + h, h / 2, h / 2, track)
        canvas.drawRoundRect(box.left, y, box.left + w * f, y + h, h / 2, h / 2, bar)
        canvas.drawText(leftText, box.left, y + th.px(51f), l)
        canvas.drawText(rightText, box.right, y + th.px(51f), rr)
        if (isFocused) {
            val kx = box.left + w * f
            val k = th.px(13f)
            knob.set(kx - k, y + h / 2 - k, kx + k, y + h / 2 + k)
            rimOuter(canvas, knob, k)
            canvas.drawRoundRect(knob, k, k, bar)
            rimInner(canvas, knob, k)
        }
    }

    private val knob = android.graphics.RectF()

    override fun drawOver(canvas: android.graphics.Canvas, r: android.graphics.RectF, focused: Boolean) {}

    /** The fairy sits on the knob. */
    override fun fairyAnchor(pos: IntArray, out: FloatArray) {
        ch.pburkhalter.navitv.ui.Ui.layoutPos(this, pos)
        val f = if (duration > 0) (posMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
        out[0] = pos[0] + box.left + box.width() * f + th.px(10f)
        out[1] = pos[1] + box.top
        out[2] = 0.36f
    }

}

/** "Als Nächstes" (44): a dark panel at the right with the next tracks; Right from the room line opens it, Left or Back closes it. */
@SuppressLint("ViewConstructor")
class QueuePanel(ctx: android.content.Context, th: Theme) : FocusItem(ctx, th) {
    var items: List<String> = emptyList()
        set(v) {
            if (v == field) return
            field = v
            lines = v.take(MAX).mapIndexed { i, s -> (if (i < 8) "0${i + 2}" else "${i + 2}") + " · " + s }
            invalidate()
        }
    var available = false
    var onOpen: (() -> Unit)? = null
    private val bg = fillPaint(th.panelDark)
    private val head = textPaint(th.caption, th.light, 600)
    private val line = textPaint(th.caption, th.light)
    /** "02 · Wege" … (made when the items change), each ellipsized once per width. */
    private var lines: List<String> = emptyList()
    private val fits = List(MAX) { Fitted(line) }
    private val label = t("music.up_next")

    init { radius = th.statusRadius; contentDescription = t("music.up_next"); fairyX = 0.9f; fairyY = 0.02f; fairyScale = 0.36f }

    fun open(): Boolean {
        if (!available) return false
        visibility = VISIBLE
        onOpen?.invoke()
        return requestFocus()
    }

    /** Leaving it by any key closes it too. */
    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (!gainFocus) visibility = INVISIBLE
    }

    fun close(back: View?): Boolean {
        if (visibility != VISIBLE) return false
        back?.requestFocus()
        visibility = INVISIBLE
        return true
    }

    override fun drawOver(canvas: android.graphics.Canvas, r: android.graphics.RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, bg)
        val x = r.left + th.px(24f)
        canvas.drawText(label, x, r.top + th.px(52f), head)
        lines.forEachIndexed { i, s ->
            val y = r.top + th.px(110f) + i * th.px(48f)
            if (y > r.bottom - th.px(20f)) return
            canvas.drawText(fits[i].of(s, r.width() - th.px(48f)), x, y, line)
        }
    }

    companion object {
        /** The most tracks it lists (the player asks for eight). */
        private const val MAX = 8
    }
}
