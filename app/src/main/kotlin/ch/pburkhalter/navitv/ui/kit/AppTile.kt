package ch.pburkhalter.navitv.ui.kit

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import ch.pburkhalter.navitv.data.AppArt
import ch.pburkhalter.navitv.data.AppEntry
import ch.pburkhalter.navitv.data.Apps
import ch.pburkhalter.navitv.theme.Theme

/**
 * An app as a tile (the Apps page's row, the full-screen Start's small banners): its TV banner, else its icon and name
 * on the calm surface. The picture is decoded at the tile's size when it is bound ([Apps.art]: a worker, a small LRU of
 * GPU bitmaps). [lift] > 1: the focused tile comes up by that scale (owner 2026-12-04, Fokus's Apps: ≈ 3.5 %), a
 * RenderNode property of this view alone — nothing is laid out or recorded again.
 */
@SuppressLint("ViewConstructor")
open class AppTile(ctx: Context, th: Theme, private val lift: Float = 1f) : FocusItem(ctx, th), HoldsPictures {
    var entry: AppEntry? = null
        set(v) { if (v === field && art != null) return; field = v; art = null; contentDescription = v?.label; invalidate(); v?.let { askArt(it) } }
    private val surface = fillPaint(th.surface)
    private val label = Fitted(textPaint(th.px(26f), th.ink, 600, Paint.Align.CENTER))
    private val clip = Path()
    /** The app's picture at the tile's size, or null while it decodes (the label on the surface shows meanwhile). */
    private var art: AppArt? = null
    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val iconRect = RectF()

    override fun sized() {
        clip.reset()
        clip.addRoundRect(box, radius, radius, Path.Direction.CW)
        entry?.let { askArt(it) }
    }

    private fun askArt(e: AppEntry) {
        if (box.width() <= 0f) return
        Apps.art(context, e, box.width().toInt(), box.height().toInt(), (box.height() * 0.42f).toInt()) { a -> if (entry === e) { art = a; invalidate() } }
    }

    override fun dropPicture() { art = null }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (lift <= 1f) return
        val s = if (gainFocus) lift else 1f
        animate().cancel()
        if (scaleX != s) animate().scaleX(s).scaleY(s).setDuration(LIFT_MS).start()
    }

    /** At rest at once (a recycled cell bound to another app, the page hidden). */
    fun settle() {
        animate().cancel()
        val s = if (isFocused && lift > 1f) lift else 1f
        scaleX = s
        scaleY = s
    }

    override fun drawUnder(canvas: Canvas, r: RectF) {
        val a = art ?: return
        if (!a.banner) return
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawBitmap(a.bitmap, null, r, artPaint)
        canvas.restore()
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        val e = entry ?: return
        if (art?.banner == true) return
        canvas.drawRoundRect(r, radius, radius, surface)
        val s = r.height() * 0.42f
        art?.let { a ->
            iconRect.set(r.centerX() - s / 2, r.top + r.height() * 0.14f, r.centerX() + s / 2, r.top + r.height() * 0.14f + s)
            canvas.drawBitmap(a.bitmap, null, iconRect, artPaint)
        }
        val base = if (art == null) r.centerY() + label.paint.textSize * 0.36f else r.bottom - r.height() * 0.16f
        canvas.drawText(label.of(e.label, r.width() - th.px(24f)), r.centerX(), base, label.paint)
    }

    private companion object {
        const val LIFT_MS = 140L
    }
}
