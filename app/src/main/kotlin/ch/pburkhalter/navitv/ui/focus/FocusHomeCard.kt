package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.data.Backgrounds
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.nav.StartEntry
import ch.pburkhalter.navitv.summary.ArtShape
import ch.pburkhalter.navitv.summary.DestinationSummary
import ch.pburkhalter.navitv.summary.HomeSummary
import ch.pburkhalter.navitv.summary.SummaryAction
import ch.pburkhalter.navitv.summary.WatchSummary
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.pages.Fitted
import ch.pburkhalter.navitv.ui.pages.FixedLayer
import ch.pburkhalter.navitv.ui.pages.FocusItem
import ch.pburkhalter.navitv.ui.pages.RoundImage
import ch.pburkhalter.navitv.ui.pages.fillPaint
import ch.pburkhalter.navitv.ui.pages.keys
import ch.pburkhalter.navitv.ui.pages.textPaint

/**
 * Fokus's live card (mockup `home_live_einheitlich`): Klar's card system kept minimal: a faint card, the destination
 * and its status (a dot in the accent while something plays), the picture stage, two lines and the action row, where
 * every action has one shape ([FButton] pills with a leading sign, [FRound] for ⏮ ⏯ ⏭). Musik's stage is its cover in
 * the middle of a full-width copy of itself, decoded small, blurred once on a worker and stretched (nothing per frame). Keys as
 * Klar's: Left/Right on the card to the next card, Down into the row, Left/Right along it and past its ends to the
 * neighbouring card, Up back to the card.
 */
@SuppressLint("ViewConstructor")
internal class FocusLiveCard(
    ctx: Context, private val th: Theme, val entry: StartEntry, private val index: Int,
    private val w: Float, private val h: Float,
    private val neighbour: (Int) -> View?,
    private val perform: (String, String) -> Unit,
    private val onPicture: () -> Unit,
    /** The card or one of its controls took the focus: its picture's url (the page's colour field). */
    private val onFocused: (String?) -> Unit,
) : FixedLayer(ctx) {
    val face = Face()
    val room: Int = face.pad
    private val ctrl = ArrayList<FButton>()
    private var acts: List<SummaryAction> = emptyList()
    val controls: List<View> get() = ctrl
    val pictureLoaded: Boolean get() = face.pictureLoaded

    init {
        put(face, 0f, 0f, w + 2 * face.pad, h + 2 * face.pad)
        keys(face) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { neighbour(-1)?.requestFocus(); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { neighbour(1)?.requestFocus(); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { downTarget()?.requestFocus(); true }
                else -> false
            }
        }
    }

    /** ⏮ ⏯ ⏭: the middle one; otherwise the first control. */
    private fun downTarget(): View? = if (ctrl.size == 3 && acts.none { it.tile }) ctrl[1] else ctrl.firstOrNull()

    fun bind(s: DestinationSummary?) {
        face.bind(s)
        val list = s?.actions.orEmpty()
        if (list.map { it.id to it.tile } == acts.map { it.id to it.tile }) {
            acts = list
            list.forEachIndexed { i, a -> dress(ctrl[i], a) }
            return
        }
        val focusAt = ctrl.indexOfFirst { it.isFocused }
        ctrl.forEach { removeView(it) }
        ctrl.clear()
        acts = list
        val o = room.toFloat()
        val top = h - th.px(PAD) - th.px(ROW_H)
        val rowH = th.px(ROW_H)
        val side = th.px(PAD)
        val n = list.size
        list.forEachIndexed { i, a ->
            val c: FButton
            if (n > 1 && list.none { it.tile }) {
                // Round keys of the row's height, 12 apart, around the card's centre.
                val pitch = rowH + th.px(KEY_GAP)
                val cx = w / 2 + (i - (n - 1) / 2f) * pitch
                c = FRound(context, th, 0, a.label)
                item(c, o + cx - rowH / 2, o + top, rowH, rowH)
            } else {
                val gap = th.px(KEY_GAP)
                val bw = (w - 2 * side - (n - 1) * gap) / n
                c = FButton(context, th, a.label, 0)
                item(c, o + side + i * (bw + gap), o + top, bw, rowH)
            }
            dress(c, a)
            c.onClick = { optimistic(c, i); perform(entry.key, acts[i].id) }
            ctrl += c
        }
        if (focusAt >= 0) (ctrl.getOrNull(minOf(focusAt, ctrl.size - 1)) ?: face).requestFocus()
    }

    /** A control shows its action: the sign, the label (pills), the accent when a favourite is on. */
    private fun dress(c: FButton, a: SummaryAction) {
        c.icon = signOf(a)
        if (c !is FRound) c.label = a.label
        c.contentDescription = if (a.tile && a.state.isNotEmpty()) "${a.label}: ${a.state}" else a.label
        c.on = a.tile && a.active
    }

    /** The expected result at once: ⏯ the other sign, a favourite that switches (not one that opens) its state. */
    private fun optimistic(c: FButton, i: Int) {
        val a = acts.getOrNull(i) ?: return
        val b = when {
            a.icon == "pause" -> a.copy(icon = "play_fill")
            a.icon == "play_fill" -> a.copy(icon = "pause")
            a.tile && !a.opens -> a.copy(active = !a.active)
            else -> return
        }
        acts = acts.toMutableList().also { it[i] = b }
        dress(c, b)
    }

    /** The sign of an action: the player's keys by their icon, the others by what they do. */
    private fun signOf(a: SummaryAction): Int = when {
        a.icon == "skip_previous" -> R.drawable.ic_skip_previous
        a.icon == "skip_next" -> R.drawable.ic_skip_next
        a.icon == "pause" -> R.drawable.ic_pause
        a.icon == "play_fill" -> R.drawable.ic_play_fill
        a.id.startsWith(WatchSummary.RESUME) -> R.drawable.ic_play_fill
        a.id.startsWith(WatchSummary.DETAILS) -> R.drawable.ic_info
        a.id == HomeSummary.PICK -> R.drawable.ic_home_star
        a.tile -> when (HomeRepo.state(a.id.removePrefix(HomeSummary.OPEN))?.kind) {
            DeviceKind.LIGHT -> R.drawable.ic_home_light
            DeviceKind.COVER -> R.drawable.ic_home_cover
            DeviceKind.CLIMATE -> R.drawable.ic_home_climate
            DeviceKind.FAN -> R.drawable.ic_home_fan
            DeviceKind.MEDIA -> R.drawable.ic_home_media
            DeviceKind.SWITCH -> R.drawable.ic_home_switch
            DeviceKind.SCENE, DeviceKind.SCRIPT, DeviceKind.BUTTON, null -> R.drawable.ic_home_scene
            else -> R.drawable.ic_home_device
        }
        entry.key == "play" -> R.drawable.ic_sports_esports
        else -> 0
    }

    /** Up from a control returns to the card; Left/Right along the row and past its ends to the next card. */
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

    /** The card: header, stage, two lines. Placed when the data or the size changes; drawing only draws. */
    inner class Face : FocusItem(context, th) {
        private var s: DestinationSummary? = null
        private val bg = fillPaint(th.panel)
        /** The glass's light edge (owner 2026-12-01: „beide Glas, helle etwas prägnanter“). */
        private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(1.5f); color = th.glassLine }
        private val titleFit = Fitted(textPaint(th.px(28f), th.ink, 600))
        private val statusFit = Fitted(textPaint(th.px(20f), th.muted))
        private val mainFit = Fitted(textPaint(th.px(27f), th.ink, 500))
        private val detailFit = Fitted(textPaint(th.px(20f), th.muted))
        private val dot = fillPaint(th.on)
        private val round = RoundImage()
        private val wash = RoundImage()
        private val placeholder = fillPaint(th.calm)
        private val veil = fillPaint(0x52000000)
        private val track = fillPaint(0x40FFFFFF)
        private val bar = fillPaint(th.light)
        private val stage = RectF()
        private val cover = RectF()
        private var picture: Bitmap? = null
        private var tiny: Bitmap? = null
        private var pictureKey = ""
        private var pictureReq: Images.Request? = null
        private var tinyReq: Images.Request? = null
        private var playing = false
        var url: String? = null
            private set
        val pictureLoaded: Boolean get() = box.width() > 0f && pictureReq == null

        init {
            radius = th.px(18f)
            contentDescription = entry.title
            fairyX = 0.94f
            fairyY = 0.03f
            fairyScale = 0.55f
        }

        fun bind(sum: DestinationSummary?) {
            s = sum
            playing = sum?.actions?.any { it.icon == "pause" } == true
            contentDescription = if (sum == null) entry.title else listOf(entry.title, sum.status, sum.title, sum.detail).filter { it.isNotEmpty() }.joinToString(", ")
            place()
            invalidate()
        }

        override fun sized() = place()

        override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
            super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
            if (gainFocus) onFocused(url)
        }

        private fun place() {
            if (box.width() <= 0f) return
            val l = box.left + th.px(PAD)
            val t = box.top + th.px(STAGE_TOP)
            stage.set(l, t, box.right - th.px(PAD), t + th.px(STAGE_H))
            val c = th.px(STAGE_H - 30f)
            cover.set(stage.centerX() - c / 2, stage.top + th.px(15f), stage.centerX() + c / 2, stage.top + th.px(15f) + c)
            load()
        }

        /** The content's picture, else the destination's art: the stage's size, or for a cover its square plus a tiny copy. */
        private fun load() {
            val u = s?.image ?: art()
            url = u
            val square = s?.imageShape == ArtShape.SQUARE
            val r = if (square) cover else stage
            val pw = r.width().toInt()
            val ph = r.height().toInt()
            val align = s?.imageAlignX ?: 0.5f
            val key = if (u == null || pw <= 0 || ph <= 0) "" else "$u@$pw×$ph@$align@$square"
            if (key == pictureKey) return
            pictureKey = key
            pictureReq?.cancel(); pictureReq = null
            tinyReq?.cancel(); tinyReq = null
            if (!square) tiny = null
            if (key.isEmpty()) { picture = null; return }
            pictureReq = Images.load(u!!, pw, ph, alignX = align) { b ->
                if (pictureKey == key) { pictureReq = null; picture = b; invalidate(); onPicture() }
            }
            if (square) tinyReq = Images.load(u, TINY_W, (TINY_W * stage.height() / stage.width()).toInt().coerceAtLeast(4)) { b ->
                if (pictureKey != key || b == null) return@load
                tinyReq = null
                // Blurred on a worker (a software copy of the small decode): soft, not blocky, when stretched.
                Bg.cpu.execute {
                    val soft = b.copy(Bitmap.Config.ARGB_8888, true)
                    Backgrounds.blurSmall(soft, 4, 3)
                    post { if (pictureKey == key) { tiny = soft; invalidate() } }
                }
            }
            if (isFocused) onFocused(u)
        }

        private fun art(): String? = (th.startArtOf(entry.key)?.let { th.art[it] } ?: th.startCardOf(entry.key))?.let { Images.ASSET + it }
            ?: th.tileArtUrl(index)

        override fun onDetachedFromWindow() {
            pictureReq?.cancel(); pictureReq = null; tinyReq?.cancel(); tinyReq = null
            pictureKey = ""; picture = null; tiny = null
            super.onDetachedFromWindow()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (pictureKey.isEmpty()) place()
        }

        override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
            canvas.drawRoundRect(r, radius, radius, bg)
            if (th.glassLine != 0) canvas.drawRoundRect(r, radius, radius, edge)
            val x = r.left + th.px(PAD)
            val tw = r.width() - 2 * th.px(PAD)
            val sum = s
            text(canvas, titleFit, entry.title, x, r.top + th.px(52f), tw)
            val status = sum?.status?.ifEmpty { null } ?: entry.subtitle
            if (playing) {
                canvas.drawCircle(x + th.px(4f), r.top + th.px(79f), th.px(4f), dot)
                text(canvas, statusFit, status, x + th.px(17f), r.top + th.px(86f), tw - th.px(17f))
            } else text(canvas, statusFit, status, x, r.top + th.px(86f), tw)
            val rad = th.px(10f)
            if (sum?.imageShape == ArtShape.SQUARE) {
                val t = tiny
                if (t != null) wash.draw(canvas, t, stage, rad) else canvas.drawRoundRect(stage, rad, rad, placeholder)
                canvas.drawRoundRect(stage, rad, rad, veil)
                round.drawOr(canvas, picture, cover, th.px(8f), placeholder)
            } else round.drawOr(canvas, picture, stage, rad, placeholder)
            sum ?: return
            if (sum.progress >= 0f && sum.imageShape == ArtShape.WIDE) {
                val l = stage.left + th.px(12f)
                val rr = stage.right - th.px(12f)
                val y = stage.bottom - th.px(12f)
                val hh = th.px(4f)
                canvas.drawRoundRect(l, y - hh, rr, y, hh / 2, hh / 2, track)
                canvas.drawRoundRect(l, y - hh, l + (rr - l) * sum.progress.coerceIn(0f, 1f), y, hh / 2, hh / 2, bar)
            }
            text(canvas, mainFit, sum.title, x, r.top + th.px(359f), tw)
            text(canvas, detailFit, sum.detail, x, r.top + th.px(389f), tw)
        }

        private fun text(canvas: Canvas, f: Fitted, s: String, x: Float, baseline: Float, width: Float) {
            if (s.isNotEmpty()) canvas.drawText(f.of(s, width), x, baseline, f.paint)
        }
    }

    private companion object {
        /** Design px (the mockup): the card's side padding, the stage, the action row. */
        const val PAD = 24f
        const val STAGE_TOP = 104f
        const val STAGE_H = 210f
        const val ROW_H = 56f
        const val KEY_GAP = 12f
        /** The width a cover's stage copy is decoded at (stretched over the stage: its blur). */
        const val TINY_W = 48
    }
}
