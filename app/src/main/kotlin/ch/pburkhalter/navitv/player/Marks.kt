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
 * „⏭ Intro überspringen“ and the next episode, shown for the playback position: one timer for the next mark (no
 * polling, none while the position stands still). Skippable (owner 2026-11-29, G1): intro, recap, outro (the end
 * credits; only without a next episode, whose card takes their place) and preview, each as [mode] says — „ask“ shows
 * the pill (OK skips), „auto“ (the default) counts [seconds] down in it and skips by itself, „never“ shows nothing; Back hides the pill for
 * that segment. The next episode is offered at the credits (else 15 s before the end) with a countdown; at 0 [onNext]
 * plays it, unless [askFirst] wants „Schaust du noch?“ there (G2). Main thread.
 */
internal class Marks(
    private val ui: PlayerOverlay,
    private val timers: Timers,
    /** The stream that plays now, or null between streams. */
    private val session: () -> PlaybackSession?,
    private val onNext: () -> Unit,
    /** A type's mode: [ch.pburkhalter.navitv.data.Config.SKIP_MODES] ("ask", "auto", "never"). */
    private val mode: (String) -> String = { "ask" },
    /** At the next episode's offer: true when „Schaust du noch?“ shows instead (it asked). */
    private val askFirst: () -> Boolean = { false },
    /** Skip the segment that counted down (seek to its end). */
    private val onAutoSkip: () -> Unit = {},
    /** The countdown of an automatic skip and of the next episode, seconds (Einstellungen → Ansehen, `watch.countdown`). */
    private val seconds: () -> Int = { 5 },
) {
    private var skipSeg: MediaSegment? = null
    /** Segments Back hid (this item's; by start). */
    private val dismissed = HashSet<Long>()
    /** The next episode's card shows. */
    var nextShown = false
        private set
    /** Back dismissed the next episode: it is not offered again (unless the position goes back before the offer). */
    var nextDismissed = false
        private set
    /** „Schaust du noch?“ took the next episode's place: no card, no countdown, until [resumeNext]. */
    var held = false
        private set
    private var countdown = 0
    private var skipCount = 0
    /** The skip countdown's length, for its ring. */
    private var skipTotal = 1
    /** The bar has this stream's stretches (drawn once at its start, then on each pill). */
    private var barDrawn = false
    /** The playback speed (the menu's Geschwindigkeit): the wait for the next mark is media time divided by it. */
    var speed = 1f

    private val markRun = Runnable { update() }
    private val countdownRun = Runnable { countdownTick() }
    private val skipRun = Runnable { skipTick() }

    /** The skip pill shows: OK skips. */
    val skipShown: Boolean get() = skipSeg != null && ui.skip.visibility == View.VISIBLE

    /** Shows or hides both for the current position; waits for the next mark. */
    fun update() {
        timers.cancel(markRun)
        val s = session() ?: return
        if (!s.prepared || !s.begun) return
        val src = s.source
        val pos = s.position()
        // The stretches show from the stream's start, not only from its first part.
        if (!barDrawn) { barDrawn = true; marksOnBar(s) }
        // The next episode's card has the corner: no pill beside it.
        val seg = if (nextShown) null else segmentAt(shown(src), pos)
        if (seg !== skipSeg) showSkip(seg, s)
        val offer = nextOfferAt(src, s.durationMs)
        if (offer > 0) {
            if (!nextShown && !nextDismissed && !held && pos >= offer) { if (askFirst()) held = true else showNext(s) }
            else if (pos < offer - 2000) { if (nextShown) hideNext(); nextDismissed = false; held = false }
        }
        // As for the subtitles: no timer while the position stands still.
        if (!s.moving) return
        val due = nextDue(shown(src), if (nextShown || held) -1 else offer, pos)
        if (due != Long.MAX_VALUE) timers.postDelayed(markRun, max(100L, ((due - pos) / speed).toLong() + 50))
    }

    private fun shown(src: PlaybackSource): List<MediaSegment> = skippable(src, mode, dismissed)

    private fun showSkip(seg: MediaSegment?, s: PlaybackSession) {
        skipSeg = seg
        timers.cancel(skipRun)
        ui.skip.count = 0
        ui.skip.passed = 0f
        marksOnBar(s)
        if (seg == null) { ui.skip.visibility = View.GONE; return }
        val type = typeOf(seg).orEmpty()
        ui.skip.text = label(type)
        ui.skip.visibility = View.VISIBLE
        if (mode(type) == "auto") {
            skipCount = seconds().coerceAtLeast(1)
            skipTotal = skipCount
            ui.skip.count = skipCount
            if (!s.paused) timers.postDelayed(skipRun, 1000)
        }
    }

    /** The bar's stretches; the one with the pill named above it. */
    private fun marksOnBar(s: PlaybackSession) {
        val segs = s.source.segments.filter { typeOf(it) != null }
        val pairs = LongArray(segs.size * 2) { i -> if (i % 2 == 0) segs[i / 2].startMs else segs[i / 2].endMs }
        val i = skipSeg?.let { segs.indexOf(it) } ?: -1
        ui.progress.marks(pairs, i, if (i >= 0) name(typeOf(segs[i]).orEmpty()) else "")
    }

    /** The position stands still (buffering, paused) or the stream goes: no timer until [update]. */
    fun cancel() = timers.cancel(markRun)

    /** Paused: no timer, the countdowns stop. */
    fun pause() {
        timers.cancel(markRun)
        timers.cancel(countdownRun)
        timers.cancel(skipRun)
    }

    /** Playing again: the countdowns go on. */
    fun resume() {
        if (nextShown) timers.postDelayed(countdownRun, 1000)
        if (skipShown && ui.skip.count > 0) timers.postDelayed(skipRun, 1000)
    }

    /** Another item or stream: nothing shows, the next episode may be offered again. */
    fun reset() {
        ui.skip.visibility = View.GONE
        timers.cancel(skipRun)
        skipSeg = null
        dismissed.clear()
        hideNext()
        nextDismissed = false
        held = false
        barDrawn = false
        ui.progress.marks(LongArray(0), -1, "")
        timers.cancel(markRun)
    }

    /** Hides the pill and gives where the segment ends (to seek to), or null. */
    fun skip(): Long? {
        val seg = skipSeg ?: return null
        skipSeg = null
        timers.cancel(skipRun)
        ui.skip.visibility = View.GONE
        session()?.let { marksOnBar(it) }
        return seg.endMs
    }

    /** Back on the pill: it stays away for this segment, the picture goes on. */
    fun dismissSkip() {
        val seg = skipSeg ?: return
        dismissed += seg.startMs
        skipSeg = null
        timers.cancel(skipRun)
        ui.skip.visibility = View.GONE
        session()?.let { marksOnBar(it) }
        update()
    }

    /** Back on the next episode: it stays away. */
    fun dismissNext() {
        nextDismissed = true
        hideNext()
    }

    /** „Weiter“ on „Schaust du noch?“: the next episode's card as usual. */
    fun resumeNext() {
        held = false
        update()
    }

    private fun showNext(s: PlaybackSession) {
        val n = s.source.next ?: return
        nextShown = true
        countdown = seconds().coerceAtLeast(1)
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

    private fun skipTick() {
        if (!skipShown || session()?.paused != false) return
        skipCount--
        if (skipCount <= 0) { onAutoSkip(); return }
        ui.skip.count = skipCount
        ui.skip.passed = (skipTotal - skipCount).toFloat() / skipTotal
        timers.postDelayed(skipRun, 1000)
    }

    companion object {
        private const val SKIP_TAIL_MS = 1_500L
        private const val NEXT_BEFORE_END_MS = 15_000L

        /** A segment's skippable type (intro, recap, outro, preview; "credits" counts as the outro), null for the others. */
        fun typeOf(s: MediaSegment): String? = when (val k = s.kind.lowercase()) {
            "intro", "recap", "outro", "preview" -> k
            "credits" -> "outro"
            else -> null
        }

        /** The segments a pill may show for: skippable, not „never“, not hidden by Back ([dismissed] starts), the credits only without a next episode. */
        fun skippable(src: PlaybackSource, mode: (String) -> String, dismissed: Set<Long>): List<MediaSegment> = src.segments.filter { sg ->
            val type = typeOf(sg) ?: return@filter false
            mode(type) != "never" && sg.startMs !in dismissed && (type != "outro" || src.next == null)
        }

        /** „Abspann überspringen“. */
        fun label(type: String): String = when (type) {
            "recap" -> t("player.skip_recap")
            "outro" -> t("player.skip_outro")
            "preview" -> t("player.skip_preview")
            else -> t("player.skip_intro")
        }

        /** „Abspann“ (the bar's name for the stretch). */
        fun name(type: String): String = when (type) {
            "recap" -> t("player.segment.recap")
            "outro" -> t("player.segment.outro")
            "preview" -> t("player.segment.preview")
            else -> t("player.segment.intro")
        }

        /** The segment playing at [pos] (until 1.5 s before its end: a skip that late is pointless), or null. */
        fun segmentAt(segments: List<MediaSegment>, pos: Long): MediaSegment? =
            segments.firstOrNull { typeOf(it) != null && pos >= it.startMs && pos < it.endMs - SKIP_TAIL_MS }

        /** When the next episode is offered: at the credits, else 15 s before the end; -1 = no next episode. */
        fun nextOfferAt(s: PlaybackSource, durationMs: Long): Long {
            if (s.next == null || durationMs <= 0) return -1
            val credits = s.segments.firstOrNull { typeOf(it) == "outro" }?.startMs
            return credits ?: max(durationMs / 2, durationMs - NEXT_BEFORE_END_MS)
        }

        /** The next position after [pos] where what shows changes ([offer] ≤ 0: none for the next episode). */
        fun nextDue(segments: List<MediaSegment>, offer: Long, pos: Long): Long {
            var due = Long.MAX_VALUE
            for (sg in segments) if (typeOf(sg) != null) {
                if (sg.startMs > pos) due = min(due, sg.startMs)
                if (sg.endMs - SKIP_TAIL_MS > pos) due = min(due, sg.endMs - SKIP_TAIL_MS)
            }
            if (offer > pos) due = min(due, offer)
            return due
        }
    }
}
