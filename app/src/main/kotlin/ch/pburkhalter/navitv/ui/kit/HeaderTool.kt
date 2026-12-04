package ch.pburkhalter.navitv.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import ch.pburkhalter.navitv.theme.Theme

/**
 * One of the header's tools (render.py header): search, settings, profile — drawn as the design's strokes (2.5 px,
 * round caps) in ink. A circle of 48 px is its focus shape.
 */
@SuppressLint("ViewConstructor")
class HeaderTool(ctx: Context, th: Theme, private val kind: Int, desc: String) : FocusItem(ctx, th, seam = true) {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2.5f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }
    private val path = Path()
    /** The profile tool with several profiles (I1, draft i1-profil-wechseln): the active one's initial in a circle. */
    var initial = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    private val disc = fillPaint(th.primary)
    private val letter = textPaint(th.caption, th.ink, 700, Paint.Align.CENTER)

    init {
        contentDescription = desc
        fairyX = 0.85f
        fairyY = 0.1f
        fairyScale = 0.34f
    }

    override fun sized() { radius = box.height() / 2 }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        // The design's icon coordinates relative to the centre it is drawn around.
        val cx = r.centerX()
        val cy = r.centerY()
        fun p(v: Float) = th.px(v)
        if (kind == PROFILE && initial.isNotEmpty()) {
            canvas.drawCircle(cx, cy, p(15f), disc)
            canvas.drawCircle(cx, cy, p(15f), stroke)
            canvas.drawText(initial, cx, cy + letter.textSize * 0.36f, letter)
            return
        }
        when (kind) {
            SEARCH -> {
                // The design centres the magnifier 2.5 px below the other tools (70.5); its box sits on their line
                // (HeaderTools). 2 px: where it was always drawn (its own box at 70.5 started on a whole pixel, at 70).
                val sy = cy + p(2f)
                canvas.drawCircle(cx - p(2.5f), sy - p(2.5f), p(8f), stroke)
                canvas.drawLine(cx + p(3.5f), sy + p(3.5f), cx + p(10.5f), sy + p(10.5f), stroke)
            }
            SETTINGS -> {
                canvas.drawLine(cx, cy - p(9f), cx, cy + p(9f), stroke)
                canvas.drawLine(cx - p(9f), cy, cx + p(9f), cy, stroke)
                canvas.drawLine(cx - p(6.5f), cy - p(6.5f), cx + p(6.5f), cy + p(6.5f), stroke)
                canvas.drawLine(cx + p(6.5f), cy - p(6.5f), cx - p(6.5f), cy + p(6.5f), stroke)
            }
            else -> {
                canvas.drawCircle(cx, cy - p(5f), p(5f), stroke)
                path.reset()
                path.moveTo(cx - p(9f), cy + p(11f))
                path.cubicTo(cx - p(8f), cy + p(4f), cx + p(8f), cy + p(4f), cx + p(9f), cy + p(11f))
                canvas.drawPath(path, stroke)
            }
        }
    }

    companion object {
        const val SEARCH = 0
        const val SETTINGS = 1
        const val PROFILE = 2

        // The header tools' geometry (canvas px), the same on every header — the pages' and the full-screen Start's
        // (owner 2026-12-04: „die Startseite soll den gleichen Abstand haben wie die Unterseiten“).
        /** A tool's radius (its box is twice this). */
        const val TOOL_R = 24f
        /** From one tool's centre to the next (Klar's header: about 50). */
        const val TOOL_PITCH = 50f
        /** The tools' centre line. */
        const val TOOL_Y = 72f
        /** The room on both sides of the divider between the tools and the clock. */
        const val DIVIDER_GAP = 22f
        /** The divider: its top, height and width. */
        const val DIVIDER_TOP = 58f
        const val DIVIDER_H = 28f
        const val DIVIDER_W = 2f
        /** The clock's top and height. */
        const val CLOCK_TOP = 40f
        const val CLOCK_H = 64f
    }
}
