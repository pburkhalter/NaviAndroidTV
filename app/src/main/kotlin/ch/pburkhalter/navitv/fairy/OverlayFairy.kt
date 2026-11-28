package ch.pburkhalter.navitv.fairy

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.provider.Settings
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.ui.Fonts
import ch.pburkhalter.navitv.ui.Ui

/**
 * The fairy with a message over other apps (Netflix, Live-TV …), for messages from Home Assistant or an LLM while
 * Navi is not on screen. An overlay window (SYSTEM_ALERT_WINDOW) that fades in, stays, fades out and is removed:
 * no continuous animation over the video.
 */
object OverlayFairy {
    private const val TAG = "NaviOverlay"
    private var view: View? = null

    fun canShow(ctx: Context) = Settings.canDrawOverlays(ctx)

    /** Main thread; her sprites are baked on a worker first (blur and GPU uploads), the window comes after. */
    fun show(ctx: Context, text: String, seconds: Int) {
        val app = ctx.applicationContext
        if (!canShow(app)) { Log.w(TAG, "no overlay permission"); return }
        // The fairy switched off (Einstellungen → Aussehen): the bubble alone.
        if (!ch.pburkhalter.navitv.data.Config.get(app).fairyEnabled) { show(app, text, seconds, null); return }
        Bg.cpu.execute {
            val sprites = FairySprites.bake(Ui.density)
            Bg.main.post { show(app, text, seconds, sprites) }
        }
    }

    private fun show(app: Context, text: String, seconds: Int, sprites: FairySprites?) {
        val wm = app.getSystemService(WindowManager::class.java)
        view?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        val v = Card(app, text, sprites)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.END
            x = (40 * Ui.density).toInt()
            y = (40 * Ui.density).toInt()
            title = "Navi"
        }
        try {
            wm.addView(v, lp)
        } catch (e: Exception) {
            Log.w(TAG, "overlay failed: ${e.message}")
            return
        }
        view = v
        v.alpha = 0f
        v.translationY = 24 * Ui.density
        v.animate().alpha(1f).translationY(0f).setDuration(380).start()
        Bg.main.postDelayed({
            if (view !== v) return@postDelayed
            v.animate().alpha(0f).translationY(12 * Ui.density).setDuration(420).withEndAction {
                try { wm.removeView(v) } catch (_: Exception) {}
                if (view === v) view = null
            }.start()
        }, seconds.coerceIn(2, 30) * 1000L)
    }

    /** Fairy (static glow) plus speech bubble, drawn once; [sprites] null (the fairy is off): the bubble alone. */
    @SuppressLint("ViewConstructor")
    private class Card(ctx: Context, text: String, sprites: FairySprites?) : LinearLayout(ctx) {
        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(Bubble(ctx, text))
            if (sprites != null) addView(Fairy(ctx, sprites))
        }
        override fun hasOverlappingRendering() = false
    }

    @SuppressLint("ViewConstructor")
    private class Fairy(ctx: Context, private val sprites: FairySprites) : View(ctx) {
        private val plus = Paint(Paint.FILTER_BITMAP_FLAG).apply { blendMode = BlendMode.PLUS }
        private val size = (110 * Ui.density).toInt()
        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(size, size)
        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            fun sprite(b: android.graphics.Bitmap, px: Float, py: Float, rot: Float, s: Float) {
                canvas.save()
                canvas.translate(cx, cy)
                canvas.rotate(rot)
                canvas.scale(s, s)
                canvas.drawBitmap(b, -px, -py, plus)
                canvas.restore()
            }
            sprite(sprites.halo, sprites.halo.width / 2f, sprites.halo.height / 2f, 0f, 0.8f)
            for (rot in UPPER) sprite(sprites.wingUpper, sprites.wingUpperRootX, sprites.wingUpperRootY, rot, 0.8f)
            for (rot in LOWER) sprite(sprites.wingLower, sprites.wingLowerRootX, sprites.wingLowerRootY, rot, 0.8f)
            sprite(sprites.core, sprites.core.width / 2f, sprites.core.height / 2f, 0f, 0.8f)
        }

        private companion object {
            /** The wings' angles (degrees): the long upper pair, the short lower pair (constants: onDraw allocates nothing). */
            val UPPER = floatArrayOf(-32f, 32f)
            val LOWER = floatArrayOf(-122f, 122f)
        }
    }

    private class Bubble(ctx: Context, text: String) : View(ctx) {
        private val d = Ui.density
        private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            typeface = Fonts.medium
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 18f, ctx.resources.displayMetrics)
        }
        private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEB121630.toInt() }
        private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * d; color = 0x80C8DCFF.toInt() }
        private val pad = 16 * d
        private val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, minOf((420 * d).toInt(), paint.measureText(text).toInt() + 1))
            .setMaxLines(4).setEllipsize(android.text.TextUtils.TruncateAt.END).build()

        override fun onMeasure(w: Int, h: Int) {
            var lw = 0f
            for (i in 0 until layout.lineCount) lw = maxOf(lw, layout.getLineWidth(i))
            setMeasuredDimension((lw + 2 * pad).toInt() + 1, (layout.height + 2 * pad).toInt())
        }

        override fun onDraw(canvas: Canvas) {
            val r = 18 * d
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, bg)
            canvas.drawRoundRect(0.6f * d, 0.6f * d, width - 0.6f * d, height - 0.6f * d, r, r, border)
            canvas.save()
            canvas.translate(pad, pad)
            layout.draw(canvas)
            canvas.restore()
        }
    }
}
