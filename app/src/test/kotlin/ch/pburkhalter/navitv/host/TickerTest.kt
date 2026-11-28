package ch.pburkhalter.navitv.host

import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Test

class TickerTest {
    @Test
    fun comingToTheFrontRedrawsClocksAtOnceButNotTheHour() {
        // android.jar's stub View posts nothing: every tick here is the one start() runs at once.
        val ticker = Ticker(View(null))
        var clocks = 0
        var hours = 0
        ticker.listen { clocks++ }
        ticker.onHour = { hours++ }
        ticker.start()
        ticker.stop()
        ticker.start()
        ticker.stop()
        // The clocks show the time at once; the hour's work (Start's greeting) waits for a real change of the hour.
        assertEquals(2, clocks)
        assertEquals(0, hours)
    }
}
