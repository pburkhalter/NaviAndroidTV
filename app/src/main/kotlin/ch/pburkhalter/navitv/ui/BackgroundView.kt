package ch.pburkhalter.navitv.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/**
 * Full-screen background. Static between switches (never invalidated); a page switch crossfades the old and the new
 * image (320 ms). Bitmaps are owned by [ch.pburkhalter.navitv.data.Backgrounds]' cache (not recycled here).
 */
class BackgroundView(ctx: Context) : View(ctx) {
    private var bitmap: Bitmap? = null
    private var prev: Bitmap? = null
    private var mix = 1f
    private var anim: ValueAnimator? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fadePaint = Paint(Paint.FILTER_BITMAP_FLAG)

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun hasOverlappingRendering() = false

    /** Is [b] on screen (shown or still fading out)? */
    fun shows(b: Bitmap) = b === bitmap || b === prev

    /** Shows [b]; [halfway] runs when the new image is half visible (the glass blur switches then). */
    fun setBitmap(b: Bitmap, fade: Boolean, halfway: () -> Unit = {}) {
        if (b === bitmap) { halfway(); return }
        val old = bitmap
        // Read before the cancel: its end listener clears [prev].
        val fading = prev?.takeIf { mix < 0.5f }
        bitmap = b
        anim?.cancel()
        if (old == null) {
            prev = null
            mix = 1f
            invalidate()
            halfway()
            if (fade) { alpha = 0f; animate().alpha(1f).setDuration(220).start() }
            return
        }
        if (!fade) { prev = null; mix = 1f; invalidate(); halfway(); return }
        // A switch during a crossfade fades from the picture that shows more (the other one would vanish at once).
        prev = fading ?: old
        mix = 0f
        var half = false
        anim = ValueAnimator.ofFloat(0f, 1f).setDuration(320).apply {
            interpolator = GlassCard.DECEL
            addUpdateListener {
                mix = it.animatedValue as Float
                if (!half && mix >= 0.5f) { half = true; halfway() }
                invalidate()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) { prev = null; invalidate() }
            })
            start()
        }
    }

    private fun draw(canvas: Canvas, b: Bitmap, p: Paint) {
        if (b.width == width && b.height == height) {
            canvas.drawBitmap(b, 0f, 0f, p)
        } else {
            canvas.save()
            canvas.scale(width / b.width.toFloat(), height / b.height.toFloat())
            canvas.drawBitmap(b, 0f, 0f, p)
            canvas.restore()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val b = bitmap ?: return
        val p = prev
        if (p != null && mix < 1f) {
            draw(canvas, p, paint)
            fadePaint.alpha = (255 * mix).toInt()
            draw(canvas, b, fadePaint)
        } else {
            draw(canvas, b, paint)
        }
    }
}
