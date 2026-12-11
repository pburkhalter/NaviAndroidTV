package ch.pburkhalter.navitv.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.core.Trickplay
import ch.pburkhalter.navitv.core.net.Http
import ch.pburkhalter.navitv.ui.kit.RoundImage
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** The scrubbing preview's picture (G3, draft g3-spulen-vorschau): rounded, with a light rim. */
internal class PreviewView(ctx: Context, private val st: Style) : View(ctx) {
    var bitmap: Bitmap? = null
        set(v) { if (v === field) return; field = v; invalidate() }
    private val round = RoundImage()
    private val placeholder = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B2740.toInt() }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = st.px(3f); color = st.light }
    private val r = RectF()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val inset = rim.strokeWidth / 2
        r.set(inset, inset, w - inset, h - inset)
    }

    override fun onDraw(c: Canvas) {
        val rad = st.px(14f)
        round.drawOr(c, bitmap, r, rad, placeholder)
        c.drawRoundRect(r, rad, rad, rim)
    }

    override fun hasOverlappingRendering() = false
}

/**
 * Pictures above the knob while scrubbing (owner 2026-11-29, G3): the library's trickplay tiles (Jellyfin: 10 × 10
 * pictures of 320 px in one JPEG, ≈ 20 MB as a whole bitmap) are fetched once each and only the one picture wanted is
 * decoded from its tile ([BitmapRegionDecoder]), as RGB 565 into a few reused bitmaps. At most [TILES] tiles are kept
 * (their decoders hold the compressed bytes); on one thread of its own, the newest position wins. Without trickplay
 * data nothing shows and the bar works as before. Main thread, except the decoding.
 */
internal class TrickplayPreview(private val view: PreviewView, private val st: Style) {
    private var tp: Trickplay? = null
    private var headers: Map<String, String> = emptyMap()
    /** Which source's pictures: a picture of another one is never shown. */
    @Volatile private var gen = 0
    @Volatile private var wanted = -1
    private var shownIndex = -1
    private val pending = AtomicBoolean(false)
    private val main = Handler(Looper.getMainLooper())
    /** Bitmaps the view no longer shows (decoded into again). */
    private val free = ConcurrentLinkedQueue<Bitmap>()
    /** Tile → its decoder, least recently used first (worker only). */
    private val tiles = LinkedHashMap<Int, BitmapRegionDecoder>(TILES + 1, 0.75f, true)
    private val failed = HashSet<Int>()
    private var tilesGen = -1

    /** Previews exist for the stream that plays. */
    val available: Boolean get() = tp != null

    /** The stream's previews ([t] null: none); the same tiles again keep what was fetched. */
    fun bind(t: Trickplay?, h: Map<String, String>) {
        if (t?.tileUrl == tp?.tileUrl && t?.intervalMs == tp?.intervalMs) { tp = t; headers = h; return }
        gen++
        tp = t
        headers = h
        wanted = -1
        shownIndex = -1
        hide()
        view.bitmap = null
        free.clear()
        if (t == null) { exec.execute { dropTiles() }; return }
        val lp = view.layoutParams as FrameLayout.LayoutParams
        val height = st.ipx(WIDTH * (if (t.width > 0 && t.height > 0) t.height.toFloat() / t.width else 9f / 16f))
        lp.width = st.ipx(WIDTH)
        lp.height = height
        lp.topMargin = st.ipx(BOTTOM - ControlBar.LIFT) - height
        view.layoutParams = lp
    }

    /** Shows the picture at [posMs] centred over [knobX] (screen px; kept inside the margins). */
    fun show(posMs: Long, knobX: Float) {
        val t = tp ?: return
        val w = st.px(WIDTH)
        view.translationX = knobX.coerceIn(st.px(st.margin) + w / 2, st.px(st.right) - w / 2) - w / 2
        val i = (posMs / t.intervalMs).toInt().coerceIn(0, t.count - 1)
        if (i == shownIndex) { if (view.bitmap != null) view.visibility = View.VISIBLE; return }
        wanted = i
        if (pending.compareAndSet(false, true)) { val g = gen; exec.execute { work(g) } }
    }

    fun hide() {
        wanted = -1
        if (view.visibility != View.GONE) view.visibility = View.GONE
    }

    /** Worker: the newest wanted picture. */
    private fun work(g: Int) {
        pending.set(false)
        val i = wanted
        val t = tp
        if (i < 0 || t == null || g != gen) return
        val bmp = try { decode(t, i, g) } catch (e: Exception) { Log.w(TAG, "trickplay: ${e.message}"); null } ?: return
        main.post {
            if (g != gen || wanted < 0) { free.offer(bmp); return@post }
            view.bitmap?.let { free.offer(it) }
            view.bitmap = bmp
            shownIndex = i
            view.visibility = View.VISIBLE
        }
    }

    /** Android 12 dropped the „shareable“ argument; before it there is only that form. */
    private fun regionDecoder(bytes: ByteArray): BitmapRegionDecoder =
        if (android.os.Build.VERSION.SDK_INT >= 31) BitmapRegionDecoder.newInstance(bytes, 0, bytes.size)
        else @Suppress("DEPRECATION") BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)

    private fun decode(t: Trickplay, i: Int, g: Int): Bitmap? {
        if (tilesGen != g) { dropTiles(); tilesGen = g }
        val per = t.columns * t.rows
        val n = i / per
        if (n in failed) return null
        val d = tiles[n] ?: run {
            val r = Http.get(t.url(n), headers, timeoutMs = 10_000, maxBytes = MAX_TILE_BYTES)
            if (!r.ok) { failed += n; Log.w(TAG, "trickplay tile $n: HTTP ${r.code}"); return null }
            regionDecoder(r.body).also { dec ->
                tiles[n] = dec
                while (tiles.size > TILES) tiles.remove(tiles.keys.first())?.recycle()
            }
        }
        if (g != gen) return null
        val w = d.width / t.columns
        val h = if (t.height > 0) t.height else w * 9 / 16
        val local = i % per
        val rect = Rect((local % t.columns) * w, (local / t.columns) * h, (local % t.columns + 1) * w, (local / t.columns + 1) * h)
        if (rect.bottom > d.height) return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
            inBitmap = free.poll()?.takeIf { it.width == w && it.height == h && !it.isRecycled }
        }
        return try { d.decodeRegion(rect, opts) } catch (e: IllegalArgumentException) { opts.inBitmap = null; d.decodeRegion(rect, opts) }
    }

    private fun dropTiles() {
        tiles.values.forEach { it.recycle() }
        tiles.clear()
        failed.clear()
    }

    companion object {
        private const val TAG = "NaviPlayer"
        /** The preview's width on the canvas (draft g3: 320). */
        const val WIDTH = 320f
        /** Canvas y of the preview's lower edge before the control bar's lift (draft g3: 856, the time under it). */
        const val BOTTOM = 860f
        /** Tiles kept (a Jellyfin tile of 320 px pictures: ≈ 0.3–0.6 MB of JPEG). */
        const val TILES = 2
        const val MAX_TILE_BYTES = 8L * 1024 * 1024

        /** One thread for every player (one plays at a time). */
        private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "navi-trickplay").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
    }
}
