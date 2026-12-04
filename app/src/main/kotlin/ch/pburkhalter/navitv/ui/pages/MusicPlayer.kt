package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.MusicNow
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicItem
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * The player (08, 38 paused, 44 with the queue, 53 a live station): full screen on the dark gradient with the cover as
 * a colour field (owner 2026-11-29, vol-a-player-gruppe); the cover, title, artist, room; ⏮ ⏯ ⏭ and the volume (variant
 * A: a round 🔈 that opens into „🔈 ‹ 35 % ›“ when focused, Left/Right in steps of 5) (a station: "Radio beenden"), the
 * progress with the times (Left/Right on it seek when the service can), "Als Nächstes" beside it (Right from the room
 * line). It follows the active output ([ActiveOutputs]): the service's playback, or a speaker of the home that plays
 * (its pushed state; the controls and the volume go through the home; the room line „Lautsprecher Wohnung · 3
 * Lautsprecher“). What the service plays is asked every 5 s while it shows; the progress runs on in between (only its
 * view redraws, once a second).
 */
@SuppressLint("ViewConstructor")
class MusicPlayerPage(host: StackHost) : StackPage(host) {
    override val fullscreen = true
    private val backItem = back(t("music.now_playing"), light = true)
    private val cover = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = th.panelRadius }
    private val title = text(textPaint(th.hero, th.light, 700), dx(800f), px(380f), right - dx(800f))
    private val artist = text(textPaint(th.section, th.light), dx(800f), px(430f), right - dx(800f))
    /**
     * The room line (the device and „Zufallswiedergabe an“) is a pill: OK opens the Audioausgabe (design 50: the account's
     * devices, ✓ on the one that plays; owner 2026-11-25, Navi itself is one of them). Its text sits on the title's axis.
     */
    private val output = ChoicePill(context, th, "", 0, size = th.body, inset = px(16f)).apply { light = true }
    private val prev = PlayerButton(context, th, PlayerButton.PREVIOUS)
    private val toggle = PlayerButton(context, th, PlayerButton.PAUSE)
    private val next = PlayerButton(context, th, PlayerButton.NEXT)
    private val volume = VolumeButton(context, th)
    /** A volume set here, shown until the answers carry it. */
    private var heldVolume = -1
    private var heldAt = 0L
    /** The output the page shows ([ActiveOutputs.pick]); the home's speakers and their pushed states for it. */
    private var out: ch.pburkhalter.navitv.content.ActiveOutput? = null
    private var speakers: List<ch.pburkhalter.navitv.core.Speaker> = emptyList()
    private val speakerStates = HashMap<String, ch.pburkhalter.navitv.core.EntityState>()
    private var speakerWatch: AutoCloseable? = null
    private val stop = TextButton(context, th, t("music.stop_radio"), primary = false, inverse = true)
    private val seek = PlayerSeek(context, th)
    private val liveText = text(textPaint(th.caption, th.light, 600), dx(800f), px(685f), px(400f), text = "●  " + t("music.live"))
    private val queue = QueuePanel(context, th)
    private var now: MusicNow? = null
    private var expected: MusicItem? = null
    /** When [expected] was asked to play: answers from before describe what played until then. */
    private var expectedAt = 0L
    /** [expected] has no answer of the service yet (a speaker's state does not replace it meanwhile). */
    private var waiting = false
    private var coverArt: String? = null
    private var showing = false
    /**
     * Where the last seek went and when: the progress runs on from there for [SEEK_HOLD_MS] (answers in between may
     * still describe the old position), and further seeks add to it (3 × Right = +90 s, not +30).
     */
    private var seekTo = 0L
    private var seekAt = 0L

    /** A design x (render.py places the player for the 112 px margin) moved with the margin token. */
    private fun dx(v: Float) = px(v) + m - px(112f)

    /** The cover comes back at once (not with the next answer). */
    override fun reloadPictures() = image(cover.payload as? String)

    init {
        item(cover, dx(200f), px(260f), px(500f), px(500f))
        // The body line at baseline 478 as before, the pill around it (48 px, text 16 px in).
        item(output, dx(800f) - px(16f), px(478f) - th.body * 0.36f - px(24f), px(200f), px(48f))
        output.onClick = { MusicViews.output(host) }
        // The design's glyphs "◀◀   ❚❚   ▶▶" at y 605 as three round buttons centred on them.
        val d = px(76f)
        item(prev, dx(830f) - d / 2, px(592f) - d / 2, d, d)
        item(toggle, dx(966f) - d / 2, px(592f) - d / 2, d, d)
        item(next, dx(1096f) - d / 2, px(592f) - d / 2, d, d)
        // vol-a-player-gruppe: the round 🔈 at 1226, growing to the right into its value when focused.
        item(volume, dx(1226f) - d / 2, px(592f) - d / 2, d, d)
        resize(volume, volume.full)
        volume.onStep = { up -> stepVolume(up) }
        keys(volume) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> next.requestFocus() || output.requestFocus()
                KeyEvent.KEYCODE_DPAD_RIGHT -> queue.open() || output.requestFocus()
                else -> false
            }
        }
        volume.visibility = INVISIBLE
        item(stop, dx(800f), px(560f), stop.widthFor(), th.buttonHeight)
        stop.onDark = true
        item(seek, dx(800f), px(664f), px(750f), px(80f))
        put(queue, right - px(208f) - queue.pad, px(260f) - queue.pad, px(208f) + 2 * queue.pad, px(500f) + 2 * queue.pad)
        prev.onClick = { control(MusicControl.PREVIOUS) }
        toggle.onClick = { control(MusicControl.TOGGLE) }
        next.onClick = { control(MusicControl.NEXT) }
        stop.onClick = { control(MusicControl.PAUSE); host.main.goBack() }
        seek.onSeek = { delta ->
            (out as? ch.pburkhalter.navitv.content.ActiveOutput.Service)?.now?.let { n ->
                val to = (position(n) + delta).coerceIn(0, n.np.durationMs)
                seekTo = to
                seekAt = android.os.SystemClock.uptimeMillis()
                seek.position(to)
                MusicRepo.seek(n.service, to)
            }
        }
        // „Als Nächstes“ from the room line (Right from ⏭ is the volume now).
        keys(output) { code -> code == KeyEvent.KEYCODE_DPAD_RIGHT && queue.open() }
        keys(queue) { code -> (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_BACK) && queue.close(output) }
        queue.visibility = INVISIBLE
        liveText.visibility = GONE
        stop.visibility = GONE
    }

    override val art: String? get() = ThemeArt.DARK_ART + (coverArt ?: "lake")

    /** The page's backdrop: the cover as a colour field on the dark gradient ([ThemeArt.COVER]). */
    private fun field(url: String?) {
        val a = url?.let { ThemeArt.COVER + it }
        if (a != coverArt) { coverArt = a; host.artChanged(this) }
    }

    override fun defaultFocus(): View? = if (stop.visibility == VISIBLE) stop else toggle

    /** What is about to play (shown at once, until the service answers). */
    fun expect(item: MusicItem?) {
        expected = item
        expectedAt = android.os.SystemClock.uptimeMillis()
        waiting = item != null
        if (item != null) {
            title.text = item.title
            artist.text = item.subtitle
            image(item.largeImageUrl ?: item.imageUrl)
            field(item.imageUrl ?: item.largeImageUrl)
            live(item.kind == MusicKind.STATION)
        }
    }

    override fun onShown() {
        showing = true
        MusicRepo.watch(act, this) { n -> bind(n) }
        ch.pburkhalter.navitv.content.HomeRepo.speakers(act) { list ->
            speakers = list.orEmpty()
            for (s in speakers) ch.pburkhalter.navitv.content.HomeRepo.state(s.id)?.let { speakerStates[s.id] = it }
            speakerWatch?.close()
            speakerWatch = if (!showing || speakers.isEmpty()) null else ch.pburkhalter.navitv.content.HomeRepo.watch(act, speakers.map { it.id }) { st ->
                speakerStates[st.id] = st
                bind(now)
            }
            bind(now)
        }
        removeCallbacks(tick)
        post(tick)
    }

    override fun onHidden() {
        showing = false
        MusicRepo.unwatch(this)
        speakerWatch?.close()
        speakerWatch = null
        removeCallbacks(tick)
        queue.close(null)
    }

    /**
     * Once a second while it plays: the progress runs on (one small view). Ten minutes without a key it rests (no
     * redraw; checked every 5 s, the next key brings it back).
     */
    private val tick = object : Runnable {
        override fun run() {
            if (!showing) return
            val idle = ch.pburkhalter.navitv.util.Idle.isIdle()
            if (!idle) when (val o = out) {
                is ch.pburkhalter.navitv.content.ActiveOutput.Service -> o.now.let { n -> if (n.np.playing && n.np.durationMs > 0) seek.position(position(n)) }
                is ch.pburkhalter.navitv.content.ActiveOutput.Home -> if (o.state.media?.playing == true) seek.position(ch.pburkhalter.navitv.content.ActiveOutputs.homePosition(o).first)
                null -> {}
            }
            postDelayed(this, if (idle) 5000 else 1000)
        }
    }

    /** The position now: from the last seek while it is fresh, else from the service's last answer. */
    private fun position(n: MusicNow): Long {
        val t = android.os.SystemClock.uptimeMillis()
        if (seekAt == 0L || t - seekAt >= SEEK_HOLD_MS) return n.positionMs(t)
        return if (n.np.playing) (seekTo + (t - seekAt)).coerceAtMost(maxOf(n.np.durationMs, seekTo)) else seekTo
    }

    private fun bind(n: MusicNow?) {
        if (n != null && expected != null && n.at < expectedAt) return
        now = n
        // Something asked to play here and not answered yet: it stays what the page shows.
        if (n != null && n.at >= expectedAt) waiting = false
        if (waiting) return
        val o = ch.pburkhalter.navitv.content.ActiveOutputs.pick(n, speakers, speakerStates, ch.pburkhalter.navitv.content.HomeRepo.sentTo)
        out = o
        bindVolume()
        if (o is ch.pburkhalter.navitv.content.ActiveOutput.Home) return bindHome(o)
        val np = n?.np ?: return
        title.text = np.title
        artist.text = np.artist
        // The room and, when the service tells, that it shuffles ("Wohnzimmer · Zufallswiedergabe an"), as the output pill.
        room(listOfNotNull(np.device, t("music.shuffle_on").takeIf { np.shuffle == true }).joinToString(" · "))
        toggle.kind = if (np.playing) PlayerButton.PAUSE else PlayerButton.PLAY
        val isLive = np.durationMs <= 0 && MusicRepo.live(expected)
        live(isLive)
        seek.duration = np.durationMs
        seek.seekable = ch.pburkhalter.navitv.core.MusicFeature.SEEK in n.service.features
        // Another track: an earlier seek no longer applies.
        if (np.trackUri != trackUri) { trackUri = np.trackUri; seekAt = 0L }
        seek.position(position(n))
        image(np.largeImageUrl ?: np.imageUrl)
        field(np.imageUrl ?: np.largeImageUrl)
        if (ch.pburkhalter.navitv.core.MusicFeature.QUEUE in n.service.features && queue.visibility == VISIBLE) loadQueue(n)
        queue.available = ch.pburkhalter.navitv.core.MusicFeature.QUEUE in n.service.features && !isLive
        queue.onOpen = { loadQueue(n) }
    }

    /** A speaker of the home plays: its track, its progress (no seeking, no queue), its room line „… · 3 Lautsprecher“. */
    private fun bindHome(o: ch.pburkhalter.navitv.content.ActiveOutput.Home) {
        val md = o.state.media ?: return
        title.text = md.title.orEmpty()
        artist.text = md.artist.orEmpty()
        room(ch.pburkhalter.navitv.content.ActiveOutputs.roomLine(o, speakers))
        toggle.kind = if (md.playing) PlayerButton.PAUSE else PlayerButton.PLAY
        live(false)
        val (pos, dur) = ch.pburkhalter.navitv.content.ActiveOutputs.homePosition(o)
        seek.duration = dur
        seek.seekable = false
        seek.position(pos)
        image(md.image)
        field(md.image)
        queue.close(output)
        queue.available = false
    }

    /** The room line as the output pill („Wohnzimmer · Zufallswiedergabe an“, „Lautsprecher Wohnung · 3 Lautsprecher“). */
    private fun room(line: String) {
        if (line != output.label.removeSuffix(OUTPUT_MARK)) {
            output.label = line + OUTPUT_MARK
            resize(output, textPaint(th.body, th.ink, 600).measureText(output.label) + px(32f))
        }
        output.visibility = if (line.isEmpty()) INVISIBLE else VISIBLE
    }

    /** The output's volume (variant A): shown while it is known; a value set here stays until the answers carry it. */
    private fun bindVolume() {
        val o = out
        val real = o?.let { ch.pburkhalter.navitv.content.ActiveOutputs.volume(it, speakerStates) }
        val v = if (heldVolume >= 0 && ch.pburkhalter.navitv.content.ActiveOutputs.clock() - heldAt < ch.pburkhalter.navitv.content.ActiveOutputs.HOLD_MS) heldVolume else real
        if (v == real) heldVolume = -1
        if (v == null && volume.isFocused) toggle.requestFocus()
        volume.visibility = if (v == null) INVISIBLE else VISIBLE
        if (v != null) volume.value = v
    }

    private fun stepVolume(up: Boolean) {
        val o = out ?: return
        ch.pburkhalter.navitv.content.ActiveOutputs.step(act, o, volume.value, up) { e -> act.toast(e) }
            ?.let { heldVolume = it; heldAt = ch.pburkhalter.navitv.content.ActiveOutputs.clock(); volume.value = it }
    }

    private fun loadQueue(n: MusicNow) = MusicRepo.queue(n.service) { q -> queue.items = q.orEmpty().take(8).map { it.item.title } }

    private fun live(on: Boolean) {
        // Only a focused control that is about to disappear hands the focus on (a station has only "Radio beenden"),
        // before it goes: every other answer leaves the focus where the person put it.
        val controls = listOf(prev, toggle, next, seek)
        val losing = if (on) controls.any { it.isFocused } else stop.isFocused
        val c = if (on) GONE else VISIBLE
        if (on) stop.visibility = VISIBLE else for (v in controls) if (v.visibility != c) v.visibility = c
        if (losing) (if (on) stop else toggle).requestFocus()
        if (on) { for (v in controls) if (v.visibility != c) v.visibility = c } else stop.visibility = GONE
        liveText.visibility = if (on) VISIBLE else GONE
    }

    private fun image(url: String?) {
        // The same cover again (every answer): nothing to load, unless its picture was dropped meanwhile.
        if (cover.payload == url && (url == null || cover.image != null || cover.request != null)) return
        cover.payload = url
        val s = px(500f).toInt()
        cover.loadPicture(url, s, s) { cover.image = it }
    }

    private var trackUri: String? = null

    private fun control(action: MusicControl) {
        val o = out ?: return
        // Shown at once; the real state follows a moment later.
        if (action == MusicControl.TOGGLE) toggle.kind = if (toggle.kind == PlayerButton.PAUSE) PlayerButton.PLAY else PlayerButton.PAUSE
        when (o) {
            is ch.pburkhalter.navitv.content.ActiveOutput.Service -> MusicRepo.control(o.now.service, action)
            is ch.pburkhalter.navitv.content.ActiveOutput.Home -> ch.pburkhalter.navitv.content.HomeRepo.speakerControl(act, o.speaker.id, action) { e -> act.toast(e) }
        }
    }
}

/** How long the player's progress follows its own last seek before the service's answers count again. */
private const val SEEK_HOLD_MS = 3000L

/** After the music player's output pill: it opens a choice. */
private const val OUTPUT_MARK = "  ›"
