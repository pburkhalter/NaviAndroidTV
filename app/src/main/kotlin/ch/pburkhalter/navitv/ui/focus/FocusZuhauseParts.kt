package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.HomeFavorites
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.core.Room
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackPage

// Fokus's Zuhause views behind the Übersicht (docs/designs.md → Fokus; mockups zuhause_raum, _licht, _rollo, _heizung,
// _szene, _alle, _favoriten): the same data and actions as Klar's (Home.kt), in Fokus's look — no title lines under the
// path, calm fills, white focus, the accent only for what is on.

/** The text on a white (focused) Fokus control. */
private const val INK_ON_WHITE = FocusHeader.FOCUS_INK

// ---- small parts ---------------------------------------------------------------------------------------------------

/**
 * A choice among two or three („An“ / „Aus“, „Offen“ / „Zu“): idle a calm fill, the chosen one a ring and text in the
 * accent, focused white with dark text.
 */
@SuppressLint("ViewConstructor")
internal class FChip(ctx: Context, th: Theme, label: String) : FocusItem(ctx, th) {
    private val text = textPaint(th.px(22f), th.ink, 500, Paint.Align.CENTER)
    private val idle = fillPaint(th.calm)
    private val lit = fillPaint(th.focusSolid ?: th.ink)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(2f); color = th.on }
    var chosen = false
        set(v) { if (v == field) return; field = v; tint(); invalidate() }
    var label: String = label
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }

    init { contentDescription = label }

    override fun sized() { radius = box.height() / 2 }

    private fun tint() { text.color = if (isFocused) INK_ON_WHITE else if (chosen) th.on else th.ink }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        tint()
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRoundRect(box, radius, radius, if (isFocused) lit else idle)
        if (chosen && !isFocused) canvas.drawRoundRect(box, radius, radius, ring)
        canvas.drawText(label, box.centerX(), box.centerY() - (text.ascent() + text.descent()) / 2, text)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
}

/**
 * A level as a row (Helligkeit, Position, Lautstärke): its name and value over a track with a knob; focused the row
 * gets the white rim and a faint fill (Fokus: a focused slider is a rimmed row). Left/Right in [step]s; [onStep] on every
 * key, [onRelease] when the key is let go (like Klar's slider).
 */
@SuppressLint("ViewConstructor")
internal class FSliderRow(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    private val name = textPaint(th.px(22f), th.ink, 500)
    private val num = textPaint(th.px(22f), th.muted, 400, Paint.Align.RIGHT)
    private val fill = fillPaint(th.calm)
    private val track = fillPaint(th.track)
    private val done = fillPaint(th.ink)
    private val knob = fillPaint(th.ink)
    var label = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var shown = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var value = 0
        set(v) { if (v == field) return; field = v; invalidate() }
    var step = 5
    var onStep: ((Int) -> Unit)? = null
    var onRelease: ((Int) -> Unit)? = null

    init { radius = th.px(16f) }

    override fun onDraw(canvas: Canvas) {
        val f = isFocused
        if (f) { canvas.drawRoundRect(box, radius, radius, fill); rimOuter(canvas, box, radius) }
        val x0 = box.left + th.px(28f)
        val x1 = box.right - th.px(28f)
        canvas.drawText(label, x0, box.top + th.px(44f), name)
        canvas.drawText(shown, x1, box.top + th.px(44f), num)
        val y = box.top + th.px(86f)
        val h = th.px(6f)
        canvas.drawRoundRect(x0, y - h / 2, x1, y + h / 2, h / 2, h / 2, track)
        val kx = x0 + (x1 - x0) * value / 100f
        canvas.drawRoundRect(x0, y - h / 2, kx, y + h / 2, h / 2, h / 2, done)
        canvas.drawCircle(kx, y, th.px(if (f) 13f else 10f), knob)
        if (f) rimInner(canvas, box, radius)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val d = when (keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> -step; KeyEvent.KEYCODE_DPAD_RIGHT -> step; else -> 0 }
        if (d == 0) return super.onKeyDown(keyCode, event)
        val v = (value + d).coerceIn(0, 100)
        if (v != value) { value = v; onStep?.invoke(v) }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { onRelease?.invoke(value); return true }
        return super.onKeyUp(keyCode, event)
    }
}

/**
 * A device's sign on its page: large, on a soft glow in the accent while it is on (the glow's shader is made when the
 * view gets its size, never while drawing).
 */
@SuppressLint("ViewConstructor")
internal class DeviceSign(ctx: Context, private val th: Theme) : View(ctx) {
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val disc = fillPaint(th.calm)
    private var sign: Drawable? = null
    private var icon = 0
    var on = false
        set(v) { if (v == field) return; field = v; sign?.setTint(if (v) th.on else th.ink); invalidate() }

    init { isFocusable = false }

    fun bind(icon: Int, on: Boolean) {
        if (icon != this.icon) { this.icon = icon; sign = context.getDrawable(icon)?.mutate(); place() }
        sign?.setTint(if (on) th.on else th.ink)
        this.on = on
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val c = th.on and 0xFFFFFF
        glow.shader = RadialGradient(w / 2f, h / 2f, minOf(w, h) / 2f, intArrayOf(c or 0x99000000.toInt(), c or 0x40000000, c), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        place()
    }

    private fun place() {
        val s = sign ?: return
        val size = (minOf(width, height) * 0.36f).toInt()
        s.setBounds((width - size) / 2, (height - size) / 2, (width + size) / 2, (height + size) / 2)
    }

    override fun onDraw(canvas: Canvas) {
        val r = minOf(width, height) / 2f
        if (on) canvas.drawCircle(width / 2f, height / 2f, r, glow) else canvas.drawCircle(width / 2f, height / 2f, r * 0.62f, disc)
        sign?.draw(canvas)
    }

    override fun hasOverlappingRendering() = false
}

/** „☆ Zu Favoriten“ / „★ In Favoriten“ as a Fokus pill; with six already it opens the favourites' edit page. */
internal class FavoritePill(private val page: StackPage, private val th: Theme) {
    val button = FButton(page.context, th, t("focus.home.fav_add"), R.drawable.ic_home_star_outline)
    private var id = ""

    init {
        button.onClick = {
            if (HomeRepo.isFavorite(page.host.main, id)) HomeRepo.removeFavorite(page.host.main, id)
            else if (HomeRepo.addFavorite(page.host.main, id) == HomeFavorites.Added.FULL) page.host.push(page.host.page(FocusFavoritesPage::class.java) { FocusFavoritesPage(page.host) })
            refresh()
        }
    }

    fun bind(id: String) { this.id = id; refresh() }

    fun refresh() {
        if (id.isEmpty()) return
        val inFav = HomeRepo.isFavorite(page.host.main, id)
        button.label = if (inFav) t("focus.home.fav_in") else t("focus.home.fav_add")
        button.icon = if (inFav) R.drawable.ic_home_star else R.drawable.ic_home_star_outline
        button.on = inFav
    }
}

/** A device's control page, or (a scene) its question. */
internal fun StackPage.openDeviceIn(rooms: List<Room>, id: String) {
    val room = rooms.firstOrNull { id in it.entityIds } ?: ch.pburkhalter.navitv.ui.pages.wholeHome(id)
    host.push(host.page(FocusControlPage::class.java) { FocusControlPage(host) }.also { it.bind(room, id) })
}

internal fun StackPage.askScene(sc: HomeRepo.Scene, room: Room?) =
    host.push(host.page(FocusScenePage::class.java) { FocusScenePage(host) }.also { it.bind(sc, room) })

/** A device as a row of Alle Geräte or the favourites' list: sign, name, value at the right; white when focused. */
@SuppressLint("ViewConstructor")
internal class DevRow(ctx: Context, th: Theme, val id: String) : FocusItem(ctx, th) {
    private val namePaint = textPaint(th.px(23f), th.ink, 400)
    private val valuePaint = textPaint(th.px(20f), th.muted, 400, Paint.Align.RIGHT)
    private val nameFit = Fitted(namePaint)
    private val lit = fillPaint(th.focusSolid ?: th.ink)
    private var sign: Drawable? = null
    private var icon = 0
    private var name = ""
    private var value = ""
    var on = false
        private set

    init { radius = th.px(12f) }

    fun bind(icon: Int, name: String, value: String, on: Boolean) {
        if (icon != this.icon) { this.icon = icon; sign = context.getDrawable(icon)?.mutate(); place() }
        this.name = name
        this.value = value
        this.on = on
        contentDescription = "$name, $value"
        tint()
        invalidate()
    }

    override fun sized() = place()

    private fun place() {
        val s = sign ?: return
        val size = th.px(24f).toInt()
        val l = (box.left + th.px(14f)).toInt()
        val t = (box.centerY() - size / 2f).toInt()
        s.setBounds(l, t, l + size, t + size)
    }

    private fun tint() {
        val f = isFocused
        sign?.setTint(if (f) INK_ON_WHITE else if (on) th.on else th.muted)
        namePaint.color = if (f) INK_ON_WHITE else th.ink
        valuePaint.color = if (f) INK_ON_WHITE else if (on) th.on else th.muted
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        tint()
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onDraw(canvas: Canvas) {
        if (isFocused) canvas.drawRoundRect(box, radius, radius, lit)
        sign?.draw(canvas)
        val base = box.centerY() - (namePaint.ascent() + namePaint.descent()) / 2
        val vw = valuePaint.measureText(value)
        canvas.drawText(nameFit.of(name, box.width() - th.px(70f) - vw - th.px(24f)), box.left + th.px(52f), base, namePaint)
        canvas.drawText(value, box.right - th.px(14f), base, valuePaint)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
}

/** A favourite as a numbered row: number, ⋮⋮, sign, name, where; focused white with „Verschieben · Entfernen“; picked up a ring in the accent. */
@SuppressLint("ViewConstructor")
internal class FavRow(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    private val numPaint = textPaint(th.px(21f), th.muted, 400)
    private val namePaint = textPaint(th.px(25f), th.ink, 500)
    private val wherePaint = textPaint(th.px(19f), th.muted, 400)
    private val actPaint = textPaint(th.px(19f), INK_ON_WHITE, 400, Paint.Align.RIGHT)
    private val lit = fillPaint(th.focusSolid ?: th.ink)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(2.5f); color = th.on }
    private val dots = fillPaint(th.muted)
    private val actions = t("focus.home.fav_row_actions")
    private var sign: Drawable? = null
    private var icon = 0
    private var num = ""
    private var name = ""
    private var where = ""
    private var picked = false

    init { radius = th.px(14f) }

    fun bind(n: Int, icon: Int, name: String, where: String, picked: Boolean) {
        if (icon != this.icon) { this.icon = icon; sign = context.getDrawable(icon)?.mutate(); place() }
        num = n.toString()
        this.name = name
        this.where = where
        this.picked = picked
        contentDescription = "$n $name"
        tint()
        invalidate()
    }

    override fun sized() = place()

    private fun place() {
        val s = sign ?: return
        val size = th.px(26f).toInt()
        val l = (box.left + th.px(110f)).toInt()
        val t = (box.centerY() - size / 2f).toInt()
        s.setBounds(l, t, l + size, t + size)
    }

    private fun tint() {
        val f = isFocused
        val ink = if (f) INK_ON_WHITE else th.ink
        sign?.setTint(ink)
        namePaint.color = ink
        numPaint.color = if (f) INK_ON_WHITE else th.muted
        wherePaint.color = if (f) INK_ON_WHITE else th.muted
        dots.color = if (f) INK_ON_WHITE else th.muted
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        tint()
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onDraw(canvas: Canvas) {
        if (isFocused) canvas.drawRoundRect(box, radius, radius, lit)
        if (picked) canvas.drawRoundRect(box, radius, radius, ring)
        val cy = box.centerY()
        val base = cy - (namePaint.ascent() + namePaint.descent()) / 2
        canvas.drawText(num, box.left + th.px(24f), base, numPaint)
        val dx = box.left + th.px(70f)
        for (r in 0..2) for (c in 0..1) canvas.drawCircle(dx + c * th.px(8f), cy - th.px(8f) + r * th.px(8f), th.px(2f), dots)
        sign?.draw(canvas)
        canvas.drawText(name, box.left + th.px(156f), base, namePaint)
        canvas.drawText(where, box.left + th.px(176f) + namePaint.measureText(name), base, wherePaint)
        if (isFocused) canvas.drawText(actions, box.right - th.px(20f), base, actPaint)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
}
