package ch.pburkhalter.navitv.player

import android.view.SurfaceHolder
import ch.pburkhalter.navitv.core.MediaTrack
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackFallback
import ch.pburkhalter.navitv.core.PlaybackReport
import ch.pburkhalter.navitv.core.PlaybackSource
import java.io.IOException
import java.util.concurrent.Executor

/** A virtual clock: posted runnables run when [advance] passes their time, in order. */
internal class FakeTimers : Timers {
    var now = 0L
        private set
    private class Task(val due: Long, val seq: Long, val r: Runnable)
    private val tasks = ArrayList<Task>()
    private var seq = 0L

    override fun post(r: Runnable) = postDelayed(r, 0)

    override fun postDelayed(r: Runnable, ms: Long) { tasks += Task(now + ms, seq++, r) }

    override fun cancel(r: Runnable) { tasks.removeAll { it.r === r } }

    fun pending(r: Runnable? = null) = tasks.count { r == null || it.r === r }

    /** Runs everything due within [ms] from now. */
    fun advance(ms: Long) {
        val end = now + ms
        while (true) {
            val next = tasks.filter { it.due <= end }.minWithOrNull(compareBy({ it.due }, { it.seq })) ?: break
            tasks.remove(next)
            now = next.due
            next.r.run()
        }
        now = end
    }
}

/** The platform player as a test drives it: calls are recorded, events are sent by the test. */
internal class FakeEngine : Engine {
    override var events: Engine.Events? = null
    var opened = false
    var prepares = 0
    var playing = false
    var released = false
    var shownOn: SurfaceHolder? = null
    val seeks = ArrayList<Long>()
    val selected = ArrayList<Int>()
    var pos = 0L
    var dur = 0L
    var trackList = listOf<Engine.Track>()
    var failOpen = false
    var failPause = false

    override fun open(url: String, headers: Map<String, String>) {
        if (failOpen) throw IOException("refused")
        opened = true
    }

    override fun setDisplay(holder: SurfaceHolder?) { shownOn = holder }
    override fun prepare() { prepares++ }
    override fun start() { playing = true }
    override fun pause() {
        if (failPause) throw IllegalStateException("not now")
        playing = false
    }
    override fun seekTo(ms: Long) { seeks += ms; pos = ms }
    override val position: Long get() = pos
    override val duration: Long get() = dur
    override fun tracks() = trackList
    override fun selectedTrack(type: Int) = -1
    override fun selectTrack(index: Int) { selected += index }
    override fun deselectTrack(index: Int) { selected -= index }
    /** Speeds the platform was given, in order; [refuseSpeed] answers like passthrough sound. */
    val speeds = ArrayList<Float>()
    var refuseSpeed = false
    override fun setSpeed(speed: Float) {
        if (refuseSpeed && speed != 1f) throw IllegalStateException("passthrough")
        speeds += speed
        playing = true
    }
    override fun release() { released = true; events = null }

    /** What the platform would say (nothing once released, like [MediaPlayerEngine]). */
    fun say(block: Engine.Events.() -> Unit) { events?.block() }
}

/** Records what a session tells the activity. */
internal class RecordingListener : PlaybackSession.Listener {
    val calls = ArrayList<String>()
    var failure: PlaybackSession.Failure? = null
    var code = ""

    override fun onPrepared(s: PlaybackSession) { calls += "prepared" }
    override fun onFirstFrame() { calls += "firstFrame" }
    override fun onBuffering(on: Boolean) { calls += "buffering $on" }
    override fun onChanged() { calls += "changed" }
    override fun onSeekComplete() { calls += "seekComplete" }
    override fun onCompleted() { calls += "completed" }
    override fun onFailed(failure: PlaybackSession.Failure, code: String) {
        calls += "failed $failure"
        this.failure = failure
        this.code = code
    }
    /** The step asked for, what failed and why ([onFallback]); [failure] stays for [onFailed]. */
    var fallback: PlaybackFallback? = null
    var fallbackFailure: PlaybackSession.Failure? = null
    var why = ""
    override fun onFallback(to: PlaybackFallback, failure: PlaybackSession.Failure, why: String) {
        calls += "fallback $to"
        fallback = to
        fallbackFailure = failure
        this.why = why
    }
    override fun onVideoSize(width: Int, height: Int) { calls += "video ${width}x$height" }
    override fun onTimedText(text: String?) { calls += "text $text" }
}

internal val direct: Executor = Executor { it.run() }

internal fun source(
    method: PlayMethod = PlayMethod.DIRECT_PLAY,
    durationMs: Long = 600_000,
    audio: List<MediaTrack> = emptyList(),
    subs: List<MediaTrack> = emptyList(),
    subtitleIndex: Int? = null,
    subtitles: Map<Int, String> = emptyMap(),
    /** The video's width as the server states it (0 = no video stream known). */
    width: Int = 0,
) = PlaybackSource(
    itemId = "item1", url = "http://server/stream", headers = mapOf("Authorization" to "x"), method = method,
    startMs = 0, durationMs = durationMs, title = "Film", audioTracks = audio, subtitleTracks = subs,
    audioIndex = audio.firstOrNull()?.index, subtitleIndex = subtitleIndex, subtitles = subtitles,
    width = width, height = if (width > 0) width * 9 / 16 else 0,
)

/** A session on fakes; [reports] collects what it sends. */
internal class Rig(
    val src: PlaybackSource = source(),
    startAt: Long = 0,
    probeStatus: Int = 200,
    fallback: PlaybackFallback = PlaybackFallback.NONE,
) {
    val engine = FakeEngine().apply { dur = src.durationMs }
    val timers = FakeTimers()
    val reports = ArrayList<PlaybackReport>()
    val listener = RecordingListener()
    var probes = 0
    val session = PlaybackSession(src, engine, startAt, timers, { reports += it }, listener, fallback,
        probe = { _, _ -> probes++; probeStatus }, worker = direct)

    fun events() = reports.map { "${it.event} ${it.positionMs}" + (if (it.paused) " paused" else "") + (if (it.failed) " failed" else "") }

    /** Opened, prepared and started at [at]. */
    fun playing(at: Long = 0): Rig {
        session.open(null)
        engine.say { onPrepared() }
        session.begin(at)
        if (at > 0) engine.say { onSeekComplete() }
        return this
    }
}
