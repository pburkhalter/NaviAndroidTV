package ch.pburkhalter.navitv.plugin.spotify

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.util.Log
import ch.pburkhalter.navitv.core.Bg

/**
 * Navi itself as the Spotify player (owner 2026-11-25: „Navi direkt der Audioplayer, Spotify eines der Backends“):
 * Spotify's Web Playback SDK in a hidden system WebView registers the Connect device „Navi“; the audio plays in Navi's
 * player process, no Spotify app. The SDK needs Widevine (EME), so only a full engine qualifies: the system WebView is
 * already on the box (nothing added to the APK). Measured on the box: ready ≈ 4 s after [start], ≈ 87 MB PSS in all
 * (the Spotify app: 143 MB), ≈ 28 % of one core while it plays.
 *
 * The WebView runs in its own process ([WebPlayerService], `:spotify`): created there, Chromium's start never blocks
 * Navi's UI thread (it made the Musik page lag), and ending the process gives all its memory back. This is Navi's
 * side: it binds while the player should run, hands the SDK its tokens and keeps the state. It starts when the Musik
 * page opens or something plays ([SpotifyPlugin]) and ends [IDLE_STOP_MS] after the last playback.
 */
internal class WebPlayer(private val context: Context, private val token: () -> String) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile var state = "off"
        private set
    @Volatile var deviceId: String? = null
        private set
    private val events = ArrayDeque<String>()
    private var service: Messenger? = null
    private var bound = false
    /** Ends the player [IDLE_STOP_MS] after the last playback; while it plays, it looks again after as long. */
    private val idleStop: Runnable = object : Runnable {
        override fun run() { if (state != "playing") stop() else main.postDelayed(this, IDLE_STOP_MS) }
    }

    private val inbox = Messenger(Handler(Looper.getMainLooper()) { m -> receive(m); true })

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = Messenger(binder)
            send(Message.obtain(null, WebPlayerService.START).apply { replyTo = inbox })
        }

        /** The player process died (memory): the system starts it again while Navi stays bound. */
        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            deviceId = null
            state = "starting"
            note("player process gone")
            // Nothing plays any more: the idle stop counts from now (the restarted player ends unless something plays).
            main.removeCallbacks(idleStop)
            main.postDelayed(idleStop, IDLE_STOP_MS)
        }
    }

    /**
     * Starts the player (nothing when it runs); it ends by itself after [IDLE_STOP_MS] without playback. A player that
     * failed (an SDK error) or lost its device stays useless while bound, so it starts anew: one error would otherwise
     * send every play to the box's app for as long as Navi keeps it bound.
     */
    fun start(): Boolean = main.post {
        main.removeCallbacks(idleStop)
        main.postDelayed(idleStop, IDLE_STOP_MS)
        if (bound && (state.endsWith("_error") || state == "not ready")) {
            note("restart after $state")
            unbind()
        }
        if (bound) return@post
        state = "starting"
        bound = context.bindService(Intent(context, WebPlayerService::class.java), connection, Context.BIND_AUTO_CREATE)
        if (!bound) { state = "off"; note("player service not bound") }
    }

    /**
     * Waits (on a worker) until the player is ready: its device id, or null after [ms] or an error (the caller plays
     * elsewhere then).
     */
    fun awaitReady(ms: Long): String? {
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            deviceId?.let { if (state == "ready" || state == "playing" || state == "paused") return it }
            if (state.endsWith("_error")) return null
            Thread.sleep(150)
        }
        return null
    }

    fun stop(): Boolean = main.post {
        main.removeCallbacks(idleStop)
        unbind()
        state = "off"
        note("stopped")
    }

    /** Lets the player service go (its process ends with the last instance); main thread. */
    private fun unbind() {
        if (bound) { try { context.unbindService(connection) } catch (e: IllegalArgumentException) {} }
        bound = false
        service = null
        deviceId = null
    }

    fun status(): String = "state: $state, device: ${deviceId ?: "-"}\n" + synchronized(events) { events.joinToString("\n") }

    private fun send(m: Message) {
        try { service?.send(m) } catch (e: RemoteException) { note("player: ${e.message}") }
    }

    private fun receive(m: Message) {
        when (m.what) {
            // The SDK's token on a worker (a renewal is a network call), back to the player.
            WebPlayerService.NEED_TOKEN -> Bg.io.execute {
                val t = try { token() } catch (e: Exception) { note("token: ${e.message}"); "" }
                main.post { send(Message.obtain(null, WebPlayerService.TOKEN).apply { data = Bundle().apply { putString("token", t) } }) }
            }
            WebPlayerService.EVENT -> event(m.data.getString("kind").orEmpty(), m.data.getString("detail").orEmpty())
        }
    }

    private fun event(kind: String, detail: String) {
        note("$kind $detail")
        when (kind) {
            "ready" -> { deviceId = detail; state = "ready" }
            "not_ready" -> state = "not ready"
            "initialization_error", "authentication_error", "account_error", "playback_error" -> state = kind
            // Paused, or playback moved to another device ("none"): the player ends after IDLE_STOP_MS.
            "state" -> {
                state = if (detail == "playing") "playing" else "paused"
                main.removeCallbacks(idleStop)
                if (detail != "playing") main.postDelayed(idleStop, IDLE_STOP_MS)
            }
        }
    }

    private fun note(s: String) {
        Log.i(TAG, "web player: $s")
        synchronized(events) {
            events.addLast(s)
            while (events.size > 14) events.removeFirst()
        }
    }

    companion object {
        private const val TAG = "NaviSpotify"
        /** Without playback this long, the player ends (its process with the WebView goes). */
        private const val IDLE_STOP_MS = 10 * 60_000L
    }
}
