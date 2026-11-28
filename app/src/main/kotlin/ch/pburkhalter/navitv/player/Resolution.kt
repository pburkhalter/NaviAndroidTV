package ch.pburkhalter.navitv.player

import android.content.Context
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.PlaybackFallback
import ch.pburkhalter.navitv.core.PlaybackSource
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * One request for a stream ([MediaLibrary.playback]), resolved on a worker thread of its own ([Bg.flows]: never
 * queued behind image loads on [Bg.io]), or with [start]`(ordered = true)` behind the pending reports (a new stream of
 * the same item: the library gets the old stream's STOP first). Main thread only, apart from the worker's result.
 */
internal class Resolution(
    val lib: MediaLibrary,
    val itemId: String,
    val startMs: Long,
    val audioIndex: Int? = null,
    val subtitleIndex: Int? = null,
    /** After a stream of the item that did not play ([PlaybackSession.fallbackAfter]); kept by its track changes. */
    val fallback: PlaybackFallback = PlaybackFallback.NONE,
    /** The player menu's "Qualität" ([Quality]): the bit rate limit asked of the server; AUTO = the box's own. */
    val quality: Int = Quality.AUTO,
) {
    /** The tracks were asked for (a track change, the menu's defaults applied): no default choice follows. */
    val explicit: Boolean get() = audioIndex != null || subtitleIndex != null

    var done = false
        private set
    var source: PlaybackSource? = null
        private set
    var error: Exception? = null
        private set
    private var listener: ((Resolution) -> Unit)? = null

    fun start(ctx: Context, ordered: Boolean = false): Resolution {
        val app = ctx.applicationContext
        (if (ordered) Reports else Bg.flows).execute {
            var s: PlaybackSource? = null
            var e: Exception? = null
            try {
                val box = DeviceCaps.get(app)
                val device = if (quality == Quality.AUTO) box else box.withMaxBitrate(Quality.maxBitrate(quality, box.maxBitrate))
                s = lib.playback(itemId, device, startMs, audioIndex, subtitleIndex, fallback)
            } catch (ex: Exception) {
                Log.w(TAG, "playback($itemId) failed: ${ex.javaClass.simpleName} ${ex.message}")
                e = ex
            }
            Bg.main.post {
                source = s
                error = e
                done = true
                listener?.invoke(this)
                listener = null
            }
        }
        return this
    }

    /** [l] runs on the main thread once the result is there (at once when it already is). */
    fun observe(l: (Resolution) -> Unit) { if (done) l(this) else listener = l }

    fun cancel() { listener = null }

    companion object { const val TAG = "NaviPlayer" }
}

/**
 * Runs reports one after the other on a thread of their own, so START, PROGRESS, PAUSE and STOP reach the server in
 * order, even across players (the STOP of one episode before the START of the next), and never wait behind image
 * loads on [Bg.io] (a STOP ends the server's transcode and stores the resume point). The ordered resolutions of a
 * track change queue here too. The thread ends after a minute without work.
 */
internal object Reports : Executor {
    private val pool = ThreadPoolExecutor(1, 1, 60, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "navi-reports")
    }.apply { allowCoreThreadTimeOut(true) }

    override fun execute(r: Runnable) {
        // One failed report must not end the thread (an uncaught exception there would end the process).
        pool.execute { try { r.run() } catch (e: Exception) { Log.w(Resolution.TAG, "report failed: ${e.message}") } }
    }
}
