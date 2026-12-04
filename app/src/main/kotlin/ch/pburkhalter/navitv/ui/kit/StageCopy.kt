package ch.pburkhalter.navitv.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import ch.pburkhalter.navitv.theme.Theme

/**
 * The words of the Apps page's stage (owner 2026-12-04, drafts `docs/design/apps/` b1, b2, b4, b6), one view for every
 * design ([Style] holds its sizes and colours): the app chip (its icon and a line, „● Live-TV · jetzt auf Alpen 1“), the
 * kind line, the title, the facts („Dokumentation | noch 32 Min.“), a progress line, „Danach: …“, or while arranging a
 * paragraph and the keys („‹ › verschieben · OK ablegen · Zurück abbrechen“). Measured in [bind], drawn from that: a new
 * focus redraws this one view. [actionsTop] says where the stage's buttons go (y in this view).
 */
@SuppressLint("ViewConstructor")
class StageCopy(ctx: Context, private val th: Theme, private val s: Style) : View(ctx) {
    /** A design's sizes (px) and colours; the gaps follow pages_apps.py (top of each line to the one before). */
    class Style(
        val chip: Float, val chipText: Float, val chipGap: Float,
        val kind: Float, val kindTop: Float,
        val title: Float, val titleTop: Float, val titleTopAfterKind: Float, val titleLine: Float,
        val meta: Float, val metaGap: Float,
        val barW: Float, val barH: Float, val barGap: Float,
        val next: Float, val nextGap: Float,
        val actionsGap: Float,
        val ink: Int, val soft: Int, val muted: Int, val accent: Int, val track: Int, val chipFill: Int,
        val arrangeTitle: Float, val paragraph: Float,
    )

    /** What the stage says; [keys] (arranging): each a group of key caps and its word. */
    class Model(
        val chip: String, val chipLive: Boolean = false,
        val kind: String = "", val kindLive: Boolean = false,
        val title: String, val meta: List<String> = emptyList(),
        val progress: Float = -1f, val next: String = "",
        val paragraph: String = "", val keys: List<Pair<List<String>, String>> = emptyList(),
    )

    private val chipPaint = textPaint(s.chipText, s.ink, 500)
    private val kindPaint = textPaint(s.kind, s.soft)
    private val titlePaint = textPaint(s.title, s.ink, 700).apply { letterSpacing = -0.02f }
    private val arrangePaint = textPaint(s.arrangeTitle, s.ink, 700).apply { letterSpacing = -0.02f }
    private val metaPaint = textPaint(s.meta, s.soft)
    private val barPaint = fillPaint(s.track)
    private val donePaint = fillPaint(s.ink)
    private val dot = fillPaint(s.accent)
    private val sep = fillPaint(s.muted)
    private val nextPaint = textPaint(s.next, s.muted)
    private val paraPaint = textPaint(s.paragraph, s.soft, 300)
    private val keyPaint = textPaint(th.px(20f), s.ink, 500, Paint.Align.CENTER)
    private val keyLine = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(1.5f); color = s.muted }
    private val chipBox = fillPaint(s.chipFill)
    private val titleFit = Fitted(titlePaint)
    private val iconRect = RectF()
    private val keyRect = RectF()
    private var m: Model? = null

    /** The app's icon (decoded on a worker), else [glyph] on the chip's box. */
    var icon: Bitmap? = null
        set(v) { if (v !== field) { field = v; invalidate() } }
    var glyph: Drawable? = null
        set(v) { if (v !== field) { field = v; v?.setTint(s.ink); invalidate() } }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    /** Where the buttons under the words go (y in this view), after [bind]. */
    var actionsTop = 0f
        private set

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun hasOverlappingRendering() = false

    /** Shows [model]; the buttons' place follows ([actionsTop]). */
    fun bind(model: Model) {
        m = model
        var y = when {
            model.keys.isNotEmpty() -> s.chip + th.px(ARRANGE_GAP)
            model.kind.isNotEmpty() -> s.titleTopAfterKind
            else -> s.titleTop
        }
        y += s.titleLine
        if (model.meta.isNotEmpty() || model.paragraph.isNotEmpty()) y += s.metaGap + s.meta * 1.2f
        if (model.progress in 0f..1f) y += s.barGap + s.barH
        if (model.next.isNotEmpty()) y += s.nextGap + s.next * 1.25f
        if (model.keys.isNotEmpty()) y += th.px(34f) + th.px(40f)
        actionsTop = y + s.actionsGap
        contentDescription = listOf(model.chip, model.kind, model.title, model.meta.joinToString(", "), model.next).filter { it.isNotBlank() }.joinToString(". ")
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val model = m ?: return
        // The chip: the app's icon on its box, then its line.
        iconRect.set(0f, 0f, s.chip, s.chip)
        val r = s.chip * 0.22f
        canvas.drawRoundRect(iconRect, r, r, chipBox)
        icon?.let { canvas.drawBitmap(it, null, iconRect, iconPaint) } ?: glyph?.let {
            val g = (s.chip * 0.56f).toInt()
            val o = ((s.chip - g) / 2).toInt()
            it.setBounds(o, o, o + g, o + g)
            it.draw(canvas)
        }
        var x = s.chip + s.chipGap
        val chipBase = s.chip / 2 + s.chipText * 0.36f
        if (model.chipLive) {
            canvas.drawCircle(x + th.px(5f), s.chip / 2, th.px(5f), dot)
            x += th.px(20f)
        }
        canvas.drawText(model.chip, x, chipBase, chipPaint)
        // Arranging (b4): the title, the paragraph and the keys.
        if (model.keys.isNotEmpty()) return drawArrange(canvas, model)
        if (model.kind.isNotEmpty()) {
            var kx = 0f
            val kb = s.chip + s.kindTop + s.kind * 0.95f
            if (model.kindLive) { canvas.drawCircle(th.px(5f), kb - s.kind * 0.36f, th.px(5f), dot); kx = th.px(20f) }
            canvas.drawText(model.kind, kx, kb, kindPaint)
        }
        var top = if (model.kind.isNotEmpty()) s.titleTopAfterKind else s.titleTop
        canvas.drawText(titleFit.of(model.title, width.toFloat()), 0f, top + s.title * 0.80f, titlePaint)
        top += s.titleLine
        if (model.meta.isNotEmpty()) {
            val base = top + s.metaGap + s.meta * 0.92f
            var mx = 0f
            model.meta.forEachIndexed { i, part ->
                if (i > 0) {
                    mx += th.px(16f)
                    canvas.drawRect(mx, base - s.meta * 0.78f, mx + th.px(1.5f), base + s.meta * 0.06f, sep)
                    mx += th.px(17.5f)
                }
                canvas.drawText(part, mx, base, metaPaint)
                mx += metaPaint.measureText(part)
            }
            top += s.metaGap + s.meta * 1.2f
        }
        if (model.progress in 0f..1f) {
            val y = top + s.barGap
            canvas.drawRoundRect(0f, y, s.barW, y + s.barH, s.barH / 2, s.barH / 2, barPaint)
            canvas.drawRoundRect(0f, y, s.barW * model.progress, y + s.barH, s.barH / 2, s.barH / 2, donePaint)
            top = y + s.barH
        }
        if (model.next.isNotEmpty()) canvas.drawText(model.next, 0f, top + s.nextGap + s.next * 0.92f, nextPaint)
    }

    private fun drawArrange(canvas: Canvas, model: Model) {
        var top = s.chip + th.px(ARRANGE_GAP)
        canvas.drawText(model.title, 0f, top + s.arrangeTitle * 0.80f, arrangePaint)
        top += s.titleLine
        canvas.drawText(model.paragraph, 0f, top + s.metaGap + s.paragraph * 0.92f, paraPaint)
        top += s.metaGap + s.meta * 1.2f + th.px(34f)
        val h = th.px(40f)
        var x = 0f
        for ((caps, word) in model.keys) {
            for (c in caps) {
                val w = maxOf(th.px(44f), keyPaint.measureText(c) + th.px(20f))
                keyRect.set(x, top, x + w, top + h)
                canvas.drawRoundRect(keyRect, th.px(10f), th.px(10f), keyLine)
                canvas.drawText(c, keyRect.centerX(), keyRect.centerY() + keyPaint.textSize * 0.36f, keyPaint)
                x += w + th.px(12f)
            }
            canvas.drawText(word, x, top + h / 2 + metaPaint.textSize * 0.36f, metaPaint)
            x += metaPaint.measureText(word) + th.px(28f)
        }
    }

    private companion object {
        /** b4: from the chip to „Anordnen“. */
        const val ARRANGE_GAP = 30f
    }
}
