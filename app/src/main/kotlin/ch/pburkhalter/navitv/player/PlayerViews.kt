package ch.pburkhalter.navitv.player

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.Fonts
import kotlin.math.max

/**
 * The player's look: the design repo's template "video" (`design-system/render.py`, views 06/07/36/37) with the
 * design's tokens ([Theme], `assets/design/design.json`), read once per player. Lengths are px of the 1920 × 1080 canvas, scaled once by [s] (exactly 1 on the box, whose UI plane is
 * 1920 × 1080); the token lengths below are canvas px too.
 */
internal class Style(val th: Theme) {
    val s: Float = th.scale

    val margin: Float = th.margin / s
    val right: Float = CANVAS_W - margin
    val focusWidth: Float = th.focusWidth / s
    val buttonHeight: Float = th.buttonHeight / s
    val radius: Float = th.cardRadius / s
    /** Type scale (canvas px). */
    val caption: Float = th.caption / s
    val body: Float = th.body / s
    val displaySmall: Float = th.displaySmall / s

    val light: Int = th.light
    val ink: Int = th.ink
    val primary: Int = th.primary
    /** The rim: a light line with a dark outer edge. */
    val focusColor: Int = th.focusColor
    val focusOuter: Int = th.focusOuter

    /**
     * The minimal player (the design's `look.player`, [Theme.minimalPlayer]; Fokus, docs/designs.md → Fokus): a focused
     * control fills white with dark text instead of the rim, the surfaces are neutral black instead of the night blue;
     * the transport is centred and the title stands at the top.
     */
    val minimal: Boolean = th.minimalPlayer
    /** The shade's colour (rgb) at the top and the bottom. */
    val shadeRgb: Int = if (minimal) 0x000000 else 0x071329
    /** Panels on the picture (menu, next episode, „Schaust du noch?“). */
    val panel: Int = if (minimal) 0xEB141518.toInt() else PANEL
    /** The veil while paused and the pause badge. */
    val veil: Int = if (minimal) 0x59000000 else VEIL
    val badge: Int = if (minimal) 0x99000000.toInt() else BADGE

    fun px(v: Float): Float = v * s
    fun ipx(v: Float): Int = (v * s + 0.5f).toInt()

    /** A single-line label whose first baseline sits at [baseline] (canvas px) when placed at [x] in a FrameLayout. */
    fun text(ctx: Context, size: Float, face: Typeface, color: Int = light): TextView = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, px(size))
        typeface = face
        setTextColor(color)
        includeFontPadding = false
        isFocusable = false
        setSingleLine(true)
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    fun place(v: TextView, x: Float, baseline: Float, maxWidth: Float = CANVAS_W - 2 * margin, gravity: Int = Gravity.START) {
        val ascent = -v.paint.fontMetricsInt.ascent
        v.maxWidth = ipx(maxWidth)
        v.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or gravity).apply {
            if (gravity == Gravity.START) leftMargin = ipx(x) else rightMargin = ipx(CANVAS_W - x)
            topMargin = ipx(baseline) - ascent
        }
    }

    companion object {
        const val CANVAS_W = 1920f
        const val CANVAS_H = 1080f

        // The video template's own colours (render.py), not tokens of the design.
        const val DIM = 0xC8FFFFFF.toInt()
        /** "#ffffff55": the unplayed part of the progress bar. */
        const val TRACK = 0x55FFFFFF
        /** "#07142b66": the veil while paused. */
        const val VEIL = 0x6607142B
        /** "#17213b99": the pause badge. */
        const val BADGE = 0x9917213B.toInt()
        /** "#101d39cc": panels on dark pages (the music queue's surface). */
        const val PANEL = 0xCC101D39.toInt()
        /** "#ffffff33": a secondary pill on dark art. */
        const val SECONDARY = 0x33FFFFFF
        /** Fokus: a focused control's fill and its text. */
        const val LIT = 0xFFF2F3F5.toInt()
        const val LIT_INK = 0xFF0B0C0E.toInt()

        /** The design's tokens for the player. */
        fun of(ctx: Context) = Style(Theme.get(ctx))

        /** "HH:MM:SS" (the design's timecode with hours) into [out] (8 chars), no allocation. */
        fun timecode(ms: Long, out: CharArray) {
            val sec = (max(0L, ms) / 1000).toInt()
            val h = minOf(99, sec / 3600)
            val m = sec / 60 % 60
            val s = sec % 60
            out[0] = '0' + h / 10; out[1] = '0' + h % 10; out[2] = ':'
            out[3] = '0' + m / 10; out[4] = '0' + m % 10; out[5] = ':'
            out[6] = '0' + s / 10; out[7] = '0' + s % 10
        }
    }
}

/**
 * The design's "videoShade": dark at the top (breadcrumb) and the bottom (title, progress), clear between (23–55 % of
 * the height): two bands, so the clear middle is not filled. Recorded once.
 */
internal class ShadeView(ctx: Context, private val rgb: Int = 0x071329) : View(ctx) {
    private val topPaint = Paint()
    private val bottomPaint = Paint()
    private var topEnd = 0f
    private var bottomStart = 0f

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val c = rgb
        topEnd = h * 0.23f
        bottomStart = h * 0.55f
        topPaint.shader = LinearGradient(0f, 0f, 0f, topEnd, (199 shl 24) or c, c, Shader.TileMode.CLAMP)
        bottomPaint.shader = LinearGradient(0f, bottomStart, 0f, h.toFloat(), c, (230 shl 24) or c, Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        c.drawRect(0f, 0f, width.toFloat(), topEnd, topPaint)
        c.drawRect(0f, bottomStart, width.toFloat(), height.toFloat(), bottomPaint)
    }

    override fun hasOverlappingRendering() = false
}

/**
 * Elapsed time, the bar and the total (06-film), plus the knob and "Spulen" while scrubbing (37); the knob alone while
 * the row has the focus ([focus]: Left/Right seek). One view spanning the full width from canvas y 860 to 960, so a
 * tick damages only this strip. Text is drawn from char arrays: a tick allocates nothing.
 */
internal class ProgressRow(ctx: Context, private val st: Style) : View(ctx) {
    private var pos = 0L
    private var dur = 0L
    private var scrubbing = false
    private var focused = false

    /** The row has the focus (the control bar's Up): the knob shows with its rim. */
    fun focus(on: Boolean) {
        if (on == focused) return
        focused = on
        invalidate()
    }
    private val elapsed = CharArray(8)
    private val total = CharArray(8)
    private val label = t("player.scrub")
    private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = st.light; textSize = st.px(st.caption); typeface = Fonts.regular }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = st.light; textSize = st.px(st.body); typeface = Fonts.semibold; textAlign = Paint.Align.CENTER
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bar = RectF()
    private val totalWidth = timePaint.measureText("00:00:00")
    /** The skippable stretches (G1): start and end ms in pairs; [markLabel] above the [labelled] one ("" none). */
    private var marks = LongArray(0)
    private var markLabel = ""
    private var labelled = -1
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (st.light and 0x00FFFFFF) or 0x66000000 }
    /** Where the chapters start (ms; the first at 0 left out): a gap in the bar each, like Jellyfin's ticks. */
    private var chapters = LongArray(0)
    private val gapPaint = Paint().apply { color = 0xE6000000.toInt() }

    init {
        Style.timecode(0, elapsed)
        Style.timecode(0, total)
    }

    /** Scrubbing names the target's time above the knob instead of „Spulen“ (a preview shows above it, G3). */
    var timeLabel = false
        set(v) { if (v != field) { field = v; invalidate() } }

    /** The knob's x in this row (screen px) for the position shown. */
    fun knobX(): Float = st.px(245f) + st.px(1410f) * (if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f)

    /** The skippable stretches as start/end pairs; [label] above the one at [index] (-1: none). */
    fun marks(pairs: LongArray, index: Int, label: String) {
        if (pairs.contentEquals(marks) && index == labelled && label == markLabel) return
        marks = pairs
        labelled = index
        markLabel = label
        invalidate()
    }

    /** The chapters' starts in ms (an item without chapters: empty). */
    fun chapters(starts: LongArray) {
        val c = starts.filter { it > 0 }.toLongArray()
        if (c.contentEquals(chapters)) return
        chapters = c
        invalidate()
    }

    /** Position [posMs] of [durMs]; [scrub] shows the knob. Redraws only when the shown second or state changes. */
    fun set(posMs: Long, durMs: Long, scrub: Boolean) {
        if (posMs / 1000 == pos / 1000 && durMs / 1000 == dur / 1000 && scrub == scrubbing && (!scrub || posMs == pos)) return
        pos = posMs
        dur = durMs
        scrubbing = scrub
        Style.timecode(posMs, elapsed)
        Style.timecode(durMs, total)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val top = TOP
        c.drawText(elapsed, 0, 8, st.px(st.margin), st.px(945f - top), timePaint)
        c.drawText(total, 0, 8, st.px(st.right) - totalWidth, st.px(945f - top), timePaint)
        val x0 = st.px(245f)
        val w = st.px(1410f)
        val y = st.px(927f - top)
        val h = st.px(7f)
        val r = st.px(4f)
        val f = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
        fill.color = Style.TRACK
        bar.set(x0, y, x0 + w, y + h)
        c.drawRoundRect(bar, r, r, fill)
        if (dur > 0) for (i in 0 until marks.size / 2) {
            val a = x0 + w * (marks[2 * i].toFloat() / dur).coerceIn(0f, 1f)
            val b = x0 + w * (marks[2 * i + 1].toFloat() / dur).coerceIn(0f, 1f)
            bar.set(a, y - h / 2, b, y + h * 1.5f)
            c.drawRoundRect(bar, h, h, markPaint)
            if (i == labelled && markLabel.isNotEmpty() && !scrubbing) c.drawText(markLabel, (a + b) / 2, st.px(898f - top), labelPaint)
        }
        fill.color = st.light
        if (f > 0f) {
            bar.set(x0, y, x0 + w * f, y + h)
            c.drawRoundRect(bar, r, r, fill)
        }
        if (dur > 0) {
            val g = st.px(3f)
            for (ms in chapters) {
                if (ms >= dur) continue
                val x = x0 + w * (ms.toFloat() / dur)
                c.drawRect(x - g / 2, y - 1, x + g / 2, y + h + 1, gapPaint)
            }
        }
        if (scrubbing || focused) {
            val cx = x0 + w * f
            val cy = y + h / 2
            val kr = st.px(13f)
            ring.color = st.focusOuter
            ring.strokeWidth = st.px(st.focusWidth + 4)
            c.drawCircle(cx, cy, kr, ring)
            c.drawCircle(cx, cy, kr, fill)
            ring.color = st.focusColor
            ring.strokeWidth = st.px(st.focusWidth)
            c.drawCircle(cx, cy, kr, ring)
            if (scrubbing) {
                if (timeLabel) c.drawText(elapsed, 0, 8, cx, st.px(885f - top), labelPaint)
                else c.drawText(label, cx, st.px(885f - top), labelPaint)
            }
        }
    }

    override fun hasOverlappingRendering() = false

    companion object {
        /** Canvas y of this strip; its height is [HEIGHT]. */
        const val TOP = 860f
        const val HEIGHT = 110f
    }
}

/**
 * Subtitles: white text with a dark outline (readable on any picture), centred, at most three lines, bottom-aligned
 * in a fixed box. A new cue only re-records this view; the text layout is built once per cue. While no subtitle is on
 * it is GONE ([off]): then nothing of the window covers the video, so the display need not compose the UI layer
 * during playback (the window's transparent region follows on layout, which GONE triggers and INVISIBLE would not).
 * Between two cues of a subtitle that is on it stays: no layout pass per cue.
 */
internal class SubtitleView(ctx: Context, private val st: Style) : View(ctx) {
    private val fill = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = st.light; textSize = st.px(44f); typeface = Fonts.medium
    }
    private val outline = android.text.TextPaint(fill).apply {
        style = Paint.Style.STROKE; strokeWidth = st.px(7f); strokeJoin = Paint.Join.ROUND; color = 0xF0000000.toInt()
    }
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BOX }
    private var text = ""
    private var status = false
    private var fillLayout: android.text.StaticLayout? = null
    private var outlineLayout: android.text.StaticLayout? = null
    /** The look ([SubtitleStyle.background]): "none" = the outline, "shadow", "box" (a translucent box per line). */
    private var background = "none"
    /** The boxes of the cue's lines (left, top, right, bottom each), made with its layout. */
    private var boxes = FloatArray(0)
    private val box = RectF()

    val lineHeight: Int get() = fill.getFontMetricsInt(null)

    init { visibility = GONE }

    /** The menu's look: text size and background; the box keeps room for three lines of the new size. */
    fun style(s: SubtitleStyle) {
        val size = st.px(s.textPx)
        if (size == fill.textSize && s.background == background) return
        background = s.background
        fill.textSize = size
        outline.textSize = size
        outline.strokeWidth = size * 7f / 44f
        // A tight, dark shadow: it must carry white text on a white picture too.
        if (background == "shadow") fill.setShadowLayer(size * 0.1f, 0f, size * 0.05f, 0xFF000000.toInt()) else fill.clearShadowLayer()
        fillLayout = null
        outlineLayout = null
        layoutParams?.let { lp -> lp.height = lineHeight * 3 + st.ipx(12f); layoutParams = lp }
        invalidate()
    }

    /** Shows [cue] ("" between cues); [status] = a note about the subtitles themselves ("Untertitel werden geladen …"), dimmer. */
    fun set(cue: String, status: Boolean = false) {
        if (visibility != VISIBLE) visibility = VISIBLE
        if (cue == text && status == this.status) return
        text = cue
        this.status = status
        fill.color = if (status) Style.DIM else st.light
        fillLayout = null
        outlineLayout = null
        invalidate()
    }

    /** No subtitle is on: the line goes away. */
    fun off() {
        text = ""
        status = false
        fillLayout = null
        outlineLayout = null
        if (visibility != GONE) visibility = GONE
    }

    private fun layout(p: android.text.TextPaint) = android.text.StaticLayout.Builder.obtain(text, 0, text.length, p, width)
        .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).setMaxLines(3)
        .setEllipsize(android.text.TextUtils.TruncateAt.END).setIncludePad(false).build()

    override fun onDraw(c: Canvas) {
        if (text.isEmpty() || width == 0) return
        val f = fillLayout ?: layout(fill).also { fillLayout = it; boxes = if (background == "box") boxesOf(it) else FloatArray(0) }
        c.save()
        c.translate(0f, (height - f.height).toFloat())
        if (background == "box") {
            val r = st.px(8f)
            for (i in 0 until boxes.size / 4) {
                box.set(boxes[i * 4], boxes[i * 4 + 1], boxes[i * 4 + 2], boxes[i * 4 + 3])
                if (box.width() > 0f) c.drawRoundRect(box, r, r, boxPaint)
            }
        } else if (background == "none") {
            (outlineLayout ?: layout(outline).also { outlineLayout = it }).draw(c)
        }
        f.draw(c)
        c.restore()
    }

    /** One box per line around its text (padded), made once per cue. */
    private fun boxesOf(l: android.text.StaticLayout): FloatArray {
        val padX = st.px(14f)
        val padY = st.px(2f)
        val out = FloatArray(l.lineCount * 4)
        for (i in 0 until l.lineCount) {
            if (l.getLineEnd(i) - l.getLineStart(i) <= 0 || l.getLineWidth(i) <= 0f) continue
            out[i * 4] = l.getLineLeft(i) - padX
            out[i * 4 + 1] = l.getLineTop(i) - padY
            out[i * 4 + 2] = l.getLineRight(i) + padX
            out[i * 4 + 3] = l.getLineBottom(i) + padY
        }
        return out
    }

    override fun hasOverlappingRendering() = false

    private companion object {
        /** The translucent box behind each line ("Halbtransparent"). */
        const val BOX = 0xB3000000.toInt()
    }
}

/** The veil, the round badge with "Ⅱ" and "Pausiert" (36-film-pausiert). Full screen, recorded once. */
internal class PauseBadge(ctx: Context, private val st: Style) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = st.light; textSize = st.px(st.body); typeface = Fonts.semibold; textAlign = Paint.Align.CENTER
    }
    private val text = t("player.paused")
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        c.drawColor(st.veil)
        paint.color = st.badge
        c.drawCircle(st.px(960f), st.px(506f), st.px(66f), paint)
        paint.color = st.light
        val bw = st.px(11f)
        val bh = st.px(40f)
        val gap = st.px(11f)
        val cy = st.px(506f)
        val cx = st.px(960f)
        r.set(cx - gap / 2 - bw, cy - bh / 2, cx - gap / 2, cy + bh / 2)
        c.drawRoundRect(r, st.px(2f), st.px(2f), paint)
        r.set(cx + gap / 2, cy - bh / 2, cx + gap / 2 + bw, cy + bh / 2)
        c.drawRoundRect(r, st.px(2f), st.px(2f), paint)
        c.drawText(text, cx, st.px(620f), textPaint)
    }

    override fun hasOverlappingRendering() = false
}

/**
 * Buffering: an arc drawn once and turned through its RenderNode rotation (no redraw per frame). Runs only while
 * visible.
 */
internal class Spinner(ctx: Context, st: Style) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = st.px(5f); color = st.light; strokeCap = Paint.Cap.ROUND
    }
    private val track = Paint(paint).apply { color = 0x33FFFFFF }
    private val oval = RectF()
    private val spin = ObjectAnimator.ofFloat(this, View.ROTATION, 0f, 360f).apply {
        duration = 900; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val inset = paint.strokeWidth
        oval.set(inset, inset, w - inset, h - inset)
    }

    override fun onDraw(c: Canvas) {
        c.drawOval(oval, track)
        c.drawArc(oval, -90f, 100f, false, paint)
    }

    fun show(on: Boolean) {
        if (on == (visibility == VISIBLE)) return
        visibility = if (on) VISIBLE else GONE
        if (on) spin.start() else spin.cancel()
    }
}

/**
 * A pill of the design (`button()` in render.py): 64 px high, 32 px padding, primary = light fill with ink text,
 * secondary = "#ffffff33" with light text; focus = 4 px light rim with a dark outer edge, drawn inside the view's
 * bounds (4 px pad on every side). [ring] shows the rim without real focus (the one action OK triggers while the
 * video plays). As a list row ([checked] not null) it is transparent with a check mark for the selected entry.
 * On the dark video the rim's dark edge disappears and its light line vanishes in the light primary fill, so an
 * idle pill is drawn a little dimmer (as the pages' `TextButton` on a dark picture): the focused one stands out.
 */
internal class Pill(ctx: Context, private val st: Style, text: String, private val primary: Boolean) : View(ctx) {
    var text: String = text
        set(v) { if (v != field) { field = v; requestLayout(); invalidate() } }
    var ring = false
        set(v) { if (v != field) { field = v; invalidate() } }
    /** Row mode: null = a button; true/false = a selectable row with (or without) its check mark. */
    var checked: Boolean? = null
        set(v) { if (v != field) { field = v; invalidate() } }
    /** Fixed width in canvas px (rows); 0 = as wide as the text. */
    var fixedWidth = 0f
    var onClick: (() -> Unit)? = null

    private val pad = st.px(st.focusWidth)
    private val h = st.px(st.buttonHeight)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = st.px(st.body); typeface = Fonts.semibold }
    /** The label fitted to its room once per text and width; the baseline below the centre (fixed size: read once). */
    private val fitted = ch.pburkhalter.navitv.ui.kit.Fitted(textPaint)
    private val baseOffset = textPaint.fontMetrics.let { -(it.ascent + it.descent) / 2 }
    private val r = RectF()

    init {
        isFocusable = true
        isClickable = true
        setOnClickListener { onClick?.invoke() }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = if (fixedWidth > 0) st.px(fixedWidth) else max(st.px(160f), textPaint.measureText(text) + st.px(64f) + checkSpace())
        setMeasuredDimension((w + 2 * pad).toInt(), (h + 2 * pad).toInt())
    }

    private fun checkSpace() = if (checked != null) st.px(40f) else 0f

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val focus = isFocused || ring
        r.set(pad, pad, width - pad, height - pad)
        val rad = r.height() / 2
        if (st.minimal) return drawMinimal(c, focus, rad)
        if (focus) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = st.px(st.focusWidth + 4)
            paint.color = st.focusOuter
            c.drawRoundRect(r, rad, rad, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = when {
            primary -> st.primary
            checked != null -> if (focus) 0x29FFFFFF else 0
            else -> Style.SECONDARY
        }
        if (paint.color != 0) {
            if (!focus) paint.alpha = paint.alpha * 3 / 4
            c.drawRoundRect(r, rad, rad, paint)
        }
        if (focus) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = st.px(st.focusWidth)
            paint.color = st.focusColor
            c.drawRoundRect(r, rad, rad, paint)
        }
        textPaint.color = if (primary) st.ink else st.light
        val baseline = r.centerY() + baseOffset
        var x = r.left + st.px(32f)
        if (checked == true) c.drawText("✓", r.left + st.px(26f), baseline, textPaint)
        if (checked != null) x = r.left + st.px(64f)
        c.drawText(fitted.of(text, r.right - st.px(24f) - x), x, baseline, textPaint)
    }

    /** Fokus: calm when idle, white with dark text when focused (or taken by OK), no rim. */
    private fun drawMinimal(c: Canvas, focus: Boolean, rad: Float) {
        paint.style = Paint.Style.FILL
        paint.color = if (focus) Style.LIT else if (checked != null) 0 else Style.SECONDARY
        if (paint.color != 0) c.drawRoundRect(r, rad, rad, paint)
        textPaint.color = if (focus) Style.LIT_INK else st.light
        val baseline = r.centerY() + baseOffset
        var x = r.left + st.px(32f)
        if (checked == true) c.drawText("✓", r.left + st.px(26f), baseline, textPaint)
        if (checked != null) x = r.left + st.px(64f)
        c.drawText(fitted.of(text, r.right - st.px(24f) - x), x, baseline, textPaint)
    }
}

/**
 * „⏭ Abspann überspringen“ (owner 2026-11-29, G1, drafts g1-ueberspringen and g1-automatisch): the light pill with the
 * skip glyph; counting down ([count] > 0, „Automatisch“) the passed part of the pill lies under a darker veil ([passed]
 * 0..1, in whole seconds) and the seconds left stand at its right end. The ring shows that OK takes it.
 */
internal class SkipPill(ctx: Context, private val st: Style) : View(ctx) {
    var text: String = ""
        set(v) { if (v != field) { field = v; contentDescription = v; requestLayout(); invalidate() } }
    var ring = false
        set(v) { if (v != field) { field = v; invalidate() } }
    /** Seconds left of the countdown; 0 = none. */
    var count = 0
        set(v) { if (v != field) { field = v; requestLayout(); invalidate() } }
    /** The part of the countdown that passed (0..1). */
    var passed = 0f
        set(v) { if (v != field) { field = v; invalidate() } }

    private val pad = st.px(st.focusWidth)
    private val h = st.px(st.buttonHeight)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val veil = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x2E101D39 }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = st.px(st.body); typeface = Fonts.semibold; color = st.ink }
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = st.px(2.5f); strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND; color = st.ink
    }
    private val baseOffset = textPaint.fontMetrics.let { -(it.ascent + it.descent) / 2 }
    private val path = android.graphics.Path()
    private val r = RectF()
    private val clip = android.graphics.Path()
    private val digits = CharArray(2)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = st.px(64f + 32f) + textPaint.measureText(text) + if (count > 0) st.px(56f) else 0f
        setMeasuredDimension((w + 2 * pad).toInt(), (h + 2 * pad).toInt())
    }

    override fun onSizeChanged(w: Int, hh: Int, oldw: Int, oldh: Int) {
        r.set(pad, pad, w - pad, hh - pad)
        clip.rewind()
        clip.addRoundRect(r, r.height() / 2, r.height() / 2, android.graphics.Path.Direction.CW)
        // ▷| : a triangle and a bar, 22 px, centred at 40 px from the left.
        val cx = r.left + st.px(36f)
        val cy = r.centerY()
        val s = st.px(11f)
        path.rewind()
        path.moveTo(cx - s * 0.8f, cy - s)
        path.lineTo(cx + s * 0.6f, cy)
        path.lineTo(cx - s * 0.8f, cy + s)
        path.close()
        path.moveTo(cx + s * 0.95f, cy - s)
        path.lineTo(cx + s * 0.95f, cy + s)
    }

    override fun onDraw(c: Canvas) {
        val rad = r.height() / 2
        if (ring) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = st.px(st.focusWidth + 4)
            paint.color = st.focusOuter
            c.drawRoundRect(r, rad, rad, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = st.primary
        c.drawRoundRect(r, rad, rad, paint)
        if (count > 0 && passed > 0f) {
            c.save()
            c.clipPath(clip)
            c.drawRect(r.left, r.top, r.left + r.width() * passed.coerceIn(0f, 1f), r.bottom, veil)
            c.restore()
        }
        if (ring) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = st.px(st.focusWidth)
            paint.color = st.focusColor
            c.drawRoundRect(r, rad, rad, paint)
        }
        c.drawPath(path, glyph)
        val base = r.centerY() + baseOffset
        c.drawText(text, r.left + st.px(64f), base, textPaint)
        if (count > 0) {
            val n = count.coerceIn(0, 99)
            val len = if (n >= 10) { digits[0] = '0' + n / 10; digits[1] = '0' + n % 10; 2 } else { digits[0] = '0' + n; 1 }
            c.drawText(digits, 0, len, r.right - st.px(36f) - textPaint.measureText(digits, 0, len) / 2, base, textPaint)
        }
    }

    override fun hasOverlappingRendering() = false
}
