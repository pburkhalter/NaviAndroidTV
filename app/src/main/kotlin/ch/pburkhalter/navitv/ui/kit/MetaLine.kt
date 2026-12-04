package ch.pburkhalter.navitv.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import ch.pburkhalter.navitv.theme.Theme

/** A part of a [MetaLine]: plain text (the line's colour), a chip, or a line icon with its label (ink; [bold] the rating). */
sealed class MetaPart {
    class Text(val s: String) : MetaPart()
    /** A light chip; [icon] ([Glyphs], -1 none) before its text (◐ „Teilweise verfügbar“, H2). */
    class Chip(val s: String, val icon: Int = -1) : MetaPart()
    class Icon(val kind: Int, val s: String, val bold: Boolean = false, val fill: Boolean = false) : MetaPart()
    /** Room between two groups (c1: 28 px between the next episode and the rating). */
    class Gap(val px: Float) : MetaPart()
}

/**
 * A line of facts with chips and icons (owner 2026-11-29, drafts c1/c2: „2023– · ab 12 · 3 Staffeln · [Fortlaufend] ·
 * Drama“, „📅 Nächste Folge: 14. Jan. (S4 · F1)   ★ 7.8“). Measured when it is set, drawn from that; text at [size] in
 * [color], icon labels in ink. Its first baseline is at [ascent] from its top.
 */
@SuppressLint("ViewConstructor")
class MetaLine(ctx: Context, private val th: Theme, size: Float, color: Int) : View(ctx) {
    private val plain = textPaint(size, color)
    private val label = textPaint(size, th.ink)
    private val bold = textPaint(size, th.ink, 700)
    private val chipText = textPaint(th.px(18f), th.ink, 600)
    private val chipFill = fillPaint(th.chipLight)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2.3f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; this.color = th.ink
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; this.color = th.ink }
    private val strokes = Path()
    private val fills = Path()
    /** Texts with their x and paint, chips' rectangles: made by [set]. */
    private val texts = ArrayList<Triple<String, Float, Paint>>()
    private val chips = ArrayList<RectF>()
    private val fm = Paint.FontMetrics().also { plain.getFontMetrics(it) }
    val ascent: Float = -fm.ascent
    /** The line's height: its text and a chip around the middle. */
    val lineHeight: Int = (-fm.ascent + fm.descent + th.px(8f)).toInt()

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** The parts, left to right (an empty list: nothing). */
    fun set(parts: List<MetaPart>) {
        texts.clear(); chips.clear(); strokes.rewind(); fills.rewind()
        val base = ascent + th.px(4f)
        val mid = base - plain.textSize * 0.36f
        var x = 0f
        for (p in parts) when (p) {
            is MetaPart.Text -> { texts += Triple(p.s, x, plain); x += plain.measureText(p.s) }
            is MetaPart.Chip -> {
                val h = th.px(34f)
                val icon = if (p.icon >= 0) th.px(24f) else 0f
                val w = th.px(28f) + icon + chipText.measureText(p.s)
                chips += RectF(x + th.px(10f), mid - h / 2, x + th.px(10f) + w, mid + h / 2)
                if (p.icon >= 0) {
                    val s = th.px(18f)
                    Glyphs.add(strokes, p.icon, x + th.px(22f), mid - s / 2, s)
                    Glyphs.addFill(fills, p.icon, x + th.px(22f), mid - s / 2, s)
                }
                texts += Triple(p.s, x + th.px(24f) + icon, chipText)
                x += w + th.px(20f)
            }
            is MetaPart.Icon -> {
                val s = th.px(21f)
                Glyphs.add(if (p.fill) fills else strokes, p.kind, x + th.px(11f) - s / 2, mid - s / 2, s)
                val paint = if (p.bold) bold else label
                texts += Triple(p.s, x + th.px(28f), paint)
                x += th.px(28f) + paint.measureText(p.s)
            }
            is MetaPart.Gap -> x += p.px
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val base = ascent + th.px(4f)
        for (i in chips.indices) { val c = chips[i]; canvas.drawRoundRect(c, c.height() / 2, c.height() / 2, chipFill) }
        canvas.drawPath(strokes, stroke)
        canvas.drawPath(fills, fill)
        for (i in texts.indices) {
            val (s, x, p) = texts[i]
            // A chip's text sits on the chip's middle, the others on the line's baseline.
            val y = if (p === chipText) base - plain.textSize * 0.36f + chipText.textSize * 0.36f else base
            canvas.drawText(s, x, y, p)
        }
    }

    override fun hasOverlappingRendering() = false
}

/** Places a [MetaLine] on [layer] with its baseline at [baseline] (page px). */
internal fun FixedLayer.metaLine(th: Theme, x: Float, baseline: Float, width: Float, size: Float, color: Int): MetaLine {
    val l = MetaLine(context, th, size, color)
    put(l, x, baseline - l.ascent - th.px(4f), width, l.lineHeight.toFloat())
    return l
}
