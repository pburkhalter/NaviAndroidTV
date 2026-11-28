package ch.pburkhalter.navitv.debug

import android.app.Activity
import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import ch.pburkhalter.navitv.data.Config
import java.util.Arrays

/**
 * "Neu gezeichnete Bereiche" (config `debug.dirtyRegions`): what each frame of the activity's window redraws, as short
 * magenta flashes (150 ms fade). HWUI's own `debug.hwui.show_dirty_regions` shows nothing without EGL partial updates
 * (the emulator) and needs a system property; this works everywhere and shows what Navi's views damage.
 *
 * The activity's root view group reports every descendant that invalidates or changes a RenderNode property
 * (`onDescendantInvalidated`, also for the fairy's moves) to [damaged]: one null check while off. That view's bounds in
 * window coordinates (with its transforms) are what HWUI repaints for it; a moved view also damages its old place,
 * which is the flash of the frame before. The flashes are drawn in a sub-window of their own (full screen, neither
 * focusable nor touchable), so they do not damage the measured window; it draws only while a flash fades and is idle
 * (0 frames) when nothing changes. The perf plate shows the share of the screen redrawn in the last second.
 * While flashes fade, their window's frames share the process's RenderThread (and the screen's composition) with the
 * measured window: frame times and CPU of the perf plate are honest only with this view off.
 */
class DirtyRegions private constructor(private val act: Activity) {
    /** False after [detach]: a config change already posted must not start it again. */
    private var attached = true
    private var flashes: Flashes? = null
    private val decor: View get() = act.window.decorView
    // Flashes: window rects (left, top, right, bottom) and their times, oldest first.
    private val rects = FloatArray(MAX * 4)
    private val times = LongArray(MAX)
    private var count = 0
    private val r = RectF()
    // The window in cells of CELL px: the cells redrawn since the perf plate last asked ([takeCoverage]).
    private var cols = 0
    private var rows = 0
    private var cells = BooleanArray(0)
    private var marked = 0

    private fun sync() {
        if (attached && Config.get(act).debugDirtyRegions) start() else stop()
    }

    private fun start() {
        if (flashes != null) return
        // A sub-window needs the activity window's token: once it is there.
        if (decor.windowToken == null) { decor.post { if (flashes == null) sync() }; return }
        val v = Flashes(act)
        val lp = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT).apply {
            token = decor.windowToken
            gravity = Gravity.TOP or Gravity.START
            title = "NaviDirty"
            windowAnimations = 0
        }
        try {
            act.windowManager.addView(v, lp)
            flashes = v
            active = this
        } catch (e: Exception) { Log.w(TAG, "flashes not shown: ${e.message}") }
    }

    private fun stop() {
        val v = flashes ?: return
        flashes = null
        if (active === this) active = null
        count = 0
        marked = 0
        cols = 0
        try { act.windowManager.removeViewImmediate(v) } catch (e: Exception) { Log.w(TAG, "flashes: ${e.message}") }
    }

    /** [target]'s bounds in window coordinates become a flash (main thread, from the root's onDescendantInvalidated). */
    private fun record(target: View) {
        val v = flashes ?: return
        if (target.width == 0 || target.height == 0) return
        r.set(0f, 0f, target.width.toFloat(), target.height.toFloat())
        var cur = target
        while (true) {
            val m = cur.matrix
            if (!m.isIdentity) m.mapRect(r)
            r.offset(cur.left.toFloat(), cur.top.toFloat())
            val p = cur.parent as? View ?: break
            r.offset(-p.scrollX.toFloat(), -p.scrollY.toFloat())
            cur = p
        }
        val w = decor.width
        val h = decor.height
        if (cur !== decor || !r.intersect(0f, 0f, w.toFloat(), h.toFloat())) return
        mark(w, h)
        val now = SystemClock.uptimeMillis()
        // The same view often reports twice in a frame (translation X and Y): one flash.
        if (count > 0 && times[count - 1] == now && same(count - 1)) return
        if (count == MAX) return // the screen is all flashes anyway
        rects[count * 4] = r.left
        rects[count * 4 + 1] = r.top
        rects[count * 4 + 2] = r.right
        rects[count * 4 + 3] = r.bottom
        times[count] = now
        count++
        v.invalidate()
    }

    private fun same(i: Int) = rects[i * 4] == r.left && rects[i * 4 + 1] == r.top && rects[i * 4 + 2] == r.right && rects[i * 4 + 3] == r.bottom

    /** Marks the cells under [r] as redrawn in this second. */
    private fun mark(w: Int, h: Int) {
        if (cols == 0) {
            cols = (w + CELL - 1) / CELL
            rows = (h + CELL - 1) / CELL
            if (cells.size != cols * rows) cells = BooleanArray(cols * rows) else Arrays.fill(cells, false)
            marked = 0
        }
        if (marked == cells.size) return
        val c0 = (r.left / CELL).toInt()
        val c1 = minOf(((r.right - 1f) / CELL).toInt(), cols - 1)
        val r0 = (r.top / CELL).toInt()
        val r1 = minOf(((r.bottom - 1f) / CELL).toInt(), rows - 1)
        for (y in r0..r1) {
            val row = y * cols
            for (x in c0..c1) if (!cells[row + x]) { cells[row + x] = true; marked++ }
        }
    }

    /** The redrawn share of the window since the last call, in % (rounded up to whole cells), and starts again. */
    private fun coverage(): Int {
        if (cols == 0 || cells.isEmpty()) return 0
        val pct = (marked * 100 + cells.size / 2) / cells.size
        if (marked > 0) { Arrays.fill(cells, false); marked = 0 }
        return pct
    }

    /** The flashes' own window content: draws the live flashes, fading; asks for frames only while one is left. */
    private inner class Flashes(ctx: Context) : View(ctx) {
        // SRC: overlapping fills replace each other instead of adding up (a hovering fairy damages the same place
        // with several sprites every frame; blended, the flashes hid her under solid magenta).
        private val fill = Paint().apply { color = COLOR; style = Paint.Style.FILL; blendMode = BlendMode.SRC }
        private val rim = Paint().apply { color = COLOR; style = Paint.Style.STROKE; strokeWidth = 2f }

        init { isFocusable = false }

        override fun onDraw(canvas: Canvas) {
            val now = SystemClock.uptimeMillis()
            // Fills first, oldest to newest (the newest wins where they overlap), dropping the faded ones; then rims.
            var kept = 0
            for (i in 0 until count) {
                val age = now - times[i]
                if (age >= FADE_MS) continue
                if (kept != i) {
                    System.arraycopy(rects, i * 4, rects, kept * 4, 4)
                    times[kept] = times[i]
                }
                fill.alpha = (FILL_ALPHA * fade(age)).toInt()
                canvas.drawRect(rects[kept * 4], rects[kept * 4 + 1], rects[kept * 4 + 2], rects[kept * 4 + 3], fill)
                kept++
            }
            count = kept
            for (i in 0 until kept) {
                rim.alpha = (255 * fade(now - times[i])).toInt()
                canvas.drawRect(rects[i * 4] + 1f, rects[i * 4 + 1] + 1f, rects[i * 4 + 2] - 1f, rects[i * 4 + 3] - 1f, rim)
            }
            if (kept > 0) postInvalidateOnAnimation()
        }

        private fun fade(age: Long): Float = 1f - age.toFloat() / FADE_MS
    }

    companion object {
        private const val TAG = "NaviDirty"
        /** Flashes alive at once (150 ms ≈ 8 frames); more only when the whole screen flashes anyway. */
        private const val MAX = 1024
        private const val FADE_MS = 150L
        private const val COLOR = 0xFFFF00FF.toInt()
        private const val FILL_ALPHA = 77 // 30 %
        /** Cell size (px) for the redrawn share: 80 × 45 cells on 1920 × 1080. */
        private const val CELL = 24

        private val sessions = HashMap<Activity, DirtyRegions>()
        /** The started activity that shows flashes; null = off (the root's hook returns at once). */
        private var active: DirtyRegions? = null

        /**
         * From the activity root's `onDescendantInvalidated(child, target)` (main thread): [target] invalidated or
         * changed a RenderNode property. One null check while the setting is off.
         */
        fun damaged(root: View, target: View) {
            val s = active ?: return
            if (root.rootView === s.decor) s.record(target)
        }

        /** Redrawn share of [act]'s window in % since the last call; -1 while the setting is off. */
        fun takeCoverage(act: Activity): Int = active?.takeIf { it.act === act }?.coverage() ?: -1

        fun attach(act: Activity) {
            if (sessions.containsKey(act)) return
            val s = DirtyRegions(act)
            sessions[act] = s
            Config.get(act).onChange(s) { s.sync() }
            s.sync()
        }

        fun detach(act: Activity) {
            val s = sessions.remove(act) ?: return
            s.attached = false
            Config.get(act).clearListeners(s)
            s.stop()
        }
    }
}
