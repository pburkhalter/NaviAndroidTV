package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.HomeBoard
import ch.pburkhalter.navitv.content.HomeFavorites
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.HomeText
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.HomeFeature
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.Room
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.pages.BaselineText
import ch.pburkhalter.navitv.ui.pages.FavoriteBinder
import ch.pburkhalter.navitv.ui.pages.Fitted
import ch.pburkhalter.navitv.ui.pages.FixedLayer
import ch.pburkhalter.navitv.ui.pages.FocusItem
import ch.pburkhalter.navitv.ui.pages.MediaCard
import ch.pburkhalter.navitv.ui.pages.Recycling
import ch.pburkhalter.navitv.ui.pages.RecyclingGrid
import ch.pburkhalter.navitv.ui.pages.StackHost
import ch.pburkhalter.navitv.ui.pages.StackPage
import ch.pburkhalter.navitv.ui.pages.deviceValue
import ch.pburkhalter.navitv.ui.pages.fillPaint
import ch.pburkhalter.navitv.ui.pages.homeIcon
import ch.pburkhalter.navitv.ui.pages.keys
import ch.pburkhalter.navitv.ui.pages.loadPicture
import ch.pburkhalter.navitv.ui.pages.rimPad
import ch.pburkhalter.navitv.ui.pages.rowsHeight
import ch.pburkhalter.navitv.ui.pages.textPaint
import java.text.Collator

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

// ---- a room ----------------------------------------------------------------------------------------------------------

/**
 * A room's picture and status on the left, its scenes and device tiles on the right.
 */
@SuppressLint("ViewConstructor")
internal class FocusRoomPage(host: StackHost) : StackPage(host) {
    private val gap = px(24f)
    private val pic = put(MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = px(14f) }, m, px(150f), px(560f), px(470f))
    private val name = text(textPaint(px(56f), th.ink, 700), m, px(700f), px(560f))
    private val line = text(textPaint(px(24f), th.muted, 400), m, px(746f), px(560f))
    private val x0 = m + px(664f)
    private val devLabel = text(textPaint(px(21f), th.muted, 500), x0, px(168f), px(400f), text = t("focus.home.devices"))
    private val tileW = (right - x0 - 2 * gap) / 3
    private val grid: RecyclingGrid<FavTile>
    private val sceneRow = FocusSceneRow(act, th, right - x0, columns = 4, cardHeight = 112f, openScene = { askScene(it, room) }) {
        host.push(host.page(FocusScenesPage::class.java) { FocusScenesPage(host) }.also { it.bind(room) })
    }
    private var room: Room? = null
    private var ids: List<String> = emptyList()
    private var watch: AutoCloseable? = null
    private var req = 0

    init {
        val pad = rimPad(th)
        sceneRow.addTo(this, x0, px(150f))
        grid = RecyclingGrid(context, 3, tileW, px(DEVICE_H), gap, px(DEVICE_H + 24f), { FavTile(context, th).also { c -> c.onClick = { open(c) } } }) { c, i -> bindTile(c, i) }
        put(grid, x0 - pad, px(190f) - pad, right - x0 + 2 * pad, rowsHeight(th, px(190f), px(DEVICE_H), px(DEVICE_H + 24f)) + 2 * pad)
    }

    override val crumb: String? get() = room?.name
    override val art: String? get() = fokusRoomArt(th, room?.name)
    override val content: Recycling get() = grid

    override fun defaultFocus(): View? = grid.cellFor(grid.focusIndex)?.takeIf { grid.ready() } ?: sceneRow.first()

    fun bind(r: Room) {
        val same = r.id == room?.id
        room = r
        ids = r.entityIds
        name.text = r.name
        val art = fokusRoomArt(th, r.name)
        pic.image = null
        pic.loadPicture(art?.let { Images.ART + it }, px(560f).toInt(), px(470f).toInt()) { pic.image = it }
        bindLine()
        val n = ++req
        if (!same) bindScenes(emptyList())
        grid.setCount(ids.size, keepFocus = same)
        grid.rebind()
        HomeRepo.scenes(act, r.id) { s ->
            if (n != req || s == null) return@scenes
            bindScenes(HomeRepo.roomScenes(s, r.id))
        }
    }

    private fun bindLine() {
        val states = ids.map { HomeRepo.state(it) }
        val on = states.count { HomeBoard.isOn(it) }
        val temp = states.firstOrNull { it?.kind == DeviceKind.CLIMATE && it.available && it.current != null }?.let { HomeText.temperature(it.current!!, it.unit) }
        line.paint.color = if (on > 0) th.on else th.muted
        line.text = listOfNotNull(if (on > 0) t("home.n_of_m_on", on, ids.size) else t("home.all_off"), temp).joinToString(" · ")
    }

    private fun bindScenes(scenes: List<HomeRepo.Scene>) {
        sceneRow.bind(scenes)
        val offset = if (sceneRow.hasScenes) sceneRow.heightUnits + 22f else 0f
        val top = px(190f + offset)
        moveY(devLabel, px(168f + offset) - devLabel.ascent)
        val lp = grid.layoutParams as LayoutParams
        lp.topMargin = (top - rimPad(th)).toInt()
        lp.height = (rowsHeight(th, top, px(DEVICE_H), px(DEVICE_H + 24f)) + 2 * rimPad(th)).toInt()
        grid.layoutParams = lp
    }

    override fun onShown() {
        watch?.close()
        watch = HomeRepo.watch(act, ids) { s -> ids.indexOf(s.id).takeIf { it >= 0 }?.let { i -> grid.cellFor(i)?.let { bindTile(it, i) }; bindLine() } }
        grid.rebind()
    }

    override fun onHidden() { watch?.close(); watch = null }

    private fun bindTile(c: FavTile, i: Int) {
        val id = ids.getOrNull(i) ?: return
        c.payload = id
        val s = HomeRepo.state(id)
        val kind = room?.kind(id) ?: s?.kind ?: DeviceKind.OTHER
        val nm = HomeText.name(s, kind) ?: HomeText.kindLabel(kind)
        c.bind(homeIcon(kind), nm, deviceValue(s), HomeBoard.isOn(s))
    }

    private fun open(c: FavTile) {
        val id = c.payload as? String ?: return
        val r = room ?: return
        openDeviceIn(listOf(r), id)
    }

    private companion object { const val DEVICE_H = 166f }
}

// ---- a device ----------------------------------------------------------------------------------------------------------

/**
 * One device (zuhause_licht/_rollo/_heizung): its sign large at the left (glowing in the accent while on) and „☆ Zu
 * Favoriten“ under it; at the right its name, „Wohnzimmer · An“, then its controls as rows: „Ein / Aus“ (chips), the
 * level as a rimmed slider row (Helligkeit, Position, Lautstärke), a heating's target with − and +. Values go out like
 * Klar's control page: a held slider at most every [SEND_MS], the final value on release; pushes never move what the
 * person just set ([EDIT_MS]).
 */
@SuppressLint("ViewConstructor")
internal class FocusControlPage(host: StackHost) : StackPage(host) {
    private val sign = put(DeviceSign(context, th), m + px(80f), px(260f), px(420f), px(420f))
    private val favorite = FavoritePill(this, th)
    private val x0 = m + px(624f)
    private val w0 = right - x0
    private val title = text(textPaint(px(76f), th.ink, 700), x0, px(300f), w0)
    private val where = text(textPaint(px(24f), th.muted, 400), x0, px(346f), w0)
    private val toggleLabel = text(textPaint(px(22f), th.ink, 500), x0 + px(28f), px(440f), w0)
    private val onChip = item(FChip(context, th, t("focus.home.on")), x0 + px(28f), px(464f), px(128f), px(56f))
    private val offChip = item(FChip(context, th, t("focus.home.off")), x0 + px(172f), px(464f), px(128f), px(56f))
    private val slider = item(FSliderRow(context, th), x0, px(560f), w0, px(124f))
    private val targetLabel = text(textPaint(px(22f), th.ink, 500), x0 + px(28f), px(600f), w0, text = t("focus.home.target"))
    private val targetValue = text(textPaint(px(64f), th.ink, 300), x0 + px(28f), px(690f), px(360f))
    private val minus = item(FRound(context, th, R.drawable.ic_remove, "−"), x0 + px(400f), px(630f), px(72f), px(72f))
    private val plus = item(FRound(context, th, R.drawable.ic_add, "+"), x0 + px(492f), px(630f), px(72f), px(72f))
    private val current = text(textPaint(px(22f), th.muted, 400), x0 + px(28f), px(760f), w0)
    private var room: Room? = null
    private var id = ""
    private var watch: AutoCloseable? = null
    private var editUntil = 0L
    private var sentAt = 0L
    private var sent: Any? = null
    private var pending: Any? = null
    private var target = 0.0
    private var finalPending = false

    init {
        val fb = favorite.button
        item(fb, m + px(80f), px(760f), px(10f), px(56f))
        resize(fb, fb.wantedWidth(px(56f)) - 2 * fb.pad)
        onChip.onClick = { turn(true) }
        offChip.onClick = { turn(false) }
        slider.onStep = { v -> edited(); slider.shown = t("format.percent", v); send(v) }
        slider.onRelease = { v -> flush(v) }
        minus.onClick = { stepTarget(-1) }
        plus.onClick = { stepTarget(1) }
        keys(slider) { code -> code == KeyEvent.KEYCODE_DPAD_UP && onChip.isShown && onChip.requestFocus() }
    }

    override val crumb: String? get() = if (id.isEmpty()) null else HomeText.name(state, kind) ?: HomeText.kindLabel(kind)
    override val art: String? get() = fokusRoomArt(th, room?.name)

    private val kind: DeviceKind get() = room?.kinds?.get(id) ?: state?.kind ?: DeviceKind.OTHER
    private val state: EntityState? get() = HomeRepo.state(id)

    override fun defaultFocus(): View? = when {
        slider.visibility == VISIBLE && (kind == DeviceKind.COVER || kind == DeviceKind.MEDIA) -> slider
        onChip.visibility == VISIBLE -> if (state?.active == true) onChip else offChip
        minus.visibility == VISIBLE -> minus
        slider.visibility == VISIBLE -> slider
        else -> favorite.button
    }

    fun bind(r: Room, entity: String) {
        room = r
        id = entity
        editUntil = 0
        sent = null
        pending = null
        Bg.main.removeCallbacks(sendLater)
        Bg.main.removeCallbacks(finalTarget)
        finalPending = false
        favorite.bind(entity)
        bindState()
        if (state == null) HomeRepo.fetch(act, listOf(entity)) { _, _ ->
            if (id != entity) return@fetch
            bindState()
            if (isShown) defaultFocus()?.requestFocus()
        }
    }

    override fun onShown() {
        watch?.close()
        watch = HomeRepo.watch(act, listOf(id)) { s -> if (s.id == id) bindState() }
        favorite.refresh()
        host.artChanged(this)
    }

    override fun onHidden() {
        watch?.close()
        watch = null
        if (pending != null) { Bg.main.removeCallbacks(sendLater); pending?.let { out(it) } }
        if (finalPending) { Bg.main.removeCallbacks(finalTarget); finalPending = false; flush(target) }
    }

    private fun bindState() {
        val s = state
        val k = kind
        val on = HomeBoard.isOn(s)
        title.text = HomeText.name(s, k) ?: HomeText.kindLabel(k)
        sign.bind(homeIcon(k), on || (k == DeviceKind.COVER && (s?.level ?: 0) > 0))
        val word = when {
            s == null -> "…"
            !s.available -> t("home.offline")
            k == DeviceKind.COVER -> HomeText.value(s)
            else -> if (s.active) t("focus.home.on") else t("focus.home.off")
        }
        where.text = listOfNotNull(room?.name, word).joinToString(" · ")
        where.paint.color = if (on) th.on else th.muted
        val editing = SystemClock.uptimeMillis() < editUntil
        val level = s?.takeIf { HomeFeature.LEVEL in it.controls && it.available }?.level
        val canToggle = s != null && s.available && HomeFeature.TOGGLE in s.controls
        val stepper = s != null && s.available && HomeFeature.TARGET in s.controls && (s.active || HomeFeature.TOGGLE !in s.controls)
        // „Ein / Aus“ (a blind: „Offen“ / „Zu“).
        val tv = if (canToggle) VISIBLE else GONE
        toggleLabel.visibility = if (canToggle) VISIBLE else INVISIBLE
        onChip.visibility = tv
        offChip.visibility = tv
        val open = (level ?: if (s?.active == true) 100 else 0) > 0
        toggleLabel.text = if (k == DeviceKind.COVER) t("focus.home.cover") else t("focus.home.on_off")
        onChip.label = if (k == DeviceKind.COVER) t("focus.home.open") else t("focus.home.on")
        offChip.label = if (k == DeviceKind.COVER) t("focus.home.closed") else t("focus.home.off")
        onChip.chosen = if (k == DeviceKind.COVER) open else s?.active == true
        offChip.chosen = if (k == DeviceKind.COVER) !open else s?.active == false
        // The level row (below the chips; a blind's or a speaker's takes the chips' place when they have none).
        slider.visibility = if (level != null) VISIBLE else GONE
        slider.label = when (k) { DeviceKind.COVER -> t("focus.home.position"); DeviceKind.MEDIA -> t("focus.home.volume"); else -> t("focus.home.brightness") }
        if (level != null && !editing) {
            val shownLevel = if (k == DeviceKind.COVER || k == DeviceKind.MEDIA || s.active) level else 0
            slider.value = shownLevel
            slider.shown = t("format.percent", shownLevel)
        }
        // A heating's target.
        val sv = if (stepper && level == null) VISIBLE else GONE
        targetLabel.visibility = if (sv == VISIBLE) VISIBLE else INVISIBLE
        targetValue.visibility = targetLabel.visibility
        minus.visibility = sv
        plus.visibility = sv
        if (stepper && !editing) s?.target?.let { target = it }
        if (sv == VISIBLE) targetValue.text = HomeText.temperature(target, s?.unit)
        current.text = s?.current?.takeIf { s.available }?.let { t("home.current", HomeText.temperature(it, s.unit)) }.orEmpty()
        if (isShown && act.root.findFocus()?.isShown != true) defaultFocus()?.requestFocus()
    }

    private fun edited() { editUntil = SystemClock.uptimeMillis() + EDIT_MS }

    private fun turn(on: Boolean) {
        val s = state ?: return
        editUntil = 0
        val now = if (kind == DeviceKind.COVER) (s.level ?: if (s.active) 100 else 0) > 0 else s.active
        if (now == on) return
        HomeRepo.turn(act, id, on) { act.say(it, 5) }
    }

    private fun stepTarget(d: Int) {
        val s = state ?: return
        val step = s.step ?: 0.5
        val v = (target + d * step).coerceIn(s.min ?: Double.NEGATIVE_INFINITY, s.max ?: Double.POSITIVE_INFINITY)
        if (v == target) return
        target = v
        edited()
        targetValue.text = HomeText.temperature(v, s.unit)
        send(v)
        Bg.main.removeCallbacks(finalTarget)
        finalPending = true
        Bg.main.postDelayed(finalTarget, SEND_MS)
    }

    private val finalTarget = Runnable { finalPending = false; flush(target) }

    private fun send(v: Any) {
        val now = SystemClock.uptimeMillis()
        if (now - sentAt >= SEND_MS) { Bg.main.removeCallbacks(sendLater); out(v) }
        else { pending = v; Bg.main.removeCallbacks(sendLater); Bg.main.postDelayed(sendLater, SEND_MS - (now - sentAt)) }
    }

    private val sendLater = Runnable { pending?.let { out(it) } }

    private fun flush(v: Any) {
        Bg.main.removeCallbacks(sendLater)
        edited()
        if (v != sent) out(v)
    }

    private fun out(v: Any) {
        pending = null
        sent = v
        sentAt = SystemClock.uptimeMillis()
        val e = id
        when (v) {
            is Int -> HomeRepo.setLevel(act, e, v) { act.say(it, 5) }
            is Double -> HomeRepo.setTarget(act, e, v) { act.say(it, 5) }
        }
    }

    companion object {
        const val SEND_MS = 250L
        private const val EDIT_MS = 1200L
    }
}

/** Visibility choices affect the Zuhause overview. Every item remains available here even when hidden. */
@SuppressLint("ViewConstructor")
internal class FocusHomeVisibilityPage(host: StackHost) : FocusSplitPage(host) {
    private val config = Config.get(act)
    private var generation = 0

    override val crumb: String get() = t("focus.home.visibility")
    override val art: String? get() = fokusRoomArt(th, null)
    override fun defaultFocus(): View? = list.first()

    fun bind(rooms: List<Room>, scenes: List<HomeRepo.Scene>) {
        showItems(rooms, scenes)
        val request = ++generation
        var allRooms = rooms
        var allScenes = scenes
        HomeRepo.rooms(act) { found ->
            if (request != generation || found == null || found == allRooms) return@rooms
            allRooms = found
            showItems(allRooms, allScenes)
        }
        HomeRepo.scenes(act, null) { found ->
            if (request != generation || found == null || found == allScenes) return@scenes
            allScenes = found
            showItems(allRooms, allScenes)
        }
    }

    private fun showItems(rooms: List<Room>, scenes: List<HomeRepo.Scene>) {
        val groups = listOf(
            Config.HomeShelf.SCENES to scenes.map { it.id to it.name },
            Config.HomeShelf.ROOMS to rooms.map { it.id to it.name },
        )
        list.set(buildList {
            for ((shelf, items) in groups) {
                if (items.isEmpty()) continue
                val title = t(if (shelf == Config.HomeShelf.SCENES) "focus.home.scenes" else "focus.home.rooms")
                add(headingView(title, first = isEmpty()))
                val hidden = config.hiddenHomeItems(shelf)
                for ((id, name) in items.distinctBy { it.first }) {
                    val row = FRow(context, th).apply {
                        this.title = name
                        checked = id !in hidden
                        onClick = {
                            val visible = !checked
                            config.setHomeItemVisible(shelf, id, visible)
                            checked = visible
                        }
                    }
                    add(rowLayout(row))
                }
            }
        })
        explainText(t("focus.home.visibility"), "", t(if (rooms.isEmpty() && scenes.isEmpty()) "focus.home.visibility_empty" else "focus.home.visibility_text"))
        if (isShown && unchosen()) defaultFocus()?.requestFocus()
    }
}

// ---- scenes ----------------------------------------------------------------------------------------------------------

/** The home's scenes (or a room's) as calm tiles, four across; OK asks before it runs ([FocusScenePage]). */
@SuppressLint("ViewConstructor")
internal class FocusScenesPage(host: StackHost) : StackPage(host) {
    private val gap = px(24f)
    private val label = text(textPaint(px(21f), th.muted, 500), m, px(178f), contentW, text = t("focus.home.scenes"))
    private val empty = text(textPaint(px(26f), th.muted, 400), m, px(260f), contentW)
    private val tileW = (contentW - 3 * gap) / 4
    private val grid: RecyclingGrid<FavTile>
    private var room: Room? = null
    private var scenes: List<HomeRepo.Scene> = emptyList()
    private var req = 0

    init {
        val pad = rimPad(th)
        grid = RecyclingGrid(context, 4, tileW, px(150f), gap, px(174f), { FavTile(context, th).also { c -> c.onClick = { (c.payload as? HomeRepo.Scene)?.let { askScene(it, room) } } } }) { c, i ->
            val s = scenes.getOrNull(i) ?: return@RecyclingGrid
            c.payload = s
            c.bind(R.drawable.ic_home_scene, s.name, t("home.scene"), false)
        }
        put(grid, m - pad, px(200f) - pad, contentW + 2 * pad, rowsHeight(th, px(200f), px(150f), px(174f)))
    }

    override val crumb: String get() = t("focus.home.scenes")
    override val art: String? get() = fokusRoomArt(th, room?.name)
    override val content: Recycling get() = grid
    override fun defaultFocus(): View? = grid.cellFor(grid.focusIndex)?.takeIf { grid.ready() }

    fun bind(r: Room?) {
        room = r
        val n = ++req
        HomeRepo.scenes(act, r?.id) { all ->
            if (n != req) return@scenes
            val s = if (all != null && r != null) HomeRepo.roomScenes(all, r.id) else all
            scenes = s.orEmpty()
            empty.text = when { s == null -> HomeRepo.lastError ?: t("status.unreachable_text"); s.isEmpty() -> t("home.no_scenes"); else -> "" }
            grid.setCount(scenes.size, keepFocus = false)
            grid.rebind()
            if (isShown && scenes.isNotEmpty()) grid.post { if (isShown) grid.focusCurrent() }
        }
    }
}

/**
 * A scene's question (zuhause_szene.png): over the dimmed page a calm panel „Szene „Kino“ starten?“, what it sets,
 * „Starten“ (focused), „Abbrechen“ and the star; once it ran, the fairy says so and the view goes back.
 */
@SuppressLint("ViewConstructor")
internal class FocusScenePage(host: StackHost) : StackPage(host) {
    private val veil = put(View(context).apply { setBackgroundColor(0x99000000.toInt()) }, 0f, 0f, th.canvasW * th.scale, 2000f)
    private val pw = px(840f)
    private val px0 = (th.canvasW * th.scale - pw) / 2
    private val panel = put(View(context).apply { background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = th.px(22f); setColor(th.panelDark) } }, px0, px(330f), pw, px(400f))
    private val ask = text(textPaint(px(44f), th.ink, 700), px0 + px(48f), px(420f), pw - px(96f), maxLines = 2)
    private val what = text(textPaint(px(23f), th.muted, 400), px0 + px(48f), px(470f), pw - px(96f), maxLines = 2)
    private val start = item(FButton(context, th, t("focus.home.start"), R.drawable.ic_play_fill), px0 + px(48f), px(600f), px(200f), px(60f))
    private val cancel = item(FButton(context, th, t("focus.home.cancel")), px0 + px(264f), px(600f), px(200f), px(60f))
    private val favorite = FavoritePill(this, th)
    private var scene: HomeRepo.Scene? = null
    private var room: Room? = null
    private var busy = false

    init {
        resize(start, start.wantedWidth(px(60f)) - 2 * start.pad)
        resize(cancel, cancel.wantedWidth(px(60f)) - 2 * cancel.pad)
        val fb = favorite.button
        item(fb, px0 + pw - px(48f) - fb.wantedWidth(px(60f)) + 2 * fb.pad, px(600f), px(10f), px(60f))
        resize(fb, fb.wantedWidth(px(60f)) - 2 * fb.pad)
        start.onClick = { run() }
        cancel.onClick = { act.goBack() }
    }

    override val transient: Boolean get() = true
    override val crumb: String? get() = scene?.name
    override val art: String? get() = fokusRoomArt(th, room?.name)
    override fun defaultFocus(): View = start

    fun bind(s: HomeRepo.Scene, r: Room?) {
        scene = s
        room = r
        busy = false
        ask.text = t("focus.home.scene_ask", s.name)
        what.text = if (s.confirm) t("home.scene_confirm_text") else ""
        favorite.bind(s.id)
        HomeRepo.sceneDevices(act, s) { devices ->
            if (scene !== s || devices.isEmpty()) return@sceneDevices
            what.text = listOfNotNull(if (s.confirm) t("home.scene_confirm_text") else null, t("focus.home.scene_sets", devices.joinToString(", "))).joinToString(" ")
        }
    }

    override fun onShown() = favorite.refresh()

    private fun run() {
        val s = scene ?: return
        if (busy) return
        busy = true
        act.fairy.wake()
        HomeRepo.activate(act, s) { err ->
            busy = false
            if (err != null) { act.say(err, 5); return@activate }
            act.say(t("home.scene_done", s.name), 3)
            if (isShown) act.goBack()
        }
    }
}

// ---- Alle Geräte -----------------------------------------------------------------------------------------------------

/**
 * Every device (zuhause_alle.png) in columns — by room (the home's order), name or kind — each a heading („Wohnzimmer
 * 2 an“) over rows (sign, name, value; on = the accent). „Nach Raum“ cycles the order, „Nur eingeschaltete“ filters
 * (the header has no view icon yet). Four columns show; further ones slide in with the focus (translation only), a
 * long column scrolls its rows the same way. Pushed states rebind the one row.
 */
@SuppressLint("ViewConstructor")
internal class FocusHomeAllPage(host: StackHost) : StackPage(host) {
    private var rooms: List<Room> = emptyList()
    private var sort = HomeBoard.Sort.ROOM
    private var onlyOn = false
    private val collator by lazy { Collator.getInstance(I18n.locale).apply { strength = Collator.SECONDARY }.let { c -> Comparator<String> { a, b -> c.compare(a, b) } } }
    private val count = text(textPaint(px(21f), th.muted, 400, Paint.Align.RIGHT), right, px(178f), px(600f))
    private val sortBtn = FButton(context, th, "", R.drawable.ic_home_sort)
    private val filterBtn = FButton(context, th, t("focus.home.only_on"), R.drawable.ic_home_filter)
    private val strip = FrameLayout(context).apply { clipChildren = false }
    private val clip = FrameLayout(context).apply { clipChildren = true; clipToPadding = true }
    private val colW = (contentW - 3 * px(40f)) / 4
    private val rows = HashMap<String, DevRow>()
    private var watch: AutoCloseable? = null
    private var firstRow: DevRow? = null

    init {
        item(sortBtn, m, px(140f), px(10f), px(48f))
        item(filterBtn, m, px(140f), px(10f), px(48f))
        sortBtn.onClick = { sort = HomeBoard.Sort.values()[(sort.ordinal + 1) % 3]; build() }
        filterBtn.onClick = { onlyOn = !onlyOn; filterBtn.on = onlyOn; build() }
        val pad = rimPad(th)
        clip.addView(strip, FrameLayout.LayoutParams(-1, -1))
        put(clip, m - pad, px(220f), contentW + 2 * pad, px(CONTENT_BOTTOM - 220f))
        Bg.cpu.execute { collator }
    }

    override val crumb: String get() = t("home.all")
    override val art: String? get() = fokusRoomArt(th, null)
    override fun defaultFocus(): View? = firstRow ?: sortBtn

    fun bind(list: List<Room>, byRoom: Boolean = false) {
        rooms = list
        if (byRoom) sort = HomeBoard.Sort.ROOM
        build()
    }

    override fun onShown() {
        HomeRepo.rooms(act) { r -> if (r != null && r != rooms) { rooms = r; build() } }
        subscribe()
    }

    override fun onHidden() { watch?.close(); watch = null }

    private fun subscribe() {
        watch?.close()
        watch = HomeRepo.watch(act, rooms.flatMap { it.entityIds }) { s ->
            val row = rows[s.id] ?: return@watch
            if (onlyOn && row.on != HomeBoard.isOn(s)) build() else bindRow(row, s.id)
        }
    }

    private fun sortLabel() = when (sort) {
        HomeBoard.Sort.ROOM -> t("focus.home.sort_room")
        HomeBoard.Sort.NAME -> t("focus.home.sort_name")
        HomeBoard.Sort.KIND -> t("focus.home.sort_kind")
    }

    /** The columns anew (a new order, the filter, new rooms): views are made here, never while drawing. */
    private fun build() {
        val h = px(48f)
        sortBtn.label = sortLabel()
        resize(sortBtn, sortBtn.wantedWidth(h) - 2 * sortBtn.pad)
        resize(filterBtn, filterBtn.wantedWidth(h) - 2 * filterBtn.pad)
        move(filterBtn, m + sortBtn.wantedWidth(h) - 2 * sortBtn.pad + px(14f), px(140f))
        val devices = HomeBoard.devices(rooms, { HomeRepo.state(it) }, { HomeRepo.name(it) })
        val groups = HomeBoard.groups(devices, sort, onlyOn, PER_COLUMN, { HomeText.kindLabel(it) }, collator)
        count.text = t("focus.home.count", devices.size)
        val focusedId = (act.root.findFocus() as? DevRow)?.id
        strip.removeAllViews()
        rows.clear()
        firstRow = null
        strip.translationX = 0f
        val pad = rimPad(th)
        groups.forEachIndexed { gi, g ->
            val col = FixedLayer(context)
            val x = pad + gi * (colW + px(40f))
            strip.addView(col, FrameLayout.LayoutParams(colW.toInt() + 2 * pad, -1).apply { leftMargin = (x - pad).toInt() })
            val on = g.devices.count { it.on }
            col.text(textPaint(px(26f), th.ink, 600), pad + px(10f), px(34f), colW * .62f, text = g.title)
            col.text(textPaint(px(19f), th.muted, 400, Paint.Align.RIGHT), pad + colW - px(10f), px(34f), colW * .36f,
                text = if (on > 0) t("focus.home.n_on", on) else t("focus.home.none_on"))
            g.devices.forEachIndexed { i, d ->
                val r = col.item(DevRow(context, th, d.id), pad.toFloat(), px(56f + i * 64f), colW, px(56f))
                r.onClick = { openDeviceIn(rooms, d.id) }
                rows[d.id] = r
                bindRow(r, d.id)
                if (firstRow == null) firstRow = r
            }
        }
        if (isShown) (focusedId?.let { rows[it] } ?: firstRow ?: sortBtn).requestFocus()
    }

    private fun bindRow(r: DevRow, id: String) {
        val s = HomeRepo.state(id)
        val kind = s?.kind ?: rooms.firstOrNull { id in it.entityIds }?.kind(id) ?: DeviceKind.OTHER
        r.bind(homeIcon(kind), HomeRepo.name(id), deviceValue(s), HomeBoard.isOn(s))
    }

    /** The focused row's column slides into the four shown (translation only). */
    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        val r = focused as? DevRow ?: return
        val col = r.parent as? View ?: return
        val idx = strip.indexOfChild(col)
        if (idx < 0) return
        val shift = -maxOf(0, idx - 3) * (colW + px(40f))
        if (strip.translationX != shift) strip.animate().translationX(shift).setDuration(180).start()
        // A long column: its rows scroll so the focused one stays in sight.
        val bottom = clip.height.toFloat()
        val y = r.top + col.translationY
        if (y + r.height > bottom) col.translationY -= (y + r.height - bottom + px(20f))
        else if (y < px(56f)) col.translationY = minOf(0f, col.translationY + (px(56f) - y))
    }

    companion object {
        private const val PER_COLUMN = 12
        private const val CONTENT_BOTTOM = 1026f
    }
}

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

// ---- the favourites' edit page --------------------------------------------------------------------------------------

/**
 * The favourites (zuhause_favoriten.png): numbered rows at the left — OK picks one up (its row in the accent ring),
 * ▲ ▼ move it, OK puts it down (the order is stored then, and when the view is left with one still picked up); ◀ on a
 * row removes it. The last row „+ Favorit hinzufügen · 5 von 6“ opens Alle Geräte (a device's page adds it with
 * „☆ Zu Favoriten“). At the right what the favourites are and the keys.
 */
@SuppressLint("ViewConstructor")
internal class FocusFavoritesPage(host: StackHost) : StackPage(host) {
    private val binder = FavoriteBinder(act, th)
    private val listW = px(1100f)
    private val rowsV = List(HomeFavorites.MAX) { i ->
        item(FavRow(context, th).apply { onClick = { pick(i) } }, m, px(150f + i * 80f), listW, px(64f))
    }
    private val add = item(FButton(context, th, "", R.drawable.ic_add), m, px(150f), px(10f), px(56f))
    private val px0 = m + listW + px(84f)
    private val infoTitle = text(textPaint(px(40f), th.ink, 700), px0, px(196f), right - px0, text = t("focus.home.fav_title"))
    private val infoText = text(textPaint(px(22f), th.muted, 400), px0, px(244f), right - px0, maxLines = 3, text = t("focus.home.fav_text"))
    private val keyOk = text(textPaint(px(20f), th.muted, 400), px0, px(360f), right - px0, text = "OK   " + t("focus.home.fav_key_ok"))
    private val keyLeft = text(textPaint(px(20f), th.muted, 400), px0, px(400f), right - px0, text = "◀   " + t("focus.home.fav_key_left"))
    private var list: List<String> = emptyList()
    private var rooms: List<Room> = emptyList()
    private var picked = -1
    private var watch: AutoCloseable? = null

    init {
        add.onClick = {
            val p = host.page(FocusHomeAllPage::class.java) { FocusHomeAllPage(host) }
            host.push(p)
            p.bind(rooms)
        }
        rowsV.forEachIndexed { i, r -> keys(r) { code -> key(i, code) } }
    }

    override val crumb: String get() = t("focus.home.fav_title")
    override val art: String? get() = fokusRoomArt(th, null)
    override fun defaultFocus(): View = if (list.isEmpty()) add else rowsV[0]

    override fun onShown() {
        picked = -1
        list = HomeRepo.favorites(act)
        HomeRepo.rooms(act) { r -> if (r != null) { rooms = r; binder.rooms = r; bindRows() } }
        bindRows()
        watch?.close()
        watch = HomeRepo.watch(act, list) { s -> if (s.id in list) bindRows() }
    }

    override fun onHidden() {
        drop()
        watch?.close()
        watch = null
    }

    private fun bindRows() {
        rowsV.forEachIndexed { i, row ->
            val id = list.getOrNull(i)
            val v = if (id == null) GONE else VISIBLE
            if (row.visibility != v) row.visibility = v
            if (id == null) return@forEachIndexed
            val sc = binder.scene(id)
            val kind = HomeRepo.state(id)?.kind ?: rooms.firstOrNull { id in it.entityIds }?.kind(id) ?: DeviceKind.OTHER
            val where = if (sc != null) t("home.scene") else rooms.firstOrNull { id in it.entityIds }?.name ?: t("home.whole_home")
            row.bind(i + 1, if (sc != null) R.drawable.ic_home_scene else homeIcon(kind), sc?.name ?: HomeRepo.name(id), where, i == picked)
        }
        val full = list.size >= HomeFavorites.MAX
        add.visibility = if (full) GONE else VISIBLE
        add.label = t("focus.home.fav_add_row") + "   " + t("focus.home.n_of_max", list.size, HomeFavorites.MAX)
        resize(add, add.wantedWidth(px(56f)) - 2 * add.pad)
        move(add, m, px(150f + list.size * 80f + 4f))
    }

    private fun pick(i: Int) {
        if (picked == i) { drop(); return }
        if (picked >= 0 || i >= list.size) return
        picked = i
        bindRows()
    }

    /** While a row is picked up ▲ ▼ move it; otherwise ◀ removes the row. */
    private fun key(i: Int, code: Int): Boolean {
        if (picked == i) {
            val d = when (code) { KeyEvent.KEYCODE_DPAD_UP -> -1; KeyEvent.KEYCODE_DPAD_DOWN -> 1; KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> 0; else -> return false }
            val to = (picked + d).coerceIn(0, list.size - 1)
            if (to != picked) {
                list = HomeFavorites.move(list, picked, to)
                picked = to
                bindRows()
                rowsV[to].requestFocus()
            }
            return true
        }
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) { remove(i); return true }
        return false
    }

    private fun drop() {
        if (picked < 0) return
        picked = -1
        HomeRepo.setFavorites(act, list)
        bindRows()
    }

    private fun remove(i: Int) {
        val id = list.getOrNull(i) ?: return
        list = HomeFavorites.remove(list, id)
        HomeRepo.setFavorites(act, list)
        bindRows()
        (if (list.isEmpty()) add else rowsV[minOf(i, list.size - 1)]).requestFocus()
    }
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
