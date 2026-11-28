package ch.pburkhalter.navitv.system

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.keys.KeyGuardian

/**
 * Android's own settings from Navi (Einstellungen → Einrichtung): the vendor UI may hide them (the Swisscom box's Menu
 * key now belongs to Navi). With WRITE_SECURE_SETTINGS (granted in the setup wizard) Navi can also switch the developer
 * options and debugging on itself, which the box shell needs and which the Swisscom box turns off after a reboot.
 */
object SystemSettings {
    private const val TAG = "NaviSystem"

    fun openAndroidSettings(ctx: Context) = start(ctx, Intent(Settings.ACTION_SETTINGS))

    /** Switches the developer options and debugging on (when allowed) and opens the developer options. */
    fun openDeveloperOptions(ctx: Context) {
        if (KeyGuardian.canWrite(ctx)) {
            try {
                Settings.Global.putInt(ctx.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1)
                Settings.Global.putInt(ctx.contentResolver, Settings.Global.ADB_ENABLED, 1)
                Log.i(TAG, "developer options and debugging switched on")
            } catch (e: Exception) { Log.w(TAG, "cannot switch developer options on: ${e.message}") }
        }
        if (!start(ctx, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))) openAndroidSettings(ctx)
    }

    /**
     * Debugging back on if Navi's box shell was set up (`box.keepDebugging`, default on). The Swisscom box switches it
     * off after a reboot and also while running (seen 2026-11-22 without a reboot; Android does not log who). Called at
     * boot and by [watchDebugging] whenever the setting changes. Binder calls: a worker, or a receiver's onReceive.
     */
    fun keepDebugging(ctx: Context, why: String = "boot") {
        val cfg = Config.get(ctx)
        if (!cfg.shellAuthorized || !cfg.keepDebugging || !KeyGuardian.canWrite(ctx)) return
        try {
            if (Settings.Global.getInt(ctx.contentResolver, Settings.Global.ADB_ENABLED, 0) == 0) {
                Settings.Global.putInt(ctx.contentResolver, Settings.Global.ADB_ENABLED, 1)
                Log.i(TAG, "debugging was off ($why): switched on again")
            }
        } catch (e: Exception) { Log.w(TAG, "cannot switch debugging on: ${e.message}") }
    }

    private var lastRestore = 0L

    /** Watches the debugging setting while Navi's service runs (like KeyGuardian for the Menu-key service). */
    fun watchDebugging(ctx: Context) {
        val app = ctx.applicationContext
        val observer = object : android.database.ContentObserver(Bg.main) {
            override fun onChange(selfChange: Boolean) {
                // At most once a minute, so Navi never fights a deliberate switch-off in a loop.
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastRestore < 60_000) return
                Bg.main.postDelayed({ lastRestore = android.os.SystemClock.uptimeMillis(); Bg.cpu.execute { keepDebugging(app, "switched off") } }, 2000)
            }
        }
        // Binder calls to the settings provider: on a worker.
        Bg.cpu.execute {
            app.contentResolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ADB_ENABLED), false, observer)
            keepDebugging(app, "service start")
        }
    }

    private fun start(ctx: Context, i: Intent): Boolean = try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (e: Exception) { Log.w(TAG, "cannot open ${i.action}: ${e.message}"); false }
}
