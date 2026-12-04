package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.ActiveOutput
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.GuestWifi
import ch.pburkhalter.navitv.data.Secrets
import ch.pburkhalter.navitv.nav.Routes
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.QrCode
import ch.pburkhalter.navitv.ui.QrView
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.stack.Sheet
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.textPaint

/** Joining Spotify on the home's speakers, with the current playback controls underneath. */
@SuppressLint("ViewConstructor")
internal class GuestSheet(
    page: StackPage, from: View, private val step: (ActiveOutput, Boolean) -> Unit,
) : Sheet(page, from) {
    override val centred = true
    override val lit = false

    private val act = page.host.main
    private val ssid = Config.get(act).guestSsid
    private val code = GuestWifi.qrText(ssid, Secrets.get(act, GuestWifi.SECRET))?.let {
        try { QrCode.encode(it) } catch (e: IllegalArgumentException) { null }
    }
    private val title: BaselineText
    private val detail: BaselineText
    private val value: BaselineText
    private val thumb = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = th.px(14f) }
    private val setup = TextButton(context, th, t("music.guests.setup") + "  ›", primary = true)
    private val toggle = TextButton(context, th, "", primary = true, glyph = Glyphs.PLAY)
    private val minus = RoundGlyph(context, th, Glyphs.MINUS, t("music.volume_down"), filled = false)
    private val plus = RoundGlyph(context, th, Glyphs.PLUS, t("music.volume_up"), filled = false)
    private val close = ChoicePill(context, th, "×", th.primary, th.calm, th.section).apply {
        contentDescription = t("action.close")
    }
    private val divider = RectF()
    private val volumePill = RectF()
    private val line = fillPaint(th.divider)
    private val fill = fillPaint(th.calm)
    private val trackY: Float
    private var output: ActiveOutput? = null

    init {
        place(px(W), px(if (code != null) 740f else 716f))
        val x = box.left + px(PAD)
        val right = box.right - px(PAD)
        val top = box.top
        text(textPaint(th.displaySmall, th.ink, 700), x, top + px(97f), right - x - px(88f), text = t("music.guests.title"))
        item(close, right - px(64f), top + px(45f), px(64f), px(64f))
        close.onClick = { page.closeSheet() }

        val qy = top + px(162f)
        val sx = x + px(370f)
        if (code != null) {
            put(QrView(context).also { it.code = code }, x, qy, px(QR), px(QR))
            text(textPaint(th.body, th.ink, 600, android.graphics.Paint.Align.CENTER), x + px(QR / 2),
                qy + px(QR + 44f), px(QR + 28f), maxLines = 2, text = ssid)
        } else {
            text(textPaint(th.body, th.muted), x, qy + px(44f), px(315f), maxLines = 2,
                text = t(if (ssid.isEmpty()) "music.guests.no_wifi" else "music.guests.too_long"))
            val width = setup.widthFor()
            item(setup, x, top + px(470f), width, th.buttonHeight)
            setup.onClick = { page.closeSheet(focusBack = false); act.open(Routes.phone(WebSetup.ANCHOR_GUESTS)) }
        }
        val stepTexts = listOf(
            "music.guests.step1" to if (code != null) "music.guests.step1_sub" else "music.guests.step1_home",
            "music.guests.step2" to "music.guests.step2_sub",
            "music.guests.step3" to "music.guests.step3_sub",
        )
        for ((i, keys) in stepTexts.withIndex()) {
            val y = qy + px(38f + i * 113f)
            text(textPaint(th.body, th.muted), sx, y, px(32f), text = "${i + 1}.")
            text(textPaint(th.bodyLarge, th.ink, 700), sx + px(44f), y, right - sx - px(44f), text = t(keys.first))
            text(textPaint(th.caption, th.muted), sx + px(44f), y + px(38f), right - sx - px(44f), maxLines = 2,
                text = t(keys.second))
        }

        trackY = box.bottom - px(89f)
        divider.set(x, trackY - px(83f), right, trackY - px(82f))
        val cover = px(86f)
        layerCover(x, trackY, cover)
        val groupW = px(230f)
        val toggleW = maxOf(toggle.widthFor(t("music.play")), toggle.widthFor(t("music.pause")))
        val gap = px(20f)
        val textX = x + cover + gap
        val textW = right - groupW - toggleW - textX - 2 * gap
        title = text(textPaint(th.body, th.ink, 700), textX, trackY - px(8f), textW, maxLines = 2)
        detail = text(textPaint(th.caption, th.muted), textX, trackY + px(46f), textW)
        val h = th.buttonHeight
        volumePill.set(right - groupW, trackY - h / 2, right, trackY + h / 2)
        item(minus, volumePill.left, volumePill.top, h, h)
        item(plus, volumePill.right - h, volumePill.top, h, h)
        value = text(textPaint(th.caption, th.ink, 700, android.graphics.Paint.Align.CENTER), volumePill.centerX(),
            trackY + th.caption * .36f, groupW - 2 * h)
        item(toggle, volumePill.left - gap - toggleW, volumePill.top, toggleW, h)
        toggle.onClick = {
            when (val o = output) {
                is ActiveOutput.Service -> MusicRepo.control(o.now.service, MusicControl.TOGGLE)
                is ActiveOutput.Home -> HomeRepo.speakerControl(act, o.speaker.id, MusicControl.TOGGLE) { e -> act.toast(e) }
                null -> Unit
            }
        }
        minus.onClick = { output?.let { step(it, false) } }
        plus.onClick = { output?.let { step(it, true) } }
    }

    private fun layerCover(x: Float, y: Float, size: Float) {
        put(thumb, x - thumb.pad, y - size / 2 - thumb.pad, size + 2 * thumb.pad, size + 2 * thumb.pad)
    }

    override fun first(): View = when {
        setup.parent != null -> setup
        toggle.visibility == VISIBLE -> toggle
        else -> close
    }

    fun bind(o: ActiveOutput?, device: String?, level: Int?) {
        output = o
        val song = when (o) {
            is ActiveOutput.Service -> o.now.np.title
            is ActiveOutput.Home -> o.state.media?.title
            null -> null
        }
        val artist = when (o) {
            is ActiveOutput.Service -> o.now.np.artist
            is ActiveOutput.Home -> o.state.media?.artist
            null -> null
        }
        val image = when (o) {
            is ActiveOutput.Service -> o.now.np.imageUrl
            is ActiveOutput.Home -> o.state.media?.image
            null -> null
        }
        val playing = when (o) {
            is ActiveOutput.Service -> o.now.np.playing
            is ActiveOutput.Home -> o.state.media?.playing == true
            null -> false
        }
        val lostFocus = o == null && toggle.isFocused || level == null && (minus.isFocused || plus.isFocused)
        title.text = song ?: t("music.guests.nothing")
        detail.text = listOfNotNull(artist?.takeIf { it.isNotBlank() }, device?.takeIf { it.isNotBlank() }).joinToString(" · ")
        val twoLines = title.paint.measureText(title.text) > (title.layoutParams?.width ?: 0)
        moveY(title, trackY - px(if (twoLines) 19f else 8f) - title.ascent)
        moveY(detail, trackY + px(if (twoLines) 48f else 28f) - detail.ascent)
        thumb.visibility = if (o != null) VISIBLE else INVISIBLE
        toggle.visibility = thumb.visibility
        minus.visibility = if (level != null) VISIBLE else INVISIBLE
        plus.visibility = minus.visibility
        value.text = level?.let { t("format.percent", it) }.orEmpty()
        toggle.label = t(if (playing) "music.pause" else "music.play")
        toggle.glyph = if (playing) Glyphs.PAUSE else Glyphs.PLAY
        // Centre the transport against the current set of controls.
        val w = (toggle.layoutParams.width - 2 * toggle.pad)
        val edge = if (level != null) volumePill.left - px(20f) else volumePill.right
        move(toggle, edge - w, volumePill.top)
        if (thumb.payload != image) {
            thumb.payload = image
            val size = px(86f).toInt()
            thumb.loadPicture(image, size, size) { thumb.image = it }
        }
        if (lostFocus) first().requestFocus()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(divider, line)
        if (value.text.isNotEmpty()) canvas.drawRoundRect(volumePill, volumePill.height() / 2, volumePill.height() / 2, fill)
    }

    private companion object {
        const val W = 1240f
        const val PAD = 56f
        const val QR = 308f
    }
}

/** A round control with a line icon (the guests' volume − and +): calm, the light seam when focused. */
@SuppressLint("ViewConstructor")
internal class RoundGlyph(ctx: Context, th: Theme, private val kind: Int, desc: String, private val filled: Boolean = true) : FocusItem(ctx, th, seam = true) {
    private val calm = fillPaint(th.surface)
    private val stroke = Glyphs.paint(th.px(22f), th.ink)
    private val path = Path()

    init {
        contentDescription = desc
        fairyX = 0.5f; fairyY = 0f; fairyScale = 0.34f
    }

    override fun sized() {
        radius = box.height() / 2
        path.rewind()
        val s = th.px(22f)
        Glyphs.add(path, kind, box.centerX() - s / 2, box.centerY() - s / 2, s)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        if (filled) canvas.drawRoundRect(r, radius, radius, calm)
        canvas.drawPath(path, stroke)
    }
}
