package ch.pburkhalter.navitv.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.drawable.Drawable
import ch.pburkhalter.navitv.theme.Theme

/**
 * The pill controls shared by the designs that use them (Fokus's pages, the full-screen Start; docs/designs.md → Fokus →
 * Focus): one shape for every action. Idle a calm fill with the label in
 * ink; focused a white fill with dark text, no glow, no scale. [FButton] a pill with an optional leading sign,
 * [FRound] a round button with a sign alone. Pictures keep the rim ([ch.pburkhalter.navitv.ui.kit.MediaCard]).
 * Tints change only when the focus or the state changes, never while drawing. [FButton]'s `centred` centres its label,
 * with its sign the two as one group (owner 2026-12-05: „Text und Icon mittig, wie bei Meine Anfragen“); without it
 * they start at the left.
 */
@SuppressLint("ViewConstructor")
open class FButton(ctx: Context, th: Theme, label: String, icon: Int = 0, private val centred: Boolean = false, private val flat: Boolean = false) : FocusItem(ctx, th) {
    private val text = textPaint(th.px(24f), th.ink, 500)
    /** The label cut to the pill's room (cached per text and width: nothing is made while drawing). */
    private val fit = Fitted(text)
    private val idle = fillPaint(th.calm)
    private val lit = fillPaint(th.focusSolid ?: th.ink)
    /** The sign, placed by [sized] (a subclass may place it elsewhere). */
    protected var sign: Drawable? = null
        private set
    /** The sign in the accent (a favourite that is on, a playing speaker). */
    var on = false
        set(v) { if (v == field) return; field = v; tint(); invalidate() }
    var label: String = label
        set(v) { if (v == field) return; field = v; labelW = -1f; contentDescription = v; placeSign(); invalidate() }
    /** The label's width (measured once per label, not per frame; −1: not yet). */
    private var labelW = -1f
    private val labelWidth: Float get() = labelW.takeIf { it >= 0f } ?: text.measureText(label).also { labelW = it }
    var icon: Int = 0
        set(v) {
            if (v == field) return
            field = v
            sign = if (v == 0) null else context.getDrawable(v)?.mutate()
            placeSign(); tint(); invalidate()
        }

    init {
        this.icon = icon
        contentDescription = label
        radius = th.px(30f)
    }

    /** The width this button wants for its label (and sign) at its height [h] (px). */
    fun wantedWidth(h: Float): Float = labelWidth + h * (if (sign != null) 1.5f else 1f) + 2 * pad

    override fun sized() {
        radius = box.height() / 2
        placeSign()
    }

    protected open fun placeSign() {
        val s = sign ?: return
        val size = (box.height() * 0.42f).toInt()
        val left = signLeft().toInt()
        val top = (box.centerY() - size / 2f).toInt()
        s.setBounds(left, top, left + size, top + size)
    }

    /**
     * Where the sign starts: 0.42 × the height in from the left, its label 0.58 × the height after it; centred, the sign
     * and its label as one group in the middle (never further left than that).
     */
    private fun signLeft(): Float {
        val h = box.height()
        val start = box.left + h * 0.42f
        if (!centred) return start
        return maxOf(start, box.centerX() - (h * 0.58f + labelWidth) / 2)
    }

    private fun tint() {
        sign?.setTint(if (isFocused || emphasized) INK_ON_LIGHT else if (on) th.on else th.ink)
        text.color = if (isFocused || emphasized) INK_ON_LIGHT else th.ink
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        tint()
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    var emphasized = false
        set(value) { if (field != value) { field = value; tint(); invalidate() } }

    override fun onDraw(canvas: Canvas) {
        if (isFocused || emphasized || !flat) canvas.drawRoundRect(box, radius, radius, if (isFocused || emphasized) lit else idle)
        sign?.draw(canvas)
        val x = when {
            sign != null -> signLeft() + box.height() * 0.58f
            centred -> box.centerX() - labelWidth / 2
            else -> box.left + box.height() * 0.5f
        }
        val shown = fit.of(label, box.right - box.height() * 0.4f - x)
        canvas.drawText(shown, x, box.centerY() - (text.ascent() + text.descent()) / 2, text)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
}

/** A round control with its sign alone (⏮ ⏯ ⏭, ☆, …): the same fills as [FButton]. */
@SuppressLint("ViewConstructor")
class FRound(ctx: Context, th: Theme, icon: Int, desc: String) : FButton(ctx, th, "", icon) {
    init { contentDescription = desc }

    override fun placeSign() {
        val s = sign ?: return
        val size = (box.height() * 0.42f).toInt()
        s.setBounds((box.centerX() - size / 2f).toInt(), (box.centerY() - size / 2f).toInt(),
            (box.centerX() + size / 2f).toInt(), (box.centerY() + size / 2f).toInt())
    }
}
