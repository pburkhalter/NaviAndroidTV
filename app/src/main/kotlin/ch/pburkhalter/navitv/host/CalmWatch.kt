package ch.pburkhalter.navitv.host

import android.view.Choreographer

/**
 * Waits until the main thread is calm: a frame callback on every vsync measures the frames' intervals, and one over
 * [SLOW_MS] (a step of ours, a layout, a GC, a frame the RenderThread held) starts the wait of [CALM_MS] again. It runs
 * only while someone waits (the fairy at the start, MainActivity), a second or two; nothing is drawn for it. Tizen's
 * Host/CalmWatch does the same with a 20 ms timer. Main thread.
 */
class CalmWatch : Choreographer.FrameCallback {
    private var whenCalm: (() -> Unit)? = null
    private var last = 0L
    private var calmSince = 0L

    /** [whenCalm] runs once the main thread had [CALM_MS] without a slow frame (replaces a wait that runs). */
    fun wait(whenCalm: () -> Unit) {
        val first = this.whenCalm == null
        this.whenCalm = whenCalm
        last = 0L
        if (first) Choreographer.getInstance().postFrameCallback(this)
    }

    /** Nobody waits any more. */
    fun cancel() {
        if (whenCalm == null) return
        whenCalm = null
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun doFrame(frameTimeNanos: Long) {
        val w = whenCalm ?: return
        val now = frameTimeNanos / 1_000_000L
        if (last == 0L || now - last > SLOW_MS) calmSince = now
        last = now
        if (now - calmSince < CALM_MS) { Choreographer.getInstance().postFrameCallback(this); return }
        whenCalm = null
        w()
    }

    private companion object {
        /** An interval this long is a slow frame: the main thread (or the frame before) was held. */
        const val SLOW_MS = 50L
        /** Calm = this long without a slow frame. */
        const val CALM_MS = 500L
    }
}
