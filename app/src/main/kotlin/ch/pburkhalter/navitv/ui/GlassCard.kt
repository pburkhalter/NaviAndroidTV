package ch.pburkhalter.navitv.ui

import android.content.Context
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.drawable.Drawable
import android.view.KeyEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator

/**
 * A view that tells the fairy where to sit: its focused part (a card's corner, the focused block of the programme
 * guide) as its resting position in window coordinates into `out` = x, y, scale.
 */
interface FairyAnchored {
    fun fairyAnchor(pos: IntArray, out: FloatArray)
}

/**
 * The subpages' glass buttons (wizard, phone page, setup, pairing: [PillButton], [ChipButton]): frosted glass over the
 * dark gradient with a soft top reflection; on focus a bright rim with a soft blue-white "neon" glow inside and outside
 * ([Glow], baked once) and a small scale-up.
 *
 * The view bounds include [glowPad] around the visible card, so the glow is drawn inside the bounds: no clipped
 * edges, and HWUI keeps damage clipped to this view (drawing outside the bounds would force full-screen redraws).
 */
open class GlassCard(ctx: Context) : View(ctx), FairyAnchored {
    var radius = 16f.dp
    /** Room around the visible card for the focus glow (drawn inside the bounds). */
    var glowPad = 18.dp
    var focusScale = 1.04f
    var onClick: (() -> Unit)? = null
    /** Fairy anchor relative to the visible card: fraction of width/height, and the fairy's scale there. */
    var fairyAnchorX = 1f
    var fairyAnchorY = 0f
    var fairyScale = 0.55f

    protected val content = RectF()
    private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    /** The glass in its own display list: it samples the background at the card's screen position. */
    private var glassNode: RenderNode? = null
    private val warmGlow = Runnable { if (isFocusable && isShown && width > 0) Glow.prewarm(radius, glowPad - 2.dp, Colors.GLOW) }

    init {
        isFocusable = true
        isClickable = true
        defaultFocusHighlightEnabled = false
        setOnClickListener { Sounds.play("select"); onClick?.invoke() }
    }

    override fun hasOverlappingRendering() = false

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        content.set(glowPad.toFloat(), glowPad.toFloat(), (w - glowPad).toFloat(), (h - glowPad).toFloat())
        // Reflection: light on the upper part of the glass, fading out towards the middle.
        sheenPaint.shader = LinearGradient(0f, content.top, 0f, content.bottom, SHEEN, SHEEN_STOPS, Shader.TileMode.CLAMP)
        // Rim highlight: a faint edge that catches the light at the top.
        rimPaint.shader = LinearGradient(0f, content.top, 0f, content.bottom,
            intArrayOf(0x2EFFFFFF, 0x0FFFFFFF, 0x08FFFFFF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        if (flat) { radius = content.height() / 2; return }
        // After the subclasses' own onSizeChanged (they may set the radius there).
        post(warmGlow)
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible) post(warmGlow)
    }

    override fun onDraw(canvas: Canvas) {
        val f = isFocused
        if (flat) {
            canvas.drawRoundRect(content, radius, radius, if (f) flatFocus else flatIdle)
            drawContent(canvas, content, f)
            return
        }
        drawGlass(canvas, f)
        canvas.drawRoundRect(content, radius, radius, sheenPaint)
        drawContent(canvas, content, f)
        if (f) {
            Glow.draw(canvas, content, radius, glowPad - 2.dp, Colors.GLOW, this)
            val bw = 1.6f.dp // thin, crisp rim (owner's template)
            borderPaint.strokeWidth = bw
            borderPaint.color = Colors.FOCUS_BORDER
            val i = bw / 2
            canvas.drawRoundRect(content.left + i, content.top + i, content.right - i, content.bottom - i, radius - i, radius - i, borderPaint)
        } else {
            val bw = 1f.dp
            rimPaint.strokeWidth = bw
            val i = bw / 2
            canvas.drawRoundRect(content.left + i, content.top + i, content.right - i, content.bottom - i, radius - i, radius - i, rimPaint)
        }
    }

    /**
     * Glass, shade and tint in ONE draw: two uniform colours composited over the opaque blurred background equal one
     * colour applied with SRC_ATOP (saves two full-card layers per card, which matters in page transitions). Recorded
     * into its own node, the only part of the card that depends on its screen position.
     */
    private fun drawGlass(canvas: Canvas, f: Boolean) {
        if (!canvas.isHardwareAccelerated) { glassInto(canvas, f); return }
        val node = glassNode ?: RenderNode("glass").also { glassNode = it }
        node.setPosition(0, 0, width, height)
        val c = node.beginRecording(width, height)
        try { glassInto(c, f) } finally { node.endRecording() }
        canvas.drawRenderNode(node)
    }

    private fun glassInto(c: Canvas, f: Boolean) {
        glassPaint.colorFilter = veil(f)
        Glass.draw(c, this, content, radius, glassPaint)
    }

    /** Subclasses draw icon/label/image here. */
    protected open fun drawContent(canvas: Canvas, r: RectF, focused: Boolean) {}

    /** The flat look's focus: the label's ink changes (dark on the white fill); the subclasses' paints follow here. */
    protected open fun inkChanged(dark: Boolean) {}

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (flat) { inkChanged(gainFocus); invalidate(); return }
        val s = if (gainFocus) focusScale else 1f
        animate().scaleX(s).scaleY(s).setDuration(if (gainFocus) 180 else 140)
            .setInterpolator(if (gainFocus) OVERSHOOT else DECEL).start()
        invalidate()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!flat && isConfirm(keyCode) && event.repeatCount == 0) {
            animate().scaleX(focusScale * 0.95f).scaleY(focusScale * 0.95f).setDuration(80).setInterpolator(DECEL).start()
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!flat && isConfirm(keyCode)) {
            val s = if (isFocused) focusScale else 1f
            animate().scaleX(s).scaleY(s).setDuration(160).setInterpolator(OVERSHOOT).start()
        }
        return super.onKeyUp(keyCode, event)
    }

    /** Fairy anchor in window coordinates (resting layout position) into [out] = x, y, scale. */
    override fun fairyAnchor(pos: IntArray, out: FloatArray) {
        Ui.layoutPos(this, pos)
        out[0] = pos[0] + content.left + content.width() * fairyAnchorX
        out[1] = pos[1] + content.top + content.height() * fairyAnchorY
        out[2] = fairyScale
    }

    protected fun drawIcon(canvas: Canvas, d: Drawable?, cx: Float, cy: Float, size: Int, alpha: Int = 255) {
        if (d == null) return
        val h = size / 2
        d.setBounds((cx - h).toInt(), (cy - h).toInt(), (cx - h).toInt() + size, (cy - h).toInt() + size)
        d.alpha = alpha
        d.draw(canvas)
    }

    /** [icon] ([iconSize], [gap] before the text) and [text] centred together in [r]: the glass buttons' content. */
    protected fun drawIconLabel(canvas: Canvas, r: RectF, icon: Drawable?, iconSize: Int, gap: Int, text: String, paint: Paint) {
        val total = (if (icon != null) iconSize + gap else 0) + paint.measureText(text)
        var x = r.centerX() - total / 2
        if (icon != null) {
            drawIcon(canvas, icon, x + iconSize / 2f, r.centerY(), iconSize)
            x += iconSize + gap
        }
        canvas.drawText(text, x, r.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
    }

    companion object {
        /**
         * The flat look (a design without glass: Fokus, set once by its kit): a calm fill, focused white with dark text,
         * pill-shaped; no glass, glow, rim or scale.
         */
        @JvmStatic var flat = false
        const val FLAT_INK = 0xFF0B0C0E.toInt()
        private val flatIdle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x24FFFFFF }
        private val flatFocus = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF2F3F5.toInt() }

        /** [top] composited over [bottom] (both non-premultiplied ARGB), as one colour. */
        private fun over(top: Int, bottom: Int): Int {
            val ta = (top ushr 24) / 255f
            val ba = (bottom ushr 24) / 255f
            val a = ta + ba * (1 - ta)
            if (a <= 0f) return 0
            fun ch(sh: Int) = ((((top shr sh) and 255) * ta + ((bottom shr sh) and 255) * ba * (1 - ta)) / a).toInt().coerceIn(0, 255)
            return ((a * 255).toInt() shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        private val veils = arrayOfNulls<android.graphics.ColorFilter>(2)

        /** Shade and tint as one colour over the blurred background (one filter per focus state, made once). */
        private fun veil(focused: Boolean): android.graphics.ColorFilter {
            val i = if (focused) 1 else 0
            return veils[i] ?: android.graphics.BlendModeColorFilter(
                over(if (focused) Colors.GLASS_TINT_FOCUS else Colors.GLASS_TINT, Colors.GLASS_SHADE),
                android.graphics.BlendMode.SRC_ATOP,
            ).also { veils[i] = it }
        }

        /** The reflection over the glass (top to bottom of the card). */
        val SHEEN = intArrayOf(0x14FFFFFF, 0x05FFFFFF, 0x00FFFFFF)
        val SHEEN_STOPS = floatArrayOf(0f, 0.45f, 0.8f)

        val DECEL = DecelerateInterpolator(2f)
        val OVERSHOOT = OvershootInterpolator(1.6f)
        fun isConfirm(keyCode: Int) = keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER || keyCode == KeyEvent.KEYCODE_BUTTON_A
    }
}
