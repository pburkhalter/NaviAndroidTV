package ch.pburkhalter.navitv.keys

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.provider.Settings
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.system.BoxShell
import java.io.IOException

/**
 * Keeps the Menu-key service enabled. Runs in the API foreground service: watches the secure accessibility
 * settings and puts [KeyService] back at once when someone (the Swisscom app) clears them. Needs
 * WRITE_SECURE_SETTINGS, granted once through the box shell.
 */
object KeyGuardian {
    private const val TAG = "NaviKeys"
    const val BUTTON_MAPPER = "flar2.homebutton"
    @Volatile private var observer: ContentObserver? = null

    private fun component(ctx: Context) = ComponentName(ctx, KeyService::class.java).flattenToString()

    fun canWrite(ctx: Context) = !ch.pburkhalter.navitv.BuildConfig.PLAY && ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun wanted(ctx: Context) = Config.get(ctx).menuKey

    private fun enabledList(ctx: Context): MutableList<String> =
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').filter { it.isNotBlank() }.toMutableList()

    fun isEnabled(ctx: Context): Boolean =
        component(ctx) in enabledList(ctx) && Settings.Secure.getInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1

    /** Another app (e.g. Button Mapper) has an enabled accessibility service. */
    fun otherEnabled(ctx: Context, pkg: String) = enabledList(ctx).any { it.startsWith("$pkg/") }

    /** Puts our service into the enabled list (keeps the others). */
    fun ensure(ctx: Context): Boolean {
        if (!wanted(ctx) || !canWrite(ctx)) return false
        if (isEnabled(ctx)) return true
        val list = enabledList(ctx)
        if (component(ctx) !in list) list += component(ctx)
        Settings.Secure.putString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list.joinToString(":"))
        Settings.Secure.putInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        Log.i(TAG, "key service re-enabled")
        return true
    }

    fun removePackage(ctx: Context, pkg: String) {
        if (!canWrite(ctx)) return
        val list = enabledList(ctx).filterNot { it.startsWith("$pkg/") }
        Settings.Secure.putString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list.joinToString(":"))
    }

    /** Start watching (API service). The settings are read and written on a worker (binder calls), never on the main thread. */
    fun start(ctx: Context) {
        val app = ctx.applicationContext
        val o = synchronized(this) {
            if (observer != null) return
            object : ContentObserver(Bg.main) {
                override fun onChange(selfChange: Boolean) { Bg.cpu.execute { ensure(app) } }
            }.also { observer = it }
        }
        Bg.cpu.execute {
            app.contentResolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, o)
            app.contentResolver.registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.ACCESSIBILITY_ENABLED), false, o)
            ensure(app)
        }
    }

    /**
     * The setup wizard's remote step (a worker, blocking): Navi's key service on, the box's permission asked just in time
     * (through the box shell, which asks „Debugging zulassen?“ on the TV the first time; [onAsk] says so first) when
     * WRITE_SECURE_SETTINGS is not granted yet; Button Mapper's service goes (both would take the Menu key). Throws an
     * IOException in the person's words when it cannot.
     */
    fun enableBlocking(ctx: Context, onAsk: () -> Unit = {}) {
        val app = ctx.applicationContext
        if (!canWrite(app)) {
            onAsk()
            if (BoxShell.run("echo ok", 90_000).trim() != "ok") throw IOException(t("keys.permission_missing"))
            BoxShell.run("pm grant ${app.packageName} android.permission.WRITE_SECURE_SETTINGS")
            if (!canWrite(app)) throw IOException(t("keys.permission_missing"))
        }
        Bg.onMain { Config.get(app).menuKey = true }
        ensure(app)
        start(app)
        if (otherEnabled(app, BUTTON_MAPPER)) removePackage(app, BUTTON_MAPPER)
    }
}
