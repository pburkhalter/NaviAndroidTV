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
import android.graphics.Shader
import android.util.Log
import ch.pburkhalter.navitv.data.Images
import kotlin.math.ceil
import kotlin.math.max

/**
 * The Apps page's live TV stage in Fokus (owner 2026-12-04, draft `docs/design/apps/` b1), baked over the colour field
 * into the page's one background bitmap ([ThemeArt]): [ThemeArt.STAGE] puts a picture (Live-TV's) sharp at the right,
 * fading to the field towards the text on the left and the row below. Other apps show their banner as a card over their
 * colour field instead (b7, [ch.pburkhalter.navitv.ui.focus.FocusAppsPage]). Worker threads only (the bake's).
 */
internal object StageArt {
    private const val TAG = "NaviStageArt"

    /** b1: the picture of [url] over the right [AREA_W] × [AREA_H] of [c], masked towards the left and the bottom. */
    fun stage(ctx: Context, c: Canvas, url: String, w: Int, h: Int) {
        val rw = (w * AREA_W).toInt()
        val rh = (h * AREA_H).toInt()
        val bmp = decode(ctx, url, rw, rh) ?: return
        val photo = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        photo.setLocalMatrix(Matrix().apply { setTranslate((w - rw).toFloat(), 0f) })
        // fokus/pages_apps.py B_STYLE .stage::after: solid field to 28 % of the width, clear from 70 %; the lower part
        // of the picture into the field (the row's band).
        val left = (w - rw).toFloat()
        val horizontal = LinearGradient(left, 0f, w * .72f, 0f, 0x00000000, 0xFF000000.toInt(), Shader.TileMode.CLAMP)
        val vertical = LinearGradient(0f, rh * .55f, 0f, rh.toFloat(), 0xFF000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        val mask = ComposeShader(horizontal, vertical, PorterDuff.Mode.DST_IN)
        c.drawRect(left, 0f, w.toFloat(), rh.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG).apply {
            shader = ComposeShader(photo, mask, PorterDuff.Mode.DST_IN)
        })
        bmp.recycle()
        shadeTop(c, w, h)
    }

    /** The header's band stays readable over a bright picture (pages_apps.py: 55 % dark at the top, clear at 22 %). */
    private fun shadeTop(c: Canvas, w: Int, h: Int) {
        c.drawRect(0f, 0f, w.toFloat(), h * .22f, Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, h * .22f, 0x8C0B0C0E.toInt(), 0x000B0C0E, Shader.TileMode.CLAMP)
        })
    }

    /** [url] covering [w] × [h] (centred, cropped), software; null when it cannot be read. */
    private fun decode(ctx: Context, url: String, w: Int, h: Int): Bitmap? = try {
        val src = Images.source(ctx, url)
        src?.let {
            ImageDecoder.decodeBitmap(it) { dec, info, _ ->
                dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val s = max(w / info.size.width.toFloat(), h / info.size.height.toFloat())
                val tw = max(w, ceil(info.size.width * s).toInt())
                val th = max(h, ceil(info.size.height * s).toInt())
                dec.setTargetSize(tw, th)
                val x = (tw - w) / 2
                val y = (th - h) / 2
                dec.crop = android.graphics.Rect(x, y, x + w, y + h)
            }
        }
    } catch (e: Exception) { Log.w(TAG, "stage $url: ${e.message}"); null }

    /** b1: the picture's area at the right (1280 + of 1920) and its height (820 of 1080). */
    private const val AREA_W = 0.70f
    private const val AREA_H = 0.76f
}
