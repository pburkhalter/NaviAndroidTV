package ch.pburkhalter.navitv.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.graphics.Rect
import android.util.Log
import ch.pburkhalter.navitv.core.Bg
import android.util.LruCache
import ch.pburkhalter.navitv.core.net.Http
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.math.max

/**
 * Remote images (Jellyfin art, channel logos): fetched on a worker thread (http(s), content:// from another app's
 * provider, e.g. the Swisscom TV library's logo files, or `asset:<path>` from Navi's own assets), decoded straight to
 * the display size with a centre crop, into
 * HARDWARE bitmaps (GPU memory only). Opaque art may decode as RGB_565 (low-RAM policy) to halve the memory.
 *
 * Own two threads, newest request first: the pictures of the page on screen never wait behind older or prefetched
 * ones, nor behind slow plugin calls on [Bg.io]. Downloaded bytes are kept on disk ([DiskCache], [DISK_BYTES]).
 */
object Images {
    private const val TAG = "NaviImages"
    private const val MAX_BYTES = 24 * 1024 * 1024
    private const val DISK_BYTES = 40L * 1024 * 1024
    /** The largest picture downloaded (a 4K backdrop JPEG is ≈ 2 MB); a bigger answer fails while it is read. */
    private const val DOWNLOAD_BYTES = 12L * 1024 * 1024
    @Volatile private var app: Context? = null
    @Volatile private var contentLogged = false

    /** Needed for asset: and content:// images and the disk cache (call once, e.g. in the activity's onCreate). */
    fun init(ctx: Context) { app = ctx.applicationContext }

    @Volatile private var disk: DiskCache? = null

    private fun disk(ctx: Context): DiskCache = disk ?: synchronized(this) {
        disk ?: DiskCache(java.io.File(ctx.applicationContext.cacheDir, "img"), DISK_BYTES).also { disk = it }
    }

    /** Last in, first out: the newest request (the page on screen) is decoded next. */
    private class Lifo : LinkedBlockingDeque<Runnable>() {
        override fun offer(e: Runnable): Boolean = offerFirst(e)
    }

    private val loader = ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, Lifo()) { r ->
        Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
            r.run()
        }, "navi-img")
    }.apply { allowCoreThreadTimeOut(true) }

    private val cache = object : LruCache<String, Bitmap>(MAX_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    /** A [load] that is still waiting; [cancel] drops it (a recycled cell shows another item now). Main thread. */
    class Request internal constructor(internal val key: String, internal val cb: (Bitmap?) -> Unit) {
        fun cancel() = Images.cancel(this)
    }

    /** One fetch and the requests waiting for it; [cancelled] when none is left (the fetch is skipped). */
    private class Job(val url: String, val w: Int, val h: Int, val fit: Boolean, val alignX: Float, val blur: Boolean) {
        val waiters = ArrayList<Request>(2)
        @Volatile var cancelled = false
    }

    private val pending = HashMap<String, Job>()

    /**
     * Loads [url] cropped to exactly [w]x[h] px ([alignX]: which part of a wider picture stays, 0 its left edge, 0.5 its
     * middle, 1 its right edge), or with [fit] scaled to fit inside w x h keeping transparency (logos).
     * [cb] runs on the main thread (immediately when cached: then the result is null). The returned request can be
     * cancelled; a fetch nobody waits for any more is not made (fast scrolling queues no pictures that scrolled away).
     */
    fun load(url: String, w: Int, h: Int, fit: Boolean = false, alignX: Float = 0.5f, blur: Boolean = false, cb: (Bitmap?) -> Unit): Request? {
        val key = "$url|$w|$h|$fit|$alignX|$blur"
        cache.get(key)?.let { cb(it); return null }
        val r = Request(key, cb)
        pending[key]?.let { it.waiters += r; it.cancelled = false; return r }
        val job = Job(url, w, h, fit, alignX, blur)
        job.waiters += r
        pending[key] = job
        run(key, job)
        return r
    }

    private fun run(key: String, job: Job) {
        loader.execute {
            if (job.cancelled) {
                // Nobody waits any more: not fetched. Someone who asked meanwhile gets it fetched after all.
                Bg.main.post {
                    if (pending[key] !== job) return@post
                    if (job.waiters.isEmpty()) pending.remove(key) else { job.cancelled = false; run(key, job) }
                }
                return@execute
            }
            val bmp = try { fetch(job.url, job.w, job.h, job.fit, job.alignX, job.blur) } catch (e: Exception) { Log.d(TAG, "load failed: ${e.message}"); null }
            Bg.main.post {
                if (bmp != null) cache.put(key, bmp)
                if (pending[key] === job) pending.remove(key)
                job.waiters.toList().forEach { it.cb(bmp) }
            }
        }
    }

    private fun cancel(r: Request) {
        val job = pending[r.key] ?: return
        job.waiters.remove(r)
        if (job.waiters.isEmpty()) job.cancelled = true
    }


    fun trim() = cache.trimToSize(MAX_BYTES / 4)

    /** Prefix of an image shipped in Navi's assets, e.g. `asset:sources/ps5_card.jpg`. */
    const val ASSET = "asset:"

    /**
     * Prefix of a picture in Navi's own files, e.g. `file:/data/…/weather/day-clear.jpg#<stamp>`: what follows `#` is no
     * part of the path, only of the address (a replaced file gets a new stamp, so it is decoded anew, not taken from the
     * cache).
     */
    const val FILE = "file:"

    /** Prefix of an installed app's own picture, e.g. `app:<package>`: its TV banner, else its icon ([Apps.pictureBytes]). */
    const val APP = "app:"

    /**
     * Prefix of a picture the design names (`art:lake`, `art:tile/3`: the demo data names its pictures so, content/ knows
     * no design); [art] says which asset that is.
     */
    const val ART = "art:"
    /** After [ART]: the i-th picture of the design's card cycle (`art:tile/3`). */
    const val ART_TILE = "tile/"

    /** The asset path an `art:` name stands for (set by [ch.pburkhalter.navitv.theme.Theme.get]; any thread), or null. */
    @Volatile var art: (String) -> String? = { null }

    fun clear() = cache.evictAll()

    /** Bytes of decoded pictures the cache holds (for the trim log). */
    val cachedBytes: Int get() = cache.size()

    /**
     * The bytes of an http(s) picture: from the disk cache, else downloaded (and kept). Null when the server has none.
     * Blocking, worker threads only.
     */
    internal fun bytes(ctx: Context, url: String): ByteArray? {
        val cache = disk(ctx)
        cache.get(url)?.let { return it }
        val r = Http.get(url, timeoutMs = 8000, maxBytes = DOWNLOAD_BYTES)
        if (!r.ok || r.body.isEmpty()) return null
        cache.put(url, r.body)
        return r.body
    }

    /**
     * What to decode for [url]: `asset:<path>`, `art:<name>` ([art]), `file:<path>`, content:// or http(s) (through [bytes]: the disk
     * cache). The one resolver of picture addresses (pages, the player's poster, the item backgrounds). Blocking,
     * worker threads only.
     */
    internal fun source(ctx: Context, url: String): ImageDecoder.Source? = when {
        // Asset images (console art, demo content) are small: read them whole, then decode like any other.
        url.startsWith(ASSET) -> ImageDecoder.createSource(ByteBuffer.wrap(ctx.assets.open(url.removePrefix(ASSET)).use { it.readBytes() }))
        url.startsWith(ART) -> art(url.removePrefix(ART))?.let { source(ctx, ASSET + it) }
        url.startsWith(FILE) -> ImageDecoder.createSource(java.io.File(url.removePrefix(FILE).substringBefore('#')))
        url.startsWith(APP) -> Apps.pictureBytes(ctx, url.removePrefix(APP))?.let { ImageDecoder.createSource(ByteBuffer.wrap(it)) }
        url.startsWith("content://") -> ImageDecoder.createSource(ctx.contentResolver, Uri.parse(url))
        else -> bytes(ctx, url)?.let { ImageDecoder.createSource(ByteBuffer.wrap(it)) }
    }

    /**
     * [url] decoded and cropped to [w] x [h] px like [load], but not kept in the memory cache (the player's poster: a
     * large picture that is gone a few seconds later). Blocking, worker threads only.
     */
    internal fun decodeUncached(ctx: Context, url: String, w: Int, h: Int): Bitmap? = source(ctx, url)?.let { decode(it, w, h, fit = false) }

    private fun fetch(url: String, w: Int, h: Int, fit: Boolean, alignX: Float, blur: Boolean): Bitmap? {
        val content = url.startsWith("content://")
        val src = source(app ?: return null, url) ?: return null
        val bmp = try {
            if (blur) decode(src, maxOf(1, w / 8), maxOf(1, h / 8), false, alignX, mutable = true)
                .also { Backgrounds.blurSmall(it, 4, 3) }
            else decode(src, w, h, fit, alignX)
        } catch (e: Exception) {
            if (content) Log.w(TAG, "content image ${Uri.parse(url).authority}: ${e.javaClass.simpleName} ${e.message}")
            throw e
        }
        if (content && !contentLogged) {
            contentLogged = true
            Log.i(TAG, "content image ok: ${Uri.parse(url).authority} → ${bmp.width}x${bmp.height}")
        }
        return bmp
    }

    private fun decode(src: ImageDecoder.Source, w: Int, h: Int, fit: Boolean, alignX: Float = 0.5f, mutable: Boolean = false): Bitmap =
        if (!fit) cover(src, w, h, alignX, hardware = !mutable, mutable = mutable)
        else ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            allocate(dec, !mutable, mutable)
            val f = minOf(1f, minOf(w / info.size.width.toFloat(), h / info.size.height.toFloat()))
            dec.setTargetSize(maxOf(1, (info.size.width * f).toInt()), maxOf(1, (info.size.height * f).toInt()))
        }

    private fun allocate(dec: ImageDecoder, hardware: Boolean, mutable: Boolean) {
        if (hardware) {
            dec.allocator = ImageDecoder.ALLOCATOR_HARDWARE
            dec.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
        } else {
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            dec.isMutableRequired = mutable
        }
    }

    /**
     * [src] covering [w] × [h]: scaled to cover, cut to the size ([alignX] 0 = the picture's left edge, 0.5 = centred).
     * The one place that cuts a decoded picture (cards, page backgrounds, colour fields, the API's image proxy).
     * A software bitmap unless [hardware]; [mutable] only for a software one.
     */
    internal fun cover(src: ImageDecoder.Source, w: Int, h: Int, alignX: Float = 0.5f, hardware: Boolean = false,
                       mutable: Boolean = false): Bitmap {
        val legacy = android.os.Build.VERSION.SDK_INT < 31
        val whole = ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            // Before Android 12 the cut is made below, in software.
            allocate(dec, hardware && !legacy, mutable)
            val s = max(w / info.size.width.toFloat(), h / info.size.height.toFloat())
            val tw = max(w, ceil(info.size.width * s).toInt())
            val th = max(h, ceil(info.size.height * s).toInt())
            dec.setTargetSize(tw, th)
            if (!legacy) {
                val x = ((tw - w) * alignX.coerceIn(0f, 1f)).toInt()
                val y = (th - h) / 2
                dec.crop = Rect(x, y, x + w, y + h)
            }
        }
        if (!legacy) return whole
        // Before Android 12 ImageDecoder's crop of a scaled picture leaves half of it empty (seen on the Android 10
        // emulator, either GPU mode, software and hardware bitmaps alike; Android 11 not tried, it goes this way too).
        val x = ((whole.width - w) * alignX.coerceIn(0f, 1f)).toInt()
        val y = (whole.height - h) / 2
        val cut = if (whole.width == w && whole.height == h) whole
            else Bitmap.createBitmap(whole, x, y, w, h).also { if (it !== whole) whole.recycle() }
        return when {
            hardware -> cut.copy(Bitmap.Config.HARDWARE, false)?.also { cut.recycle() } ?: cut
            mutable && !cut.isMutable -> cut.copy(Bitmap.Config.ARGB_8888, true).also { cut.recycle() }
            else -> cut
        }
    }
}
