package ch.pburkhalter.navitv.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.util.Log
import ch.pburkhalter.navitv.data.Backgrounds
import ch.pburkhalter.navitv.data.Images
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The page backgrounds (docs/design.md → Backgrounds): the gradient `top → bottom` (diagonal, like the design's SVG
 * gradient over the whole canvas) with the page's art at 24 %, baked into ONE bitmap at decode time, so a frame draws one
 * full-screen texture and no overlay views. [Backgrounds] loads, caches and crossfades them.
 *
 * Keys: `theme:<art>`; art = a name of the design's `art` map, [DARK] (the dark gradient for pages with light text, no
 * art), [PLAIN] (the gradient alone), `img:<url>` (an item's own picture: http(s), content:// or `asset:<path>`), or one
 * of these after [DARK_ART] (`dark/lake`, `dark/img:<url>`: the dark gradient with the art at 24 %, the music player).
 */
object ThemeArt {
    const val PREFIX = "theme:"
    const val DARK = "dark"
    const val PLAIN = "plain"
    /** Prefix of an art on the dark gradient (full-screen views with light text: the music player). */
    const val DARK_ART = "dark/"
    /** Prefix of an item's own picture as art (`img:<url>`, the url as [Images] loads it). */
    const val IMG = "img:"
    /** The art's opacity over the gradient (render.py: 0.24; video 0.72 and HDMI 0 come with the player pages). */
    private const val ART_ALPHA = 0.24f

    fun key(art: String?): String = PREFIX + (art ?: PLAIN)

    fun isDark(key: String?): Boolean = key != null && spec(key).let { it == DARK || it.startsWith(DARK_ART) }

    /**
     * A background of an item's own picture (a hero, details, an album, what plays): changes with the item, so it is
     * cached apart from the pages' art and baked smaller ([Backgrounds]).
     */
    fun isItem(key: String): Boolean = spec(key).removePrefix(DARK_ART).startsWith(IMG)

    /** Glass samples the blurred copy only behind the subpages (wizard, phone page …: the dark gradient). */
    fun needsBlur(key: String): Boolean = spec(key) == DARK

    /** The part after `theme:`. */
    private fun spec(key: String): String = key.removePrefix(PREFIX)

    /** Blocking (worker thread): the baked background [key] of [th], [w] × [h], as a software bitmap (the caller makes it HARDWARE). */
    fun bake(ctx: Context, th: Theme, key: String, w: Int, h: Int): Bitmap {
        val spec = spec(key)
        val dark = spec == DARK || spec.startsWith(DARK_ART)
        val art = spec.removePrefix(DARK_ART)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        // The SVG gradient runs from the top left to the bottom right corner in the canvas's own units: drawn in a unit
        // square and stretched, so its lines of equal colour follow the other diagonal like the design's.
        val g = LinearGradient(0f, 0f, 1f, 1f, if (dark) th.darkTop else th.top, if (dark) th.darkBottom else th.bottom, Shader.TileMode.CLAMP)
        g.setLocalMatrix(Matrix().apply { setScale(w.toFloat(), h.toFloat()) })
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = g; isDither = true })
        // Art that cannot be read (an item's picture while offline) leaves the gradient alone.
        val src = try {
            when {
                art == DARK || art == PLAIN -> null
                // The item's picture through the pages' resolver and disk cache (its card loaded it already).
                art.startsWith(IMG) -> Images.source(ctx, art.removePrefix(IMG))
                else -> th.art[art]?.let { ImageDecoder.createSource(ctx.assets, it) }
            }
        } catch (e: Exception) { Log.w(TAG, "art $art: ${e.message}"); null }
        if (src != null) try {
            val bmp = ImageDecoder.decodeBitmap(src) { dec, info, _ ->
                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val iw = info.size.width
                val ih = info.size.height
                // Cover the canvas, centred ("xMidYMid slice").
                val s = max(w / iw.toFloat(), h / ih.toFloat())
                val tw = max(w, ceil(iw * s).toInt())
                val th2 = max(h, ceil(ih * s).toInt())
                dec.setTargetSize(tw, th2)
                val x = (tw - w) / 2
                val y = (th2 - h) / 2
                dec.crop = Rect(x, y, x + w, y + h)
            }
            c.drawBitmap(bmp, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (ART_ALPHA * 255).roundToInt() })
            bmp.recycle()
        } catch (e: Exception) { Log.w(TAG, "art $art: ${e.message}") }
        return out
    }

    private const val TAG = "NaviThemeArt"
}
