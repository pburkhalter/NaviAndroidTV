package ch.pburkhalter.navitv.system

import android.content.Context
import android.util.Log
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.core.net.Errors
import ch.pburkhalter.navitv.data.Config
import java.io.File
import java.io.IOException

/**
 * Shell rights on the box itself, through its own adbd (127.0.0.1:5555) with Navi's key. Needed for the few things
 * Android reserves for shell: HDMI-CEC One Touch Play and granting WRITE_SECURE_SETTINGS (Menu-key service).
 * The user allows the key once on the TV; the flag is kept in config `box.shellAuthorized`.
 */
object BoxShell {
    private const val TAG = "NaviShell"
    private lateinit var app: Context
    /** Made at its first command (a worker: [run] blocks): its key directory is not even looked at on the main thread. */
    private val adb: LocalAdb by lazy { LocalAdb(File(app.filesDir, "adb"), port = Config.get(app).adbPort) }

    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        probeSoon()
    }

    /** The Play build has no box shell (docs/release/play-store.md → Policy): never probed, never ready. */
    private val play get() = ch.pburkhalter.navitv.BuildConfig.PLAY

    /**
     * Authorized once and the box's adbd is listening. Network debugging is off again after a reboot of some boxes
     * (the Swisscom box): then CEC and the other shell features are unavailable until it is switched on again.
     */
    val ready: Boolean get() {
        if (play) return false
        probeSoon()
        return listening && Config.get(app).shellAuthorized
    }

    @Volatile private var listening = false // until the first probe (status must not claim "ready" blindly)
    @Volatile private var probedAt = 0L

    private fun probeSoon() {
        if (play) return
        val now = System.currentTimeMillis()
        if (now - probedAt < 30_000) return
        probedAt = now
        ch.pburkhalter.navitv.core.Bg.io.execute {
            listening = try {
                java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", Config.get(app).adbPort), 500) }
                true
            } catch (e: IOException) { false }
        }
    }

    private fun setReady(v: Boolean) { Config.get(app).shellAuthorized = v }

    /** Blocking. */
    fun run(command: String, authWaitMs: Int = 4000): String = shell { adb.shell(command, authWaitMs) }

    /**
     * Blocking: [command] with [length] bytes of [stdin] as its input ([LocalAdb.exec]; the self-update hands its APK to
     * the shell this way).
     */
    fun exec(command: String, stdin: java.io.InputStream, length: Long, authWaitMs: Int = 4000): String =
        shell { adb.exec(command, stdin, length, authWaitMs) }

    private fun shell(call: () -> String): String {
        if (play) throw IOException(t("box.shell_unavailable", t("box.debugging_off")))
        return try {
            call().also { setReady(true) }
        } catch (e: IOException) {
            Log.w(TAG, "shell failed: ${e.message}")
            if (e is java.net.ConnectException) listening = false // debugging off (e.g. after a reboot), not a lost authorization
            // Only a refused key ends the authorization; a slow command (a timeout) must not switch the shell off for good.
            else if (e is AdbAuthException) setReady(false)
            // Shown in the setup panel, in the person's words.
            val why = when (e) {
                is AdbAuthException -> t("box.not_allowed")
                is java.net.ConnectException -> t("box.debugging_off")
                else -> Errors.text(e)
            }
            throw IOException(t("box.shell_unavailable", why))
        }
    }
}
