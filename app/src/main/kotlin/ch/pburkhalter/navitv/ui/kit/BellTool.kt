package ch.pburkhalter.navitv.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme

/**
 * The header's bell (owner 2026-12-04, drafts b1/b2/b7/b8): the first of the tools in every design, drawn in the
 * tools' strokes; while something is unread ([dot]) the whole bell is in the accent ([Theme.on]: its line, a faint fill)
 * with a dot (owner 2026-12-11, variants A + D: the dot alone was too small from the sofa), a calm disc while its list
 * is open ([open]). Focused like the design's controls: a disc with the bell dark where the design fills solid (Fokus;
 * the disc white, in the accent while unread), else the light seam (Klar). The path is made when the size is known; drawing allocates nothing.
 */
@SuppressLint("ViewConstructor")
class BellTool(ctx: Context, th: Theme) : FocusItem(ctx, th, seam = th.focusSolid == null) {
    private val solid = th.focusSolid
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2.5f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }
    private val disc = fillPaint(solid ?: th.ink)
    private val openDisc = fillPaint(th.chosen)
    private val dotPaint = fillPaint(th.on)
    private val goldDisc = fillPaint(th.on)
    private val tint = fillPaint((th.on and 0x00FFFFFF) or 0x47000000)
    private val ring = fillPaint(solid ?: th.light)
    private val body = Path()
    private val clapper = RectF()

    /** Something is unread for the active profile. */
    var dot = false
        set(v) { if (v != field) { field = v; ink(); invalidate() } }

    /** Its list shows (the bell drawn „open“, draft b3). */
    var open = false
        set(v) { if (v != field) { field = v; invalidate() } }

    init {
        contentDescription = t("notify.title")
        fairyX = 0.85f
        fairyY = 0.1f
        fairyScale = 0.34f
    }

    override fun sized() {
        radius = box.height() / 2
        val cx = box.centerX()
        val cy = box.centerY()
        fun p(v: Float) = th.px(v)
        body.rewind()
        body.moveTo(cx - p(10f), cy + p(6f))
        body.lineTo(cx - p(8f), cy + p(3f))
        body.lineTo(cx - p(8f), cy - p(2f))
        body.cubicTo(cx - p(8f), cy - p(12f), cx + p(8f), cy - p(12f), cx + p(8f), cy - p(2f))
        body.lineTo(cx + p(8f), cy + p(3f))
        body.lineTo(cx + p(10f), cy + p(6f))
        body.close()
        body.moveTo(cx, cy - p(12f))
        body.lineTo(cx, cy - p(10f))
        clapper.set(cx - p(3f), cy + p(6.5f), cx + p(3f), cy + p(12.5f))
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        ink(gainFocus)
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    /** The bell's line: dark on the focused disc, the accent while unread, else the tools' ink. */
    private fun ink(focused: Boolean = isFocused) {
        stroke.color = if (focused && solid != null) th.focusInk else if (dot) th.on else th.ink
    }

    override fun onDraw(canvas: Canvas) {
        if (solid == null) return super.onDraw(canvas)
        if (isFocused) canvas.drawCircle(box.centerX(), box.centerY(), box.width() / 2, if (dot) goldDisc else disc)
        else if (open) canvas.drawCircle(box.centerX(), box.centerY(), box.width() / 2, openDisc)
        drawBell(canvas)
    }

    override fun drawUnder(canvas: Canvas, r: RectF) {
        if (open && !isFocused) canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2, openDisc)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) = drawBell(canvas)

    private fun drawBell(canvas: Canvas) {
        val onDisc = isFocused && solid != null
        if (dot && !onDisc) canvas.drawPath(body, tint)
        canvas.drawPath(body, stroke)
        canvas.drawArc(clapper, 0f, 180f, false, stroke)
        // On the accent disc the bell itself is the mark.
        if (!dot || onDisc) return
        val x = box.centerX() + th.px(9f)
        val y = box.centerY() - th.px(10f)
        // On the white disc (and the open one) the dot keeps a ring of it (b2).
        if (isFocused || open) canvas.drawCircle(x, y, th.px(8f), if (isFocused) ring else openDisc)
        canvas.drawCircle(x, y, th.px(5.5f), dotPaint)
    }

    override fun hasOverlappingRendering() = false
}
