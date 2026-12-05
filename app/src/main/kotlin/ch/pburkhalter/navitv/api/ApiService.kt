package ch.pburkhalter.navitv.api

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Secrets
import ch.pburkhalter.navitv.plugins.PluginRegistry

/**
 * Foreground service hosting the local API. Side effect, on purpose: the launcher process stays resident, so the
 * Menu key is always a warm start.
 */
class ApiService : Service() {
    @Volatile private var server: HttpServer? = null

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Navi API", NotificationManager.IMPORTANCE_MIN))
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_auto_awesome)
            .setContentTitle("Navi")
            .setContentText(t("api.notification"))
            .setOngoing(true)
            .build()
        startForeground(1, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        // Keeps the Menu-key service enabled even if the Swisscom app clears all accessibility services (not in the
        // Play build, which has neither: docs/release/play-store.md).
        if (!ch.pburkhalter.navitv.BuildConfig.PLAY) {
            ch.pburkhalter.navitv.keys.KeyGuardian.start(this)
            ch.pburkhalter.navitv.system.SystemSettings.watchDebugging(this)
        }
        // The box wakes up (TV and box switched on): Navi to the front.
        registerReceiver(wake, android.content.IntentFilter(Intent.ACTION_SCREEN_ON))
        val cfg = Config.get(this)
        // `api.enabled` (adb only) is the whole server; it runs whatever `api.rest` / `api.mcp` say: the phone page needs
        // it, and the switches apply per request (ApiSwitch), at once.
        if (cfg.apiEnabled) {
            // Made at the first request, on the server's threads (MCP's tool tables, not on the main thread).
            val app = applicationContext
            // An admin token kept as itself (before 2026-11-28) is kept as its hash from now on.
            Bg.cpu.execute {
                val admin = Secrets.get(app, "api")
                if (admin.isNotEmpty() && !Access.isHashed(admin)) try { Secrets.set(app, "api", Access.adminStored(admin)) } catch (e: java.io.IOException) {
                    Log.w(HttpServer.TAG, "admin token not rehashed: ${e.message}")
                }
            }
            val api by lazy { Api(app) }
            // The TLS context is made on the server's own thread: the first start creates the key in the keystore (≈ 1 s).
            server = HttpServer(cfg.apiPort, { java.io.File(filesDir, "uploads") }, { if (cfg.apiTls) ServerTls.serverContext() else null },
                { api.uploadRefusal(it) }, { api.handle(it) }).also { it.start() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    private val wake = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            // After standby „Wer sieht gerade fern?“ asks again (I1), when Navi is next in front.
            ch.pburkhalter.navitv.content.Profiles.askDue = true
            PowerOn.bringNavi(c, "wake")
        }
    }

    override fun onDestroy() {
        try { unregisterReceiver(wake) } catch (_: Exception) {}
        server?.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "navi_api"

        fun start(ctx: Context) {
            try {
                ctx.startForegroundService(Intent(ctx, ApiService::class.java))
            } catch (e: Exception) {
                Log.w(HttpServer.TAG, "cannot start API service: ${e.message}")
            }
        }
    }
}

/** Starts the API after boot and after an update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ApiService.start(context)
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && !ch.pburkhalter.navitv.BuildConfig.PLAY) {
            ch.pburkhalter.navitv.system.SystemSettings.keepDebugging(context)
            PowerOn.bringNavi(context, "boot")
        }
    }
}

/**
 * Navi on screen after the box booted or woke up (`power.showNavi`). The vendor home (Swisscom app) starts on its own at
 * the same moment, so Navi comes a little later and once more if it was covered. Starting an activity from the
 * background needs the overlay permission (granted in the setup wizard).
 */
object PowerOn {
    fun bringNavi(ctx: Context, why: String) {
        val app = ctx.applicationContext
        // The Play build has no overlay permission, so no start from the background (and no such setting).
        if (ch.pburkhalter.navitv.BuildConfig.PLAY || !Config.get(app).showOnPower) return
        if (!android.provider.Settings.canDrawOverlays(app)) { Log.i(HttpServer.TAG, "power on ($why): no overlay permission, Navi stays in the background"); return }
        val first = if (why == "boot") 6000L else 1200L
        for (delay in listOf(first, first + 5000L)) Bg.main.postDelayed({
            if (ch.pburkhalter.navitv.MainActivity.live?.isVisible == true) return@postDelayed
            Log.i(HttpServer.TAG, "power on ($why): Navi to the front")
            try {
                app.startActivity(Intent(app, ch.pburkhalter.navitv.MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT).putExtra("power", why))
            } catch (e: Exception) { Log.w(HttpServer.TAG, "power on: ${e.message}") }
        }, delay)
    }
}

/**
 * Provisioning from adb only (the receiver requires the DUMP permission, which only shell/system hold):
 *   adb shell am broadcast -a ch.pburkhalter.navitv.ADMIN -n ch.pburkhalter.navitv/.api.AdminReceiver \
 *       --es secret api --es value <token>
 *   adb shell am broadcast … --es config '{"api":{"allow":["192.168.1.20"]}}'
 *   adb shell am broadcast … --es export homeassistant.token,psn.npsso   (plugin secrets as the result's JSON data)
 * Values never appear in logs.
 */
class AdminReceiver : BroadcastReceiver() {
    /**
     * The files are written durably on a worker ([Bg.cpu]), never on the main thread (onReceive runs there); the
     * broadcast stays open until they are, so a script that stops Navi right after `am broadcast` loses nothing.
     */
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        val app = context.applicationContext
        Bg.cpu.execute {
            var ok = true
            var data: String? = null
            try {
                val secret = intent.getStringExtra("secret")
                if (secret != null) {
                    if (!PluginRegistry.secretAllowed(secret)) { ok = false; Log.w(HttpServer.TAG, "unknown secret '$secret' (not stored)") }
                    else try {
                        // The admin token is kept as its hash only (Access.adminStored).
                        val value = intent.getStringExtra("value").orEmpty()
                        Secrets.set(app, secret, if (secret == "api") Access.adminStored(value) else value)
                        Log.i(HttpServer.TAG, "secret '$secret' updated via adb")
                    } catch (e: java.io.IOException) { ok = false; Log.w(HttpServer.TAG, "secret '$secret' not stored: ${e.message}") }
                }
                intent.getStringExtra("config")?.let {
                    try {
                        // Written at once: scripts stop Navi right after this.
                        Config.get(app).run { patch(org.json.JSONObject(it)); flush() }
                        Log.i(HttpServer.TAG, "config patched via adb")
                    } catch (e: Exception) {
                        ok = false
                        Log.w(HttpServer.TAG, "bad config patch: ${e.message}")
                    }
                }
                // `--es client "<name>"`: issue a paired-client token (shown in Settings → Access) and return it as the
                // broadcast's result data, for provisioning a client straight into its secret store without printing it.
                intent.getStringExtra("client")?.let { name ->
                    try {
                        data = Pairing.issue(app, name)
                        Log.i(HttpServer.TAG, "client token issued via adb")
                    } catch (e: java.io.IOException) { ok = false; Log.w(HttpServer.TAG, "client token not stored: ${e.message}") }
                }
                // `--es export "<name>,…"`: plugin secrets (never the admin token) as one JSON object in the broadcast's result
                // data, so a script can hand them to another Navi (the Tizen app's PUT /api/v1/secrets) without printing them.
                // Unknown or empty names are left out. adb only, like everything here (DUMP permission).
                intent.getStringExtra("export")?.let { names ->
                    val out = org.json.JSONObject()
                    names.split(',').map { it.trim() }
                        .filter { it != "api" && PluginRegistry.secretAllowed(it) }
                        .forEach { n -> Secrets.get(app, n).takeIf { it.isNotEmpty() }?.let { out.put(n, it) } }
                    data = out.toString()
                    Log.i(HttpServer.TAG, "${out.length()} secret(s) exported via adb")
                }
            } finally {
                result.setResult(if (ok) 1 else 0, data, null)
                result.finish()
            }
        }
    }
}
