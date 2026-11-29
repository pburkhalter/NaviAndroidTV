package ch.pburkhalter.navitv.player

import android.view.View
import ch.pburkhalter.navitv.core.t

/**
 * „Schaust du noch?“ (owner 2026-11-29, G2): Navi does not play into an empty room. An episode during which no key was
 * pressed counts; at the next episode's offer of the [episodes]-th such episode in a row ([atOffer]) the card asks
 * instead of the next-episode card. Two hours without a key ask too (films as well). The card counts a minute down
 * („Hält in 0:45 an“) and then pauses; „Weiter“ goes on, „Stopp“ ends playback. Any key starts both counts anew.
 * Main thread; nothing runs while it is off ([episodes] 0).
 */
internal class StillWatching(
    private val ui: PlayerOverlay,
    private val timers: Timers,
    /** Episodes in a row without a key before it asks (`watch.stillWatching`, 0 = off). */
    private val episodes: () -> Int,
    private val host: Host,
) {
    interface Host {
        /** The card comes: the menu and the chrome go. */
        fun stillShows()
        fun stillPause()
        fun stillContinue(ended: Boolean)
        fun stillStop()
        /** Playing now (not paused, not between streams). */
        val stillPlaying: Boolean
    }

    /** The card shows. */
    var shown = false
        private set
    /** The stream ended while the card showed: „Weiter“ starts the next episode. */
    var ended = false
        private set
    private var quiet = 0
    private var keyed = false
    private var left = 0
    private val idleRun = Runnable { idle() }
    private val tickRun = Runnable { tick() }

    init {
        ui.still.go.onClick = { answer(true) }
        ui.still.stop.onClick = { answer(false) }
    }

    /** A key: both counts start anew (the card's own keys too). */
    fun key() {
        keyed = true
        quiet = 0
        armIdle()
    }

    /** Playback starts (the first item): the two hours count from here. */
    fun start() = armIdle()

    /** Another item begins: its own keys count. */
    fun newItem() {
        keyed = false
        ended = false
    }

    /** At the next episode's offer: true when the card asks instead (the next-episode card waits). */
    fun atOffer(next: String): Boolean {
        val n = episodes()
        if (n <= 0) return false
        quiet = if (keyed) 0 else quiet + 1
        if (quiet < n) return false
        show(t("player.still.episodes", quiet, next))
        return true
    }

    /** The stream ended while the card shows. */
    fun streamEnded() { ended = true }

    /** Back on the card: „Weiter“. */
    fun back() = answer(true)

    /** Another item starts (by a key): the card goes without an answer. */
    fun dismiss() {
        if (shown) hide()
    }

    private fun armIdle() {
        timers.cancel(idleRun)
        if (episodes() > 0) timers.postDelayed(idleRun, IDLE_MS)
    }

    private fun idle() {
        if (shown) return
        if (!host.stillPlaying) { armIdle(); return }
        show(t("player.still.hours"))
    }

    private fun show(line: String) {
        host.stillShows()
        shown = true
        ui.still.message.text = line
        left = COUNTDOWN_S
        ui.still.left.text = t("player.still.in", clock(left))
        ui.still.left.visibility = View.VISIBLE
        ui.still.visibility = View.VISIBLE
        ui.still.go.requestFocus()
        timers.cancel(tickRun)
        timers.postDelayed(tickRun, 1000)
    }

    private fun hide() {
        shown = false
        timers.cancel(tickRun)
        ui.still.visibility = View.GONE
    }

    private fun tick() {
        if (!shown) return
        left--
        if (left > 0) {
            ui.still.left.text = t("player.still.in", clock(left))
            timers.postDelayed(tickRun, 1000)
            return
        }
        ui.still.left.visibility = View.INVISIBLE
        host.stillPause()
    }

    private fun answer(go: Boolean) {
        if (!shown) return
        val wasEnded = ended
        hide()
        quiet = 0
        ended = false
        armIdle()
        if (go) host.stillContinue(wasEnded) else host.stillStop()
    }

    companion object {
        /** Two hours without a key. */
        const val IDLE_MS = 2 * 3600_000L
        /** The card's countdown before it pauses. */
        const val COUNTDOWN_S = 60

        /** „0:45“. */
        fun clock(s: Int): String = "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }
}
