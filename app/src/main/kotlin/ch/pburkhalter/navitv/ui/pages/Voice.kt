package ch.pburkhalter.navitv.ui.pages

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.host.PageActivity

/**
 * Speaking a search (owner 2026-11-29, H1): the platform's speech recognition while the box has one and a microphone
 * (the remote's); else the phone page's field, where the phone's keyboard dictates ([PhoneDictation]). [listen]
 * starts, [finish] (OK) ends and takes what was understood, [cancel] (Back) drops it. Main thread; the checks that ask
 * the system run on [Bg.cpu] once.
 */
internal class VoiceInput(private val act: PageActivity, private val listener: Listener) {
    interface Listener {
        /** Listening (true) or not any more. */
        fun listening(on: Boolean)
        /** What is understood so far. */
        fun partial(text: String)
        /** The loudness, 0..1 (the field's bars). */
        fun level(v: Float)
        /** The end: the words, or null (nothing understood, an error, or [cancelled] by Back). */
        fun done(text: String?, cancelled: Boolean)
    }

    /** The box can listen itself: null until known. */
    @Volatile var available: Boolean? = null
        private set
    private var recognizer: SpeechRecognizer? = null
    var active = false
        private set

    init {
        val app = act.applicationContext
        Bg.cpu.execute {
            available = try {
                SpeechRecognizer.isRecognitionAvailable(app) &&
                    (app.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_INPUTS)?.isNotEmpty() == true)
            } catch (e: Exception) { false }
        }
    }

    /**
     * Starts listening (asks for the microphone once); [elsewhere] when the box cannot or the microphone was refused
     * (the phone page's field then).
     */
    fun listen(elsewhere: () -> Unit) {
        if (available != true) return elsewhere()
        if (act.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            act.askPermission(Manifest.permission.RECORD_AUDIO) { ok -> if (ok) start() else elsewhere() }
            return
        }
        start()
    }

    private fun start() {
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(act).also { recognizer = it }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) { if (active) listener.level(((rmsdB + 2f) / 12f).coerceIn(0f, 1f)) }
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) {
                Log.i(TAG, "voice: error $error")
                end(null)
            }
            override fun onResults(results: Bundle?) = end(best(results))
            override fun onPartialResults(partialResults: Bundle?) { if (active) best(partialResults)?.let { listener.partial(it) } }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, I18n.locale.toLanguageTag())
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        active = true
        listener.listening(true)
        try { r.startListening(intent) } catch (e: Exception) { Log.w(TAG, "voice: ${e.message}"); end(null) }
    }

    /** OK: what was said so far is the search. */
    fun finish() {
        if (active) recognizer?.stopListening()
    }

    /** Back, or the page goes: nothing is searched. */
    fun cancel() {
        if (!active) return
        recognizer?.cancel()
        end(null, cancelled = true)
    }

    /** The page is gone for good. */
    fun release() {
        cancel()
        recognizer?.destroy()
        recognizer = null
    }

    private fun end(text: String?, cancelled: Boolean = false) {
        if (!active) return
        active = false
        // The recognizer's last callback is still on the stack: the page hears of it a moment later.
        main.post {
            listener.listening(false)
            listener.done(if (cancelled) null else text?.trim()?.ifEmpty { null }, cancelled)
        }
    }

    private fun best(b: Bundle?): String? = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private companion object {
        const val TAG = "NaviSearch"
        val main = Handler(Looper.getMainLooper())
    }
}

/**
 * Dictation on the phone (H1 without a microphone on the box): the phone page's search field sends its words here
 * (`POST /setup/search`), the search page that opened the phone page takes them.
 */
object PhoneDictation {
    @Volatile private var taker: ((String) -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())

    /** [cb] takes the next words (main thread); one at a time. */
    fun await(cb: (String) -> Unit) { taker = cb }

    fun stop() { taker = null }

    /** Someone waits for words (the phone page shows a problem's note field only then). */
    val waiting: Boolean get() = taker != null

    /** The phone sent [text]: false when nobody waits for it. */
    fun deliver(text: String): Boolean {
        val cb = taker ?: return false
        main.post { cb(text) }
        return true
    }
}
