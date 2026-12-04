package ch.pburkhalter.navitv.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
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
 * of these after [DARK_ART] (`dark/lake`, `dark/img:<url>`: the dark gradient with the art at 24 %, the music player),
 * or `cover:<url>` ([COVER]: a cover as a colour field, Musik's Für dich; `dark/cover:<url>` the music player's).
 */
object ThemeArt {
    const val PREFIX = "theme:"
    const val DARK = "dark"
    const val PLAIN = "plain"
    /** Prefix of an art on the dark gradient (full-screen views with light text: the music player). */
    const val DARK_ART = "dark/"
    /** Prefix of an item's own picture as art (`img:<url>`, the url as [Images] loads it). */
    const val IMG = "img:"
    /** Omni's artwork is quiet behind the title and fully visible toward the right. */
    const val HERO = "hero:"
    /** Library artwork stays subdued behind the navigation and shelves. */
    const val LIBRARY_HERO = "library-hero:"
    /**
     * Prefix of a cover as a colour field (owner 2026-11-29, Musik's Für dich): decoded at [COVER_PX]² (no lettering
     * survives), softened, scaled over the canvas at [COVER_ALPHA] and fading back to the gradient over the lower half.
     */
    const val COVER = "cover:"
    /**
     * Prefix of the Apps page's stage in Fokus (owner 2026-12-04, b1): the colour field of `<url>` with the picture
     * itself sharp at the right ([StageArt.stage]); baked at two thirds of the screen ([bakeScale]).
     */
    const val STAGE = "stage:"
    private const val COVER_PX = 24
    private const val COVER_ALPHA = 0.5f
    private const val COVER_DARK_ALPHA = 0.45f
    private const val COVER_DARK_VEIL = 0.35f
    /** The art's opacity over the gradient (render.py: 0.24; video 0.72 and HDMI 0 come with the player pages). */
    private const val ART_ALPHA = 0.24f

    fun key(art: String?): String = PREFIX + (art ?: PLAIN)

    /**
     * The size a background is baked at, as a part of the screen ([Backgrounds] scales it up when drawn): art at two
     * thirds and an item's picture at half (soft art looks the same); colour fields ([Theme.fieldBackground]), a
     * picture decoded tiny and blurred, at a third (a ninth of the screen's pixels: a quick bake, a small texture).
     */
    fun bakeScale(th: Theme, item: Boolean): Float = when {
        th.fieldBackground -> 1f / 3
        item -> 0.5f
        else -> 2f / 3
    }

    /**
     * [bakeScale] for [key]: a [STAGE]'s sharp picture keeps two thirds of the screen in every design.
     */
    fun bakeScale(th: Theme, key: String): Float = when {
        spec(key).removePrefix(DARK_ART).startsWith(STAGE) -> 2f / 3
        else -> bakeScale(th, isItem(key))
    }

    fun isDark(key: String?): Boolean = key != null && spec(key).let { it == DARK || it.startsWith(DARK_ART) }

    /**
     * A background of an item's own picture (a hero, details, an album, what plays): changes with the item, so it is
     * cached apart from the pages' art and baked smaller ([Backgrounds]).
     */
    fun isItem(key: String): Boolean = spec(key).removePrefix(DARK_ART).let { it.startsWith(IMG) || it.startsWith(COVER) || it.startsWith(HERO) || it.startsWith(LIBRARY_HERO) ||
        it.startsWith(STAGE) }

    /** Glass samples the blurred copy only behind the subpages (wizard, phone page …: the dark gradient). */
    fun needsBlur(key: String): Boolean = spec(key) == DARK

    /** The part after `theme:`. */
    private fun spec(key: String): String = key.removePrefix(PREFIX)

    /** Blocking (worker thread): the baked background [key] of [th], [w] × [h], as a software bitmap (the caller makes it HARDWARE). */
    fun bake(ctx: Context, th: Theme, key: String, w: Int, h: Int): Bitmap {
        val spec = spec(key)
        val dark = spec == DARK || spec.startsWith(DARK_ART)
        val art = spec.removePrefix(DARK_ART)
        if (th.fieldBackground) return field(ctx, th, art, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        // The SVG gradient runs from the top left to the bottom right corner in the canvas's own units: drawn in a unit
        // square and stretched, so its lines of equal colour follow the other diagonal like the design's.
        val g = LinearGradient(0f, 0f, 1f, 1f, if (dark) th.darkTop else th.top, if (dark) th.darkBottom else th.bottom, Shader.TileMode.CLAMP)
        g.setLocalMatrix(Matrix().apply { setScale(w.toFloat(), h.toFloat()) })
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = g; isDither = true })
        if (art.startsWith(COVER)) {
            // On the dark gradient (the music player, vol-a-player-gruppe): stronger, under a veil of the dark top.
            field(ctx, c, art.removePrefix(COVER), w, h, if (dark) COVER_DARK_ALPHA else COVER_ALPHA)
            if (dark) c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { color = th.darkTop; alpha = (COVER_DARK_VEIL * 255).roundToInt() })
            return out
        }
        // Art that cannot be read (an item's picture while offline) leaves the gradient alone.
        val src = try {
            when {
                art == DARK || art == PLAIN -> null
                // The item's picture through the pages' resolver and disk cache (its card loaded it already).
                art.startsWith(IMG) -> Images.source(ctx, art.removePrefix(IMG))
                art.startsWith(HERO) -> Images.source(ctx, art.removePrefix(HERO))
                art.startsWith(LIBRARY_HERO) -> Images.source(ctx, art.removePrefix(LIBRARY_HERO))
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
            val library = art.startsWith(LIBRARY_HERO)
            if (library || art.startsWith(HERO)) {
                val photo = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                val fade = LinearGradient(0f, 0f, w.toFloat(), 0f,
                    intArrayOf(0x10000000, 0x55000000, 0xDF000000.toInt()),
                    floatArrayOf(0f, .43f, 1f), Shader.TileMode.CLAMP)
                val horizontal = if (library) LinearGradient(0f, 0f, w.toFloat(), 0f,
                    intArrayOf(0x08000000, 0x26000000, 0xA6000000.toInt()),
                    floatArrayOf(0f, .52f, 1f), Shader.TileMode.CLAMP) else fade
                val mask = if (library) {
                    val vertical = LinearGradient(0f, 0f, 0f, h.toFloat(),
                        intArrayOf(0x8C000000.toInt(), 0xFF000000.toInt(), 0xA6000000.toInt()),
                        floatArrayOf(0f, .46f, 1f), Shader.TileMode.CLAMP)
                    ComposeShader(horizontal, vertical, PorterDuff.Mode.DST_IN)
                } else horizontal
                val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                    shader = ComposeShader(photo, mask, PorterDuff.Mode.DST_IN)
                }
                c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
            } else c.drawBitmap(bmp, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG).apply {
                alpha = (ART_ALPHA * 255).roundToInt()
            })
            bmp.recycle()
        } catch (e: Exception) { Log.w(TAG, "art $art: ${e.message}") }
        return out
    }

    /** The cover [url] as a colour field over [c] at [alpha] (see [COVER]); a cover that cannot be read leaves the gradient alone. */
    private fun field(ctx: Context, c: Canvas, url: String, w: Int, h: Int, alpha: Float) {
        val small = try {
            val src = Images.source(ctx, url) ?: return
            ImageDecoder.decodeBitmap(src) { dec, _, _ ->
                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                dec.setTargetSize(COVER_PX, COVER_PX)
            }.let { if (it.isMutable && it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, true).also { _ -> it.recycle() } }
        } catch (e: Exception) { Log.w(TAG, "cover: ${e.message}"); return }
        // Softened on the 24² image (bilinear scaling alone leaves creases between its pixels).
        Backgrounds.blurSmall(small, 2, 2)
        val layer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val lc = Canvas(layer)
        lc.drawBitmap(small, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        small.recycle()
        // The field at [alpha] over the upper half, back to the gradient at the bottom.
        val a = (alpha * 255).roundToInt()
        lc.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(a shl 24, a shl 24, 0), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
            xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN)
        })
        c.drawBitmap(layer, 0f, 0f, Paint().apply { isDither = true })
        layer.recycle()
    }

    /**
     * The background art for an item's picture [url]: the design's own art name when the picture is one of its arts
     * (demo data names them, [Images.ART]; or one of its assets: no second copy in the cache), else `img:<url>`;
     * null without a picture.
     */
    fun artOf(th: Theme, url: String?): String? {
        url ?: return null
        if (url.startsWith(Images.ART)) th.artName(url.removePrefix(Images.ART))?.let { return it }
        if (url.startsWith(Images.ASSET)) {
            val path = url.removePrefix(Images.ASSET)
            th.art.entries.firstOrNull { it.value == path }?.let { return it.key }
        }
        return IMG + url
    }

    /**
     * Fokus's background (docs/designs.md → Fokus): the colour field of [art], its picture decoded small, blurred there
     * (a few box passes on 80 × 45 px: smooth transitions, owner 2026-12-01: „sanfte Farbübergänge, nicht verpixelt“)
     * and stretched over the screen, under a veil of the design's bottom colour that darkens
     * towards the edges; without a picture the design's gradient alone. One bitmap, like Klar's.
     */
    private fun field(ctx: Context, th: Theme, art: String, w: Int, h: Int): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val g = LinearGradient(0f, 0f, 1f, 1f, th.top, th.bottom, Shader.TileMode.CLAMP)
        g.setLocalMatrix(Matrix().apply { setScale(w.toFloat(), h.toFloat()) })
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = g; isDither = true })
        val src = try {
            when {
                art == DARK || art == PLAIN -> null
                art.startsWith(IMG) -> Images.source(ctx, art.removePrefix(IMG))
                art.startsWith(COVER) -> Images.source(ctx, art.removePrefix(COVER))
                art.startsWith(STAGE) -> Images.source(ctx, art.removePrefix(STAGE))
                else -> th.art[art]?.let { ImageDecoder.createSource(ctx.assets, it) }
            }
        } catch (e: Exception) { Log.w(TAG, "field $art: ${e.message}"); null }
        if (src != null) try {
            val sw = max(8, w / FIELD_DIV)
            val sh = max(5, h / FIELD_DIV)
            val decoded = ImageDecoder.decodeBitmap(src) { dec, info, _ ->
                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val s = max(sw / info.size.width.toFloat(), sh / info.size.height.toFloat())
                val tw = max(sw, ceil(info.size.width * s).toInt())
                val th2 = max(sh, ceil(info.size.height * s).toInt())
                dec.setTargetSize(tw, th2)
                val x = (tw - sw) / 2
                val y = (th2 - sh) / 2
                dec.crop = Rect(x, y, x + sw, y + sh)
            }
            val tiny = if (decoded.isMutable && decoded.config == Bitmap.Config.ARGB_8888) decoded
                else decoded.copy(Bitmap.Config.ARGB_8888, true).also { decoded.recycle() }
            Backgrounds.blurSmall(tiny, FIELD_BLUR, 3)
            c.drawBitmap(tiny, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply { alpha = 230 })
            tiny.recycle()
        } catch (e: Exception) { Log.w(TAG, "field $art: ${e.message}") }
        // The veil: lighter where the content sits (upper left third), the design's bottom colour at the edges.
        // Light mode: a lighter veil, or the field all but disappears under the light colour (owner 2026-12-01: „hell fast
        // nicht bemerkbar“); dark keeps its depth.
        val b = th.bottom and 0xFFFFFF
        val stops = if (th.mode == Designs.LIGHT) intArrayOf(0x52000000, 0x8C000000.toInt(), 0xCC000000.toInt())
            else intArrayOf(0x8C000000.toInt(), 0xCC000000.toInt(), 0xF2000000.toInt())
        val veil = RadialGradient(w * .35f, h * .4f, w * .85f,
            intArrayOf(b or stops[0], b or stops[1], b or stops[2]), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), Paint().apply { shader = veil; isDither = true })
        // The Apps page's live TV stage over the field (b1).
        if (art.startsWith(STAGE)) StageArt.stage(ctx, c, art.removePrefix(STAGE), w, h)
        return out
    }

    /**
     * The colour field's picture is decoded at 1/[FIELD_DIV] of the bake (a third of the screen, [bakeScale]; 1080p:
     * 80 × 45 px, the size an item's field had at its half-screen bake) and blurred with [FIELD_BLUR].
     */
    private const val FIELD_DIV = 8
    private const val FIELD_BLUR = 9

    private const val TAG = "NaviThemeArt"
}
