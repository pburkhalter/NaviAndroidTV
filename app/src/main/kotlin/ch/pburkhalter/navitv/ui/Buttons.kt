package ch.pburkhalter.navitv.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable

/** A glass pill with icon and label (the subpages' buttons and choices). */
class PillButton(ctx: Context, text: String, iconRes: Int, private val heightDp: Int, sizeSp: Float) : GlassCard(ctx) {
    var text: String = text
        set(v) { field = v; contentDescription = v; requestLayout(); invalidate() }
    private val icon: Drawable? = if (iconRes != 0) ctx.getDrawable(iconRes)?.mutate() else null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = Colors.TEXT
        typeface = Fonts.medium
        textSize = sizeSp * ctx.resources.displayMetrics.scaledDensity
    }
    private val iconSize = minOf(24f, heightDp * 0.42f).toInt().dp
    private val gap = 16.dp
    private val padH = 34.dp
    var minWidthDp = 0

    init {
        contentDescription = text
        radius = (heightDp * 0.24f).dp
        fairyAnchorX = 0.5f
        fairyAnchorY = -1.0f
        fairyScale = 1f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val textW = paint.measureText(text)
        val inner = (if (icon != null) iconSize + gap else 0) + textW.toInt() + 2 * padH
        val natural = maxOf(inner, minWidthDp.dp) + 2 * glowPad
        val w = if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.EXACTLY) MeasureSpec.getSize(widthMeasureSpec) else natural
        val h = heightDp.dp + 2 * glowPad
        setMeasuredDimension(w, h)
    }

    override fun drawContent(canvas: Canvas, r: RectF, focused: Boolean) = drawIconLabel(canvas, r, icon, iconSize, gap, text, paint)

    override fun inkChanged(dark: Boolean) {
        val c = if (dark) FLAT_INK else Colors.TEXT
        paint.color = c
        icon?.setTint(c)
    }
}

/** Small glass chip with a leading icon: the subpages' "‹ Zurück". */
class ChipButton(ctx: Context, private val text: String, iconRes: Int, sizeSp: Float, private val heightDp: Int) : GlassCard(ctx) {
    private val icon: Drawable? = ctx.getDrawable(iconRes)?.mutate()?.apply { setTint(Colors.TEXT) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = Colors.TEXT
        typeface = Fonts.medium
        textSize = sizeSp * ctx.resources.displayMetrics.scaledDensity
    }
    private val iconSize = (heightDp * 0.42f).toInt().dp
    private val gap = 6.dp
    private val padH = 16.dp

    init {
        contentDescription = text
        glowPad = 10.dp
        radius = (heightDp / 2f).dp
        focusScale = 1.08f
        fairyAnchorX = 1.0f
        fairyAnchorY = 0.0f
        fairyScale = 0.42f
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = (if (icon != null) iconSize + gap else 0) + paint.measureText(text).toInt() + 2 * padH + 2 * glowPad
        setMeasuredDimension(w, heightDp.dp + 2 * glowPad)
    }

    override fun drawContent(canvas: Canvas, r: RectF, focused: Boolean) = drawIconLabel(canvas, r, icon, iconSize, gap, text, paint)

    override fun inkChanged(dark: Boolean) {
        val c = if (dark) FLAT_INK else Colors.TEXT
        paint.color = c
        icon?.setTint(c)
    }
}
