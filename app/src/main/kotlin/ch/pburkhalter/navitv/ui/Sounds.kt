package ch.pburkhalter.navitv.ui

import android.animation.ValueAnimator
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.player.PlayerThread
import ch.pburkhalter.navitv.player.Releases
import ch.pburkhalter.navitv.util.Idle

/**
 * Navi's sounds (own, synthesised by tools/soundgen; assets/sounds). Effects through a SoundPool loaded after the
 * first frames (decoded once, ≈ 0.6 MB PCM), UI sonification usage, no audio focus. Requests within 20 ms are merged
 * and the most important wins (a click that opens a page plays only the page sound). Config `sound`:
 * effects on/off and volume (default on, 20 %), focus tick (off), the fairy's call (on, at most every 10 min), music.
 *
 * Threads: requests are merged on the main thread; the pool lives on its own thread ([worker]: created, loaded from the
 * assets and played there, its load callbacks arrive there), because `SoundPool.play` waits for the pool's lock while
 * its stream thread starts an AudioTrack (measured on the emulator: up to 9 ms of a key's main thread).
 */
object Sounds {
    private const val TAG = "NaviSound"
    private val NAMES = listOf("tick", "select", "page", "back", "fairy_in", "fairy_out", "fairy_call", "message")
    private val PRIO = mapOf("tick" to 0, "select" to 1, "fairy_in" to 2, "fairy_out" to 2, "back" to 3, "page" to 3,
        "message" to 5, "fairy_call" to 5)
    private val GAIN = mapOf("tick" to 0.45f, "select" to 0.85f, "page" to 0.9f, "back" to 0.8f, "fairy_in" to 0.7f,
        "fairy_out" to 0.85f, "fairy_call" to 0.8f, "message" to 0.85f)

    // The pool and what it loaded: [worker] thread only.
    private var pool: SoundPool? = null
    private val ids = HashMap<String, Int>()
    private val ready = HashSet<Int>()
    /** The pool's thread (started by [init]). */
    private lateinit var worker: Handler

    // Main thread.
    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private var pending: String? = null
    private var lastCall = 0L
    private var lastTick = 0L

    /** Creates the pool and loads the effects on its own thread (once). Main thread. */
    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        worker = Handler(HandlerThread("navi-sound", Process.THREAD_PRIORITY_AUDIO).apply { start() }.looper)
        val assets = app.assets
        worker.post {
            val p = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
            ).build()
            // Called on this thread (the pool's looper).
            p.setOnLoadCompleteListener { _, id, status ->
                if (status == 0) ready += id
                // App start: the fairy calls once she is there and her voice is loaded (owner: the "Hey!" at start and on
                // the Menu key).
                if (status == 0 && id == ids["fairy_call"]) main.post { voiceReady = true; if (greetPending) { greetPending = false; call(force = true) } }
            }
            for (n in NAMES) try {
                assets.openFd("sounds/$n.wav").use { ids[n] = p.load(it, 1) }
            } catch (e: Exception) { Log.w(TAG, "missing sound $n") }
            pool = p
        }
    }

    private val cfg get() = Config.get(app)
    val effectsOn get() = ::app.isInitialized && cfg.soundEffects

    /** Plays [name] (merged with other requests in the same moment; the most important wins). */
    fun play(name: String) {
        if (!effectsOn) return
        if (name == "tick") {
            if (!cfg.soundTick) return
            val now = SystemClock.uptimeMillis()
            if (now - lastTick < 90) return
            lastTick = now
        }
        val p = pending
        if (p == null) main.postDelayed(flush, 20)
        if (p == null || (PRIO[name] ?: 0) >= (PRIO[p] ?: 0)) pending = name
    }

    /** The fairy's voice is loaded; she arrived before it was ([greet]). Main thread. */
    private var voiceReady = false
    private var greetPending = false

    /** The fairy arrived at Navi's start: her call now, or as soon as her voice is loaded. Main thread. */
    fun greet() {
        if (voiceReady) call(force = true) else greetPending = true
    }

    /** The fairy's call ("hey!"): at most every 10 minutes unless [force] (a message); never with the fairy off. */
    fun call(force: Boolean = false) {
        // Her voice belongs to her: no call while the fairy is switched off (Einstellungen → Aussehen → Fee zeigen).
        if (!::app.isInitialized || !cfg.soundCall || !cfg.fairyEnabled) return
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastCall < 10 * 60_000L) return
        lastCall = now
        play("fairy_call")
    }

    private val flush = Runnable {
        val n = pending ?: return@Runnable
        pending = null
        val v = cfg.soundVolume / 100f * (GAIN[n] ?: 0.8f)
        val rate = 1f + (Math.random().toFloat() - 0.5f) * 0.04f // ±2 %: never quite the same twice
        worker.post {
            val id = ids[n] ?: return@post
            if (id !in ready) return@post
            pool?.play(id, v, v, 1, 0, rate)
            Log.i(TAG, "play $n ${"%.2f".format(v)}") // also the timeline for the showcase video soundtrack
        }
    }
}

/**
 * Quiet background music on Start (the owner's song, or an own file uploaded on the phone page), off by default.
 * Plays only while Navi shows Start and never while other music plays: not when audio is already active on the box
 * or the music service (Spotify) plays on any device (checked before starting and every 20 s), and it stops at once
 * when another app takes audio focus or starts any media playback. Fades in after 1 s and out when leaving Start or
 * starting an app; stops after 3 min without a key.
 */
object Music {
    private var player: MediaPlayer? = null

    /** The slider moved: a playing song follows at once. */
    fun volumeChanged(ctx: Context) {
        val p = player ?: return
        val v = volume(ctx.applicationContext)
        current = v
        setVolume(p, v)
    }

    /** A binder call to the media service: on the player's thread, in order. */
    private fun setVolume(p: MediaPlayer, v: Float) = PlayerThread.post { try { p.setVolume(v, v) } catch (_: Exception) {} }
    private var fade: ValueAnimator? = null
    /** The audio focus held while the music plays; read and written on the player's thread only. */
    private var focus: AudioFocusRequest? = null
    private val main = Handler(Looper.getMainLooper())
    private var wanted = false
    /** The music stops after this long without a key. */
    private const val QUIET_MS = 3 * 60_000L
    /** When Start was shown last: the 3 minutes count from there or from the last key ([Idle]), whichever is later. */
    private var shownAt = SystemClock.uptimeMillis()

    private fun enabled(ctx: Context) = Config.get(ctx).music

    private fun volume(ctx: Context) = Config.get(ctx).musicVolume / 100f

    /**
     * Start shown: play if enabled. Whether something plays already (on the box: a binder call to the audio service;
     * elsewhere: the music service) is asked on a worker, never on the main thread.
     */
    fun onStart(ctx: Context) {
        shownAt = SystemClock.uptimeMillis()
        if (!enabled(ctx) || wanted) return
        wanted = true
        main.removeCallbacks(idleCheck)
        val app = ctx.applicationContext
        main.postDelayed({
            if (!wanted) return@postDelayed
            Bg.io.execute {
                // E.g. Spotify playing in the background, on the box or on any device.
                val busy = app.getSystemService(AudioManager::class.java).isMusicActive || musicElsewhere(app)
                main.post { if (wanted && !busy && player == null) begin(app) else if (busy) wanted = false }
            }
        }, 1000)
        main.postDelayed(idleCheck, 20_000)
    }

    /**
     * A music service (Spotify) is playing on any device (the box, a phone, a speaker), by the same rule as the Music
     * pages ([ch.pburkhalter.navitv.content.MusicRepo]). Network; worker thread.
     */
    private fun musicElsewhere(ctx: Context): Boolean = try {
        ch.pburkhalter.navitv.content.MusicRepo.playingBlocking(ctx)
    } catch (e: Exception) { false }

    /** Any other media playback on the box (also apps that play without asking for audio focus). */
    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<android.media.AudioPlaybackConfiguration>) {
            if (player == null) return
            // Ours is one of them; a second active media player means someone else plays.
            if (configs.count { it.audioAttributes.usage == AudioAttributes.USAGE_MEDIA } >= 2) stop()
        }
    }

    /** Left Start, started an app, activity stopped: fade out and release. */
    fun stop() {
        wanted = false
        main.removeCallbacks(idleCheck)
        val p = player ?: return
        Log.i("NaviSound", "music stop")
        fadeTo(p, 0f, 400) { release() }
    }

    private val idleCheck = object : Runnable {
        override fun run() {
            if (!wanted) return
            if (Idle.isIdle(QUIET_MS) && SystemClock.uptimeMillis() - shownAt > QUIET_MS) { stop(); return }
            app?.let { a -> Bg.io.execute { if (musicElsewhere(a)) main.post { stop() } } }
            main.postDelayed(this, 20_000)
        }
    }

    private fun begin(app: Context) {
        val am = app.getSystemService(AudioManager::class.java)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { change -> if (change < 0) main.post { stop() } }.build()
        // Made on the player thread (its events arrive there, not on the main thread); the audio focus, the playback
        // callback, the file, the stream's preparation and its start are asked there too (binder calls to the audio and
        // media services), in order.
        val p = PlayerThread.make()
        player = p
        this.app = app
        p.setOnPreparedListener { mp ->
            Bg.main.post {
                if (player !== mp) return@post
                if (!wanted) { release(); return@post }
                PlayerThread.post { try { mp.start() } catch (_: Exception) {} }
                Log.i("NaviSound", "music start ${volume(app)}")
                fadeTo(mp, volume(app), 2000) {}
            }
        }
        PlayerThread.post {
            if (am.requestAudioFocus(req) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                Bg.main.post { if (player === p) { wanted = false; release() } }
                return@post
            }
            focus = req
            am.registerAudioPlaybackCallback(playback, main)
            try {
                // An own uploaded file wins; otherwise the owner's song "Waldlicht" (art/music, tools/prepare_music.py).
                val f = ch.pburkhalter.navitv.api.MusicFile.file(app)
                if (f != null) p.setDataSource(f.path)
                else app.assets.openFd("sounds/music.m4a").use { p.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                p.setAudioAttributes(attrs)
                p.isLooping = true
                p.setVolume(0f, 0f)
                p.prepareAsync()
            } catch (e: Exception) {
                // Released meanwhile (left Start), or the file failed.
                Log.w("NaviMusic", "music failed: ${e.message}")
                Bg.main.post { if (player === p) release() }
            }
        }
    }

    private var app: Context? = null

    private fun fadeTo(p: MediaPlayer, target: Float, ms: Long, done: () -> Unit) {
        fade?.cancel()
        val from = current
        fade = ValueAnimator.ofFloat(from, target).setDuration(ms).apply {
            addUpdateListener { current = it.animatedValue as Float; setVolume(p, current) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { done() }
            })
            start()
        }
    }

    private var current = 0f

    private fun release() {
        fade?.cancel()
        // Freed on the release thread (a binder call that can wait for the media service).
        player?.let { Releases.release(it) }
        player = null
        current = 0f
        // On the player thread, after the request that [begin] posted there ([focus] lives on that thread only).
        app?.let { a ->
            val am = a.getSystemService(AudioManager::class.java)
            PlayerThread.post {
                focus?.let { am.abandonAudioFocusRequest(it) }
                focus = null
                try { am.unregisterAudioPlaybackCallback(playback) } catch (_: Exception) {}
            }
        }
    }
}
