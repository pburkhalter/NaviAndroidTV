package ch.pburkhalter.navitv.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Looper
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.WeatherCondition
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * Zuhause's weather pictures on Start's live card (docs/design.md → Start): one per condition by day and by night,
 * 16 ids `day-clear` … `night-thunder` ([IDS]). The default set ships in the assets (`weather/<id>.jpg`, the owner's
 * pictures without a town; tools/weather_art.sh), own pictures (`filesDir/weather/<id>.jpg`: `PUT /api/v1/weather/<id>`
 * or the phone page) replace single ids, the rest stays default. Which own pictures exist is kept in memory ([warm] at
 * process start, then every save and removal), so a summary picks its picture without touching the disk; an own
 * picture's address carries a stamp that every save renews, so a replaced one is decoded anew.
 */
object WeatherArt {
    private const val DAY = "day"
    private const val NIGHT = "night"
    /** An upload's limit (the phone page sends 960 × 540 JPEGs of about 100 KB). */
    const val MAX_BYTES = 10L * 1024 * 1024
    /** The size a picture is stored at (what the phone page sends; the card's stage), and the largest side taken. */
    const val W = 960
    const val H = 540
    const val MAX_SIDE = 8000

    val IDS: List<String> = listOf(DAY, NIGHT).flatMap { p -> WeatherCondition.entries.map { "$p-${it.id}" } }

    /**
     * File base names (lower case, without extension) the phone page understands besides the ids: the design packages'
     * German names, `tag-|nacht-` + the condition (`sonnig` and `klar` both mean clear).
     */
    val ALIASES: Map<String, String> = buildMap {
        val words = mapOf(
            "sonnig" to WeatherCondition.CLEAR, "klar" to WeatherCondition.CLEAR, "teilbewoelkt" to WeatherCondition.PARTLY_CLOUDY,
            "bedeckt" to WeatherCondition.CLOUDY, "nebel" to WeatherCondition.FOG, "regen" to WeatherCondition.RAIN,
            "schneeregen" to WeatherCondition.SLEET, "schnee" to WeatherCondition.SNOW, "gewitter" to WeatherCondition.THUNDER,
        )
        for ((prefix, night) in listOf("tag" to false, "nacht" to true)) for ((w, c) in words) put("$prefix-$w", id(c, night))
        for (i in IDS) put(i, i)
    }

    /** Own pictures: id → the stamp in its address. Replaced as a whole ([update]), read anywhere. */
    @Volatile private var own: Map<String, Long> = emptyMap()
    @Volatile private var dir: File? = null
    /** Above every file time read at [warm]: a picture saved now gets a stamp no earlier one had. */
    private val stamp = AtomicLong(System.currentTimeMillis())
    private val listeners = ArrayList<() -> Unit>()

    fun id(condition: WeatherCondition, night: Boolean) = "${if (night) NIGHT else DAY}-${condition.id}"

    /** The picture of [id] as an [Images] address: the own one, else the default. */
    fun url(id: String): String {
        val s = own[id]
        val d = dir
        return if (s != null && d != null) "${Images.FILE}${File(d, "$id.jpg").path}#$s" else "${Images.ASSET}weather/$id.jpg"
    }

    /** The ids with an own picture. */
    fun ownIds(): Set<String> = own.keys

    /** Reads which own pictures exist (a worker); listeners hear it when there are some. */
    fun warm(ctx: Context) {
        val app = ctx.applicationContext
        Bg.cpu.execute {
            // filesDir may create the folder: not on the main thread.
            val d = folder(app)
            val found = d.listFiles().orEmpty().mapNotNull { f -> f.name.removeSuffix(".jpg").takeIf { it in IDS && f.isFile }?.let { it to f.lastModified() } }.toMap()
            if (found.isNotEmpty()) update { found + it }
        }
    }

    /**
     * Takes over [upload] (an upload's body on disk) as the own picture of [id]. False when it is no JPEG or PNG (by its
     * first bytes), too large or larger than [MAX_SIDE] on a side; [id] must be one of [IDS]. A picture larger than the
     * card's [W] × [H] is stored as the phone page sends it ([fitted]: covering, centred, a JPEG), so a large one from the
     * API is not decoded in full at every start. Blocking (the API's workers).
     */
    fun save(ctx: Context, id: String, upload: File): Boolean {
        require(id in IDS) { "unknown weather picture $id" }
        if (upload.length() > MAX_BYTES || !isImage(upload)) return false
        val size = size(upload)
        if (size != null && (size.first > MAX_SIDE || size.second > MAX_SIDE)) return false
        val d = folder(ctx)
        d.mkdirs()
        val dest = File(d, "$id.jpg")
        if (size != null && (size.first > W || size.second > H)) {
            if (!fitted(upload, size, dest)) return false
        } else moveInto(upload, dest)
        val s = stamp.incrementAndGet()
        update { it + (id to s) }
        return true
    }

    /**
     * Removes the own picture of [id], or every own one ([id] null): the defaults again. Any thread: the addresses are
     * the defaults at once (a settings row shows it), the files go on a worker when this is the main thread.
     */
    fun remove(ctx: Context, id: String? = null) {
        update { if (id == null) emptyMap() else it - id }
        val app = ctx.applicationContext
        val delete = Runnable { val d = folder(app); for (i in if (id == null) IDS else listOf(id)) File(d, "$i.jpg").delete() }
        if (Looper.myLooper() == Looper.getMainLooper()) Bg.cpu.execute(delete) else delete.run()
    }

    /** Changes [own] (any thread); the listeners hear it on the main thread. */
    private fun update(change: (Map<String, Long>) -> Map<String, Long>) {
        synchronized(this) { own = change(own) }
        Bg.main.post(::changed)
    }

    /** [l] on the main thread after own pictures came or went, until [AutoCloseable.close]. Main thread. */
    fun listen(l: () -> Unit): AutoCloseable {
        listeners += l
        return AutoCloseable { listeners.remove(l) }
    }

    private fun changed() = listeners.toList().forEach { it() }

    private fun folder(ctx: Context): File = dir ?: File(ctx.filesDir, "weather").also { dir = it }

    /**
     * [src] (of [size]) as the phone page makes it: scaled to cover [W] × [H], centred, a JPEG of quality 85 at [dest].
     * Decoded with a sample size first, so a 6000 px picture does not take its full size in memory.
     */
    private fun fitted(src: File, size: Pair<Int, Int>, dest: File): Boolean {
        val (w, h) = size
        var sample = 1
        while (w / (sample * 2) >= W && h / (sample * 2) >= H) sample *= 2
        val b = BitmapFactory.decodeFile(src.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return false
        val k = maxOf(W.toFloat() / b.width, H.toFloat() / b.height)
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, null, RectF((W - b.width * k) / 2, (H - b.height * k) / 2, (W + b.width * k) / 2, (H + b.height * k) / 2),
            Paint(Paint.FILTER_BITMAP_FLAG))
        b.recycle()
        val tmp = File(dest.path + ".tmp")
        val ok = try { tmp.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 85, it) } } catch (e: java.io.IOException) { false }
        out.recycle()
        if (!ok || !tmp.renameTo(dest)) { tmp.delete(); return false }
        return true
    }

    /**
     * A JPEG's or PNG's width and height from its header (PNG: IHDR; JPEG: the first SOF marker), null when the header
     * does not say (the picture is taken as it is then).
     */
    internal fun size(f: File): Pair<Int, Int>? = try {
        f.inputStream().buffered().use { size(it) }
    } catch (e: java.io.IOException) { null }

    internal fun size(input: java.io.InputStream): Pair<Int, Int>? {
        val d = java.io.DataInputStream(input)
        val head = ByteArray(8)
        d.readFully(head, 0, 2)
        if (head[0] == 0x89.toByte() && head[1] == 0x50.toByte()) {
            d.readFully(head, 2, 6)
            d.skipBytes(8) // the IHDR chunk's length and type
            return d.readInt() to d.readInt()
        }
        if (head[0] != 0xFF.toByte() || head[1] != 0xD8.toByte()) return null
        while (true) {
            var b = d.readUnsignedByte()
            if (b != 0xFF) return null
            while (b == 0xFF) b = d.readUnsignedByte()
            // Markers without a length: the start/end of the image and the restart markers.
            if (b == 0xD8 || b == 0x01 || b in 0xD0..0xD7) continue
            if (b == 0xD9) return null
            val len = d.readUnsignedShort()
            if (b in 0xC0..0xCF && b != 0xC4 && b != 0xC8 && b != 0xCC) {
                d.skipBytes(1) // the sample precision
                val h = d.readUnsignedShort()
                val w = d.readUnsignedShort()
                return w to h
            }
            if (len < 2) return null
            d.skipBytes(len - 2)
        }
    }

    /** A JPEG (FF D8 FF) or a PNG (89 'PNG' CR LF 1A LF) by its first bytes. */
    internal fun isImage(f: File): Boolean {
        val b = ByteArray(8)
        val n = try { f.inputStream().use { it.read(b) } } catch (e: Exception) { return false }
        return isImage(b, n)
    }

    internal fun isImage(b: ByteArray, n: Int): Boolean =
        n >= 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte() ||
            n >= 8 && PNG.indices.all { b[it] == PNG[it] }

    private val PNG = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
}
