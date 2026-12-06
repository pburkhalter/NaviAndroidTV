package ch.pburkhalter.navitv.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import ch.pburkhalter.navitv.theme.Theme

/**
 * One row of the bell's list (drafts b3–b9): a picture at the left (a title's poster, or a service's sign on a calm
 * square), two lines, and at the right the unread dot or the row's one action as a pill. Focused like the design's
 * rows: a solid fill with dark text where the design fills solid (Fokus), else the rim over a light fill (Klar). Texts
 * are cut once per text and width ([Fitted]); nothing allocates while drawing.
 */
@SuppressLint("ViewConstructor")
class NotifyRow(ctx: Context, th: Theme) : FocusItem(ctx, th), HoldsPictures {
    private val solid = th.focusSolid
    private val titlePaint = textPaint(th.px(24f), th.ink, 600)
    private val linePaint = textPaint(th.px(20f), th.mutedSurface)
    private val pillPaint = textPaint(th.px(21f), th.ink, 500)
    private val titleFit = Fitted(titlePaint)
    private val lineFit = Fitted(linePaint)
    private val solidFill = fillPaint(solid ?: th.focusFill)
    private val calmFill = fillPaint(th.calm)
    private val focusPill = fillPaint(0x1A000000)
    private val thumbFill = fillPaint(th.thumb)
    private val dotPaint = fillPaint(th.on)
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pic = RectF()
    private val pill = RectF()
    private var bitmap: Bitmap? = null
    private var sign: Drawable? = null
    private var pillW = 0f

    var title = ""
        set(v) { if (v != field) { field = v; contentDescription = v; invalidate() } }
    var line = ""
        set(v) { if (v != field) { field = v; invalidate() } }
    /** Unread when the list opened. */
    var dot = false
        set(v) { if (v != field) { field = v; invalidate() } }
    /** The row's action („Erneut versuchen“, „Einrichten ›“), "" = none (a title: OK opens it). */
    var action = ""
        set(v) { if (v != field) { field = v; pillW = if (v.isEmpty()) 0f else pillPaint.measureText(v) + th.px(30f); invalidate() } }

    init { radius = th.px(14f) }

    /** A title's poster ([url] null: the calm placeholder). */
    fun poster(url: String?) {
        sign = null
        loadPicture(url, th.px(POSTER_W).toInt(), th.px(POSTER_H).toInt()) { b -> bitmap = b; invalidate() }
    }

    /** A service's sign ([icon] a drawable) on a calm square. */
    fun icon(icon: Int) {
        bitmap = null
        sign = context.getDrawable(icon)?.mutate()?.apply { setTint(th.ink) }
        placeSign()
        invalidate()
    }

    override fun dropPicture() { bitmap = null }

    override fun sized() {
        val cy = box.centerY()
        val left = box.left + th.px(16f)
        val w = th.px(if (sign != null) SIGN else POSTER_W)
        val h = th.px(if (sign != null) SIGN else POSTER_H)
        pic.set(left, cy - h / 2, left + w, cy + h / 2)
        placeSign()
    }

    private fun placeSign() {
        val s = sign ?: return
        if (box.isEmpty) return
        val cy = box.centerY()
        val left = box.left + th.px(16f)
        pic.set(left, cy - th.px(SIGN) / 2, left + th.px(SIGN), cy + th.px(SIGN) / 2)
        val size = th.px(30f).toInt()
        s.setBounds((pic.centerX() - size / 2).toInt(), (pic.centerY() - size / 2).toInt(), (pic.centerX() + size / 2).toInt(), (pic.centerY() + size / 2).toInt())
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        if (solid != null) {
            val ink = if (gainFocus) th.focusInk else th.ink
            titlePaint.color = ink
            pillPaint.color = ink
            linePaint.color = if (gainFocus) (th.focusInk and 0xFFFFFF) or 0xB0000000.toInt() else th.mutedSurface
            sign?.setTint(ink)
        }
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onDraw(canvas: Canvas) {
        if (solid == null) return super.onDraw(canvas)
        if (isFocused) canvas.drawRoundRect(box, radius, radius, solidFill)
        drawOver(canvas, box, isFocused)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        if (focused && solid == null) canvas.drawRoundRect(r, radius, radius, solidFill)
        val b = bitmap
        val pr = th.px(8f)
        if (sign != null) {
            canvas.drawRoundRect(pic, th.px(12f), th.px(12f), if (focused && solid != null) focusPill else calmFill)
            sign?.draw(canvas)
        } else if (b != null) {
            canvas.save()
            canvas.clipRect(pic)
            canvas.drawBitmap(b, null, pic, bmpPaint)
            canvas.restore()
        } else canvas.drawRoundRect(pic, pr, pr, thumbFill)
        val x = pic.right + th.px(20f)
        val right = if (pillW > 0f) r.right - th.px(16f) - pillW - th.px(10f) else r.right - th.px(44f)
        val cy = r.centerY()
        canvas.drawText(titleFit.of(title, right - x), x, cy - th.px(6f), titlePaint)
        canvas.drawText(lineFit.of(line, right - x), x, cy + th.px(26f), linePaint)
        if (pillW > 0f) {
            val h = th.px(44f)
            pill.set(r.right - th.px(16f) - pillW, cy - h / 2, r.right - th.px(16f), cy + h / 2)
            canvas.drawRoundRect(pill, h / 2, h / 2, if (focused && solid != null) focusPill else calmFill)
            canvas.drawText(action, pill.left + th.px(15f), cy - (pillPaint.ascent() + pillPaint.descent()) / 2, pillPaint)
        } else if (dot) canvas.drawCircle(r.right - th.px(22f), cy, th.px(6f), dotPaint)
    }

    companion object {
        const val POSTER_W = 56f
        const val POSTER_H = 84f
        const val SIGN = 56f
    }
}

/**
 * A pill of the bell's list (the filter „Meine · Alle“, „Alle löschen“): [chosen] a calm fill (the filter shown);
 * focused a solid fill with dark text where the design fills solid, else the light seam. [trash] draws a bin before the
 * label.
 */
@SuppressLint("ViewConstructor")
class NotifyButton(ctx: Context, th: Theme, label: String, private val trash: Boolean = false, private val filled: Boolean = false) :
    FocusItem(ctx, th, seam = th.focusSolid == null) {
    private val solid = th.focusSolid
    private val text = textPaint(th.px(22f), th.ink, 600)
    private val lit = fillPaint(solid ?: th.focusLift)
    private val idle = fillPaint(th.calm)
    private val pick = fillPaint(th.chosen)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }
    val label = label
    private val labelW = text.measureText(label)
    var chosen = false
        set(v) { if (v != field) { field = v; invalidate() } }

    init { contentDescription = label }

    /** The shape's width for its label at height [h]. */
    fun wantedWidth(h: Float): Float = labelW + h * (if (trash) 1.4f else 0.9f)

    override fun sized() { radius = box.height() / 2 }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        if (solid != null) { val c = if (gainFocus) th.focusInk else th.ink; text.color = c; stroke.color = c }
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onDraw(canvas: Canvas) {
        if (solid == null) return super.onDraw(canvas)
        if (isFocused) canvas.drawRoundRect(box, radius, radius, lit)
        drawOver(canvas, box, isFocused)
    }

    override fun drawUnder(canvas: Canvas, r: RectF) {
        if (!isFocused && (chosen || filled)) canvas.drawRoundRect(r, radius, radius, if (chosen) pick else idle)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        if (solid != null && !focused && (chosen || filled)) canvas.drawRoundRect(r, radius, radius, if (chosen) pick else idle)
        var x = r.left + r.height() * 0.45f
        val cy = r.centerY()
        if (trash) {
            fun p(v: Float) = th.px(v)
            val cx = x + p(8f)
            canvas.drawLine(cx - p(8f), cy - p(6f), cx + p(8f), cy - p(6f), stroke)
            canvas.drawLine(cx - p(3f), cy - p(9f), cx + p(3f), cy - p(9f), stroke)
            canvas.drawLine(cx - p(6f), cy - p(6f), cx - p(5f), cy + p(9f), stroke)
            canvas.drawLine(cx + p(6f), cy - p(6f), cx + p(5f), cy + p(9f), stroke)
            canvas.drawLine(cx - p(5f), cy + p(9f), cx + p(5f), cy + p(9f), stroke)
            x += p(28f)
        }
        canvas.drawText(label, x, cy - (text.ascent() + text.descent()) / 2, text)
    }
}
