package ch.pburkhalter.navitv.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.Log
import android.view.View
import ch.pburkhalter.navitv.core.Bg
import org.json.JSONArray
import java.io.File

/**
 * Soft "neon" focus glow around a rounded card, baked once per (radius, spread) on the CPU with a real blur, then
 * drawn as a 9-slice from a small GPU bitmap. No runtime blur, and because the slices fit inside the view's glow
 * padding, the glow never gets clipped into hard edges. Cards on screen bake theirs on a worker ahead of their first
 * focus ([prewarm]), so a focus step only draws. Never baked on the main thread: a glow drawn before its bake is ready
 * (a card focused at once) is left out of that frame and its view drawn again once the worker has it. So that this
 * practically never shows, the glows the pages asked for are kept when the activity stops ([remember]) and baked
 * again when the next one is created ([warm]): a cold start's first key and a view opened for the first time find
 * theirs baked. (Listing them by hand would miss every control whose height a layout changes.)
 */
object Glow {
    /** A baked glow; [centre]: its centre slice holds anything (it is stretched over the whole card when drawn). */
    private class Baked(val bmp: Bitmap, val centre: Boolean)

    /** Guarded by itself: [prewarm] fills it from a worker. */
    private val cache = HashMap<Long, Baked>()
    private val pending = HashSet<Long>()
    /** Views that drew without a glow still being baked: drawn again when it is there (guarded by [cache]). */
    private val waiting = HashMap<Long, MutableList<View>>()
    /** One glow's measures, as [remember] keeps them. */
    private class Spec(val radius: Float, val spread: Int, val color: Int)
    /** The glows asked for since [warm], for [remember] (guarded by [cache]). */
    private val used = LinkedHashMap<Long, Spec>()
    private val src = Rect()
    private val dst = RectF()
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val xs = IntArray(4)
    private val dx = FloatArray(4)
    private val dy = FloatArray(4)

    /** Edge of one corner slice: radius + spread. */
    private fun slice(radius: Float, spread: Int) = radius.toInt() + spread

    private fun key(radius: Float, spread: Int, color: Int) =
        (radius.toInt().toLong() shl 40) or (spread.toLong() shl 32) or (color.toLong() and 0xFFFFFFFFL)

    private fun baked(radius: Float, spread: Int, color: Int): Baked {
        val key = key(radius, spread, color)
        synchronized(cache) { cache[key] }?.let { return it }
        val made = bake(radius, spread, color)
        synchronized(cache) {
            // Baked meanwhile on the other thread: keep the first one.
            cache[key]?.let { if (it.bmp !== made.bmp) made.bmp.recycle(); return it }
            cache[key] = made
        }
        return made
    }

    private fun bake(radius: Float, spread: Int, color: Int): Baked {
        val k = slice(radius, spread)
        val size = 2 * k + 2
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        val r = RectF(spread.toFloat(), spread.toFloat(), (size - spread).toFloat(), (size - spread).toFloat())
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; this.color = color }
        // Like the owner's button template: brightest right at the rim, fading evenly outwards and into the glass.
        // A wide soft layer and a tight hot layer, both centred on the card edge (no separate inner band).
        p.strokeWidth = spread * 0.30f
        p.maskFilter = BlurMaskFilter(spread * 0.42f, BlurMaskFilter.Blur.NORMAL)
        p.alpha = 150
        c.drawRoundRect(r, radius, radius, p)
        p.strokeWidth = spread * 0.10f
        p.maskFilter = BlurMaskFilter(spread * 0.14f, BlurMaskFilter.Blur.NORMAL)
        p.alpha = 230
        c.drawRoundRect(r, radius, radius, p)
        // The centre slice (2 x 2 px) lies about a corner radius inside the rim. Where the blur has faded out there
        // (alpha ≤ 1/255: most cards), it is not drawn; small corners under a wide glow (52 dp pills: 5/255) keep it.
        var centre = 0
        for (y in k until k + 2) for (x in k until k + 2) centre = maxOf(centre, b.getPixel(x, y) ushr 24)
        val hw = b.copy(Bitmap.Config.HARDWARE, false) ?: b
        if (hw !== b) b.recycle()
        return Baked(hw, centre > 1)
    }

    /**
     * Bakes the glow for a card shown now on a worker (blur and GPU upload), before its first focus needs it; [then] is
     * drawn again once it is baked.
     */
    fun prewarm(radius: Float, spread: Int, color: Int, then: View? = null) {
        val key = key(radius, spread, color)
        synchronized(cache) {
            if (!used.containsKey(key)) used[key] = Spec(radius, spread, color)
            if (cache.containsKey(key)) return
            then?.let { waiting.getOrPut(key) { ArrayList(2) } += it }
            if (!pending.add(key)) return
        }
        Bg.cpu.execute {
            try { baked(radius, spread, color) } finally {
                val views = synchronized(cache) { pending.remove(key); waiting.remove(key) }
                views?.forEach { it.postInvalidateOnAnimation() }
            }
        }
    }

    /**
     * Bakes on a worker the glows the pages asked for while the last activity ran ([remember]); the activity's
     * onCreate, before its pages are built.
     */
    fun warm(ctx: Context) {
        val app = ctx.applicationContext
        synchronized(cache) { used.clear() }
        Bg.cpu.execute {
            val f = File(app.cacheDir, FILE)
            val list = try { if (f.isFile) JSONArray(f.readText()) else null } catch (e: Exception) { null }
                ?: return@execute
            val t0 = SystemClock.uptimeMillis()
            for (i in 0 until list.length()) {
                val a = list.optJSONArray(i) ?: continue
                try { baked(a.getDouble(0).toFloat(), a.getInt(1), a.getInt(2)) } catch (e: Exception) { Log.d(TAG, "glow $a: ${e.message}") }
            }
            Log.i(TAG, "${list.length()} glows baked ahead in ${SystemClock.uptimeMillis() - t0} ms")
        }
    }

    /** Keeps the glows asked for since [warm] (a small file in the cache, written on a worker): activity stop. */
    fun remember(ctx: Context) {
        val specs = synchronized(cache) { used.values.toList() }.take(MAX_KEPT)
        if (specs.isEmpty()) return
        val app = ctx.applicationContext
        Bg.cpu.execute {
            val list = JSONArray().apply { specs.forEach { put(JSONArray().put(it.radius.toDouble()).put(it.spread).put(it.color)) } }
            try { File(app.cacheDir, FILE).writeText(list.toString()) } catch (e: Exception) { Log.d(TAG, "glows not kept: ${e.message}") }
        }
    }

    private const val TAG = "NaviGlow"
    private const val FILE = "glows.json"
    /** At most this many glows are kept (a page set uses about a dozen). */
    private const val MAX_KEPT = 48

    /**
     * Draws the glow around [card] (the visible card rect); it extends [spread] px beyond it. Not baked yet: nothing
     * this frame, the bake is asked for and [view] drawn again when it is done.
     */
    fun draw(canvas: Canvas, card: RectF, radius: Float, spread: Int, color: Int, view: View, alpha: Int = 255) {
        val g = synchronized(cache) { cache[key(radius, spread, color)] } ?: run {
            Log.d(TAG, "glow ${radius.toInt()}/$spread not baked yet: drawn when it is")
            return prewarm(radius, spread, color, view)
        }
        val bmp = g.bmp
        val k = slice(radius, spread)
        val size = bmp.width
        val l = card.left - spread
        val t = card.top - spread
        val rr = card.right + spread
        val bb = card.bottom + spread
        xs[0] = 0; xs[1] = k; xs[2] = k + 2; xs[3] = size
        val ys = xs
        dx[0] = l; dx[1] = l + k; dx[2] = rr - k; dx[3] = rr
        dy[0] = t; dy[1] = t + k; dy[2] = bb - k; dy[3] = bb
        paint.alpha = alpha
        for (i in 0 until 3) for (j in 0 until 3) {
            // An empty centre would be stretched over the card's interior: one more full-card fill for nothing.
            if (i == 1 && j == 1 && !g.centre) continue
            if (dx[i + 1] <= dx[i] || dy[j + 1] <= dy[j]) continue
            src.set(xs[i], ys[j], xs[i + 1], ys[j + 1])
            dst.set(dx[i], dy[j], dx[i + 1], dy[j + 1])
            canvas.drawBitmap(bmp, src, dst, paint)
        }
    }
}
