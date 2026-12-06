package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.SpeakerVolume
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.Speaker
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.GuestWifi
import ch.pburkhalter.navitv.data.Secrets
import ch.pburkhalter.navitv.nav.Routes
import ch.pburkhalter.navitv.ui.QrCode
import ch.pburkhalter.navitv.ui.QrView
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.FRound
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.Sheet
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * Fokus's Gäste (docs/designs.md → Fokus; mockup docs/designs/fokus/musik_gaeste.png): a centred panel over the dimmed
 * page: the title and its line, the Wi-Fi as a QR code (its name below it), the three steps
 * beside it, and „Läuft gerade bei Gästen“: the first speaker that plays with its cover, title · artist, the room in the
 * accent, ⏯ and − 40 % + (a group: its quietest member, every member set; [SpeakerVolume]). Without the Wi-Fi's data the
 * steps take the width and „WLAN auf dem Handy einrichten ›“ follows. The same data and actions as Klar's
 * ([ch.pburkhalter.navitv.ui.pages.GuestSheet]); the speakers' states pushed while it is open.
 */
@SuppressLint("ViewConstructor")
class FocusGuestSheet(page: StackPage, from: View?) : Sheet(page, from) {
    override val centred: Boolean get() = true
    override val lit: Boolean get() = false

    private val act = page.host.main
    private val ssid = Config.get(act).guestSsid
    private val password = Secrets.get(act, GuestWifi.SECRET)
    private val code = GuestWifi.qrText(ssid, password)?.let { try { QrCode.encode(it) } catch (e: IllegalArgumentException) { null } }
    private val disc = fillPaint(th.calm)
    private val number = textPaint(px(19f), th.mutedSurface, 500, Paint.Align.CENTER)
    private val qrCard = fillPaint(0xFFFFFFFF.toInt())
    private val rowFill = fillPaint(th.calm)
    private val marks = ArrayList<RectF>()
    private val qrBox = RectF()
    private val row = RectF()
    private val playTitle: BaselineText
    private val playRoom: BaselineText
    private val thumb = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = px(8f) }
    private val setup = FButton(context, th, t("music.guests.setup") + "  ›", centred = true)
    private val toggle = FRound(context, th, R.drawable.ic_pause, t("music.play_pause"))
    private val level = FButton(context, th, "", R.drawable.ic_volume_up)
    private val close = FButton(context, th, t("action.close"), centred = true)
    private var speakers: List<Speaker> = emptyList()
    private val states = HashMap<String, EntityState>()
    private var watch: AutoCloseable? = null
    private var playing: Speaker? = null
    private var open = true

    init {
        val low = if (code == null) px(LOW) else 0f
        place(px(W), px(H) + low)
        val x = box.left + px(PAD)
        val top = box.top
        text(textPaint(px(38f), th.ink, 700), x, top + px(70f), px(W - 2 * PAD), text = t("music.guests.title"))
        val qy = top + px(122f)
        if (code != null) {
            qrBox.set(x, qy, x + px(QR), qy + px(QR))
            val inset = px(16f)
            put(QrView(context).also { it.code = code }, x + inset, qy + inset, px(QR) - 2 * inset, px(QR) - 2 * inset)
            text(textPaint(px(20f), th.mutedSurface, 400, Paint.Align.CENTER), x + px(QR) / 2, qy + px(QR + 35f), px(QR + 80f), text = ssid)
        } else {
            val by = top + px(440f)
            val h = px(56f)
            val w = setup.wantedWidth(h) - 2 * setup.pad
            item(setup, box.right - px(PAD) - w, by, w, h)
            text(textPaint(px(22f), th.mutedSurface), x, by + h / 2 + px(8f), box.right - px(PAD) - w - x - px(24f),
                text = t(if (ssid.isEmpty()) "music.guests.no_wifi" else "music.guests.too_long"))
            setup.onClick = { page.closeSheet(focusBack = false); act.open(Routes.phone(WebSetup.ANCHOR_GUESTS)) }
        }
        val sx = if (code != null) x + px(QR + 60f) else x
        val sw = box.right - px(PAD) - sx - px(54f)
        val steps = listOf(t(if (code == null) "focus.guests.wifi" else "focus.guests.scan"),
            t("focus.guests.spotify"), t("focus.guests.output"))
        steps.forEachIndexed { i, step ->
            val y = top + px(196f + i * 76f)
            marks += RectF(sx, y - px(26f), sx + px(36f), y + px(10f))
            text(textPaint(px(26f), th.ink, 500), sx + px(54f), y, sw, maxLines = 2, text = step)
        }
        row.set(x, top + low + px(500f), box.right - px(PAD), top + low + px(608f))
        put(thumb, row.left + px(16f) - thumb.pad, row.centerY() - px(32f) - thumb.pad, px(64f) + 2 * thumb.pad, px(64f) + 2 * thumb.pad)
        val titleWidth = row.width() - px(390f)
        playTitle = text(textPaint(px(26f), th.ink, 600), row.left + px(100f), row.centerY() - px(3f), titleWidth)
        playRoom = text(textPaint(px(23f), th.mutedSurface), row.left + px(100f), row.centerY() + px(27f), titleWidth)
        val d = px(54f)
        val cy = row.centerY() - d / 2
        item(level, row.right - px(165f), cy, px(148f), d)
        item(toggle, row.right - px(238f), cy, d, d)
        keys(level) { key ->
            when (key) {
                KeyEvent.KEYCODE_DPAD_UP -> { volume(true); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { volume(false); true }
                else -> false
            }
        }
        val ch = px(52f)
        val cw = close.wantedWidth(ch) - 2 * close.pad
        item(close, row.right - cw, row.centerY() - ch / 2, cw, ch)
        toggle.onClick = { playing?.let { s -> HomeRepo.speakerControl(act, s.id, MusicControl.TOGGLE) { e -> act.toast(e) } } }
        close.onClick = { page.closeSheet() }
        bindPlaying()
        HomeRepo.speakers(act) { list ->
            if (!open) return@speakers
            speakers = list.orEmpty()
            for (s in speakers) HomeRepo.state(s.id)?.let { states[s.id] = it }
            watch?.close()
            watch = if (speakers.isEmpty()) null else HomeRepo.watch(act, speakers.map { it.id }) { st -> states[st.id] = st; bindPlaying() }
            bindPlaying()
        }

    }

    override fun onClosed() {
        open = false
        watch?.close()
        watch = null
    }

    override fun first(): View? = listOf(setup, toggle, close).firstOrNull { it.parent != null && it.visibility == VISIBLE }

    /** The first speaker that plays (one alone before a group), else none. */
    private fun bindPlaying() {
        val s = speakers.sortedBy { it.group }.firstOrNull { states[it.id]?.media?.playing == true }
            ?: speakers.sortedBy { it.group }.firstOrNull { states[it.id]?.media?.title != null }
        playing = s
        val md = s?.let { states[it.id] }?.media
        val on = md != null
        playTitle.text = md?.title ?: t("music.guests.nothing")
        playRoom.text = if (md == null || s == null) "" else listOf(md.artist, s.name).filterNotNull().filter { it.isNotEmpty() }.joinToString(" · ")
        val focusLost = !on && (toggle.isFocused || level.isFocused)
        for (v in listOf(toggle, level, thumb)) v.visibility = if (on) VISIBLE else INVISIBLE
        close.visibility = if (on || setup.parent != null) INVISIBLE else VISIBLE
        if (focusLost) (first() ?: this).requestFocus()
        if (md == null) return
        toggle.icon = if (md.playing) R.drawable.ic_pause else R.drawable.ic_play_fill
        bindVolume(SpeakerVolume.of(SpeakerVolume.members(s, states, together = true), states))
        if (thumb.payload != md.image) { thumb.payload = md.image; thumb.loadPicture(md.image, px(64f).toInt(), px(64f).toInt()) { thumb.image = it } }
        if (findFocus() == null && hasWindowFocus()) first()?.requestFocus()
    }

    private fun volume(up: Boolean) {
        val s = playing ?: return
        HomeRepo.stepVolume(act, SpeakerVolume.members(s, states, together = true), up) { e -> act.toast(e) }
            ?.let(::bindVolume)
    }

    private fun bindVolume(value: Int?) {
        level.label = value?.let { t("format.percent", it) } ?: "–"
        level.contentDescription = t("music.volume") + " " + level.label
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!qrBox.isEmpty) canvas.drawRoundRect(qrBox, px(14f), px(14f), qrCard)
        for ((i, r) in marks.withIndex()) {
            canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2, disc)
            canvas.drawText(NUMBERS[i], r.centerX(), r.centerY() + number.textSize * 0.36f, number)
        }
        canvas.drawRect(row.left, row.top - px(8f), row.right, row.top - px(6f), rowFill)
    }

    private companion object {
        /** musik_gaeste.png: 1400 × 600 in the middle, 60 in; the code 300, the steps beside it. */
        const val W = 1400f
        const val H = 662f
        const val PAD = 60f
        const val QR = 300f
        const val LOW = 70f
        val NUMBERS = arrayOf("1", "2", "3")
    }
}
