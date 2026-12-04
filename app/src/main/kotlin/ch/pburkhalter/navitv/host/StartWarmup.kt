package ch.pburkhalter.navitv.host

import android.os.SystemClock
import android.util.Log
import android.view.View

/**
 * The start's warm-up, with the fairy on or off: Start is loaded ([Screen.loading]: every card's first answer and
 * pictures, drawn), then the pages are built ahead ([Prebuilder]), then — only while the fairy waits for it —
 * [CalmWatch] sees half a second without a slow frame; at most [MAX_MS]. Until Start is loaded nothing is built ahead
 * (on the box a page's build competed with Start's cards, and with the fairy off the first key landed in it: owner
 * 2026-12-04, „Startbildschirm stockt beim ersten Navigieren im Fokus-Skin“). The fairy stays out of the picture
 * meanwhile (owner 2026-11-28: „Navi fliegt immer noch rein und dann lägt's“); [onDone] lets her in. Main thread.
 */
class StartWarmup(
    private val view: View,
    private val prebuilder: () -> Prebuilder,
    /** The pages built ahead once Start is loaded. */
    private val pages: List<String>,
    /** The warm-up ended: `calm`, `timeout`, `built` (no one waits for calm) or `left` (another page shows). */
    private val onDone: (why: String) -> Unit,
) {
    private enum class Phase { NONE, START, PAGES, CALM }
    private var phase = Phase.NONE
    /** Since when it runs (uptime ms); 0 = it does not run. */
    private var since = 0L
    /** The fairy waits for calm: the pages come in a hurry, then [CalmWatch] decides. */
    private var fairyWaits = false
    /** When Start was loaded and when the pages were built, in ms since it began (−1: not yet). */
    private var startReadyMs = -1L
    private var pagesBuiltMs = -1L
    private val calm = CalmWatch()
    private val fallback = Runnable { finish("timeout") }
    /** Navi is in front: a calm moment behind another app says nothing. */
    private var visible = true

    val running: Boolean get() = since != 0L

    /** Nothing new is built ahead: Start still loads its cards, or calm is measured. */
    val busy: Boolean get() = phase == Phase.START || phase == Phase.CALM

    /** The fairy waits for the pages: short pauses between their steps ([Prebuilder.Host.hurry]). */
    val hurry: Boolean get() = phase == Phase.PAGES && fairyWaits

    /**
     * Begins when [start] still loads (a cold start, or a return while its cards reload); [fairyWaits]: she is held
     * until calm. False when it runs already or Start is loaded.
     */
    fun begin(start: Screen, fairyWaits: Boolean): Boolean {
        if (running || !start.loading(::startLoaded)) return false
        since = SystemClock.uptimeMillis()
        phase = Phase.START
        this.fairyWaits = fairyWaits
        startReadyMs = -1L
        pagesBuiltMs = -1L
        view.postDelayed(fallback, MAX_MS)
        return true
    }

    /** Navi came to the front again: a calm wait starts over (measured now). */
    fun resumed() {
        visible = true
        if (phase == Phase.CALM) calm.wait { finish("calm") }
    }

    fun stopped() {
        visible = false
        calm.cancel()
    }

    /** Another page shows: nobody waits for Start any more (the pages built ahead go on in the prebuilder's pace). */
    fun left() = finish("left")

    private fun elapsed() = SystemClock.uptimeMillis() - since

    private fun startLoaded() {
        if (phase != Phase.START) return
        startReadyMs = elapsed()
        Log.i(TAG, "warmup: Start ready after $startReadyMs ms")
        phase = Phase.PAGES
        val p = prebuilder()
        p.add(pages)
        if (p.idle) pagesBuilt()
    }

    /** The last page built ahead is done ([Prebuilder.onIdle]). */
    fun pagesBuilt() {
        if (phase != Phase.PAGES) return
        pagesBuiltMs = elapsed()
        if (!fairyWaits) { finish("built"); return }
        phase = Phase.CALM
        if (visible) calm.wait { finish("calm") }
    }

    private fun finish(why: String) {
        if (!running) return
        val ms = elapsed()
        since = 0L
        phase = Phase.NONE
        calm.cancel()
        view.removeCallbacks(fallback)
        val times = "start ${if (startReadyMs < 0) "-" else startReadyMs}, prebuild ${if (pagesBuiltMs < 0) "-" else pagesBuiltMs}"
        Log.i(TAG, when (why) {
            "calm" -> "warmup: calm after $ms ms ($times)"
            "built" -> "warmup: pages built after $ms ms ($times)"
            "timeout" -> "warmup: not calm after $ms ms ($times), going on"
            else -> "warmup: Start left after $ms ms"
        })
        onDone(why)
    }

    private companion object {
        const val TAG = "Navi"
        /** The fairy comes after this at the latest (owner 2026-11-28: only once the start is calm). */
        const val MAX_MS = 20_000L
    }
}
