package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.designWidth
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.kit.weight
import java.util.Calendar
import kotlin.math.max

/**
 * A pill button (DESIGN.md): the primary action light and filled, secondary ones transparent (`surface`); 64 px high,
 * the label at 32 px from the left (render.py `button`), width = label + 64, at least 160. [play] puts the design's ▷
 * before the label. [inverse]: a secondary pill on a dark picture (light text; ink on the light seam when focused).
 */
@SuppressLint("ViewConstructor")
class TextButton(ctx: Context, th: Theme, label: String, val primary: Boolean, private val play: Boolean = false, private val inverse: Boolean = false,
                 glyph: Int = -1) : FocusItem(ctx, th, seam = true) {
    private val idleInk = if (inverse && !primary) th.light else th.ink
    private val text = textPaint(th.body, idleInk, 600)
    private val idleFill = if (primary) th.primary else if (inverse) th.inverse else th.surface
    private val bg = fillPaint(idleFill)
    private val bgAlpha = bg.alpha
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2.2f); strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND; color = text.color
    }
    private val tri = Path()

    var label: String = label
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    /** On a dark full-screen view (HDMI, player) an idle pill is drawn a little dimmer, so the focused one stands out. */
    var onDark = false
    /** A line icon before the label like the ▷ ([Glyphs] kind; „✓ Gesehen“, draft b), -1 = none. */
    var glyph: Int = glyph
        set(v) { if (v == field) return; field = v; glyphPath.rewind(); invalidate() }
    private val glyphPath = Path()

    init {
        radius = th.buttonHeight / 2
        contentDescription = label
        fairyX = 0.9f
        fairyY = 0f
        fairyScale = 0.42f
    }

    /**
     * The shape's width for [label] (render.py: the label's estimated width + 64, at least 160; the label includes "▷  "),
     * never narrower than the drawn label needs.
     */
    fun widthFor(label: String = this.label): Float {
        val icon = play || glyph >= 0
        val drawn = text.measureText(label) + (if (icon) th.px(PLAY) else 0f)
        val design = designWidth(if (icon) "▷  $label" else label, text.textSize)
        return max(th.px(160), max(drawn, design) + th.px(64))
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        bg.alpha = if (onDark && !focused) bgAlpha * 3 / 4 else bgAlpha
        canvas.drawRoundRect(r, radius, radius, bg)
        val solid = th.focusSolid
        if (focused && solid != null) { bg.color = solid; canvas.drawRoundRect(r, radius, radius, bg); bg.color = idleFill }
        val ink = if (focused) th.focusInk else idleInk
        if (text.color != ink) { text.color = ink; icon.color = ink }
        // Baseline as render.py: y + (height + 0.82 × size) / 2.
        val base = r.top + (r.height() + text.textSize * 0.82f) / 2
        var x = r.left + th.px(32)
        if (play) {
            val h = text.textSize * 0.62f
            val cy = base - text.textSize * 0.36f
            tri.reset()
            tri.moveTo(x + th.px(1), cy - h / 2); tri.lineTo(x + th.px(1) + h * 0.82f, cy); tri.lineTo(x + th.px(1), cy + h / 2); tri.close()
            canvas.drawPath(tri, icon)
            x += th.px(PLAY)
        } else if (glyph >= 0) {
            val size = text.textSize * 0.9f
            if (glyphPath.isEmpty) Glyphs.add(glyphPath, glyph, x - th.px(2f), base - text.textSize * 0.36f - size / 2, size)
            canvas.drawPath(glyphPath, icon)
            x += th.px(PLAY)
        }
        canvas.drawText(label, x, base, text)
    }

    companion object {
        /** The ▷ and the two spaces after it in the design's labels ("▷  Film ansehen"). */
        private const val PLAY = 32f
    }
}

/**
 * A pill with a label: a tab (top right), a segment of the section switch (centre), a season; chosen = `chosen`
 * ('#ffffff88', since the light seam (owner 2026-11-25) the light fill marks the focus). Idle and not chosen it is just
 * its label ([idleFill] 0). The label is centred, or at [inset] from the left like the design's tabs.
 */
@SuppressLint("ViewConstructor")
class ChoicePill(ctx: Context, th: Theme, label: String, private val chosenFill: Int, private val idleFill: Int = 0, size: Float = th.caption,
                private val inset: Float = -1f, private val boldChosen: Boolean = true) : FocusItem(ctx, th, seam = true) {
    private val text = textPaint(size, th.ink, 400, if (inset < 0) Paint.Align.CENTER else Paint.Align.LEFT)
    private val bg = fillPaint(0)
    var label: String = label
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var chosen = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** Light text over a dark view (the music player's output); ink on the light seam when focused. */
    var light = false

    init {
        contentDescription = label
        fairyX = 0.92f
        fairyY = 0f
        fairyScale = 0.36f
    }

    override fun sized() { radius = box.height() / 2 }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        val c = if (chosen) chosenFill else idleFill
        if (c != 0) { bg.color = c; canvas.drawRoundRect(r, radius, radius, bg) }
        text.typeface = weight(if (focused || chosen || !boldChosen) 600 else 400)
        text.color = if (light && !focused) th.light else th.ink
        // render.py: baseline at y + 31 of a 48 px pill (20 px text), i.e. the text's middle on the pill's middle.
        val base = r.centerY() + text.textSize * 0.36f
        canvas.drawText(label, if (inset < 0) r.centerX() else r.left + inset, base, text)
    }
}

/** "‹   Zurück" at the top left (render.py header): OK goes back like the remote's Back key. */
@SuppressLint("ViewConstructor")
class BackButton(ctx: Context, th: Theme, label: String) : FocusItem(ctx, th, seam = true) {
    val text = textPaint(th.body, th.ink)
    /** Light text over a dark view ("‹ Jetzt läuft"); ink on the light seam when focused. */
    var light = false
    private val label = "‹   $label"

    init {
        contentDescription = label
        fairyX = 0.96f
        fairyY = 0.05f
        fairyScale = 0.36f
    }

    override fun sized() { radius = box.height() / 2 }

    /** The shape's width: the text and [INSET] on both sides. */
    fun widthFor(): Float = text.measureText(label) + 2 * th.px(INSET)

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        text.color = if (light && !focused) th.light else th.ink
        text.typeface = weight(if (focused) 600 else 400)
        canvas.drawText(label, r.left + th.px(INSET), r.centerY() + text.textSize * 0.36f, text)
    }

    companion object {
        /** The text starts this far into the pill (the pill's left edge is left of the page margin by as much). */
        const val INSET = 18f
    }
}

/**
 * The divider and the clock at the header's right end ("21:44", body size, right-aligned on the margin). It shows the
 * time it is given ([update], every minute from the activity's [ch.pburkhalter.navitv.host.Ticker]: no timer of its own).
 */
@SuppressLint("ViewConstructor")
class HeaderClock(ctx: Context, private val th: Theme) : View(ctx) {
    private val text = textPaint(th.body, th.ink, 400, Paint.Align.RIGHT)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = th.px(2.5f); strokeCap = Paint.Cap.ROUND; color = th.ink }
    private val cal = Calendar.getInstance()
    private val chars = CharArray(5)

    init { isFocusable = false }

    /** Shows the time now. */
    fun update() {
        cal.timeInMillis = System.currentTimeMillis()
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val m = cal.get(Calendar.MINUTE)
        chars[0] = '0' + h / 10; chars[1] = '0' + h % 10; chars[2] = ':'; chars[3] = '0' + m / 10; chars[4] = '0' + m % 10
        contentDescription = String(chars)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        // View coordinates: the divider at x = DIVIDER (design 1730 − 1726), the text ends at the view's right edge.
        canvas.drawLine(th.px(4f), th.px(9f), th.px(4f), th.px(36f), line)
        canvas.drawText(chars, 0, 5, width.toFloat(), th.px(34f), text)
    }

    override fun hasOverlappingRendering() = false
}
