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
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme

/*
 * The pieces of the overview views (docs/design.md → Overview views; design renderings 01–05): the toolbar's pills,
 * the poster and list cells, the compact view's info line and A–Z bar, the „Darstellung“ panel's tiles, rows and chips.
 * Each draws itself (no layout inside), keeps what it measures, and allocates nothing while drawing.
 */

/** The design's line icons (24-unit outlines, 2 units wide, round ends), added to a [Path] at a size and place. */
internal object Glyphs {
    const val WIDE = 0
    const val POSTER = 1
    const val LIST = 2
    const val COMPACT = 3
    const val SORT = 4
    const val FILTER = 5
    const val STAR = 6
    const val CHECK = 7
    // Ansehen's actions (owner 2026-11-29, drafts c1/c2/d1: the header tools' clean lines).
    const val PLAY = 8
    const val START = 9
    const val REMOVE = 10
    const val CHEVRON = 11
    const val DOWN = 12
    const val UP = 13
    const val BOOKMARK = 14
    const val TRAILER = 15
    const val SHUFFLE = 16
    const val CALENDAR = 17
    const val TICK = 18
    const val RING = 19
    const val UPDOWN = 20
    const val STACK = 21
    // Requests (owner 2026-11-29, H2, drafts s1–s4).
    const val PLUS = 22
    const val WARN = 23
    /** A circle whose left half [addFill] fills (◐ „Teilweise verfügbar“). */
    const val HALF = 24
    const val CLOCK = 25
    const val DOWNLOAD = 26
    const val SEARCH = 27
    const val PHONE = 28
    // Musik (owner 2026-11-29, variant A + C + D).
    const val PREVIOUS = 29
    const val NEXT = 30
    const val PAUSE = 31
    /** ⛶ „Player öffnen“: two diagonal arrows apart. */
    const val EXPAND = 32
    const val SPEAKER = 33
    const val PEOPLE = 34
    const val WIFI = 35
    /** ≡ with dots: a container's tracks („Album öffnen“). */
    const val LINES = 36
    const val MINUS = 37

    /** The icon of a view (in the order of [LibraryView.Look]). */
    fun of(look: LibraryView.Look): Int = look.ordinal

    /** Adds [kind] scaled to [size] px with its box's top left at [x], [y]. */
    fun add(out: Path, kind: Int, x: Float, y: Float, size: Float) {
        val s = size / 24f
        fun rr(l: Float, t: Float, w: Float, h: Float, r: Float) =
            out.addRoundRect(x + l * s, y + t * s, x + (l + w) * s, y + (t + h) * s, r * s, r * s, Path.Direction.CW)
        fun poly(vararg p: Float) {
            out.moveTo(x + p[0] * s, y + p[1] * s)
            var i = 2
            while (i < p.size) { out.lineTo(x + p[i] * s, y + p[i + 1] * s); i += 2 }
        }
        fun curve(vararg p: Float) = out.curveTo24(x, y, s, *p)
        when (kind) {
            WIDE -> { rr(2.5f, 4.5f, 8.5f, 6.2f, 1.4f); rr(13f, 4.5f, 8.5f, 6.2f, 1.4f); rr(2.5f, 13.3f, 8.5f, 6.2f, 1.4f); rr(13f, 13.3f, 8.5f, 6.2f, 1.4f) }
            POSTER -> { rr(2.2f, 3.5f, 5.4f, 17f, 1.3f); rr(9.3f, 3.5f, 5.4f, 17f, 1.3f); rr(16.4f, 3.5f, 5.4f, 17f, 1.3f) }
            LIST -> {
                rr(2.5f, 4f, 5f, 4f, 1f); rr(2.5f, 10f, 5f, 4f, 1f); rr(2.5f, 16f, 5f, 4f, 1f)
                poly(11f, 6f, 21.5f, 6f); poly(11f, 12f, 21.5f, 12f); poly(11f, 18f, 21.5f, 18f)
            }
            COMPACT -> for (ty in floatArrayOf(3.5f, 13.1f)) for (tx in floatArrayOf(2.5f, 7.8f, 13.1f, 18.4f)) rr(tx, ty, 4f, 7.4f, 0.9f)
            SORT -> { poly(7f, 20f, 7f, 4f); poly(3.5f, 7.5f, 7f, 4f, 10.5f, 7.5f); poly(17f, 4f, 17f, 20f); poly(13.5f, 16.5f, 17f, 20f, 20.5f, 16.5f) }
            FILTER -> { poly(3f, 6f, 21f, 6f); poly(6.5f, 12f, 17.5f, 12f); poly(10f, 18f, 14f, 18f) }
            STAR -> { poly(12f, 3.2f, 14.7f, 8.7f, 20.7f, 9.6f, 16.35f, 13.85f, 17.35f, 19.85f, 12f, 17f, 6.65f, 19.85f, 7.65f, 13.85f, 3.3f, 9.6f, 9.3f, 8.7f); out.close() }
            CHECK -> poly(5f, 12.5f, 9.5f, 17f, 19f, 7.5f)
            PLAY -> { poly(6f, 3f, 20f, 12f, 6f, 21f); out.close() }
            START -> { poly(4f, 4f, 4f, 20f); poly(20f, 4f, 9f, 12f, 20f, 20f); out.close() }
            REMOVE -> { poly(5f, 5f, 19f, 19f); poly(19f, 5f, 5f, 19f) }
            CHEVRON -> poly(8.5f, 4f, 16.5f, 12f, 8.5f, 20f)
            DOWN -> poly(5f, 8.5f, 12f, 15.5f, 19f, 8.5f)
            UP -> poly(5f, 15.5f, 12f, 8.5f, 19f, 15.5f)
            BOOKMARK -> { poly(5.5f, 2f, 18.5f, 2f, 18.5f, 22f, 12f, 16.5f, 5.5f, 22f); out.close() }
            TRAILER -> {
                poly(2f, 3.5f, 22f, 3.5f, 22f, 20.5f, 2f, 20.5f); out.close()
                poly(6.5f, 3.5f, 6.5f, 20.5f); poly(17.5f, 3.5f, 17.5f, 20.5f)
                poly(2f, 9f, 6.5f, 9f); poly(2f, 15f, 6.5f, 15f); poly(17.5f, 9f, 22f, 9f); poly(17.5f, 15f, 22f, 15f)
            }
            SHUFFLE -> {
                poly(2f, 6f, 5.5f, 6f); curve(11f, 6f, 13f, 18f, 18.5f, 18f); out.lineTo(x + 22f * s, y + 18f * s)
                poly(2f, 18f, 5.5f, 18f); curve(11f, 18f, 13f, 6f, 18.5f, 6f); out.lineTo(x + 22f * s, y + 6f * s)
                poly(18.5f, 2.5f, 22f, 6f, 18.5f, 9.5f); poly(18.5f, 14.5f, 22f, 18f, 18.5f, 21.5f)
            }
            CALENDAR -> {
                poly(3f, 5.5f, 21f, 5.5f, 21f, 21f, 3f, 21f); out.close()
                poly(3f, 10.5f, 21f, 10.5f); poly(7.5f, 2.5f, 7.5f, 7.5f); poly(16.5f, 2.5f, 16.5f, 7.5f)
            }
            TICK -> poly(3.5f, 12.5f, 9.5f, 18.5f, 21f, 5f)
            RING -> out.addCircle(x + 12f * s, y + 12f * s, 9.5f * s, Path.Direction.CW)
            UPDOWN -> { poly(6.5f, 9f, 12f, 3.5f, 17.5f, 9f); poly(6.5f, 15f, 12f, 20.5f, 17.5f, 15f) }
            STACK -> { poly(2.5f, 7.5f, 16.5f, 7.5f, 16.5f, 20.5f, 2.5f, 20.5f); out.close(); poly(7f, 3f, 21.5f, 3f, 21.5f, 16.5f) }
            PLUS -> { poly(12f, 4.5f, 12f, 19.5f); poly(4.5f, 12f, 19.5f, 12f) }
            WARN -> {
                poly(12f, 3f, 22f, 20.5f, 2f, 20.5f); out.close()
                poly(12f, 9.5f, 12f, 14f); out.addCircle(x + 12f * s, y + 17.2f * s, 0.4f * s, Path.Direction.CW)
            }
            HALF -> out.addCircle(x + 12f * s, y + 12f * s, 9f * s, Path.Direction.CW)
            CLOCK -> { out.addCircle(x + 12f * s, y + 12f * s, 9.5f * s, Path.Direction.CW); poly(12f, 6.5f, 12f, 12f, 15.5f, 14.5f) }
            DOWNLOAD -> { poly(12f, 3f, 12f, 15f); poly(6.5f, 10f, 12f, 15.5f, 17.5f, 10f); poly(4f, 20.5f, 20f, 20.5f) }
            SEARCH -> { out.addCircle(x + 10.5f * s, y + 10.5f * s, 6.5f * s, Path.Direction.CW); poly(15.5f, 15.5f, 20.5f, 20.5f) }
            PHONE -> { rr(6f, 2.5f, 12f, 19f, 2.5f); poly(10.5f, 18f, 13.5f, 18f) }
            PREVIOUS -> { poly(5f, 5f, 5f, 19f); poly(19f, 5f, 9f, 12f, 19f, 19f); out.close() }
            NEXT -> { poly(19f, 5f, 19f, 19f); poly(5f, 5f, 15f, 12f, 5f, 19f); out.close() }
            PAUSE -> { poly(8f, 5f, 8f, 19f); poly(16f, 5f, 16f, 19f) }
            EXPAND -> { poly(14f, 3.5f, 20.5f, 3.5f, 20.5f, 10f); poly(20.5f, 3.5f, 14f, 10f); poly(10f, 20.5f, 3.5f, 20.5f, 3.5f, 14f); poly(3.5f, 20.5f, 10f, 14f) }
            SPEAKER -> {
                poly(3.5f, 9f, 7.5f, 9f, 12.5f, 4.5f, 12.5f, 19.5f, 7.5f, 15f, 3.5f, 15f); out.close()
                out.addArc(x + 9f * s, y + 8f * s, x + 17f * s, y + 16f * s, -50f, 100f)
                out.addArc(x + 8f * s, y + 4.5f * s, x + 21f * s, y + 19.5f * s, -50f, 100f)
            }
            PEOPLE -> {
                out.addCircle(x + 9f * s, y + 8f * s, 3.5f * s, Path.Direction.CW)
                poly(2.5f, 20f); curve(2.5f, 15.5f, 5.5f, 13.5f, 9f, 13.5f); curve(12.5f, 13.5f, 15.5f, 15.5f, 15.5f, 20f)
                out.addArc(x + 13.5f * s, y + 4.5f * s, x + 20.5f * s, y + 11.5f * s, -100f, 200f)
                poly(17f, 13.6f); curve(19.8f, 14.2f, 21.5f, 16.2f, 21.5f, 20f)
            }
            WIFI -> {
                out.addArc(x + 2f * s, y + 5f * s, x + 22f * s, y + 25f * s, -135f, 90f)
                out.addArc(x + 5.5f * s, y + 8.5f * s, x + 18.5f * s, y + 21.5f * s, -135f, 90f)
                out.addArc(x + 9f * s, y + 12f * s, x + 15f * s, y + 18f * s, -135f, 90f)
                out.addCircle(x + 12f * s, y + 19.5f * s, 0.6f * s, Path.Direction.CW)
            }
            MINUS -> poly(5f, 12f, 19f, 12f)
            LINES -> {
                for (ly in floatArrayOf(6f, 12f, 18f)) { out.addCircle(x + 4f * s, y + ly * s, 0.5f * s, Path.Direction.CW); poly(8.5f, ly, 20.5f, ly) }
            }
        }
    }

    /** The filled part of [kind] (only [HALF]: its left half), for a paint that fills; nothing for the others. */
    fun addFill(out: Path, kind: Int, x: Float, y: Float, size: Float) {
        if (kind != HALF) return
        val s = size / 24f
        out.arcTo(x + 3f * s, y + 3f * s, x + 21f * s, y + 21f * s, 90f, 180f, true)
        out.close()
    }

    /** One cubic from the path's current point (24-unit coordinates, see [add]). */
    private fun Path.curveTo24(x: Float, y: Float, s: Float, vararg p: Float) =
        cubicTo(x + p[0] * s, y + p[1] * s, x + p[2] * s, y + p[3] * s, x + p[4] * s, y + p[5] * s)

    /** The paint for icons of [size] px: the design's 2-unit stroke; [fill] for the star. */
    fun paint(size: Float, color: Int, fill: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = if (fill) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        strokeWidth = 2f * size / 24f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = color
    }
}

/** [color] at [alpha] (0..255). */
internal fun withAlpha(color: Int, alpha: Int): Int = (color and 0xFFFFFF) or (alpha shl 24)

/**
 * A pill of the overview's toolbar (design 01): a view's segment ([segment]: its icon centred, the light fill when
 * [chosen]; the group's calm pill lies under the four), or the sort and filter pill (the calm pill, its icon, [label]
 * and an optional bold [value] after " · ": „Filter · Ungesehen“).
 */
@SuppressLint("ViewConstructor")
class ToolPill(ctx: Context, th: Theme, private val icon: Int, private val segment: Boolean) : FocusItem(ctx, th, seam = true) {
    var label = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var value = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var chosen = false
        set(v) { if (v == field) return; field = v; invalidate() }
    private val light = fillPaint(th.primary)
    private val calm = fillPaint(th.calm)
    private val text = textPaint(th.caption, th.ink)
    private val bold = textPaint(th.caption, th.ink, 600)
    private val iconSize = th.px(if (segment) 24f else 22f)
    private val stroke = Glyphs.paint(iconSize, th.ink)
    private val glyph = Path()

    init {
        fairyX = 0.9f; fairyY = 0f; fairyScale = 0.34f
    }

    override fun sized() {
        radius = box.height() / 2
        glyph.reset()
        val x = if (segment) box.centerX() - iconSize / 2 else box.left + th.px(18f)
        Glyphs.add(glyph, icon, x, box.centerY() - iconSize / 2, iconSize)
    }

    /** The pill's width (design: 18 in, the icon, 10, the text, 22 out). */
    fun widthFor(): Float = th.px(18f + 22f + 10f + 22f) + text.measureText(label) +
        (if (value.isEmpty()) 0f else text.measureText(SEP) + bold.measureText(value))

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        if (!segment) canvas.drawRoundRect(r, radius, radius, calm) else if (chosen) canvas.drawRoundRect(r, radius, radius, light)
        canvas.drawPath(glyph, stroke)
        if (segment) return
        val base = r.centerY() + text.textSize * 0.36f
        var x = r.left + th.px(18f + 22f + 10f)
        canvas.drawText(label, x, base, text)
        if (value.isEmpty()) return
        x += text.measureText(label)
        canvas.drawText(SEP, x, base, text)
        canvas.drawText(value, x + text.measureText(SEP), base, bold)
    }

    companion object {
        const val SEP = " · "
    }
}

/** What a poster or a list row says about a title's state (design 02–04). */
internal enum class Mark { NONE, WATCHED, NEW, COUNT }

/** The badge of [item] at [now]: watched ✓, „Neu“, a started series' episodes left, or none. */
internal fun markOf(item: MediaItem, now: Long): Mark = when {
    item.played -> Mark.WATCHED
    LibraryView.isNew(item, now) -> Mark.NEW
    item.kind == MediaKind.SERIES && LibraryView.started(item) -> Mark.COUNT
    else -> Mark.NONE
}

/**
 * A poster (design 02; [compact]: 04): the 2:3 picture with rounded corners (the focus rim around it alone), a badge at
 * its top right (episodes left, „Neu“, ✓ watched; compact: a dot for new), the progress along its bottom, and under it
 * the title and the line ("2021 · 3 Staffeln"; not in compact). Without a picture the design's placeholder with the
 * title.
 */
@SuppressLint("ViewConstructor")
class PosterCard(ctx: Context, th: Theme, private val compact: Boolean) : FocusItem(ctx, th) {
    var image: Bitmap? = null
        set(v) { if (v === field) return; field = v; invalidate() }
    private var title = ""
    private var line = ""
    private var progress = -1f
    private var mark = Mark.NONE
    private var count = ""
    private val picture = RectF()
    private val round = RoundImage()
    private val placeholder = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val onPicture = Fitted(textPaint(th.body, th.light, 600, Paint.Align.CENTER))
    private val titleFit = Fitted(textPaint(th.body, th.ink, 600))
    private val lineFit = Fitted(textPaint(th.caption, th.muted))
    private val badge = fillPaint(th.primary)
    private val badgeText = textPaint(th.caption, th.ink, 700, Paint.Align.CENTER)
    private val dark = fillPaint(withAlpha(th.ink, 0xD9))
    private val check = Glyphs.paint(th.px(20f), th.light)
    private val checkPath = Path()
    private val ring = fillPaint(withAlpha(th.ink, 0xB3))
    private val track = fillPaint(th.calm)
    private val bar = fillPaint(th.light)
    private val pill = RectF()

    init {
        radius = if (compact) th.px(16f) else th.cardRadius
        fairyX = 0.92f; fairyY = 0.02f; fairyScale = if (compact) 0.4f else 0.46f
    }

    /** Shows [item] (null: not loaded yet) at [now] (for „Neu“). */
    fun bind(item: MediaItem?, now: Long) {
        val t = item?.let { it.seriesName ?: it.title }.orEmpty()
        val l = item?.let { MediaText.posterLine(it) }.orEmpty()
        val m = item?.let { markOf(it, now) } ?: Mark.NONE
        val p = if (item != null && LibraryView.started(item)) item.progress else -1f
        val c = if (m == Mark.COUNT) item?.unplayedCount?.toString().orEmpty() else ""
        if (t == title && l == line && m == mark && p == progress && c == count) return
        title = t; line = l; mark = m; progress = p; count = c
        contentDescription = t
        invalidate()
    }

    override fun sized() {
        picture.set(box.left, box.top, box.right, box.top + box.width() * 1.5f)
        placeholder.shader = LinearGradient(picture.left, picture.top, picture.right, picture.bottom, th.placeholderTop, th.placeholderBottom, Shader.TileMode.CLAMP)
        // Under the progress only: the bar stays readable on a light poster.
        val band = th.px(56f)
        shade.shader = LinearGradient(0f, picture.bottom - band, 0f, picture.bottom, 0, withAlpha(th.shadeBottom, 0x80), Shader.TileMode.CLAMP)
        checkPath.reset()
        val s = th.px(34f)
        Glyphs.add(checkPath, Glyphs.CHECK, picture.right - th.px(12f) - s / 2 - th.px(10f), picture.top + th.px(12f) + s / 2 - th.px(10f), th.px(20f))
    }

    override fun onDraw(canvas: Canvas) {
        // The rim goes around the picture only (the lines under it stay as they are).
        val f = isFocused
        round.drawOr(canvas, image, picture, radius, placeholder)
        if (f) rimOuter(canvas, picture, radius)
        drawOver(canvas, box, f)
        if (f) rimInner(canvas, picture, radius)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        val p = picture
        if (image == null && title.isNotEmpty()) {
            val tp = onPicture.paint
            canvas.drawText(onPicture.of(title, p.width() - th.px(24f)), p.centerX(), p.centerY() + tp.textSize * 0.36f, tp)
        }
        if (progress >= 0f) {
            // The band's rounded top corners do not show: the shade is clear there.
            canvas.drawRoundRect(p.left, p.bottom - th.px(56f), p.right, p.bottom, radius, radius, shade)
            val l = p.left + th.px(12f)
            val rr = p.right - th.px(12f)
            val y = p.bottom - th.px(12f)
            val h = th.px(6f)
            canvas.drawRoundRect(l, y - h, rr, y, h / 2, h / 2, track)
            canvas.drawRoundRect(l, y - h, l + (rr - l) * progress.coerceIn(0f, 1f), y, h / 2, h / 2, bar)
        }
        drawMark(canvas, p)
        if (compact) return
        canvas.drawText(titleFit.of(title, p.width()), p.left, p.bottom + th.px(36f), titleFit.paint)
        canvas.drawText(lineFit.of(line, p.width()), p.left, p.bottom + th.px(66f), lineFit.paint)
    }

    /** Top right, 12 px in (design: 34 px pills; compact: a 16 px dot 10 px in). */
    private fun drawMark(canvas: Canvas, p: RectF) {
        if (compact) {
            if (mark != Mark.NEW) return
            val cx = p.right - th.px(18f)
            val cy = p.top + th.px(18f)
            canvas.drawCircle(cx, cy, th.px(10.5f), ring)
            canvas.drawCircle(cx, cy, th.px(8f), badge)
            return
        }
        val s = th.px(34f)
        val top = p.top + th.px(12f)
        val right = p.right - th.px(12f)
        when (mark) {
            Mark.NONE -> return
            Mark.WATCHED -> {
                canvas.drawCircle(right - s / 2, top + s / 2, s / 2, dark)
                canvas.drawPath(checkPath, check)
            }
            Mark.NEW, Mark.COUNT -> {
                val label = if (mark == Mark.NEW) NEW else count
                val w = maxOf(s, badgeText.measureText(label) + th.px(20f))
                pill.set(right - w, top, right, top + s)
                canvas.drawRoundRect(pill, s / 2, s / 2, badge)
                canvas.drawText(label, pill.centerX(), pill.centerY() + badgeText.textSize * 0.36f, badgeText)
            }
        }
    }

    companion object {
        /** „Neu“ (read once per process: texts do not switch live). */
        private val NEW: String by lazy { t("badge.new") }
    }
}

/**
 * A row of the list view (design 03): the thumbnail, the title, genre, year, length, ★ rating, the state (progress and
 * „noch 47 min“, „Neu“, ✓ Gesehen) and ★ for a favourite, in the design's columns (from the row's left: 588, 848, 968,
 * 1158, 1288); the row's calm fill, focused the light one with the rim.
 */
@SuppressLint("ViewConstructor")
class TitleRow(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    var image: Bitmap? = null
        set(v) { if (v === field) return; field = v; invalidate() }
    private var item: MediaItem? = null
    private var genre = ""
    private var year = ""
    private var length = ""
    private var rating = ""
    private var mark = Mark.NONE
    private var started = false
    private var remaining = ""
    private val idle = fillPaint(th.rowFill)
    private val focus = fillPaint(th.focusFill)
    private val round = RoundImage()
    private val placeholder = fillPaint(th.thumb)
    private val pic = RectF()
    private val titleFit = Fitted(textPaint(th.body, th.ink, 600))
    private val genreFit = Fitted(textPaint(th.body, th.muted))
    private val muted = textPaint(th.body, th.muted)
    private val small = textPaint(th.caption, th.muted)
    private val pillText = textPaint(th.caption, th.ink, 600)
    private val light = fillPaint(th.primary)
    private val track = fillPaint(withAlpha(th.ink, 0x26))
    private val bar = fillPaint(th.ink)
    private val star = Glyphs.paint(th.px(20f), th.muted, fill = true)
    private val favStar = Glyphs.paint(th.px(24f), th.ink, fill = true)
    private val tick = Glyphs.paint(th.px(22f), th.muted)
    private val starPath = Path()
    private val favPath = Path()
    private val tickPath = Path()
    private val pill = RectF()

    init {
        radius = th.rowRadius
        fairyX = 0.985f; fairyY = 0.06f; fairyScale = 0.4f
    }

    /** Shows [item] (null: not loaded yet) at [now] (for „Neu“). */
    fun bind(it: MediaItem?, now: Long) {
        item = it
        contentDescription = it?.title
        genre = it?.genres?.firstOrNull().orEmpty()
        year = if (it != null && it.year > 0) it.year.toString() else ""
        length = it?.let { MediaText.length(it) }.orEmpty()
        rating = it?.let { MediaText.rating(it.rating) }.orEmpty()
        started = it != null && LibraryView.started(it)
        remaining = if (started) MediaText.remaining(it!!) else ""
        mark = it?.let { markOf(it, now) } ?: Mark.NONE
        invalidate()
    }

    /** The thumbnail: 104 × 58 in a 68 px row (5 px in), the same aspect in the other sizes. */
    override fun sized() {
        val h = box.height() - th.px(10f)
        pic.set(box.left + th.px(5f), box.top + th.px(5f), box.left + th.px(5f) + h * 104f / 58f, box.bottom - th.px(5f))
        // The icons sit on the text's line like the design's (vertical-align −2 and −5 px of a 24 px line).
        val cy = box.centerY()
        starPath.reset(); Glyphs.add(starPath, Glyphs.STAR, box.left + th.px(RATING), cy - th.px(9f), th.px(20f))
        favPath.reset(); Glyphs.add(favPath, Glyphs.STAR, box.right - th.px(26f + 24f), cy - th.px(12f), th.px(24f))
        tickPath.reset(); Glyphs.add(tickPath, Glyphs.CHECK, box.left + th.px(STATUS), cy - th.px(9f), th.px(22f))
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, if (focused) focus else idle)
        round.drawOr(canvas, image, pic, th.px(11f), placeholder)
        val it = item ?: return
        val base = r.centerY() + muted.textSize * 0.36f
        fun x(v: Float) = r.left + th.px(v)
        val titleX = pic.right + th.px(23f)
        canvas.drawText(titleFit.of(it.seriesName ?: it.title, x(GENRE) - titleX - th.px(24f)), titleX, base, titleFit.paint)
        canvas.drawText(genreFit.of(genre, th.px(YEAR - GENRE - 24f)), x(GENRE), base, genreFit.paint)
        canvas.drawText(year, x(YEAR), base, muted)
        canvas.drawText(length, x(LENGTH), base, muted)
        if (rating.isNotEmpty()) {
            canvas.drawPath(starPath, star)
            canvas.drawText(rating, x(RATING + 28f), base, muted)
        }
        val sb = r.centerY() + small.textSize * 0.4f
        when {
            started -> {
                val y = r.centerY() - th.px(3f)
                val w = th.px(160f)
                canvas.drawRoundRect(x(STATUS), y, x(STATUS) + w, y + th.px(6f), th.px(3f), th.px(3f), track)
                canvas.drawRoundRect(x(STATUS), y, x(STATUS) + w * it.progress.coerceIn(0f, 1f), y + th.px(6f), th.px(3f), th.px(3f), bar)
                canvas.drawText(remaining, x(STATUS + 176f), sb, small)
            }
            mark == Mark.NEW -> {
                val label = NEW
                pill.set(x(STATUS), r.centerY() - th.px(17f), x(STATUS) + pillText.measureText(label) + th.px(32f), r.centerY() + th.px(17f))
                canvas.drawRoundRect(pill, pill.height() / 2, pill.height() / 2, light)
                canvas.drawText(label, pill.left + th.px(16f), r.centerY() + pillText.textSize * 0.36f, pillText)
            }
            mark == Mark.WATCHED -> {
                canvas.drawPath(tickPath, tick)
                canvas.drawText(WATCHED, x(STATUS + 30f), sb, small)
            }
        }
        if (it.favorite) canvas.drawPath(favPath, favStar)
    }

    companion object {
        /** The design's columns, from the row's left edge (render: 700, 960, 1080, 1270, 1400 − the 112 px margin). */
        private const val GENRE = 588f
        private const val YEAR = 848f
        private const val LENGTH = 968f
        private const val RATING = 1158f
        private const val STATUS = 1288f
        private val NEW: String by lazy { t("badge.new") }
        private val WATCHED: String by lazy { t("status.watched") }
    }
}

/**
 * The compact view's line above the grid (design 04): the focused title (section size, bold) and, 22 px after it, its
 * facts in the body size, muted, with the rating's ★ drawn ("2021 · 1 h 52 min · Abenteuer · ★ 7,4 · noch 1 h 18 min").
 */
@SuppressLint("ViewConstructor")
class InfoLine(ctx: Context, private val th: Theme) : View(ctx) {
    private val titleFit = Fitted(textPaint(th.section, th.ink, 700))
    private val meta = textPaint(th.body, th.muted)
    private val star = Glyphs.paint(th.px(18f), th.muted, fill = true)
    private val starPath = Path()
    private var title = ""
    private var before = ""
    private var rating = ""
    private var after = ""
    /** The item shown (the same again costs nothing). */
    private var shown: MediaItem? = null
    /** Where the parts go, worked out on the first draw after a change ([place]). */
    private var placedFor = -1
    private var fitted = ""
    private var beforeX = 0f
    private var ratingX = 0f
    private var afterX = 0f

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Shows [item]'s facts (null: nothing). */
    fun show(item: MediaItem?, now: Long) {
        if (item === shown) return
        shown = item
        title = item?.let { it.seriesName ?: it.title }.orEmpty()
        if (item == null) { before = ""; rating = ""; after = ""; invalidate(); return }
        val state = when {
            LibraryView.started(item) -> MediaText.remaining(item)
            item.played -> t("status.watched")
            LibraryView.isNew(item, now) -> t("badge.new")
            else -> ""
        }
        val head = MediaText.join(if (item.year > 0) item.year.toString() else "", MediaText.length(item), item.genres.firstOrNull().orEmpty())
        rating = MediaText.rating(item.rating)
        before = if (rating.isEmpty()) MediaText.join(head, state) else if (head.isEmpty()) "" else head + ToolPill.SEP
        after = if (rating.isEmpty() || state.isEmpty()) "" else ToolPill.SEP + state
        placedFor = -1
        invalidate()
    }

    /** Below the baseline: the view ends this far under it (the page places the view by it). */
    val descent: Float get() = titleFit.paint.descent()

    /** The baseline: the title's (section size) at the view's bottom less its descent. */
    private val base: Float get() = height - descent

    /** The parts' places for this text and width (once per change: the draw only draws). */
    private fun place() {
        if (placedFor == width) return
        placedFor = width
        fitted = titleFit.of(title, width * 0.45f)
        beforeX = titleFit.paint.measureText(fitted) + th.px(22f)
        ratingX = beforeX + meta.measureText(before) + th.px(24f)
        afterX = ratingX + meta.measureText(rating)
        // The star (18 px) on the line like the design's (vertical-align −1 px), 6 px before the number.
        starPath.rewind()
        if (rating.isNotEmpty()) Glyphs.add(starPath, Glyphs.STAR, ratingX - th.px(24f), base - th.px(17f), th.px(18f))
    }

    override fun onDraw(canvas: Canvas) {
        if (title.isEmpty()) return
        place()
        val b = base
        canvas.drawText(fitted, 0f, b, titleFit.paint)
        canvas.drawText(before, beforeX, b, meta)
        if (rating.isEmpty()) return
        canvas.drawPath(starPath, star)
        canvas.drawText(rating, ratingX, b, meta)
        canvas.drawText(after, afterX, b, meta)
    }

    override fun hasOverlappingRendering() = false
}

/**
 * The compact view's A–Z bar at the right edge (design 04): '#' and A–Z on a calm pill, the current letter on a light
 * circle (it follows the focused title; Up/Down here move it, [onMove] jumps the grid); the focus rim goes around the
 * whole bar.
 */
@SuppressLint("ViewConstructor")
class LetterBar(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    /** The highlighted letter's position in [Letters.ALL]. */
    var current = 0
        set(v) { if (v == field) return; field = v; invalidate() }
    /** Up/Down moved the letter to the position given. */
    var onMove: ((Int) -> Unit)? = null
    private val calm = fillPaint(th.calm)
    private val light = fillPaint(th.primary)
    private val text = textPaint(th.caption, th.ink, 500, Paint.Align.CENTER)
    private val bold = textPaint(th.caption, th.ink, 700, Paint.Align.CENTER)

    init {
        contentDescription = t("letters")
        fairyX = 0.2f; fairyY = 0f; fairyScale = 0.36f
    }

    override fun sized() { radius = box.width() / 2 }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val to = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> current - 1
            KeyEvent.KEYCODE_DPAD_DOWN -> current + 1
            else -> return super.onKeyDown(keyCode, event)
        }
        // Up from '#' leaves the bar (the toolbar above); Down at 'Z' stays.
        if (to < 0) return false
        if (to < Letters.ALL.size) { current = to; onMove?.invoke(to) }
        return true
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, calm)
        val pitch = (r.height() - th.px(28f)) / Letters.ALL.size
        val cx = r.centerX()
        for (j in Letters.ALL.indices) {
            val cy = r.top + th.px(14f) + pitch * (j + 0.5f)
            val p = if (j == current) bold else text
            if (j == current) canvas.drawCircle(cx, cy, th.px(20f), light)
            canvas.drawText(Letters.ALL, j, 1, cx, cy + p.textSize * 0.36f, p)
        }
    }
}

/** A view's tile in the „Darstellung“ panel (design 05): its icon (30 px) over its name, light when chosen. */
@SuppressLint("ViewConstructor")
class PanelTile(ctx: Context, th: Theme, private val icon: Int, private val label: String) : FocusItem(ctx, th) {
    var chosen = false
        set(v) { if (v == field) return; field = v; invalidate() }
    private val calm = fillPaint(th.calm)
    private val light = fillPaint(th.primary)
    private val text = textPaint(th.caption, th.ink, 400, Paint.Align.CENTER)
    private val size = th.px(30f)
    private val stroke = Glyphs.paint(size, th.ink)
    private val glyph = Path()

    init {
        radius = th.rowRadius
        contentDescription = label
        fairyX = 0.9f; fairyY = 0.05f; fairyScale = 0.36f
    }

    override fun sized() {
        glyph.reset()
        Glyphs.add(glyph, icon, box.centerX() - size / 2, box.top + th.px(14.5f), size)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, if (chosen) light else calm)
        canvas.drawPath(glyph, stroke)
        text.typeface = weight(if (chosen) 600 else 400)
        canvas.drawText(label, r.centerX(), r.top + th.px(73f), text)
    }
}

/**
 * A row of the panel's choices (design 05: the sorts; also the genre and year lists): the label (22 px; bold when
 * chosen or focused), the chosen one with [value] (muted) and ✓ at its right end; calm, focused light with the rim.
 */
@SuppressLint("ViewConstructor")
class PanelRow(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    var label = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var value = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var chosen = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /**
     * A row that leads somewhere (F1's „Tonsprache  Deutsch ›“, „Ansicht · Poster … ⌃“): this glyph at the right
     * ([Glyphs.CHEVRON], [Glyphs.UP], [Glyphs.DOWN]) and the [value] bold in ink before it; 0 = a choice row.
     */
    var link = 0
        set(v) { if (v == field) return; field = v; if (width > 0) sized(); invalidate() }
    private val idle = fillPaint(th.rowFill)
    private val focus = fillPaint(th.focusFill)
    private val text = textPaint(th.px(22f), th.ink)
    private val valuePaint = textPaint(th.px(22f), th.muted, 400, Paint.Align.RIGHT)
    private val linkValue = textPaint(th.px(22f), th.ink, 600, Paint.Align.RIGHT)
    private val valueFit = Fitted(linkValue)
    private val fit = Fitted(text)
    private val tick = Glyphs.paint(th.px(26f), th.ink)
    private val tickPath = Path()
    private val linkPaint = Glyphs.paint(th.px(20f), th.ink)

    init {
        radius = th.rowRadius
        fairyX = 0.97f; fairyY = 0.05f; fairyScale = 0.36f
    }

    override fun sized() {
        tickPath.reset()
        if (link != 0) Glyphs.add(tickPath, link, box.right - th.px(22f + 20f), box.centerY() - th.px(10f), th.px(20f))
        else Glyphs.add(tickPath, Glyphs.CHECK, box.right - th.px(22f + 26f), box.centerY() - th.px(13f), th.px(26f))
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, if (focused) focus else idle)
        val base = r.centerY() + text.textSize * 0.36f
        var right = r.right - th.px(22f)
        if (link != 0) {
            canvas.drawPath(tickPath, linkPaint)
            right -= th.px(20f + 12f)
            if (value.isNotEmpty()) {
                val v = valueFit.of(value, (r.width() - th.px(44f)) * 0.55f)
                canvas.drawText(v, right, base, linkValue)
                right -= linkValue.measureText(v) + th.px(16f)
            }
        } else if (chosen) {
            canvas.drawPath(tickPath, tick)
            right -= th.px(26f + 14f)
            if (value.isNotEmpty()) { canvas.drawText(value, right, base, valuePaint); right -= valuePaint.measureText(value) + th.px(16f) }
        }
        text.typeface = weight(if (chosen || focused) 600 else 400)
        canvas.drawText(fit.of(label, right - r.left - th.px(22f)), r.left + th.px(22f), base, text)
    }
}

/**
 * A filter chip of the panel (design 05): „Ungesehen“ (light with ✓ when on, else calm) or a choice that opens a list
 * ([link]: „Genre: **Alle** ›“).
 */
@SuppressLint("ViewConstructor")
class Chip(ctx: Context, th: Theme, private val prefix: String = "", private val link: Boolean = false) : FocusItem(ctx, th, seam = true) {
    var label = ""
        set(v) { if (v == field) return; field = v; contentDescription = if (prefix.isEmpty()) v else "$prefix $v"; invalidate() }
    var on = false
        set(v) { if (v == field) return; field = v; invalidate() }
    private val calm = fillPaint(th.calm)
    private val light = fillPaint(th.primary)
    private val text = textPaint(th.caption, th.ink)
    private val bold = textPaint(th.caption, th.ink, 600)
    private val chevron = textPaint(th.body, th.ink)
    private val tick = Glyphs.paint(th.px(20f), th.ink)
    private val tickPath = Path()

    init {
        fairyX = 0.9f; fairyY = 0f; fairyScale = 0.34f
    }

    override fun sized() {
        radius = box.height() / 2
        tickPath.reset()
        Glyphs.add(tickPath, Glyphs.CHECK, box.left + th.px(20f), box.centerY() - th.px(10f), th.px(20f))
    }

    /** The chip's width (design: 20 in, ✓ 20 + 8 when on, the text, 20 out; a link: „Genre: Alle ›“, 16 out). */
    fun widthFor(): Float = if (link) th.px(20f + 16f + 6f) + text.measureText("$prefix ") + bold.measureText(label) + chevron.measureText("›")
        else th.px(40f) + (if (on) th.px(28f) else 0f) + (if (on) bold else text).measureText(label)

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, if (on) light else calm)
        val base = r.centerY() + text.textSize * 0.36f
        var x = r.left + th.px(20f)
        if (link) {
            canvas.drawText(prefix, x, base, text)
            x += text.measureText(prefix) + text.measureText(" ")
            canvas.drawText(label, x, base, bold)
            canvas.drawText("›", x + bold.measureText(label) + th.px(6f), r.centerY() + chevron.textSize * 0.34f, chevron)
            return
        }
        if (on) { canvas.drawPath(tickPath, tick); x += th.px(28f) }
        canvas.drawText(label, x, base, if (on) bold else text)
    }
}
