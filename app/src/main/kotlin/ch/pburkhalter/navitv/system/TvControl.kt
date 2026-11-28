package ch.pburkhalter.navitv.system

import android.content.Context
import android.os.SystemClock
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.TvRemote
import ch.pburkhalter.navitv.core.TvState
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.plugins.PluginRegistry
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * The TV's power, volume and state for the control API (docs/api.md → TV): the chosen TV plugin's local API first
 * ([TvRemote]: Samsung IP Control), HDMI-CEC from the box to switch it on where that fails (One Touch Play wakes the
 * TV and puts it on the box). Off is the TV only, unless config `tv.powerOffBox` also sends the box to standby.
 * Blocking; never on the main thread.
 */
object TvControl {
    private const val TAG = "NaviTv"

    /** It cannot be done with what is set up (no TV plugin, a plugin without that call): the API answers 409. */
    class Unavailable(msg: String) : Exception(msg)

    private val UNKNOWN = TvState(null, null, null, null)
    @Volatile private var cached: TvState? = null
    @Volatile private var cachedAt = 0L
    private var reading: Future<TvState>? = null

    /** The chosen TV plugin when it is set up, else null. */
    private fun tv(): TvRemote? = PluginRegistry.tv()?.takeIf { it.status().ready }

    private fun needTv(): TvRemote = tv() ?: throw Unavailable("No TV is paired (Einstellungen → Dienste & Zugänge, or the setup wizard's TV step).")

    fun power(ctx: Context, on: Boolean): String {
        try {
            return if (on) powerOn() else powerOff(ctx)
        } finally { cachedAt = 0 }
    }

    private fun powerOn(): String {
        var failed: String? = null
        tv()?.let { t ->
            try { if (t.power(true)) return "The TV is switching on." } catch (e: Exception) { failed = "${t.name}: ${e.message}"; Log.d(TAG, "power on: $failed") }
        }
        // The TV's network may sleep in standby: HDMI-CEC from the box wakes it (and shows the box).
        val cec = PluginRegistry.sources().firstOrNull { it !is TvRemote && it.status().ready && it.sources().any { s -> s.id == BOX } }
        if (cec != null) {
            cec.activate(BOX)
            return "The TV is switching on (HDMI-CEC)."
        }
        failed?.let { throw IOException(it) }
        throw Unavailable("Neither a TV plugin nor HDMI-CEC can switch the TV on.")
    }

    private fun powerOff(ctx: Context): String {
        val box = Config.get(ctx).tvPowerOffBox
        val t = tv()
        if (t == null && !box) needTv()
        if (t != null && !t.power(false)) throw Unavailable("${t.name} cannot switch the TV off.")
        if (box) {
            // The box's standby; with HDMI-CEC it also tells the TV to go to standby.
            BoxShell.run("input keyevent KEYCODE_SLEEP")
            return if (t != null) "The TV and the box go to standby." else "The box goes to standby."
        }
        return "The TV goes to standby."
    }

    fun setVolume(level: Int): String {
        val t = needTv()
        try { if (!t.setVolume(level)) throw Unavailable("${t.name} cannot set the volume.") } finally { cachedAt = 0 }
        return "Volume $level."
    }

    fun stepVolume(delta: Int): String {
        val t = needTv()
        try { if (!t.stepVolume(delta)) throw Unavailable("${t.name} cannot change the volume.") } finally { cachedAt = 0 }
        return "Volume ${if (delta > 0) "+" else ""}$delta."
    }

    fun setMuted(muted: Boolean): String {
        val t = needTv()
        try { if (!t.setMuted(muted)) throw Unavailable("${t.name} cannot mute.") } finally { cachedAt = 0 }
        return if (muted) "Muted." else "Unmuted."
    }

    /**
     * What the TV tells (every field null when unknown or no TV plugin is set up): an answer at most [maxAgeMs] old,
     * else a new read that is waited for at most [waitMs] (one at a time; a TV in standby takes its connect timeout),
     * after which the last answer stands while the read finishes for the next call.
     */
    fun state(maxAgeMs: Long, waitMs: Long): TvState {
        val now = SystemClock.elapsedRealtime()
        cached?.takeIf { maxAgeMs > 0 && now - cachedAt <= maxAgeMs }?.let { return it }
        val f = synchronized(this) {
            reading?.takeIf { !it.isDone } ?: Bg.flows.submit(Callable { read() }).also { reading = it }
        }
        return try { f.get(waitMs, TimeUnit.MILLISECONDS) } catch (e: TimeoutException) { cached ?: UNKNOWN } catch (e: Exception) { cached ?: UNKNOWN }
    }

    private fun read(): TvState {
        val t = tv()
        val s = if (t == null) UNKNOWN else try { t.state() ?: UNKNOWN } catch (e: Exception) {
            Log.d(TAG, "state: ${e.message}")
            UNKNOWN
        }
        cached = s
        cachedAt = SystemClock.elapsedRealtime()
        return s
    }

    /** The source id of the box (HDMI-CEC's One Touch Play). */
    private const val BOX = "box"
}
