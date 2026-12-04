package ch.pburkhalter.navitv.ui.subpages.wizard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextPaint
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import ch.pburkhalter.navitv.ui.Colors
import ch.pburkhalter.navitv.ui.Fonts
import ch.pburkhalter.navitv.ui.GlassCard
import ch.pburkhalter.navitv.ui.dp
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.label

/** Text size [sp] in px for [ctx] (paints of the views drawn by hand). */
internal fun sp(ctx: Context, sp: Float) = sp * ctx.resources.displayMetrics.scaledDensity

private fun textPaint(ctx: Context, sizeSp: Float, face: android.graphics.Typeface, color: Int) =
    TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textSize = sp(ctx, sizeSp); typeface = face; this.color = color }

/**
 * The wizard's buttons (drafts e1–e16): a glass pill 32 dp high with an optional icon before the label ([trailing]: an
 * arrow after it, „Weiter ›“). [dim]: not available yet (drawn faint, not focusable). The flat look (Fokus) comes from
 * [GlassCard] itself.
 */
@SuppressLint("ViewConstructor")
class WizButton(ctx: Context, text: String, iconRes: Int = 0, private val trailing: Boolean = false) : GlassCard(ctx) {
    var text: String = text
        set(v) { if (field != v) { field = v; contentDescription = v; requestLayout(); invalidate() } }
    var dim = false
        set(v) { if (field != v) { field = v; isFocusable = !v; alpha = if (v) 0.42f else 1f } }
    private val icon: Drawable? = if (iconRes != 0) ctx.getDrawable(iconRes)?.mutate()?.apply { setTint(Colors.TEXT) } else null
    private val paint = textPaint(ctx, 12.5f, Fonts.medium, Colors.TEXT)
    private val iconSize = 11.dp
    private val gap = 8.dp
    private val padH = 16.dp

    init {
        contentDescription = text
        glowPad = 12.dp
        radius = 16f.dp
        fairyAnchorX = 1f; fairyAnchorY = 0f; fairyScale = 0.45f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = (if (icon != null) iconSize + gap else 0) + paint.measureText(text).toInt() + 2 * padH + 2 * glowPad
        setMeasuredDimension(w, HEIGHT.dp + 2 * glowPad)
    }

    override fun drawContent(canvas: Canvas, r: RectF, focused: Boolean) {
        if (!trailing) { drawIconLabel(canvas, r, icon, iconSize, gap, text, paint); return }
        val tw = paint.measureText(text)
        val total = tw + if (icon != null) gap + iconSize else 0
        val x = r.centerX() - total / 2
        canvas.drawText(text, x, r.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
        if (icon != null) drawIcon(canvas, icon, x + tw + gap + iconSize / 2f, r.centerY(), iconSize)
    }

    override fun inkChanged(dark: Boolean) {
        val c = if (dark) FLAT_INK else Colors.TEXT
        paint.color = c
        icon?.setTint(c)
    }

    companion object { const val HEIGHT = 32 }
}

/**
 * A row of a step's panel (drafts e4, e6, e8, e11, e16): icon, title and a line under it, a value at the right (in
 * [trailColor]), a chevron when it leads somewhere ([chevron]); [onCycle] makes Left/Right change its value (drawn
 * „‹ value ›“ while focused). Not focusable ([info]): a line of a list only.
 */
@SuppressLint("ViewConstructor")
class RowCard(ctx: Context, private val heightDp: Int = 44, info: Boolean = false) : GlassCard(ctx) {
    var icon: Drawable? = null
        set(v) { field = v?.mutate()?.apply { setTint(if (dark) FLAT_INK else Colors.TEXT) }; invalidate() }
    var title = ""
        set(v) { if (field != v) { field = v; contentDescription = v; invalidate() } }
    var subtitle = ""
        set(v) { if (field != v) { field = v; invalidate() } }
    var trail = ""
        set(v) { if (field != v) { field = v; invalidate() } }
    var trailColor = Colors.TEXT
        set(v) { field = v; invalidate() }
    var chevron = false
        set(v) { field = v; invalidate() }
    /** A row that stands back (a source that is hidden, Navi's own box). */
    var faint = false
        set(v) { field = v; alpha = if (v) 0.55f else 1f }
    var onCycle: ((Int) -> Unit)? = null

    private var dark = false
    private val titleP = textPaint(ctx, 13f, Fonts.medium, Colors.TEXT)
    private val subP = textPaint(ctx, 9.5f, Fonts.regular, Colors.TEXT_DIM)
    private val trailP = textPaint(ctx, 12f, Fonts.medium, Colors.TEXT).apply { textAlign = Paint.Align.RIGHT }
    private val titleFit = Fitted(titleP)
    private val subFit = Fitted(subP)
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x14FFFFFF }

    init {
        glowPad = 10.dp
        radius = 12f.dp
        focusScale = 1.015f
        fairyAnchorX = 1f; fairyAnchorY = 0f; fairyScale = 0.4f
        if (info) { isFocusable = false; isClickable = false }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), heightDp.dp + 2 * glowPad)

    // The flat look (Fokus) rounds its buttons fully; a row keeps its corners.
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); radius = 12f.dp }

    override fun drawContent(canvas: Canvas, r: RectF, focused: Boolean) {
        if (!flat) canvas.drawRoundRect(r, radius, radius, tint)
        val pad = 13f.dp
        var x = r.left + pad
        icon?.let { drawIcon(canvas, it, x + 9.dp, r.centerY(), 18.dp); x += 30.dp }
        val cycling = focused && onCycle != null
        val tr = when { trail.isEmpty() -> ""; cycling -> "‹  $trail  ›"; else -> trail }
        trailP.color = if (dark) FLAT_INK else trailColor
        var right = r.right - pad
        if (chevron) {
            trailP.color = if (dark) FLAT_INK else Colors.TEXT_DIM
            canvas.drawText("›", right, r.centerY() - (trailP.ascent() + trailP.descent()) / 2, trailP)
            right -= 18.dp
            trailP.color = if (dark) FLAT_INK else trailColor
        }
        if (tr.isNotEmpty()) {
            canvas.drawText(tr, right, r.centerY() - (trailP.ascent() + trailP.descent()) / 2, trailP)
            right -= trailP.measureText(tr) + 12.dp
        }
        val w = right - x
        if (subtitle.isEmpty()) {
            canvas.drawText(titleFit.of(title, w), x, r.centerY() - (titleP.ascent() + titleP.descent()) / 2, titleP)
        } else {
            // A low row (Fertig's list) keeps its two lines closer together.
            val low = heightDp < 34
            canvas.drawText(titleFit.of(title, w), x, r.centerY() - if (low) 1.5f.dp else 1f.dp, titleP)
            canvas.drawText(subFit.of(subtitle, w), x, r.centerY() + if (low) 11.dp else 13.dp, subP)
        }
    }

    override fun inkChanged(dark: Boolean) {
        this.dark = dark
        titleP.color = if (dark) FLAT_INK else Colors.TEXT
        subP.color = if (dark) 0xFF3A3D44.toInt() else Colors.TEXT_DIM
        icon?.setTint(if (dark) FLAT_INK else Colors.TEXT)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val c = onCycle
        if (c != null && (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)) {
            c(if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1)
            ch.pburkhalter.navitv.ui.Sounds.play("select")
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}

/**
 * A line of a checklist (drafts e5, e7, e14) or of Willkommen's list (e1): a mark at the left — a number in a ring
 * ([NUMBER]), ✓ on green ([DONE]), the accent ring ([WAIT]), a faint ring ([OPEN]) —, the label, a hint at the right.
 */
class MarkRow(ctx: Context, private val accent: Int, private val green: Int) : View(ctx) {
    var mark = OPEN
        set(v) { if (field != v) { field = v; invalidate() } }
    var number = ""
    var text = ""
        set(v) { if (field != v) { field = v; invalidate() } }
    var hint = ""
        set(v) { if (field != v) { field = v; invalidate() } }
    private val labelP = textPaint(ctx, 13f, Fonts.regular, Colors.TEXT)
    private val hintP = textPaint(ctx, 10.5f, Fonts.regular, Colors.TEXT_DIM).apply { textAlign = Paint.Align.RIGHT }
    private val numP = textPaint(ctx, 8f, Fonts.medium, Colors.TEXT_DIM).apply { textAlign = Paint.Align.CENTER }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f.dp }
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.6f.dp; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = 0xFF0E1A30.toInt() }
    private val check = Path()
    private val labelFit = Fitted(labelP)

    init { isFocusable = false }

    override fun hasOverlappingRendering() = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), 29.dp)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val r = 8.5f.dp
        val cx = r + 1.dp
        val cy = h / 2f
        check.reset()
        check.moveTo(cx - r * 0.42f, cy + r * 0.02f)
        check.lineTo(cx - r * 0.1f, cy + r * 0.34f)
        check.lineTo(cx + r * 0.45f, cy - r * 0.32f)
    }

    override fun onDraw(canvas: Canvas) {
        val r = 8.5f.dp
        val cx = r + 1.dp
        val cy = height / 2f
        when (mark) {
            DONE -> { disc.color = green; canvas.drawCircle(cx, cy, r, disc); canvas.drawPath(check, tick) }
            WAIT -> { ring.color = accent; canvas.drawCircle(cx, cy, r, ring) }
            NUMBER -> {
                ring.color = 0x66FFFFFF; canvas.drawCircle(cx, cy, r, ring)
                canvas.drawText(number, cx, cy - (numP.ascent() + numP.descent()) / 2, numP)
            }
            else -> { ring.color = 0x55FFFFFF; canvas.drawCircle(cx, cy, r, ring) }
        }
        val base = cy - (labelP.ascent() + labelP.descent()) / 2
        val hw = if (hint.isEmpty()) 0f else hintP.measureText(hint) + 12.dp
        canvas.drawText(labelFit.of(text, width - 26.dp - hw), 26f.dp, base, labelP)
        if (hint.isNotEmpty()) canvas.drawText(hint, width.toFloat(), base, hintP)
    }

    companion object {
        const val OPEN = 0
        const val WAIT = 1
        const val DONE = 2
        const val NUMBER = 3
    }
}

/**
 * A step's live panel (the drafts' glass card at the right): a non-focusable [GlassCard] behind its content, so it
 * samples the subpage's background like every glass piece (flat in Fokus).
 */
class PanelFrame(ctx: Context) : FrameLayout(ctx) {
    // Measured as nothing unless told its size: the panel is as tall as its content, the glass fills it.
    private val glass = object : GlassCard(ctx) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(
            if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(widthMeasureSpec) else 0,
            if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(heightMeasureSpec) else 0)

        // The flat look (Fokus) rounds its buttons fully; a panel keeps its corners.
        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { super.onSizeChanged(w, h, oldw, oldh); radius = 14f.dp }
    }.apply {
        isFocusable = false; isClickable = false
        glowPad = 0
        radius = 14f.dp
    }

    init {
        clipChildren = false
        addView(glass, LayoutParams(-1, -1))
    }

    override fun hasOverlappingRendering() = false
}

/** A small rounded label beside „Schritt 3 von 10“ (optional · nötig · nur wenn nötig). */
fun badge(ctx: Context): TextView = label(ctx, "", 9.5f, Fonts.medium, Colors.TEXT_DIM).apply {
    gravity = Gravity.CENTER
    setPadding(6.dp, 3.dp, 6.dp, 3.dp)
    background = GradientDrawable().apply { cornerRadius = 8f.dp; setColor(0x1FFFFFFF) }
}

/** A section's quiet caption inside a panel („Welcher Fernseher steht hier?“). */
fun caption(ctx: Context, text: String = ""): TextView = label(ctx, text, 11f, Fonts.medium, Colors.TEXT_DIM)

/** A paragraph (the step's text, a panel's note). */
fun para(ctx: Context, text: String = "", sizeSp: Float = 13f, color: Int = Colors.TEXT_DIM): TextView =
    label(ctx, text, sizeSp, Fonts.regular, color).apply { setSingleLine(false); maxLines = 8; setLineSpacing(0f, 1.3f) }
