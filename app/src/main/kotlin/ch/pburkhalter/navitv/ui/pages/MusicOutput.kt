package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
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
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.ScrollLayer
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * The Audioausgabe (owner 2026-11-29, draft musik-c-audioausgabe; Für dich's output chip and the player's room line):
 * the music service's devices („Geräte · über Spotify“: OK moves the playback there), then the home's speakers
 * („Lautsprecher im Haus · über Home Assistant“, always, not only when the service lists them): their state (spielt /
 * bereit), the volume ‹ x % › with Left/Right (on the multiples of 5; the home's group shows its quietest member and
 * sets every member: [SpeakerVolume]), OK plays what plays now (else what played last) there through the home
 * and pauses Navi's own playback; the home's group of them as one row, and „Lautsprecher gruppieren ›“. A speaker the
 * service also lists (the same name: Sonos registers under its room) shows once, as the home's. States are pushed.
 */
@SuppressLint("ViewConstructor")
class MusicOutputPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("music.output"), t("music.output_path"))
    private val body = object : ScrollLayer(context, px(TOP - 40f), px(1080f)) {
        override fun requestChildFocus(child: View?, focused: View?) {
            super.requestChildFocus(child, focused)
            follow(focused)
        }
    }
    private val devicesTitle = body.text(textPaint(th.body, th.ink, 700), m, px(TOP), px(ROW_W))
    private val homeTitle = body.text(textPaint(th.body, th.ink, 700), m, px(TOP), px(ROW_W))
    private val note = body.text(textPaint(th.body, th.muted), m, px(TOP + 60f), px(ROW_W))
    private val deviceRows = ArrayList<OutputRow>()
    private val speakerRows = ArrayList<OutputRow>()
    private val groupRow = OutputRow(context, th)

    private var src: MusicSource? = null
    private var now: MusicNow? = null
    private var devices: List<MusicDevice> = emptyList()
    private var speakers: List<Speaker> = emptyList()
    private val states = HashMap<String, EntityState>()
    private var watch: AutoCloseable? = null
    private var showing = false
    private var bottom = 0f

    init {
        addView(body, FrameLayout.LayoutParams(-1, -1))
        body.item(groupRow, m, px(TOP), px(ROW_W), px(ROW_H))
        groupRow.title = t("music.group.title")
        groupRow.link = true
        groupRow.onClick = { host.push(host.page(MusicGroupPage::class.java) { MusicGroupPage(host) }.also { it.bind() }) }
        groupRow.visibility = GONE
        homeTitle.visibility = GONE
    }

    override val art: String? get() = th.pages["music"]

    override fun defaultFocus(): View? = (deviceRows + speakerRows).firstOrNull { it.visibility == VISIBLE && it.checked }
        ?: (deviceRows + speakerRows).firstOrNull { it.visibility == VISIBLE } ?: backItem

    /**
     * The service's devices and the home's speakers, asked now; the lists show when both answered (at most
     * [ANSWER_MS]), so no row moves under the focus when the second one comes.
     */
    fun bind() {
        now = MusicRepo.now
        src = now?.service ?: MusicRepo.sources(act).firstOrNull()
        answered = 0
        val r = ++req
        val both = 2
        fun one() { if (r == req && ++answered == both) lay() }
        src?.let { s -> MusicRepo.devices(s) { list -> if (r == req) devices = list.orEmpty(); one() } } ?: one()
        HomeRepo.speakers(act) { list ->
            if (r == req) {
                speakers = list.orEmpty()
                for (s in speakers) HomeRepo.state(s.id)?.let { states[s.id] = it }
                if (showing) watchSpeakers()
            }
            one()
        }
        postDelayed({ if (r == req && answered < both) { answered = both; lay() } }, ANSWER_MS)
    }

    /** Answers to [bind]'s questions so far; the lists show at both. */
    private var answered = 0
    private var req = 0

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
            body.move(r, m, y)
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
            // A group: its first member that plays stands for it, its volume is the quietest member's.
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
            body.move(r, m, y)
            y += px(ROW_H + ROW_GAP)
        }
        val canGroup = speakers.count { !it.group } >= 2
        groupRow.visibility = if (canGroup) VISIBLE else GONE
        if (canGroup) { body.move(groupRow, m, y); y += px(ROW_H + ROW_GAP) }
        bottom = y
        if (isShown && unchosen()) defaultFocus()?.requestFocus()
    }

    private fun row(): OutputRow = body.item(OutputRow(context, th), m, px(TOP), px(ROW_W), px(ROW_H))

    /** A lower row in view: the list scrolls so the focused row ends above the content's bottom. */
    private fun follow(focused: View?) {
        val v = focused as? OutputRow ?: return
        val top = (v.layoutParams as FrameLayout.LayoutParams).topMargin + v.pad
        val end = top + px(ROW_H)
        val y = when {
            end - body.scrollY > px(CONTENT_BOTTOM) -> (end - px(CONTENT_BOTTOM)).toInt()
            top - body.scrollY < px(TOP) -> maxOf(0, (top - px(TOP + TITLE_TO_ROW)).toInt())
            else -> return
        }
        body.to(y, animate = isShown)
    }

    private fun transfer(d: MusicDevice) {
        val s = src ?: return
        MusicRepo.transfer(s, d.id) { err -> if (err != null) act.toast(err) }
        // What Navi sent to a speaker comes back here: the speaker stops.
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
            // Navi's own playback pauses (the music goes on there).
            if (n?.np?.playing == true) MusicRepo.control(n.service, MusicControl.PAUSE)
            act.toast(t("music.output.sent", s.name))
        }
    }

    /** One step [up] or down (a group: every member to the new value). */
    private fun volume(r: OutputRow, up: Boolean): Boolean {
        val s = r.payload as? Speaker ?: return true
        HomeRepo.stepVolume(act, SpeakerVolume.members(s, states), up) { e -> act.toast(e) }?.let { r.volume = it }
        return true
    }

    private companion object {
        /** draft C: the first section's title baseline, rows 72 high and 1000 wide, 12 apart. */
        const val TOP = 291f
        const val TITLE_TO_ROW = 31f
        const val ROW_W = 1000f
        const val ROW_H = 72f
        const val ROW_GAP = 12f
        const val SECTION_GAP = 52f
        const val NAVI = "Navi"
        const val ANSWER_MS = 2000L
    }
}

/**
 * Lautsprecher gruppieren (owner 2026-11-29): the speaker that leads (the one Navi sent music to, else the one that
 * plays, else the first) with the group's volume (its quietest member's; Left/Right set every member, [SpeakerVolume])
 * and the others; OK on another one lets it play with the leader or alone again.
 */
@SuppressLint("ViewConstructor")
class MusicGroupPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("music.group.title"), "")
    private val rows = ArrayList<OutputRow>()
    private var speakers: List<Speaker> = emptyList()
    private val states = HashMap<String, EntityState>()
    private var watch: AutoCloseable? = null
    private var leader: Speaker? = null

    override val art: String? get() = th.pages["music"]

    override fun defaultFocus(): View? = rows.firstOrNull { it.visibility == VISIBLE && it.isFocusable && it.payload !== leader } ?: backItem

    fun bind() {
        leader = null
        HomeRepo.speakers(act) { list ->
            speakers = list.orEmpty().filter { !it.group }
            for (s in speakers) HomeRepo.state(s.id)?.let { states[s.id] = it }
            watch?.close()
            watch = if (isShown) HomeRepo.watch(act, speakers.map { it.id }) { st -> states[st.id] = st; lay() } else null
            lay()
            if (isShown && unchosen()) defaultFocus()?.requestFocus()
        }
    }

    override fun onShown() {
        if (watch == null && speakers.isNotEmpty()) watch = HomeRepo.watch(act, speakers.map { it.id }) { st -> states[st.id] = st; lay() }
    }

    override fun onHidden() {
        watch?.close()
        watch = null
    }

    private fun lay() {
        // The leader stays while the page shows (its rows do not move under the focus when a speaker joins).
        val l = leader?.takeIf { it in speakers } ?: pickLeader()
        leader = l
        head.second.text = if (l == null) t("music.output_path") else t("music.group.sub", l.name)
        val with = l?.let { states[it.id]?.media?.grouped }.orEmpty()
        val order = listOfNotNull(l) + speakers.filter { it !== l }
        while (rows.size < order.size) rows += item(OutputRow(context, th), m, px(300f), px(1000f), px(72f)).also { r ->
            r.onClick = { (r.payload as? Speaker)?.let { s -> toggle(r, s) } }
            keys(r) { code ->
                val side = (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) && r.payload === leader
                if (side) HomeRepo.stepVolume(act, together(), code == KeyEvent.KEYCODE_DPAD_RIGHT) { e -> act.toast(e) }?.let { r.volume = it }
                side
            }
        }
        rows.forEachIndexed { i, r ->
            val s = order.getOrNull(i)
            r.visibility = if (s == null) GONE else VISIBLE
            s ?: return@forEachIndexed
            r.payload = s
            r.title = s.name
            r.chip = if (s === l) t("music.group.leads") else ""
            r.chipLit = s === l
            r.checked = s !== l && s.id in with
            r.volume = if (s === l) SpeakerVolume.of(together(), states) ?: -1 else -1
            move(r, m, px(300f + i * 84f))
        }
    }

    /**
     * The speaker Navi sent music to (a group's first member), else the leader of the group of one that plays (Sonos
     * names it first), else the one that plays, else the first.
     */
    private fun pickLeader(): Speaker? {
        val sent = HomeRepo.sentTo?.let { id -> HomeRepo.speakersNow().firstOrNull { it.id == id } }
        speakers.firstOrNull { it.id == (sent?.members?.firstOrNull() ?: sent?.id) }?.let { return it }
        val p = speakers.firstOrNull { states[it.id]?.media?.playing == true } ?: return speakers.firstOrNull()
        val lead = states[p.id]?.media?.grouped?.firstOrNull()
        return speakers.firstOrNull { it.id == lead } ?: p
    }

    /** The leader and who plays with it now. */
    private fun together(): List<String> = leader?.let { l -> (listOf(l.id) + states[l.id]?.media?.grouped.orEmpty()).distinct() }.orEmpty()

    private fun toggle(r: OutputRow, s: Speaker) {
        val l = leader ?: return
        if (s === l) return
        val on = !r.checked
        r.checked = on
        if (on) HomeRepo.group(act, l.id, listOf(s.id)) { e -> act.toast(e); r.checked = false }
        else HomeRepo.ungroup(act, s.id) { e -> act.toast(e); r.checked = true }
    }
}

/**
 * A row of the Audioausgabe (draft C): the name, at the right the state as a chip („spielt“ light, „bereit“ calm), the
 * volume („🔈 35 %“, focused „🔈 ‹ 35 % ›“: Left/Right change it), a ✓ ([checked]: where it plays, a grouped speaker) or
 * › ([link]); [faded] a speaker that does not answer.
 */
@SuppressLint("ViewConstructor")
class OutputRow(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    var title = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var chip = ""
        set(v) { if (v == field) return; field = v; chipW = if (v.isEmpty()) 0f else chipText.measureText(v); invalidate() }
    var chipLit = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** 0..100, < 0 = none. */
    var volume = -1
        set(v) {
            if (v == field) return
            field = v
            volumeText = if (v < 0) "" else t("format.percent", v)
            volumeFocused = if (v < 0) "" else "‹  $volumeText  ›"
            invalidate()
        }
    var checked = false
        set(v) { if (v == field) return; field = v; invalidate() }
    var link = false
        set(v) { if (v == field) return; field = v; invalidate() }
    var faded = false
        set(v) { if (v == field) return; field = v; invalidate() }

    private val idle = fillPaint(th.rowFill)
    private val focus = fillPaint(th.focusFill)
    private val titleFit = Fitted(textPaint(th.bodyLarge, th.ink, 600))
    private val chipText = textPaint(th.px(20f), th.ink, 600)
    private val chipLight = fillPaint(th.primary)
    private val chipCalm = fillPaint(th.calm)
    private val valueText = textPaint(th.body, th.ink, 600, Paint.Align.RIGHT)
    private val icon = Glyphs.paint(th.px(22f), th.ink)
    private val tick = Glyphs.paint(th.px(26f), th.ink)
    private val path = Path()
    private var chipW = 0f
    private var volumeText = ""
    /** „‹  35 %  ›“ while focused (made when the volume changes, not per draw). */
    private var volumeFocused = ""

    init {
        radius = th.rowRadius
        fairyX = 0.985f; fairyY = 0.06f; fairyScale = 0.4f
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, if (focused) focus else idle)
        val alpha = if (faded) 128 else 255
        titleFit.paint.alpha = alpha
        val cy = r.centerY()
        var end = r.right - th.px(28f)
        path.rewind()
        when {
            checked -> { Glyphs.add(path, Glyphs.TICK, end - th.px(26f), cy - th.px(13f), th.px(26f)); canvas.drawPath(path, tick); end -= th.px(26f + 24f) }
            link -> { Glyphs.add(path, Glyphs.CHEVRON, end - th.px(22f), cy - th.px(11f), th.px(22f)); canvas.drawPath(path, icon); end -= th.px(22f + 24f) }
        }
        if (volumeText.isNotEmpty()) {
            val base = cy + valueText.textSize * 0.36f
            val text = if (focused) volumeFocused else volumeText
            canvas.drawText(text, end, base, valueText)
            end -= valueText.measureText(text) + th.px(10f)
            path.rewind()
            Glyphs.add(path, Glyphs.SPEAKER, end - th.px(22f), cy - th.px(11f), th.px(22f))
            canvas.drawPath(path, icon)
            end -= th.px(22f + 24f)
        }
        if (chip.isNotEmpty()) {
            val h = th.px(34f)
            val w = chipW + th.px(28f)
            canvas.drawRoundRect(end - w, cy - h / 2, end, cy + h / 2, h / 2, h / 2, if (chipLit) chipLight else chipCalm)
            canvas.drawText(chip, end - w + th.px(14f), cy + chipText.textSize * 0.36f, chipText)
            end -= w + th.px(20f)
        }
        val x = r.left + th.px(28f)
        canvas.drawText(titleFit.of(title, end - x), x, cy + titleFit.paint.textSize * 0.36f, titleFit.paint)
    }
}
