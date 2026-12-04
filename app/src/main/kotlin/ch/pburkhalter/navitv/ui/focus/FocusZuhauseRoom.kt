package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.HomeBoard
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.HomeText
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.HomeFeature
import ch.pburkhalter.navitv.core.Room
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.ui.kit.FRound
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.rowsHeight
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.deviceValue
import ch.pburkhalter.navitv.ui.pages.homeIcon
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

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
