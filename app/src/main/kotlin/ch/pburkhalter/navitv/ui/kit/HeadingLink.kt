package ch.pburkhalter.navitv.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import ch.pburkhalter.navitv.theme.Theme

/**
 * A row's title that opens the whole row („Im Trend ›“), instead of a separate „Alle ansehen ›“ at the right (owner
 * 2026-12-04: „den Titel anklicken, wie auf den anderen Seiten“). Drawn in the section's type; focused like the design's
 * controls: a solid pill with dark text where the design fills solid (Fokus), else the light seam (Klar). Its text
 * starts [INSET] inside the box, so a page puts the box that far left of its text column.
 */
@SuppressLint("ViewConstructor")
class HeadingLink(ctx: Context, th: Theme, label: String) : FocusItem(ctx, th, seam = th.focusSolid == null) {
    private val solid = th.focusSolid
    private val idle = textPaint(th.section, th.ink, 700)
    private val lit = textPaint(th.section, if (solid != null) INK_ON_LIGHT else th.ink, 700)
    private val fill = fillPaint(solid ?: th.ink)
    private val inset = th.px(INSET)

    var label: String = label
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }

    init { contentDescription = label }

    /** The box's width for [label] at its height. */
    val wantedWidth: Float get() = idle.measureText(label) + 2 * inset

    /** Where the text's baseline sits below the box's top, for a box [h] tall (to line it up with a plain title). */
    fun baselineIn(h: Float): Float = h / 2 - (idle.ascent() + idle.descent()) / 2

    override fun sized() { radius = box.height() / 2 }

    /** Fokus: its solid pill alone (no rim); Klar: the seam around it ([FocusItem]'s drawing, the text in [drawOver]). */
    override fun onDraw(canvas: Canvas) {
        if (solid == null) return super.onDraw(canvas)
        if (isFocused) canvas.drawRoundRect(box, radius, radius, fill)
        drawOver(canvas, box, isFocused)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawText(label, r.left + inset, r.top + baselineIn(r.height()), if (focused) lit else idle)
    }

    companion object {
        /** The text's room inside the pill on each side (canvas px). */
        const val INSET = 16f
    }
}
