package ch.pburkhalter.navitv.ui.start

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.summary.ArtShape
import ch.pburkhalter.navitv.summary.DestinationSummary
import ch.pburkhalter.navitv.summary.SpotlightSummaries
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.INK_ON_LIGHT
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.textPaint
import kotlin.math.roundToInt

/** The full-screen Start's pieces ([SpotlightStart]): its menu entries, the dots, the words and the wallpaper. */

@SuppressLint("ViewConstructor")
internal class MenuItem(act: PageActivity, th: Theme, label: String) : FocusItem(act, th) {
    private val text = textPaint(th.px(27f), th.ink, 500)
    private val light = th.ink
    private val line = fillPaint(light)
    private val thickness = th.px(2f)
    private val inset = th.px(12f)
    var currentArea = false
        set(value) { if (field != value) { field = value; invalidate() } }

    private val label = label

    init {
        contentDescription = label
    }

    fun wantedWidth(): Float = text.measureText(label) + 2 * inset

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}

    override fun onDraw(canvas: Canvas) {
        if (isFocused) canvas.drawRoundRect(box, box.height() / 2f, box.height() / 2f, line)
        text.color = if (isFocused) INK_ON_LIGHT else light
        canvas.drawText(label, box.left + inset,
            box.centerY() - (text.ascent() + text.descent()) / 2f, text)
        if (currentArea && !isFocused) {
            canvas.drawRect(box.left + inset, box.bottom - thickness, box.right - inset, box.bottom, line)
        }
    }
}

@SuppressLint("ViewConstructor")
internal class Dots(act: PageActivity, private val theme: Theme) : View(act) {
    private val bright = fillPaint(0xFFF6F8FA.toInt())
    private val dim = fillPaint(0x80C0C9D1.toInt())
    private var total = 0
    private var active = -1

    fun show(count: Int, selected: Int) {
        if (total == count && active == selected) return
        total = count
        active = selected
        contentDescription = if (selected >= 0) t("start.fullscreen.pages", selected + 1, count) else null
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (total < 2) return
        val pitch = theme.px(21f)
        val x = (width - (total - 1) * pitch) / 2f
        for (i in 0 until total) canvas.drawCircle(x + i * pitch, height / 2f, theme.px(4.5f), if (i == active) bright else dim)
    }
}

@SuppressLint("ViewConstructor")
internal class Caption(act: PageActivity, private val theme: Theme) : View(act) {
    private val kind = textPaint(theme.px(25f), 0xFFDCE2EA.toInt(), 500)
    private val title = textPaint(theme.px(116f), 0xFFF6F8FA.toInt(), 700)
    private val detail = textPaint(theme.px(29f), 0xFFD5DCE6.toInt())
    private val fitted = Fitted(title)
    private val detailFit = Fitted(detail)
    private val progress = fillPaint(0x55FFFFFF)
    private val position = fillPaint(0xFFF6F8FA.toInt())
    private val live = fillPaint(0xFFFFC181.toInt())
    private var summary: DestinationSummary? = null

    fun bind(summary: DestinationSummary) {
        this.summary = summary
        invalidate()
    }

    /** Its fade draws the texts at its alpha directly (no full-screen offscreen layer per frame). */
    override fun hasOverlappingRendering() = false

    override fun onDraw(canvas: Canvas) {
        val item = summary ?: return
        val x = theme.px(96f)
        val bar = item.progress in 0f..1f && item.imageShape != ArtShape.ALBUM
        var base = height - theme.px(257f)
        if (bar) {
            val y = base - theme.px(5f)
            val w = theme.px(360f)
            canvas.drawRoundRect(x, y, x + w, y + theme.px(4f), theme.px(2f), theme.px(2f), progress)
            canvas.drawRoundRect(x, y, x + w * item.progress, y + theme.px(4f), theme.px(2f), theme.px(2f), position)
            base -= theme.px(34f)
        }
        val maxWidth = minOf(width - 2 * x, theme.px(1060f))
        canvas.drawText(detailFit.of(item.detail, maxWidth), x, base, detail)
        val titleY = base - theme.px(if (item.detail.isBlank()) 28f else 64f)
        canvas.drawText(fitted.of(item.title, maxWidth), x, titleY, title)
        val kindY = titleY - theme.px(119f)
        val isLive = item.actions.firstOrNull()?.id?.startsWith(SpotlightSummaries.CHANNEL) == true
        if (isLive) canvas.drawCircle(x + theme.px(5f), kindY - theme.px(8f), theme.px(5f), live)
        canvas.drawText(item.status, x + if (isLive) theme.px(21f) else 0f, kindY, kind)
    }
}

@SuppressLint("ViewConstructor")
internal class Wallpaper(act: PageActivity, private val theme: Theme) : FrameLayout(act) {
    private val backdrop = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val square = ImageView(act).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        translationY = -theme.px(40f)
        clipToOutline = true
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(0xFF171D28.toInt())
            cornerRadius = theme.px(12f)
        }
    }
    private val shade = Shade(act)
    private var wallRequest: Images.Request? = null
    private var coverRequest: Images.Request? = null
    private var imageKey: Pair<String?, ArtShape>? = null

    init {
        setBackgroundColor(0xFF0B0D12.toInt())
        addView(backdrop, -1, -1)
        addView(shade, -1, -1)
        val size = theme.px(500f).roundToInt()
        addView(square, LayoutParams(size, size, Gravity.RIGHT or Gravity.CENTER_VERTICAL).apply {
            rightMargin = theme.px(174f).roundToInt()
        })
        square.visibility = GONE
    }

    fun clear() {
        wallRequest?.cancel()
        coverRequest?.cancel()
        imageKey = null
        backdrop.setImageDrawable(null)
        square.setImageDrawable(null)
    }

    fun bind(summary: DestinationSummary) {
        val next = summary.image to summary.imageShape
        if (next == imageKey) return
        clear()
        imageKey = next
        val album = summary.imageShape == ArtShape.ALBUM
        shade.album = album
        square.visibility = if (album && summary.image != null) VISIBLE else GONE
        val url = summary.image ?: return
        // An album's backdrop: blurred once on the decoding worker (1/8 of this size, box-blurred), not by a RenderEffect
        // that blurred the whole screen again on every frame of the crossfade. An app's banner (the Apps slide) too: a
        // 320 px banner over the whole screen is a soft colour field anyway.
        val soft = album || url.startsWith(Images.APP)
        val w = if (soft) BLURRED_W else theme.px(1920f).roundToInt().coerceAtMost(1920)
        val h = w * 9 / 16
        wallRequest = Images.load(url, w, h, alignX = if (soft) .5f else summary.imageAlignX, blur = soft) { image ->
            if (imageKey == next) backdrop.setImageBitmap(image)
        }
        if (album) {
            val size = theme.px(500f).roundToInt().coerceAtMost(640)
            coverRequest = Images.load(url, size, size) { image ->
                if (imageKey == next) square.setImageBitmap(image)
            }
        }
    }

    private companion object {
        /** An album's backdrop is decoded at an eighth of this and blurred there (≈ the 58 px blur it had before). */
        const val BLURRED_W = 1840
    }

    private class Shade(act: PageActivity) : View(act) {
        private val top = Paint()
        private val bottom = Paint()
        private val left = Paint()
        var album = false
            set(value) { if (value != field) { field = value; prepare(); invalidate() } }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = prepare()

        private fun prepare() {
            if (width == 0 || height == 0) return
            top.shader = LinearGradient(0f, 0f, 0f, height * .34f, 0xCC090D13.toInt(), 0x00090D13, Shader.TileMode.CLAMP)
            bottom.shader = LinearGradient(0f, height.toFloat(), 0f, height * .40f, 0xF7080B10.toInt(), 0x00080B10, Shader.TileMode.CLAMP)
            left.shader = LinearGradient(0f, 0f, width * .80f, 0f,
                if (album) 0xEE090D17.toInt() else 0xD9080B11.toInt(), 0x00090D17, Shader.TileMode.CLAMP)
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), top)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bottom)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), left)
        }
    }
}
