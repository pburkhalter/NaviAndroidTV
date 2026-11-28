package ch.pburkhalter.navitv.player

import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.t
import java.util.concurrent.Executor
import kotlin.math.max

/**
 * The subtitles over the video. An external text subtitle is fetched only when picked (a server may need many
 * seconds to extract it from the file: [Subtitles.fetch] waits long), parsed once and kept per server index for the
 * item (a track change keeps them), then timed from the playback position: one timer per cue edge, none while the
 * position stands still. Meanwhile the subtitle line says so; playback never waits. The file's in-band text tracks
 * are timed by the platform ([onTimedText]). Main thread, apart from the fetch.
 */
internal class SubtitleController(
    private val timers: Timers,
    /** The stream that plays now, or null between streams. */
    private val session: () -> PlaybackSession?,
    /** Shows [text]; [status] = a note about the subtitles themselves ("Untertitel werden geladen …"), dimmer. */
    private val view: (text: String, status: Boolean) -> Unit,
    /** No subtitle is on (nothing shows until [view] is called again). */
    private val off: () -> Unit,
    private val fetch: (String, Map<String, String>) -> Cues? = Subtitles::fetch,
    private val worker: Executor = Bg.flows,
) {
    /** The external subtitle shown, or null. */
    private var cues: Cues? = null
    /** Fetched ones by server index (this item). */
    private val cache = HashMap<Int, Cues>()
    /** Being fetched (server index). */
    private val loading = HashSet<Int>()
    /** The platform's selected in-band text track, -1 = none. */
    private var shownText = -1
    private var closed = false

    /**
     * The player menu's "Verzögerung" (ms; positive = later than the file says) and the playback speed: an external
     * subtitle's cues are looked up at the position minus the delay, and the wait for the next edge is media time
     * divided by the speed. In-band tracks are timed by the platform (no delay).
     */
    var delayMs = 0L
    var speed = 1f

    private val cueRun = Runnable { tick() }
    private val clearStatusRun = Runnable { if (cues == null && shownText < 0) off() }

    /** A new stream opens: nothing is shown; [keepCache] for a track change of the same item. */
    fun reset(keepCache: Boolean) {
        shownText = -1
        cues = null
        if (!keepCache) {
            cache.clear()
            loading.clear()
        }
    }

    /** Clears the line and its timer (another item, an error). */
    fun blank() {
        off()
        timers.cancel(cueRun)
    }

    /** The position stands still (paused, buffering): no timer until [tick] is called again. */
    fun stop() = timers.cancel(cueRun)

    /** Playback ends: nothing fetched later shows. */
    fun close() {
        closed = true
        timers.cancel(cueRun)
        timers.cancel(clearStatusRun)
    }

    fun isLoading(index: Int) = index in loading

    /** Turns off what shows (an in-band track or an external subtitle). */
    fun hide() {
        if (shownText >= 0) session()?.deselect(shownText)
        shownText = -1
        cues = null
        timers.cancel(cueRun)
        timers.cancel(clearStatusRun)
        off()
    }

    /** Shows the platform's in-band text track [index] (the source lists no tracks of its own). */
    fun showInBand(index: Int) {
        if (session()?.select(index) == true) shownText = index
    }

    /** Shows the external subtitle [key] of the stream: from the cache, or fetched now. */
    fun showExternal(key: Int) {
        cache[key]?.let { cues = it; tick(); return }
        val s = session() ?: return
        val url = s.source.subtitles[key] ?: return
        timers.cancel(clearStatusRun)
        view(t("player.subtitles.loading"), true)
        if (!loading.add(key)) return
        val item = s.source.itemId
        val headers = s.source.headers
        worker.execute {
            val c = fetch(url, headers)
            timers.post {
                loading.remove(key)
                val now = session()
                if (closed || now == null || now.source.itemId != item) return@post
                if (c != null) cache[key] = c
                if (now.subtitle != key || cues != null) return@post
                if (c != null) {
                    cues = c
                    tick()
                } else {
                    now.subtitle = -1
                    view(t("player.subtitles.failed"), true)
                    timers.postDelayed(clearStatusRun, STATUS_MS)
                }
            }
        }
    }

    /** Shows the cue at the current position and waits for the next change (one callback per cue edge). */
    fun tick() {
        timers.cancel(cueRun)
        val c = cues ?: return
        val s = session() ?: return
        if (!s.prepared) return
        val pos = s.position() - delayMs
        view(c.textAt(pos), false)
        // The position stands still: resume, BUFFERING_END and the seek's completion call again.
        if (!s.moving) return
        val next = c.nextChange(pos)
        if (next != Long.MAX_VALUE) timers.postDelayed(cueRun, max(20L, ((next - pos) / speed).toLong() + 10))
    }

    /** A cue of the file's in-band text track (external subtitles are timed by [tick]). */
    fun onTimedText(text: String?) {
        if (cues == null) view(text?.let(Subtitles::plain).orEmpty(), false)
    }

    private companion object { const val STATUS_MS = 4000L }
}
