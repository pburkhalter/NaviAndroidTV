package ch.pburkhalter.navitv.plugin.spotify

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

/**
 * Navi's Spotify player in its own process (`:spotify`, owner 2026-11-25: „beim Öffnen der Musikseite laggt es … kann
 * das nicht vom UI entkoppelt werden?“): the hidden WebView with Spotify's Web Playback SDK lives here, so Chromium
 * starts on this process's main thread, never on Navi's, and its memory goes with the process. Navi's side is
 * [WebPlayer]: it binds while the player should run and talks through [Messenger]s; the last unbind ends the process.
 * The SDK asks for a token whenever it needs one; it comes from Navi (the plugin holds the login).
 */
class WebPlayerService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    /** Navi's messenger (from [START]); events and token requests go there. */
    private var client: Messenger? = null

    private val inbox = Messenger(Handler(Looper.getMainLooper()) { m -> receive(m); true })

    override fun onCreate() {
        super.onCreate()
        // Its own WebView data directory: Navi's process may use WebView too (Android refuses one directory in two).
        try { WebView.setDataDirectorySuffix("spotify") } catch (e: IllegalStateException) {}
        alive.incrementAndGet()
        Log.i(TAG, "player process up (pid ${Process.myPid()})")
    }

    override fun onBind(intent: Intent): IBinder = inbox.binder

    /** Navi let go (idle, stopped): the player ends with the service and its process. */
    override fun onUnbind(intent: Intent): Boolean {
        stopSelf()
        return false
    }

    override fun onDestroy() {
        web?.destroy()
        web = null
        super.onDestroy()
        alive.decrementAndGet()
        // Chromium keeps its heap and threads until the process ends; this process exists only for the player. A restart
        // ([WebPlayer.start] after an SDK error) binds a new instance here first: it lives on.
        main.postDelayed({ if (alive.get() == 0) Process.killProcess(Process.myPid()) }, 300)
    }

    private fun receive(m: Message) {
        when (m.what) {
            START -> { client = m.replyTo; start() }
            TOKEN -> m.data.getString("token")?.let { token ->
                web?.evaluateJavascript("window.__navi && window.__navi(${JSONObject.quote(token)})", null)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun start() {
        if (web != null) return
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // The SDK starts the audio itself (a transfer from the Web API), never after a tap in the page.
            settings.mediaPlaybackRequiresUserGesture = false
            webChromeClient = object : WebChromeClient() {
                // EME (Widevine) asks for the protected-media id; nothing else is granted.
                override fun onPermissionRequest(request: PermissionRequest) {
                    val ok = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }.toTypedArray()
                    if (ok.isEmpty()) request.deny() else request.grant(ok)
                }

                override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                    send(EVENT, "console", "${m.messageLevel()}: ${m.message().take(200)}")
                    return true
                }
            }
            addJavascriptInterface(Bridge(), "Navi")
            // A secure origin of its own: EME needs one, the SDK talks to Spotify with CORS.
            loadDataWithBaseURL("https://navi.invalid/", PAGE, "text/html", "utf-8", null)
        }
    }

    private fun send(what: Int, kind: String = "", detail: String = "") {
        val c = client ?: return
        val m = Message.obtain(null, what).apply { data = Bundle().apply { putString("kind", kind); putString("detail", detail) } }
        try { c.send(m) } catch (e: RemoteException) { Log.w(TAG, "player: Navi gone") }
    }

    private inner class Bridge {
        /** The SDK needs a token: Navi answers with [TOKEN] (the page waits for it). */
        @JavascriptInterface
        fun needToken() = main.post { send(NEED_TOKEN) }

        @JavascriptInterface
        fun event(kind: String, detail: String) = main.post { send(EVENT, kind, detail) }
    }

    companion object {
        private const val TAG = "NaviSpotify"
        /** The service's instances alive in this process: the delayed kill waits for the last one. */
        private val alive = AtomicInteger()
        /** Navi → player: start (`replyTo` = Navi's messenger), a token for the SDK. */
        const val START = 1
        const val TOKEN = 2
        /** Player → Navi: an event (kind, detail), the SDK needs a token. */
        const val EVENT = 10
        const val NEED_TOKEN = 11

        /**
         * The SDK's player „Navi“ and its events. Its state reaches Navi only when it changes (playing, paused, none),
         * without titles (they stay out of the log): the SDK reports several times a second while it plays.
         */
        private val PAGE = """
            <!doctype html><html><head><meta charset="utf-8"></head><body><script>
            function ev(k, d) { Navi.event(k, typeof d === 'string' ? d : JSON.stringify(d === undefined ? '' : d)); }
            navigator.requestMediaKeySystemAccess('com.widevine.alpha', [{initDataTypes: ['cenc'],
              audioCapabilities: [{contentType: 'audio/mp4; codecs="mp4a.40.2"'}]}])
              .then(a => ev('widevine', 'ok ' + a.keySystem), e => ev('widevine', 'no ' + e));
            window.onSpotifyWebPlaybackSDKReady = () => {
              const p = new Spotify.Player({name: 'Navi', volume: 0.8,
                getOAuthToken: cb => { window.__navi = cb; Navi.needToken(); }});
              p.addListener('ready', ({device_id}) => ev('ready', device_id));
              p.addListener('not_ready', ({device_id}) => ev('not_ready', device_id));
              ['initialization_error', 'authentication_error', 'account_error', 'playback_error']
                .forEach(n => p.addListener(n, ({message}) => ev(n, message)));
              let last = '';
              p.addListener('player_state_changed', s => {
                const k = s ? (s.paused ? 'paused' : 'playing') : 'none';
                if (k !== last) { last = k; ev('state', k); }
              });
              p.connect().then(ok => ev('connect', String(ok)));
              window.player = p;
            };
            </script><script src="https://sdk.scdn.co/spotify-player.js"></script></body></html>
        """.trimIndent()
    }
}
