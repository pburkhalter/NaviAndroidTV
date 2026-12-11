package ch.pburkhalter.navitv.player

import android.app.Activity
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import ch.pburkhalter.navitv.api.TrackArg
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackEvent
import ch.pburkhalter.navitv.core.PlaybackFallback
import ch.pburkhalter.navitv.core.PlaybackReport
import ch.pburkhalter.navitv.core.PlaybackSource
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.util.TimeText
import kotlin.math.max
import kotlin.math.min

/**
 * Navi's own video player (docs/design.md → player): the platform [MediaPlayer] (hardware decoders) on a SurfaceView,
 * so the picture goes to the box's video plane and the UI plane only draws the overlay — and that only while it shows.
 *
 * Keys (docs/design.md → player → menu): with the chrome away, OK = pause/play (or the action with the rim: "Intro
 * überspringen", the next episode), Left/Right = −10/+30 s (presses add up, one seek after a short pause; held =
 * faster), Up/Down = the chrome with the control bar. With the chrome: three rows of focus ([Zone]): the floater
 * (skip, next episode), the progress row (Left/Right seek) and the control bar (Left/Right along it, OK acts or opens
 * a menu); focus starts on ⏯. Back closes a menu, cancels a pending seek, dismisses the next episode, hides the chrome
 * and then stops (the position is reported). CAPTIONS, MEDIA_AUDIO_TRACK, INFO and TV_ZOOM_MODE act at once.
 *
 * The parts: [PlaybackSession] (one per stream: the platform player's states and the reports to the library),
 * [SubtitleController] (external and in-band subtitles), [Marks] (intro skip, next episode), [PlayerMenu] (the bar and
 * its panels) and [PlayerOverlay] (the views). This activity resolves streams, wires them to the overlay and handles
 * the lifecycle, keys and audio focus. Every new stream of the item that plays — another track, another quality, a
 * fallback — goes one way ([restream]): from where it is, with its tracks, its fallback step and the menu's quality.
 * A stream that does not play as the server sent it is asked for again as a server stream ([fallBack]: remux, then
 * transcode) under one continuous spinner ("Wird umgewandelt …"). A stream resolved without a choice of tracks gets
 * the person's defaults ([Tracks.choose]: languages, subtitle mode, what the series remembers).
 * Started through [Player.play]; for tests also from adb (shell holds the DUMP permission the manifest asks for):
 * `adb shell am start -n ch.pburkhalter.navitv/.player.PlayerActivity --es item demo:movie [--el startMs 30000]`.
 */
class PlayerActivity : Activity(), SurfaceHolder.Callback {

    private enum class Mode { FIRST, SWITCH, NEXT, FALLBACK }
    private enum class State { LOADING, DIALOG, PLAYING, ERROR }
    /** Where the focus is while the chrome shows: top to bottom the floater, the progress row, the control bar. */
    private enum class Zone { FLOATER, PROGRESS, BAR }

    /** A fallback on its way: the stream it replaces, the step asked for, and what failed (shown should none come). */
    private class Fall(val from: PlayMethod, val to: PlaybackFallback, val failure: PlaybackSession.Failure, val why: String)

    private val h = Handler(Looper.getMainLooper())
    private val timers = HandlerTimers(h)
    private lateinit var ui: PlayerOverlay
    private lateinit var lib: MediaLibrary
    private lateinit var audio: AudioManager
    private lateinit var subs: SubtitleController
    private lateinit var marks: Marks
    private lateinit var still: StillWatching
    private lateinit var trick: TrickplayPreview
    private lateinit var menu: PlayerMenu
    /** What each series remembers of the tracks picked in its episodes ([TrackPrefs.perSeries]). */
    private val memory by lazy { SeriesMemory.forApp(this) }
    private var zone = Zone.BAR
    /** Where the focus goes when the chrome comes next (null: the floater if one shows, else ⏯). */
    private var showZone: Zone? = null
    /** The decoder's picture size (for "Bild" and Info); 0 until it is known. */
    private var videoW = 0
    private var videoH = 0

    private var itemId = ""
    private var requestedStart = -1L
    /** The control API's track wishes for the item's first stream ([Player.play]); gone once it opened. */
    private var wishAudio: TrackArg? = null
    private var wishSubtitle: TrackArg? = null
    private var resolution: Resolution? = null
    private var mode = Mode.FIRST
    private var state = State.LOADING
    private var switching = false
    /** The stream that plays (or prepares, or asks where to resume); null between streams. */
    private var session: PlaybackSession? = null
    /** The last stream's position once it is gone (a track change that failed meanwhile opens there). */
    private var lastPos = 0L
    private var surfaceReady = false
    private var finished = false
    private var askResume = false
    /** Where the pending presses of Left/Right lead (-1 = none); the seek follows after [SCRUB_COMMIT_MS]. */
    private var scrubTarget = -1L
    private var chromeHiding = false
    private var posterUrl: String? = null
    private var hasFocus = false
    private var resumeOnGain = false
    /** The item's fallback step: its track changes keep it, another item starts again at NONE. */
    private var fallback = PlaybackFallback.NONE
    private var fall: Fall? = null
    /** A fallback loads (until its first frame): the spinner's note shows. */
    private var converting = false

    private val paused: Boolean get() = session?.paused == true

    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
    private val focusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs).setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener({ onFocus(it) }, h).build()
    }

    /** What the stream that plays tells the activity. */
    private val events = object : PlaybackSession.Listener {
        override fun onPrepared(s: PlaybackSession) = prepared(s)
        override fun onFirstFrame() = firstFrame()
        override fun onBuffering(on: Boolean) = buffering(on)
        override fun onChanged() = updateSpinner()
        override fun onSeekComplete() = seekCompleted()
        override fun onCompleted() = completed()
        override fun onFailed(failure: PlaybackSession.Failure, code: String) = failed(failure, code)
        override fun onFallback(to: PlaybackFallback, failure: PlaybackSession.Failure, why: String) = fallBack(to, failure, why)
        override fun onVideoSize(width: Int, height: Int) = videoSize(width, height)
        override fun onTimedText(text: String?) = subs.onTimedText(text)
    }

    /**
     * Reports go to the library in order, on their own thread ([Reports]); once a STOP is there, Navi's answers about
     * progress are asked again ([MediaRepo.stopReported]).
     */
    private val report: (PlaybackReport) -> Unit = { r ->
        val l = lib
        Reports.execute {
            l.report(r)
            if (r.event == PlaybackEvent.STOP) Bg.main.post { MediaRepo.stopReported() }
        }
    }

    private val hideRun = Runnable { if (canHide()) hideChrome() }
    private val tickRun = object : Runnable {
        override fun run() {
            tick()
            // Paused, the position stands still: no ticks (pause, resume and seeks tick once themselves).
            if (ui.chrome.visibility == View.VISIBLE && !chromeHiding && !paused) h.postDelayed(this, TICK_MS)
        }
    }
    private val commitRun = Runnable { commitScrub() }

    // ---- lifecycle -----------------------------------------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audio = getSystemService(AudioManager::class.java)
        val id = intent.getStringExtra(Player.EXTRA_ITEM)
        val l = Player.library(this)
        if (id.isNullOrEmpty() || l == null) { Log.w(TAG, "nothing to play (item '$id', library ${l != null})"); finish(); return }
        lib = l
        itemId = id
        requestedStart = intent.getLongExtra(Player.EXTRA_START, -1L)
        readWishes(intent)
        val r = Player.take(id) ?: Resolution(l, id, requestedStart).start(this)
        // A library that cannot stream to Navi answers at once: hand over to its app before a window shows.
        if (r.done && r.source == null && r.error == null && Player.startExternal(this, l, id)) { finish(); return }
        window.setBackgroundDrawable(null)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        ui = PlayerOverlay(this, Style.of(this))
        subs = SubtitleController(timers, { session }, { text, status -> ui.subtitles.set(text, status) }, { ui.subtitles.off() })
        val cfg = Config.get(this)
        still = StillWatching(ui, timers, { cfg.stillWatching }, stillHost)
        marks = Marks(ui, timers, { session }, ::playNext, { cfg.skipMode(it) },
            { still.atOffer(session?.source?.next?.title.orEmpty()) }, ::skipSegment, { cfg.countdown })
        still.start()
        trick = TrickplayPreview(ui.preview, ui.st)
        menu = PlayerMenu(ui, l, menuHost).also { it.attach() }
        ui.subtitleStyle(menu.style)
        ui.surface.holder.addCallback(this)
        setContentView(ui.root)
        live = this
        await(r, Mode.FIRST)
    }

    private fun readWishes(i: Intent) {
        wishAudio = PlayerRemote.wish(i.getStringExtra(Player.EXTRA_AUDIO))
        wishSubtitle = PlayerRemote.wish(i.getStringExtra(Player.EXTRA_SUBTITLE))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val id = intent.getStringExtra(Player.EXTRA_ITEM) ?: return
        if (!::ui.isInitialized || finished) return
        // The item that plays (or loads, or asks where to resume) again: nothing restarts; after an error it retries.
        if (id == itemId && state != State.ERROR) {
            Log.i(TAG, "already playing $id")
            Player.take(id)?.cancel()
            if (state == State.PLAYING) showChrome()
            return
        }
        Log.i(TAG, "new item $id while playing $itemId")
        setIntent(intent)
        closeSession()
        itemId = id
        requestedStart = intent.getLongExtra(Player.EXTRA_START, -1L)
        readWishes(intent)
        newItem()
        resetItemUi()
        await(Player.take(id) ?: resolve(id, requestedStart), Mode.FIRST)
    }

    override fun onStart() {
        super.onStart()
        ch.pburkhalter.navitv.debug.DevTools.attach(this)
    }

    override fun onStop() {
        ch.pburkhalter.navitv.debug.DevTools.detach(this)
        super.onStop()
        // Out of sight (Menu key, screensaver, another app): stop and free the decoders; the position is reported.
        if (::ui.isInitialized) finishPlayback()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (live === this) live = null
        resolution?.cancel()
        if (::ui.isInitialized) {
            finishPlayback()
            ui.spinner.show(false)
        }
        h.removeCallbacksAndMessages(null)
    }

    // ---- resolving and opening a stream --------------------------------------------------------------------------

    private fun await(r: Resolution, m: Mode) {
        resolution?.cancel()
        resolution = r
        mode = m
        if (m == Mode.SWITCH) switching = true else state = State.LOADING
        updateSpinner()
        r.observe { if (it === resolution) resolved(it) }
    }

    private fun resolved(r: Resolution) {
        resolution = null
        val s = r.source
        val m = mode
        switching = false
        val f = fall.takeIf { m == Mode.FALLBACK }
        fall = null
        // One line per fallback in the box's logcat: from what, to what, why.
        if (f != null) Log.w(TAG, "fallback ${f.from} → ${s?.method ?: if (r.error != null) "error" else "no stream"} " +
            "(asked ${f.to}): ${f.why}")
        when {
            // A new item without a choice of tracks: the person's defaults, a second request only when they need one.
            s != null && (m == Mode.FIRST || m == Mode.NEXT) && !r.explicit -> {
                val defaults = Tracks.choose(s, TrackPrefs.of(Config.get(this)), memory.get(s.seriesId), I18n.language)
                // The control API's wishes for this item, where it has such tracks (once: the next episode has defaults).
                val c = if (m == Mode.FIRST && (wishAudio != null || wishSubtitle != null)) PlayerRemote.wished(s, wishAudio, wishSubtitle, defaults) else defaults
                wishAudio = null
                wishSubtitle = null
                if (Tracks.needsNewStream(s, c)) {
                    Log.i(TAG, "defaults ask for audio=${c.audio} subtitle=${c.subtitle}")
                    await(resolve(s.itemId, s.startMs, c.audio, c.subtitle), m)
                } else open(s, m, c)
            }
            s != null -> open(s, m)
            // A track change the server could not make: keep playing what plays.
            m == Mode.SWITCH -> {
                Log.w(TAG, "track change failed")
                // Its reports start again; a stream that failed meanwhile shows its error now instead.
                if (session?.restartReports() == false) return
                updateSpinner()
                showChrome()
            }
            // Why, in plain words (an expired login says so: log in again); anything else of the server's: it did not answer.
            r.error != null -> fail((r.error as? java.io.IOException)?.let { Errors.text(it) } ?: t("player.error.server"), "")
            // The server has no stream that keeps less of the file: what failed stands.
            f != null -> failed(f.failure, "")
            m == Mode.FIRST && Player.startExternal(this, lib, r.itemId) -> finishPlayback()
            else -> fail(t("player.error.unavailable"), "")
        }
    }

    /** Opens [s]; [choice] the tracks it starts with when they differ from the stream's own (switched in the player). */
    private fun open(s: PlaybackSource, m: Mode, choice: TrackChoice? = null) {
        val at = when (m) {
            Mode.FIRST -> if (requestedStart >= 0) requestedStart else s.startMs
            // A fallback: where the failed stream was (it is closed: its last position).
            Mode.SWITCH, Mode.FALLBACK -> currentPos()
            Mode.NEXT -> max(0L, s.startMs)
        }
        // A track change replaces a running stream: its STOP first, so the server ends the old transcode. Its last
        // frame stays until the new stream's first.
        closeSession(keepFrame = m == Mode.SWITCH)
        itemId = s.itemId
        // A fallback asks where to resume only if the failed stream had not begun yet ([fallBack] keeps it). The control
        // API resumes without asking ([Player.RESUME]).
        if (m != Mode.FALLBACK) askResume = m == Mode.FIRST && requestedStart < 0 && requestedStart != Player.RESUME
        scrubTarget = -1
        subs.reset(keepCache = m == Mode.SWITCH || m == Mode.FALLBACK)
        val sess = PlaybackSession(s, MediaPlayerEngine(this, attrs), max(0L, at), timers, report, events, fallback)
        if (choice != null) {
            choice.audio?.let { sess.audio = it }
            sess.subtitle = choice.subtitle
        }
        session = sess
        lastPos = sess.startAt
        resetItemUi()
        // The menu's speed and delay stay with the item (a track change, another quality, a fallback keep them).
        menu.bind(s)
        ui.progress.chapters(LongArray(s.chapters.size) { s.chapters[it].startMs })
        sess.setSpeed(menu.speed)
        subs.delayMs = menu.delayMs
        ui.bind(Crumb.of(s), s.title)
        // A fallback's poster is up since [fallBack].
        if (m == Mode.FIRST || m == Mode.NEXT) poster(s.image)
        matchFrameRate()
        Log.i(TAG, "open ${s.itemId} ${s.method} at ${sess.startAt} ms (ask=$askResume) ${Uri.parse(s.url).host}")
        state = State.LOADING
        if (!sess.open(if (surfaceReady) ui.surface.holder else null)) return
        updateSpinner()
    }

    private fun prepared(s: PlaybackSession) {
        if (s !== session) return
        if (askResume && s.resumable) {
            val at = s.startAt
            state = State.DIALOG
            updateSpinner()
            keepScreen(false)
            showChrome(dialog = true)
            val line = if (s.durationMs > 0) t("player.resume.line", TimeText.duration(at), TimeText.duration(s.durationMs)) else ""
            ui.soften(true)
            if (ui.st.minimal) {
                // Fokus (weiter_frage): the still with its watched part, the series or film, the episode's line.
                val src = s.source
                val episode = src.kind == MediaKind.EPISODE && !src.seriesName.isNullOrEmpty()
                val head = if (episode) src.seriesName!! else src.title
                val sub = if (episode) listOfNotNull(
                    src.seasonNumber.takeIf { it > 0 }?.let { t("player.resume.season", it) },
                    src.episodeNumber.takeIf { it > 0 }?.let { t("player.resume.episode", it) }, src.title).joinToString(" · ")
                    else line
                ui.dialog.picture(ui.poster.drawable?.constantState?.newDrawable(resources), if (s.durationMs > 0) at.toFloat() / s.durationMs else 0f)
                ui.dialog.show(head, sub,
                    "▶  " + t("player.resume.continue_at", TimeText.duration(at)) to { begin(at) },
                    t("player.resume.restart") to { begin(0) })
            } else ui.dialog.show(s.source.title, line,
                t("player.resume.from", TimeText.duration(at)) to { begin(at) },
                t("player.resume.restart") to { begin(0) })
        } else {
            // Asked to resume, but the saved position is at the very start or the end: from the beginning.
            begin(if (askResume) 0 else s.startAt)
        }
    }

    /** Starts playback at [at] (after the resume question, or at once). */
    private fun begin(at: Long) {
        val s = session ?: return
        if (!s.prepared) return
        ui.dialog.hide()
        ui.soften(false)
        state = State.PLAYING
        requestAudioFocus()
        selectLocalAudio(s)
        s.begin(at)
        speedChanged(s)
        menu.bar.paused = false
        // Without a picture there is no first frame to wait for.
        if (!s.hasVideo) converting = false
        keepScreen(true)
        if (s.subtitle >= 0 && s.source.subtitles.containsKey(s.subtitle)) subs.showExternal(s.subtitle)
        trick.bind(s.source.trickplay, s.source.headers)
        showChrome()
        marks.update()
        // The settings offer a skip row for each kind of part the library has delivered (G1).
        Config.get(this).sawSkips(s.source.segments.mapNotNull { Marks.typeOf(it) })
        updateSpinner()
    }

    /**
     * The whole file has every audio track: the one chosen (the person's defaults, the server's choice, a track kept
     * from the stream before) is switched on in the player, as the file's own default may be another.
     */
    private fun selectLocalAudio(s: PlaybackSession) {
        val src = s.source
        val k = src.audioTracks.indexOfFirst { it.index == s.audio }
        if (k < 0 || !Tracks.wholeFile(src)) return
        if (s.localAudio.size != src.audioTracks.size) {
            // The platform sees other tracks than the server lists: what plays is the stream's own (said so in reports).
            if (s.audio != src.audioIndex) { Log.w(TAG, "cannot switch to audio ${s.audio} in the player"); s.audio = src.audioIndex }
            return
        }
        val local = s.localAudio[k]
        if (s.selectedAudio() != local) s.select(local)
    }

    /** The speed the stream plays at now (a refused one is 1× again): the cue and mark timers follow it. */
    private fun speedChanged(s: PlaybackSession) {
        subs.speed = s.speed
        marks.speed = s.speed
        menu.speedIs(s.speed)
    }

    private fun firstFrame() {
        converting = false
        if (ui.shutter.visibility != View.GONE) ui.shutter.visibility = View.GONE
        hidePoster()
    }

    private fun buffering(on: Boolean) {
        // The position stands still: the cue and mark timers wait for BUFFERING_END instead of polling it.
        if (on) {
            subs.stop()
            marks.cancel()
        } else {
            marks.update()
            subs.tick()
        }
    }

    private fun seekCompleted() {
        if (ui.chrome.visibility == View.VISIBLE) tick()
        marks.update()
        subs.tick()
        updateSpinner()
    }

    private fun completed() {
        // „Schaust du noch?“ waits for its answer (Weiter starts the next episode).
        if (still.shown) { still.streamEnded(); return }
        if (session?.source?.next != null && !marks.nextDismissed) playNext() else finishPlayback()
    }

    private fun failed(failure: PlaybackSession.Failure, code: String) {
        val reason = when (failure) {
            PlaybackSession.Failure.NETWORK -> t("player.error.network")
            PlaybackSession.Failure.FORMAT -> t("player.error.format")
            PlaybackSession.Failure.UNKNOWN -> t("player.error.unknown")
            PlaybackSession.Failure.OPEN -> t("player.error.open")
            PlaybackSession.Failure.DENIED -> t("player.error.denied")
            PlaybackSession.Failure.MISSING -> t("player.error.missing")
            PlaybackSession.Failure.SERVER -> t("player.error.server")
            PlaybackSession.Failure.STALLED -> t("player.error.stalled")
        }
        fail(reason, if (code.isEmpty()) "" else t("player.error.code", code))
    }

    /**
     * The stream does not play as the server sent it (it told why: [PlaybackSession.fallbackAfter]): the same item
     * again as a server stream of step [to], from where it was, with the tracks it played, behind the failed stream's
     * STOP (marked failed: Jellyfin leaves the play state alone and ends that stream's job; the new one reports its own
     * START). For the person one continuous load: poster, spinner, "Wird umgewandelt …"; Back ends it as always.
     */
    private fun fallBack(to: PlaybackFallback, failure: PlaybackSession.Failure, why: String) {
        val s = session ?: return
        val src = s.source
        val audioIndex = serverAudio(s)
        val subtitleIndex = serverSubtitle(s)
        // Not begun yet: the resume question (if one was due) comes with the new stream.
        askResume = askResume && !s.begun
        fall = Fall(src.method, to, failure, why)
        fallback = to
        converting = true
        closeSession(failed = true)
        resetItemUi()
        hideChrome()
        keepScreen(true)
        if (posterUrl == null) poster(src.image)
        restream(audioIndex, subtitleIndex, Mode.FALLBACK)
    }

    /** The server's index of the audio that plays; a platform track index (a source that lists none) means nothing to it. */
    private fun serverAudio(s: PlaybackSession): Int? = if (s.source.audioTracks.isEmpty()) null else s.audio

    private fun serverSubtitle(s: PlaybackSession): Int? = if (s.source.subtitleTracks.isEmpty()) null else s.subtitle

    /** A resolution of [id] with the item's fallback step and the menu's quality (every stream this player asks for). */
    private fun resolve(id: String, start: Long, audioIndex: Int? = null, subtitleIndex: Int? = null, ordered: Boolean = false) =
        Resolution(lib, id, start, audioIndex, subtitleIndex, fallback, menu.quality).start(this, ordered)

    /**
     * The one way to a new stream of the item that plays: another track (the server must make it), another quality, a
     * fallback. From where it is (a fallback: where the failed stream was), with [audioIndex]/[subtitleIndex], the
     * item's fallback step and the menu's quality, behind the old stream's STOP (ordered). The menu's speed, delay,
     * picture and subtitle look stay ([open]). [m]: SWITCH keeps the old stream playing until the new one is there.
     */
    private fun restream(audioIndex: Int?, subtitleIndex: Int?, m: Mode) {
        Log.i(TAG, "new stream ($m) for audio=$audioIndex subtitle=$subtitleIndex quality=${menu.quality} fallback=$fallback")
        await(resolve(itemId, currentPos(), audioIndex, subtitleIndex, ordered = true), m)
    }

    /** Another item: its streams start without a fallback. */
    private fun newItem() {
        still.newItem()
        fallback = PlaybackFallback.NONE
        fall = null
        converting = false
    }

    private fun videoSize(width: Int, height: Int) {
        videoW = width
        videoH = height
        fitSurface()
    }

    /**
     * The surface's size for the menu's "Bild" ([Fit]): the whole picture with bars (the black root shows them), the
     * screen filled and cropped (the window clips it), or stretched. Only the SurfaceView's layout changes.
     */
    private fun fitSurface() {
        if (videoW <= 0 || videoH <= 0) return
        val dm = resources.displayMetrics
        val sw = ui.root.width.takeIf { it > 0 } ?: max(dm.widthPixels, dm.heightPixels)
        val sh = ui.root.height.takeIf { it > 0 } ?: min(dm.widthPixels, dm.heightPixels)
        val size = menu.fit.size(videoW, videoH, sw, sh)
        val lp = ui.surface.layoutParams as FrameLayout.LayoutParams
        val nw = Fit.width(size)
        val nh = Fit.height(size)
        if (lp.width != nw || lp.height != nh) {
            lp.width = nw
            lp.height = nh
            ui.surface.layoutParams = lp
        }
        Log.i(TAG, "video ${videoW}x$videoH → surface ${nw}x$nh (${menu.fit})")
    }

    // ---- surface ---------------------------------------------------------------------------------------------------

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceReady = true
        session?.setDisplay(holder)
        matchFrameRate()
    }

    /**
     * Asks the display for the video's frame rate (24p at 24 Hz instead of judder at 50 Hz). ALWAYS: the TV may
     * switch its mode (a short black picture); harmless where the display cannot. 0 = no wish.
     */
    private fun matchFrameRate() {
        val s = session?.source ?: return
        if (!surfaceReady) return
        val surface = ui.surface.holder.surface
        if (!surface.isValid) return
        try {
            when {
                // Android 12: the display may switch its mode for the video.
                android.os.Build.VERSION.SDK_INT >= 31 ->
                    if (s.frameRate > 0f) surface.setFrameRate(s.frameRate, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, Surface.CHANGE_FRAME_RATE_ALWAYS)
                    else surface.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT, Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
                // Android 11: the wish without the „always“ (the system decides whether the mode changes).
                android.os.Build.VERSION.SDK_INT >= 30 ->
                    if (s.frameRate > 0f) surface.setFrameRate(s.frameRate, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
                    else surface.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
                // Android 10 has no such wish: the video plays at the display's rate.
                else -> return
            }
            Log.i(TAG, "frame rate ${s.frameRate} fps")
        } catch (e: Exception) {
            Log.w(TAG, "setFrameRate: ${e.message}")
        }
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
        session?.setDisplay(null)
    }

    // ---- keys ------------------------------------------------------------------------------------------------------

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        // Any key says someone is there („Schaust du noch?“ counts anew).
        if (::still.isInitialized && e.action == KeyEvent.ACTION_DOWN) still.key()
        if (!::ui.isInitialized || passThrough(e.keyCode)) return super.dispatchKeyEvent(e)
        val code = e.keyCode
        val down = e.action == KeyEvent.ACTION_DOWN
        val back = code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE
        // „Schaust du noch?“ has the focus on its pills; Back is „Weiter“.
        if (still.shown) {
            if (back) { if (down && e.repeatCount == 0) still.back(); return true }
            if (code == KeyEvent.KEYCODE_MEDIA_STOP) { if (down) finishPlayback(); return true }
            if (isArrow(code) || isOk(code)) return super.dispatchKeyEvent(e)
            return true
        }
        // Parts with real focus: the resume question, an error, the menu's lists and card rows.
        if (state == State.DIALOG || state == State.ERROR) {
            if (back || code == KeyEvent.KEYCODE_MEDIA_STOP) { if (down && e.repeatCount == 0) finishPlayback(); return true }
            return super.dispatchKeyEvent(e)
        }
        if (menu.open) {
            if (code == KeyEvent.KEYCODE_MEDIA_STOP) { if (down) finishPlayback(); return true }
            val closes = back || (menu.panel == PlayerMenu.Panel.INFO && (code == KeyEvent.KEYCODE_INFO || isOk(code)))
            if (closes) { if (down && e.repeatCount == 0) menu.back(); return true }
            if (menu.panel == PlayerMenu.Panel.INFO) {
                if (down && !isArrow(code)) onKey(code, e.repeatCount)
                return true
            }
            if (isArrow(code) || isOk(code)) return super.dispatchKeyEvent(e)
            if (down) onKey(code, e.repeatCount)
            return true
        }
        if (down) onKey(code, e.repeatCount)
        return true
    }

    private fun isOk(code: Int) = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
        code == KeyEvent.KEYCODE_NUMPAD_ENTER || code == KeyEvent.KEYCODE_BUTTON_A

    private fun isArrow(code: Int) = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT ||
        code == KeyEvent.KEYCODE_DPAD_UP || code == KeyEvent.KEYCODE_DPAD_DOWN

    private fun passThrough(code: Int) = when (code) {
        KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_MUTE,
        KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_SLEEP, KeyEvent.KEYCODE_WAKEUP, KeyEvent.KEYCODE_HOME,
        KeyEvent.KEYCODE_SETTINGS, KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_ASSIST, KeyEvent.KEYCODE_VOICE_ASSIST,
        KeyEvent.KEYCODE_ALL_APPS, KeyEvent.KEYCODE_APP_SWITCH, KeyEvent.KEYCODE_TV_POWER, KeyEvent.KEYCODE_TV_INPUT -> true
        else -> false
    }

    private fun onKey(code: Int, repeat: Int) {
        if (state != State.PLAYING) {
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE || code == KeyEvent.KEYCODE_MEDIA_STOP) finishPlayback()
            return
        }
        val shown = chromeShown()
        when (code) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> if (repeat == 0) back()
            KeyEvent.KEYCODE_MEDIA_STOP -> finishPlayback()
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A ->
                if (repeat == 0) ok(shown)
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_HEADSETHOOK -> if (repeat == 0) togglePause()
            KeyEvent.KEYCODE_MEDIA_PLAY -> if (paused) resume() else showChrome()
            KeyEvent.KEYCODE_MEDIA_PAUSE -> if (!paused) pause()
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> arrow(code == KeyEvent.KEYCODE_DPAD_RIGHT, repeat, shown)
            KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD, KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD ->
                nudge(-BACK_MS, repeat)
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD, KeyEvent.KEYCODE_MEDIA_STEP_FORWARD ->
                nudge(FORWARD_MS, repeat)
            KeyEvent.KEYCODE_DPAD_UP -> if (shown) focusRow(-1) else showChrome()
            KeyEvent.KEYCODE_DPAD_DOWN -> if (shown) focusRow(1) else showChrome()
            KeyEvent.KEYCODE_MEDIA_NEXT -> if (repeat == 0 && session?.source?.next != null) playNext()
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (repeat == 0) previousEpisode()
            // The remote's own keys (where it has them): straight to what they name.
            KeyEvent.KEYCODE_CAPTIONS -> if (repeat == 0) { menu.toggleSubtitles(); showChrome() }
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> if (repeat == 0) { menu.cycleAudio(); showChrome() }
            KeyEvent.KEYCODE_INFO -> if (repeat == 0) { showChrome(); menu.open(PlayerMenu.Panel.INFO) }
            KeyEvent.KEYCODE_TV_ZOOM_MODE -> if (repeat == 0) { menu.cycleFit(); showChrome() }
            else -> showChrome()
        }
    }

    /** The chrome shows (not on its way out): keys move the focus between its rows. */
    private fun chromeShown() = ui.chrome.visibility == View.VISIBLE && !chromeHiding

    /** Left/Right: along the bar while it has the focus, else a seek (the chrome comes with the knob focused). */
    private fun arrow(right: Boolean, repeat: Int, shown: Boolean) {
        if (shown && zone == Zone.BAR) { menu.bar.move(if (right) 1 else -1); showChrome(); return }
        if (shown && zone == Zone.FLOATER) { showChrome(); return }
        if (!shown) showZone = Zone.PROGRESS
        nudge(if (right) FORWARD_MS else -BACK_MS, repeat)
    }

    /** Up (-1) / Down (+1) between the floater, the progress row and the bar, skipping what is not there. */
    private fun focusRow(dir: Int) {
        val rows = Zone.values()
        var i = zone.ordinal
        do { i += dir } while (i in rows.indices && !available(rows[i]))
        if (i in rows.indices) setZone(rows[i])
        showChrome()
    }

    private fun available(z: Zone) = when (z) {
        Zone.FLOATER -> marks.skipShown || marks.nextShown
        Zone.PROGRESS -> session?.let { it.prepared && it.seekable } == true
        Zone.BAR -> true
    }

    /** Moves the focus to [z]: the bar's rim, the knob or the floater's ring show where it is. */
    private fun setZone(z: Zone) {
        zone = z
        if (z == Zone.BAR) { if (menu.bar.selected == null) menu.bar.selected = ControlBar.Button.PLAY } else menu.bar.selected = null
        ui.progress.focus(z == Zone.PROGRESS)
        rings()
    }

    /** The floater's ring: OK triggers it while the chrome is away, or while it has the focus. */
    private fun rings() {
        val on = !chromeShown() || zone == Zone.FLOATER
        ui.skip.ring = on
        ui.next.play.ring = on
    }

    private fun back() {
        when {
            scrubTarget >= 0 -> { scrubTarget = -1; h.removeCallbacks(commitRun); tick(); scheduleHide() }
            marks.nextShown && (!chromeShown() || zone == Zone.FLOATER) -> marks.dismissNext()
            // Back on the skip pill: this part plays on, its pill goes (G1).
            marks.skipShown && (!chromeShown() || zone == Zone.FLOATER) -> marks.dismissSkip()
            // Playing, Back first takes the chrome away; paused, the pause screen is the chrome: Back leaves.
            chromeShown() && !paused -> hideChrome()
            else -> finishPlayback()
        }
    }

    private fun ok(shown: Boolean) {
        when {
            shown && zone == Zone.BAR -> { menu.activate(); if (!menu.open) showChrome() }
            shown && zone == Zone.PROGRESS -> if (scrubTarget >= 0) { h.removeCallbacks(commitRun); commitScrub() } else togglePause()
            marks.nextShown -> playNext()
            marks.skipShown -> skipSegment()
            else -> togglePause()
        }
    }

    /** ⏮: the episode before this one (its season, else the season before), when there is one. */
    private fun previousEpisode() {
        menu.previousEpisode { item -> if (item != null && !finished) playItem(item) }
    }

    // ---- play, pause, seek -----------------------------------------------------------------------------------------

    private fun togglePause() = if (paused) resume() else pause()

    private fun pause() {
        val s = session ?: return
        if (!s.pause()) return
        menu.bar.paused = true
        ui.pause.visibility = View.VISIBLE
        marks.pause()
        subs.stop()
        keepScreen(false)
        showChrome()
        updateSpinner()
    }

    private fun resume() {
        val s = session ?: return
        if (!s.canResume) return
        requestAudioFocus()
        if (!s.resume()) return
        menu.bar.paused = false
        speedChanged(s)
        ui.pause.visibility = View.GONE
        keepScreen(true)
        marks.resume()
        showChrome()
        marks.update()
        subs.tick()
        updateSpinner()
    }

    /** Left/Right: the target moves, the knob previews it; one seek follows once the presses stop. */
    private fun nudge(delta: Long, repeat: Int) {
        val s = session
        if (s == null || !s.prepared || !s.seekable) { showChrome(); return }
        val accel = min(MAX_ACCEL, 1 + repeat / 6)
        val base = if (scrubTarget >= 0) scrubTarget else s.position()
        scrubTarget = (base + delta * accel).coerceIn(0L, s.maxSeek)
        showChrome()
        h.removeCallbacks(commitRun)
        h.postDelayed(commitRun, SCRUB_COMMIT_MS)
    }

    private fun commitScrub() {
        val target = scrubTarget
        scrubTarget = -1
        if (target >= 0) seek(target)
        scheduleHide()
    }

    private fun seek(to: Long) {
        val s = session ?: return
        if (!s.seek(to)) return
        if (ui.chrome.visibility == View.VISIBLE) tick()
        marks.update()
        subs.tick()
    }

    private fun currentPos(): Long = session?.position() ?: lastPos

    // ---- overlay ---------------------------------------------------------------------------------------------------

    /** Shows the chrome ([dialog]: only shade and breadcrumb under the resume question or an error). */
    private fun showChrome(dialog: Boolean = false) {
        val c = ui.chrome
        val vis = if (dialog) View.GONE else View.VISIBLE
        if (ui.title.visibility != vis) ui.title.visibility = vis
        if (ui.progress.visibility != vis) ui.progress.visibility = vis
        if (menu.bar.visibility != vis) menu.bar.visibility = vis
        if (c.visibility != View.VISIBLE || chromeHiding) {
            c.animate().cancel()
            if (c.visibility != View.VISIBLE) c.alpha = 0f
            c.visibility = View.VISIBLE
            c.animate().alpha(1f).setDuration(FADE_IN_MS)
            chromeHiding = false
            ui.lift(true)
            // It comes with the focus on the floater (skip, next episode) when one shows, else on ⏯.
            menu.bar.selected = ControlBar.Button.PLAY
            setZone(showZone ?: if (available(Zone.FLOATER)) Zone.FLOATER else Zone.BAR)
        }
        showZone = null
        h.removeCallbacks(tickRun)
        if (!dialog) {
            tick()
            if (!paused) h.postDelayed(tickRun, TICK_MS)
        }
        scheduleHide()
    }

    private fun hideChrome() {
        val c = ui.chrome
        if (c.visibility != View.VISIBLE || chromeHiding) return
        chromeHiding = true
        h.removeCallbacks(tickRun)
        c.animate().alpha(0f).setDuration(FADE_OUT_MS).withEndAction {
            if (chromeHiding) { c.visibility = View.GONE; chromeHiding = false }
        }
        ui.lift(false)
        menu.close()
        rings()
    }

    private fun canHide() = state == State.PLAYING && !paused && scrubTarget < 0 && !menu.open

    private fun scheduleHide() {
        h.removeCallbacks(hideRun)
        if (canHide()) h.postDelayed(hideRun, HIDE_MS)
    }

    /** Progress shown while the chrome is visible (at most every [TICK_MS]; redrawn when the second changes). */
    private fun tick() {
        val pos = if (scrubTarget >= 0) scrubTarget else currentPos()
        ui.progress.set(pos, session?.durationMs ?: 0L, scrubTarget >= 0)
        ui.ends(pos, session?.durationMs ?: 0L)
        // The picture at the target above the knob while scrubbing (G3), when the library made previews.
        ui.progress.timeLabel = trick.available
        if (scrubTarget >= 0) trick.show(scrubTarget, ui.progress.knobX()) else trick.hide()
        // The floaters (skip, next episode) belong to the position that plays: they step aside for the preview.
        val aside = if (scrubTarget >= 0 && trick.available) 0f else 1f
        if (ui.skip.alpha != aside) { ui.skip.alpha = aside; ui.next.alpha = aside }
    }

    private fun updateSpinner() {
        val s = session
        val on = !finished && when (state) {
            State.LOADING -> true
            State.PLAYING -> switching || (s != null && (s.buffering || (s.hasVideo && !s.firstFrame && !s.paused)))
            else -> false
        }
        ui.spinner.show(on)
        val note = if (on && converting) View.VISIBLE else View.GONE
        if (ui.note.visibility != note) ui.note.visibility = note
    }

    private fun keepScreen(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun poster(url: String?) {
        posterUrl = url
        val v = ui.poster
        v.animate().cancel()
        v.setImageDrawable(null)
        if (url == null) { v.visibility = View.GONE; return }
        v.alpha = POSTER_ALPHA
        v.visibility = View.VISIBLE
        val dm = resources.displayMetrics
        Poster.load(this, url, max(dm.widthPixels, dm.heightPixels) / POSTER_SCALE, min(dm.widthPixels, dm.heightPixels) / POSTER_SCALE) { bmp ->
            if (posterUrl == url && session?.firstFrame != true && !finished) v.setImageBitmap(bmp)
        }
    }

    private fun hidePoster() {
        posterUrl = null
        val v = ui.poster
        if (v.visibility != View.VISIBLE) return
        v.animate().alpha(0f).setDuration(FADE_OUT_MS).withEndAction { v.visibility = View.GONE; v.setImageDrawable(null) }
    }

    /** Hides what belongs to the previous item (dialog, panel, floaters, subtitles, pause badge). */
    private fun resetItemUi() {
        ui.dialog.hide()
        still.dismiss()
        menu.close()
        ui.pause.visibility = View.GONE
        subs.blank()
        marks.reset()
        h.removeCallbacks(commitRun)
    }

    private fun fail(message: String, code: String) {
        Log.w(TAG, "failed: $message $code")
        closeSession(failed = true)
        converting = false
        state = State.ERROR
        resetItemUi()
        keepScreen(false)
        updateSpinner()
        if (ui.breadcrumb.text.isNullOrEmpty()) ui.bind(t("player.title"), "")
        showChrome(dialog = true)
        ui.dialog.show(t("player.error.title"), listOf(message, code).filter { it.isNotEmpty() }.joinToString("  ·  "),
            t("player.back") to { finishPlayback() })
    }

    // ---- tracks ----------------------------------------------------------------------------------------------------

    private fun pickAudio(key: Int) {
        val s = session ?: return
        if (!s.prepared || switching) return
        val src = s.source
        if (src.audioTracks.isEmpty()) { s.select(key); return }
        if (key == (s.audio ?: src.audioTracks.firstOrNull { it.isDefault }?.index)) return
        remember(s, key, s.subtitle)
        val k = src.audioTracks.indexOfFirst { it.index == key }
        // The whole file (direct play, static direct stream) has every track in the server's order: switch in the
        // player. A server stream (HLS) carries only the chosen one: ask for a new stream.
        if (src.method != PlayMethod.TRANSCODE && k >= 0 && s.localAudio.size == src.audioTracks.size && s.select(s.localAudio[k])) {
            s.audio = key
            return
        }
        switchStream(key, serverSubtitle(s))
    }

    private fun pickSubtitle(key: Int) {
        val s = session ?: return
        if (!s.prepared || switching) return
        val src = s.source
        if (key == s.subtitle) return
        remember(s, s.audio, key)
        val burned = src.subtitleTracks.isNotEmpty() && (src.subtitleIndex ?: -1) >= 0 && src.subtitleIndex !in src.subtitles
        if (burned) { switchStream(serverAudio(s), key); return }
        subs.hide()
        s.subtitle = key
        when {
            key < 0 -> {}
            src.subtitleTracks.isEmpty() -> subs.showInBand(key)
            src.subtitles.containsKey(key) -> subs.showExternal(key)
            // Image subtitles (PGS, DVB): the server burns them in.
            else -> { s.subtitle = -1; switchStream(serverAudio(s), key) }
        }
    }

    /** A pick in the menu: the series keeps it for its other episodes ([TrackPrefs.perSeries]). */
    private fun remember(s: PlaybackSession, audio: Int?, subtitle: Int) {
        val src = s.source
        if (src.seriesId.isNullOrEmpty() || src.audioTracks.isEmpty() && src.subtitleTracks.isEmpty()) return
        if (!Config.get(this).rememberPerSeries) return
        memory.put(src.seriesId, Tracks.remember(src, audio, subtitle))
    }

    /**
     * A new stream with other tracks or another quality (the server must make it): the old one plays on meanwhile
     * (its STOP first, so the server ends its job) and the new one opens where it is ([restream]).
     */
    private fun switchStream(audioIndex: Int?, subtitleIndex: Int?) {
        session?.stop()
        restream(audioIndex, subtitleIndex, Mode.SWITCH)
    }

    // ---- the menu --------------------------------------------------------------------------------------------------

    private val menuHost = object : PlayerMenu.Host {
        override fun session() = this@PlayerActivity.session

        override fun transport(b: ControlBar.Button) {
            when (b) {
                ControlBar.Button.PREVIOUS -> previousEpisode()
                ControlBar.Button.BACK -> nudge(-BACK_MS, 0)
                ControlBar.Button.PLAY -> togglePause()
                ControlBar.Button.FORWARD -> nudge(FORWARD_MS, 0)
                ControlBar.Button.NEXT -> playNext()
                else -> {}
            }
        }

        override fun pickAudio(index: Int) = this@PlayerActivity.pickAudio(index)

        override fun pickSubtitle(index: Int) = this@PlayerActivity.pickSubtitle(index)

        override fun subtitleLoading(index: Int) = subs.isLoading(index)

        override fun pickQuality(q: Int) {
            // The same stream at another limit, from here, with its tracks (the fallback's step stays).
            val s = session ?: return
            if (!s.prepared || switching) return
            switchStream(serverAudio(s), serverSubtitle(s))
        }

        override fun pickSpeed(speed: Float): Boolean {
            val s = session ?: return false
            val ok = s.setSpeed(speed)
            speedChanged(s)
            subs.tick()
            marks.update()
            return ok
        }

        override fun pickFit(f: Fit) = fitSurface()

        override fun seekTo(ms: Long) {
            seek(ms)
            showChrome()
        }

        override fun play(item: MediaItem) = playItem(item)

        override fun markWatched() {
            val src = session?.source ?: return
            val id = src.itemId
            val next = src.next
            // The stop goes to the library first (its position would otherwise stay as the resume point), then the mark.
            if (next != null) playItem(next) else finishPlayback()
            val l = lib
            Reports.execute {
                try { l.setPlayed(id, true) } catch (e: Exception) { Log.w(TAG, "mark watched: ${e.message}") }
                Bg.main.post { MediaRepo.stopReported() }
            }
        }

        override fun subtitlesChanged() {
            ui.subtitleStyle(menu.style)
            subs.delayMs = menu.delayMs
            subs.tick()
        }

        override fun panelChanged() {
            // A card row covers title and progress: they step aside while it shows.
            val strip = menu.panel == PlayerMenu.Panel.CHAPTERS || menu.panel == PlayerMenu.Panel.EPISODES
            ui.title.alpha = if (strip) 0f else 1f
            ui.progress.alpha = if (strip) 0f else 1f
            if (menu.open) { setZone(Zone.BAR); showChrome() } else if (chromeShown()) scheduleHide()
        }

        override fun videoSize(): Long = Fit.pack(videoW, videoH)
    }

    // ---- the control API -------------------------------------------------------------------------------------------

    /** `GET /player` and `POST /player` (docs/api.md → player): what the remote and the menu do, for the API. */
    internal val remote by lazy { PlayerRemote(remoteHost) }

    private val remoteHost = object : PlayerRemote.Host {
        override fun touched() = still.key()
        override val itemId: String get() = this@PlayerActivity.itemId
        override val phase: String get() = when (state) {
            State.LOADING -> "loading"
            State.DIALOG -> "asking"
            State.PLAYING -> "playing"
            State.ERROR -> "error"
        }
        override val switching: Boolean get() = this@PlayerActivity.switching
        override fun session() = this@PlayerActivity.session
        override val menu: PlayerMenu get() = this@PlayerActivity.menu
        override fun pause() = this@PlayerActivity.pause()
        override fun resume() = this@PlayerActivity.resume()
        override fun stop() = finishPlayback()
        override fun next() = playNext()
        override fun previous() = previousEpisode()
        override fun seek(ms: Long) {
            // Like a seek of the remote: the chrome shows where it went.
            scrubTarget = -1
            h.removeCallbacks(commitRun)
            this@PlayerActivity.seek(ms)
            showChrome()
        }
        override fun pickAudio(index: Int) { this@PlayerActivity.pickAudio(index); showChrome() }
        override fun pickSubtitle(index: Int) { this@PlayerActivity.pickSubtitle(index); showChrome() }
    }

    // ---- intro, next episode ---------------------------------------------------------------------------------------

    private fun skipSegment() {
        val end = marks.skip() ?: return
        seek(end)
        showChrome()
    }

    private fun playNext() {
        session?.source?.next?.let(::playItem)
    }

    /** „Schaust du noch?“'s answers (G2). */
    private val stillHost = object : StillWatching.Host {
        override fun stillShows() {
            menu.close()
            hideChrome()
        }

        override fun stillPause() { if (!paused) pause() }

        override fun stillContinue(ended: Boolean) {
            if (ended) { if (session?.source?.next != null) playNext() else finishPlayback(); return }
            if (paused) resume()
            marks.resumeNext()
        }

        override fun stillStop() = finishPlayback()

        override val stillPlaying: Boolean get() = state == State.PLAYING && !paused
    }

    /** Another episode (the next one, ⏮, Folgen): from its start, with the person's defaults for its tracks. */
    private fun playItem(n: MediaItem) {
        Log.i(TAG, "episode ${n.id}")
        closeSession()
        resetItemUi()
        itemId = n.id
        requestedStart = 0
        newItem()
        ui.bind(Crumb.of(n), n.title)
        poster(n.image(ImageKind.BACKDROP, resources.displayMetrics.widthPixels / POSTER_SCALE))
        hideChrome()
        await(resolve(n.id, 0), Mode.NEXT)
    }

    // ---- focus, release --------------------------------------------------------------------------------------------

    private fun requestAudioFocus() {
        if (!hasFocus) hasFocus = audio.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun onFocus(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> { hasFocus = false; resumeOnGain = false; pause() }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                if (!paused && state == State.PLAYING) { resumeOnGain = true; pause() }
            AudioManager.AUDIOFOCUS_GAIN -> {
                hasFocus = true
                if (resumeOnGain && paused) { resumeOnGain = false; resume() }
            }
        }
    }

    /**
     * STOP for the open stream (once; [failed] after an error), then its decoders are freed. Its last frame stays on
     * the surface: the shutter covers it until the next stream's first frame (the error view, another episode's poster
     * and a fallback's load show only their own picture), except for [keepFrame] (a track change: the same picture).
     */
    private fun closeSession(failed: Boolean = false, keepFrame: Boolean = false) {
        val s = session ?: return
        s.stop(failed)
        session = null
        lastPos = s.lastPosition
        marks.cancel()
        s.release()
        if (!keepFrame) ui.shutter.visibility = View.VISIBLE
    }

    private fun finishPlayback() {
        if (finished) return
        finished = true
        if (::trick.isInitialized) trick.bind(null, emptyMap())
        if (live === this) live = null
        closeSession()
        resolution?.cancel()
        subs.close()
        // An open Info refreshes itself: closed, nothing of the menu runs on.
        if (::menu.isInitialized) menu.close()
        if (hasFocus) audio.abandonAudioFocusRequest(focusRequest)
        hasFocus = false
        h.removeCallbacksAndMessages(null)
        if (::ui.isInitialized) {
            ui.spinner.show(false)
            ui.note.visibility = View.GONE
            ui.chrome.animate().cancel()
        }
        if (!isFinishing) finish()
    }

    companion object {
        private const val TAG = "NaviPlayer"
        private const val TICK_MS = 500L
        private const val HIDE_MS = 4000L
        private const val FADE_IN_MS = 120L
        private const val FADE_OUT_MS = 200L
        private const val BACK_MS = 10_000L
        private const val FORWARD_MS = 30_000L
        private const val SCRUB_COMMIT_MS = 700L
        private const val MAX_ACCEL = 10
        private const val POSTER_ALPHA = 0.72f
        /** The loading backdrop at half the screen's size (a placeholder under the spinner, a quarter of the memory). */
        private const val POSTER_SCALE = 2

        /** The player that plays (from its start until playback ends), for the control API. Main thread only. */
        var live: PlayerActivity? = null
            private set
    }
}
