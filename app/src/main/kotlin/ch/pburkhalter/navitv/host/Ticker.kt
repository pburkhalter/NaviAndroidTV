package ch.pburkhalter.navitv.host

import android.view.View
import java.util.Calendar

/**
 * The launcher's clock: ticks on every minute boundary while Navi is in front ([start] … [stop]). Clocks on screen
 * ([listen]) redraw on every tick, [onHour] runs when the hour changed (Start's greeting). One timer for the activity;
 * nothing runs while Navi is hidden.
 */
class Ticker(private val view: View) {
    private val cal = Calendar.getInstance()
    private val clocks = ArrayList<() -> Unit>(2)
    private var running = false
    private var lastHour = -1
    var onHour: ((Int) -> Unit)? = null

    private val tick = object : Runnable {
        override fun run() {
            update()
            if (running) view.postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L + 30L)
        }
    }

    /** [clock] redraws on every tick (and at [start]). */
    fun listen(clock: () -> Unit) { clocks += clock }

    fun start() {
        if (running) return
        running = true
        tick.run()
    }

    fun stop() {
        running = false
        view.removeCallbacks(tick)
    }

    private fun update() {
        cal.timeInMillis = System.currentTimeMillis()
        val h = cal.get(Calendar.HOUR_OF_DAY)
        for (c in clocks) c()
        if (h != lastHour) {
            val first = lastHour == -1
            lastHour = h
            if (!first) onHour?.invoke(h)
        }
    }
}
