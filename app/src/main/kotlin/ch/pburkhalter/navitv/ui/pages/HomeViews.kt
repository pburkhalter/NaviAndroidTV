package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.SparseArray
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.HomeBoard
import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.kit.weight
import kotlin.math.roundToInt

/*
 * Zuhause's favourites and "Alle Geräte" (approved renderings 06, 07, 08; docs/design.md → Zuhause
 * favourites): the favourite tile, the device row, the icon pills of the title line and the column board. Same rules as
 * Components.kt: fixed sizes, texts on the design's baselines, everything measured when it is bound, nothing allocated
 * while drawing.
 */

/** The Zuhause line icon of a device kind (res/drawable/ic_home_*, the renderings' icons). */
internal fun homeIcon(kind: DeviceKind): Int = when (kind) {
    DeviceKind.LIGHT -> R.drawable.ic_home_light
    DeviceKind.COVER -> R.drawable.ic_home_cover
    DeviceKind.CLIMATE -> R.drawable.ic_home_climate
    DeviceKind.FAN -> R.drawable.ic_home_fan
    DeviceKind.MEDIA -> R.drawable.ic_home_media
    DeviceKind.SWITCH -> R.drawable.ic_home_switch
    DeviceKind.SCENE, DeviceKind.SCRIPT, DeviceKind.BUTTON -> R.drawable.ic_home_scene
    else -> R.drawable.ic_home_device
}

/**
 * The icon disc's colour (06/07): the warm `on` for a device that is on, `heat` for a heating that heats, else the ink
 * faintly ([idle]: a tile's 8 %, a row's 6 %; an unreachable device less).
 */
internal fun discFill(th: Theme, s: EntityState?, idle: Int): Int = when {
    s != null && !s.available -> inkAlpha(th, 0x0A)
    !HomeBoard.isOn(s) -> inkAlpha(th, idle)
    s!!.kind == DeviceKind.CLIMATE -> th.heat
    else -> th.on
}

internal fun inkAlpha(th: Theme, alpha: Int): Int = (th.ink and 0xFFFFFF) or (alpha shl 24)

/**
 * One view's copies of the Zuhause icons, tinted with the ink once. Not shared between views: a VectorDrawable keeps one
 * set of bounds per frame, so two views drawing the same copy at different places would both draw at the last one's.
 */
internal class IconSet(private val ctx: Context, private val tint: Int) {
    private val made = SparseArray<Drawable>(4)

    operator fun get(res: Int): Drawable = made[res] ?: ctx.getDrawable(res)!!.mutate().also { it.setTint(tint); made.put(res, it) }
}

/** Draws [d] as a [size] px square centred on [cx], [cy] (its bounds change only when the place does). */
internal fun drawIcon(canvas: Canvas, d: Drawable, cx: Float, cy: Float, size: Float) {
    val s = size.roundToInt()
    val l = (cx - size / 2).roundToInt()
    val t = (cy - size / 2).roundToInt()
    val b = d.bounds
    if (b.left != l || b.top != t || b.right != l + s || b.bottom != t + s) d.setBounds(l, t, l + s, t + s)
    d.draw(canvas)
}

/**
 * A favourite (06): `lit` while it is on, else `calm`, radius `card`; the icon disc (48 px, 22 px in), the live value
 * right-aligned (40 px; bold ink, regular muted while off), the name (24, 600) at 122, its room and state (caption,
 * muted) at 152 and, for a device with a level, a 6 px bar 16 px above the bottom. A scene shows "▶ Starten" (a
 * primary pill) in place of the value. On the edit page a [picked] tile is `primary` (it moves with the arrows).
 */
@SuppressLint("ViewConstructor")
class FavoriteTile(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    private val icons = IconSet(ctx, th.ink)
    private var icon = 0
    private var disc = 0
    private var lit = false
    private var scene = false
    private var name = ""
    private var line = ""
    /** The line when [line] does not fit ("Wohnzimmer" for "Wohnzimmer · Warmweiss"), and the one chosen for the width. */
    private var short = ""
    private var shownFor = -1f
    private var shown = ""
    private var value = ""
    private var strong = true
    private var level = -1
    var picked = false
        set(v) { if (v == field) return; field = v; invalidate() }

    private val litFill = fillPaint(th.lit)
    private val calmFill = fillPaint(th.calm)
    private val pickedFill = fillPaint(th.primary)
    private val discPaint = fillPaint(0)
    private val strongFit = Fitted(textPaint(th.px(40f), th.ink, 700, Paint.Align.RIGHT))
    private val softFit = Fitted(textPaint(th.px(40f), th.muted, 400, Paint.Align.RIGHT))
    private val nameFit = Fitted(textPaint(th.body, th.ink, 600))
    private val lineFit = Fitted(textPaint(th.caption, th.muted))
    private val track = fillPaint(inkAlpha(th, 0x22))
    private val bar = fillPaint(th.ink)
    private val pill = fillPaint(th.primary)
    private val pillText = textPaint(th.caption, th.ink, 600)
    private val start = t("home.start")
    private val startW = pillText.measureText(start)
    /** ‹ › at the sides of a tile that is carried (made for the size, drawn only while [picked]). */
    private val arrows = android.graphics.Path()
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(3f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }

    init {
        radius = th.cardRadius
        fairyX = 0.95f; fairyY = 0.04f; fairyScale = 0.45f
    }

    override fun sized() {
        val cy = box.top + th.px(95f)
        val h = th.px(9f)
        val w = th.px(5f)
        val l = box.left + th.px(8f)
        val r = box.right - th.px(8f)
        arrows.reset()
        arrows.moveTo(l + w, cy - h); arrows.lineTo(l, cy); arrows.lineTo(l + w, cy + h)
        arrows.moveTo(r - w, cy - h); arrows.lineTo(r, cy); arrows.lineTo(r - w, cy + h)
    }

    /**
     * What the tile shows; redrawn only when something changed. [short]: the line without its detail, shown when [line]
     * does not fit (a cut "Warmw…" reads worse than none). [level] 0..100 draws the bar, −1 none.
     */
    fun bind(icon: Int, disc: Int, lit: Boolean, name: String, line: String, short: String, value: String, strong: Boolean, level: Int, scene: Boolean) {
        if (icon == this.icon && disc == this.disc && lit == this.lit && name == this.name && line == this.line && short == this.short &&
            value == this.value && strong == this.strong && level == this.level && scene == this.scene) return
        this.icon = icon; this.disc = disc; this.lit = lit; this.name = name; this.line = line; this.short = short; this.value = value
        this.strong = strong; this.level = level; this.scene = scene
        shownFor = -1f
        contentDescription = if (scene) "$name, $start" else listOf(name, value, line).filter { it.isNotEmpty() }.joinToString(", ")
        invalidate()
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, if (picked) pickedFill else if (lit) litFill else calmFill)
        if (picked) canvas.drawPath(arrows, arrowPaint)
        val p = th.px(22f)
        val d = th.px(24f)
        val cx = r.left + p + d
        val cy = r.top + p + d
        discPaint.color = disc
        canvas.drawCircle(cx, cy, d, discPaint)
        if (icon != 0) drawIcon(canvas, icons[icon], cx, cy, th.px(26f))
        if (scene) {
            // render.py 06: a 120 × 48 primary pill at the value's place, ▶ (18 px) and "Starten" centred in it.
            val pr = r.right - p
            val pl = pr - th.px(120f)
            val pt = r.top + p
            val pb = pt + th.px(48f)
            canvas.drawRoundRect(pl, pt, pr, pb, d, d, pill)
            val iw = th.px(18f)
            val x0 = (pl + pr) / 2 - (iw + th.px(8f) + startW) / 2
            val my = (pt + pb) / 2
            drawIcon(canvas, icons[R.drawable.ic_home_play], x0 + iw / 2, my, iw)
            canvas.drawText(start, x0 + iw + th.px(8f), my + pillText.textSize * 0.36f, pillText)
        } else {
            val f = if (strong) strongFit else softFit
            canvas.drawText(f.of(value, r.width() - 2 * p - 2 * d - th.px(12f)), r.right - p, r.top + th.px(62f), f.paint)
        }
        val tw = r.width() - 2 * p
        canvas.drawText(nameFit.of(name, tw), r.left + p, r.top + th.px(122f), nameFit.paint)
        if (tw != shownFor) { shownFor = tw; shown = if (lineFit.paint.measureText(line) <= tw) line else short }
        canvas.drawText(lineFit.of(shown, tw), r.left + p, r.top + th.px(152f), lineFit.paint)
        if (level >= 0) {
            val b = r.bottom - th.px(16f)
            val top = b - th.px(6f)
            val rr = th.px(3f)
            canvas.drawRoundRect(r.left + p, top, r.right - p, b, rr, rr, track)
            if (level > 0) canvas.drawRoundRect(r.left + p, top, r.left + p + tw * level / 100f, b, rr, rr, bar)
        }
    }
}

/**
 * A device of "Alle Geräte" (07): 66 px, radius `row`; `row` fill, `lit` while it is on, the light `primary` white when
 * focused (under the rim), `veil` and 55 % opacity while it is unreachable. The icon disc (44 px, 11 px in), the name
 * (24, 600) 69 px in, ★ (18 px) after it for a favourite, the value right-aligned 20 px from the end (bold ink, or
 * regular muted while off).
 */
@SuppressLint("ViewConstructor")
class DeviceRow(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    private val icons = IconSet(ctx, th.ink)
    private var icon = 0
    private var disc = 0
    private var lit = false
    private var offline = false
    private var name = ""
    private var value = ""
    private var strong = true
    private var star = false
    private var valueW = 0f
    /** The cut name drawn last and its width (measured once per cut, for the ★ after it). */
    private var drawnName: String? = null
    private var drawnW = 0f

    private val rowFill = fillPaint(th.rowFill)
    private val litFill = fillPaint(th.lit)
    private val focusFill = fillPaint(th.light)
    private val veilFill = fillPaint(th.veil)
    private val discPaint = fillPaint(0)
    private val nameFit = Fitted(textPaint(th.body, th.ink, 600))
    private val strongPaint = textPaint(th.body, th.ink, 700, Paint.Align.RIGHT)
    private val softPaint = textPaint(th.body, th.muted, 400, Paint.Align.RIGHT)

    init {
        radius = th.rowRadius
        fairyX = 0.97f; fairyY = 0.08f; fairyScale = 0.38f
    }

    fun bind(icon: Int, disc: Int, lit: Boolean, offline: Boolean, name: String, value: String, strong: Boolean, star: Boolean) {
        alpha = if (offline) 0.55f else 1f
        if (icon == this.icon && disc == this.disc && lit == this.lit && offline == this.offline && name == this.name &&
            value == this.value && strong == this.strong && star == this.star) return
        this.icon = icon; this.disc = disc; this.lit = lit; this.offline = offline; this.name = name; this.value = value
        this.strong = strong; this.star = star
        valueW = (if (strong) strongPaint else softPaint).measureText(value)
        contentDescription = "$name, $value"
        invalidate()
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, if (focused) focusFill else if (offline) veilFill else if (lit) litFill else rowFill)
        val d = th.px(22f)
        val cx = r.left + th.px(11f) + d
        val cy = r.centerY()
        discPaint.color = disc
        canvas.drawCircle(cx, cy, d, discPaint)
        if (icon != 0) drawIcon(canvas, icons[icon], cx, cy, th.px(24f))
        val base = cy + th.body * 0.36f
        val vx = r.right - th.px(20f)
        canvas.drawText(value, vx, base, if (strong) strongPaint else softPaint)
        val x = r.left + th.px(69f)
        val starW = if (star) th.px(18f + 16f) else 0f
        val s = nameFit.of(name, vx - valueW - th.px(16f) - starW - x)
        if (s !== drawnName) { drawnName = s; drawnW = nameFit.paint.measureText(s) }
        canvas.drawText(s, x, base, nameFit.paint)
        if (star) drawIcon(canvas, icons[R.drawable.ic_home_star], x + drawnW + th.px(16f + 9f), cy, th.px(18f))
    }
}

/**
 * A pill with an icon before its label: the title line's "⇅ Nach Raum" and "Nur eingeschaltete" (07: 48 px, caption,
 * `calm`; [on] = `primary` and bold), "Entfernen" on the edit page, and the control pages' "☆ Zu Favoriten" (08: 64 px,
 * body, bold, `surface`). Its width comes from [widthFor] (the bold label, so switching [on] moves nothing).
 */
@SuppressLint("ViewConstructor")
class IconPill(
    ctx: Context, th: Theme, label: String, icon: Int, private val size: Float, private val iconSize: Float,
    private val padL: Float, private val gap: Float, private val padR: Float, idle: Int, private val bold: Boolean = false,
) : FocusItem(ctx, th, seam = true) {
    private val icons = IconSet(ctx, th.ink)
    private val text = textPaint(size, th.ink, if (bold) 600 else 400)
    private val measure = textPaint(size, th.ink, 600)
    private val idleFill = fillPaint(idle)
    private val onFill = fillPaint(th.primary)
    var label: String = label
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var icon: Int = icon
        set(v) { if (v == field) return; field = v; invalidate() }
    var on = false
        set(v) { if (v == field) return; field = v; invalidate() }

    init {
        contentDescription = label
        fairyX = 0.9f; fairyY = 0f; fairyScale = 0.4f
    }

    fun widthFor(label: String = this.label): Float = padL + iconSize + gap + measure.measureText(label) + padR

    override fun sized() { radius = box.height() / 2 }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        val fill = if (on) onFill else idleFill
        if (fill.alpha != 0) canvas.drawRoundRect(r, radius, radius, fill)
        drawIcon(canvas, icons[icon], r.left + padL + iconSize / 2, r.centerY(), iconSize)
        text.typeface = weight(if (on || bold || focused) 600 else 400)
        canvas.drawText(label, r.left + padL + iconSize + gap, r.centerY() + size * 0.36f, text)
    }
}

/**
 * "Alle Geräte"'s columns (07): four columns of [ROWS] rows from y 338 (66 px, 76 apart), the heading (section, bold)
 * at 310 with "N an" / "alles aus" (caption, muted) at the column's right end. More groups than four: the window of
 * columns moves by one when the focus leaves the fourth (or the first) to the side; a group longer than [ROWS] scrolls
 * by whole rows with the focus. The rows are fixed views bound by index (nothing is made while moving). Keys inside
 * are explicit: Up/Down in the column, Left/Right to the same row of the next column, Up from the first row to [up].
 */
@SuppressLint("ViewConstructor")
class DeviceBoard(
    ctx: Context, private val th: Theme,
    private val bindRow: (DeviceRow, HomeBoard.Device) -> Unit,
    private val countOn: (HomeBoard.Group) -> Int,
    private val up: (View) -> View?,
    onOpen: (String) -> Unit,
) : FixedLayer(ctx) {
    private class Column(val title: BaselineText, val count: BaselineText, val rows: List<DeviceRow>) {
        /** The group it shows (−1 none) and its first row. */
        var group = -1
        var top = 0
    }

    var groups: List<HomeBoard.Group> = emptyList()
        private set
    /** The group the first column shows. */
    private var first = 0
    private val cols: List<Column>

    init {
        val m = th.margin
        val gap = th.cardGap
        val w = (th.canvasW * th.scale - 2 * m - 3 * gap) / 4
        cols = List(4) { c ->
            val x = m + c * (w + gap)
            Column(
                text(textPaint(th.section, th.ink, 700), x, th.px(310f), w - th.px(120f)),
                text(textPaint(th.caption, th.muted, 400, Paint.Align.RIGHT), x + w, th.px(310f), th.px(160f)),
                List(ROWS) { r ->
                    item(DeviceRow(context, th).apply { onClick = { (payload as? String)?.let(onOpen) } }, x, th.px(338f + r * 76f), w, th.px(66f))
                },
            )
        }
    }

    /** New columns; [keep]: the window and the columns' scroll stay where they are (clamped), and the focused place. */
    fun setGroups(g: List<HomeBoard.Group>, keep: Boolean) {
        val f = focused()
        groups = g
        if (!keep) { first = 0; cols.forEach { it.top = 0 } }
        first = first.coerceIn(0, maxOf(0, g.size - cols.size))
        cols.forEachIndexed { c, col -> bind(col, first + c) }
        if (f != null) focusRow(cols[f.first], f.second) ?: firstRow()?.requestFocus()
    }

    /** A device changed: its row where it shows, and its column's count. */
    fun changed(id: String) {
        for (col in cols) {
            val g = groups.getOrNull(col.group) ?: continue
            val i = g.devices.indexOfFirst { it.id == id }
            if (i < 0) continue
            bindCount(col, g)
            val r = i - col.top
            if (r in 0 until ROWS) bindRow(col.rows[r], g.devices[i])
        }
    }

    /** The first column's first row (the view's first focus), if there is one. */
    fun firstRow(): View? = cols.firstOrNull()?.rows?.firstOrNull()?.takeIf { it.visibility == VISIBLE }

    private fun bind(col: Column, gi: Int) {
        val g = groups.getOrNull(gi)
        col.group = if (g == null) -1 else gi
        col.title.text = g?.title.orEmpty()
        col.top = col.top.coerceIn(0, maxOf(0, (g?.devices?.size ?: 0) - ROWS))
        if (g == null) col.count.text = "" else bindCount(col, g)
        col.rows.forEachIndexed { r, row ->
            val d = g?.devices?.getOrNull(col.top + r)
            row.payload = d?.id
            if (d != null) bindRow(row, d)
            val v = if (d == null) INVISIBLE else VISIBLE
            if (row.visibility != v) row.visibility = v
        }
    }

    private fun bindCount(col: Column, g: HomeBoard.Group) {
        val n = countOn(g)
        col.count.text = if (n == 0) t("home.col_all_off") else t("home.state.n_on", n)
    }

    /** The focused row as (column, row), or null. */
    private fun focused(): Pair<Int, Int>? {
        for ((c, col) in cols.withIndex()) for ((r, row) in col.rows.withIndex()) if (row.isFocused) return c to r
        return null
    }

    /** Focuses row [r] of [col] (or its last one); null when the column shows nothing. */
    private fun focusRow(col: Column, r: Int): View? {
        val g = groups.getOrNull(col.group) ?: return null
        val n = minOf(ROWS, g.devices.size - col.top)
        if (n <= 0) return null
        return col.rows[r.coerceIn(0, n - 1)].also { it.requestFocus() }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        val (c, r) = focused() ?: return super.dispatchKeyEvent(event)
        val col = cols[c]
        val size = groups.getOrNull(col.group)?.devices?.size ?: 0
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                when {
                    r > 0 -> col.rows[r - 1].requestFocus()
                    col.top > 0 -> { col.top--; bind(col, col.group) }
                    else -> up(col.rows[r])?.requestFocus()
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (col.top + r + 1 < size) {
                    if (r + 1 < ROWS) col.rows[r + 1].requestFocus() else { col.top++; bind(col, col.group) }
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val d = if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                val target = cols.getOrNull(c + d)
                if (target != null && target.group >= 0) { focusRow(target, r); return true }
                // The window moves by one column where there are more groups to that side; at the ends nothing happens.
                val next = first + d
                if (target == null && next >= 0 && next + cols.size <= groups.size) {
                    first = next
                    cols.forEachIndexed { i, cc -> cc.top = 0; bind(cc, first + i) }
                    focusRow(col, r)
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        /** Rows a column shows (07: 338 + 8 × 76 ends above the hint line at 1000). */
        const val ROWS = 8
    }
}
