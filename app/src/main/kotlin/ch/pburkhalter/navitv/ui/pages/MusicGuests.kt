package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.view.View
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
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.QrCode
import ch.pburkhalter.navitv.ui.QrView

/**
 * „Gäste“ (owner 2026-11-29, draft musik-d-gaeste): music from a guest's own phone on the home's speakers, without a
 * login on the TV. The Wi-Fi as a QR code (its name and password set on the phone page; the password shows only inside
 * the code and as dots), three steps naming the real speakers (the home's) and the box (its Android name, under which
 * its Spotify app registers), and „Läuft gerade bei Gästen“: a speaker that plays, with ⏯ and its volume (pushed
 * states; a group's quietest member, every member set: [SpeakerVolume]). Without Wi-Fi data the steps and „WLAN auf dem Handy einrichten ›“.
 */
@SuppressLint("ViewConstructor")
class GuestSheet(page: StackPage, from: View?) : Sheet(page, from) {
    override val centred: Boolean get() = true
    override val lit: Boolean get() = false

    private val act = page.host.main
    private val ssid = Config.get(act).guestSsid
    private val password = Secrets.get(act, GuestWifi.SECRET)
    private val code = GuestWifi.qrText(ssid, password)?.let { try { QrCode.encode(it) } catch (e: IllegalArgumentException) { null } }
    private val circle = fillPaint(th.stepDisc)
    private val number = textPaint(px(22f), th.stepNumber, 700, android.graphics.Paint.Align.CENTER)
    private val line = fillPaint(th.divider)
    private val rowFill = fillPaint(th.rowFill)
    private val wifi = Glyphs.paint(px(22f), th.ink)
    private val wifiPath = Path()
    private val marks = ArrayList<RectF>()
    private val divider = RectF()
    private val row = RectF()
    private val step3: BaselineText
    private val playTitle: BaselineText
    private val playLine: BaselineText
    private val volumeText: BaselineText
    private val thumb = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = th.px(10f) }
    private val setup = TextButton(context, th, t("music.guests.setup") + "  ›", primary = true)
    private val toggle = TextButton(context, th, "", primary = true)
    private val minus = RoundGlyph(context, th, Glyphs.MINUS, t("music.volume_down"))
    private val plus = RoundGlyph(context, th, Glyphs.PLUS, t("music.volume_up"))
    private val close = TextButton(context, th, t("action.close"), primary = true)
    private var speakers: List<Speaker> = emptyList()
    private val states = HashMap<String, EntityState>()
    private var watch: AutoCloseable? = null
    private var playing: Speaker? = null
    private var boxName = t("music.guests.box")

    /** Open (the home's answers after [onClosed] are dropped). */
    private var open = true

    init {
        // Without the Wi-Fi's data the steps take the width and a line with „WLAN auf dem Handy einrichten ›“ follows.
        val low = if (code == null) px(LOW) else 0f
        place(px(W), px(H) + low)
        val x = box.left + px(PAD)
        val top = box.top
        text(textPaint(th.section, th.ink, 700), x, top + px(62f), px(W - 2 * PAD), text = t("music.guests.title"))
        text(textPaint(th.body, th.muted), x, top + px(106f), px(W - 2 * PAD), text = t("music.guests.sub"))
        // The Wi-Fi: the code with its name and the password as dots, or the way to set it up.
        val qx = x
        val qy = top + px(150f)
        if (code != null) {
            put(QrView(context).also { it.code = code }, qx, qy, px(QR), px(QR))
            text(textPaint(th.body, th.ink, 700), qx + px(32f), qy + px(QR + 40f), px(QR + 60f), text = ssid)
            Glyphs.add(wifiPath, Glyphs.WIFI, qx, qy + px(QR + 22f), px(22f))
            text(textPaint(th.caption, th.muted), qx, qy + px(QR + 70f), px(QR + 60f),
                text = if (password.isEmpty()) t("music.guests.open") else t("music.guests.password", "•".repeat(8)))
        } else {
            val by = top + px(470f)
            item(setup, box.right - px(PAD) - setup.widthFor(), by, setup.widthFor(), th.buttonHeight)
            text(textPaint(th.body, th.muted), qx, by + th.buttonHeight / 2 + th.body * 0.36f, box.right - px(PAD) - setup.widthFor() - qx - px(24f),
                text = t(if (ssid.isEmpty()) "music.guests.no_wifi" else "music.guests.too_long"))
            setup.onClick = { page.closeSheet(focusBack = false); act.open(Routes.phone(WebSetup.ANCHOR_GUESTS)) }
        }
        // The three steps beside the code (without it, from the left).
        val sx = if (code != null) box.left + px(STEPS_X) else qx
        val sw = box.right - px(PAD) - sx - px(56f)
        // Without the code step 1 names no code to scan.
        val keys = listOf("music.guests.step1" to if (code != null) "music.guests.step1_sub" else "music.guests.step1_home",
            "music.guests.step2" to "music.guests.step2_sub")
        for ((i, k) in keys.withIndex()) {
            val y = top + px(188f + i * 96f)
            marks += RectF(sx, y - px(28f), sx + px(40f), y + px(12f))
            text(textPaint(th.body, th.ink, 700), sx + px(56f), y, sw, text = t(k.first))
            text(textPaint(th.caption, th.muted), sx + px(56f), y + px(30f), sw, text = t(k.second))
        }
        val y3 = top + px(188f + 2 * 96f)
        marks += RectF(sx, y3 - px(28f), sx + px(40f), y3 + px(12f))
        text(textPaint(th.body, th.ink, 700), sx + px(56f), y3, sw, text = t("music.guests.step3"))
        step3 = text(textPaint(th.caption, th.muted), sx + px(56f), y3 + px(30f), sw, maxLines = 2)
        // „Läuft gerade bei Gästen“.
        divider.set(x, top + low + px(504f), box.right - px(PAD), top + low + px(505f))
        text(textPaint(th.body, th.ink, 700), x, top + low + px(538f), px(600f), text = t("music.guests.playing"))
        row.set(x, top + low + px(560f), box.right - px(PAD), top + low + px(644f))
        put(thumb, row.left + px(12f) - thumb.pad, row.centerY() - px(30f) - thumb.pad, px(60f) + 2 * thumb.pad, px(60f) + 2 * thumb.pad)
        playTitle = text(textPaint(th.body, th.ink, 700), row.left + px(92f), row.top + px(36f), px(480f))
        playLine = text(textPaint(th.caption, th.muted), row.left + px(92f), row.top + px(64f), px(480f))
        val by = row.centerY() - th.buttonHeight / 2
        val d = px(48f)
        item(plus, row.right - px(12f) - d, row.centerY() - d / 2, d, d)
        volumeText = text(textPaint(th.body, th.ink, 600, android.graphics.Paint.Align.RIGHT), row.right - px(24f) - d, row.centerY() + th.body * 0.36f, px(90f))
        item(minus, row.right - px(36f) - d - px(90f) - d, row.centerY() - d / 2, d, d)
        item(toggle, row.right - px(60f) - 2 * d - px(90f) - px(170f), by, px(170f), th.buttonHeight)
        item(close, row.right - close.widthFor(), by, close.widthFor(), th.buttonHeight)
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

    /** Step 3 names the speakers and the box; the playing row follows. */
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
        val st = s?.let { states[it.id] }
        val md = st?.media
        val on = md != null
        playTitle.text = md?.title ?: t("music.guests.nothing")
        playLine.text = if (md == null || s == null) "" else listOfNotNull(md.artist, t("music.guests.on", s.name)).joinToString(" · ")
        val focusLost = !on && (toggle.isFocused || minus.isFocused || plus.isFocused)
        for (v in listOf(toggle, minus, plus, volumeText, thumb)) v.visibility = if (on) VISIBLE else INVISIBLE
        close.visibility = if (on || setup.parent != null) INVISIBLE else VISIBLE
        if (focusLost) (first() ?: this).requestFocus()
        if (md == null) return
        val p = md.playing
        toggle.label = t(if (p) "music.pause" else "music.play")
        toggle.glyph = if (p) Glyphs.PAUSE else Glyphs.PLAY
        // A speaker that plays with others: the group's volume (its quietest member's).
        volumeText.text = s?.let { SpeakerVolume.of(SpeakerVolume.members(it, states, together = true), states) }?.let { t("format.percent", it) } ?: ""
        if (thumb.payload != md.image) { thumb.payload = md.image; thumb.loadPicture(md.image, px(60f).toInt(), px(60f).toInt()) { thumb.image = it } }
        if (findFocus() == null && hasWindowFocus()) first()?.requestFocus()
    }

    /** One step [up] or down, on the multiples of 5; a group's every member to the new value ([SpeakerVolume]). */
    private fun volume(up: Boolean) {
        val s = playing ?: return
        HomeRepo.stepVolume(act, SpeakerVolume.members(s, states, together = true), up) { e -> act.toast(e) }
            ?.let { volumeText.text = t("format.percent", it) }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for ((i, r) in marks.withIndex()) {
            canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2, circle)
            canvas.drawText(NUMBERS[i], r.centerX(), r.centerY() + number.textSize * 0.36f, number)
        }
        if (!wifiPath.isEmpty) canvas.drawPath(wifiPath, wifi)
        canvas.drawRect(divider, line)
        canvas.drawRoundRect(row, th.rowRadius, th.rowRadius, rowFill)
    }

    private companion object {
        /** draft D: 1120 × 690 in the middle, 56 in; the code 260, the steps from 384. */
        const val W = 1120f
        const val H = 690f
        const val PAD = 56f
        const val QR = 260f
        const val STEPS_X = 384f
        /** Without the code: the line with „WLAN auf dem Handy einrichten ›“ under the steps. */
        const val LOW = 60f
        val NUMBERS = arrayOf("1", "2", "3")
    }
}

/** A round control with a line icon (the guests' volume − and +): calm, the light seam when focused. */
@SuppressLint("ViewConstructor")
internal class RoundGlyph(ctx: Context, th: Theme, private val kind: Int, desc: String) : FocusItem(ctx, th, seam = true) {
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
        canvas.drawRoundRect(r, radius, radius, calm)
        canvas.drawPath(path, stroke)
    }
}
