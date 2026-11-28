package ch.pburkhalter.navitv.system

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import ch.pburkhalter.navitv.core.Bg

/**
 * Navi as the real home screen on boxes that allow it. The HOME intent filter lives on a disabled activity-alias
 * (.HomeAlias), so on the Swisscom/Wingo box nothing changes (its home app declares priority 2 and Android 12 picks
 * the highest priority before any preferred activity; Navi's Menu key goes through KeyService there). On other
 * Android TV boxes the wizard enables the alias and Android asks which home app to use.
 */
object HomeApp {
    /** Vendors whose home app always wins (Navi then takes the Menu/Home key through KeyService instead). */
    private val LOCKED_HOMES = setOf("com.swisscom.aot.ui")

    private fun alias(ctx: Context) = ComponentName(ctx.packageName, ctx.packageName + ".HomeAlias")

    // Asked of the package manager once (binder calls; [warm] does it on a worker), then kept: the vendor's home app is
    // part of the box, and the alias changes only through [offer] and [withdraw].
    @Volatile private var locked: Boolean? = null
    @Volatile private var aliasOn: Boolean? = null

    /** Asks the package manager on a worker, so the settings and the wizard find the answers on the main thread. */
    fun warm(ctx: Context) {
        val app = ctx.applicationContext
        Bg.cpu.execute { lockedByVendor(app); enabled(app) }
    }

    fun lockedByVendor(ctx: Context): Boolean = locked ?: LOCKED_HOMES.any { installed(ctx, it) }.also { locked = it }

    fun enabled(ctx: Context): Boolean = aliasOn
        ?: (ctx.packageManager.getComponentEnabledSetting(alias(ctx)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED).also { aliasOn = it }

    /** Is Navi the home app Android uses right now? */
    fun isDefault(ctx: Context): Boolean {
        val r = ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
        return r?.activityInfo?.packageName == ctx.packageName
    }

    /** Offers Navi as home: enables the alias, then lets Android ask (chooser) or opens the home settings. */
    fun offer(ctx: Context) {
        ctx.packageManager.setComponentEnabledSetting(alias(ctx), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        aliasOn = true
        val settings = Intent(android.provider.Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (settings.resolveActivity(ctx.packageManager) != null) ctx.startActivity(settings)
        else ctx.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun withdraw(ctx: Context) {
        ctx.packageManager.setComponentEnabledSetting(alias(ctx), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        aliasOn = false
    }

    private fun installed(ctx: Context, pkg: String) = try { ctx.packageManager.getPackageInfo(pkg, 0); true } catch (e: Exception) { false }
}
