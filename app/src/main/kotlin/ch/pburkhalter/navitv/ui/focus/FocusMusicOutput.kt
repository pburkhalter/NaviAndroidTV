package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.MusicNow
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.content.MusicSource
import ch.pburkhalter.navitv.content.SpeakerVolume
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.MusicDevice
import ch.pburkhalter.navitv.core.Speaker
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.ScrollLayer
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * Fokus's Audioausgabe (docs/designs.md → Fokus; mockup docs/designs/fokus/musik_audioausgabe.png): a panel at the right
 * over what plays (its cover dimmed at the left, the colour field of the cover behind): the music service's devices (OK
 * moves the playback there), then the home's speakers with their volume ‹ x % › (Left/Right in fives; a group sets every
 * member, [SpeakerVolume]; OK plays what plays there), „Lautsprecher gruppieren ›“. The same data and actions as Klar's
 * ([ch.pburkhalter.navitv.ui.pages.MusicOutputPage]); states pushed while it shows.
 */
@SuppressLint("ViewConstructor")
class FocusOutputPage(host: StackHost) : StackPage(host) {
    private val cover = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = px(14f); alpha = 0.35f }
    private val panelX = right - px(PANEL_W)
    private val panel = SpeakerPanel(context, th)
    private val body = object : ScrollLayer(context, px(TOP - 40f), px(PANEL_BOTTOM)) {
        override fun requestChildFocus(child: View?, focused: View?) {
            super.requestChildFocus(child, focused)
            follow(focused)
        }
    }
    private val rowX = panelX + px(PAD)
    private val rowW = px(PANEL_W - 2 * PAD)
    private val heading = text(textPaint(px(30f), th.ink, 700), rowX, px(206f), rowW, text = t("music.output"))
    private val devicesTitle = body.text(textPaint(px(20f), th.mutedSurface, 500), rowX, px(TOP), rowW)
    private val homeTitle = body.text(textPaint(px(20f), th.mutedSurface, 500), rowX, px(TOP), rowW)
    private val note = body.text(textPaint(px(20f), th.mutedSurface), rowX, px(TOP + 50f), rowW)
    private val deviceRows = ArrayList<FocusOutputRow>()
    private val speakerRows = ArrayList<FocusOutputRow>()
    private val groupRow = FocusOutputRow(context, th)

    private var src: MusicSource? = null
    private var now: MusicNow? = null
    private var devices: List<MusicDevice> = emptyList()
    private var speakers: List<Speaker> = emptyList()
    private val states = HashMap<String, EntityState>()
    private var watch: AutoCloseable? = null
    private var showing = false
    private var answered = 0
    private var req = 0
    private var coverArt: String? = null

    init {
        item(cover, px(300f), px(210f), px(560f), px(560f))
        put(panel, panelX, px(140f), px(PANEL_W), px(PANEL_BOTTOM - 140f))
        addView(body, FrameLayout.LayoutParams(-1, -1))
        heading.bringToFront()
        body.item(groupRow, rowX, px(TOP), rowW, px(ROW_H))
        groupRow.title = t("music.group.title")
        groupRow.link = true
        groupRow.onClick = { host.push(host.page(FocusGroupPage::class.java) { FocusGroupPage(host) }.also { it.bind() }) }
        groupRow.visibility = GONE
        homeTitle.visibility = GONE
    }

    override val art: String? get() = coverArt
    override val crumb: String? get() = t("music.output")

    override fun defaultFocus(): View? = (deviceRows + speakerRows).firstOrNull { it.visibility == VISIBLE && it.checked }
        ?: (deviceRows + speakerRows).firstOrNull { it.visibility == VISIBLE }

    /** The service's devices and the home's speakers; the lists show when both answered (at most [ANSWER_MS]). */
    fun bind() {
        now = MusicRepo.now
        src = now?.service ?: MusicRepo.sources(act).firstOrNull()
        image(now?.np?.let { it.largeImageUrl ?: it.imageUrl })
        answered = 0
        val r = ++req
        fun one() { if (r == req && ++answered == 2) lay() }
        src?.let { s -> MusicRepo.devices(s) { list -> if (r == req) devices = list.orEmpty(); one() } } ?: one()
        HomeRepo.speakers(act) { list ->
            if (r == req) {
                speakers = list.orEmpty()
                for (s in speakers) HomeRepo.state(s.id)?.let { states[s.id] = it }
                if (showing) watchSpeakers()
            }
            one()
        }
        postDelayed({ if (r == req && answered < 2) { answered = 2; lay() } }, ANSWER_MS)
    }

    override fun onShown() {
        showing = true
        MusicRepo.watch(act, this) { n -> now = n; lay() }
        watchSpeakers()
    }

    override fun onHidden() {
        showing = false
        MusicRepo.unwatch(this)
        watch?.close()
        watch = null
    }

    private fun watchSpeakers() {
        watch?.close()
        watch = null
        if (speakers.isEmpty()) return
        watch = HomeRepo.watch(act, speakers.map { it.id }) { st -> states[st.id] = st; lay() }
    }

    /** The two lists, top to bottom (rows are made once and reused). */
    private fun lay() {
        if (answered < 2) return
        val names = speakers.map { it.name.lowercase() }.toSet()
        val shown = devices.filter { it.name.lowercase() !in names }
        var y = px(TOP)
        val svc = src?.name.orEmpty()
        devicesTitle.text = t("music.output.devices") + if (svc.isEmpty()) "" else "  ·  " + t("music.output.via", svc)
        y += px(TITLE_TO_ROW)
        while (deviceRows.size < shown.size) deviceRows += row().also { r -> r.onClick = { (r.payload as? MusicDevice)?.let(::transfer) } }
        val n = now?.np
        deviceRows.forEachIndexed { i, r ->
            val d = shown.getOrNull(i)
            r.visibility = if (d == null) GONE else VISIBLE
            d ?: return@forEachIndexed
            r.payload = d
            r.title = if (d.name == NAVI) t("music.output_navi") else d.name
            val active = d.active || d.id == n?.deviceId
            r.checked = active
            r.chip = if (active && n?.playing == true) t("music.state.playing") else t("music.state.ready")
            r.chipLit = active && n?.playing == true
            body.move(r, rowX, y)
            y += px(ROW_H + ROW_GAP)
        }
        note.text = if (shown.isEmpty() && src != null) t("music.no_devices") else ""
        if (shown.isEmpty()) y += px(ROW_H)
        val home = HomeRepo.status(act)
        homeTitle.visibility = if (speakers.isEmpty()) GONE else VISIBLE
        y += px(SECTION_GAP)
        homeTitle.text = t("music.output.home") + (home?.name?.let { "  ·  " + t("music.output.via", it) } ?: "")
        body.moveY(homeTitle, y - homeTitle.ascent)
        y += px(TITLE_TO_ROW)
        while (speakerRows.size < speakers.size) speakerRows += row().also { r ->
            r.onClick = { (r.payload as? Speaker)?.let(::playThere) }
            keys(r) { code -> (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) && volume(r, code == KeyEvent.KEYCODE_DPAD_RIGHT) }
        }
        speakerRows.forEachIndexed { i, r ->
            val s = speakers.getOrNull(i)
            r.visibility = if (s == null) GONE else VISIBLE
            s ?: return@forEachIndexed
            r.payload = s
            r.title = s.name
            val st = SpeakerVolume.state(s, states)
            val md = st?.media
            r.faded = st != null && !st.available
            r.chip = when {
                st != null && !st.available -> t("music.state.away")
                md?.playing == true && !md.title.isNullOrEmpty() -> t("music.state.playing_title", md.title)
                md?.playing == true -> t("music.state.playing")
                else -> t("music.state.ready")
            }
            r.chipLit = md?.playing == true
            r.volume = SpeakerVolume.of(SpeakerVolume.members(s, states), states) ?: -1
            body.move(r, rowX, y)
            y += px(ROW_H + ROW_GAP)
        }
        val canGroup = speakers.count { !it.group } >= 2
        groupRow.visibility = if (canGroup) VISIBLE else GONE
        if (canGroup) body.move(groupRow, rowX, y)
        if (isShown && unchosen()) defaultFocus()?.requestFocus()
    }

    private fun row(): FocusOutputRow = body.item(FocusOutputRow(context, th), rowX, px(TOP), rowW, px(ROW_H))

    /** A lower row in view: the list scrolls inside the panel. */
    private fun follow(focused: View?) {
        val v = focused as? FocusOutputRow ?: return
        val top = (v.layoutParams as FrameLayout.LayoutParams).topMargin + v.pad
        val end = top + px(ROW_H)
        val y = when {
            end - body.scrollY > px(PANEL_BOTTOM - 30f) -> (end - px(PANEL_BOTTOM - 30f)).toInt()
            top - body.scrollY < px(TOP) -> maxOf(0, (top - px(TOP + TITLE_TO_ROW)).toInt())
            else -> return
        }
        body.to(y, animate = isShown)
    }

    private fun transfer(d: MusicDevice) {
        val s = src ?: return
        MusicRepo.transfer(s, d.id) { err -> if (err != null) act.toast(err) }
        HomeRepo.sentTo?.let { id -> if (states[id]?.media?.playing == true) HomeRepo.speakerControl(act, id, MusicControl.PAUSE) { e -> act.toast(e) } }
        HomeRepo.sentTo = null
        postDelayed({ src?.let { s2 -> MusicRepo.devices(s2) { list -> if (list != null) { devices = list; lay() } } } }, 1500)
    }

    /** What plays now (its album or playlist, else the track), else what played last, through the home on [s]. */
    private fun playThere(s: Speaker) {
        val n = now
        val link = n?.let { MusicRepo.shareLink(it.service, it.np.contextUri) ?: MusicRepo.shareLink(it.service, it.np.trackUri) }
        if (link != null) return send(s, link, n)
        MusicRepo.lastPlayed(act) { l ->
            val lk = l?.let { (src, last) -> MusicRepo.shareLink(src, last.context.uri) }
            if (lk == null) act.toast(t("music.output.nothing")) else send(s, lk, null)
        }
    }

    private fun send(s: Speaker, link: String, n: MusicNow?) {
        HomeRepo.playOn(act, s.id, link) { err ->
            if (err != null) return@playOn act.toast(err)
            if (n?.np?.playing == true) MusicRepo.control(n.service, MusicControl.PAUSE)
            act.toast(t("music.output.sent", s.name))
        }
    }

    private fun volume(r: FocusOutputRow, up: Boolean): Boolean {
        val s = r.payload as? Speaker ?: return true
        HomeRepo.stepVolume(act, SpeakerVolume.members(s, states), up) { e -> act.toast(e) }?.let { r.volume = it }
        return true
    }

    private fun image(url: String?) {
        coverArt = url?.let { ThemeArt.COVER + it }
        host.artChanged(this)
        cover.payload = url
        val s = px(560f).toInt()
        cover.loadPicture(url, s, s) { cover.image = it }
    }

    override fun reloadPictures() {
        super.reloadPictures()
        val s = px(560f).toInt()
        cover.loadPicture(cover.payload as? String, s, s) { cover.image = it }
    }

    private companion object {
        const val PANEL_W = 640f
        const val PANEL_BOTTOM = 980f
        const val PAD = 30f
        const val TOP = 270f
        const val TITLE_TO_ROW = 26f
        const val ROW_H = 72f
        const val ROW_GAP = 10f
        const val SECTION_GAP = 46f
        const val NAVI = "Navi"
        const val ANSWER_MS = 2000L
    }
}
