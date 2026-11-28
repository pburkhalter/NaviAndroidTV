package ch.pburkhalter.navitv.ui.pages

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader

/** Draws [bmp] covering [r] with rounded corners in one op (BitmapShader + drawRoundRect, no clip path). */
class RoundImage(
    /** Applied to the picture as it is drawn (a uniform veil folded in: one draw instead of two over the card). */
    filter: ColorFilter? = null,
) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { colorFilter = filter }
    private val m = Matrix()
    private var shaderFor: Bitmap? = null
    private var shader: BitmapShader? = null

    fun draw(c: Canvas, bmp: Bitmap, r: RectF, radius: Float, alpha: Int = 255) {
        if (shaderFor !== bmp) {
            shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            shaderFor = bmp
        }
        val s = maxOf(r.width() / bmp.width, r.height() / bmp.height)
        m.setScale(s, s)
        m.postTranslate(r.left + (r.width() - bmp.width * s) / 2, r.top + (r.height() - bmp.height * s) / 2)
        shader!!.setLocalMatrix(m)
        paint.shader = shader
        paint.alpha = alpha
        c.drawRoundRect(r, radius, radius, paint)
    }

    /** [bmp] as [draw] does, or (no picture yet) [placeholder] in its shape: a card's picture. */
    fun drawOr(c: Canvas, bmp: Bitmap?, r: RectF, radius: Float, placeholder: Paint) {
        if (bmp != null) draw(c, bmp, r, radius) else c.drawRoundRect(r, radius, radius, placeholder)
    }
}

