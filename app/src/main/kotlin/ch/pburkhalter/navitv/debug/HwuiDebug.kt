package ch.pburkhalter.navitv.debug

import android.content.Context
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.system.BoxShell
import java.io.IOException

/**
 * HWUI's overdraw view (Einstellungen → System → Entwicklung → Überzeichnung, config `debug.overdraw`): every pixel
 * tinted by how often a frame draws it (`debug.hwui.overdraw` = `show`). An app cannot set system properties, so
 * Navi's box shell does: setprop, then the poke the developer options send so that running apps reload their debug
 * properties (no restart). The property is global (every app) and not persistent: re-applied when Navi starts with it
 * on, cleared when switched off.
 *
 * HWUI's `debug.hwui.show_dirty_regions` is not offered: it shows nothing without EGL partial updates (the emulator);
 * Navi draws its own redrawn areas instead ([DirtyRegions]).
 */
object HwuiDebug {
    private const val TAG = "NaviDebug"
    private const val OVERDRAW = "debug.hwui.overdraw"
    /** ActivityManager's SYSPROPS_TRANSACTION ('_SPR'): every running process reloads its system properties. */
    private const val SYSPROPS_TRANSACTION = 1599295570

    /** Main thread: [init] ran; the state last handed to the shell (off = untouched, as after a reboot; null = unknown). */
    private var started = false
    private var applied: Boolean? = false
    /** Serialises the shell commands (Bg.flows has several threads): the last one applies the newest config. */
    private val shellLock = Any()

    /** Once per process (Navi's start): applies the config and follows its changes (settings, API, adb). */
    fun init(ctx: Context) {
        if (started) return
        started = true
        val app = ctx.applicationContext
        sync(app)
        Config.get(app).onChange(this) { sync(app) }
    }

    /** The box shell is set up and reachable: only then can the property be set (the settings row says so). */
    val available: Boolean get() = BoxShell.ready

    private fun sync(app: Context) {
        val cfg = Config.get(app)
        val want = cfg.debugOverdraw
        if (want == applied) return
        applied = want
        Bg.flows.execute {
            synchronized(shellLock) {
                // Without the allowed key a shell command would ask "Debugging zulassen?" on the TV: never from here.
                if (!cfg.shellAuthorized) {
                    Log.i(TAG, "overdraw needs the box shell")
                    return@execute
                }
                // The newest config, not the one that queued this command (a later toggle may be waiting behind it).
                val on = cfg.debugOverdraw
                try {
                    BoxShell.run("setprop $OVERDRAW ${if (on) "show" else "false"}; service call activity $SYSPROPS_TRANSACTION")
                    Log.i(TAG, "overdraw ${if (on) "on" else "off"}")
                } catch (e: IOException) {
                    Log.w(TAG, "overdraw not applied: ${e.message}")
                    Bg.main.post { applied = null } // the next change tries again
                }
            }
        }
    }
}
