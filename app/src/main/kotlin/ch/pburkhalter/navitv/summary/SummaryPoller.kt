package ch.pburkhalter.navitv.summary

import android.content.Context
import android.os.SystemClock
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.util.Idle

/**
 * Asks the [SummarySource]s of Start (docs/navigation.md → Live data) while it is visible: when it
 * is shown (every source older than 30 s), then each at its own rhythm (checked every 5 s, no request unless one is
 * due). [Idle] without a key it rests: no tick, the pushes closed, until the next key or the next show. A source with
 * pushes ([SummarySource.watch]: Zuhause) is asked again when it reports a change (at most every [PUSH_MS]). [onResult]
 * gets each answer on the main thread, only when it differs from the one before (a card is not laid out again for
 * nothing); a failed request keeps what the page shows, null = nothing to show.
 */
class SummaryPoller(
    private val ctx: Context,
    /** The source of a destination ([Summaries.source]; a test seam). */
    private val sources: (String) -> SummarySource? = { Summaries.source(ctx, it) },
    private val onResult: (String, DestinationSummary?) -> Unit,
) {
    private class Live(val source: SummarySource) {
        var at = 0L
        var loading = false
        var due = 0L
        var watch: AutoCloseable? = null
        /** A push arrived while a request was running or too soon after one: ask again ([later]). */
        var again = false
        var later: Runnable? = null
        /** The source answered once since [setKeys] (a summary, nothing, or a failure). */
        var answered = false
        /** The answer the page shows ([delivered] false: none yet). */
        var delivered = false
        var shown: DestinationSummary? = null
    }

    private val live = LinkedHashMap<String, Live>()
    private var visible = false
    /** Idle: the tick stopped and the pushes are closed until the next key. */
    private var resting = false

    /** Every source answered once since [setKeys] (what Start waits for before it counts as loaded). */
    val answered: Boolean get() = live.values.all { it.answered }

    /** After a source's first answer (and its [onResult]), main thread. */
    var onAnswer: (() -> Unit)? = null

    /** The destinations to ask (Start's entries). */
    fun setKeys(keys: List<String>) {
        unwatch()
        live.values.forEach(::cancelLater)
        live.clear()
        for (k in keys) sources(k)?.let { live[k] = Live(it) }
        if (visible && !resting) { watch(); refresh(force = true) }
    }

    fun onShow() {
        visible = true
        wake()
    }

    fun onHide() {
        visible = false
        Idle.cancel(this)
        Bg.main.removeCallbacks(tick)
        unwatch()
        live.values.forEach(::cancelLater)
    }

    /** A control inside a card; [say] gets a message for the person. The real state is asked a moment later. */
    fun perform(key: String, actionId: String, say: (String) -> Unit) {
        val l = live[key] ?: return
        l.source.perform(actionId) { msg -> if (msg != null) say(msg) }
        // The real state a moment later (the optimistic one is shown already).
        Bg.main.postDelayed({ if (live[key] === l) load(key, l) }, 700)
    }

    private fun wake() {
        resting = false
        Idle.cancel(this)
        watch()
        refresh(onShow = true)
        Bg.main.removeCallbacks(tick)
        Bg.main.postDelayed(tick, TICK_MS)
    }

    /** No key for a long time: nothing ticks, nothing is pushed (the TV may show Start all night). */
    private fun rest() {
        resting = true
        Bg.main.removeCallbacks(tick)
        unwatch()
        live.values.forEach(::cancelLater)
        Idle.onWake(this) { if (visible) wake() }
    }

    /** Opens the pushes of the sources that have them (while visible). */
    private fun watch() {
        for ((k, l) in live) if (l.watch == null) l.watch = l.source.watch { pushed(k, l) }
    }

    private fun unwatch() { for (l in live.values) { l.watch?.close(); l.watch = null } }

    private fun cancelLater(l: Live) { l.later?.let { Bg.main.removeCallbacks(it) }; l.later = null; l.again = false }

    /** A pushed change: the summary again (coalesced, at most every [PUSH_MS]). */
    private fun pushed(k: String, l: Live) {
        if (!visible || resting || live[k] !== l) return
        if (l.loading) { l.again = true; return }
        val wait = PUSH_MS - (SystemClock.uptimeMillis() - l.at)
        if (wait <= 0) { load(k, l); return }
        l.again = true
        if (l.later != null) return
        val r = Runnable { l.later = null; if (l.again && !l.loading) { l.again = false; load(k, l) } }
        l.later = r
        Bg.main.postDelayed(r, wait)
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!visible) return
            if (Idle.isIdle()) { rest(); return }
            refresh()
            Bg.main.postDelayed(this, TICK_MS)
        }
    }

    private fun refresh(onShow: Boolean = false, force: Boolean = false) {
        if (!visible || live.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        for ((k, l) in live) if (force || now >= l.due || onShow && now - l.at > SHOW_AGAIN_MS) load(k, l)
    }

    private fun load(k: String, l: Live) {
        // Hidden meanwhile, or the source was replaced ([setKeys]): nothing is asked any more.
        if (l.loading || !visible || live[k] !== l) return
        l.loading = true
        val now = SystemClock.uptimeMillis()
        l.at = now
        l.due = now + l.source.refreshMs
        l.source.load { s, failed ->
            l.loading = false
            if (live[k] !== l) return@load
            if (!failed && (!l.delivered || l.shown != s)) { l.delivered = true; l.shown = s; onResult(k, s) }
            if (!l.answered) { l.answered = true; onAnswer?.invoke() }
            if (l.again && visible && !resting) { l.again = false; pushed(k, l) }
        }
    }

    companion object {
        private const val TICK_MS = 5_000L
        private const val SHOW_AGAIN_MS = 30_000L
        /** Pushed changes ask a summary at most this often (a dimmed light pushes several steps). */
        const val PUSH_MS = 400L
    }
}
