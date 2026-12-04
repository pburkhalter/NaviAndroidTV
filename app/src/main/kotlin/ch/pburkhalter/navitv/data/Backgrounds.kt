package ch.pburkhalter.navitv.data

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt

/**
 * The pages' backgrounds ([ThemeArt]: the design's gradient with the page's art at 24 %), baked on a worker into
 * HARDWARE bitmaps (GPU memory only) at the size [ThemeArt.bakeScale] gives (Klar: two thirds of the screen, an item's
 * picture half; Fokus's blurred colour fields a third: they look the same and cost a fraction). The dark gradient behind
 * the subpages also gets a 1/8-size blurred copy for their glass. A few baked backgrounds are kept for page switches.
 */
object Backgrounds {
    /** The bakes of local art: one thread, ended after a minute without work. */
    private val baker = worker("navi-bake", 1)

    /**
     * The bakes of an item's own picture: their own two threads, never behind the network's queue on [Bg.io] (at the
     * start Fokus's first focus waited there behind Start's service calls). The picture is mostly in the disk cache
     * already (its card showed it); a fetch blocks only these.
     */
    private val itemBaker = worker("navi-bake-item", 2)

    /** [n] threads named [name] below the UI's priority (they are made from the main thread and would inherit its). */
    private fun worker(name: String, n: Int) = java.util.concurrent.ThreadPoolExecutor(n, n, 60,
        java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.LinkedBlockingQueue()) { r ->
        Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, name)
    }.apply { allowCoreThreadTimeOut(true) }

    const val TAG = "NaviBg"

    class Loaded(val key: String, val full: Bitmap, val blurred: Bitmap)

    private val cache = LinkedHashMap<String, Loaded>(4, 0.75f, true)
    /** Backgrounds of an item's own picture (a hero, details, an album, what plays): a few, apart from the pages'. */
    private val items = LinkedHashMap<String, Loaded>(4, 0.75f, true)

    /**
     * Keeps the pages' backgrounds (≈ 3.7 MB of GPU memory each), so a page switch never bakes again. Evicted ones are
     * recycled at once when nothing shows them: HARDWARE bitmaps free their GPU memory only on recycle() or after a GC,
     * and the small Java heap rarely triggers one — before this, decoded backgrounds piled up to ~85 MB of GPU memory
     * after a few page rounds. Item backgrounds change with every hero or track: they have their own budget of
     * [ITEM_BYTES] (at least two), so they never push a page's art (Start's) out; Fokus's small fields fit one per Start
     * card and a page's, so moving along Start never bakes a card's field twice.
     */
    private fun remember(l: Loaded, item: Boolean) {
        val map = if (item) items else cache
        // The same key baked twice (should not happen with [loading]): the older one is freed, not leaked.
        map.put(l.key, l)?.takeIf { it.full !== l.full }?.let { release(it) }
        fun full() = if (map === items) map.size > 2 && map.values.sumOf { bytes(it) } > ITEM_BYTES else map.size > MAX
        while (full()) {
            val victim = map.keys.firstOrNull { it != l.key } ?: break
            map.remove(victim)?.let { release(it) }
        }
    }

    private fun bytes(l: Loaded): Long = l.full.width.toLong() * l.full.height * 4

    private const val MAX = 5
    /** Klar: two of its half-screen item backgrounds; Fokus: six of its third-screen fields. */
    private const val ITEM_BYTES = 6L * 1024 * 1024

    /** The blurred copy of a background no glass samples (the design's pages): one shared pixel, never recycled. */
    private val NO_BLUR: Bitmap by lazy { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }

    /** Asks the UI whether a bitmap is still drawn (on screen, fading out, or the blurred copy glass samples). */
    var inUse: (Bitmap) -> Boolean = { false }

    private fun release(l: Loaded) {
        // A crossfade may still draw it: retry after the longest fade.
        Bg.main.postDelayed({
            if (cache.values.any { it.full === l.full } || items.values.any { it.full === l.full }) return@postDelayed // decoded again meanwhile
            if (inUse(l.full)) { release(l); return@postDelayed } // still on screen: try again later
            l.full.recycle()
            if (l.blurred !== NO_BLUR && !inUse(l.blurred)) l.blurred.recycle()
        }, 3500)
    }

    /** How many decoded backgrounds are kept (page art and item pictures; for the trim log). */
    val cachedCount: Int get() = cache.size + items.size

    /** An already decoded image, or null. */
    fun cached(key: String): Loaded? = cache[key] ?: items[key]

    /** Memory pressure or Navi hidden: keep only [keep] (the image on screen, Start's). */
    fun trim(keep: Collection<String>) {
        for (map in listOf(cache, items)) map.keys.filter { it !in keep }.toList().forEach { k -> map.remove(k)?.let { release(it) } }
    }

    /** Keys being baked and who waits for them (one bake per key, however often it is asked meanwhile). */
    private val loading = HashMap<String, MutableList<(Loaded) -> Unit>>()

    /** Shows [key] ([cb] on the main thread, at once when baked already). */
    fun load(ctx: Context, key: String, screenW: Int, screenH: Int, cb: (Loaded) -> Unit) {
        cached(key)?.let { cb(it); return }
        loading[key]?.let { it += cb; return }
        loading[key] = mutableListOf(cb)
        val app = ctx.applicationContext
        val item = ThemeArt.isItem(key)
        val blur = ThemeArt.needsBlur(key)
        val th = Theme.get(app)
        val scale = ThemeArt.bakeScale(th, key)
        val w = maxOf(1, (screenW * scale).toInt())
        val h = maxOf(1, (screenH * scale).toInt())
        // Local work (the art from the assets, the gradient) on its own thread, never behind the network on [Bg.io]
        // (back from another app, every page but Start bakes again while the pages ask their services); an item's own
        // picture may have to be fetched, so it has threads of its own.
        (if (item) itemBaker else baker).execute {
            try {
                val t0 = System.nanoTime()
                val sw = ThemeArt.bake(app, th, key, w, h)
                val small = if (blur) Bitmap.createScaledBitmap(sw, maxOf(1, w / 8), maxOf(1, h / 8), true) else null
                val full = sw.copy(Bitmap.Config.HARDWARE, false) ?: sw
                if (full !== sw) sw.recycle()
                val blurred = small?.let { s -> s.copy(Bitmap.Config.ARGB_8888, true).also { s.recycle(); boxBlur(it, 4, 3) } } ?: NO_BLUR
                Log.i(TAG, "bg $key ${(System.nanoTime() - t0) / 1_000_000} ms")
                Bg.main.post {
                    val l = Loaded(key, full, blurred)
                    remember(l, item)
                    loading.remove(key)?.forEach { it(l) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "bg $key failed", e)
                Bg.main.post { loading.remove(key) }
            }
        }
    }

    /** [boxBlur] for a small image of a bake (a cover's colour field: 24²). */
    fun blurSmall(b: Bitmap, r: Int, passes: Int) = boxBlur(b, r, passes)

    /** Separable box blur, [passes] times (≈ Gaussian). Runs once on a 240x135 image. */
    private fun boxBlur(b: Bitmap, r: Int, passes: Int) {
        val w = b.width
        val h = b.height
        val src = IntArray(w * h)
        val tmp = IntArray(w * h)
        b.getPixels(src, 0, w, 0, 0, w, h)
        repeat(passes) {
            blurLine(src, tmp, w, h, r, true)
            blurLine(tmp, src, w, h, r, false)
        }
        b.setPixels(src, 0, w, 0, 0, w, h)
    }

    private fun blurLine(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val outer = if (horizontal) h else w
        val inner = if (horizontal) w else h
        val div = 2 * r + 1
        for (o in 0 until outer) {
            var sr = 0; var sg = 0; var sb = 0
            fun px(i: Int): Int {
                val c = i.coerceIn(0, inner - 1)
                return if (horizontal) src[o * w + c] else src[c * w + o]
            }
            for (i in -r..r) { val p = px(i); sr += (p shr 16) and 255; sg += (p shr 8) and 255; sb += p and 255 }
            for (i in 0 until inner) {
                val out = (0xFF shl 24) or ((sr / div) shl 16) or ((sg / div) shl 8) or (sb / div)
                if (horizontal) dst[o * w + i] = out else dst[i * w + o] = out
                val pa = px(i + r + 1)
                val pr = px(i - r)
                sr += ((pa shr 16) and 255) - ((pr shr 16) and 255)
                sg += ((pa shr 8) and 255) - ((pr shr 8) and 255)
                sb += (pa and 255) - (pr and 255)
            }
        }
    }
}
