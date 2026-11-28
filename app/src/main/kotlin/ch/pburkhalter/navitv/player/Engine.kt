package ch.pburkhalter.navitv.player

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.TimedText
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.SurfaceHolder
import ch.pburkhalter.navitv.core.Bg
import java.util.concurrent.Future
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The calls a [PlaybackSession] makes on the platform player, so its transitions can be tested with a fake. One per
 * stream, main thread; [MediaPlayerEngine] is the real one. Codes and track types are [MediaPlayer]'s.
 */
internal interface Engine {
    /** What the player reports (main thread); nothing after [release]. */
    interface Events {
        fun onPrepared()
        fun onError(what: Int, extra: Int)
        fun onInfo(what: Int)
        fun onSeekComplete()
        fun onCompletion()
        fun onVideoSize(width: Int, height: Int)
        /** An in-band text track's cue (null or "" = none). */
        fun onTimedText(text: String?)
    }

    /** One track of the file as the platform sees it: [MediaPlayer.TrackInfo]'s type and language. */
    class Track(val type: Int, val language: String?)

    var events: Events?

    /** Sets the stream (throws when the platform refuses it). */
    fun open(url: String, headers: Map<String, String>)

    fun setDisplay(holder: SurfaceHolder?)

    /** Starts preparing; [Events.onPrepared] or [Events.onError] follows. */
    fun prepare()

    fun start()

    fun pause()

    /** To the frame at [ms] (closest, not the key frame before it). */
    fun seekTo(ms: Long)

    /** Throws [IllegalStateException] in a state without one. */
    val position: Long

    val duration: Long

    fun tracks(): List<Track>

    fun selectedTrack(type: Int): Int

    fun selectTrack(index: Int)

    fun deselectTrack(index: Int)

    /**
     * Plays at [speed] (pitch kept). Only while playing: the platform starts a paused player when it is given a speed.
     * Throws when the platform refuses it (sound passed through to the TV cannot be sped up).
     */
    fun setSpeed(speed: Float) { throw UnsupportedOperationException("no speed") }

    /** Detaches the listeners and the display; the decoders are freed off the main thread. */
    fun release()
}

/**
 * The platform [MediaPlayer] (hardware decoders) behind [Engine]. It is made on [PlayerThread], so the platform's own
 * event handling runs there and not on the main thread (a routing change, at every start, asks the audio service for
 * its devices: measured 65 ms on the emulator's main thread); the events are handed to the main thread in their order.
 */
internal class MediaPlayerEngine(private val ctx: Context, private val attrs: AudioAttributes) : Engine,
    MediaPlayer.OnPreparedListener, MediaPlayer.OnErrorListener, MediaPlayer.OnInfoListener,
    MediaPlayer.OnCompletionListener, MediaPlayer.OnSeekCompleteListener, MediaPlayer.OnVideoSizeChangedListener,
    MediaPlayer.OnTimedTextListener {

    private val mp = PlayerThread.make()
    /** Main thread writes it; the player thread only reads it for [onInfo]'s answer. */
    @Volatile private var released = false
    override var events: Engine.Events? = null
    /** The display it shows on; [deferred] while a previous player may still hold it ([setDisplay]). */
    private var display: SurfaceHolder? = null
    private var deferred = false
    private var prepareCalled = false

    init {
        mp.setOnPreparedListener(this)
        mp.setOnErrorListener(this)
        mp.setOnInfoListener(this)
        mp.setOnCompletionListener(this)
        mp.setOnSeekCompleteListener(this)
        mp.setOnVideoSizeChangedListener(this)
        mp.setOnTimedTextListener(this)
    }

    override fun open(url: String, headers: Map<String, String>) {
        mp.setAudioAttributes(attrs)
        mp.setDataSource(ctx, Uri.parse(url), headers)
    }

    /**
     * A surface takes one player at a time, and the previous player lets go of it only at the end of its release
     * ([release]): while that runs, attaching would fail (and reset this player), so [prepare] attaches it then.
     */
    override fun setDisplay(holder: SurfaceHolder?) {
        display = holder
        if (deferred) return
        if (holder != null && !prepareCalled && Releases.busy) { deferred = true; return }
        mp.setDisplay(holder)
    }

    /** The display that waited for the previous player's release. */
    private fun attach() {
        if (!deferred) return
        deferred = false
        mp.setDisplay(display)
    }

    override fun prepare() {
        prepareCalled = true
        if (!Releases.busy) { attach(); mp.prepareAsync(); return }
        // The previous player may still hold the decoder: prepare once it is freed (bounded, off the main thread).
        val t0 = SystemClock.uptimeMillis()
        Bg.flows.execute {
            val done = Releases.await(RELEASE_WAIT_MS)
            Bg.main.post {
                if (released) return@post
                val waited = SystemClock.uptimeMillis() - t0
                if (done) Log.i(TAG, "prepare after the previous release ($waited ms)")
                else Log.w(TAG, "previous player still not released after $waited ms: preparing anyway")
                try {
                    attach()
                    mp.prepareAsync()
                } catch (e: Exception) {
                    Log.w(TAG, "prepare: ${e.javaClass.simpleName}")
                    events?.onError(MediaPlayer.MEDIA_ERROR_UNKNOWN, MediaPlayer.MEDIA_ERROR_UNSUPPORTED)
                }
            }
        }
    }

    override fun start() = mp.start()

    override fun pause() = mp.pause()

    override fun seekTo(ms: Long) = mp.seekTo(ms, MediaPlayer.SEEK_CLOSEST)

    override val position: Long get() = mp.currentPosition.toLong()

    override val duration: Long get() = mp.duration.toLong()

    override fun tracks(): List<Engine.Track> = mp.trackInfo.map { Engine.Track(it.trackType, it.language) }

    override fun selectedTrack(type: Int): Int = mp.getSelectedTrack(type)

    override fun selectTrack(index: Int) = mp.selectTrack(index)

    override fun deselectTrack(index: Int) = mp.deselectTrack(index)

    override fun setSpeed(speed: Float) {
        mp.playbackParams = mp.playbackParams.setSpeed(speed).setPitch(1f)
    }

    /**
     * release() itself runs on the release thread ([Releases]): it resets the player (NuPlayer cuts its data source
     * first, so a read stuck on a dead connection ends) and then lets go of the display. Detaching here first
     * (setDisplay(null)) waited on the main thread for the player's looper, which a seek over a stalled connection
     * blocks until the read returns (measured on the emulator: a minute, Back hung meanwhile).
     */
    override fun release() {
        if (released) return
        released = true
        events = null
        mp.setOnPreparedListener(null)
        mp.setOnErrorListener(null)
        mp.setOnInfoListener(null)
        mp.setOnCompletionListener(null)
        mp.setOnSeekCompleteListener(null)
        mp.setOnVideoSizeChangedListener(null)
        mp.setOnTimedTextListener(null)
        Releases.release(mp)
    }

    // The platform's callbacks arrive on [PlayerThread]: each goes on to the main thread, nothing after [release].
    private inline fun onMain(crossinline e: Engine.Events.() -> Unit) { Bg.main.post { if (!released) events?.e() } }

    override fun onPrepared(p: MediaPlayer) = onMain { onPrepared() }

    override fun onError(p: MediaPlayer, what: Int, extra: Int): Boolean {
        onMain { onError(what, extra) }
        return true
    }

    override fun onInfo(p: MediaPlayer, what: Int, extra: Int): Boolean {
        if (released) return false
        onMain { onInfo(what) }
        return true
    }

    override fun onSeekComplete(p: MediaPlayer) = onMain { onSeekComplete() }

    override fun onCompletion(p: MediaPlayer) = onMain { onCompletion() }

    override fun onVideoSizeChanged(p: MediaPlayer, w: Int, h: Int) = onMain { onVideoSize(w, h) }

    override fun onTimedText(p: MediaPlayer, text: TimedText?) {
        val cue = text?.text
        onMain { onTimedText(cue) }
    }

    private companion object {
        const val TAG = "NaviPlayer"
        /** How long a new stream waits for the previous player's release before it prepares anyway. */
        const val RELEASE_WAIT_MS = 3000L
    }
}

/**
 * The thread the platform players are made on ([MediaPlayerEngine]): a MediaPlayer delivers its events on the looper of
 * the thread that made it. Started with the first player, then kept for the process (it is idle between events).
 */
internal object PlayerThread {
    private val handler by lazy { Handler(HandlerThread("navi-player").apply { start() }.looper) }

    /**
     * A new player made there; waits for it (the constructor sets up the native object only, the service comes later).
     * Should the thread be held up ([MAKE_MS]), the player is made here instead: its events then come on this thread.
     */
    fun make(): MediaPlayer {
        val t = FutureTask { MediaPlayer() }
        handler.post(t)
        return try { t.get(MAKE_MS, TimeUnit.MILLISECONDS) } catch (e: TimeoutException) {
            t.cancel(false)
            Log.w("NaviPlayer", "player thread busy for $MAKE_MS ms: the player is made on the caller's thread")
            MediaPlayer()
        }
    }

    private const val MAKE_MS = 1000L

    /** Runs [r] there (calls to a player that must not hold up the main thread: a data source, the volume). */
    fun post(r: Runnable) { handler.post(r) }
}

/**
 * Frees players one after the other on a thread of their own (it ends after half a minute without work). The box has
 * a single 4K/HEVC hardware decoder: a new stream prepares only once the releases queued before it are done
 * ([MediaPlayerEngine.prepare] waits, bounded and off the main thread), or it could fail for lack of a decoder.
 */
internal object Releases {
    private const val TAG = "NaviPlayer"
    private val pool = ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread(r, "navi-release").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }
    /** The last release queued (main thread writes it); the thread is serial, so it finishes after all earlier ones. */
    @Volatile private var last: Future<*>? = null

    fun release(p: MediaPlayer) {
        last = pool.submit(Runnable { try { p.release() } catch (e: Exception) { Log.d(TAG, "release: ${e.message}") } })
    }

    /** A release is queued or running. */
    val busy: Boolean get() = last?.isDone == false

    /** Blocking (never on the main thread): waits up to [ms] for every release queued so far; false on timeout. */
    fun await(ms: Long): Boolean {
        val f = last ?: return true
        return try {
            f.get(ms, TimeUnit.MILLISECONDS)
            true
        } catch (e: TimeoutException) {
            false
        } catch (e: Exception) {
            true
        }
    }
}

/** Main-thread timers: a [Handler] on the box, a virtual clock in the tests. */
internal interface Timers {
    fun post(r: Runnable)

    fun postDelayed(r: Runnable, ms: Long)

    fun cancel(r: Runnable)
}

internal class HandlerTimers(private val h: Handler) : Timers {
    override fun post(r: Runnable) { h.post(r) }

    override fun postDelayed(r: Runnable, ms: Long) { h.postDelayed(r, ms) }

    override fun cancel(r: Runnable) = h.removeCallbacks(r)
}
