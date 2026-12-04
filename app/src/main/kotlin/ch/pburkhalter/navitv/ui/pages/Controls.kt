package ch.pburkhalter.navitv.ui.pages

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.GlassCard

/*
 * Controls of the design for Zuhause, Einstellungen, Suche and Profil (render.py templates `rooms`,
 * `device-grid`, `control`, `split-list`, `choice`, `search`): cards that draw their texts themselves, a slider, keys and
 * list rows, a panel and a short list that scrolls with the focus. Same rules as Components.kt: fixed sizes, texts on the
 * design's baselines, sizes and colours from [Theme], drawing inside the bounds.
 */

/** A calm surface (the split-list's info panel: `panel`, radius `panel`): not focusable. */
@SuppressLint("ViewConstructor")
class PanelSurface(ctx: Context, color: Int, private val radius: Float) : View(ctx) {
    private val p = fillPaint(color)
    private val r = RectF()

    init { isFocusable = false }

    override fun onDraw(canvas: Canvas) {
        r.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(r, radius, radius, p)
    }

    override fun hasOverlappingRendering() = false
}

/**
 * A room (06 "Deine Räume"): `surface`, radius `start`, 250 px tall; the name (section, bold) at 58, how many of its
 * devices are on ("3 von 7 an", "Alles aus"; body, muted) at 98, up to two chips (a 22 px icon and a caption, muted:
 * the temperature, the blinds, an appliance) at 146, 22 px apart, and "Öffnen  ›" at 214. A chip that does not fit
 * is left out.
 */
@SuppressLint("ViewConstructor")
class RoomCard(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    var title = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var line = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    private val bg = fillPaint(th.surface)
    private val titleFit = Fitted(textPaint(th.section, th.ink, 700))
    private val lineFit = Fitted(textPaint(th.body, th.muted))
    private val chipPaint = textPaint(th.caption, th.muted)
    private val openPaint = textPaint(th.body, th.ink, 600)
    private val open = t("home.open_card")
    private val icons = IconSet(ctx, th.muted)
    private val chipIcon = IntArray(2)
    private val chipText = arrayOf("", "")
    private val chipW = FloatArray(2)

    init {
        radius = th.startRadius
        fairyX = 0.95f; fairyY = 0.04f; fairyScale = 0.5f
    }

    /** The chips (an icon and its text; "" = none), measured here, not while drawing. */
    fun chips(icon1: Int, text1: String, icon2: Int = 0, text2: String = "") {
        if (icon1 == chipIcon[0] && text1 == chipText[0] && icon2 == chipIcon[1] && text2 == chipText[1]) return
        chipIcon[0] = icon1; chipText[0] = text1; chipIcon[1] = icon2; chipText[1] = text2
        for (i in 0..1) chipW[i] = chipPaint.measureText(chipText[i])
        invalidate()
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, bg)
        val x = r.left + th.px(30f)
        val w = r.width() - th.px(60f)
        canvas.drawText(titleFit.of(title, w), x, r.top + th.px(58f), titleFit.paint)
        canvas.drawText(lineFit.of(line, w), x, r.top + th.px(98f), lineFit.paint)
        var cx = x
        val icon = th.px(22f)
        for (i in 0..1) {
            if (chipText[i].isEmpty()) continue
            val end = cx + icon + th.px(8f) + chipW[i]
            if (end > x + w) break
            if (chipIcon[i] != 0) drawIcon(canvas, icons[chipIcon[i]], cx + icon / 2, r.top + th.px(139f), icon)
            canvas.drawText(chipText[i], cx + icon + th.px(8f), r.top + th.px(146f), chipPaint)
            cx = end + th.px(22f)
        }
        canvas.drawText(open, x, r.top + th.px(214f), openPaint)
    }
}

/**
 * A device of a room (render.py `device-grid`, 60): `chosen` ('#ffffff88'), radius 24; its kind or name (section size,
 * bold) at 60, the value ("75 %", display size) at 150, a state line (caption, muted) at 195 and "Öffnen  ›" at 275 of
 * 320 px.
 */
@SuppressLint("ViewConstructor")
class HomeDeviceCard(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    var title = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var value = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var detail = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    private val bg = fillPaint(th.chosen)
    private val titleFit = Fitted(textPaint(th.section, th.ink, 700))
    private val valueFit = Fitted(textPaint(th.displaySmall, th.ink, 600))
    private val detailFit = Fitted(textPaint(th.caption, th.muted))
    private val openPaint = textPaint(th.caption, th.ink, 600)
    private val open = t("home.open_card")

    init {
        radius = th.coverRadius
        fairyX = 0.95f; fairyY = 0.04f; fairyScale = 0.5f
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, bg)
        val x = r.left + th.px(28f)
        val w = r.width() - th.px(56f)
        canvas.drawText(titleFit.of(title, w), x, r.top + th.px(60f), titleFit.paint)
        canvas.drawText(valueFit.of(value, w), x, r.top + th.px(150f), valueFit.paint)
        canvas.drawText(detailFit.of(detail, w), x, r.top + th.px(195f), detailFit.paint)
        canvas.drawText(open, x, r.top + th.px(275f), openPaint)
    }
}

/**
 * The design's slider (render.py `control`/`home`: a 640 × 12 track in `track`, the level in `primary`, a 24 px knob with
 * a thin ink edge). Left/Right change the value by [step] (DESIGN.md: "Auf Reglern verändern Links/Rechts den Wert,
 * Auf/Ab verlässt den Regler"); [onStep] runs on every key, [onRelease] when the key is let go (the page sends the final
 * value then). Focus: the rim around the whole strip, the element the arrows act on. (The design rims only the knob:
 * its light line disappears on the white knob and its dark edge barely grows, so at 3 m a focused slider looked idle.)
 * The view reaches [ROOM] beyond the track on every side for that rim ([FixedLayer.slider]).
 */
@SuppressLint("ViewConstructor")
class Slider(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    var value = 0
        set(v) { val c = v.coerceIn(0, 100); if (c == field) return; field = c; invalidate() }
    var step = 5
    var onStep: ((Int) -> Unit)? = null
    var onRelease: ((Int) -> Unit)? = null
    private val track = fillPaint(th.track)
    private val fill = fillPaint(th.primary)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(2f); color = th.ink }
    private val knob = RectF()
    private val line = RectF()
    private val strip = RectF()

    init {
        fairyX = 0.5f; fairyY = 0f; fairyScale = 0.4f
        contentDescription = t("home.slider")
    }

    override fun sized() {
        val room = th.px(ROOM)
        val h = th.px(12f)
        val cy = height / 2f
        line.set(room, cy - h / 2, width - room, cy + h / 2)
        // The rim's shape: the track with room for the knob (its outer edge ends 4 px inside the view).
        strip.set(line.left - th.px(STRIP_X), cy - th.px(STRIP_Y), line.right + th.px(STRIP_X), cy + th.px(STRIP_Y))
    }

    /**
     * The knob's centre x (the fairy sits there). Also asked before the first layout (a page that opens with the slider
     * focused: the fairy's next frame), when the track has no width yet.
     */
    private fun knobX(): Float {
        val k = th.px(24f)
        return line.left + (line.width() * value / 100f - k / 2).coerceIn(0f, maxOf(0f, line.width() - k)) + k / 2
    }

    override fun onDraw(canvas: Canvas) {
        val f = isFocused
        val sr = th.px(STRIP_Y)
        if (f) rimOuter(canvas, strip, sr)
        val h = line.height()
        canvas.drawRoundRect(line, h / 2, h / 2, track)
        if (value > 0) {
            val right = line.right
            line.right = line.left + line.width() * value / 100f
            canvas.drawRoundRect(line, h / 2, h / 2, fill)
            line.right = right
        }
        val k = th.px(24f)
        val kx = knobX()
        val cy = line.centerY()
        knob.set(kx - k / 2, cy - k / 2, kx + k / 2, cy + k / 2)
        canvas.drawRoundRect(knob, k / 2, k / 2, fill)
        canvas.drawRoundRect(knob, k / 2, k / 2, edge)
        if (f) rimInner(canvas, strip, sr)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val d = when (keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> -step; KeyEvent.KEYCODE_DPAD_RIGHT -> step; else -> 0 }
        if (d == 0) return super.onKeyDown(keyCode, event)
        val v = (value + d).coerceIn(0, 100)
        if (v != value) { value = v; onStep?.invoke(v) }
        return true // stays on the slider at 0 and 100 too
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { onRelease?.invoke(value); return true }
        return super.onKeyUp(keyCode, event)
    }

    override fun fairyAnchor(pos: IntArray, out: FloatArray) {
        ch.pburkhalter.navitv.ui.Ui.layoutPos(this, pos)
        out[0] = pos[0] + knobX()
        out[1] = pos[1] + line.centerY() - th.px(12f)
        out[2] = fairyScale
    }

    companion object {
        /** The view's room around the track (px): the strip's rim reaches [STRIP_X]/[STRIP_Y] + 4 beyond it. */
        const val ROOM = 30f
        private const val STRIP_X = 14f
        private const val STRIP_Y = 26f
    }
}

/** Puts [s] with its 640 × 12 track at [x], [y] (the design's track rectangle; the view is larger by its room). */
fun FixedLayer.slider(s: Slider, th: Theme, x: Float, y: Float, w: Float): Slider {
    val room = th.px(Slider.ROOM)
    val cy = y + th.px(6f)
    return put(s, x - room, cy - room, w + 2 * room, 2 * room)
}

/**
 * A key: the stepper's "−" / "+" (render.py `control`: 128 × 68, the focused one `primary`, the other `surface`) and the
 * search keyboard's keys (86 × 76, radius `key`, `calm`, focused `focus_fill`); the label centred. [backspace] draws the
 * design's ⌫ before the label (drawn, so it does not depend on the font having the glyph).
 */
@SuppressLint("ViewConstructor")
class KeyButton(ctx: Context, th: Theme, label: String, private val idle: Int, private val focus: Int, size: Float, rad: Float = -1f,
               private val backspace: Boolean = false, private val mic: Boolean = false) : FocusItem(ctx, th) {
    var label: String = label
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    private val bg = fillPaint(idle)
    private val text = textPaint(size, th.ink, 600, Paint.Align.CENTER)
    private val fixedRadius = rad
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2.5f); strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND; color = th.ink
    }
    private val icon = Path()

    init {
        contentDescription = label
        fairyX = 0.9f; fairyY = 0.05f; fairyScale = 0.36f
    }

    override fun sized() { radius = if (fixedRadius >= 0) fixedRadius else box.height() / 2 }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        bg.color = if (focused) focus else idle
        canvas.drawRoundRect(r, radius, radius, bg)
        val base = r.centerY() + text.textSize * 0.36f
        if (mic) {
            // "🎤  Sprechen" (H1): the microphone (16 × 26) and the label, the pair centred.
            val iw = th.px(16f)
            val gap = th.px(14f)
            val lw = text.measureText(label)
            val x0 = r.centerX() - (iw + gap + lw) / 2
            icon.reset()
            micGlyph(icon, x0 + iw / 2, r.centerY(), th.px(1f))
            canvas.drawPath(icon, stroke)
            canvas.drawText(label, x0 + iw + gap + lw / 2, base, text)
            return
        }
        if (!backspace) { canvas.drawText(label, r.centerX(), base, text); return }
        // "⌫  Löschen": the icon (26 × 18) and two spaces before the label, the pair centred.
        val iw = th.px(26f)
        val gap = th.px(16f)
        val lw = text.measureText(label)
        val x0 = r.centerX() - (iw + gap + lw) / 2
        val cy = r.centerY()
        val h = th.px(9f)
        icon.reset()
        icon.moveTo(x0, cy); icon.lineTo(x0 + th.px(8f), cy - h); icon.lineTo(x0 + iw, cy - h); icon.lineTo(x0 + iw, cy + h)
        icon.lineTo(x0 + th.px(8f), cy + h); icon.close()
        val cx = x0 + th.px(16.5f)
        val d = th.px(3.5f)
        icon.moveTo(cx - d, cy - d); icon.lineTo(cx + d, cy + d); icon.moveTo(cx + d, cy - d); icon.lineTo(cx - d, cy + d)
        canvas.drawPath(icon, stroke)
        canvas.drawText(label, x0 + iw + gap + lw / 2, base, text)
    }
}

/**
 * A list row (render.py `split-list` 13/15/17/31…/52, `choice` 49, `search`, `episodes` 12): calm ([idleFill]: the split
 * list's `row`, choice, search and episode rows `calm`), focused `focus_fill` with the rim; the title ([size], bold) 28 px
 * in on the design's baseline (51 of 82), `›` 33 px from the right end of a row that opens something ([link]).
 * [value] follows the title after " · " ("Bildmodus · Standard"), or with [valueRight] stands right-aligned and muted
 * before the `›` (a track's or an episode's length). [checked] (the chosen value) shows the ✓, [level] ≥ 0 a small
 * slider at the right end (settings' volumes), [faded] a removed entry. An info row ([isFocusable] false) only reads.
 * A picture at the left ([thumbW] > 0, [image]): search hits, episodes (render.py: 4 px inside the row, the text 180 in).
 */
@SuppressLint("ViewConstructor")
class ListRow(
    ctx: Context, th: Theme, private val idleFill: Int = th.rowFill, size: Float = th.bodyLarge,
    private val thumbW: Float = 0f, private val valueRight: Boolean = false,
    private val divided: Boolean = false,
) : FocusItem(ctx, th) {
    var title = ""
        set(v) { if (v == field) return; field = v; label = null; contentDescription = v; invalidate() }
    var value = ""
        set(v) { if (v == field) return; field = v; label = null; invalidate() }
    var link = false
        set(v) { if (v == field) return; field = v; invalidate() }
    var checked = false
        set(v) { if (v == field) return; field = v; invalidate() }
    var level = -1
        set(v) { if (v == field) return; field = v; invalidate() }
    var faded = false
        set(v) { if (v == field) return; field = v; invalidate() }
    var image: Bitmap? = null
        set(v) { if (v === field) return; field = v; invalidate() }
    /** The thumbnail's ✓ disc (a watched episode, draft b). */
    var watched = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** The thumbnail's bar (a started episode), 0..1; < 0 = none. */
    var progress = -1f
        set(v) { if (v == field) return; field = v; invalidate() }
    /** The value in ink and semibold („noch 12 Min.“ of a started episode). */
    var strong = false
        set(v) { if (v == field) return; field = v; valuePaint.color = if (v) th.ink else th.muted; valuePaint.typeface = weight(if (v) 600 else 400); invalidate() }
    /** A request's state at the right (H2: the search's „Nicht in der Bibliothek“), drawn as s2's chips; null none. */
    var chip: RequestText.Chip? = null
        set(v) { field = v; invalidate() }
    private val chips by lazy { ChipPainter(th) }
    /** "Title · Value" (made when one of them changes, not per draw). */
    private var label: String? = null
    private val idle = fillPaint(idleFill)
    private val focus = fillPaint(th.focusFill)
    private val divider = fillPaint(inkAlpha(th, 0x20)).apply { strokeWidth = th.px(1f) }
    private val titleFit = Fitted(textPaint(size, th.ink, 600))
    private val valuePaint = textPaint(th.caption, th.muted, 400, Paint.Align.RIGHT)
    private val round = RoundImage()
    private val placeholder = fillPaint(th.thumb)
    private val pic = RectF()
    private val chevron = textPaint(th.section, th.ink, 400, Paint.Align.RIGHT)
    private val check = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(3.5f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }
    private val track = fillPaint(th.track)
    private val bar = fillPaint(th.ink)
    private val path = Path()
    private val marks = Marks(th)
    private val thumbTrack = fillPaint(th.calm)
    private val thumbBar = fillPaint(th.light)

    init {
        radius = th.rowRadius
        fairyX = 0.985f; fairyY = 0.06f; fairyScale = 0.4f
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        if (focused || !divided) canvas.drawRoundRect(r, radius, radius, if (focused) focus else idle)
        else canvas.drawLine(r.left, r.bottom, r.right, r.bottom, divider)
        var x = r.left + th.px(28f)
        if (thumbW > 0f) {
            val i = th.px(4f)
            pic.set(r.left + i, r.top + i, r.left + i + thumbW, r.bottom - i)
            round.drawOr(canvas, image, pic, th.thumbRadius, placeholder)
            x = pic.right + th.px(26f)
            // Draft b: the ✓ 20 px in from the thumbnail's top right, the bar 12 px in, 14 px above its bottom.
            if (watched) marks.check(canvas, pic.right - th.px(20f), pic.top + th.px(20f), th.px(13f))
            if (progress >= 0f) {
                val bl = pic.left + th.px(12f)
                val bw = pic.width() - th.px(24f)
                val bb = pic.bottom - th.px(9f)
                val bh = th.px(5f)
                canvas.drawRoundRect(bl, bb - bh, bl + bw, bb, bh / 2, bh / 2, thumbTrack)
                canvas.drawRoundRect(bl, bb - bh, bl + bw * progress.coerceIn(0f, 1f), bb, bh / 2, bh / 2, thumbBar)
            }
        }
        val base = r.top + r.height() * 51 / 82
        var right = r.right - th.px(if (link || !valueRight) 33f else 26f)
        if (link) { canvas.drawText("›", right, base, chevron); right -= th.px(40f) }
        if (checked) {
            // render.py: ✓ at m + 960 of a 1000 px row (40 px from its right end), 28 px bold.
            val cx = r.right - th.px(52f)
            val cy = r.centerY()
            path.reset(); path.moveTo(cx - th.px(10f), cy); path.lineTo(cx - th.px(3f), cy + th.px(8f)); path.lineTo(cx + th.px(11f), cy - th.px(11f))
            canvas.drawPath(path, check)
            right = cx - th.px(30f)
        }
        if (level >= 0) {
            val w = th.px(240f)
            val h = th.px(8f)
            val cy = r.centerY()
            canvas.drawRoundRect(right - w, cy - h / 2, right, cy + h / 2, h / 2, h / 2, track)
            canvas.drawRoundRect(right - w, cy - h / 2, right - w + w * level / 100f, cy + h / 2, h / 2, h / 2, bar)
            canvas.drawCircle(right - w + w * level / 100f, cy, th.px(if (focused) 11f else 8f), bar)
            right -= w + th.px(28f)
        }
        chip?.let { c -> right = chips.draw(canvas, right, r.centerY(), c) - th.px(20f) }
        if (valueRight && value.isNotEmpty()) {
            canvas.drawText(value, right, base, valuePaint)
            right -= valuePaint.measureText(value) + th.px(24f)
        }
        val p = titleFit.paint
        p.alpha = if (faded) 0x80 else 0xFF
        val s = label ?: (if (value.isEmpty() || valueRight) title else "$title · $value").also { label = it }
        canvas.drawText(titleFit.of(s, right - x), x, base, p)
    }
}

/** One line of text in a list slot, on its baseline [baseline] px below the slot's top (a section heading, a note). */
@SuppressLint("ViewConstructor")
class SlotText(ctx: Context, paint: android.text.TextPaint, baseline: Float, private val inset: Float = 0f) : View(ctx) {
    var text = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var baseline = baseline
        set(v) { if (v == field) return; field = v; invalidate() }
    private val fitted = Fitted(paint)

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onDraw(canvas: Canvas) {
        if (text.isNotEmpty()) canvas.drawText(fitted.of(text, width - inset), inset, baseline, fitted.paint)
    }

    override fun hasOverlappingRendering() = false
}

/**
 * A short list of rows and headings that scrolls with the focus (settings categories, search results, accounts): each
 * child has its slot (the row's height plus the gap); the list scrolls only as far as the focused row needs (animated,
 * its own scroll offset). Up/Down go to the previous/next focusable child in order, never geometrically; Left/Right
 * leave the list by the normal search. Children are given with [set] (views are kept by the page and reused); only
 * whole rows show (one cut by an edge waits until it scrolls in: the design shows no cut rows).
 */
@SuppressLint("ViewConstructor")
class ScrollList(ctx: Context) : ViewGroup(ctx) {
    private val slots = ArrayList<Int>()
    private var anim: ValueAnimator? = null
    /** Room above the first slot for the focused row's rim. */
    var pad = 0

    init {
        clipChildren = true
        isFocusable = false
        descendantFocusability = FOCUS_AFTER_DESCENDANTS
    }

    override fun hasOverlappingRendering() = false

    /**
     * The children and their slot heights (px); keeps the scroll position when [keepScroll]. Children that stay are only
     * put in their new order, never removed: a focused row keeps its focus (removing it would hand the focus to
     * "‹ Zurück" for a moment, the fairy flying there and back).
     */
    fun set(items: List<Pair<View, Int>>, keepScroll: Boolean = false) {
        val next = HashSet<View>(items.size * 2)
        for ((v, _) in items) next += v
        for (i in childCount - 1 downTo 0) getChildAt(i).let { if (it !in next) removeViewInLayout(it) }
        val kept = HashSet<View>(childCount * 2)
        for (i in 0 until childCount) kept += getChildAt(i)
        detachAllViewsFromParent()
        slots.clear()
        for ((v, h) in items) {
            val lp = v.layoutParams ?: LayoutParams(-1, -2)
            if (v in kept) attachViewToParent(v, -1, lp)
            else {
                (v.parent as? ViewGroup)?.removeView(v)
                addViewInLayout(v, -1, lp, true)
            }
            slots += h
        }
        if (!keepScroll) { anim?.cancel(); scrollTo(0, 0) }
        requestLayout()
        invalidate()
    }

    private fun content(): Int = slots.sum() + 2 * pad

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, MeasureSpec.getSize(heightMeasureSpec))
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val lp = c.layoutParams
            val cw = if (lp.width > 0) lp.width else w
            val ch = if (lp.height > 0) lp.height else slots.getOrElse(i) { 0 }
            c.measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        var y = pad
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            c.layout(0, y, c.measuredWidth, y + c.measuredHeight)
            y += slots.getOrElse(i) { 0 }
        }
        scrollY = scrollY.coerceIn(0, maxOf(0, content() - height))
    }

    /** Only whole children: the drawing ends above one cut by the bottom edge and starts below one cut by the top. */
    override fun dispatchDraw(canvas: Canvas) {
        var top = scrollY
        var bottom = scrollY + height
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.top < top && c.bottom > top) top = c.bottom
            if (c.top < bottom && c.bottom > bottom) { bottom = c.top; break }
        }
        canvas.save()
        canvas.clipRect(0, top, width, bottom)
        super.dispatchDraw(canvas)
        canvas.restore()
    }

    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        if (child != null) { if (isLaidOut && child.isLaidOut) reveal(child) else post { reveal(child) } }
    }

    /** Scrolls so [v] lies inside the list (with its rim); the first and last rows scroll all the way. */
    private fun reveal(v: View) {
        val max = maxOf(0, content() - height)
        var target = scrollY
        if (v.top - pad < target) target = v.top - pad
        if (v.bottom + pad > target + height) target = v.bottom + pad - height
        if (indexOfChild(v) <= 1) target = 0
        target = target.coerceIn(0, max)
        if (target == scrollY) return
        anim?.cancel()
        anim = ValueAnimator.ofInt(scrollY, target).apply {
            duration = 180
            interpolator = GlassCard.DECEL
            addUpdateListener { scrollTo(0, it.animatedValue as Int) }
            start()
        }
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        if (focused == null || focused.parent !== this || (direction != FOCUS_UP && direction != FOCUS_DOWN)) return super.focusSearch(focused, direction)
        val k = indexOfChild(focused)
        val range = if (direction == FOCUS_DOWN) (k + 1 until childCount) else (k - 1 downTo 0)
        for (i in range) { val c = getChildAt(i); if (c.isFocusable && c.visibility == VISIBLE) return c }
        // Up from the first row leaves the list (the header); Down from the last stays.
        return if (direction == FOCUS_UP) super.focusSearch(focused, direction) else focused
    }

    /** The first focusable row. */
    fun first(): View? = (0 until childCount).map { getChildAt(it) }.firstOrNull { it.isFocusable && it.visibility == VISIBLE }
}

/**
 * A microphone (H1: the search's „Sprechen“ key and its listening field), centred on [cx], [cy], 16 × 26 at [u] = 1 px:
 * the capsule, the cup under it and the stand.
 */
internal fun micGlyph(out: Path, cx: Float, cy: Float, u: Float) {
    val top = cy - 13 * u
    out.addRoundRect(RectF(cx - 5 * u, top, cx + 5 * u, top + 15 * u), 5 * u, 5 * u, Path.Direction.CW)
    out.addArc(RectF(cx - 8 * u, top + 4 * u, cx + 8 * u, top + 20 * u), 0f, 180f)
    out.moveTo(cx, top + 20 * u)
    out.lineTo(cx, top + 26 * u)
}
