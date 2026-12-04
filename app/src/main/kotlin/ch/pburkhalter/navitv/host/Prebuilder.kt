package ch.pburkhalter.navitv.host

import android.graphics.RenderNode
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import ch.pburkhalter.navitv.data.Backgrounds
import ch.pburkhalter.navitv.debug.StrictChecks

/**
 * Builds pages ahead in idle time after start (CLAUDE.md → subpages are built ahead), so their first opening does not
 * stall. One small step per idle moment of the main thread, never a page in one go (that cost 80–100 ms on the box
 * between two of the fairy's frames, and a key pressed then waited): the views, the data, the background and the
 * pictures the page warms, measure + lay out + record, one real GPU frame. A step waits while a key came in the last
 * second, the fairy flies or she waits for Start or for calm ([Host.busy]); while she waits for the pages ([Host.hurry])
 * the pauses are short, also between two pages, and the queue's end tells her ([onIdle]). The steps of a page that is
 * shown meanwhile are dropped. Nothing runs while Navi is behind another app
 * ([pause] … [resume]): what it loaded then stayed in memory past the stop's trim, and its work competed with the app
 * starting in front. Main thread.
 */
class Prebuilder(private val container: ViewGroup, private val host: Host) {
    /** What the activity does for it. */
    interface Host {
        val destroyed: Boolean
        /** A key came within the last second, the fairy flies, or she waits for Start or for calm: the next step waits. */
        val busy: Boolean
        /** The fairy waits for the pages ([idle]): short pauses, also between two pages. */
        val hurry: Boolean
        fun isBuilt(key: String): Boolean
        /** Builds page [key] hidden (GONE, no focus inside) in the page container, at its place. */
        fun buildHidden(key: String): Screen
        fun isCurrent(s: Screen): Boolean
        /** Bakes [s]'s background (it stays cached for the first opening). */
        fun loadBackground(s: Screen, cb: (Backgrounds.Loaded) -> Unit)
    }

    private class Job(val key: String) {
        var screen: Screen? = null
        var step = BUILD
        /** Counts the background requests: only the answer to the latest one counts (a pause asks again). */
        var asked = 0
    }

    private val jobs = ArrayDeque<Job>()
    private var scheduled = false
    /** Navi is behind another app: no step runs (a step posted before finds this and stops). */
    private var paused = false
    private val nextStep = Runnable { Looper.myQueue().addIdleHandler { scheduled = false; timedStep(); false } }

    /** Nothing queued: every page is built ahead. */
    val idle: Boolean get() = jobs.isEmpty()

    /** The last queued page is done ([idle]): the fairy waits for it at the start (MainActivity). */
    var onIdle: (() -> Unit)? = null

    /** Builds [keys] ahead, in this order, after what is queued already (pages built meanwhile are skipped). */
    fun add(keys: List<String>) {
        for (k in keys) if (jobs.none { it.key == k }) jobs += Job(k)
        schedule(0)
    }

    /** Navi left the front (onStop): the queue rests; nothing is posted until [resume]. */
    fun pause() { paused = true }

    /**
     * Navi is in front again (onStart): the queue goes on. A page that waited for its background or was about to be
     * recorded asks for it again (the stop's trim may have freed that picture).
     */
    fun resume() {
        if (!paused) return
        paused = false
        jobs.firstOrNull()?.takeIf { it.step == WAITING || it.step == RECORD }?.let { it.step = BACKGROUND }
        schedule(0)
    }

    private fun schedule(delayMs: Long) {
        if (scheduled || paused || jobs.isEmpty()) return
        scheduled = true
        container.postDelayed(nextStep, delayMs)
    }

    /** [step], its cost reported to the main thread's check ([StrictChecks.idle]: idle handlers are no messages). */
    private fun timedStep() {
        if (StrictChecks.slowMs == 0L) { step(); return }
        val j = jobs.firstOrNull()
        val what = "prebuild ${j?.key} ${j?.step?.let { STEPS.getOrNull(it) }}"
        val t0 = SystemClock.uptimeMillis()
        step()
        StrictChecks.idle(what, SystemClock.uptimeMillis() - t0)
    }

    private fun step() {
        if (host.destroyed) { jobs.clear(); return }
        if (paused) return // resume() schedules again
        val j = jobs.firstOrNull() ?: return
        if (host.busy) { schedule(BUSY_MS); return }
        val s = j.screen
        if (s != null && host.isCurrent(s)) { done(); return } // shown meanwhile: the activity laid it out for real
        when (j.step) {
            BUILD -> {
                if (host.isBuilt(j.key)) { done(); return }
                j.screen = host.buildHidden(j.key)
                j.step = DATA
            }
            DATA -> { s!!.prepare(); j.step = BACKGROUND }
            BACKGROUND -> {
                j.step = WAITING
                val ask = ++j.asked
                // The answer to this request, for the page still first in the queue, while Navi is in front.
                fun waiting() = jobs.firstOrNull() === j && j.asked == ask && j.step == WAITING && !paused
                // The background and the pictures the page warms ([Screen.warmPictures]): recorded once both are there,
                // so the GPU frame draws those pictures too.
                var bg = false
                var pictures = false
                fun ready() {
                    if (!bg || !pictures) return
                    j.step = RECORD
                    schedule(stepPause)
                }
                host.loadBackground(s!!) { if (waiting()) { bg = true; ready() } }
                s.warmPictures { if (waiting()) { pictures = true; ready() } }
                // A bake that never answers (art that failed) must not hold the pages after this one: this
                // page is then recorded on its first opening.
                if (j.step == WAITING) container.postDelayed({
                    if (waiting()) { Log.w(TAG, "${j.key}: no background or pictures after $WAIT_MS ms, not recorded ahead"); done() }
                }, WAIT_MS)
                return
            }
            WAITING -> return // the answer (or its timeout) goes on; another add() meanwhile must not poll
            RECORD -> {
                record(s!!.root)
                j.step = GPU
            }
            GPU -> { gpuWarm(s!!); done(); return }
        }
        schedule(stepPause)
    }

    /** The pause before a page's next step. */
    private val stepPause: Long get() = if (host.hurry) HURRIED_MS else STEP_MS

    private fun done() {
        if (jobs.removeFirstOrNull() != null && jobs.isEmpty()) onIdle?.invoke()
        schedule(if (host.hurry) HURRIED_MS else PAGE_MS)
    }

    /**
     * Measures, lays out and records a hidden (GONE) page once, so its first showing only has to draw: the children's
     * display lists stay valid, text layouts and vector icons are cached. (First opening of Watch took 52 ms in one
     * frame for layout and recording.)
     */
    private fun record(v: View) {
        // At the page's real place (its margins), or the first showing lays it out again.
        val m = (v.layoutParams as? ViewGroup.MarginLayoutParams)?.leftMargin ?: 0
        val r = (v.layoutParams as? ViewGroup.MarginLayoutParams)?.rightMargin ?: 0
        val w = container.width - m - r
        val h = container.height
        if (w <= 0 || h == 0) return
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        v.layout(m, 0, m + w, h)
        val node = RenderNode("warm")
        val c = node.beginRecording(w, h)
        try { v.draw(c) } finally { node.endRecording(); node.discardDisplayList() }
    }

    /**
     * Draws a prebuilt page for real for two frames, nearly transparent above Start, so the GPU compiles its shaders
     * and uploads its textures now instead of on the first opening (measured: 45–50 ms frames on first open).
     */
    private fun gpuWarm(s: Screen) {
        val v = s.root
        v.alpha = 0.004f
        v.visibility = View.VISIBLE
        v.postOnAnimation {
            v.postOnAnimation {
                v.postOnAnimation {
                    if (!host.isCurrent(s)) { v.visibility = View.GONE; v.alpha = 1f } // shown meanwhile: show() animates it
                }
            }
        }
    }

    private companion object {
        const val TAG = "NaviPrebuild"
        const val BUILD = 0
        const val DATA = 1
        const val BACKGROUND = 2
        const val WAITING = 3
        const val RECORD = 4
        const val GPU = 5
        val STEPS = listOf("build", "data", "background", "waiting", "record", "gpu")
        /** Between two steps of a page: each lands in its own idle moment, between frames. */
        const val STEP_MS = 60L
        /** Between two steps and two pages while the fairy waits for them (nothing moves on Start then). */
        const val HURRIED_MS = 30L
        /** Between two pages (as before the split). */
        const val PAGE_MS = 400L
        /** Busy (a key, the fairy flying): look again after this. */
        const val BUSY_MS = 250L
        /** The longest wait for a page's background (a bake takes well under a second). */
        const val WAIT_MS = 10_000L
    }
}
