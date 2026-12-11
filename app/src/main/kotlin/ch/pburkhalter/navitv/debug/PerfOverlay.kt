package ch.pburkhalter.navitv.debug

import android.app.Activity
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.util.TypedValue
import android.view.FrameMetrics
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.TextView
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import java.util.Arrays
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * "Leistungsanzeige" (config `debug.perfOverlay`, Einstellungen → System → Entwicklung): what the activity's window
 * really renders, on a small plate in the top right corner, once a second: frames per second, janky frames
 * (TOTAL_DURATION > DEADLINE) in that second and since the plate is on, frame time p50 / p90 / max, GPU time (mean;
 * "–" where the driver gives none, as on the emulator), CPU of the process (100 % = one core), the display's refresh
 * rate; PSS with its graphics part, Java and native heap (every 5 s); the page and its number of views (counted when
 * the page changes); with "Neu gezeichnete Bereiche" on, the share of the screen redrawn in that second
 * ([DirtyRegions]).
 *
 * It must not change what it measures, and costs nothing while off:
 * - Frame data come from [Window.addOnFrameMetricsAvailableListener] on an own background thread: no Choreographer
 *   callback, no extra frame. An idle UI shows 0 fps, and the plate redraws only when a real frame changed a number.
 * - The plate is a sub-window of its own (TYPE_APPLICATION_SUB_PANEL on the activity's window, above the flashes of
 *   [DirtyRegions]; neither focusable nor touchable): its redraws are not frames of the activity's window, and it
 *   never takes the D-pad focus. Its size is fixed, so a new text only redraws it (no relayout); the text is set at
 *   most once a second, only when it changed.
 * - The CPU share leaves out the plate's own thread (frame callbacks, the memory sample).
 * - Listener, thread and window exist only while the setting is on and the activity is started.
 */
class PerfOverlay private constructor(
    private val act: Activity,
    private val pageKey: () -> String?,
    private val pageRoot: () -> View?,
) {
    /** False after [detach]: a config change already posted must not start it again. */
    private var attached = true
    private var sampler: Sampler? = null
    private var plate: TextView? = null
    private var shown = ""
    private var countedKey: String? = null
    private var countedRoot: View? = null
    private var views = 0

    // Texts are made once, like every UI text; the numbers go into them once a second.
    private val tFrames = t("debug.perf.frames")
    private val tTimes = t("debug.perf.times")
    private val tGpuCpu = t("debug.perf.gpu_cpu")
    private val tMemory = t("debug.perf.memory")
    private val tHeap = t("debug.perf.heap")
    private val tPage = t("debug.perf.page")
    private val tDamage = t("debug.perf.damage")

    /** On or off as the config says (main thread). */
    private fun sync() {
        if (attached && Config.get(act).debugPerfOverlay) start() else stop()
    }

    private fun start() {
        if (sampler != null) return
        sampler = Sampler()
        showPlate()
    }

    private fun stop() {
        val s = sampler ?: return
        sampler = null
        s.quit()
        plate?.let { p -> try { act.windowManager.removeViewImmediate(p) } catch (e: Exception) { Log.w(TAG, "plate: ${e.message}") } }
        plate = null
        shown = ""
        countedKey = null
        countedRoot = null
    }

    /** The plate's window, once the activity's window is there (a sub-window needs its token). */
    private fun showPlate() {
        val decor = act.window.decorView
        if (decor.windowToken == null) { decor.post { if (sampler != null && plate == null) showPlate() }; return }
        val dm = act.resources.displayMetrics
        fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, dm)
        val padH = dp(10f).roundToInt()
        val padV = dp(7f).roundToInt()
        val tv = TextView(act).apply {
            typeface = Typeface.MONOSPACE
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
            includeFontPadding = false
            setHorizontallyScrolling(true) // a long line is cut, never wrapped (the height is fixed)
            maxLines = LINES
            setPadding(padH, padV, padH, padV)
            // Opaque: over the top bar the clock and the gear showed through the numbers.
            background = GradientDrawable().apply { cornerRadius = dp(8f); setColor(0xFF101418.toInt()) }
            isFocusable = false
            text = "…"
        }
        // Monospace: every character is as wide as a digit; a fixed size keeps text changes free of relayouts.
        val w = ceil(tv.paint.measureText("0") * COLS).toInt() + 2 * padH
        val h = tv.lineHeight * LINES + 2 * padV + 2
        val lp = WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_SUB_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT).apply {
            token = decor.windowToken
            gravity = Gravity.TOP or Gravity.END
            x = dp(8f).roundToInt()
            y = dp(8f).roundToInt()
            title = "NaviPerf"
            windowAnimations = 0
        }
        try {
            act.windowManager.addView(tv, lp)
            plate = tv
        } catch (e: Exception) { Log.w(TAG, "plate not shown: ${e.message}") }
    }

    /** Main thread, once a second: the sampler's numbers plus the page line; the plate redraws only for a new text. */
    private fun show(from: Sampler, text: String) {
        if (from !== sampler) return
        val key = pageKey() ?: "–"
        val root = pageRoot()
        if (key != countedKey || root !== countedRoot) {
            countedKey = key
            countedRoot = root
            views = count(root)
        }
        val damage = DirtyRegions.takeCoverage(act)
        val full = text + fill(tPage, key.take(COLS - 12), views) + "\n" + fill(tDamage, if (damage < 0) "–" else "$damage %")
        if (full == shown) return
        shown = full
        plate?.text = full
    }

    private fun count(v: View?): Int {
        if (v == null) return 0
        var n = 1
        if (v is ViewGroup) for (i in 0 until v.childCount) n += count(v.getChildAt(i))
        return n
    }

    /**
     * One period with the plate on: its thread, its frame listener and its numbers. Frame callbacks and the
     * once-a-second sample run on that thread only, so the numbers need no lock.
     */
    private inner class Sampler : Window.OnFrameMetricsAvailableListener, Runnable {
        private val thread = HandlerThread("navi-perf", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        private val worker = Handler(thread.looper)
        // Context.getDisplay is Android 11's; the window manager's default display is the same one on a TV.
        @Suppress("DEPRECATION") private val display = act.windowManager.defaultDisplay
        // This second's frames (TOTAL_DURATION in ns; sorted in place at the sample).
        private val totals = LongArray(MAX_FRAMES)
        private var frames = 0
        private var dropped = 0
        private var jank = 0
        private var gpuSum = 0L
        private var gpuFrames = 0
        private var jankAll = 0L
        private var ticks = 0
        private var lastAt = 0L
        /** The next sample, on a fixed 1 s grid: a late sample makes the next interval shorter, never longer. */
        private var nextAt = 0L
        private var lastCpu = 0L
        private var lastOwn = 0L
        private val mem = Debug.MemoryInfo()
        private var memText = ""

        init {
            worker.post {
                lastAt = SystemClock.uptimeMillis()
                lastCpu = Process.getElapsedCpuTime()
                lastOwn = SystemClock.currentThreadTimeMillis()
                nextAt = lastAt + 1000
                worker.postAtTime(this, nextAt)
            }
            act.window.addOnFrameMetricsAvailableListener(this, worker)
        }

        fun quit() {
            try { act.window.removeOnFrameMetricsAvailableListener(this) } catch (e: Exception) { Log.w(TAG, "listener: ${e.message}") }
            worker.removeCallbacksAndMessages(null)
            thread.quitSafely()
        }

        override fun onFrameMetricsAvailable(window: Window, m: FrameMetrics, dropCount: Int) {
            val total = m.getMetric(FrameMetrics.TOTAL_DURATION)
            if (frames < MAX_FRAMES) totals[frames] = total
            frames++
            dropped += dropCount
            if (total > m.getMetric(FrameMetrics.DEADLINE)) jank++
            // Without GPU timestamps (the emulator's software GL) the value is nonsense: left out.
            val gpu = m.getMetric(FrameMetrics.GPU_DURATION)
            if (gpu in 0..GPU_MAX_NS) { gpuSum += gpu; gpuFrames++ }
        }

        /** The sample, once a second. */
        override fun run() {
            val now = SystemClock.uptimeMillis()
            val cpu = Process.getElapsedCpuTime() // utime + stime of the process (as in /proc/self/stat), ms
            val own = SystemClock.currentThreadTimeMillis()
            val wall = (now - lastAt).coerceAtLeast(1)
            // Frames of this interval (≈ 1 s on the grid), counted like the janky ones.
            val fps = frames + dropped
            val busy = ((cpu - lastCpu) - (own - lastOwn)).coerceAtLeast(0)
            lastAt = now
            lastCpu = cpu
            lastOwn = own
            jankAll += jank
            val sb = StringBuilder(256)
            sb.append(fill(tFrames, fps, display?.refreshRate?.roundToInt() ?: 0, jank, jankAll)).append('\n')
            val n = minOf(frames, MAX_FRAMES)
            if (n > 0) {
                Arrays.sort(totals, 0, n)
                sb.append(fill(tTimes, ms(totals[rank(n, 50)]), ms(totals[rank(n, 90)]), ms(totals[n - 1]))).append('\n')
            } else sb.append(fill(tTimes, "–", "–", "–")).append('\n')
            sb.append(fill(tGpuCpu, if (gpuFrames > 0) ms(gpuSum / gpuFrames) else "–", (busy * 100 + wall / 2) / wall)).append('\n')
            // Reading the process's memory maps costs a few ms of this thread: every 5 s is enough.
            if (ticks % 5 == 0) {
                Debug.getMemoryInfo(mem)
                memText = fill(tMemory, mem.totalPss / 1024, mb(mem.getMemoryStat("summary.graphics"))) + "\n" +
                    fill(tHeap, mb(mem.getMemoryStat("summary.java-heap")), mb(mem.getMemoryStat("summary.native-heap"))) + "\n"
            }
            sb.append(memText)
            ticks++
            frames = 0
            dropped = 0
            jank = 0
            gpuSum = 0L
            gpuFrames = 0
            val text = sb.toString()
            Bg.main.post { show(this, text) }
            nextAt += 1000
            if (nextAt <= now) nextAt = now + 1000
            worker.postAtTime(this, nextAt)
        }
    }

    companion object {
        private const val TAG = "NaviPerf"
        /** Frames kept per second; below 286, Arrays.sort sorts in place (no work array). */
        private const val MAX_FRAMES = 256
        private const val COLS = 36
        /** A GPU time above 1 s is no measurement. */
        private const val GPU_MAX_NS = 1_000_000_000L
        private const val LINES = 7

        private val sessions = HashMap<Activity, PerfOverlay>()

        /** In the activity's onStart (main thread): shows the plate while the setting is on, follows its changes. */
        fun attach(act: Activity, pageKey: () -> String?, pageRoot: () -> View?) {
            if (sessions.containsKey(act)) return
            val s = PerfOverlay(act, pageKey, pageRoot)
            sessions[act] = s
            Config.get(act).onChange(s) { s.sync() }
            s.sync()
        }

        /** In the activity's onStop: listener, thread and window go. */
        fun detach(act: Activity) {
            val s = sessions.remove(act) ?: return
            s.attached = false
            Config.get(act).clearListeners(s)
            s.stop()
        }

        /** Nearest rank: the smallest value with at least [p] % of the [n] sorted values at or below it. */
        private fun rank(n: Int, p: Int): Int = ((n * p + 99) / 100 - 1).coerceIn(0, n - 1)

        private fun ms(ns: Long): String = String.format(I18n.locale, "%.1f", ns / 1_000_000.0)

        private fun mb(kb: String?): Long = (kb?.toLongOrNull() ?: 0L) / 1024

        private fun fill(tpl: String, vararg v: Any): String {
            var s = tpl
            for (i in v.indices) s = s.replace("{$i}", v[i].toString())
            return s
        }
    }
}
