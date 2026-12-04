package ch.pburkhalter.navitv.debug

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.StrictMode
import android.os.SystemClock
import android.util.Log
import android.util.Printer
import ch.pburkhalter.navitv.data.Config

/**
 * The main thread's own check (config `debug.strictMode`, adb/API only, off by default; read once when the process
 * starts, so a change takes effect at the next start). CLAUDE.md → performance rules: loading never runs on the main
 * thread. Two parts, both logcat only (a release build's stacks need `retrace` with the build's `mapping.txt`):
 * - StrictMode logs every disk read or write, network call, unbuffered stream and slow call on the main thread with its
 *   stack (tag `StrictMode`).
 * - Slow messages: every message of the main looper that runs `debug.slowMessageMs` (default 16: a frame at 50 Hz is
 *   20 ms; the emulator's CPU is several times faster than the box's, try 3 there) or longer is logged with its handler
 *   and callback and the main thread's stacks sampled every quarter of that while it ran (tag `NaviStrict`), so work that
 *   StrictMode cannot see (parsing, decoding from memory or assets, waiting for a lock, a long layout) shows where it is.
 * - Idle work: the looper's idle handlers (the pages built ahead, [ch.pburkhalter.navitv.host.Prebuilder]) run outside
 *   its messages; their steps report themselves through [idle] (tag `NaviStrict`, „slow idle step“).
 * Off, nothing is registered.
 */
object StrictChecks {
    /** The slow-message threshold in ms; 0 = the checks are off. */
    @Volatile var slowMs = 0L
        private set

    /** Idle work [what] took [ms] on the main thread: logged when it reaches the threshold (checks on). */
    fun idle(what: String, ms: Long) {
        if (slowMs in 1..ms) Log.w(TAG, "slow idle step $ms ms: $what")
    }

    fun init(cfg: Config) {
        if (!cfg.debugStrictMode) return
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder()
            .detectDiskReads().detectDiskWrites().detectNetwork().detectCustomSlowCalls().detectUnbufferedIo()
            .detectResourceMismatches().penaltyLog().build())
        slowMs = cfg.obj("debug").optLong("slowMessageMs", 16).coerceAtLeast(1)
        Looper.getMainLooper().setMessageLogging(SlowMessages(slowMs, (slowMs / 4).coerceAtLeast(1)))
        Log.i(TAG, "StrictMode and slow messages (≥ $slowMs ms) on the main thread")
    }

    /** Times each message of the main looper ([Looper.setMessageLogging] prints ">>>>>" before and "<<<<<" after it). */
    private class SlowMessages(private val slowMs: Long, private val sampleMs: Long) : Printer {
        private val main = Looper.getMainLooper().thread
        private val sampler = Handler(HandlerThread("navi-strict").apply { start() }.looper)
        private var start = 0L
        private var what = ""
        /** The message being run; a sample of an earlier one finds another number and stops. Main thread writes it. */
        @Volatile private var seq = 0
        /** The main thread's stacks while the message runs (sampler thread adds, main thread takes them). */
        private val samples = ArrayList<Array<StackTraceElement>>()

        override fun println(x: String) {
            if (x.startsWith(">>>>>")) {
                start = SystemClock.uptimeMillis()
                what = x
                val id = ++seq
                sampler.postDelayed(object : Runnable {
                    override fun run() {
                        if (seq != id) return
                        val s = main.stackTrace
                        synchronized(samples) { if (seq == id && samples.size < MAX_SAMPLES) samples += s }
                        sampler.postDelayed(this, sampleMs)
                    }
                }, sampleMs)
            } else if (x.startsWith("<<<<<")) {
                seq++
                val ms = SystemClock.uptimeMillis() - start
                val got = synchronized(samples) { samples.toList().also { samples.clear() } }
                if (ms >= slowMs) log(ms, got)
            }
        }

        /** One line for the message, then its most frequent stacks, one log entry each (logcat cuts entries at 4 KB). */
        private fun log(ms: Long, got: List<Array<StackTraceElement>>) {
            Log.w(TAG, "slow message $ms ms (${got.size} samples): ${what.removePrefix(">>>>> Dispatching to ")}")
            got.groupingBy { it.take(STACK_DEPTH).joinToString("\n\tat ") }.eachCount().entries
                .sortedByDescending { it.value }.take(MAX_STACKS)
                .forEach { (stack, n) -> Log.w(TAG, "  sample ×$n of $ms ms (every $sampleMs ms):\n\tat $stack") }
        }
    }

    private const val TAG = "NaviStrict"
    private const val MAX_SAMPLES = 60
    private const val STACK_DEPTH = 32
    private const val MAX_STACKS = 4
}
