package ch.pburkhalter.navitv.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View

/**
 * Frosted glass without a runtime blur: the background is static, so a tiny pre-blurred copy (1/8 size) is
 * stretched over the screen and sampled in screen coordinates inside each card. One small texture, zero per-frame cost.
 */
object Glass {
    private var shader: BitmapShader? = null
    private var source: Bitmap? = null
    /** The blurred copy in use (the background cache must not recycle it). */
    val current: Bitmap? get() = source
    private var bw = 1
    private var bh = 1
    private val matrix = Matrix()
    private val pos = IntArray(2)
    private val fallback = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40202640 }

    fun set(blurred: Bitmap) {
        if (blurred === source) return
        source = blurred
        bw = blurred.width
        bh = blurred.height
        shader = BitmapShader(blurred, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    fun draw(canvas: Canvas, view: View, rect: RectF, radius: Float, paint: Paint) {
        val s = shader
        if (s == null) {
            canvas.drawRoundRect(rect, radius, radius, fallback)
            return
        }
        Ui.layoutPos(view, pos)
        matrix.setScale(Ui.screenW / bw.toFloat(), Ui.screenH / bh.toFloat())
        matrix.postTranslate(-pos[0].toFloat(), -pos[1].toFloat())
        s.setLocalMatrix(matrix)
        paint.shader = s
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.shader = null
    }
}
