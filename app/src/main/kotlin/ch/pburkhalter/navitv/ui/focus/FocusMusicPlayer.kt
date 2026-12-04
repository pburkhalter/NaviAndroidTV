package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.ActiveOutput
import ch.pburkhalter.navitv.content.ActiveOutputs
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.MusicNow
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicItem
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.Speaker
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.FRound
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.MusicViews
import ch.pburkhalter.navitv.ui.pages.PlayerSeek
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.util.Idle

/**
 * Fokus's player (docs/designs.md → Fokus → Musik-Player; mockup docs/designs/fokus/musik.png): the cover large at the
 * left on its own colour field, the title, the artist, the album, the room line (OK: the Audioausgabe),
 * ⏮ ⏯ ⏭, the queue and the volume as round controls, a thin progress line with the times, „Als Nächstes“ under it.
 * The header's path ends in the album („Home · Musik · Seenland“). It follows the active output like Klar's player
 * ([ch.pburkhalter.navitv.ui.pages.MusicPlayerPage]): the service's playback or a speaker of the home that plays; what the
 * service plays is asked while it shows, the progress runs on in between (only its own view redraws, once a second).
 */
@SuppressLint("ViewConstructor")
class FocusPlayerPage(host: StackHost) : StackPage(host) {
    private val cover = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = px(14f) }
    private val textX = px(940f)
    private val textW = right - textX
    private val nowLabel = text(textPaint(px(22f), th.muted, 500), textX, px(330f), textW)
    private val title = text(textPaint(px(76f), th.ink, 700), textX, px(400f), textW)
    private val artist = text(textPaint(px(32f), th.ink), textX, px(458f), textW)
    private var artistName = ""
    private val output = RoomLine(context, th)
    private val prev = FRound(context, th, R.drawable.ic_skip_previous, t("music.previous"))
    private val toggle = FRound(context, th, R.drawable.ic_pause, t("music.play_pause"))
    private val next = FRound(context, th, R.drawable.ic_skip_next, t("music.next"))
    private val queueButton = FRound(context, th, R.drawable.ic_list, t("music.up_next"))
    private val volume = FRound(context, th, R.drawable.ic_volume_up, t("music.volume"))
    private val volumeReadout = text(textPaint(px(24f), th.ink, 500), textX + px(452f), px(599f), px(200f))
    private var volumeValue = 0
    private val stop = FButton(context, th, t("focus.music.stop_radio"))
    private val seek = PlayerSeek(context, th)
    private val liveText = text(textPaint(px(22f), th.on, 600), px(300f), px(900f), px(400f), text = "●  " + t("music.live"))
    private val upNext = text(textPaint(px(22f), th.muted), px(300f), px(963f), px(1400f))
    private val queue = FocusQueuePanel(context, th)
    private var playing = true

    private var heldVolume = -1
    private var heldAt = 0L
    private var out: ActiveOutput? = null
    private var speakers: List<Speaker> = emptyList()
    private val speakerStates = HashMap<String, EntityState>()
    private var speakerWatch: AutoCloseable? = null
    private var now: MusicNow? = null
    private var expected: MusicItem? = null
    private var expectedAt = 0L
    private var waiting = false
    private var coverArt: String? = null
    private var albumName = ""
    private var showing = false
    private var seekTo = 0L
    private var seekAt = 0L
    private var trackUri: String? = null
    /** The track whose „Als Nächstes“ was asked (once per track). */
    private var nextFor: String? = null

    override val art: String? get() = coverArt
    override val crumb: String? get() = albumName.ifEmpty { title.text }.takeIf { it.isNotBlank() }

    /** The cover comes back at once (not with the next answer). */
    override fun reloadPictures() = image(cover.payload as? String)

    init {
        item(cover, px(300f), px(210f), px(560f), px(560f))
        item(output, textX, px(650f), px(300f), px(52f))
        output.onClick = { MusicViews.output(host) }
        val d = px(76f)
        val y = px(553f)
        item(prev, textX, y + px(6f), px(64f), px(64f))
        item(toggle, textX + px(86f), y, d, d)
        item(next, textX + px(184f), y + px(6f), px(64f), px(64f))
        item(queueButton, textX + px(290f), y + px(6f), px(64f), px(64f))
        item(volume, textX + px(372f), y + px(6f), px(64f), px(64f))
        volume.setOnFocusChangeListener { _, focused ->
            volumeReadout.visibility = if (focused) VISIBLE else INVISIBLE
        }
        keys(volume) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> { stepVolume(up = true); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { stepVolume(up = false); true }
                else -> false
            }
        }
        volume.visibility = INVISIBLE
        volumeReadout.visibility = INVISIBLE
        item(stop, textX, y + px(6f), stop.wantedWidth(px(64f)), px(64f))
        item(seek, px(300f), px(860f), px(1400f), px(80f))
        put(queue, right - px(520f) - queue.pad, px(140f) - queue.pad, px(520f) + 2 * queue.pad, px(800f) + 2 * queue.pad)
        prev.onClick = { control(MusicControl.PREVIOUS) }
        toggle.onClick = { control(MusicControl.TOGGLE) }
        next.onClick = { control(MusicControl.NEXT) }
        stop.onClick = { control(MusicControl.PAUSE); host.main.goBack() }
        queueButton.onClick = { queue.open() }
        // The queue's panel over the player: the player steps back behind it (RenderNode alpha only).
        queue.onShown = { open -> val al = if (open) 0.3f else 1f; for (v in listOf(cover, nowLabel, title, artist, output, seek, upNext, prev, toggle, next, queueButton, volume, volumeReadout)) v.alpha = al }
        seek.onSeek = { delta ->
            (out as? ActiveOutput.Service)?.now?.let { n ->
                val to = (position(n) + delta).coerceIn(0, n.np.durationMs)
                seekTo = to
                seekAt = SystemClock.uptimeMillis()
                seek.position(to)
                MusicRepo.seek(n.service, to)
            }
        }
        keys(queue) { code -> (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_BACK) && queue.close(queueButton) }
        queue.visibility = INVISIBLE
        liveText.visibility = GONE
        stop.visibility = GONE
    }

    override fun defaultFocus(): View? = if (stop.visibility == VISIBLE) stop else toggle

    /** Up from the controls reaches the room line, from there the path. */
    override fun headerDown(): View? = defaultFocus()

    /** What is about to play (shown at once, until the service answers). */
    fun expect(item: MusicItem?) {
        expected = item
        expectedAt = SystemClock.uptimeMillis()
        waiting = item != null
        if (item != null) {
            title.text = item.title
            artistName = item.subtitle
            setAlbum(if (item.kind == MusicKind.TRACK) "" else item.title)
            image(item.largeImageUrl ?: item.imageUrl)
            field(item.imageUrl ?: item.largeImageUrl)
            live(item.kind == MusicKind.STATION)
        }
    }

    override fun onShown() {
        showing = true
        MusicRepo.watch(act, this) { n -> bind(n) }
        HomeRepo.speakers(act) { list ->
            speakers = list.orEmpty()
            for (s in speakers) HomeRepo.state(s.id)?.let { speakerStates[s.id] = it }
            speakerWatch?.close()
            speakerWatch = if (!showing || speakers.isEmpty()) null else HomeRepo.watch(act, speakers.map { it.id }) { st ->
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

    /** Once a second while it plays the progress runs on (one small view); after ten minutes without a key it rests. */
    private val tick = object : Runnable {
        override fun run() {
            if (!showing) return
            val idle = Idle.isIdle()
            if (!idle) when (val o = out) {
                is ActiveOutput.Service -> o.now.let { n -> if (n.np.playing && n.np.durationMs > 0) seek.position(position(n)) }
                is ActiveOutput.Home -> if (o.state.media?.playing == true) seek.position(ActiveOutputs.homePosition(o).first)
                null -> {}
            }
            postDelayed(this, if (idle) 5000 else 1000)
        }
    }

    private fun position(n: MusicNow): Long {
        val t = SystemClock.uptimeMillis()
        if (seekAt == 0L || t - seekAt >= SEEK_HOLD_MS) return n.positionMs(t)
        return if (n.np.playing) (seekTo + (t - seekAt)).coerceAtMost(maxOf(n.np.durationMs, seekTo)) else seekTo
    }

    private fun bind(n: MusicNow?) {
        if (n != null && expected != null && n.at < expectedAt) return
        now = n
        if (n != null && n.at >= expectedAt) waiting = false
        if (waiting) return
        val o = ActiveOutputs.pick(n, speakers, speakerStates, HomeRepo.sentTo)
        out = o
        bindVolume()
        if (o is ActiveOutput.Home) return bindHome(o)
        val np = n?.np ?: return
        title.text = np.title
        artistName = np.artist
        setAlbum(np.album.orEmpty())
        room(listOfNotNull(np.device, t("music.shuffle_on").takeIf { np.shuffle == true }).joinToString(" · "))
        playingState(np.playing)
        val isLive = np.durationMs <= 0 && MusicRepo.live(expected)
        live(isLive)
        seek.duration = np.durationMs
        seek.seekable = MusicFeature.SEEK in n.service.features
        if (np.trackUri != trackUri) { trackUri = np.trackUri; seekAt = 0L }
        seek.position(position(n))
        image(np.largeImageUrl ?: np.imageUrl)
        field(np.imageUrl ?: np.largeImageUrl)
        val canQueue = MusicFeature.QUEUE in n.service.features && !isLive
        queue.available = canQueue
        queue.onOpen = { loadQueue(n) }
        queueButton.visibility = if (canQueue) VISIBLE else GONE
        upNext(if (canQueue) n else null)
    }

    /** A speaker of the home plays: its track and progress (no seeking, no queue), its room line. */
    private fun bindHome(o: ActiveOutput.Home) {
        val md = o.state.media ?: return
        title.text = md.title.orEmpty()
        artistName = md.artist.orEmpty()
        setAlbum("")
        room(ActiveOutputs.roomLine(o, speakers))
        playingState(md.playing)
        live(false)
        val (pos, dur) = ActiveOutputs.homePosition(o)
        seek.duration = dur
        seek.seekable = false
        seek.position(pos)
        image(md.image)
        field(md.image)
        queue.close(queueButton)
        queue.available = false
        queueButton.visibility = GONE
        upNext(null)
    }

    /** The album names the page in the path; a new one updates the header. */
    private fun setAlbum(name: String) {
        artist.text = listOf(artistName, name).filter { it.isNotBlank() && it != title.text }.distinct().joinToString(" · ")
        if (name != albumName) { albumName = name; host.artChanged(this) }
    }

    private fun playingState(p: Boolean) {
        nowLabel.text = t(if (p) "focus.music.now_playing" else "focus.music.last_played")
        if (p == playing) return
        playing = p
        toggle.icon = if (p) R.drawable.ic_pause else R.drawable.ic_play_fill
    }

    /** The room line („Wohnzimmer · Spotify“): the active output, in the accent. */
    private fun room(line: String) {
        if (line != output.label) {
            output.label = line
            resize(output, output.wantedWidth())
        }
        output.visibility = if (line.isEmpty()) INVISIBLE else VISIBLE
    }

    private fun bindVolume() {
        val o = out
        val real = o?.let { ActiveOutputs.volume(it, speakerStates) }
        val v = if (heldVolume >= 0 && ActiveOutputs.clock() - heldAt < ActiveOutputs.HOLD_MS) heldVolume else real
        if (v == real) heldVolume = -1
        if (v == null && volume.isFocused) toggle.requestFocus()
        volume.visibility = if (v == null) INVISIBLE else VISIBLE
        if (v != null) showVolume(v)
    }

    private fun showVolume(value: Int) {
        volumeValue = value
        val percent = t("format.percent", value)
        volumeReadout.text = "↑  $percent  ↓"
        volume.contentDescription = t("music.volume") + " " + percent
    }

    private fun stepVolume(up: Boolean) {
        val o = out ?: return
        ActiveOutputs.step(act, o, volumeValue, up) { e -> act.toast(e) }
            ?.let { heldVolume = it; heldAt = ActiveOutputs.clock(); showVolume(it) }
    }

    private fun loadQueue(n: MusicNow) {
        queue.now = n.np.title to n.np.artist
        MusicRepo.queue(n.service) { q -> queue.items = q.orEmpty().take(8).map { it.item.title to it.item.subtitle } }
    }

    /** „Als Nächstes · Nebelbank — Lina Aurel“: asked once per track while the service can tell. */
    private fun upNext(n: MusicNow?) {
        if (n == null) { nextFor = null; upNext.text = ""; return }
        val key = n.np.trackUri ?: n.np.title
        if (key == nextFor) return
        nextFor = key
        MusicRepo.queue(n.service) { q ->
            if (nextFor != key) return@queue
            val e = q?.firstOrNull()
            upNext.text = e?.let { t("focus.music.up_next_line", it.item.title, it.item.subtitle).removeSuffix(" — ") }.orEmpty()
        }
    }

    private fun live(on: Boolean) {
        val controls = listOf(prev, toggle, next, seek)
        val losing = if (on) controls.any { it.isFocused } || queueButton.isFocused else stop.isFocused
        if (on) stop.visibility = VISIBLE else for (v in controls) if (v.visibility != VISIBLE) v.visibility = VISIBLE
        if (losing) (if (on) stop else toggle).requestFocus()
        if (on) { for (v in controls) if (v.visibility != GONE) v.visibility = GONE; queueButton.visibility = GONE }
        else stop.visibility = GONE
        liveText.visibility = if (on) VISIBLE else GONE
    }

    private fun image(url: String?) {
        if (cover.payload == url && (url == null || cover.image != null || cover.request != null)) return
        cover.payload = url
        val s = px(560f).toInt()
        cover.loadPicture(url, s, s) { cover.image = it }
    }

    /** The page's colour field: the cover's ([ThemeArt.COVER]). */
    private fun field(url: String?) {
        val a = url?.let { ThemeArt.COVER + it }
        if (a != coverArt) { coverArt = a; host.artChanged(this) }
    }

    private fun control(action: MusicControl) {
        val o = out ?: return
        if (action == MusicControl.TOGGLE) playingState(!playing)
        when (o) {
            is ActiveOutput.Service -> MusicRepo.control(o.now.service, action)
            is ActiveOutput.Home -> HomeRepo.speakerControl(act, o.speaker.id, action) { e -> act.toast(e) }
        }
    }

    companion object {
        /** How long the progress follows its own last seek before the service's answers count again. */
        private const val SEEK_HOLD_MS = 3000L
    }
}

/**
 * The player's room line („🔈 Wohnzimmer · Spotify“) uses the same foreground as the playback controls.
 * OK opens the Audioausgabe.
 */
@SuppressLint("ViewConstructor")
class RoomLine(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    var label = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    private val text = textPaint(th.px(22f), th.ink, 500)
    private val idle = fillPaint(th.calm)
    private val lit = fillPaint(th.focusSolid ?: th.ink)
    private val sign: Drawable? = ctx.getDrawable(R.drawable.ic_volume_up)?.mutate()

    init { tint() }

    fun wantedWidth(): Float = text.measureText(label) + th.px(76f)

    override fun sized() {
        radius = box.height() / 2
        val s = (box.height() * 0.44f).toInt()
        val l = (box.left + th.px(20f)).toInt()
        val tp = (box.centerY() - s / 2f).toInt()
        sign?.setBounds(l, tp, l + s, tp + s)
    }

    private fun tint() {
        val c = if (isFocused) FocusHeader.FOCUS_INK else th.ink
        sign?.setTint(c)
        text.color = c
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        tint()
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRoundRect(box, radius, radius, if (isFocused) lit else idle)
        sign?.draw(canvas)
        canvas.drawText(label, box.left + th.px(56f), box.centerY() - (text.ascent() + text.descent()) / 2, text)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
}
