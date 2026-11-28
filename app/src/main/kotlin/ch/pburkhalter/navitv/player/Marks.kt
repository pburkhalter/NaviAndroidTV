package ch.pburkhalter.navitv.player

import android.view.View
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaSegment
import ch.pburkhalter.navitv.core.PlaybackSource
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Images
import kotlin.math.max
import kotlin.math.min

/**
 * "Intro überspringen" and the next episode, shown for the playback position: one timer for the next mark (no
 * polling, none while the position stands still). The next episode is offered at the credits (else 15 s before the
 * end) with a countdown; at 0 [onNext] plays it. Main thread.
 */
internal class Marks(
    private val ui: PlayerOverlay,
    private val timers: Timers,
    /** The stream that plays now, or null between streams. */
    private val session: () -> PlaybackSession?,
    private val onNext: () -> Unit,
) {
    private var skipSeg: MediaSegment? = null
    /** The next episode's card shows. */
    var nextShown = false
        private set
    /** Back dismissed the next episode: it is not offered again (unless the position goes back before the offer). */
    var nextDismissed = false
        private set
    private var countdown = 0
    /** The playback speed (the menu's Geschwindigkeit): the wait for the next mark is media time divided by it. */
    var speed = 1f

    private val markRun = Runnable { update() }
    private val countdownRun = Runnable { countdownTick() }

    /** "Intro überspringen" shows: OK skips. */
    val skipShown: Boolean get() = skipSeg != null && ui.skip.visibility == View.VISIBLE

    /** Shows or hides both for the current position; waits for the next mark. */
    fun update() {
        timers.cancel(markRun)
        val s = session() ?: return
        if (!s.prepared || !s.begun) return
        val src = s.source
        val pos = s.position()
        val seg = segmentAt(src.segments, pos)
        if (seg !== skipSeg) {
            skipSeg = seg
            if (seg == null) ui.skip.visibility = View.GONE
            else {
                ui.skip.text = if (seg.kind.equals("recap", true)) t("player.skip_recap") else t("player.skip_intro")
                ui.skip.visibility = View.VISIBLE
            }
        }
        val offer = nextOfferAt(src, s.durationMs)
        if (offer > 0) {
            if (!nextShown && !nextDismissed && pos >= offer) showNext(s)
            else if (pos < offer - 2000) { if (nextShown) hideNext(); nextDismissed = false }
        }
        // As for the subtitles: no timer while the position stands still.
        if (!s.moving) return
        val due = nextDue(src.segments, if (nextShown) -1 else offer, pos)
        if (due != Long.MAX_VALUE) timers.postDelayed(markRun, max(100L, ((due - pos) / speed).toLong() + 50))
    }

    /** The position stands still (buffering, paused) or the stream goes: no timer until [update]. */
    fun cancel() = timers.cancel(markRun)

    /** Paused: no timer, the countdown stops. */
    fun pause() {
        timers.cancel(markRun)
        timers.cancel(countdownRun)
    }

    /** Playing again: the countdown goes on. */
    fun resume() {
        if (nextShown) timers.postDelayed(countdownRun, 1000)
    }

    /** Another item or stream: nothing shows, the next episode may be offered again. */
    fun reset() {
        ui.skip.visibility = View.GONE
        skipSeg = null
        hideNext()
        nextDismissed = false
        timers.cancel(markRun)
    }

    /** Hides "Intro überspringen" and gives where the segment ends (to seek to), or null. */
    fun skip(): Long? {
        val seg = skipSeg ?: return null
        skipSeg = null
        ui.skip.visibility = View.GONE
        return seg.endMs
    }

    /** Back on the next episode: it stays away. */
    fun dismissNext() {
        nextDismissed = true
        hideNext()
    }

    private fun showNext(s: PlaybackSession) {
        val n = s.source.next ?: return
        nextShown = true
        countdown = NEXT_COUNTDOWN_S
        ui.next.heading.text = t("player.next.countdown", countdown)
        ui.next.title.text = n.title
        val line = if (n.kind == MediaKind.EPISODE) Crumb.of(n) else n.subtitle
        ui.next.subtitle.text = line
        ui.next.subtitle.visibility = if (line.isEmpty()) View.GONE else View.VISIBLE
        ui.next.image.setImageDrawable(null)
        val w = ui.st.ipx(256f)
        (n.image(ImageKind.CARD, w * 2) ?: n.image(ImageKind.BACKDROP, w * 2))?.let { url ->
            Images.load(url, w, w * 10 / 16) { bmp -> if (nextShown) ui.next.image.setImageBitmap(bmp) }
        }
        ui.next.visibility = View.VISIBLE
        timers.cancel(countdownRun)
        if (!s.paused) timers.postDelayed(countdownRun, 1000)
    }

    private fun hideNext() {
        nextShown = false
        timers.cancel(countdownRun)
        ui.next.visibility = View.GONE
    }

    private fun countdownTick() {
        if (!nextShown || session()?.paused != false) return
        countdown--
        if (countdown <= 0) { onNext(); return }
        ui.next.heading.text = t("player.next.countdown", countdown)
        timers.postDelayed(countdownRun, 1000)
    }

    companion object {
        private const val SKIP_TAIL_MS = 1_500L
        private const val NEXT_BEFORE_END_MS = 15_000L
        private const val NEXT_COUNTDOWN_S = 10

        private fun skippable(s: MediaSegment) = s.kind.equals("intro", true) || s.kind.equals("recap", true)

        /** The intro or recap playing at [pos] (until 1.5 s before its end: a skip that late is pointless), or null. */
        fun segmentAt(segments: List<MediaSegment>, pos: Long): MediaSegment? =
            segments.firstOrNull { skippable(it) && pos >= it.startMs && pos < it.endMs - SKIP_TAIL_MS }

        /** When the next episode is offered: at the credits, else 15 s before the end; -1 = no next episode. */
        fun nextOfferAt(s: PlaybackSource, durationMs: Long): Long {
            if (s.next == null || durationMs <= 0) return -1
            val credits = s.segments.firstOrNull { it.kind.equals("outro", true) || it.kind.equals("credits", true) }?.startMs
            return credits ?: max(durationMs / 2, durationMs - NEXT_BEFORE_END_MS)
        }

        /** The next position after [pos] where what shows changes ([offer] ≤ 0: none for the next episode). */
        fun nextDue(segments: List<MediaSegment>, offer: Long, pos: Long): Long {
            var due = Long.MAX_VALUE
            for (sg in segments) if (skippable(sg)) {
                if (sg.startMs > pos) due = min(due, sg.startMs)
                if (sg.endMs - SKIP_TAIL_MS > pos) due = min(due, sg.endMs - SKIP_TAIL_MS)
            }
            if (offer > pos) due = min(due, offer)
            return due
        }
    }
}
