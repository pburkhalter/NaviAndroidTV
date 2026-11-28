package ch.pburkhalter.navitv.fairy

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader

/**
 * Sprites of the fairy, baked once (a few ms, on a worker: [FairyLayer] bakes them the first time she is shown) into
 * small bitmaps and then uploaded to the GPU as HARDWARE bitmaps. Glow comes from gradients baked here and additive
 * blending at draw time, never from a runtime blur.
 */
class FairySprites private constructor(
    val halo: Bitmap,
    val core: Bitmap,
    val wingUpper: Bitmap,
    val wingLower: Bitmap,
    /** Rim-less, blurred wings for the motion-blur ghosts (a second crisp outline would read as extra wings). */
    val wingUpperSoft: Bitmap,
    val wingLowerSoft: Bitmap,
    /** Root of the wing (pivot) inside the wing bitmaps. */
    val wingUpperRootX: Float, val wingUpperRootY: Float,
    val wingLowerRootX: Float, val wingLowerRootY: Float,
    val dot: Bitmap,
    val star: Bitmap,
) {
    companion object {
        fun bake(d: Float): FairySprites {
            // A white glowing ball (mockup: ~46 dp across): solid white, a soft blue-white edge, then a short falloff…
            val core = radial((84 * d).toInt(), intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0xF2F2F8FF.toInt(), 0xB3D6E6FF.toInt(), 0x40A8CCFF, 0x00000000),
                floatArrayOf(0f, 0.34f, 0.47f, 0.56f, 0.72f, 1f))
            // …inside a wide, soft bloom (drawn additively, so it brightens whatever is behind it). The bitmap ends at
            // 0.9 of the gradient's radius: the tail beyond adds less than 1/255 (≤ 2/255 drawn normally on the noon
            // sky), and the smaller quad shrinks what every fairy frame repaints by a fifth.
            val halo = radial((190 * d).toInt(), intArrayOf(0x8CDCEBFF.toInt(), 0x4DA8CCFF, 0x1E76A8F0, 0x0A5A8AE0, 0x00000000),
                floatArrayOf(0f, 0.22f, 0.42f, 0.66f, 1f), extent = 0.9f)
            val dot = radial((10 * d).toInt(), intArrayOf(0xFFFFFFFF.toInt(), 0xB3D2E8FF.toInt(), 0x00000000), floatArrayOf(0f, 0.32f, 1f))
            val star = star((18 * d).toInt(), d)
            val m = 6 * d
            // Long slender upper wings, small lower wings (mockup: ~90 x 28 dp and ~42 x 15 dp).
            val wu = wing(30 * d, 96 * d, m, d)
            val wl = wing(16 * d, 46 * d, m, d)
            val wus = wing(30 * d, 96 * d, m, d, soft = true)
            val wls = wing(16 * d, 46 * d, m, d, soft = true)
            return FairySprites(
                hw(halo), hw(core), hw(wu), hw(wl), hw(wus), hw(wls),
                m + 15 * d, m + 96 * d, m + 8 * d, m + 46 * d,
                hw(dot), hw(star),
            )
        }

        private fun hw(b: Bitmap): Bitmap {
            val h = b.copy(Bitmap.Config.HARDWARE, false) ?: return b
            b.recycle()
            return h
        }

        /** A radial gradient [size] px across, cut to the inner [extent] of its radius (even size: same pixel grid). */
        private fun radial(size: Int, colors: IntArray, stops: FloatArray, extent: Float = 1f): Bitmap {
            val side = if (extent >= 1f) size else (size * extent / 2).toInt() * 2
            val b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            val r = size / 2f
            val m = side / 2f
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = RadialGradient(m, m, r, colors, stops, Shader.TileMode.CLAMP)
            c.drawCircle(m, m, m, p)
            return b
        }

        private fun star(size: Int, d: Float): Bitmap {
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            val r = size / 2f
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            p.shader = RadialGradient(r, r, r * 0.45f, intArrayOf(0xFFFFFFFF.toInt(), 0x80CDE4FF.toInt(), 0x00000000), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(r, r, r * 0.45f, p)
            val l = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.1f * d; strokeCap = Paint.Cap.ROUND }
            l.shader = LinearGradient(0f, r, size.toFloat(), r, intArrayOf(0x00FFFFFF, 0xE6FFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            c.drawLine(1f, r, size - 1f, r, l)
            l.shader = LinearGradient(r, 0f, r, size.toFloat(), intArrayOf(0x00FFFFFF, 0xE6FFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            c.drawLine(r, 1f, r, size - 1f, l)
            return b
        }

        /** Dragonfly-like wing pointing up, root at bottom centre (inside a margin [m] for the soft edge glow). */
        private fun wing(w: Float, h: Float, m: Float, d: Float, soft: Boolean = false): Bitmap {
            val b = Bitmap.createBitmap((w + 2 * m).toInt(), (h + 2 * m).toInt(), Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            c.translate(m, m)
            val path = Path().apply {
                moveTo(w * 0.5f, h)
                cubicTo(w * 0.04f, h * 0.78f, -w * 0.04f, h * 0.26f, w * 0.40f, h * 0.02f)
                cubicTo(w * 0.62f, -h * 0.02f, w * 1.04f, h * 0.30f, w * 0.93f, h * 0.56f)
                cubicTo(w * 0.86f, h * 0.76f, w * 0.64f, h * 0.90f, w * 0.5f, h)
                close()
            }
            if (soft) {
                c.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = 0x66DCE8FF
                    maskFilter = BlurMaskFilter(3f * d, BlurMaskFilter.Blur.NORMAL)
                })
                return b
            }
            val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x40B4D6FF
                maskFilter = BlurMaskFilter(4f * d, BlurMaskFilter.Blur.NORMAL)
            }
            c.drawPath(path, glow)
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(w * 0.5f, h, w * 0.5f, 0f, intArrayOf(0x8CF0F4FF.toInt(), 0x47DCE6FF, 0x33D2E0FF), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            }
            c.drawPath(path, fill)
            val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.3f * d
                color = 0xB3F4FAFF.toInt()
            }
            c.drawPath(path, rim)
            val vein = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 0.8f * d
                color = 0x30FFFFFF
                strokeCap = Paint.Cap.ROUND
            }
            val v = Path().apply {
                moveTo(w * 0.5f, h)
                quadTo(w * 0.52f, h * 0.45f, w * 0.48f, h * 0.10f)
                moveTo(w * 0.5f, h * 0.62f)
                quadTo(w * 0.70f, h * 0.48f, w * 0.84f, h * 0.44f)
                moveTo(w * 0.5f, h * 0.48f)
                quadTo(w * 0.30f, h * 0.36f, w * 0.18f, h * 0.30f)
            }
            c.drawPath(v, vein)
            return b
        }
    }
}
