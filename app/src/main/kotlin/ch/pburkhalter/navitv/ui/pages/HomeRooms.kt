package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.content.HomeFavorites
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.HomeText
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.HomeFeature
import ch.pburkhalter.navitv.core.Room
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.rowsHeight
import ch.pburkhalter.navitv.ui.kit.textPaint

/** A room's devices and scenes (60): one card per device (its kind as title when it is the only one), then "Szenen". */
@SuppressLint("ViewConstructor")
class RoomPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading("", t("path", t("home.title"), t("home.devices")))
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(320f), contentW, text = t("home.devices_row"))
    private val grid: RecyclingGrid<HomeDeviceCard>
    private var room: Room? = null
    private var ids: List<String> = emptyList()
    private var scenes: List<HomeRepo.Scene> = emptyList()
    private var watch: AutoCloseable? = null
    private var req = 0

    init {
        val w = (contentW - 3 * th.cardGap) / 4
        val pad = rimPad(th)
        grid = RecyclingGrid(context, 4, w, px(320f), th.cardGap, px(344f), { HomeDeviceCard(context, th).also { c -> c.onClick = { open(c) } } }) { c, i -> bindCard(c, i) }
        put(grid, m - pad, px(360f) - pad, contentW + 2 * pad, rowsHeight(th, px(360f), px(320f), px(344f)))
    }

    override val art: String? get() = roomArt(th, room?.name)

    override val content: Recycling get() = grid

    override fun defaultFocus(): View? = grid.cellFor(grid.focusIndex)?.takeIf { grid.ready() } ?: backItem

    fun bind(r: Room) {
        val same = r.id == room?.id
        room = r
        ids = r.entityIds
        head.first.text = r.name
        val n = req + 1
        req = n
        if (!same) scenes = emptyList()
        grid.setCount(ids.size + if (scenes.isEmpty()) 0 else 1, keepFocus = same)
        grid.rebind()
        HomeRepo.scenes(act, r.id) { s ->
            if (n != req || s == null) return@scenes
            // The room's own scenes (the home tells their rooms); the card counts only those.
            scenes = HomeRepo.roomScenes(s, r.id)
            grid.setCount(ids.size + if (scenes.isEmpty()) 0 else 1)
            grid.rebind()
        }
    }

    override fun onShown() {
        watch?.close()
        watch = HomeRepo.watch(act, ids) { s -> ids.indexOf(s.id).takeIf { it >= 0 }?.let { i -> grid.cellFor(i)?.let { bindCard(it, i) } } }
        grid.rebind()
    }

    override fun onHidden() { watch?.close(); watch = null }

    private fun bindCard(c: HomeDeviceCard, i: Int) {
        val id = ids.getOrNull(i)
        if (id == null) {
            c.payload = SCENES
            c.title = t("home.scenes")
            c.value = scenes.firstOrNull()?.name.orEmpty()
            c.detail = nScenes(scenes.size)
            return
        }
        c.payload = id
        val s = HomeRepo.state(id)
        val kind = room?.kind(id) ?: DeviceKind.OTHER
        val alone = ids.count { room?.kind(it) == kind } == 1
        val name = HomeText.name(s, kind)
        c.title = if (alone || name == null) HomeText.kindLabel(kind) else name
        c.value = HomeText.value(s)
        // "Deckenlicht · An" under its kind, "Licht · An" under its name (render.py 60).
        c.detail = listOfNotNull(if (alone) name else HomeText.kindLabel(kind), HomeText.stateWord(s).ifEmpty { null }).joinToString(" · ")
    }

    private fun open(c: HomeDeviceCard) {
        val r = room ?: return
        when (val p = c.payload) {
            is String -> host.push(host.page(ControlPage::class.java) { ControlPage(host) }.also { it.bind(r, p) })
            SCENES -> host.push(host.page(ScenesPage::class.java) { ScenesPage(host) }.also { it.bind(r) })
        }
    }

    companion object {
        private val SCENES = Any()
    }
}

/**
 * One device (render.py `home` 10/41 and `control` 61/62/79/80): the room as title, the kind, the big value, the slider
 * (Left/Right in 5 % steps) or the stepper (by the device's step), a line ("Warmweiß · Deckenlicht") and the on/off
 * action. Lights and fans: the action is primary at 620 and has the focus (one OK switches); blinds and media: the
 * slider has it, the action is secondary at 740; heating: "−" has it, the action at 740 (primary while it is off, the
 * stepper hidden). While held, the slider sends at most every [SEND_MS] and the final value on release.
 */
@SuppressLint("ViewConstructor")
class ControlPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val title = text(textPaint(th.hero, th.ink, 700), m, px(260f), contentW * 0.6f)
    private val subtitle = text(textPaint(th.bodyLarge, th.muted), m, px(310f), contentW * 0.6f)
    private val value = text(textPaint(th.metric, th.ink, 400), m, px(460f), contentW * 0.6f)
    private val line = text(textPaint(th.body, th.ink), m, px(570f), contentW * 0.6f)
    private val slider = Slider(context, th)
    private val minus = KeyButton(context, th, "−", th.surface, th.primary, th.symbol)
    private val plus = KeyButton(context, th, "+", th.surface, th.primary, th.symbol)
    private val primary = TextButton(context, th, "", primary = true)
    private val secondary = TextButton(context, th, "", primary = false)
    private val favorite = FavoriteControl(this, th, contentW * 0.8f)
    private var room: Room? = null
    private var id = ""
    private var watch: AutoCloseable? = null
    /** Until then the page keeps what the person set (pushes and binds do not move the slider back). */
    private var editUntil = 0L
    private var sentAt = 0L
    private var sent: Any? = null
    private var pending: Any? = null
    private var target = 0.0
    /** A stepper's last value waits to go out ([finalTarget]). */
    private var finalPending = false

    init {
        slider(slider, th, m, px(500f), px(640f))
        item(minus, m, px(620f), px(128f), px(68f))
        item(plus, m + px(148f), px(620f), px(128f), px(68f))
        item(primary, m, px(620f), px(160f), th.buttonHeight)
        item(secondary, m, px(740f), px(160f), th.buttonHeight)
        slider.onStep = { v -> edited(); show(v); send(v) }
        slider.onRelease = { v -> flush(v) }
        minus.onClick = { stepTarget(-1) }
        plus.onClick = { stepTarget(1) }
        primary.onClick = { toggle() }
        secondary.onClick = { toggle() }
        keys(minus) { code -> code == android.view.KeyEvent.KEYCODE_DPAD_DOWN && secondary.isShown && secondary.requestFocus() }
        keys(plus) { code -> code == android.view.KeyEvent.KEYCODE_DPAD_DOWN && secondary.isShown && secondary.requestFocus() }
        // Down from the slider: the action, not the favourite pill beside it that the geometry would pick (08).
        keys(slider) { code ->
            code == android.view.KeyEvent.KEYCODE_DPAD_DOWN && (primary.takeIf { it.isShown } ?: secondary.takeIf { it.isShown })?.requestFocus() == true
        }
    }

    override val art: String? get() = roomArt(th, room?.name)

    private val kind: DeviceKind get() = room?.kinds?.get(id) ?: state?.kind ?: DeviceKind.OTHER
    private val state: EntityState? get() = HomeRepo.state(id)

    override fun defaultFocus(): View? {
        val s = state
        return when {
            s == null || !s.available -> backItem
            kind == DeviceKind.CLIMATE -> if (minus.visibility == VISIBLE) minus else primary
            kind == DeviceKind.COVER || kind == DeviceKind.MEDIA -> if (slider.visibility == VISIBLE) slider else visibleButton()
            else -> visibleButton()
        }
    }

    private fun visibleButton(): View? = primary.takeIf { it.visibility == VISIBLE } ?: secondary.takeIf { it.visibility == VISIBLE } ?: slider.takeIf { it.visibility == VISIBLE }

    fun bind(r: Room, entity: String) {
        room = r
        id = entity
        editUntil = 0
        sent = null
        pending = null
        // Nothing of the device shown before goes out to this one (the view is reused from the pool).
        Bg.main.removeCallbacks(sendLater)
        Bg.main.removeCallbacks(finalTarget)
        finalPending = false
        title.text = r.name
        bindState()
        // The state arrives: the focus moves from "Zurück" (where it waited) to the control, not from where the person put it.
        if (state == null) HomeRepo.fetch(act, listOf(entity)) { _, _ ->
            if (id != entity) return@fetch
            bindState()
            if (isShown && act.root.findFocus().let { it == null || it === backItem || !it.isShown }) defaultFocus()?.requestFocus()
        }
    }

    override fun onShown() {
        watch?.close()
        watch = HomeRepo.watch(act, listOf(id)) { s -> if (s.id == id) bindState() }
        // Back from the edit page (a favourite removed there).
        favorite.refresh()
    }

    override fun onHidden() {
        watch?.close()
        watch = null
        // A value still waiting goes out now (to this device, before the view is reused).
        if (pending != null) { Bg.main.removeCallbacks(sendLater); pending?.let { out(it) } }
        if (finalPending) { Bg.main.removeCallbacks(finalTarget); finalPending = false; flush(target) }
    }

    private fun bindState() {
        val s = state
        val k = kind
        subtitle.text = HomeText.kindLabel(k)
        val editing = SystemClock.uptimeMillis() < editUntil
        val level = s?.takeIf { HomeFeature.LEVEL in it.controls }?.level
        val stepper = s != null && HomeFeature.TARGET in s.controls && (s.active || HomeFeature.TOGGLE !in s.controls)
        slider.visibility = if (level != null && s.available) VISIBLE else GONE
        minus.visibility = if (stepper && s!!.available) VISIBLE else GONE
        plus.visibility = minus.visibility
        if (!editing) {
            if (level != null) slider.value = level
            if (s?.target != null) target = s.target!!
            value.text = when {
                s == null -> "…"
                k == DeviceKind.CLIMATE && stepper -> HomeText.temperature(target, s.unit)
                level != null && (k == DeviceKind.COVER || k == DeviceKind.MEDIA) -> t("format.percent", level)
                level != null -> if (s.active) t("format.percent", level) else t("format.percent", 0)
                else -> HomeText.value(s)
            }
        }
        line.text = describe(s)
        // The action: on/off by kind; lights and fans primary at 620, the others at 740 (primary while off: 80).
        val canToggle = s != null && s.available && HomeFeature.TOGGLE in s.controls
        val label = when {
            !canToggle -> ""
            k == DeviceKind.COVER -> if ((level ?: if (s!!.active) 100 else 0) > 0) t("home.close") else t("home.open_cover")
            k == DeviceKind.CLIMATE -> if (s!!.active) t("home.turn_off_kind", HomeText.kindLabel(k)) else t("home.turn_on_kind", HomeText.kindLabel(k))
            else -> if (s!!.active) t("home.turn_off") else t("home.turn_on")
        }
        // render.py: the `home` page (lights) has its action at 620, the `control` pages (blinds, heating) at 740.
        val lightLike = k != DeviceKind.CLIMATE && (k != DeviceKind.COVER && k != DeviceKind.MEDIA || slider.visibility != VISIBLE)
        val usePrimary = canToggle && (lightLike || k == DeviceKind.CLIMATE && !stepper)
        val f = act.root.findFocus()
        val had = f === primary || f === secondary
        primary.visibility = if (usePrimary) VISIBLE else GONE
        secondary.visibility = if (canToggle && !usePrimary) VISIBLE else GONE
        val b = if (usePrimary) primary else secondary
        b.label = label
        resize(b, b.widthFor())
        move(b, m, px(if (lightLike) 620f else 740f))
        // 08: "☆ Zu Favoriten" 20 px right of the action (where there is none: in its place), its hint below.
        favorite.bind(id, s?.let { HomeText.name(it, k) } ?: HomeText.kindLabel(k))
        favorite.place(if (canToggle) m + b.widthFor() + px(20f) else m, px(if (lightLike) 620f else 740f))
        // The focus stays on the action when it changed its kind (heating switched off: "−" disappears).
        if (isShown && (had || f?.isShown == false) && b.visibility == VISIBLE && !b.isFocused) b.requestFocus()
        else if (isShown && f?.isShown == false) defaultFocus()?.requestFocus()
    }

    /** "Warmweiß · Deckenlicht", "Position · Wohnzimmer", "Solltemperatur · Aktuell 20 °C". */
    private fun describe(s: EntityState?): String {
        s ?: return ""
        if (!s.available) return t("home.unavailable_line")
        val name = HomeText.name(s, kind)
        return when (kind) {
            DeviceKind.CLIMATE -> listOfNotNull(
                if (s.active || HomeFeature.TOGGLE !in s.controls) t("home.state.target") else t("home.climate_off", HomeText.kindLabel(kind)),
                s.current?.let { t("home.current", HomeText.temperature(it, s.unit)) },
            ).joinToString(" · ")
            DeviceKind.COVER -> listOfNotNull(HomeText.stateWord(s), room?.name).joinToString(" · ")
            else -> listOfNotNull(s.detail?.takeIf { s.active && kind == DeviceKind.LIGHT }, name ?: room?.name).joinToString("  ·  ")
        }
    }

    private fun edited() { editUntil = SystemClock.uptimeMillis() + EDIT_MS }

    private fun show(level: Int) { value.text = t("format.percent", level) }

    private fun stepTarget(d: Int) {
        val s = state ?: return
        val step = s.step ?: 0.5
        val v = (target + d * step).coerceIn(s.min ?: Double.NEGATIVE_INFINITY, s.max ?: Double.POSITIVE_INFINITY)
        if (v == target) return
        target = v
        edited()
        value.text = HomeText.temperature(v, s.unit)
        send(v)
        // A press is a release too: the last value goes out once the presses stop.
        Bg.main.removeCallbacks(finalTarget)
        finalPending = true
        Bg.main.postDelayed(finalTarget, SEND_MS)
    }

    private val finalTarget = Runnable { finalPending = false; flush(target) }

    /** At most every [SEND_MS] while the value changes; the rest waits for the next slot. */
    private fun send(v: Any) {
        val now = SystemClock.uptimeMillis()
        if (now - sentAt >= SEND_MS) { Bg.main.removeCallbacks(sendLater); out(v) }
        else { pending = v; Bg.main.removeCallbacks(sendLater); Bg.main.postDelayed(sendLater, SEND_MS - (now - sentAt)) }
    }

    private val sendLater = Runnable { pending?.let { out(it) } }

    /** The key was let go: the final value (unless it went out already). */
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

    private fun toggle() {
        val s = state ?: return
        editUntil = 0
        val on = if (kind == DeviceKind.COVER) (s.level ?: if (s.active) 100 else 0) == 0 else !s.active
        HomeRepo.turn(act, id, on) { act.say(it, 5) }
    }

    companion object {
        /** A held slider sends at most this often (the design's rule: smooth, not a request per key repeat). */
        const val SEND_MS = 250L
        private const val EDIT_MS = 1200L
    }
}

/**
 * „☆ Zu Favoriten“ / „★ In Favoriten“ on a device's or a scene's page (08): a secondary pill (64 px, body, bold,
 * `surface`, at least 268 wide) beside the main action and one line under it ("Deckenlicht erscheint auf Zuhause unter
 * Favoriten. OK entfernt es wieder."). With six favourites already that line is a link, „Höchstens 6 Favoriten ·
 * bearbeiten ›“ (the edit page); OK on „Zu Favoriten“ then moves the focus to it.
 */
internal class FavoriteControl(private val page: StackPage, private val th: Theme, hintW: Float, hintLines: Int = 1) {
    private val act: PageActivity get() = page.host.main
    private val pill = page.item(
        IconPill(page.context, th, t("home.fav_add"), R.drawable.ic_home_star_outline, th.body, th.px(26f), th.px(32f), th.px(12f),
            th.px(32f), th.surface, bold = true),
        0f, 0f, th.px(268f), th.buttonHeight)
    private val hint = page.text(textPaint(th.body, th.muted), 0f, 0f, hintW, maxLines = hintLines)
    private val full = ChoicePill(page.context, th, t("home.fav_full"), 0, size = th.body, inset = th.px(16f))
    private var id = ""
    private var name = ""

    init {
        page.item(full, 0f, 0f, textPaint(th.body, th.ink, 600).measureText(full.label) + th.px(32f), th.px(44f))
        full.visibility = View.GONE
        pill.onClick = { toggle() }
        full.onClick = { page.host.push(page.host.page(FavoritesPage::class.java) { FavoritesPage(page.host) }) }
    }

    /** The device or scene [id] (its [name] in the line). */
    fun bind(id: String, name: String) {
        this.id = id
        this.name = name
        refresh()
    }

    /** The pill's shape at [x], [y]; the line starts at [textX], its baseline 130 px below the pill's top (08: 620 → 750). */
    fun place(x: Float, y: Float, textX: Float = th.margin) {
        page.move(pill, x, y)
        val base = y + th.px(130f)
        at(hint, textX, base - hint.ascent)
        // The link's text on the same baseline and edge (its pill reaches 16 px further left, render.py's links).
        page.move(full, textX - th.px(16f), base - th.body * 0.36f - th.px(22f))
    }

    private fun at(v: View, x: Float, y: Float) {
        val lp = v.layoutParams as android.widget.FrameLayout.LayoutParams
        if (lp.leftMargin != x.toInt() || lp.topMargin != y.toInt()) { lp.leftMargin = x.toInt(); lp.topMargin = y.toInt(); v.layoutParams = lp }
    }

    /** The pill and the line for the favourites as they are now (also after the edit page changed them). */
    fun refresh() {
        if (id.isEmpty()) return
        val favs = HomeRepo.favorites(act)
        val inFav = id in favs
        pill.label = if (inFav) t("home.fav_in") else t("home.fav_add")
        pill.icon = if (inFav) R.drawable.ic_home_star else R.drawable.ic_home_star_outline
        page.resize(pill, maxOf(pill.widthFor(), th.px(268f)))
        val isFull = !inFav && favs.size >= HomeFavorites.MAX
        full.visibility = if (isFull) View.VISIBLE else View.GONE
        hint.visibility = if (isFull) View.INVISIBLE else View.VISIBLE
        hint.text = if (inFav) t("home.fav_in_hint", name) else t("home.fav_add_hint", name)
    }

    private fun toggle() {
        if (HomeRepo.isFavorite(act, id)) HomeRepo.removeFavorite(act, id)
        else if (HomeRepo.addFavorite(act, id) == HomeFavorites.Added.FULL) {
            refresh()
            full.requestFocus()
            return
        }
        refresh()
    }
}
