package ch.pburkhalter.navitv.api

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Rect
import ch.pburkhalter.navitv.core.net.Tls
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.max

/**
 * `GET /api/v1/image?url=&w=&h=[&fit=1][&format=png]`: a remote picture for other frontends on weak hardware (a
 * dashboard, a small client; the Tizen app no longer asks the box since 2026-11-27: a TV's image decoder stalled its UI
 * on 1024² covers, and its downloader failed some hosts' TLS, e.g. Swisscom's).
 * Default: cropped to exactly w×h (covers) as a small JPEG. `fit=1`: scaled to fit inside w×h, never enlarged, no crop
 * (logos). `format=png`: PNG with its transparency (logos on glass; a JPEG turns it black). Results are cached on disk
 * per URL, size and mode (about 400 files). Only https URLs on public addresses (no requests into the home network,
 * see [PublicFetch]).
 */
class ImageProxy(private val ctx: Context) {
    private val dir by lazy { File(ctx.cacheDir, "proxy-img").apply { mkdirs() } }

    fun get(url: String?, w: Int, h: Int, fit: String? = null, format: String? = null): Response {
        if (url == null || !url.startsWith("https://")) return error(400, "url must be https")
        if (w !in 16..1280 || h !in 16..1280) return error(400, "w and h must be 16..1280")
        val fitIn = when (fit) { null, "", "0" -> false; "1" -> true; else -> return error(400, "fit must be 0 or 1") }
        val png = when (format?.lowercase()) { null, "", "jpeg", "jpg" -> false; "png" -> true; else -> return error(400, "format must be jpeg or png") }
        // The default mode keeps its old key (existing cache files stay valid); other modes get their own.
        val key = "$url|$w|$h" + (if (fitIn) "|fit" else "") + (if (png) "|png" else "")
        val f = File(dir, Tls.sha1Hex(key) + if (png) ".png" else ".jpg")
        if (f.isFile) return image(f.readBytes(), png)
        val r = try { PublicFetch.get(url, timeoutMs = 10_000, maxBytes = MAX_BYTES) } catch (e: PublicFetch.Blocked) {
            return error(if (e.badUrl) 400 else 403, e.message ?: "only public hosts")
        } catch (e: PublicFetch.TooLarge) { return error(502, "image too large") }
        if (r.code !in 200..299 || r.body.isEmpty()) return error(502, "upstream HTTP ${r.code}")
        val bytes = try { convert(r.body, w, h, fitIn, png) } catch (e: Exception) { return error(502, "not an image") }
        val tmp = File(dir, f.name + ".tmp")
        tmp.writeBytes(bytes)
        tmp.renameTo(f)
        trim()
        return image(bytes, png)
    }

    private fun convert(data: ByteArray, w: Int, h: Int, fit: Boolean, png: Boolean): ByteArray {
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data))) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val iw = info.size.width
            val ih = info.size.height
            if (fit) {
                val k = minOf(1f, minOf(w / iw.toFloat(), h / ih.toFloat()))
                dec.setTargetSize(maxOf(1, (iw * k).toInt()), maxOf(1, (ih * k).toInt()))
                return@decodeBitmap
            }
            val s = max(w / iw.toFloat(), h / ih.toFloat())
            val tw = max(w, ceil(iw * s).toInt())
            val th = max(h, ceil(ih * s).toInt())
            dec.setTargetSize(tw, th)
            val x = (tw - w) / 2
            val y = (th - h) / 2
            dec.crop = Rect(x, y, x + w, y + h)
        }
        try {
            val out = ByteArrayOutputStream(32 * 1024)
            val ok = if (png) bmp.compress(Bitmap.CompressFormat.PNG, 100, out) else bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
            if (!ok) throw IOException("encode failed")
            return out.toByteArray()
        } finally { bmp.recycle() }
    }

    private fun trim() {
        val files = dir.listFiles() ?: return
        if (files.size <= 450) return
        files.sortedBy { it.lastModified() }.take(files.size - 400).forEach { it.delete() }
    }

    private fun image(b: ByteArray, png: Boolean) =
        Response(200, if (png) "image/png" else "image/jpeg", b, mapOf("Cache-Control" to "max-age=604800"))

    private fun error(code: Int, msg: String) = Response.json(code, org.json.JSONObject().put("ok", false).put("error", msg))


    private companion object {
        const val MAX_BYTES = 12_000_000
    }
}
