package ch.pburkhalter.navitv.keys

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import ch.pburkhalter.navitv.MainActivity
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.data.AppRef
import ch.pburkhalter.navitv.data.Apps
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.host.UserActions

/**
 * Replaces Button Mapper: an accessibility service that filters key events and takes the remote's Menu key
 * (KEYCODE_HOME on the Wingo remote). Both down and up are consumed, so neither Android's home handling nor the
 * Swisscom app ever sees the key (the Swisscom app turns off all accessibility services when it sees a raw HOME on
 * its home screen). [KeyGuardian] turns the service back on if it gets disabled anyway.
 */
class KeyService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var held: KeyRule? = null
    private var longFired = false
    private val longPress = Runnable {
        val r = held ?: return@Runnable
        longFired = true
        perform(r.long)
    }
    // A short press waits DOUBLE_MS for a second one when the key has a double-press action.
    private var pendingShort: KeyRule? = null
    private val shortLater = Runnable { pendingShort?.let { perform(it.short) }; pendingShort = null }

    /**
     * Whether the box has a live TV app ([liveTv]: package manager calls), as asked on a worker: a key press reads the
     * last answer and asks again for the next one, so it never waits for the package manager.
     */
    @Volatile private var liveKnown: Boolean? = null

    private fun hasLive(): Boolean {
        val app = applicationContext
        Bg.cpu.execute { liveKnown = liveTv(app) != null }
        return liveKnown ?: true
    }

    override fun onServiceConnected() {
        live = true
        Log.i(TAG, "key service connected")
        val app = applicationContext
        Bg.cpu.execute { liveKnown = liveTv(app) != null }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        live = false
        return super.onUnbind(intent)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        // The wizard listens (its remote step): every key but the D-pad, OK, Back and volume goes there, nothing runs.
        capture?.let { c ->
            if (!KeyCapture.passes(event.keyCode)) {
                c(KeyEvent(event))
                return true
            }
        }
        val rule = rules(this).firstOrNull { it.code == event.keyCode } ?: return false
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0) {
                held = rule
                handler.removeCallbacks(longPress)
                if (pendingShort === rule) {
                    // Second press: the double action instead of the short one; its key up is swallowed.
                    handler.removeCallbacks(shortLater)
                    pendingShort = null
                    longFired = true
                    perform(rule.double)
                    return true
                }
                longFired = false
                val hasLong = rule.long != null && (rule.long != "live" || hasLive())
                if (hasLong) handler.postDelayed(longPress, rule.longMs)
                else if (rule.double == null) { longFired = true; perform(rule.short) }
            }
            KeyEvent.ACTION_UP -> {
                handler.removeCallbacks(longPress)
                if (!longFired) {
                    if (rule.double != null) { pendingShort = rule; handler.postDelayed(shortLater, DOUBLE_MS) }
                    else perform(rule.short)
                }
                held = null
            }
        }
        return true
    }

    private fun perform(action: String?) {
        when {
            action == null || action == "none" -> {}
            action == "navi" -> startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            action.startsWith("navi:") -> startActivity(MainActivity.internal(this)
                .putExtra(MainActivity.EXTRA_SCREEN, action.removePrefix("navi:")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            action == "live" -> live()
            action == "system" -> systemMenu(this)?.let { startActivity(it) }
            action == "settings" -> startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            action.startsWith("app:") -> {
                val spec = action.removePrefix("app:")
                Apps.launch(this, AppRef(spec.substringBefore('/'), spec.substringAfter('/', "").ifEmpty { null }))
            }
        }
    }

    /**
     * Live TV: the live TV plugin resumes the last channel (TV on the box first; [UserActions.liveTv], the same rule as
     * the pages' tiles); without one, or when it fails, the TV app as it was left.
     */
    private fun live() {
        if (!UserActions.liveTv({ it.resumeLive() }) { tvApp() }) tvApp()
    }

    private fun tvApp() { liveTv(this)?.let { startActivity(it) } }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    companion object {
        private const val TAG = "NaviKeys"
        @Volatile var live = false
            private set
        /**
         * The setup wizard's key capture (its remote step, main thread): while set, a key the filter sees that
         * [KeyCapture.passes] does not let through comes here (down, repeats and up) instead of its rule, and is consumed.
         * The Menu/Home key reaches Navi only this way.
         */
        @Volatile var capture: ((KeyEvent) -> Unit)? = null

        // Main thread only (key events): the rules of one config generation, so a key press parses nothing.
        private var cache: List<KeyRule> = KeyRules.DEFAULT
        private var cacheGen = -1L
        private var loggedBad: String? = null

        /** Rules from config `keys.map` (default: Menu/HOME short → Navi, long → Live-TV); never throws. */
        fun rules(ctx: Context): List<KeyRule> {
            val cfg = Config.get(ctx)
            val gen = cfg.generation
            if (gen == cacheGen) return cache
            val map = cfg.obj("keys").opt("map")
            val parsed = KeyRules.parse(map)
            if (parsed.errors.isNotEmpty()) {
                // Once per broken map, not per key press.
                val raw = "$map"
                if (raw != loggedBad) { loggedBad = raw; Log.w(TAG, "keys.map: ${parsed.errors.joinToString("; ")} (left out)") }
            }
            cache = parsed.rules
            cacheGen = gen
            return cache
        }

        private const val DOUBLE_MS = 320L

        /**
         * What the Menu/Home key did before Navi: the system home (on the Swisscom box its menu with the settings), started
         * as an intent, never as a raw HOME key (the Swisscom app turns accessibility services off on a raw HOME). Where
         * Navi itself is the home app: Android's settings.
         */
        fun systemMenu(ctx: Context): Intent? {
            val pm = ctx.packageManager
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val other = pm.queryIntentActivities(home, 0).filter { it.activityInfo.packageName != ctx.packageName }
                .maxByOrNull { it.priority }
            return if (other != null) Intent(home).setClassName(other.activityInfo.packageName, other.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            else Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        /** Live TV on this box: the Swisscom/Wingo app, else Android TV's Live Channels; null when there is none. */
        fun liveTv(ctx: Context): android.content.Intent? {
            val pm = ctx.packageManager
            val swisscom = android.content.ComponentName("com.swisscom.aot.ui", "com.swisscom.aot.ui.app.activities.MainActivity")
            try { pm.getActivityInfo(swisscom, 0); return android.content.Intent().setComponent(swisscom).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) } catch (_: Exception) {}
            for (pkg in listOf("com.google.android.tv", "com.android.tv"))
                (pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg))?.let { return it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) }
            return null
        }
    }
}
