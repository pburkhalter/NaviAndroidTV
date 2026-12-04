package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import ch.pburkhalter.navitv.theme.Theme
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


/**
 * A media card (DESIGN.md): a picture with rounded corners, the design's darkening gradient (`tileShade`: #0a1427 from
 * 5 % to 82 %) and the title, optionally a second line and the progress (continue watching). Shapes: [CARD] 16:10 with
 * title, [PICTURE] a picture alone (episode image), [ROUND] a round picture with the title below (artists), [PLAIN] a
 * calm surface with the title (no picture: "Filme", "Serien" on an empty page). [row]: a card of a library row, whose
 * texts sit a little lower than a grid card's (render.py: 155/185 or 165 of 200 instead of 151/182 or 167).
 */
@SuppressLint("ViewConstructor")
class MediaCard(ctx: Context, th: Theme, private val shape: Int = CARD, private val row: Boolean = false) : FocusItem(ctx, th) {
    var title = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var subtitle = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    /** 0..1, < 0 = none. */
    var progress = -1f
        set(v) { if (v == field) return; field = v; invalidate() }
    var image: Bitmap? = null
        set(v) { if (v === field) return; field = v; invalidate() }
    /** Watched: the ✓ disc at the top right (owner 2026-11-29, drafts b and c1). */
    var watched = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /**
     * Its row has progress bars (drafts a1/a2): the texts sit above the bar's line, so a card without a bar of its own
     * keeps the same lines as its neighbours.
     */
    var barRoom = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** A dark disc with ▷ at the top left: an extra that plays (e6). */
    var playMark = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** A dark chip at the top left with ▷ before it („Weiterschauen“ on the series details' card, c1); "" = none. */
    var chip = ""
        set(v) { if (v == field) return; field = v; chipW = if (v.isEmpty()) 0f else chipText.measureText(v); invalidate() }
    /** The chip's icon ([Glyphs]; requests' states, H2: ✓ ◐ 🕓 ⤓, + of „Anfragen“). */
    var chipKind = Glyphs.PLAY
        set(v) { if (v == field) return; field = v; invalidate() }
    /** Show the action and subtitle on focus, while leaving status chips visible. */
    var quietWhenUnfocused = false
        set(v) { if (field == v) return; field = v; invalidate() }
    /** A light chip with ink and a › after it: an action („+ Anfragen ›“, s2). */
    var chipAction = false
        set(v) { if (v == field) return; field = v; invalidate() }

    private val round = RoundImage()
    private val placeholder = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val surface = fillPaint(th.surface)
    // render.py: an artist's label in the caption size (21 → 20), every other title in the body size (22 → 24).
    private val titleFit = Fitted(textPaint(if (shape == ROUND) th.caption else th.body, if (shape == ROUND || shape == PLAIN || shape == SQUARE) th.ink else th.light, 600,
        if (shape == ROUND) Paint.Align.CENTER else Paint.Align.LEFT))
    private val subFit = Fitted(textPaint(th.caption, if (shape == SQUARE) th.muted else th.light))
    private val track = fillPaint(th.calm)
    private val bar = fillPaint(th.light)
    private val pic = RectF()
    private val marks = Marks(th)
    private val chipFill = fillPaint(th.panelDark)
    private val chipText = textPaint(th.px(18f), th.light, 600)
    private val chipIcon = Glyphs.paint(th.px(17f), th.light)
    private val chipPath = Path()
    private val chipFillPath = Path()
    private val chipLight = fillPaint(th.primary)
    private val chipInk = textPaint(th.px(18f), th.ink, 600)
    private val chipInkIcon = Glyphs.paint(th.px(17f), th.ink)
    private val chipSolid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = th.light }
    private var chipW = 0f

    init {
        fairyX = if (shape == ROUND) 0.8f else 0.95f
        fairyY = if (shape == ROUND) 0.12f else 0.03f
    }

    override fun sized() {
        if (shape == ROUND) radius = (box.width().coerceAtMost(box.height() - th.px(ROUND_LABEL))) / 2
        val top = box.top
        val bottom = when (shape) { ROUND -> box.top + 2 * radius; SQUARE -> box.top + box.width(); else -> box.bottom }
        placeholder.shader = LinearGradient(box.left, top, box.right, bottom, th.placeholderTop, th.placeholderBottom, Shader.TileMode.CLAMP)
        shade.shader = LinearGradient(0f, top, 0f, bottom, th.shadeTop, th.shadeBottom, Shader.TileMode.CLAMP)
    }

    /** The picture's rectangle (the round shape's circle sits on top, its label below). */
    private fun picture(r: RectF): RectF {
        if (shape == SQUARE) { pic.set(r.left, r.top, r.right, r.top + r.width()); return pic }
        if (shape != ROUND) return r
        val d = 2 * radius
        pic.set(r.centerX() - radius, r.top, r.centerX() + radius, r.top + d)
        return pic
    }

    override fun drawUnder(canvas: Canvas, r: RectF) {
        if (shape == PLAIN) return
        round.drawOr(canvas, image, picture(r), radius, placeholder)
    }

    override fun onDraw(canvas: Canvas) {
        if (shape != ROUND && shape != SQUARE) return super.onDraw(canvas)
        // Round and square: the rim goes around the picture only, the label stays below it.
        val f = isFocused
        val p = picture(box)
        if (f) rimOuter(canvas, p, radius)
        drawUnder(canvas, box)
        if (f) rimInner(canvas, p, radius)
        drawOver(canvas, box, f)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        val titlePaint = titleFit.paint
        when (shape) {
            PICTURE -> {
                // A started episode's picture (draft b): the cards' bar, 24 in, 6 high, 16 above the bottom.
                if (progress < 0f) return
                val x = r.left + th.px(24)
                val w = r.width() - th.px(48)
                val y = r.bottom - th.px(16)
                val h = th.px(6)
                canvas.drawRoundRect(x, y - h, x + w, y, h / 2, h / 2, track)
                canvas.drawRoundRect(x, y - h, x + w * progress.coerceIn(0f, 1f), y, h / 2, h / 2, bar)
                return
            }
            PLAIN -> {
                canvas.drawRoundRect(r, radius, radius, surface)
                canvas.drawText(titleFit.of(title, r.width() - th.px(48)), r.left + th.px(24), r.top + r.height() / 2 + titlePaint.textSize * 0.36f, titlePaint)
                return
            }
            ROUND -> {
                canvas.drawText(titleFit.of(title, width - th.px(16)), width / 2f, box.top + 2 * radius + th.px(ROUND_LABEL - 4), titlePaint)
                return
            }
            SQUARE -> {
                // Musik's Für dich (variant A): the title 34 below the cover, its second line 28 under it, in ink.
                val y = box.top + box.width()
                canvas.drawText(titleFit.of(title, box.width()), box.left, y + th.px(34f), titlePaint)
                if (subtitle.isNotEmpty()) canvas.drawText(subFit.of(subtitle, box.width()), box.left, y + th.px(62f), subFit.paint)
                return
            }
        }
        canvas.drawRoundRect(r, radius, radius, shade)
        // render.py: a grid card's title at y + 167 (y + 151 with a second line at y + 182), a row card's at 165 (155 and
        // 185); 20 px in, both ellipsized at w − 40. With bars in the row (drafts a1/a2) the lines sit 58 and 30 (one: 40)
        // above the bottom, clear of the bar.
        val x = r.left + th.px(20)
        val w = r.width() - th.px(40)
        val showSubtitle = subtitle.isNotEmpty() && (!quietWhenUnfocused || focused)
        when {
            barRoom && !showSubtitle -> canvas.drawText(titleFit.of(title, w), x, r.bottom - th.px(40), titlePaint)
            barRoom -> {
                canvas.drawText(titleFit.of(title, w), x, r.bottom - th.px(58), titlePaint)
                canvas.drawText(subFit.of(subtitle, w), x, r.bottom - th.px(30), subFit.paint)
            }
            !showSubtitle -> canvas.drawText(titleFit.of(title, w), x, r.top + r.height() * (if (row) 165 else 167) / 200, titlePaint)
            else -> {
                canvas.drawText(titleFit.of(title, w), x, r.top + r.height() * (if (row) 155 else 151) / 200, titlePaint)
                canvas.drawText(subFit.of(subtitle, w), x, r.top + r.height() * (if (row) 185 else 182) / 200, subFit.paint)
            }
        }
        if (progress >= 0f) {
            val y = r.bottom - th.px(12)
            val h = th.px(5)
            canvas.drawRoundRect(x, y - h, x + w, y, h / 2, h / 2, track)
            canvas.drawRoundRect(x, y - h, x + w * progress.coerceIn(0f, 1f), y, h / 2, h / 2, bar)
        }
        if (watched) marks.check(canvas, r.right - th.px(30), r.top + th.px(30), th.px(15))
        if (chip.isNotEmpty() && (!quietWhenUnfocused || !chipAction || focused)) drawChip(canvas, r)
        if (playMark) {
            val cx = r.left + th.px(34f)
            val cy = r.top + th.px(34f)
            canvas.drawCircle(cx, cy, th.px(18f), chipFill)
            if (markPath.isEmpty) { val sz = th.px(15f); Glyphs.add(markPath, Glyphs.PLAY, cx - sz / 2 + th.px(1f), cy - sz / 2, sz) }
            canvas.drawPath(markPath, chipIcon)
        }
    }
    private val markPath = Path()

    /**
     * c1's chip: dark glass (the player's panel colour), its icon (▷) and the label, 16 px in from the top left; an
     * action chip ([chipAction], s2) light with ink and a › after the label.
     */
    private fun drawChip(canvas: Canvas, r: RectF) {
        val h = th.px(34f)
        val l = r.left + th.px(16f)
        val t = r.top + th.px(16f)
        val iconW = th.px(22f)
        val tail = if (chipAction) th.px(18f) else 0f
        canvas.drawRoundRect(l, t, l + th.px(28f) + iconW + chipW + tail, t + h, h / 2, h / 2, if (chipAction) chipLight else chipFill)
        chipPath.rewind()
        chipFillPath.rewind()
        val size = th.px(17f)
        val ix = l + th.px(14f) - (if (chipKind == Glyphs.PLAY) 0f else th.px(2f))
        Glyphs.add(chipPath, chipKind, ix, t + (h - size) / 2, size)
        Glyphs.addFill(chipFillPath, chipKind, ix, t + (h - size) / 2, size)
        val ink = if (chipAction) chipInk else chipText
        chipSolid.color = ink.color
        canvas.drawPath(chipPath, if (chipAction) chipInkIcon else chipIcon)
        if (!chipFillPath.isEmpty) canvas.drawPath(chipFillPath, chipSolid)
        val x = l + th.px(14f) + iconW
        val base = t + h / 2 + chipText.textSize * 0.36f
        canvas.drawText(chip, x, base, ink)
        if (chipAction) canvas.drawText("›", x + chipW + th.px(6f), base, ink)
    }

    companion object {
        const val CARD = 0
        const val PICTURE = 1
        const val ROUND = 2
        const val PLAIN = 3
        /** A square cover with its title and second line below it, in ink (Musik's Für dich, owner 2026-11-29). */
        const val SQUARE = 4
        /** Room under a square cover for its two lines. */
        const val SQUARE_LABEL = 76f
        /** Room under a round picture for its label (render.py: label baseline 35 px below the circle). */
        const val ROUND_LABEL = 39f
    }
}

/**
 * The watched mark (owner 2026-11-29, drafts b, c1): a light disc with a drawn tick (no font glyph, so it is the same
 * everywhere); [dark] the season pill's ink disc with a light tick. Paints made once; nothing allocates while drawing.
 */
internal class Marks(private val th: Theme) {
    private val disc = fillPaint(withAlpha(th.primary, 245))
    private val darkDisc = fillPaint(th.ink)
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }
    private val path = Path()

    /** The disc of radius [r] around [cx], [cy] with its tick (render: 6.5/4.5/8.5 of 15, 2.6 wide). */
    fun check(canvas: Canvas, cx: Float, cy: Float, r: Float, dark: Boolean = false) {
        canvas.drawCircle(cx, cy, r, if (dark) darkDisc else disc)
        val k = r / 15f
        tick.strokeWidth = 2.6f * k
        tick.color = if (dark) th.light else th.ink
        path.rewind()
        path.moveTo(cx - 6.5f * k, cy + 0.5f * k)
        path.rLineTo(4.5f * k, 4.5f * k)
        path.rLineTo(8.5f * k, -9.5f * k)
        canvas.drawPath(path, tick)
    }
}
