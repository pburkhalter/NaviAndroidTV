package ch.pburkhalter.navitv.system

import android.content.Context
import android.util.Log
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.plugins.PluginRegistry
import java.io.IOException

/**
 * Which source plugin brings what onto the TV. Config: `box.source` (e.g. "samsungtv:HDMI4") and per console
 * `sources[].source` ("<plugin>:<id>"). Falls back to any plugin offering "box" (HDMI-CEC One Touch Play).
 */
object TvRouting {
    private const val TAG = "NaviTv"

    /**
     * Blocking. Puts the box (Navi) on the TV: the TV input API first, then HDMI-CEC. When the TV can tell its
     * current input and it already is the box, nothing is sent (the TV would otherwise show its source banner).
     */
    fun showBox(ctx: Context) {
        val errors = ArrayList<String>()
        PluginRegistry.source(Config.get(ctx).boxSource)?.let { (p, id) ->
            try {
                val cur = try { p.current() } catch (e: Exception) { null }
                if (cur != null && cur.equals(id, ignoreCase = true)) return
                p.activate(id)
                return
            } catch (e: Exception) { errors += "${p.name}: ${e.message}" }
        }
        for (p in PluginRegistry.sources()) {
            if (p.sources().none { it.id == "box" } || !p.status().ready) continue
            try { p.activate("box"); return } catch (e: Exception) { errors += "${p.name}: ${e.message}" }
        }
        throw IOException(errors.joinToString("; ").ifEmpty { "No plugin can switch the TV to the box." })
    }

    /** Like [showBox], but quiet (Menu key, API open). */
    fun showBoxQuietly(ctx: Context) {
        try { showBox(ctx) } catch (e: Exception) { Log.d(TAG, "show box: ${e.message}") }
    }

    /**
     * Blocking. Detects which input of the TV is showing right now, as a source ref ("samsungtv:HDMI2"), using any
     * source plugin that can read it.
     */
    fun currentRef(): String? {
        for (p in PluginRegistry.sources()) {
            val cur = try { p.current() } catch (e: Exception) { null } ?: continue
            return "${p.id}:$cur"
        }
        return null
    }
}
