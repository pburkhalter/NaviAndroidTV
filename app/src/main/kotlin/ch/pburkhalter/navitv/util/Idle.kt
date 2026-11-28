package ch.pburkhalter.navitv.util

import android.os.SystemClock

/**
 * The one idle rule (CLAUDE.md → performance rules): [IDLE_MS] without a key, nothing polls or asks the network any
 * more (the TV may show Navi all night). The activity [touch]es it on every key, on the Menu key and when Navi comes to
 * the front; pages, repositories and pollers ask [isIdle] and may wait for the next key with [onWake]. Main thread
 * (the time itself may be read anywhere).
 */
object Idle {
    const val IDLE_MS = 10 * 60_000L

    /** Uptime of the last key (or of Navi coming to the front). */
    @Volatile var lastKeyAt = SystemClock.uptimeMillis()
        private set

    private val wakers = ArrayList<Pair<Any, () -> Unit>>(2)

    /** A key (or Navi in front): what waits for it ([onWake]) runs once now, after an idle time. */
    fun touch() {
        val was = isIdle()
        lastKeyAt = SystemClock.uptimeMillis()
        if (was && wakers.isNotEmpty()) wakers.toList().also { wakers.clear() }.forEach { it.second() }
    }

    /** No key for [ms]. */
    fun isIdle(ms: Long = IDLE_MS, now: Long = SystemClock.uptimeMillis()): Boolean = now - lastKeyAt > ms

    /** Runs [cb] once at the next key after an idle time ([owner] replaces its earlier wish; [cancel] drops it). */
    fun onWake(owner: Any, cb: () -> Unit) {
        cancel(owner)
        wakers += owner to cb
    }

    fun cancel(owner: Any) { wakers.removeAll { it.first === owner } }
}
