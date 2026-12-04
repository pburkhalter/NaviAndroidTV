package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Backgrounds
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.nav.StartEntry
import ch.pburkhalter.navitv.summary.ArtShape
import ch.pburkhalter.navitv.summary.DestinationSummary
import ch.pburkhalter.navitv.summary.SummaryAction
import ch.pburkhalter.navitv.summary.WatchSummary
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.RoundImage
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.textPaint

/** Start's direct action sits on the picture. Its area link has a separate focus above it. */
@SuppressLint("ViewConstructor")
internal class FocusLiveCard(
    ctx: Context, private val th: Theme, val entry: StartEntry, private val index: Int,
    private val w: Float, private val neighbour: (Int) -> FocusLiveCard?,
    private val perform: (String, String) -> Unit, private val openArea: () -> Unit,
    private val onPicture: () -> Unit, private val onFocused: (String?) -> Unit,
) : FixedLayer(ctx) {
    val face = Face()
    val room: Int = face.pad
    val heading = RowLink(ctx, th, entry.title + "  ›")
    private val name = text(textPaint(th.px(38f), th.ink, 650), room.toFloat(), th.px(461f), w)
    private val detail = text(textPaint(th.px(21f), th.muted), room.toFloat(), th.px(492f), w)
    private val action = FButton(ctx, th, "", R.drawable.ic_play_fill, centred = true)
    private var primary: SummaryAction? = null
    val pictureLoaded: Boolean get() = face.pictureLoaded
    /** The picture the card shows (its content's, else the destination's art). */
    val pictureUrl: String? get() = face.url

    init {
        item(heading, room - th.px(14f), th.px(6f), minOf(w, heading.wantedWidth), th.px(44f))
        heading.onClick = openArea
        keys(heading) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_DOWN -> face.requestFocus()
                KeyEvent.KEYCODE_DPAD_LEFT -> neighbour(-1)?.heading?.requestFocus() ?: true
                KeyEvent.KEYCODE_DPAD_RIGHT -> neighbour(1)?.heading?.requestFocus() ?: true
                else -> false
            }
        }
        put(face, 0f, th.px(59f), w + 2 * room, th.px(STAGE_H) + 2 * room)
        face.onClick = { primary?.let { perform(entry.key, it.id) } ?: openArea() }
        keys(face) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> heading.requestFocus()
                KeyEvent.KEYCODE_DPAD_LEFT -> neighbour(-1)?.face?.requestFocus() ?: true
                KeyEvent.KEYCODE_DPAD_RIGHT -> neighbour(1)?.face?.requestFocus() ?: true
                KeyEvent.KEYCODE_DPAD_DOWN -> true
                else -> false
            }
        }
        item(action, room.toFloat(), th.px(514f), w, th.px(58f))
        action.isFocusable = false
        action.isClickable = false
        action.emphasized = true
        action.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        bind(null)
    }

    fun bind(s: DestinationSummary?) {
        face.bind(s)
        name.text = s?.title?.ifBlank { entry.title } ?: entry.title
        detail.text = s?.detail?.ifBlank { s.status } ?: entry.subtitle
        primary = if (entry.key == "music") s?.actions?.firstOrNull { it.id == MusicControl.TOGGLE.id }
        else s?.actions?.firstOrNull()
        val a = primary
        action.label = when {
            a == null -> entry.title
            entry.key == "music" -> t(if (a.icon == "pause") "start.fullscreen.pause" else "start.fullscreen.music")
            a.id.startsWith(WatchSummary.RESUME) -> t("start.card.section.resume")
            else -> a.label
        }
        action.icon = when {
            a?.icon == "pause" -> R.drawable.ic_pause
            entry.key == "play" -> R.drawable.ic_input
            entry.key == "home" -> R.drawable.ic_home_scene
            else -> R.drawable.ic_play_fill
        }
        resize(action, minOf(w, action.wantedWidth(th.px(58f))))
        action.visibility = if (face.isFocused) VISIBLE else INVISIBLE
        face.contentDescription = listOf(name.text, detail.text, action.label).distinct().filter { it.isNotBlank() }.joinToString(", ")
    }

    inner class Face : FocusItem(context, th) {
        private var s: DestinationSummary? = null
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
        var url: String? = null
            private set
        val pictureLoaded: Boolean get() = box.width() > 0f && pictureReq == null

        init {
            radius = th.px(12f)
            contentDescription = entry.title
            fairyX = 0.94f
            fairyY = 0.03f
            fairyScale = 0.55f
        }

        fun bind(sum: DestinationSummary?) {
            s = sum
            place()
            invalidate()
        }

        override fun sized() = place()

        override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
            super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
            action.visibility = if (gainFocus) VISIBLE else INVISIBLE
            if (gainFocus) onFocused(url)
        }

        private fun place() {
            if (box.width() <= 0f) return
            stage.set(box)
            val c = minOf(th.px(216f), stage.width() - th.px(36f))
            cover.set(stage.centerX() - c / 2, stage.centerY() - c / 2, stage.centerX() + c / 2, stage.centerY() + c / 2)
            load()
        }

        /** The content's picture, else the destination's art: the stage's size, or for a cover its square plus a tiny copy. */
        private fun load() {
            val u = s?.image ?: art()
            url = u
            val square = s?.imageShape == ArtShape.ALBUM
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
            val sum = s
            val rad = th.px(10f)
            if (sum?.imageShape == ArtShape.ALBUM) {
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
        }
    }

    private companion object {
        const val STAGE_H = 348f
        /** The width a cover's stage copy is decoded at (stretched over the stage: its blur). */
        const val TINY_W = 48
    }
}
