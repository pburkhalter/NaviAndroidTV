package ch.pburkhalter.navitv.player

import android.media.MediaPlayer
import android.util.Log
import android.view.SurfaceHolder
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackEvent
import ch.pburkhalter.navitv.core.PlaybackFallback
import ch.pburkhalter.navitv.core.PlaybackReport
import ch.pburkhalter.navitv.core.PlaybackSource
import java.util.concurrent.Executor
import kotlin.math.abs
import kotlin.math.max

/**
 * One stream in Navi's player: the platform player's states and the reports to the library. Opened ([open]) it
 * prepares; prepared, the activity starts it at once or after the resume question ([begin]); then it plays, pauses,
 * seeks, buffers, ends or fails, until it is [release]d. A new stream (track change, next episode, another item) is a
 * new session. Main thread.
 *
 * Reports ([report], in order on a worker): START, PROGRESS every 10 s (paused: every 4 min, so the server keeps the
 * session; Jellyfin ends one after 5 min without a report), PAUSE/RESUME, STOP once (also for a server stream that
 * never started, so the server ends its remux or transcode; after an error marked failed).
 *
 * Fallback (like Jellyfin's own clients): a stream that does not play as the server sent it — the platform's reader
 * left out a track the source lists, it stands still ([watch]), or the player fails with something a server stream
 * can fix — asks for one that keeps less of the file ([Listener.onFallback], [fallbackAfter]); the last step fails.
 */
internal class PlaybackSession(
    val source: PlaybackSource,
    private val engine: Engine,
    /** Where playback starts (ms): the resume point, the position of a track change, or 0. */
    val startAt: Long,
    private val timers: Timers,
    /** Hands a report to the library (the caller queues it in order: [Reports]). */
    private val report: (PlaybackReport) -> Unit,
    private val listener: Listener,
    /** How this stream was asked for ([PlaybackFallback]): where its own fallback goes on from. */
    val fallback: PlaybackFallback = PlaybackFallback.NONE,
    /** Blocking: the HTTP status of the stream while it does not prepare ([StreamProbe.status]). */
    private val probe: (String, Map<String, String>) -> Int = StreamProbe::status,
    /** Where [probe] runs. */
    private val worker: Executor = Bg.flows,
) : Engine.Events {

    /** What the session tells the activity (main thread). */
    interface Listener {
        /** Ready: start at once or ask where to resume ([begin]). */
        fun onPrepared(s: PlaybackSession)
        fun onFirstFrame()
        /** Buffering started or ended ([buffering]): the position stands still meanwhile. */
        fun onBuffering(on: Boolean)
        /** Something the spinner shows may have changed. */
        fun onChanged()
        fun onSeekComplete()
        /** Played to the end. */
        fun onCompleted()
        /** It cannot play; [code] the raw detail ("100/-1004", "HTTP 404") or "". */
        fun onFailed(failure: Failure, code: String)
        /**
         * It does not play as the server sent it, but a stream that keeps less of the file may: ask the library for
         * [to] from here. [failure] is what shows should none come; [why] says what failed (for the log). Nothing
         * else follows from this session.
         */
        fun onFallback(to: PlaybackFallback, failure: Failure, why: String)
        fun onVideoSize(width: Int, height: Int)
        fun onTimedText(text: String?)
    }

    /** Why a stream does not play (the activity words it). [STALLED]: it stood still too long ([watch]). */
    enum class Failure { NETWORK, FORMAT, UNKNOWN, OPEN, DENIED, MISSING, SERVER, STALLED }

    var prepared = false
        private set
    /** Started ([begin]): playing or paused, no longer preparing or asking. */
    var begun = false
        private set
    var paused = false
        private set
    var buffering = false
        private set
    var firstFrame = false
        private set
    var hasVideo = true
        private set
    var seekable = true
        private set
    /** Played to the end: the platform's position is no longer reliable (NuPlayer reports an old one). */
    var completed = false
        private set
    var released = false
        private set
    /** START was reported (and no STOP since). */
    var started = false
        private set
    var durationMs = source.durationMs
        private set
    /** The platform's audio track indices, in the file's order. */
    var localAudio = IntArray(0)
        private set

    /** The audio track playing now: a server index of the source, null where it lists none (for the reports). */
    var audio: Int? = source.audioIndex
    /** The subtitle shown now: a server index, or a platform track index when the source lists none; -1 = off. */
    var subtitle: Int = source.subtitleIndex?.takeIf { it >= 0 } ?: -1

    /** The playback speed (the menu's Geschwindigkeit); set through [setSpeed]. */
    var speed = 1f
        private set
    /** The platform's player runs at a speed other than 1× (going back to 1× needs a call too). */
    private var spedUp = false

    /**
     * STOP is due: once it started, and for a server stream (remux, transcode) from the moment it is opened, so Back
     * while it loads or at the resume question still ends the server's job. A whole file has no job there.
     */
    private var stopDue = source.method != PlayMethod.DIRECT_PLAY
    private var lastPos = startAt
    /** A seek in flight (-1 = none): shown as the position until it completes. */
    private var seekTarget = -1L
    /** Status probes made while it prepares ([probe]). */
    private var probes = 0
    /**
     * Its STOP was asked for while it plays on (a track change is pending: the server ends this stream's job, so its
     * buffer may run dry). An error then is held: the new stream replaces it, or [restartReports] tells it.
     */
    private var retiring = false
    private var heldFailure: Failure? = null
    private var heldCode = ""
    /** It asked for a fallback or failed ([cannotPlay]): nothing more comes from it. */
    private var gaveUp = false
    /** The stall watch ([watch]): the position at its last look, and how long it has not moved since. */
    private var watchPos = startAt
    private var stillMs = 0L
    /**
     * How long it may stand still before it counts as stalled. A whole file on the LAN refills in a second or two; the
     * slowest honest wait is the NAS's disk spinning up (≈ 8 s) plus a seek, so 15 s. A transcode first has to encode
     * from the new position (a seek restarts the server's encoder; seconds on the NAS), so it gets three times that.
     */
    private val stallLimit = if (source.method == PlayMethod.TRANSCODE) STALL_TRANSCODE_MS else STALL_MS
    /** Preparing: the platform retries an HTTP error for ~30 s itself; the probe tells definite failures sooner. */
    private val prepareLimit = max(stallLimit, PREPARE_MS)

    private val progressRun = object : Runnable {
        override fun run() {
            if (!started) return
            send(PlaybackEvent.PROGRESS, position())
            timers.postDelayed(this, progressEvery())
        }
    }
    private val probeRun = Runnable { probe() }
    private val watchRun = Runnable { watch() }

    init { engine.events = this }

    /** A seek is in flight. */
    val seeking: Boolean get() = seekTarget >= 0

    /** The position moves: started and neither paused, buffering nor seeking (timers wait for it otherwise). */
    val moving: Boolean get() = begun && !paused && !buffering && seekTarget < 0

    /** Asking where to resume makes sense: the saved position is neither at the very start nor at the end. */
    val resumable: Boolean get() = startAt >= RESUME_MIN_MS && (durationMs <= 0 || startAt < durationMs - RESUME_END_MS)

    val canResume: Boolean get() = prepared && paused && begun

    /** The furthest a seek goes: a second before the end. */
    val maxSeek: Long get() = if (durationMs > 0) max(0L, durationMs - 1000) else Long.MAX_VALUE

    /** The position as last known, without asking the platform (for a stream that failed or is gone). */
    val lastPosition: Long get() = if (seekTarget >= 0) seekTarget else lastPos

    /** The position now (ms): a seek's target while it runs, the last one after the end. */
    fun position(): Long {
        if (seekTarget >= 0) return seekTarget
        if (prepared && !completed && heldFailure == null) {
            try { lastPos = engine.position } catch (e: IllegalStateException) { /* keep the last one */ }
        }
        return lastPos
    }

    // ---- states ----------------------------------------------------------------------------------------------------

    /** Opens the stream and starts preparing it (shown on [display] when there is one); false when it cannot open. */
    fun open(display: SurfaceHolder?): Boolean {
        timers.cancel(probeRun)
        timers.postDelayed(probeRun, PROBE_AFTER_MS)
        watchFrom(startAt)
        try {
            engine.open(source.url, source.headers)
            if (display != null) engine.setDisplay(display)
            engine.prepare()
        } catch (e: Exception) {
            Log.w(TAG, "cannot open stream: ${e.javaClass.simpleName}")
            cannotPlay(Failure.FORMAT, "", "the platform refused the stream (${e.javaClass.simpleName})")
            return false
        }
        return true
    }

    override fun onPrepared() {
        if (released) return
        prepared = true
        timers.cancel(probeRun)
        // Until it begins the person may be deciding (the resume question): [begin] watches again.
        timers.cancel(watchRun)
        engine.duration.takeIf { it > 0 }?.let { durationMs = it }
        val infos = tracks()
        localAudio = infos.indices.filter { infos[it].type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO }.toIntArray()
        val video = infos.any { it.type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_VIDEO }
        hasVideo = infos.isEmpty() || video
        Log.i(TAG, "prepared $durationMs ms, tracks ${infos.joinToString(",") { "${it.type}:${it.language}" }}")
        missingTrack(video)?.let { why ->
            if (fallbackAfter(fallback, source.method, Failure.FORMAT) != null) { cannotPlay(Failure.FORMAT, "", why); return }
            // The last step: the platform may play it all the same; the watch tells a stall.
            Log.w(TAG, "$why: playing it anyway")
        }
        listener.onPrepared(this)
    }

    /**
     * What the platform's reader left out of a file the server sent as it is: an audio track the source lists (Android
     * 12's MatroskaExtractor skips E-AC3, the player then starves and buffers forever), or the video. Only where the
     * reader lists the file's other main track: an HLS stream's main tracks are none to the platform, and an HLS
     * transcode may carry its audio as a track of its own.
     */
    private fun missingTrack(video: Boolean): String? {
        val audio = localAudio.isNotEmpty()
        return when {
            source.audioTracks.isNotEmpty() && video && !audio -> "no audio track (the source lists ${source.audioTracks.size})"
            source.method != PlayMethod.TRANSCODE && source.width > 0 && audio && !video -> "no video track"
            else -> null
        }
    }

    /** Starts playback at [at] (after the resume question, or at once); false when not prepared. */
    fun begin(at: Long): Boolean {
        if (!prepared) return false
        begun = true
        if (at > 0) {
            engine.seekTo(at)
            seekTarget = at
        }
        lastPos = at
        engine.start()
        paused = false
        applySpeed()
        started = true
        stopDue = true
        send(PlaybackEvent.START, at)
        timers.cancel(progressRun)
        timers.postDelayed(progressRun, PROGRESS_MS)
        watchFrom(at)
        return true
    }

    /** False when there is nothing to pause. */
    fun pause(): Boolean {
        if (!prepared || paused || !begun) return false
        try { engine.pause() } catch (e: IllegalStateException) { return false }
        paused = true
        lastPos = position()
        // After its STOP (a track change pending) a report would register the stopped session on the server again.
        if (started) send(PlaybackEvent.PAUSE, lastPos)
        timers.cancel(progressRun)
        if (started) timers.postDelayed(progressRun, progressEvery())
        // Paused by the person (or for the audio focus): standing still is no stall, and nothing polls meanwhile.
        timers.cancel(watchRun)
        return true
    }

    /** False when there is nothing to resume. */
    fun resume(): Boolean {
        if (!canResume) return false
        try { engine.start() } catch (e: IllegalStateException) { return false }
        paused = false
        applySpeed()
        if (started) send(PlaybackEvent.RESUME, position())
        timers.cancel(progressRun)
        if (started) timers.postDelayed(progressRun, progressEvery())
        if (!retiring) watchFrom(position())
        return true
    }

    /**
     * Plays at [v] (pitch kept). Playing, it applies at once and answers false when the platform refuses it (sound
     * passed through to the TV cannot be sped up); before the start or paused it is kept for [begin]/[resume] (the
     * platform would start a paused player). A refused speed falls back to 1×.
     */
    fun setSpeed(v: Float): Boolean {
        val was = speed
        speed = v
        if (!begun || paused) return true
        if (applySpeed()) return true
        speed = was
        applySpeed()
        return false
    }

    /** The kept [speed] on the platform's player while it plays; false (and 1× again) when refused. */
    private fun applySpeed(): Boolean {
        if (speed == 1f && !spedUp) return true
        return try {
            engine.setSpeed(speed)
            spedUp = speed != 1f
            true
        } catch (e: Exception) {
            Log.w(TAG, "speed $speed refused: ${e.javaClass.simpleName} ${e.message}")
            speed = 1f
            false
        }
    }

    /** Seeks to [to] (kept inside the stream); false when it cannot seek now. */
    fun seek(to: Long): Boolean {
        if (!prepared) return false
        val target = to.coerceIn(0L, maxSeek)
        try { engine.seekTo(target) } catch (e: IllegalStateException) { return false }
        seekTarget = target
        lastPos = target
        // The person's seek gets the whole limit to land (paused or retiring, nothing watches).
        if (begun && !paused && !retiring) watchFrom(target)
        return true
    }

    override fun onInfo(what: Int) {
        if (released) return
        when (what) {
            MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> { firstFrame = true; listener.onFirstFrame() }
            MediaPlayer.MEDIA_INFO_BUFFERING_START -> { buffering = true; listener.onBuffering(true) }
            MediaPlayer.MEDIA_INFO_BUFFERING_END -> { buffering = false; listener.onBuffering(false) }
            MediaPlayer.MEDIA_INFO_NOT_SEEKABLE -> seekable = false
            // The platform could not decode the picture (no decoder came up, or it failed): it goes on with the sound
            // alone under the poster and the previous stream's last frame, and still says it plays. A stream the
            // server converts may play (the fallback), else the error shows. The old stream of a track change goes.
            MediaPlayer.MEDIA_INFO_VIDEO_NOT_PLAYING -> if (!retiring) { cannotPlay(Failure.FORMAT, "$what", "video not playing"); return }
        }
        listener.onChanged()
    }

    override fun onSeekComplete() {
        if (released) return
        seekTarget = -1
        listener.onSeekComplete()
    }

    override fun onCompletion() {
        if (released) return
        completed = true
        lastPos = durationMs
        timers.cancel(watchRun)
        listener.onCompleted()
    }

    override fun onError(what: Int, extra: Int) {
        if (released) return
        Log.w(TAG, "player error what=$what extra=$extra at $lastPos ms")
        val failure = when (extra) {
            MediaPlayer.MEDIA_ERROR_IO, MediaPlayer.MEDIA_ERROR_TIMED_OUT -> Failure.NETWORK
            MediaPlayer.MEDIA_ERROR_MALFORMED, MediaPlayer.MEDIA_ERROR_UNSUPPORTED -> Failure.FORMAT
            else -> if (what == MediaPlayer.MEDIA_ERROR_SERVER_DIED) Failure.UNKNOWN else if (!prepared) Failure.OPEN else Failure.UNKNOWN
        }
        if (retiring) {
            // The old stream of a pending track change: no error dialog while the new one is on its way.
            if (heldFailure == null) { heldFailure = failure; heldCode = "$what/$extra" }
            return
        }
        cannotPlay(failure, "$what/$extra", "player error $what/$extra")
    }

    override fun onVideoSize(width: Int, height: Int) {
        if (released || width <= 0 || height <= 0) return
        listener.onVideoSize(width, height)
    }

    override fun onTimedText(text: String?) { if (!released) listener.onTimedText(text) }

    /** Frees the decoders (the platform's release runs on a worker); no event and no report follows. */
    fun release() {
        if (released) return
        released = true
        prepared = false
        timers.cancel(progressRun)
        timers.cancel(probeRun)
        timers.cancel(watchRun)
        engine.release()
    }

    // ---- stall watch and fallback ----------------------------------------------------------------------------------

    /** Watches from [pos] with the whole limit ahead (opened, begun, resumed, reports restarted). */
    private fun watchFrom(pos: Long) {
        watchPos = pos
        stillMs = 0
        timers.cancel(watchRun)
        if (!gaveUp) timers.postDelayed(watchRun, WATCH_MS)
    }

    /**
     * Every [WATCH_MS] while it prepares or plays, never while the person decides or pauses: a stream that stands still
     * for [stallLimit] (preparing: [prepareLimit]) is stalled — buffering without end (the box's MKV reader starved
     * without its E-AC3 track and NuPlayer buffered forever), a seek that never lands, a reader that stops.
     */
    private fun watch() {
        if (released || completed || retiring || gaveUp || (prepared && (!begun || paused))) return
        val pos = if (prepared) position() else watchPos
        if (prepared && !buffering && seekTarget < 0 && abs(pos - watchPos) >= MOVED_MS) {
            watchPos = pos
            stillMs = 0
        } else {
            stillMs += WATCH_MS
        }
        if (stillMs < (if (prepared) stallLimit else prepareLimit)) { timers.postDelayed(watchRun, WATCH_MS); return }
        val what = when {
            !prepared -> "not prepared"
            buffering -> "buffering"
            seekTarget >= 0 -> "seeking"
            else -> "no progress"
        }
        Log.w(TAG, "stalled: $what for ${stillMs / 1000} s at $pos ms (${source.method})")
        cannotPlay(Failure.STALLED, "", "$what for ${stillMs / 1000} s")
    }

    /**
     * It cannot play as it is: the next step when one may help ([fallbackAfter]; the activity asks the library again),
     * else the error. Once: nothing more comes from this session.
     */
    private fun cannotPlay(failure: Failure, code: String, why: String) {
        if (gaveUp || released) return
        gaveUp = true
        timers.cancel(watchRun)
        timers.cancel(probeRun)
        val next = fallbackAfter(fallback, source.method, failure)
        if (next != null) listener.onFallback(next, failure, why) else listener.onFailed(failure, code)
    }

    // ---- tracks and display ----------------------------------------------------------------------------------------

    fun setDisplay(holder: SurfaceHolder?) {
        if (released) return
        try { engine.setDisplay(holder) } catch (e: Exception) { if (holder != null) Log.w(TAG, "setDisplay: ${e.message}") }
    }

    /** The file's tracks as the platform sees them (empty when it cannot say). */
    fun tracks(): List<Engine.Track> = try { engine.tracks() } catch (e: Exception) { emptyList() }

    /** The platform's selected audio track, -1 = unknown. */
    fun selectedAudio(): Int = try { engine.selectedTrack(MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO) } catch (e: Exception) { -1 }

    fun select(index: Int): Boolean = try { engine.selectTrack(index); true } catch (e: Exception) {
        Log.w(TAG, "selectTrack($index): ${e.message}"); false
    }

    fun deselect(index: Int) { try { engine.deselectTrack(index) } catch (e: Exception) { /* already off */ } }

    // ---- reports ---------------------------------------------------------------------------------------------------

    /**
     * STOP for this stream, once. One that never started reports where it would have started, so the saved resume
     * point stays as it was (the server stores the position of a STOP). [failed]: after an error, at the last known
     * position (the platform has none then).
     */
    fun stop(failed: Boolean = false) {
        retiring = true
        // Its server job ends now (a track change pending): its buffer may run dry, which is no stall of its own.
        timers.cancel(watchRun)
        if (!stopDue) return
        stopDue = false
        val at = if (!started) startAt else if (failed) lastPosition else position()
        started = false
        timers.cancel(progressRun)
        send(PlaybackEvent.STOP, at, failed)
    }

    /**
     * A track change failed: this stream plays on, its reports start again (its STOP was sent). False when it failed
     * meanwhile: its error is told now ([Listener.onFailed]).
     */
    fun restartReports(): Boolean {
        if (!prepared || released) return true
        retiring = false
        heldFailure?.let { listener.onFailed(it, heldCode); return false }
        started = true
        stopDue = true
        send(PlaybackEvent.START, position())
        timers.cancel(progressRun)
        timers.postDelayed(progressRun, progressEvery())
        if (begun && !paused) watchFrom(position())
        return true
    }

    private fun send(event: PlaybackEvent, pos: Long, failed: Boolean = false) {
        // The tracks playing now (switched in the player or not); null where the source lists none.
        val a = if (source.audioTracks.isEmpty()) null else audio
        val sub = if (source.subtitleTracks.isEmpty()) null else subtitle
        report(PlaybackReport(event, source, pos, paused, a, sub, failed))
    }

    /** PROGRESS while playing every 10 s; paused, only to keep the server's session. */
    private fun progressEvery() = if (paused) PAUSED_PROGRESS_MS else PROGRESS_MS

    // ---- probe -----------------------------------------------------------------------------------------------------

    /**
     * Still not prepared: the platform retries an HTTP error for ~30 s before it reports one. A status-only request
     * (one byte, the body is never read) tells a missing file, a refused token or an unreachable server at once. Only
     * a definite answer fails: a slow one (the server's disk spinning up, ≈ 8 s) or a busy server is asked again while
     * the platform keeps preparing; any other answer leaves it to the platform.
     */
    private fun probe() {
        if (prepared || released || gaveUp) return
        val n = ++probes
        val url = source.url
        val headers = source.headers
        worker.execute {
            val code = probe(url, headers)
            timers.post {
                if (prepared || released || gaveUp) return@post
                Log.w(TAG, "stream not prepared yet (probe $n), status $code")
                // None of these is fixed by another stream of the same server ([fallbackAfter]): the error shows.
                when (code) {
                    401, 403 -> cannotPlay(Failure.DENIED, "HTTP $code", "HTTP $code")
                    404, 410 -> cannotPlay(Failure.MISSING, "HTTP $code", "HTTP $code")
                    StreamProbe.UNREACHABLE -> cannotPlay(Failure.SERVER, "", "unreachable")
                    StreamProbe.NO_ANSWER, 408, 429, 503, 504 -> if (n < PROBE_MAX) timers.postDelayed(probeRun, PROBE_AGAIN_MS)
                    else -> if (code >= 400) cannotPlay(Failure.SERVER, "HTTP $code", "HTTP $code")
                }
            }
        }
    }

    companion object {
        private const val TAG = "NaviPlayer"
        const val PROGRESS_MS = 10_000L
        const val PAUSED_PROGRESS_MS = 4 * 60_000L
        const val RESUME_MIN_MS = 5_000L
        const val RESUME_END_MS = 10_000L
        const val PROBE_AFTER_MS = 2500L
        const val PROBE_AGAIN_MS = 3000L
        const val PROBE_MAX = 6
        /** The stall watch's look (one position read; never while paused). */
        const val WATCH_MS = 5000L
        /** Less than this between two looks is standing still (playing moves [WATCH_MS]). */
        const val MOVED_MS = 1000L
        const val STALL_MS = 15_000L
        const val STALL_TRANSCODE_MS = 45_000L
        const val PREPARE_MS = 30_000L

        /**
         * The next step after a stream asked for as [asked] and sent as [method] failed with [failure]; null = none,
         * the error shows. Like Jellyfin's own clients: only for what a server stream can fix (a format or decoder the
         * box does not take, a stall), never a refused token, a missing file or a server that does not answer; a whole
         * file whose connection broke plays no better as a server stream, while a server stream's I/O error is mostly
         * its job failing (the next PlaybackInfo tells whether the server is there). A transcode the server chose
         * itself is final, as is the last step.
         */
        fun fallbackAfter(asked: PlaybackFallback, method: PlayMethod, failure: Failure): PlaybackFallback? {
            val fixable = when (failure) {
                Failure.FORMAT, Failure.OPEN, Failure.UNKNOWN, Failure.STALLED -> true
                Failure.NETWORK -> method != PlayMethod.DIRECT_PLAY
                Failure.DENIED, Failure.MISSING, Failure.SERVER -> false
            }
            if (!fixable) return null
            return when (asked) {
                PlaybackFallback.NONE -> if (method == PlayMethod.TRANSCODE) null else PlaybackFallback.REMUX
                PlaybackFallback.REMUX -> PlaybackFallback.TRANSCODE
                PlaybackFallback.TRANSCODE -> null
            }
        }
    }
}

/** The status-only request of [PlaybackSession]'s probe. */
internal object StreamProbe {
    private const val TAG = "NaviPlayer"
    private const val CONNECT_MS = 4000
    private const val READ_MS = 8000
    /** A definite network failure (unknown host, connection refused, no route). */
    const val UNREACHABLE = -1
    /** A timeout or anything inconclusive. */
    const val NO_ANSWER = -2

    /** Blocking. The HTTP status of [url] for one byte; the body is not read. Never logs the URL. */
    fun status(url: String, headers: Map<String, String>): Int {
        if (!url.startsWith("http")) return 200
        val c = try { java.net.URL(url).openConnection() as java.net.HttpURLConnection } catch (e: Exception) { return NO_ANSWER }
        return try {
            c.connectTimeout = CONNECT_MS
            c.readTimeout = READ_MS
            for ((k, v) in headers) c.setRequestProperty(k, v)
            c.setRequestProperty("Range", "bytes=0-0")
            c.responseCode
        } catch (e: java.net.UnknownHostException) { UNREACHABLE
        } catch (e: java.net.ConnectException) { UNREACHABLE
        } catch (e: java.net.NoRouteToHostException) { UNREACHABLE
        } catch (e: Exception) {
            Log.d(TAG, "probe: ${e.javaClass.simpleName}")
            NO_ANSWER
        } finally { c.disconnect() }
    }
}
