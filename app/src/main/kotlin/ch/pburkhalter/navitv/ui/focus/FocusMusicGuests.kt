package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.api.WebSetup
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.SpeakerVolume
import ch.pburkhalter.navitv.core.Bg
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
import ch.pburkhalter.navitv.ui.pages.BaselineText
import ch.pburkhalter.navitv.ui.pages.MediaCard
import ch.pburkhalter.navitv.ui.pages.Sheet
import ch.pburkhalter.navitv.ui.pages.StackPage
import ch.pburkhalter.navitv.ui.pages.fillPaint
import ch.pburkhalter.navitv.ui.pages.loadPicture
import ch.pburkhalter.navitv.ui.pages.textPaint

/**
 * Fokus's Gäste (docs/designs.md → Fokus; mockup docs/designs/fokus/musik_gaeste.png): a centred panel over the dimmed
 * page: the title and its line, the Wi-Fi as a QR code (its name and the password as dots under it), the three steps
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
    private val number = textPaint(px(19f), th.muted, 500, Paint.Align.CENTER)
    private val qrCard = fillPaint(0xFFFFFFFF.toInt())
    private val rowFill = fillPaint(th.calm)
    private val marks = ArrayList<RectF>()
    private val qrBox = RectF()
    private val row = RectF()
    private val step3: BaselineText
    private val playTitle: BaselineText
    private val playRoom: BaselineText
    private val volumeText: BaselineText
    private val thumb = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = px(8f) }
    private val setup = FButton(context, th, t("music.guests.setup") + "  ›", centred = true)
    private val toggle = FRound(context, th, R.drawable.ic_pause, t("music.play_pause"))
    private val minus = FRound(context, th, R.drawable.ic_remove, t("music.volume_down"))
    private val plus = FRound(context, th, R.drawable.ic_add, t("music.volume_up"))
    private val close = FButton(context, th, t("action.close"), centred = true)
    private var speakers: List<Speaker> = emptyList()
    private val states = HashMap<String, EntityState>()
    private var watch: AutoCloseable? = null
    private var playing: Speaker? = null
    private var boxName = t("music.guests.box")
    private var open = true

    init {
        val low = if (code == null) px(LOW) else 0f
        place(px(W), px(H) + low)
        val x = box.left + px(PAD)
        val top = box.top
        text(textPaint(px(38f), th.ink, 700), x, top + px(70f), px(W - 2 * PAD), text = t("music.guests.title"))
        text(textPaint(px(22f), th.muted), x, top + px(108f), px(W - 2 * PAD), text = t("music.guests.sub"))
        val qy = top + px(160f)
        if (code != null) {
            qrBox.set(x, qy, x + px(QR), qy + px(QR))
            val inset = px(16f)
            put(QrView(context).also { it.code = code }, x + inset, qy + inset, px(QR) - 2 * inset, px(QR) - 2 * inset)
            val wifiLine = ssid + "  ·  " + if (password.isEmpty()) t("music.guests.open") else t("music.guests.password", "•".repeat(8))
            text(textPaint(px(20f), th.muted, 400, Paint.Align.CENTER), x + px(QR) / 2, qy + px(QR + 40f), px(QR + 80f), text = wifiLine)
        } else {
            val by = top + px(430f)
            val h = px(56f)
            val w = setup.wantedWidth(h) - 2 * setup.pad
            item(setup, box.right - px(PAD) - w, by, w, h)
            text(textPaint(px(22f), th.muted), x, by + h / 2 + px(8f), box.right - px(PAD) - w - x - px(24f),
                text = t(if (ssid.isEmpty()) "music.guests.no_wifi" else "music.guests.too_long"))
            setup.onClick = { page.closeSheet(focusBack = false); act.open(Routes.phone(WebSetup.ANCHOR_GUESTS)) }
        }
        // The three steps beside the code (without it, from the left).
        val sx = if (code != null) x + px(QR + 60f) else x
        val sw = box.right - px(PAD) - sx - px(56f)
        val keys = listOf("music.guests.step1" to if (code != null) "music.guests.step1_sub" else "music.guests.step1_home",
            "music.guests.step2" to "music.guests.step2_sub")
        for ((i, k) in keys.withIndex()) {
            val y = top + px(196f + i * 84f)
            marks += RectF(sx, y - px(26f), sx + px(36f), y + px(10f))
            text(textPaint(px(25f), th.ink, 500), sx + px(54f), y, sw, text = t(k.first))
            text(textPaint(px(20f), th.muted), sx + px(54f), y + px(28f), sw, text = t(k.second))
        }
        val y3 = top + px(196f + 2 * 84f)
        marks += RectF(sx, y3 - px(26f), sx + px(36f), y3 + px(10f))
        text(textPaint(px(25f), th.ink, 500), sx + px(54f), y3, sw, text = t("music.guests.step3"))
        step3 = text(textPaint(px(20f), th.muted), sx + px(54f), y3 + px(28f), sw, maxLines = 2)
        // „Läuft gerade bei Gästen“ beside the code, under the steps.
        val px0 = if (code != null) sx else x
        text(textPaint(px(21f), th.muted, 500), px0, top + low + px(462f), px(600f), text = t("music.guests.playing"))
        row.set(px0, top + low + px(484f), box.right - px(PAD), top + low + px(584f))
        put(thumb, row.left + px(18f) - thumb.pad, row.centerY() - px(32f) - thumb.pad, px(64f) + 2 * thumb.pad, px(64f) + 2 * thumb.pad)
        playTitle = text(textPaint(px(24f), th.ink, 500), row.left + px(100f), row.centerY() - px(4f), px(420f))
        playRoom = text(textPaint(px(20f), th.on, 500), row.left + px(100f), row.centerY() + px(26f), px(420f))
        val d = px(52f)
        val cy = row.centerY() - d / 2
        item(plus, row.right - px(18f) - d, cy, d, d)
        volumeText = text(textPaint(px(23f), th.ink, 500, Paint.Align.CENTER), row.right - px(18f) - d - px(52f), row.centerY() + px(8f), px(90f))
        item(minus, row.right - px(18f) - 2 * d - px(104f), cy, d, d)
        item(toggle, row.right - px(18f) - 3 * d - px(104f) - px(16f), cy, d, d)
        val ch = px(52f)
        val cw = close.wantedWidth(ch) - 2 * close.pad
        item(close, row.right - cw, row.centerY() - ch / 2, cw, ch)
        toggle.onClick = { playing?.let { s -> HomeRepo.speakerControl(act, s.id, MusicControl.TOGGLE) { e -> act.toast(e) } } }
        minus.onClick = { volume(up = false) }
        plus.onClick = { volume(up = true) }
        close.onClick = { page.closeSheet() }
        bindSpeakers()
        HomeRepo.speakers(act) { list ->
            if (!open) return@speakers
            speakers = list.orEmpty()
            for (s in speakers) HomeRepo.state(s.id)?.let { states[s.id] = it }
            watch?.close()
            watch = if (speakers.isEmpty()) null else HomeRepo.watch(act, speakers.map { it.id }) { st -> states[st.id] = st; bindPlaying() }
            bindSpeakers()
        }
        // The box's name in Android (its Spotify app registers under it): a binder call, on a worker.
        Bg.cpu.execute {
            val n = try { android.provider.Settings.Global.getString(act.contentResolver, android.provider.Settings.Global.DEVICE_NAME) } catch (e: Exception) { null }
            if (!n.isNullOrBlank()) Bg.main.post { if (open) { boxName = n; bindSpeakers() } }
        }
    }

    override fun onClosed() {
        open = false
        watch?.close()
        watch = null
    }

    override fun first(): View? = listOf(setup, toggle, close).firstOrNull { it.parent != null && it.visibility == VISIBLE }

    private fun bindSpeakers() {
        val names = speakers.filter { !it.group }.map { "‚${it.name}‘" } + "‚$boxName‘"
        val list = if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + " " + t("music.guests.or") + " " + names.last()
        step3.text = t("music.guests.step3_sub", list)
        bindPlaying()
    }

    /** The first speaker that plays (one alone before a group), else none. */
    private fun bindPlaying() {
        val s = speakers.sortedBy { it.group }.firstOrNull { states[it.id]?.media?.playing == true }
            ?: speakers.sortedBy { it.group }.firstOrNull { states[it.id]?.media?.title != null }
        playing = s
        val md = s?.let { states[it.id] }?.media
        val on = md != null
        playTitle.text = if (md == null) t("music.guests.nothing") else listOfNotNull(md.title, md.artist).joinToString(" · ")
        playRoom.text = if (md == null || s == null) "" else "●  " + s.name
        val focusLost = !on && (toggle.isFocused || minus.isFocused || plus.isFocused)
        for (v in listOf(toggle, minus, plus, volumeText, thumb)) v.visibility = if (on) VISIBLE else INVISIBLE
        close.visibility = if (on || setup.parent != null) INVISIBLE else VISIBLE
        if (focusLost) (first() ?: this).requestFocus()
        if (md == null) return
        toggle.icon = if (md.playing) R.drawable.ic_pause else R.drawable.ic_play_fill
        volumeText.text = s.let { SpeakerVolume.of(SpeakerVolume.members(it, states, together = true), states) }?.let { t("format.percent", it) } ?: ""
        if (thumb.payload != md.image) { thumb.payload = md.image; thumb.loadPicture(md.image, px(64f).toInt(), px(64f).toInt()) { thumb.image = it } }
        if (findFocus() == null && hasWindowFocus()) first()?.requestFocus()
    }

    private fun volume(up: Boolean) {
        val s = playing ?: return
        HomeRepo.stepVolume(act, SpeakerVolume.members(s, states, together = true), up) { e -> act.toast(e) }
            ?.let { volumeText.text = t("format.percent", it) }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!qrBox.isEmpty) canvas.drawRoundRect(qrBox, px(14f), px(14f), qrCard)
        for ((i, r) in marks.withIndex()) {
            canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2, disc)
            canvas.drawText(NUMBERS[i], r.centerX(), r.centerY() + number.textSize * 0.36f, number)
        }
        canvas.drawRoundRect(row, px(14f), px(14f), rowFill)
    }

    private companion object {
        /** musik_gaeste.png: 1400 × 600 in the middle, 60 in; the code 300, the steps beside it. */
        const val W = 1400f
        const val H = 640f
        const val PAD = 60f
        const val QR = 300f
        const val LOW = 70f
        val NUMBERS = arrayOf("1", "2", "3")
    }
}
