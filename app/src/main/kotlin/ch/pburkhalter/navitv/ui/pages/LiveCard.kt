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
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.nav.StartEntry
import ch.pburkhalter.navitv.summary.ArtShape
import ch.pburkhalter.navitv.summary.DestinationSummary
import ch.pburkhalter.navitv.summary.SummaryAction
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.RoundImage
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.kit.withAlpha

/**
 * Start's live cards (`ui.startStyle` "cards", docs/design.md → Start, docs/navigation.md → Start): one live
 * card per Start entry, the owner's card system (2026-11-28, variant A „gemeinsames Raster“: card_varianten.py,
 * card_interaktiv.py, wetterkarten.py): every card has the same structure on the same lines, whatever it shows. The
 * header (the destination, bold, and the status line, muted), the picture stage (a wide picture cropped to fill it, or
 * Musik's square cover over a blurred copy of its art; Ansehen's progress inside its bottom over a soft shade), the main and the
 * second line below it,
 * and the action row: one wide button (Ansehen „Weiter ansehen ›“, Spielen „Konsole öffnen ›“, Zuhause without
 * favourites „Favoriten wählen ›“), three spaced transport buttons on one surface (Musik) or two mini tiles (Zuhause: label, live value, ›). Data from the
 * [ch.pburkhalter.navitv.summary.SummaryPoller] (Zuhause's stage is its weather picture, its main line the temperature). Without data: the header with the Start subtitle and
 * the destination's own art on the stage, no lines and no row. Colours and controls as before that layout (owner
 * 2026-11-28: „farblich wie zuvor“): the card `chosen`, texts ink and `muted`, controls `calm`, focused `focus_fill`
 * with the rim, an active mini tile `primary`.
 *
 * Views: this layer holds the card ([face], one drawing view: all its content in one display list) and the row's
 * controls (small items on top). The layer reaches [room] beyond the card's shape, so the focus rim is never clipped.
 * A data change redraws the face, and a control only when its action changed. Keys: Left/Right on the card go to the next card ([neighbour]), Down enters the row (⏯ on Musik),
 * Left/Right move along it and past its ends to the neighbouring card, Up returns to the card (Back too:
 * [StartScreen.onBack]).
 */
@SuppressLint("ViewConstructor")
class LiveCard(
    ctx: Context, private val th: Theme, val entry: StartEntry, private val index: Int,
    /** The card's shape (px, without the room around it). */
    private val w: Float, private val h: Float,
    /** The face of the card [d] places to the side (−1 left, +1 right), or null at the ends. */
    private val neighbour: (Int) -> View?,
    /** OK on an inner control: its [SummaryAction.id] for [entry]'s summary. */
    private val perform: (String, String) -> Unit,
    /** The stage's picture came (or failed): Start checks whether it is loaded. */
    private val onPicture: () -> Unit,
) : FixedLayer(ctx) {
    val face = Face()
    /** Room around the card's shape (px) for its focus rim. */
    val room: Int = face.pad
    private val ctrl = ArrayList<LiveControl>()
    /** The inner controls, in order (reachable with Down from [face]). */
    val controls: List<View> get() = ctrl

    init {
        val fp = (room - face.pad).toFloat()
        put(face, fp, fp, w + 2 * face.pad, h + 2 * face.pad)
        keys(face) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { neighbour(-1)?.requestFocus(); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { neighbour(1)?.requestFocus(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { downTarget()?.requestFocus(); true }
                else -> false
            }
        }
    }

    /** The card is laid out and its stage's picture is there (or there is none, or it failed). */
    val pictureLoaded: Boolean get() = face.pictureLoaded

    private fun hasTransport(actions: List<SummaryAction>) =
        entry.key == "music" && actions.size == 3 && actions.none { it.tile }

    /** ⏮ ⏯ ⏭: the middle one; otherwise the first control. */
    private fun downTarget(): View? = if (ctrl.size == 3 && ctrl.none { it.action.tile }) ctrl[1] else ctrl.firstOrNull()

    /** Live data arrived; null = nothing to show (the destination's art and subtitle). */
    fun bind(s: DestinationSummary?) {
        face.bind(s)
        val acts = s?.actions.orEmpty()
        if (acts.map { it.id to it.tile } == ctrl.map { it.action.id to it.action.tile }) {
            acts.forEachIndexed { i, a -> ctrl[i].action = a }
            return
        }
        // Other controls (first data, or the summary changed its kind): made again, the focus keeps its place.
        val focusAt = ctrl.indexOfFirst { it.isFocused }
        ctrl.forEach { removeView(it) }
        ctrl.clear()
        val o = room.toFloat()
        val slots = slots(acts)
        acts.forEachIndexed { i, a ->
            val c = LiveControl(context, a, slots[i].kind)
            val r = slots[i].shape
            item(c, o + r.left, o + r.top, r.width(), r.height())
            ctrl += c
        }
        if (focusAt >= 0) (ctrl.getOrNull(minOf(focusAt, ctrl.size - 1)) ?: face).requestFocus()
    }

    private class Slot(val kind: Int, val shape: RectF)

    /**
     * The action row's controls in card coordinates (card_interaktiv.py): mini tiles side by side across the row, one
     * wide button, or the music transport with a slightly wider middle button.
     */
    private fun slots(acts: List<SummaryAction>): List<Slot> {
        val n = acts.size
        if (n == 0) return emptyList()
        val top = th.px(ROW_TOP)
        val bottom = top + th.px(ROW_H)
        val side = th.px(ROW_SIDE)
        if (acts.all { it.tile }) {
            val gap = th.px(TILE_GAP)
            val tw = (w - 2 * side - (n - 1) * gap) / n
            return List(n) { i -> Slot(TILE, RectF(side + i * (tw + gap), top, side + i * (tw + gap) + tw, bottom)) }
        }
        if (n == 1) return listOf(Slot(WIDE, RectF(side, top, w - side, bottom)))
        if (hasTransport(acts)) {
            val inset = th.px(TRANSPORT_INSET)
            val gap = th.px(TRANSPORT_GAP)
            val left = side + inset
            val right = w - left
            val sideWidth = (right - left - 2 * gap) / (2 + TRANSPORT_MAIN_RATIO)
            return listOf(
                Slot(KEY_SEGMENT, RectF(left, top + inset, left + sideWidth, bottom - inset)),
                Slot(KEY_MAIN, RectF(left + sideWidth + gap, top + inset, right - sideWidth - gap, bottom - inset)),
                Slot(KEY_SEGMENT, RectF(right - sideWidth, top + inset, right, bottom - inset)),
            )
        }
        val d = th.px(KEY)
        // 117 apart, closer on a narrow card so the outer keys keep the row's side room.
        val pitch = minOf(th.px(KEY_PITCH), (w - 2 * side - d) / maxOf(1, n - 1))
        val cy = top + th.px(ROW_H) / 2
        return List(n) { i ->
            val cx = w / 2 + (i - (n - 1) / 2f) * pitch
            Slot(KEY_ROUND, RectF(cx - d / 2, cy - d / 2, cx + d / 2, cy + d / 2))
        }
    }

    // ---- the card ---------------------------------------------------------------------------------------------------

    /**
     * The card itself: the header, the picture stage, the two lines. Everything is placed when the data or the size
     * changes ([place]); drawing only draws (texts are cut once per text and width: [Fitted]).
     */
    inner class Face : FocusItem(context, th) {
        private var s: DestinationSummary? = null
        private val bg = fillPaint(th.chosen)
        private val transportSurface = fillPaint(withAlpha(th.calm, 0x32))
        private val titleFit = Fitted(textPaint(th.px(TITLE_SIZE), th.ink, 700))
        private val statusFit = Fitted(textPaint(th.px(STATUS_SIZE), th.muted))
        private val mainFit = Fitted(textPaint(th.px(MAIN_SIZE), th.ink, 700))
        private val detailFit = Fitted(textPaint(th.px(DETAIL_SIZE), th.muted))
        private val round = RoundImage()
        private val roundCover = RoundImage()
        private val coverBox = RectF()
        private var cover: Bitmap? = null
        private val coverShade = fillPaint(0x26000000)
        private val placeholder = fillPaint(th.calm)
        private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        private val track = fillPaint(th.calm)
        private val bar = fillPaint(th.light)
        private val pic = RectF()
        private var picture: Bitmap? = null
        private var pictureKey = ""
        private var pictureReq: Images.Request? = null
        private var coverReq: Images.Request? = null
        private var loadingPicture = false
        val pictureLoaded: Boolean get() = box.width() > 0f && !loadingPicture

        init {
            radius = th.startRadius
            contentDescription = entry.title
            fairyX = 0.94f
            fairyY = 0.03f
            fairyScale = 0.55f
        }

        fun bind(sum: DestinationSummary?) {
            s = sum
            contentDescription = if (sum == null) entry.title else listOf(entry.title, sum.status, sum.title, sum.detail).filter { it.isNotEmpty() }.joinToString(", ")
            place()
            invalidate()
        }

        override fun sized() = place()

        /** Full-width artwork stage and, for albums, the centered square foreground. */
        private fun place() {
            if (box.width() <= 0f) return
            val l = box.left + th.px(P)
            val t = box.top + th.px(STAGE_TOP)
            val sh = th.px(STAGE_H)
            pic.set(l, t, box.right - th.px(P), t + sh)
            val half = minOf(pic.width() * .48f, sh * .88f) / 2
            coverBox.set(pic.centerX() - half, pic.centerY() - half, pic.centerX() + half, pic.centerY() + half)
            shade.shader = LinearGradient(0f, pic.top + pic.height() * 0.45f, 0f, pic.bottom,
                th.shadeBottom and 0xFFFFFF, th.shadeBottom, Shader.TileMode.CLAMP)
            loadPicture()
        }

        /**
         * The content's picture, else the destination's art, at the stage's size. A new picture replaces the shown one
         * once it is decoded (a newer summary after the first: no placeholder in between, owner 2026-11-28).
         */
        private fun loadPicture() {
            val url = s?.image ?: art()
            val pw = pic.width().toInt()
            val ph = pic.height().toInt()
            val cw = coverBox.width().toInt().coerceAtLeast(1)
            val album = s?.imageShape == ArtShape.ALBUM && s?.image != null
            val align = s?.imageAlignX ?: 0.5f
            val key = if (url == null || pw <= 0 || ph <= 0) "" else "$url@$pw×$ph@$align@$album"
            if (key == pictureKey) return
            pictureKey = key
            pictureReq?.cancel()
            coverReq?.cancel()
            pictureReq = null
            coverReq = null
            loadingPicture = key.isNotEmpty()
            if (key.isEmpty() || url == null) {
                picture = null
                cover = null
                return
            }
            var pending = if (album) 2 else 1
            var background: Bitmap? = null
            var foreground: Bitmap? = null
            fun publish() {
                if (pictureKey != key || --pending != 0) return
                picture = background
                cover = foreground
                loadingPicture = false
                invalidate()
                onPicture()
            }
            pictureReq = Images.load(url, pw, ph, alignX = align, blur = album) {
                background = it
                publish()
            }
            if (album) coverReq = Images.load(url, cw, cw) {
                foreground = it
                publish()
            }
        }

        /** The destination's own art whole (the design's `start_art`), else its Start card's crop, else the card cycle. */
        private fun art(): String? = (th.startArtOf(entry.key)?.let { th.art[it] } ?: th.startCardOf(entry.key))?.let { Images.ASSET + it }
            ?: th.tileArtUrl(index)

        /** The card left Start (another look or other entries): nothing is fetched for it any more. */
        override fun onDetachedFromWindow() {
            pictureReq?.cancel(); pictureReq = null; pictureKey = ""; picture = null
            coverReq?.cancel(); coverReq = null; cover = null; loadingPicture = false
            super.onDetachedFromWindow()
        }

        /** Back in the window: its picture again. */
        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (pictureKey.isEmpty()) place()
        }

        override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
            canvas.drawRoundRect(r, radius, radius, bg)
            val x = r.left + th.px(P)
            val tw = r.width() - 2 * th.px(P)
            val sum = s
            line(canvas, titleFit, entry.title, x, r.top, TITLE_TOP, TITLE_SIZE, tw)
            line(canvas, statusFit, sum?.status?.ifEmpty { null } ?: entry.subtitle, x, r.top, STATUS_TOP, STATUS_SIZE, tw)
            val rad = th.keyRadius
            round.drawOr(canvas, picture, pic, rad, placeholder)
            cover?.let {
                canvas.drawRoundRect(pic, rad, rad, coverShade)
                roundCover.draw(canvas, it, coverBox, rad * .65f)
            }
            sum ?: return
            // Ansehen's progress (a wide picture; Musik's cover shows none, as the renderings).
            if (sum.progress >= 0f && sum.imageShape == ArtShape.WIDE) {
                canvas.drawRoundRect(pic, rad, rad, shade)
                val l = pic.left + th.px(20f)
                val rr = pic.right - th.px(20f)
                val y = pic.bottom - th.px(12f)
                val hh = th.px(5f)
                canvas.drawRoundRect(l, y - hh, rr, y, hh / 2, hh / 2, track)
                canvas.drawRoundRect(l, y - hh, l + (rr - l) * sum.progress.coerceIn(0f, 1f), y, hh / 2, hh / 2, bar)
            }
            line(canvas, mainFit, sum.title, x, r.top, MAIN_TOP, MAIN_SIZE, tw)
            line(canvas, detailFit, sum.detail, x, r.top, DETAIL_TOP, DETAIL_SIZE, tw)
            if (hasTransport(sum.actions)) {
                val side = th.px(ROW_SIDE)
                val top = r.top + th.px(ROW_TOP)
                canvas.drawRoundRect(r.left + side, top, r.right - side, top + th.px(ROW_H),
                    th.coverRadius, th.coverRadius, transportSurface)
            }
        }

        /** A text whose top (the design's Pillow position) is [top] below the card's [y]. */
        private fun line(canvas: Canvas, f: Fitted, text: String, x: Float, y: Float, top: Float, size: Float, width: Float) {
            if (text.isNotEmpty()) canvas.drawText(f.of(text, width), x, y + th.px(top + size * ASCENT), f.paint)
        }
    }

    // ---- the action row ---------------------------------------------------------------------------------------------

    /**
     * A control of the action row: a wide button (label, ›), a transport key (⏮ ⏯ ⏭: ink glyphs) or a mini tile (label, live value, ›): `calm` on the card, `focus_fill` with the rim when focused, a mini tile that is on
     * `primary`. OK shows the expected result at once (⏯ the other glyph, a tile that switches its state) and runs the
     * action; the next summary brings the real state.
     */
    private inner class LiveControl(ctx: Context, a: SummaryAction, private val kind: Int) : FocusItem(ctx, th) {
        private val idle = fillPaint(th.calm)
        private val focusFill = fillPaint(th.focusFill)
        private val on = fillPaint(th.primary)
        private val glyph = fillPaint(th.ink)
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(3f); color = th.ink }
        private val labelFit = Fitted(textPaint(th.px(if (kind == TILE) TILE_LABEL else BUTTON_LABEL), if (kind == TILE) th.muted else th.ink, if (kind == TILE) 400 else 700))
        /** The wide button's label at the size that fits it whole (owner 2026-11-29: never cut), set by [fitLabel]. */
        private val wideLabel = textPaint(th.px(BUTTON_LABEL), th.ink, 700)
        private val valueFit = Fitted(textPaint(th.px(TILE_VALUE), th.ink, 700))
        private val chevron = textPaint(th.px(if (kind == TILE) TILE_CHEVRON else BUTTON_CHEVRON), th.ink, align = Paint.Align.RIGHT)
        private val path = Path()
        private var pathFor = ""

        var action: SummaryAction = a
            set(v) { if (v == field) return; val relabel = v.label != field.label; field = v; describe(); if (relabel) fitLabel(); invalidate() }

        init {
            fairyX = 0.9f
            fairyY = 0.08f
            fairyScale = 0.38f
            describe()
            onClick = { optimistic(); perform(entry.key, action.id) }
        }

        private fun describe() {
            val a = action
            contentDescription = if (a.tile) "${a.label}: ${a.state}" else a.label
        }

        /** The expected result at once: ⏯ the other glyph, a tile that switches (not one that opens) its state. */
        private fun optimistic() {
            val a = action
            action = when {
                a.tile && !a.opens -> a.copy(active = !a.active)
                a.icon == "pause" -> a.copy(icon = "play_fill")
                a.icon == "play_fill" -> a.copy(icon = "pause")
                else -> a
            }
        }

        override fun sized() {
            radius = when (kind) {
                KEY_ROUND -> box.height() / 2
                KEY_SEGMENT, KEY_MAIN -> (th.coverRadius - th.px(TRANSPORT_INSET)).coerceAtLeast(0f)
                else -> th.coverRadius
            }
            pathFor = ""
            fitLabel()
        }

        /**
         * The wide button's label whole: its size (23) unless the button is too narrow for it, then as much smaller as it
         * needs; a mini tile's label shrinks down to three quarters before the rest is cut (a favourite's own name).
         */
        private fun fitLabel() {
            if (box.width() <= 0f) return
            when (kind) {
                WIDE -> {
                    val room = box.width() - 2 * th.px(BUTTON_PAD) - th.px(BUTTON_CHEVRON)
                    wideLabel.textSize = th.px(BUTTON_LABEL)
                    val need = wideLabel.measureText(action.label)
                    if (need > room) wideLabel.textSize = th.px(BUTTON_LABEL) * room / need
                }
                TILE -> {
                    val room = box.width() - 2 * th.px(TILE_PAD) - th.px(TILE_CHEVRON)
                    val p = labelFit.paint
                    p.textSize = th.px(TILE_LABEL)
                    val need = p.measureText(action.label)
                    if (need > room) p.textSize = th.px(TILE_LABEL) * maxOf(0.75f, room / need)
                    labelFit.reset()
                }
            }
        }

        override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
            val a = action
            val fill = when {
                kind == KEY_MAIN || (a.tile && a.active) -> on
                focused -> focusFill
                else -> idle
            }
            canvas.drawRoundRect(r, radius, radius, fill)
            when (kind) {
                TILE -> {
                    val x = r.left + th.px(TILE_PAD)
                    val cw = r.right - th.px(TILE_PAD)
                    val tw = cw - x - th.px(TILE_CHEVRON)
                    canvas.drawText(labelFit.of(a.label, tw), x, r.top + th.px(TILE_LABEL_TOP + TILE_LABEL * ASCENT), labelFit.paint)
                    canvas.drawText(valueFit.of(a.state, tw), x, r.top + th.px(TILE_VALUE_TOP + TILE_VALUE * ASCENT), valueFit.paint)
                    canvas.drawText(CHEVRON, cw, r.top + th.px(TILE_CHEVRON_TOP + TILE_CHEVRON * ASCENT), chevron)
                }
                WIDE -> {
                    val x = r.left + th.px(BUTTON_PAD)
                    val cw = r.right - th.px(BUTTON_PAD)
                    canvas.drawText(a.label, x, r.top + th.px(BUTTON_LABEL_TOP + BUTTON_LABEL * ASCENT), wideLabel)
                    canvas.drawText(CHEVRON, cw, r.top + th.px(BUTTON_CHEVRON_TOP + BUTTON_CHEVRON * ASCENT), chevron)
                }
                else -> {
                    if (pathFor != a.icon) glyphPath(a.icon, r)
                    canvas.drawPath(path, glyph)
                    if (a.icon == "skip_previous" || a.icon == "skip_next") {
                        // The bar beside the triangle (card_interaktiv.audio: 3 px, 26 px tall, 11 px from the centre).
                        val bx = r.centerX() + th.px(if (a.icon == "skip_next") 11f else -11f)
                        canvas.drawLine(bx, r.centerY() - th.px(13f), bx, r.centerY() + th.px(13f), stroke)
                    }
                }
            }
        }

        /** The key's glyph around [r]'s centre (card_interaktiv.audio's polygons; made once per icon and size). */
        private fun glyphPath(icon: String, r: RectF) {
            pathFor = icon
            path.reset()
            val cx = r.centerX()
            val cy = r.centerY()
            fun pt(dx: Float, dy: Float, first: Boolean = false) =
                if (first) path.moveTo(cx + th.px(dx), cy + th.px(dy)) else path.lineTo(cx + th.px(dx), cy + th.px(dy))
            fun bar(l: Float, rr: Float) = path.addRect(cx + th.px(l), cy - th.px(14f), cx + th.px(rr), cy + th.px(14f), Path.Direction.CW)
            when (icon) {
                "skip_previous" -> { pt(8f, -13f, true); pt(8f, 13f); pt(-8f, 0f); path.close() }
                "skip_next" -> { pt(-8f, -13f, true); pt(-8f, 13f); pt(8f, 0f); path.close() }
                "pause" -> { bar(-10f, -3f); bar(3f, 10f) }
                else -> { pt(-7f, -16f, true); pt(-7f, 16f); pt(14f, 0f); path.close() }
            }
        }
    }

    /**
     * Up from a control returns to the card; Left/Right move between the controls, and past the first or last one to
     * the neighbouring card (owner 2026-11-25: the focus was caught in ⏮ ⏯ ⏭ or the light tiles until Up).
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            val i = ctrl.indexOfFirst { it.isFocused }
            if (i >= 0) when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> { face.requestFocus(); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> return true
                KeyEvent.KEYCODE_DPAD_LEFT -> { (ctrl.getOrNull(i - 1) ?: neighbour(-1))?.requestFocus(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { (ctrl.getOrNull(i + 1) ?: neighbour(1))?.requestFocus(); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        /** A control's look: mini tile, wide button, or transport key. */
        private const val TILE = 0
        private const val WIDE = 1
        private const val KEY_ROUND = 2
        private const val KEY_SEGMENT = 3
        private const val KEY_MAIN = 4
        private const val CHEVRON = "›"
        /** Pillow places a text by its ascender line: the baseline is this share of the size below it (Arial). */
        private const val ASCENT = 0.905f
        /** Design px (card_varianten.py, wetterkarten.py): the side padding, the header, the stage, the two lines. */
        private const val P = 28f
        private const val TITLE_TOP = 27f
        private const val TITLE_SIZE = 28f
        private const val STATUS_TOP = 64f
        private const val STATUS_SIZE = 21f
        private const val STAGE_TOP = 105f
        private const val STAGE_H = 198f
        private const val MAIN_TOP = 320f
        private const val MAIN_SIZE = 29f
        private const val DETAIL_TOP = 359f
        private const val DETAIL_SIZE = 21f
        /** The action row (card_interaktiv.py): its top, height and side padding; keys, tiles and the wide button. */
        private const val ROW_TOP = 446f
        private const val ROW_H = 76f
        private const val ROW_SIDE = 24f
        private const val KEY = 64f
        private const val KEY_PITCH = 117f
        private const val TRANSPORT_INSET = 5f
        private const val TRANSPORT_GAP = 12f
        private const val TRANSPORT_MAIN_RATIO = 1.25f
        private const val TILE_GAP = 12f
        private const val TILE_PAD = 15f
        private const val TILE_LABEL = 18f
        private const val TILE_LABEL_TOP = 9f
        private const val TILE_VALUE = 23f
        private const val TILE_VALUE_TOP = 37f
        private const val TILE_CHEVRON = 25f
        private const val TILE_CHEVRON_TOP = 28f
        private const val BUTTON_PAD = 18f
        private const val BUTTON_LABEL = 23f
        private const val BUTTON_LABEL_TOP = 24f
        private const val BUTTON_CHEVRON = 29f
        private const val BUTTON_CHEVRON_TOP = 19f
    }
}
