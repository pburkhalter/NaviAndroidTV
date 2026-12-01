package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.HomeBoard
import ch.pburkhalter.navitv.content.HomeFavorites
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.Room
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.pages.FavoriteBinder
import ch.pburkhalter.navitv.ui.pages.Fitted
import ch.pburkhalter.navitv.ui.pages.FocusItem
import ch.pburkhalter.navitv.ui.pages.HomeEntry
import ch.pburkhalter.navitv.ui.pages.LoadingBlock
import ch.pburkhalter.navitv.ui.pages.MediaCard
import ch.pburkhalter.navitv.ui.pages.RecyclingGrid
import ch.pburkhalter.navitv.ui.pages.Recycling
import ch.pburkhalter.navitv.ui.pages.StackHost
import ch.pburkhalter.navitv.ui.pages.StackPage
import ch.pburkhalter.navitv.ui.pages.StackScreen
import ch.pburkhalter.navitv.ui.pages.StatusBlock
import ch.pburkhalter.navitv.ui.pages.deviceValue
import ch.pburkhalter.navitv.ui.pages.fillPaint
import ch.pburkhalter.navitv.ui.pages.homeIcon
import ch.pburkhalter.navitv.ui.pages.loadPicture
import ch.pburkhalter.navitv.ui.pages.openServices
import ch.pburkhalter.navitv.ui.pages.rimPad
import ch.pburkhalter.navitv.ui.pages.roomArt
import ch.pburkhalter.navitv.ui.pages.rowsHeight
import ch.pburkhalter.navitv.ui.pages.textPaint

/** Fokus's Zuhause (docs/designs.md → Fokus; mockup zuhause.png). */
internal fun focusZuhause(act: PageActivity, th: Theme): Screen = FocusZuhauseScreen(act, th)

/**
 * Zuhause in Fokus: its own Übersicht ([FocusHomeOverview]: the favourites as calm tiles, the rooms as large pictures)
 * and its own views behind it (FocusZuhausePages.kt): a room, a device's control, the scenes and a scene's question,
 * Alle Geräte, the favourites' edit page.
 */
internal class FocusZuhauseScreen(act: PageActivity, th: Theme) : StackScreen(act, th), HomeEntry {
    override val key = "home"
    private val home = FocusHomeOverview(this)

    init { begin(home) }

    override fun prepare() = home.load(force = false)

    override fun openFavorite(id: String) {
        popToFirst()
        home.openFavorite(id)
    }

    override fun openFavorites() {
        popToFirst()
        home.openEdit()
    }

    override fun showView(view: String): Boolean {
        when (view) {
            "all" -> { popToFirst(); home.openAll() }
            "overview" -> popToFirst()
            else -> return false
        }
        return true
    }
}

/** A room's picture: the design's room art by its name (Fokus has no page art: the living room otherwise). */
internal fun fokusRoomArt(th: Theme, name: String?): String? = roomArt(th, name) ?: "living-room".takeIf { it in th.art }

/**
 * Zuhause's Übersicht in Fokus (mockup zuhause.png): „Favoriten“ with up to six calm tiles (the device's sign, its name,
 * its state; on = the accent), then „Räume“ as large pictures with the room's name and how many devices are on, and at
 * the right of the labels the ways on: „Bearbeiten“, „Szenen“, „Alle Geräte“. Watches the favourites and the rooms'
 * devices while shown (pushed states bind the one tile or card that shows them); nothing is polled.
 */
@SuppressLint("ViewConstructor")
internal class FocusHomeOverview(host: StackHost) : StackPage(host) {
    private val binder = FavoriteBinder(act, th)
    private var rooms: List<Room> = emptyList()
    private var favs: List<String> = emptyList()
    private var watch: AutoCloseable? = null
    private var watched: Set<String> = emptySet()
    private var shown = false
    private var req = 0
    private var loadedAt = 0L
    private var focusedRoom: Room? = null
    /** The art each card shows (a card rebound to another room of the same picture keeps it). */
    private val shownArt = HashMap<MediaCard, String?>()

    private val gap = px(24f)
    private val favLabel = text(textPaint(px(21f), th.muted, 500), m, px(178f), contentW * 0.5f, text = t("home.favorites"))
    private val edit = FButton(context, th, t("focus.home.edit"))
    private val tileW = (contentW - (HomeFavorites.MAX - 1) * gap) / HomeFavorites.MAX
    private val tiles = List(HomeFavorites.MAX) { i ->
        item(FavTile(context, th).apply { onClick = { openTile(i) } }, m + i * (tileW + gap), px(200f), tileW, px(150f))
    }
    private val roomsLabel = text(textPaint(px(21f), th.muted, 500), m, px(418f), contentW * 0.5f, text = t("focus.home.rooms"))
    private val scenesBtn = FButton(context, th, t("focus.home.scenes"), R.drawable.ic_home_scene)
    private val allBtn = FButton(context, th, t("home.all"), R.drawable.ic_home_device)
    private val cardW = (contentW - 3 * gap) / 4
    private val grid: RecyclingGrid<MediaCard>
    private val loading = LoadingBlock(this, th)
    private val status = StatusBlock(this, th)

    init {
        val bh = px(44f)
        fun right(b: FButton, x: Float, y: Float): Float { val w = b.wantedWidth(bh) - 2 * b.pad; item(b, x - w, y, w, bh); return x - w - px(12f) }
        right(edit, this.right, px(146f))
        // „Szenen“ right-most, „Alle Geräte“ left of it.
        right(allBtn, right(scenesBtn, this.right, px(386f)), px(386f))
        edit.onClick = { openEdit() }
        scenesBtn.onClick = { host.push(host.page(FocusScenesPage::class.java) { FocusScenesPage(host) }.also { it.bind(null) }) }
        allBtn.onClick = { openAll() }
        val pad = rimPad(th)
        grid = RecyclingGrid(context, 4, cardW, px(320f), gap, px(344f),
            { MediaCard(context, th).also { c -> c.radius = th.px(12f); c.onClick = { open(c) } } }) { c, i -> bindCard(c, i) }
        grid.onFocusIndex = { i -> rooms.getOrNull(i)?.let { r -> if (r !== focusedRoom) { focusedRoom = r; host.artChanged(this) } } }
        put(grid, m - pad, px(440f) - pad, contentW + 2 * pad, rowsHeight(th, px(440f), px(320f), px(344f)))
        addView(loading, LayoutParams(-1, -1))
        addView(status, LayoutParams(-1, -1))
        loading.visibility = GONE
        status.visibility = GONE
        Config.get(act).onChange(act) {
            if (shown && favs != HomeRepo.favorites(act)) { bindFavorites(); subscribe() }
        }
    }

    /** The colour field of the room in focus (the living room before any). */
    override val art: String? get() = fokusRoomArt(th, focusedRoom?.name)

    override val content: Recycling? get() = grid.takeIf { status.visibility != VISIBLE && favs.isEmpty() }

    override fun defaultFocus(): View? = when {
        status.visibility == VISIBLE -> status.primary
        favs.isNotEmpty() || rooms.isEmpty() -> tiles[0]
        else -> grid.takeIf { it.count > 0 && it.ready() }?.let { it.cellFor(it.focusIndex) } ?: tiles[0]
    }

    override fun onShown() {
        shown = true
        bindFavorites()
        load(force = SystemClock.uptimeMillis() - loadedAt > 60_000 && rooms.isNotEmpty())
    }

    override fun onHidden() {
        shown = false
        watch?.close()
        watch = null
        watched = emptySet()
    }

    /** The rooms (cached answers at once) and, while shown, one watch over the favourites and the rooms' devices. */
    fun load(force: Boolean) {
        val r = ++req
        val h = HomeRepo.status(act)
        if (h == null) return showStatus(t("home.none.hero"), t("status.no_service"), t("home.none_text"), t("settings.cat.services_access")) { openServices(act) }
        if (!h.ready) return showStatus(t("home.none.hero"), h.text, t("home.none_text"), t("status.setup", h.name)) { act.open(h.setupRoute) }
        var answered = false
        postDelayed({ if (r == req && !answered && rooms.isEmpty() && status.visibility != VISIBLE) showLoading() }, 150)
        HomeRepo.rooms(act, force) { list ->
            if (r != req) return@rooms
            answered = true
            loadedAt = SystemClock.uptimeMillis()
            if (list == null) {
                showStatus(t("error.hero"), t("status.unreachable", h.name), HomeRepo.lastError ?: t("status.unreachable_text"), t("action.retry")) { load(force = true) }
                return@rooms
            }
            rooms = list
            binder.rooms = list
            loading.visibility = GONE
            status.visibility = GONE
            chrome(true)
            grid.setCount(rooms.size)
            grid.rebind()
            bindFavorites()
            if (shown) subscribe()
        }
    }

    private fun showLoading() {
        loading.bind(t("home.loading"))
        status.visibility = GONE
        chrome(false)
        loading.visibility = VISIBLE
    }

    private fun showStatus(hero: String, meta: String, text: String, action: String, onAction: () -> Unit) {
        status.bind(hero, meta, text, action, onAction)
        loading.visibility = GONE
        chrome(false)
        status.visibility = VISIBLE
        if (isShown) status.primary.requestFocus()
    }

    private fun chrome(on: Boolean) {
        val v = if (on) VISIBLE else INVISIBLE
        for (x in listOf(favLabel, edit, roomsLabel, scenesBtn, allBtn, grid)) x.visibility = v
        if (on) bindFavorites() else tiles.forEach { it.visibility = INVISIBLE }
    }

    private fun bindFavorites() {
        favs = HomeRepo.favorites(act)
        tiles.forEachIndexed { i, tile ->
            val id = favs.getOrNull(i)
            val v = if (status.visibility == VISIBLE) INVISIBLE else if (id != null || i == 0) VISIBLE else INVISIBLE
            if (tile.visibility != v) tile.visibility = v
            if (id != null) bindTile(tile, id) else if (i == 0) tile.bind(R.drawable.ic_home_star_outline, t("home.fav_choose"), t("home.fav_choose_line"), false)
        }
    }

    private fun bindTile(tile: FavTile, id: String) {
        val sc = binder.scene(id)
        if (sc != null) return tile.bind(R.drawable.ic_home_scene, sc.name, t("home.scene"), false)
        val s = HomeRepo.state(id)
        val kind = s?.kind ?: rooms.firstOrNull { id in it.entityIds }?.kind(id) ?: DeviceKind.OTHER
        tile.bind(homeIcon(kind), HomeRepo.name(id), deviceValue(s), HomeBoard.isOn(s))
    }

    private fun bindCard(c: MediaCard, i: Int) {
        val room = rooms.getOrNull(i) ?: return
        c.payload = room
        c.title = room.name
        val states = room.entityIds.map { HomeRepo.state(it) }
        val on = states.count { HomeBoard.isOn(it) }
        c.subtitle = when {
            on > 0 -> t("home.n_of_m_on", on, room.entityIds.size)
            states.any { it == null } -> room.entityIds.size.let { n -> if (n == 1) t("home.n_devices_one", n) else t("home.n_devices", n) }
            else -> t("home.all_off")
        }
        val art = fokusRoomArt(th, room.name)
        if (shownArt[c] != art || c.image == null) {
            shownArt[c] = art
            c.image = null
            c.loadPicture(art?.let { Images.ART + it }, cardW.toInt(), px(320f).toInt()) { c.image = it }
        }
    }

    private fun subscribe() {
        val ids = LinkedHashSet<String>(favs)
        for (r in rooms) ids += r.entityIds
        if (ids == watched && watch != null) return
        watch?.close()
        watched = ids
        watch = HomeRepo.watch(act, ids) { s -> pushed(s) }
    }

    /** A pushed state: the tile and the card that show it, nothing else. */
    private fun pushed(s: EntityState) {
        val fi = favs.indexOf(s.id)
        if (fi >= 0) bindTile(tiles[fi], s.id)
        val ri = rooms.indexOfFirst { s.id in it.entityIds }
        if (ri >= 0) grid.cellFor(ri)?.let { bindCard(it, ri) }
    }

    private fun openTile(i: Int) {
        val id = favs.getOrNull(i) ?: return openEdit()
        val sc = binder.scene(id)
        if (sc != null) openScene(sc) else openDevice(id)
    }

    private fun openDevice(id: String, list: List<Room> = rooms) = openDeviceIn(list, id)

    /** A scene opens its page (Fokus asks before it runs, „Szene … starten?“). */
    private fun openScene(sc: HomeRepo.Scene) = askScene(sc, rooms.firstOrNull { r -> r.id == sc.roomId })

    fun openFavorite(id: String) {
        binder.scene(id)?.let { return openScene(it) }
        HomeRepo.scene(act, id) { sc ->
            if (sc != null) openScene(sc)
            else HomeRepo.rooms(act) { list -> openDevice(id, list ?: rooms) }
        }
    }

    fun openEdit() = host.push(host.page(FocusFavoritesPage::class.java) { FocusFavoritesPage(host) })

    /** Alle Geräte ([FocusHomeAllPage]). */
    fun openAll() {
        val p = host.page(FocusHomeAllPage::class.java) { FocusHomeAllPage(host) }
        host.push(p)
        p.bind(rooms)
    }

    private fun open(c: MediaCard) {
        val room = c.payload as? Room ?: return
        if (room.entityIds.size == 1) return openDevice(room.entityIds[0], listOf(room))
        host.push(host.page(FocusRoomPage::class.java) { FocusRoomPage(host) }.also { it.bind(room) })
    }
}

/**
 * A favourite in Fokus: a calm tile with the device's sign, its name and its state; on = the sign and the state in the
 * accent; focused it fills white with dark text (Fokus's controls). Paints change only when bound or focused.
 */
@SuppressLint("ViewConstructor")
internal class FavTile(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    private val idle = fillPaint(th.calm)
    private val lit = fillPaint(th.focusSolid ?: th.ink)
    private val namePaint = textPaint(th.px(24f), th.ink, 500)
    private val statePaint = textPaint(th.px(19f), th.muted, 400)
    private val nameFit = Fitted(namePaint)
    private val stateFit = Fitted(statePaint)
    private var sign: Drawable? = null
    private var icon = 0
    private var name = ""
    private var state = ""
    private var on = false

    init { radius = th.px(14f) }

    fun bind(icon: Int, name: String, state: String, on: Boolean) {
        if (icon != this.icon) { this.icon = icon; sign = context.getDrawable(icon)?.mutate(); place() }
        this.name = name
        this.state = state
        this.on = on
        contentDescription = "$name, $state"
        tint()
        invalidate()
    }

    override fun sized() = place()

    private fun place() {
        val s = sign ?: return
        val size = th.px(30f).toInt()
        val l = (box.left + th.px(20f)).toInt()
        val t = (box.top + th.px(20f)).toInt()
        s.setBounds(l, t, l + size, t + size)
    }

    private fun tint() {
        val f = isFocused
        sign?.setTint(if (f) FocusHeader.FOCUS_INK else if (on) th.on else th.ink)
        namePaint.color = if (f) FocusHeader.FOCUS_INK else th.ink
        statePaint.color = if (f) FocusHeader.FOCUS_INK else if (on) th.on else th.muted
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        tint()
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRoundRect(box, radius, radius, if (isFocused) lit else idle)
        sign?.draw(canvas)
        val x = box.left + th.px(20f)
        val w = box.width() - th.px(40f)
        canvas.drawText(nameFit.of(name, w), x, box.bottom - th.px(48f), namePaint)
        canvas.drawText(stateFit.of(state, w), x, box.bottom - th.px(20f), statePaint)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
}
