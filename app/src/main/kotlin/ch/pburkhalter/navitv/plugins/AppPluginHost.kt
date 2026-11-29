package ch.pburkhalter.navitv.plugins

import android.content.Context
import android.content.Intent
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.PluginHost
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Secrets
import org.json.JSONObject

/**
 * The launcher's side of the plugin contract ([PluginHost]): a plugin's config section and secrets, the box shell, the
 * phone page's addresses, an app started in the background and Navi back in front, the TV on the box. What it needs of
 * the rest of the launcher comes in as functions, wired once at process start ([ch.pburkhalter.navitv.NaviApp]), so
 * `plugins/` depends on neither the API, the activity nor the system helpers.
 */
class AppPluginHost(
    override val context: Context,
    private val cfg: Config,
    /** The phone page's base address (`https://<box>:<port>`). */
    private val baseUrlOf: () -> String,
    /** The phone page at a plugin's section. */
    private val phoneUrlOf: (pluginId: String) -> String,
    /** An intent that brings Navi to the front. */
    private val navi: () -> Intent,
    /** Puts the TV on the box (throws when it cannot). */
    private val tvToBox: () -> Unit,
    private val shellReadyOf: () -> Boolean,
    private val runShell: (command: String, authWaitMs: Int) -> String,
) : PluginHost {
    override fun settings(pluginId: String): JSONObject = cfg.plugin(pluginId)
    override fun save() = cfg.save()
    override fun editSettings(pluginId: String, block: (JSONObject) -> Unit) {
        synchronized(cfg.lock) { block(cfg.plugin(pluginId)) }
        cfg.save()
    }
    override fun secret(name: String) = Secrets.get(context, name)
    override fun setSecret(name: String, value: String?) = Secrets.set(context, name, value)
    override val shellReady: Boolean get() = shellReadyOf()
    override fun shell(command: String, authWaitMs: Int) = runShell(command, authWaitMs)
    override val baseUrl: String get() = baseUrlOf()
    override fun phoneSetupUrl(pluginId: String) = phoneUrlOf(pluginId)

    private val back = Runnable {
        context.startActivity(navi().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    override fun launchInBackground(pkg: String, returnAfterMs: Long) {
        val launch = context.packageManager.getLeanbackLaunchIntentForPackage(pkg)
            ?: context.packageManager.getLaunchIntentForPackage(pkg) ?: return
        context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        Bg.main.removeCallbacks(back)
        if (returnAfterMs > 0) Bg.main.postDelayed(back, returnAfterMs)
    }

    override fun returnToNavi() {
        Bg.main.removeCallbacks(back)
        Bg.main.post(back)
    }

    override fun showBox(): Boolean = try {
        tvToBox()
        true
    } catch (e: Exception) { Log.d(TAG, "show box: ${e.message}"); false }

    /** The media library's active account (I1's profiles); never the demo's. */
    override val libraryAccount: String
        get() = PluginRegistry.realMedia()?.account.orEmpty()

    override fun approveLibraryLogin(code: String): Boolean =
        try { PluginRegistry.realMedia()?.approveLogin(code) == true } catch (e: Exception) { Log.w(TAG, "approve login: ${e.message}"); false }

    private companion object {
        const val TAG = "NaviPlugins"
    }
}
