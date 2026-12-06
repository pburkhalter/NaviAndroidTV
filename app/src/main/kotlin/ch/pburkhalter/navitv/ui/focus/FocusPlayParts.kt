package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.Console
import ch.pburkhalter.navitv.content.GamesRepo
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.theme.Designs
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.HoldsPictures
import ch.pburkhalter.navitv.ui.kit.INK_ON_LIGHT
import ch.pburkhalter.navitv.ui.kit.RoundImage
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.textPaint

/**
 * A console's picture for Spielen as it stands free (owner 2026-12-06): its transparent render (`sources/<id>_shot.png`,
 * with its own slight reflection), else its card art with rounded corners ([wide]: the 1920 one, for a large stage),
 * else ([missing]) a calm card with its short name ([placeholder]). Decoded to fit [w] × [h] (never cut), drawn at the
 * bottom centre of that box.
 */
internal class ConsolePicture(private val ctx: Context, private val wide: Boolean) {
    var bitmap: Bitmap? = null
        private set
    /** The render (transparent, no corners) or a card (rounded). */
    var shot = true
        private set
    /** Navi ships no picture for the console: the page draws [placeholder]. */
    var missing = false
        private set
    private var id: String? = null
    private var req: Images.Request? = null

    /** The url of [c]'s picture and whether it is a render. */
    private fun source(c: Console): Pair<String, Boolean>? =
        GamesRepo.shotUrl(ctx, c.id)?.let { it to true }
            ?: (if (wide) GamesRepo.wallUrl(ctx, c.id) else GamesRepo.artUrl(ctx, c.id))?.let { it to false }

    /**
     * Shows [c] at [w] × [h] px; [changed] runs when the picture arrives (at once when it is decoded already). The old
     * picture stays until the new one is there (no empty stage between two consoles); a console without any picture
     * clears it.
     */
    fun show(c: Console?, w: Int, h: Int, changed: () -> Unit) {
        if (c?.id == id && (bitmap != null || req != null)) return
        req?.cancel(); req = null
        id = c?.id
        val src = c?.let { source(it) }
        val none = c != null && src == null
        if (src == null || w <= 0 || h <= 0) {
            if (bitmap != null || none != missing) { bitmap = null; missing = none; changed() }
            return
        }
        missing = false
        val want = c.id
        req = Images.load(src.first, w, h, fit = true) { b ->
            if (id != want) return@load
            req = null
            bitmap = b
            shot = src.second
            changed()
        }
    }

    /** Lets the picture go (it is loaded again at the next [show]). */
    fun drop() {
        req?.cancel(); req = null
        bitmap = null
        id = null
    }

    /** Where the picture stands in the box [area]: bottom centre, at most the box (a smaller card is scaled up to fit). */
    fun place(area: RectF, out: RectF) {
        val b = bitmap ?: return out.setEmpty()
        val s = minOf(area.width() / b.width, area.height() / b.height)
        val w = b.width * s
        val h = b.height * s
        out.set(area.centerX() - w / 2, area.bottom - h, area.centerX() + w / 2, area.bottom)
    }

    /** The stand-in card of a console without a picture: 16 : 9, two thirds of the box's width, at its bottom centre. */
    fun placeholder(area: RectF, out: RectF) {
        val w = minOf(area.width() * 2 / 3, area.height() * 16 / 9)
        val h = w * 9 / 16
        out.set(area.centerX() - w / 2, area.bottom - h, area.centerX() + w / 2, area.bottom)
    }
}

/**
 * The stand-in of a console Navi ships no picture for ([ConsolePicture.missing]): a calm card in the console colour of
 * the design with the console's short name; placed once per picture and size, drawn without allocating.
 */
internal class ConsoleStub(private val th: Theme, textSize: Float) {
    private val rect = RectF()
    private val fill = fillPaint(th.consoleCard)
    private val paint = textPaint(textSize, th.muted, 500)
    private var text = ""
    private var x = 0f
    private var base = 0f

    fun place(picture: ConsolePicture, area: RectF, name: String) {
        if (!picture.missing) return
        picture.placeholder(area, rect)
        text = name
        x = rect.centerX() - paint.measureText(name) / 2
        base = rect.centerY() - (paint.ascent() + paint.descent()) / 2
    }

    /** [lit]: the chosen console (else dimmed like a picture). */
    fun draw(canvas: Canvas, lit: Boolean) {
        fill.alpha = if (lit) 255 else DIM_ALPHA
        paint.alpha = if (lit) 255 else SOFT_ALPHA
        canvas.drawRoundRect(rect, th.px(14f), th.px(14f), fill)
        canvas.drawText(text, x, base, paint)
    }
}

/** The same picture for a console that is not chosen: desaturated (owner's mockups: 42 % opacity, saturation .55). */
private fun dimFilter() = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(DIM_SATURATION) })

private const val DIM_SATURATION = 0.55f
/** 42 % of 255: the picture of a console that is not chosen. */
private const val DIM_ALPHA = 107
/** 75 % of 255: its state line (dark mode). */
private const val SOFT_ALPHA = 191

/**
 * A console's state line on the colour field (in light mode also the carousel's name of a console not chosen and the
 * list's „Konsolen“). Dark: the muted colour, 75 % for a console not chosen. Light: the light colour field is a mid tone
 * under which the muted grey all but vanished, the more so at 75 % beside a console dimmed to 42 % (owner 2026-12-06) —
 * the ink, softened: 85 % for the chosen console (and the list's rows), 70 % for one not chosen (both darker than the
 * muted grey on the design's light ground).
 */
internal fun consoleSecondary(th: Theme, paint: Paint, chosen: Boolean) {
    if (th.mode == Designs.LIGHT) {
        paint.color = th.ink
        paint.alpha = if (chosen) LIGHT_CHOSEN_ALPHA else LIGHT_DIM_ALPHA
    } else {
        paint.color = th.muted
        paint.alpha = if (chosen) 255 else SOFT_ALPHA
    }
}

/** Light mode: the ink at 85 % (the chosen console's state line) and 70 % (a console not chosen). */
private const val LIGHT_CHOSEN_ALPHA = 217
private const val LIGHT_DIM_ALPHA = 179

/**
 * One console of the carousel (owner 2026-12-06, mockups T1–T3): its picture on the colour field, its NAME as its
 * button under it (a pill: calm, white with dark text when focused) and its state line. Every cell is the same size; a
 * console that is not the chosen one is dimmed and its name is plain text. The D-pad sees only the name's pill
 * ([getFocusedRect]); nothing is allocated while drawing (texts fitted once per value, tints set on change).
 */
@SuppressLint("ViewConstructor")
class ConsoleCell(ctx: Context, th: Theme, private val shotW: Float, private val shotH: Float) : FocusItem(ctx, th), HoldsPictures {
    private val picture = ConsolePicture(ctx, wide = false)
    private val image = RoundImage()
    private val dimmed = RoundImage(dimFilter())
    private val area = RectF()
    private val picRect = RectF()
    private val namePaint = textPaint(th.px(28f), th.ink, 500)
    private val nameFit = Fitted(namePaint)
    private val statePaint = textPaint(th.px(21f), th.muted)
    private val stateFit = Fitted(statePaint)
    private val dot = fillPaint(th.inactive)
    private val idle = fillPaint(th.calm)
    private val lit = fillPaint(th.focusSolid ?: th.ink)
    private val pill = RectF()
    private var name = ""
    private var state = ""
    private var on = false
    /** The chosen console (the focus is on it, or was when it went down to the games or up to the header). */
    private var current = false
    var console: Console? = null
        private set

    /** Shows [c]; [chosen] = the console the page shows the games of (in full light). */
    fun bind(c: Console?, chosen: Boolean) {
        console = c
        payload = c
        name = c?.name.orEmpty()
        state = c?.let { FocusPlayLogic.stateLine(it) }.orEmpty()
        on = c?.let { FocusPlayLogic.lit(it) } == true
        current = chosen
        contentDescription = listOf(name, state).filter { it.isNotEmpty() }.joinToString(" · ")
        tint()
        placeText()
        if (width > 0) loadPicture()
        invalidate()
    }

    override fun dropPicture() { picture.drop(); invalidate() }

    override fun sized() {
        area.set(box.centerX() - shotW / 2, box.top, box.centerX() + shotW / 2, box.top + shotH)
        placeText()
        loadPicture()
    }

    private fun loadPicture() = picture.show(console, shotW.toInt(), shotH.toInt()) { placePicture(); invalidate() }

    private val stub = ConsoleStub(th, th.px(26f))

    private fun placePicture() {
        picture.place(area, picRect)
        stub.place(picture, area, console?.short.orEmpty())
    }

    /**
     * The pill around the name (its width follows the name), the texts cut to the room and placed, the fairy's place on
     * the pill: once per value and size, never while drawing.
     */
    private fun placeText() {
        if (box.isEmpty) return
        val h = th.px(PILL_H)
        val pad = th.px(PILL_PAD)
        shownName = nameFit.of(name, box.width() - 2 * pad)
        val nameW = namePaint.measureText(shownName)
        val w = nameW + 2 * pad
        val top = box.top + shotH + th.px(PILL_GAP)
        pill.set(box.centerX() - w / 2, top, box.centerX() + w / 2, top + h)
        radius = h / 2
        nameX = box.centerX() - nameW / 2
        nameBase = pill.centerY() - (namePaint.ascent() + namePaint.descent()) / 2
        val dotD = th.px(DOT)
        shownState = stateFit.of(state, box.width() - dotD - th.px(DOT_GAP))
        stateX = box.centerX() - (dotD + th.px(DOT_GAP) + statePaint.measureText(shownState)) / 2
        stateBase = pill.bottom + th.px(STATE_GAP)
        fairyX = (pill.right - box.left) / box.width()
        fairyY = (pill.top - box.top) / box.height()
        placePicture()
    }

    private var shownName = ""
    private var nameX = 0f
    private var nameBase = 0f
    private var shownState = ""
    private var stateX = 0f
    private var stateBase = 0f

    private fun tint() {
        val f = isFocused
        when {
            f -> namePaint.color = INK_ON_LIGHT
            current -> namePaint.color = th.ink
            // Plain text, dimmed: the muted colour (dark), the softened ink (light, as [consoleSecondary]).
            th.mode == Designs.LIGHT -> consoleSecondary(th, namePaint, chosen = false)
            else -> namePaint.color = th.muted
        }
        consoleSecondary(th, statePaint, current)
        dot.color = if (on) th.on else th.inactive
        dot.alpha = if (current || th.mode == Designs.LIGHT) 255 else SOFT_ALPHA
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        tint()
    }

    /** The name's pill is the button: the D-pad's geometry (and Up from the games) aims at it. */
    override fun getFocusedRect(r: android.graphics.Rect) {
        r.set(pill.left.toInt(), pill.top.toInt(), pill.right.toInt(), pill.bottom.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val b = picture.bitmap
        if (b != null) {
            val rad = if (picture.shot) 0f else th.px(12f)
            if (current) image.draw(canvas, b, picRect, rad) else dimmed.draw(canvas, b, picRect, rad, DIM_ALPHA)
        } else if (picture.missing) stub.draw(canvas, current)
        if (current) canvas.drawRoundRect(pill, radius, radius, if (isFocused) lit else idle)
        canvas.drawText(shownName, nameX, nameBase, namePaint)
        if (shownState.isEmpty()) return
        val dotD = th.px(DOT)
        canvas.drawCircle(stateX + dotD / 2, stateBase - th.px(7f), dotD / 2, dot)
        canvas.drawText(shownState, stateX + dotD + th.px(DOT_GAP), stateBase, statePaint)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}

    companion object {
        /** Under the picture: the gap, the pill's height and its inner room, the state's baseline under the pill. */
        const val PILL_GAP = 26f
        const val PILL_H = 64f
        const val PILL_PAD = 32f
        const val STATE_GAP = 36f
        /** The state's dot and the room after it. */
        const val DOT = 10f
        const val DOT_GAP = 10f
        /** The cell under its picture: pill and state line. */
        const val BELOW = PILL_GAP + PILL_H + 48f
    }
}

/**
 * One console of the list (owner 2026-12-06, mockups U1/U2): its name and state line on a calm row; focused white with
 * dark text and „⎚ OK · wechseln“ at its right, the chosen one (the focus went down to its games) a soft fill.
 */
@SuppressLint("ViewConstructor")
class ConsoleRow(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    private val namePaint = textPaint(th.px(28f), th.ink, 500)
    private val nameFit = Fitted(namePaint)
    private val statePaint = textPaint(th.px(21f), th.muted)
    private val stateFit = Fitted(statePaint)
    private val goPaint = textPaint(th.px(20f), SOFT_INK, 400, Paint.Align.RIGHT)
    private val dot = fillPaint(th.inactive)
    private val lit = fillPaint(th.focusSolid ?: th.ink)
    private val chosenFill = fillPaint(th.chosen)
    private val go = t("focus.play.ok_switch")
    private val goW = goPaint.measureText(go)
    private val sign: Drawable? = ctx.getDrawable(R.drawable.ic_input)?.mutate()?.apply { setTint(SOFT_INK) }
    private var name = ""
    private var state = ""
    private var on = false
    private var current = false

    init { radius = th.px(18f) }

    /** Shows [c]; [chosen] = the console the page shows. */
    fun bind(c: Console?, chosen: Boolean) {
        payload = c
        name = c?.name.orEmpty()
        state = c?.let { FocusPlayLogic.stateLine(it) }.orEmpty()
        on = c?.let { FocusPlayLogic.lit(it) } == true
        current = chosen
        contentDescription = listOf(name, state).filter { it.isNotEmpty() }.joinToString(" · ")
        tint()
        invalidate()
    }

    override fun sized() {
        val s = sign ?: return
        val size = th.px(22f).toInt()
        val right = (box.right - th.px(26f) - goW - th.px(8f)).toInt()
        val top = (box.centerY() - size / 2f).toInt()
        s.setBounds(right - size, top, right, top + size)
    }

    private fun tint() {
        val f = isFocused
        namePaint.color = if (f) INK_ON_LIGHT else th.ink
        // Unfocused on the colour field: the muted colour (dark), the softened ink (light; [consoleSecondary]).
        if (f) statePaint.color = SOFT_INK else consoleSecondary(th, statePaint, chosen = true)
        dot.color = if (on) th.on else th.inactive
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        tint()
    }

    override fun onDraw(canvas: Canvas) {
        val f = isFocused
        if (f) canvas.drawRoundRect(box, radius, radius, lit) else if (current) canvas.drawRoundRect(box, radius, radius, chosenFill)
        val x = box.left + th.px(26f)
        val room = box.right - x - th.px(26f) - (if (f) goW + th.px(40f) else 0f)
        val cy = box.centerY()
        canvas.drawText(nameFit.of(name, room), x, cy - th.px(4f), namePaint)
        val dotD = th.px(10f)
        canvas.drawCircle(x + dotD / 2, cy + th.px(21f), dotD / 2, dot)
        canvas.drawText(stateFit.of(state, room - dotD - th.px(10f)), x + dotD + th.px(10f), cy + th.px(28f), statePaint)
        if (f) {
            sign?.draw(canvas)
            canvas.drawText(go, box.right - th.px(26f), cy + th.px(7f), goPaint)
        }
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}

    companion object {
        /** Secondary text on the white focus fill (the mockups' #3a3d44). */
        private const val SOFT_INK = 0xFF3A3D44.toInt()
    }
}

/** The list's chosen console, large at the right (mockups U1/U2): never focused; it follows the list's focus. */
@SuppressLint("ViewConstructor")
class ConsoleStand(ctx: Context, private val th: Theme) : View(ctx), HoldsPictures {
    private val picture = ConsolePicture(ctx, wide = true)
    private val image = RoundImage()
    private val area = RectF()
    private val picRect = RectF()
    private var console: Console? = null

    /** Shows [c] once its picture is decoded (the one before stays until then). */
    fun show(c: Console?) {
        console = c
        if (width > 0) { stub.place(picture, area, c?.short.orEmpty()); load() }
    }

    private val stub = ConsoleStub(th, th.px(40f))

    private fun load() = picture.show(console, width, height) {
        picture.place(area, picRect)
        stub.place(picture, area, console?.short.orEmpty())
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        area.set(0f, 0f, w.toFloat(), h.toFloat())
        load()
    }

    override fun dropPicture() { picture.drop(); invalidate() }

    /** Loads the picture again after [dropPicture]. */
    fun reload() { if (width > 0) load() }

    override fun onDraw(canvas: Canvas) {
        val b = picture.bitmap
        if (b != null) image.draw(canvas, b, picRect, if (picture.shot) 0f else th.px(16f))
        else if (picture.missing) stub.draw(canvas, lit = true)
    }

    override fun hasOverlappingRendering() = false
}

/** How many consoles a carousel that runs out of the screen holds, the chosen one a short bar (mockup S4). */
@SuppressLint("ViewConstructor")
class CarouselDots(ctx: Context, private val th: Theme) : View(ctx) {
    private val on = fillPaint(th.ink)
    private val off = fillPaint(th.ink).apply { alpha = 64 }
    private val r = RectF()
    var count = 0
        set(v) { if (v != field) { field = v; invalidate() } }
    var index = 0
        set(v) { if (v != field) { field = v; invalidate() } }

    override fun onDraw(canvas: Canvas) {
        if (count < 2) return
        val d = th.px(8f)
        val wide = th.px(24f)
        val gap = th.px(10f)
        val total = (count - 1) * (d + gap) + wide
        var x = (width - total) / 2
        val top = (height - d) / 2
        for (i in 0 until count) {
            val w = if (i == index) wide else d
            r.set(x, top, x + w, top + d)
            canvas.drawRoundRect(r, d / 2, d / 2, if (i == index) on else off)
            x += w + gap
        }
    }

    override fun hasOverlappingRendering() = false
}
