package ch.pburkhalter.navitv.ui.focus

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextUtils
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.RoundImage
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.MediaText
import ch.pburkhalter.navitv.ui.stack.Sheet
import ch.pburkhalter.navitv.ui.stack.StackPage

/*
 * The pieces of Fokus's details page in variant E (owner 2026-12-06, mockups `details-e`): the lines of Folgen's
 * Liste, the stills of Bilder and Extras, the season cards of Staffeln, the question before a mark and the toast after
 * it. Texts are laid out when a piece is bound or sized, never while drawing.
 */

/** A watched mark: a dark disc with a light tick (top right of a still or a card). */
private fun drawSeen(canvas: Canvas, th: Theme, cx: Float, cy: Float, disc: Paint, tick: Paint) {
    canvas.drawCircle(cx, cy, th.px(17f), disc)
    canvas.drawLine(cx - th.px(7f), cy, cx - th.px(2f), cy + th.px(5f), tick)
    canvas.drawLine(cx - th.px(2f), cy + th.px(5f), cx + th.px(7f), cy - th.px(5f), tick)
}

/** A bar of how far it is watched, [inset] in from [r]'s sides and [bottom] up from its bottom. */
private fun drawBar(canvas: Canvas, r: RectF, progress: Float, inset: Float, bottom: Float, h: Float, track: Paint, bar: Paint) {
    val x = r.left + inset
    val w = r.width() - 2 * inset
    val y = r.bottom - bottom
    canvas.drawRoundRect(x, y - h, x + w, y, h / 2, h / 2, track)
    canvas.drawRoundRect(x, y - h, x + w * progress, y, h / 2, h / 2, bar)
}

/** The dashed outline of what a mark is about to change (owner 2026-12-06: „die Folgen, die sich ändern, sind umrandet“). */
private fun outlinePaint(th: Theme) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style = Paint.Style.STROKE
    strokeWidth = th.px(2f)
    color = (th.ink and 0xFFFFFF) or 0xC0000000.toInt()
    pathEffect = DashPathEffect(floatArrayOf(th.px(7f), th.px(5f)), 0f)
}

/**
 * One line of Folgen's Liste (mockups 04–10): a season's head (its name, ✓ when watched, how far: „3 von 8 gesehen · F4
 * angefangen“; focused a row's look with the quiet hint „OK · Optionen der Staffel“) or an episode (its still with the
 * bar of a started one and ✓ of a watched one, the number and title, one line of its text, the length or what is left
 * at the right). [rowW] is the line's shape width (its texts are cut to it when bound).
 */
@SuppressLint("ViewConstructor")
internal class EpisodeLine(ctx: Context, th: Theme, private val rowW: Float) : FocusItem(ctx, th) {
    private val round = RoundImage()
    private val placeholder = fillPaint(th.placeholderBottom)
    private val lit = fillPaint(th.veil)
    private val headPaint = textPaint(th.px(28f), th.ink, 600)
    private val headSub = textPaint(th.px(21f), th.muted, 400)
    private val hintPaint = textPaint(th.px(20f), th.muted, 400, Paint.Align.RIGHT)
    private val numPaint = textPaint(th.px(21f), th.muted, 400)
    private val titlePaint = textPaint(th.px(26f), th.ink, 500)
    private val linePaint = textPaint(th.px(21f), th.muted, 300)
    private val lenPaint = textPaint(th.px(21f), th.muted, 400, Paint.Align.RIGHT)
    private val leftPaint = textPaint(th.px(21f), th.ink, 400, Paint.Align.RIGHT)
    private val track = fillPaint(th.track)
    private val bar = fillPaint(th.light)
    private val disc = fillPaint(0x8C000000.toInt())
    private val tickLight = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(3f); color = th.light; strokeCap = Paint.Cap.ROUND }
    private val tickInk = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(2.5f); color = th.ink; strokeCap = Paint.Cap.ROUND }
    private val dashed = outlinePaint(th)
    private val still = RectF()
    private val dash = RectF()
    var image: Bitmap? = null
        set(v) { field = v; invalidate() }
    /** A head (true) or an episode. */
    private var head = false
    private var num = ""
    private var title = ""
    private var line = ""
    private var len = ""
    private var left = false
    private var progress = -1f
    private var seen = false
    /** The head's name width (its ✓ and line follow it). */
    private var headW = 0f
    /** The episode is about to change (the question before a mark). */
    var marked = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** The list's line it shows (set by the list's bind). */
    var lineIndex = -1

    init { radius = th.px(14f) }

    override fun sized() {
        still.set(box.left + th.px(18f), box.centerY() - th.px(57.5f), box.left + th.px(18f + 204f), box.centerY() + th.px(57.5f))
        dash.set(box)
        dash.inset(th.px(3f), th.px(3f))
    }

    /** A season's head: [name], whether every episode is [complete], [state] („3 von 8 gesehen · F4 angefangen“). */
    fun bindHead(name: String, complete: Boolean, state: String) {
        head = true
        payload = null
        request?.cancel()
        image = null
        title = name
        headW = headPaint.measureText(name)
        seen = complete
        line = state
        marked = false
        contentDescription = if (complete) "$name ✓, $state" else "$name, $state"
        invalidate()
    }

    /** An episode ([withText]: one line of its text under the title). */
    fun bindEpisode(it: MediaItem, withText: Boolean, marked: Boolean) {
        head = false
        payload = it
        num = it.episodeNumber.takeIf { n -> n > 0 }?.toString().orEmpty()
        val avail = rowW - th.px(18f + 204f + 28f + 220f)
        title = TextUtils.ellipsize(it.name, titlePaint, avail - numPaint.measureText(num) - th.px(10f), TextUtils.TruncateAt.END).toString()
        line = if (withText) TextUtils.ellipsize(it.overview.orEmpty().replace('\n', ' '), linePaint, avail, TextUtils.TruncateAt.END).toString() else ""
        val rest = MediaText.left(it)
        left = rest.isNotEmpty() && EpisodeLogic.started(it)
        len = if (left) rest else MediaText.runtime(it.runtimeMinutes)
        progress = if (EpisodeLogic.started(it)) it.progress else -1f
        seen = it.played
        this.marked = marked
        contentDescription = it.name
        val w = th.px(204f).toInt()
        loadPicture(it.image(ImageKind.BACKDROP, w), w, th.px(115f).toInt()) { b -> image = b }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val f = isFocused
        if (f) { rimOuter(canvas, box, radius); canvas.drawRoundRect(box, radius, radius, lit) }
        val cy = box.centerY()
        if (head) {
            val x = box.left + th.px(18f)
            canvas.drawText(title, x, cy - (headPaint.ascent() + headPaint.descent()) / 2, headPaint)
            var lx = x + headW + th.px(16f)
            if (seen) {
                val tx = x + headW + th.px(14f)
                canvas.drawLine(tx, cy, tx + th.px(6f), cy + th.px(6f), tickInk)
                canvas.drawLine(tx + th.px(6f), cy + th.px(6f), tx + th.px(17f), cy - th.px(6f), tickInk)
                lx += th.px(32f)
            }
            canvas.drawText(line, lx, cy - (headSub.ascent() + headSub.descent()) / 2, headSub)
            if (f) canvas.drawText(t("focus.season.options_hint"), box.right - th.px(18f), cy - (hintPaint.ascent() + hintPaint.descent()) / 2, hintPaint)
        } else {
            round.drawOr(canvas, image, still, th.px(8f), placeholder)
            if (progress >= 0f) drawBar(canvas, still, progress, th.px(10f), th.px(9f), th.px(4f), track, bar)
            if (seen) drawSeen(canvas, th, still.right - th.px(27f), still.top + th.px(27f), disc, tickLight)
            val tx = still.right + th.px(28f)
            val base = if (line.isEmpty()) cy - (titlePaint.ascent() + titlePaint.descent()) / 2 else cy - th.px(8f)
            var x = tx
            if (num.isNotEmpty()) { canvas.drawText(num, x, base, numPaint); x += numPaint.measureText(num) + th.px(10f) }
            canvas.drawText(title, x, base, titlePaint)
            if (line.isNotEmpty()) canvas.drawText(line, tx, cy + th.px(26f), linePaint)
            val p = if (left) leftPaint else lenPaint
            canvas.drawText(len, box.right - th.px(18f), cy - (p.ascent() + p.descent()) / 2, p)
        }
        if (marked && !f) canvas.drawRoundRect(dash, radius, radius, dashed)
        if (f) rimInner(canvas, box, radius)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}

    companion object {
        const val HEAD_H = 72f
        const val HEAD_SLOT = 82f
        const val ROW_H = 132f
        const val ROW_SLOT = 138f
    }
}

/**
 * A still with two lines under it (Folgen as Bilder, mockup 12; Extras, 17): the focus rim goes round the still only;
 * a started one's bar and a watched one's ✓ on it, or (an extra) a dark badge „▷ 12 Min“ at its bottom left.
 */
@SuppressLint("ViewConstructor")
internal class StillCell(ctx: Context, th: Theme, private val stillW: Float, private val stillH: Float) : FocusItem(ctx, th) {
    private val round = RoundImage()
    private val placeholder = fillPaint(th.placeholderBottom)
    private val numPaint = textPaint(th.px(20f), th.muted, 400)
    private val titlePaint = textPaint(th.px(22f), th.ink, 500)
    private val subPaint = textPaint(th.px(19f), th.muted, 400)
    private val badgePaint = textPaint(th.px(17f), 0xFFF2F3F5.toInt(), 500)
    private val badgeFill = fillPaint(0x99000000.toInt())
    private val playSign = ctx.getDrawable(R.drawable.ic_play_fill)!!.mutate().apply { setTint(0xFFF2F3F5.toInt()) }
    private val track = fillPaint(th.track)
    private val bar = fillPaint(th.light)
    private val disc = fillPaint(0x8C000000.toInt())
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(3f); color = th.light; strokeCap = Paint.Cap.ROUND }
    private val dashed = outlinePaint(th)
    private val still = RectF()
    private val dash = RectF()
    private val badge = RectF()
    var image: Bitmap? = null
        set(v) { field = v; invalidate() }
    private var num = ""
    private var title = ""
    private var sub = ""
    private var badgeText = ""
    private var progress = -1f
    private var seen = false
    var marked = false
        set(v) { if (v == field) return; field = v; invalidate() }

    init { radius = th.px(10f) }

    override fun sized() {
        // The focus and the D-pad's geometry are the still's; the texts hang below it.
        box.bottom = box.top + stillH
        still.set(box)
        dash.set(still)
        dash.inset(-th.px(5f), -th.px(5f))
    }

    /** An episode: its number and title, the length (or what is left; „· gesehen“ once watched). */
    fun bindEpisode(it: MediaItem?, marked: Boolean) {
        payload = it
        num = it?.episodeNumber?.takeIf { n -> n > 0 }?.toString().orEmpty()
        title = cut(it?.name.orEmpty(), titlePaint, stillW - numPaint.measureText(num) - th.px(10f))
        val rest = it?.let { e -> if (EpisodeLogic.started(e)) MediaText.left(e) else "" }.orEmpty()
        sub = it?.let { e -> rest.ifEmpty { MediaText.join(MediaText.runtime(e.runtimeMinutes), if (e.played) t("media.watched") else "") } }.orEmpty()
        progress = it?.takeIf { e -> EpisodeLogic.started(e) }?.progress ?: -1f
        seen = it?.played == true
        badgeText = ""
        this.marked = marked
        contentDescription = it?.name
        load(it)
    }

    /** An extra or a trailer: its name, its kind or length under it, the length on the badge. */
    fun bindExtra(it: MediaItem?) {
        payload = it
        num = ""
        title = cut(it?.name.orEmpty(), titlePaint, stillW)
        val length = it?.runtimeMinutes?.takeIf { m -> m > 0 }?.let { m -> MediaText.runtime(m) }.orEmpty()
        sub = it?.subtitle?.takeIf { s -> s.isNotBlank() } ?: length
        badgeText = length
        badge.setEmpty()
        progress = -1f
        seen = false
        marked = false
        contentDescription = it?.name
        load(it)
    }

    private fun load(it: MediaItem?) {
        val w = stillW.toInt()
        loadPicture(it?.image(ImageKind.BACKDROP, w) ?: it?.image(ImageKind.CARD, w), w, stillH.toInt()) { b -> image = b }
        invalidate()
    }

    private fun cut(s: String, p: android.text.TextPaint, w: Float) = TextUtils.ellipsize(s, p, w, TextUtils.TruncateAt.END).toString()

    override fun onDraw(canvas: Canvas) {
        val f = isFocused
        if (f) rimOuter(canvas, still, radius)
        round.drawOr(canvas, image, still, radius, placeholder)
        if (progress >= 0f) drawBar(canvas, still, progress, th.px(18f), th.px(16f), th.px(5f), track, bar)
        if (seen) drawSeen(canvas, th, still.right - th.px(28f), still.top + th.px(28f), disc, tick)
        if (badgeText.isNotEmpty()) {
            val h = th.px(34f)
            val w = th.px(40f) + badgePaint.measureText(badgeText)
            badge.set(still.left + th.px(16f), still.bottom - th.px(14f) - h, still.left + th.px(16f) + w, still.bottom - th.px(14f))
            canvas.drawRoundRect(badge, h / 2, h / 2, badgeFill)
            val s = th.px(16f).toInt()
            playSign.setBounds((badge.left + th.px(10f)).toInt(), (badge.centerY() - s / 2).toInt(), (badge.left + th.px(10f)).toInt() + s, (badge.centerY() + s / 2).toInt())
            playSign.draw(canvas)
            canvas.drawText(badgeText, badge.left + th.px(32f), badge.centerY() - (badgePaint.ascent() + badgePaint.descent()) / 2, badgePaint)
        }
        if (f) rimInner(canvas, still, radius)
        if (marked && !f) canvas.drawRoundRect(dash, radius + th.px(5f), radius + th.px(5f), dashed)
        val y = still.bottom + th.px(40f)
        var x = still.left
        if (num.isNotEmpty()) { canvas.drawText(num, x, y, numPaint); x += numPaint.measureText(num) + th.px(10f) }
        canvas.drawText(title, x, y, titlePaint)
        canvas.drawText(sub, still.left, y + th.px(30f), subPaint)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
}

/**
 * A season as a card of Staffeln (mockup 13; owner 2026-12-06 smaller, in a grid): its 2:3 picture [picW] wide (screen
 * px, [EpisodeLogic.cardShape]: the dense card, or larger while few seasons fill the row) with how far it is watched in
 * it — a bar at its bottom, ✓ when every episode is watched — and its name and state under it („3 von 8 gesehen“),
 * always, with or without the details beside the grid. Lines and marks grow with the card ([EpisodeLogic.cardGrow]).
 */
@SuppressLint("ViewConstructor")
internal class SeasonCard(ctx: Context, th: Theme, private val picW: Float) : FocusItem(ctx, th) {
    /** 0 at the dense card, 1 at the large one. */
    private val grow = EpisodeLogic.cardGrow(picW / th.px(1f))
    private fun size(small: Float, big: Float) = th.px(EpisodeLogic.lerp(small, big, grow))
    private val picH = picW * EpisodeLogic.CARD_RATIO
    private val round = RoundImage()
    private val placeholder = fillPaint(th.placeholderBottom)
    private val numberPaint = textPaint(size(56f, 72f), th.light, 700, Paint.Align.CENTER)
    private val titlePaint = textPaint(size(22f, 24f), th.ink, 500)
    private val subPaint = textPaint(size(18f, 19f), th.muted, 400)
    private val track = fillPaint(th.track)
    private val bar = fillPaint(th.light)
    private val disc = fillPaint(0x8C000000.toInt())
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(3f); color = th.light; strokeCap = Paint.Cap.ROUND }
    private val numberY = size(20f, 26f)
    private val titleY = size(34f, 44f)
    private val subY = size(61f, 76f)
    private val barInset = size(14f, 20f)
    private val barBottom = size(12f, 16f)
    private val barH = size(4f, 5f)
    private val seenAt = size(24f, 28f)
    private val pic = RectF()
    var image: Bitmap? = null
        set(v) { field = v; invalidate() }
    private var number = ""
    private var title = ""
    private var sub = ""
    private var progress = -1f
    private var seen = false

    init { radius = th.px(10f) }

    override fun sized() {
        box.bottom = box.top + picH
        pic.set(box)
    }

    fun bind(g: SeasonGroup?, name: String, state: String) {
        payload = g
        number = g?.season?.number?.takeIf { it > 0 }?.toString().orEmpty()
        title = TextUtils.ellipsize(name, titlePaint, picW, TextUtils.TruncateAt.END).toString()
        sub = TextUtils.ellipsize(state, subPaint, picW, TextUtils.TruncateAt.END).toString()
        seen = g?.complete == true
        progress = if (g != null && !seen) EpisodeLogic.seasonProgress(g).takeIf { it > 0f } ?: -1f else -1f
        contentDescription = if (seen) "$name ✓, $state" else "$name, $state"
        loadPicture(g?.season?.image, picW.toInt(), picH.toInt()) { b -> image = b }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val f = isFocused
        if (f) rimOuter(canvas, pic, radius)
        round.drawOr(canvas, image, pic, radius, placeholder)
        if (image == null && number.isNotEmpty()) canvas.drawText(number, pic.centerX(), pic.centerY() + numberY, numberPaint)
        if (progress >= 0f) drawBar(canvas, pic, progress, barInset, barBottom, barH, track, bar)
        if (seen) drawSeen(canvas, th, pic.right - seenAt, pic.top + seenAt, disc, tick)
        if (f) rimInner(canvas, pic, radius)
        canvas.drawText(title, pic.left, pic.bottom + titleY, titlePaint)
        canvas.drawText(sub, pic.left, pic.bottom + subY, subPaint)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
}

/**
 * A season as a row of Staffeln's Liste (owner 2026-12-06: „umschaltbar … zwischen den Covern und Liste (mit
 * Fortschrittsbalken)“), in the episode lines' style: its small picture, its name with ✓ once every episode is watched,
 * the state („3 von 5 gesehen · F4 angefangen“) and a bar of how far it is at the right (the row's width is its view's).
 */
@SuppressLint("ViewConstructor")
internal class SeasonRow(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    private val round = RoundImage()
    private val placeholder = fillPaint(th.placeholderBottom)
    private val lit = fillPaint(th.veil)
    private val numberPaint = textPaint(th.px(30f), th.light, 700, Paint.Align.CENTER)
    private val titlePaint = textPaint(th.px(26f), th.ink, 500)
    private val subPaint = textPaint(th.px(21f), th.muted, 400)
    private val track = fillPaint(th.track)
    private val bar = fillPaint(th.light)
    private val tickInk = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(2.5f); color = th.ink; strokeCap = Paint.Cap.ROUND }
    private val pic = RectF()
    var image: Bitmap? = null
        set(v) { field = v; invalidate() }
    private var number = ""
    private var name = ""
    private var title = ""
    private var sub = ""
    private var progress = 0f
    private var seen = false
    private var titleW = 0f

    init { radius = th.px(14f) }

    override fun sized() {
        pic.set(box.left + th.px(18f), box.centerY() - th.px(PIC_H / 2), box.left + th.px(18f + PIC_W), box.centerY() + th.px(PIC_H / 2))
        cut()
    }

    fun bind(g: SeasonGroup?, name: String, state: String) {
        payload = g
        number = g?.season?.number?.takeIf { it > 0 }?.toString().orEmpty()
        this.name = name
        sub = state
        seen = g?.complete == true
        progress = g?.let { EpisodeLogic.seasonProgress(it) } ?: 0f
        contentDescription = if (seen) "$name ✓, $state" else "$name, $state"
        cut()
        loadPicture(g?.season?.image, th.px(PIC_W).toInt(), th.px(PIC_H).toInt()) { b -> image = b }
        invalidate()
    }

    /** The name cut to the room left of the bar (once a size is known). */
    private fun cut() {
        val room = box.width() - th.px(18f + PIC_W + 24f) - th.px(BAR_W + 120f)
        title = if (room > 0) TextUtils.ellipsize(name, titlePaint, room, TextUtils.TruncateAt.END).toString() else name
        titleW = titlePaint.measureText(title)
    }

    override fun onDraw(canvas: Canvas) {
        val f = isFocused
        if (f) { rimOuter(canvas, box, radius); canvas.drawRoundRect(box, radius, radius, lit) }
        val cy = box.centerY()
        round.drawOr(canvas, image, pic, th.px(6f), placeholder)
        if (image == null && number.isNotEmpty()) canvas.drawText(number, pic.centerX(), pic.centerY() + th.px(11f), numberPaint)
        val x = pic.right + th.px(24f)
        canvas.drawText(title, x, cy - th.px(8f), titlePaint)
        if (seen) {
            val tx = x + titleW + th.px(14f)
            val ty = cy - th.px(16f)
            canvas.drawLine(tx, ty, tx + th.px(6f), ty + th.px(6f), tickInk)
            canvas.drawLine(tx + th.px(6f), ty + th.px(6f), tx + th.px(17f), ty - th.px(6f), tickInk)
        }
        canvas.drawText(sub, x, cy + th.px(26f), subPaint)
        val bw = th.px(BAR_W)
        val bx = box.right - th.px(28f) - bw
        val bh = th.px(5f)
        canvas.drawRoundRect(bx, cy - bh / 2, bx + bw, cy + bh / 2, bh / 2, bh / 2, track)
        if (progress > 0f) canvas.drawRoundRect(bx, cy - bh / 2, bx + bw * progress, cy + bh / 2, bh / 2, bh / 2, bar)
        if (f) rimInner(canvas, box, radius)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}

    companion object {
        const val PIC_W = 60f
        const val PIC_H = 90f
        const val ROW_H = 112f
        const val ROW_SLOT = 120f
        private const val BAR_W = 220f
    }
}

/** A line of muted words and bright names („Regie Anna Keller · Mit Lea Brunner, …“, mockup 01); cut at the view's end. */
@SuppressLint("ViewConstructor")
internal class CreditLine(ctx: Context, th: Theme) : View(ctx) {
    private val muted = textPaint(th.px(21f), th.muted, 400)
    private val bright = textPaint(th.px(21f), th.ink, 400)
    private var parts: List<Pair<String, Boolean>> = emptyList()
    private var shown: List<Pair<String, Boolean>> = emptyList()
    private var shownFor = -1

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    /** The parts in order, each a word (false) or a name (true). */
    fun set(p: List<Pair<String, Boolean>>) {
        if (p == parts) return
        parts = p
        shownFor = -1
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (shownFor != width) {
            // Cut where the line ends: the part that crosses it ellipsized, the rest left out.
            val out = ArrayList<Pair<String, Boolean>>()
            var x = 0f
            for ((s, b) in parts) {
                val p = if (b) bright else muted
                val w = p.measureText(s)
                if (x + w <= width) { out += s to b; x += w; continue }
                out += TextUtils.ellipsize(s, p, width - x, TextUtils.TruncateAt.END).toString() to b
                break
            }
            shown = out
            shownFor = width
        }
        var x = 0f
        val base = -muted.ascent()
        for ((s, b) in shown) {
            val p = if (b) bright else muted
            canvas.drawText(s, x, base, p)
            x += p.measureText(s)
        }
    }

    override fun hasOverlappingRendering() = false
}

/**
 * The one question before a mark (owner 2026-12-06, mockups 07 and 10): what it marks, what changes („Die umrandeten
 * Folgen 4 bis 8 bekommen ✓. Folge 4 vergisst ihre Stelle bei 29:46.“), ✓ [confirm] and „Abbrechen“. The page stays
 * as it is behind it — no dim, the episodes that change outlined there — and the sheet stands at the right, under the
 * item it belongs to (or above it when there is no room). Back or „Abbrechen“ close it; [onDone] follows either way.
 */
@SuppressLint("ViewConstructor")
internal class AskSheet(page: StackPage, from: View?, question: String, body: String, confirm: String,
                        private val onDone: () -> Unit, onConfirm: () -> Unit) : Sheet(page, from) {
    private val yes = FButton(context, th, confirm, R.drawable.ic_check)
    private val no = FButton(context, th, t("action.cancel"), centred = true)
    private val bodyLayout: StaticLayout
    private val fill = fillPaint(th.panelSolid)
    private var textTop = 0f
    private var textLeft = 0f

    override val lit: Boolean get() = false

    init {
        measureHole()
        val pad = px(32f)
        val w = px(700f)
        val bodyPaint = textPaint(px(22f), th.mutedSurface, 400)
        bodyLayout = StaticLayout.Builder.obtain(body, 0, body.length, bodyPaint, (w - 2 * pad).toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(px(9f), 1f).setMaxLines(4).setEllipsize(TextUtils.TruncateAt.END).build()
        val h = pad + px(40f) + px(14f) + bodyLayout.height + px(30f) + px(60f) + pad
        val x = th.canvasW * th.scale - th.margin - w
        val below = hole.bottom + px(16f)
        val y = when {
            hole.isEmpty -> (px(1080f) - h) / 2
            below + h <= px(CONTENT_BOTTOM) -> below
            else -> (hole.top - px(16f) - h).coerceAtLeast(px(120f))
        }
        box.set(x, y, x + w, y + h)
        text(textPaint(px(30f), th.ink, 700), x + pad, y + pad + px(30f), w - 2 * pad, text = question)
        textTop = y + pad + px(54f)
        textLeft = x + pad
        val by = y + h - pad - px(60f)
        val yw = yes.wantedWidth(px(60f)) - 2 * yes.pad
        item(yes, x + pad, by, yw, px(60f))
        item(no, x + pad + yw + px(16f), by, no.wantedWidth(px(60f)) - 2 * no.pad + px(24f), px(60f))
        yes.onClick = { page.closeSheet(); onConfirm() }
        no.onClick = { page.closeSheet() }
    }

    override fun onDraw(canvas: Canvas) {
        // No dim: the list stays readable with what changes outlined (the sheet's own panel only).
        canvas.drawRoundRect(box, px(18f), px(18f), fill)
        canvas.save()
        canvas.translate(textLeft, textTop)
        bodyLayout.draw(canvas)
        canvas.restore()
    }

    override fun first(): View = yes

    override fun onClosed() = onDone()
}

/**
 * The note after a change (owner 2026-12-06, mockup 08: „✓ Staffel 2 als gesehen markiert · Weiter mit S3 F1“), at the
 * bottom in the middle for a few seconds; with an action („Rückgängig“ after a film's ✓) that pill takes the focus on
 * Down from the button that made it and OK on it runs the action. Made once with the page; [show] fills it.
 */
@SuppressLint("ViewConstructor")
internal class FocusToast(ctx: Context, private val th: Theme) : FixedLayer(ctx) {
    private val fill = fillPaint(th.panelSolid)
    private val disc = fillPaint(th.ink)
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(3f); color = FocusHeader.FOCUS_INK; strokeCap = Paint.Cap.ROUND
        if (th.focusSolid == null) color = th.light
    }
    private val textPaint = textPaint(th.px(23f), th.ink, 500)
    private val hintPaint = textPaint(th.px(20f), th.mutedSurface, 400)
    /** The action's pill (focusable while the note shows with one). */
    val action = FButton(ctx, th, "", centred = true)
    private var text = ""
    private var hint = ""
    private val pill = RectF()
    private val hide = Runnable { dismiss() }
    private var anim: ValueAnimator? = null
    /** Where the focus goes when the note leaves while its action has it. */
    var onLeave: () -> Unit = {}

    init {
        setWillNotDraw(false)
        alpha = 0f
        visibility = GONE
        // Over the page's lists and their focused lines.
        translationZ = 3f
        item(action, 0f, 0f, th.px(200f), th.px(52f))
        action.visibility = GONE
    }

    /** The note's room: the page's width, [HEIGHT] high (fixed: it is measured only while it shows). */
    private val roomW = th.px(1920f)
    private val roomH = th.px(HEIGHT)

    val showing: Boolean get() = visibility == VISIBLE && action.visibility == VISIBLE

    /** Shows [text] (and the quiet [hint]) for a moment; with [actionLabel] its pill runs [run]. */
    fun show(text: String, hint: String = "", actionLabel: String? = null, run: () -> Unit = {}) {
        this.text = text
        this.hint = if (hint.isEmpty()) "" else "  ·  $hint"
        val h = th.px(64f)
        var w = th.px(28f + 36f + 16f) + textPaint.measureText(text) + hintPaint.measureText(this.hint) + th.px(28f)
        if (actionLabel != null) {
            action.label = actionLabel
            val aw = action.wantedWidth(th.px(48f)) - 2 * action.pad
            w += aw + th.px(12f)
            action.visibility = VISIBLE
            action.onClick = { run(); dismiss() }
            pill.set((roomW - w) / 2, (roomH - h) / 2, (roomW + w) / 2, (roomH + h) / 2)
            move(action, pill.right - th.px(8f) - aw, pill.centerY() - th.px(24f))
            resize(action, aw)
        } else {
            action.visibility = GONE
            pill.set((roomW - w) / 2, (roomH - h) / 2, (roomW + w) / 2, (roomH + h) / 2)
        }
        visibility = VISIBLE
        fade(1f)
        removeCallbacks(hide)
        postDelayed(hide, if (actionLabel != null) ACTION_MS else SHOW_MS)
        invalidate()
    }

    /** Hides the note (its action leaves the focus first). */
    fun dismiss() {
        removeCallbacks(hide)
        if (visibility != VISIBLE) return
        if (action.isFocused) onLeave()
        action.visibility = GONE
        fade(0f)
    }

    private fun fade(to: Float) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(alpha, to).setDuration(FADE_MS).apply {
            addUpdateListener { alpha = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { if (to == 0f && anim === animation) visibility = GONE }
            })
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (text.isEmpty()) return
        val r = pill.height() / 2
        canvas.drawRoundRect(pill, r, r, fill)
        val cx = pill.left + th.px(28f) + th.px(18f)
        val cy = pill.centerY()
        canvas.drawCircle(cx, cy, th.px(18f), disc)
        canvas.drawLine(cx - th.px(7f), cy, cx - th.px(2f), cy + th.px(5f), tick)
        canvas.drawLine(cx - th.px(2f), cy + th.px(5f), cx + th.px(7f), cy - th.px(5f), tick)
        val x = cx + th.px(18f + 16f)
        val base = cy - (textPaint.ascent() + textPaint.descent()) / 2
        canvas.drawText(text, x, base, textPaint)
        if (hint.isNotEmpty()) canvas.drawText(hint, x + textPaint.measureText(text), base, hintPaint)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hide)
        anim?.cancel()
        super.onDetachedFromWindow()
    }

    companion object {
        const val HEIGHT = 100f
        private const val SHOW_MS = 4_000L
        private const val ACTION_MS = 6_000L
        private const val FADE_MS = 160L
    }
}
