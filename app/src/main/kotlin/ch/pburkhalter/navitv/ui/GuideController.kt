package ch.pburkhalter.navitv.ui

import android.graphics.Bitmap
import ch.pburkhalter.navitv.content.LiveTvRepo
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.TvChannel
import ch.pburkhalter.navitv.core.TvProgram
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.util.Idle

/**
 * Drives Ansehen's programme guide while it shows: the lineup and its logos (read at every [start], so a plugin that
 * became ready meanwhile shows at once), the guide's window (from half an hour before now, more hours as the focus moves
 * right, at most [HOURS]), and a minute tick so the guide follows the clock. The data comes from [LiveTvRepo]
 * (asked at most every 5 minutes); an answer already shown is not handed on again. [Idle] without a key nothing is
 * asked or redrawn; the next key resumes. Main thread; the views only draw.
 */
class GuideController(private val logoW: Int, private val logoH: Int, private val listener: Listener) {
    interface Listener {
        /** The lineup changed: the views are built for [list]. */
        fun onChannels(list: List<TvChannel>) {}
        fun onLogo(id: String, b: Bitmap) {}
        /** The guide's broadcasts from [from] to [to]; [max] the end it may reach. */
        fun onGuide(from: Long, to: Long, max: Long, programs: Map<String, List<TvProgram>>) {}
        /** Every minute while shown (not while idle): the now line, the running broadcasts. */
        fun onMinute() {}
    }

    var channels: List<TvChannel> = emptyList()
        private set
    private var channelsKey = ""
    private var start = 0L
    private var end = 0L
    private var running = false
    /** The answer the view shows (the cache hands the same one out until it runs out). */
    private var shown: Any? = null

    /** The view shows: the lineup (logos when it changed), the guide's window, then the data. False without live TV. */
    fun start(): Boolean {
        val list = LiveTvRepo.channels()
        val k = list.joinToString(",") { "${it.number}:${it.id}:${it.name}" }
        if (k != channelsKey) {
            channelsKey = k
            channels = list
            shown = null
            listener.onChannels(list)
            for (c in list) LiveTvRepo.logo(c)?.let { url ->
                Images.load(url, logoW, logoH, fit = true) { b -> if (b != null && channels === list) listener.onLogo(c.id, b) }
            }
        }
        if (list.isEmpty()) return false
        // The guide starts half an hour before now; after a while away it starts over at the current time.
        val now = System.currentTimeMillis()
        if (start == 0L || now - start > 90 * 60_000L) {
            start = GuideView.floorHalf(now) - 30 * 60_000L
            end = now + 3 * GuideView.HOUR
            shown = null
        }
        running = true
        Bg.main.removeCallbacks(tick)
        tick.run()
        return true
    }

    fun stop() {
        running = false
        Bg.main.removeCallbacks(tick)
        Idle.cancel(this)
    }

    /** The guide's focus reached [to]: the hours up to there (at most [HOURS] from its start). */
    fun more(to: Long) {
        if (to <= end) return
        end = to
        if (running) ask()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            // Ten minutes without a key: resting (no redraw, no request) until the next key.
            if (Idle.isIdle()) { Idle.onWake(this@GuideController) { if (running) run() }; return }
            listener.onMinute()
            ask()
            Bg.main.postDelayed(this, 60_000)
        }
    }

    private fun ask() {
        val list = channels.takeIf { it.isNotEmpty() } ?: return
        val from = start
        val to = minOf(end, start + HOURS * GuideView.HOUR)
        LiveTvRepo.guide(list, from, to) { g ->
            if (channels !== list) return@guide
            // Failed before anything showed: the rows say there is no information instead of loading for good (the next
            // minute asks again); a guide already shown stays.
            if (g == null) { if (shown == null) listener.onGuide(from, to, from + HOURS * GuideView.HOUR, emptyMap()); return@guide }
            if (g === shown) return@guide
            shown = g
            listener.onGuide(from, to, from + HOURS * GuideView.HOUR, g)
        }
    }

    companion object {
        /** The programme guide keeps at most this many hours from half an hour before now. */
        const val HOURS = 6L
    }
}
