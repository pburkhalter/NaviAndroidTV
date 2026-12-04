package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.KeyEvent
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
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.rowsHeight
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.FavoriteBinder
import ch.pburkhalter.navitv.ui.pages.HomeEntry
import ch.pburkhalter.navitv.ui.pages.LoadingBlock
import ch.pburkhalter.navitv.ui.pages.StatusBlock
import ch.pburkhalter.navitv.ui.pages.deviceValue
import ch.pburkhalter.navitv.ui.pages.homeIcon
import ch.pburkhalter.navitv.ui.pages.openServices
import ch.pburkhalter.navitv.ui.pages.roomArt
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.stack.StackScreen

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
 * Zuhause's overview: favorite devices, scenes and rooms. Pushed device states update the affected tile or room.
 */
@SuppressLint("ViewConstructor")
internal class FocusHomeOverview(host: StackHost) : StackPage(host) {
    private val binder = FavoriteBinder(act, th)
    private val config = Config.get(act)
    private var rooms: List<Room> = emptyList()
    private var visibleRooms: List<Room> = emptyList()
    private var scenes: List<HomeRepo.Scene> = emptyList()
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
    private val chooseFavorites = FButton(context, th, t("home.fav_choose") + "  ›", centred = true)
    private val tileW = (contentW - (HomeFavorites.MAX - 1) * gap) / HomeFavorites.MAX
    private val tiles = List(HomeFavorites.MAX) { i ->
        item(FavTile(context, th).apply { onClick = { openTile(i) } }, m + i * (tileW + gap), px(200f), tileW, px(136f))
    }
    private val roomsLink = RowLink(context, th, t("focus.home.rooms") + "  ›")
    private val sceneRow = FocusSceneRow(act, th, contentW, columns = 4, cardHeight = 214f, openScene = { openScene(it) }) {
        host.push(host.page(FocusScenesPage::class.java) { FocusScenesPage(host) }.also { it.bind(null) })
    }
    private val cardW = (contentW - 3 * gap) / 4
    private val grid: RecyclingGrid<MediaCard>
    private val loading = LoadingBlock(this, th)
    private val status = StatusBlock(this, th)

    init {
        val bh = px(44f)
        val editWidth = edit.wantedWidth(bh) - 2 * edit.pad
        item(edit, right - editWidth, px(146f), editWidth, bh)
        edit.onClick = { openEdit() }
        val chooseH = px(52f)
        item(chooseFavorites, m + px(155f), px(146f), chooseFavorites.wantedWidth(chooseH), chooseH)
        chooseFavorites.onClick = { openEdit() }
        keys(chooseFavorites) { code ->
            code == KeyEvent.KEYCODE_DPAD_DOWN && (sceneRow.first() ?: roomsLink.takeIf { it.isShown })?.requestFocus() == true
        }
        sceneRow.addTo(this, m, px(373f))
        item(roomsLink, m - px(14f), px(366f), roomsLink.wantedWidth, px(44f))
        roomsLink.onClick = { openAll(byRoom = true) }
        keys(roomsLink) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && grid.focusCurrent() }
        val pad = rimPad(th)
        grid = RecyclingGrid(context, 4, cardW, px(ROOM_H), gap, px(ROOM_H + 24f),
            { MediaCard(context, th).also { c -> c.radius = th.px(12f); c.onClick = { open(c) } } }) { c, i -> bindCard(c, i) }
        grid.onFocusIndex = { i ->
            visibleRooms.getOrNull(i)?.let { room ->
                if (room !== focusedRoom) { focusedRoom = room; host.artChanged(this) }
            }
        }
        put(grid, m - pad, px(419f) - pad, contentW + 2 * pad, rowsHeight(th, px(419f), px(ROOM_H), px(ROOM_H + 24f)))
        addView(loading, LayoutParams(-1, -1))
        addView(status, LayoutParams(-1, -1))
        loading.visibility = GONE
        status.visibility = GONE
        config.onChange(act) {
            if (shown && loading.visibility != VISIBLE && status.visibility != VISIBLE) {
                if (favs != HomeRepo.favorites(act)) { bindFavorites(); subscribe() }
                bindShelves()
            }
        }
    }

    /** The colour field of the room in focus (the living room before any). */
    override val art: String? get() = fokusRoomArt(th, focusedRoom?.name)
    override val looks: (() -> Unit) = {
        val page = host.page(FocusHomeVisibilityPage::class.java) { FocusHomeVisibilityPage(host) }
        page.bind(rooms, scenes)
        host.push(page)
    }

    override fun defaultFocus(): View = when {
        status.visibility == VISIBLE -> status.primary
        chooseFavorites.visibility == VISIBLE -> chooseFavorites
        else -> tiles.first()
    }

    override fun onShown() {
        shown = true
        bindFavorites()
        if (status.visibility != VISIBLE && loading.visibility != VISIBLE) bindShelves()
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
            favLabel.visibility = VISIBLE
            bindFavorites()
            bindShelves()
            if (shown) subscribe()
            HomeRepo.scenes(act, null) { found ->
                if (r != req) return@scenes
                scenes = found.orEmpty()
                bindShelves()
            }
        }
    }

    private fun bindShelves() {
        val hiddenRooms = config.hiddenHomeItems(Config.HomeShelf.ROOMS)
        val nextRooms = rooms.filterNot { it.id in hiddenRooms }
        if (nextRooms != visibleRooms) {
            visibleRooms = nextRooms
            grid.setCount(visibleRooms.size)
            grid.rebind()
            if (focusedRoom !in visibleRooms) {
                focusedRoom = null
                host.artChanged(this)
            }
        }
        grid.visibility = if (visibleRooms.isEmpty()) GONE else VISIBLE
        roomsLink.visibility = grid.visibility

        val hiddenScenes = config.hiddenHomeItems(Config.HomeShelf.SCENES)
        sceneRow.bind(scenes.filterNot { it.id in hiddenScenes })
        layoutRows()
    }

    private fun layoutRows() {
        val compact = favs.isEmpty()
        val base = if (compact) 222f else 373f
        sceneRow.moveIn(this, px(base))
        val offset = if (sceneRow.visibility == VISIBLE) sceneRow.heightUnits + 36f else 0f
        move(roomsLink, m - px(14f), px(base + offset))
        val top = px(base + offset + 66f)
        val lp = grid.layoutParams as LayoutParams
        lp.topMargin = (top - rimPad(th)).toInt()
        lp.height = rowsHeight(th, top, px(ROOM_H), px(ROOM_H + 24f)).toInt()
        grid.layoutParams = lp
    }

    private fun showLoading() {
        loading.bind(t("home.loading"))
        status.visibility = GONE
        hideOverview()
        loading.visibility = VISIBLE
    }

    private fun showStatus(hero: String, meta: String, text: String, action: String, onAction: () -> Unit) {
        status.bind(hero, meta, text, action, onAction)
        loading.visibility = GONE
        hideOverview()
        status.visibility = VISIBLE
        if (isShown) status.primary.requestFocus()
    }

    private fun hideOverview() {
        for (view in listOf(favLabel, grid, roomsLink, edit, chooseFavorites) + tiles) view.visibility = INVISIBLE
        sceneRow.visibility = GONE
    }

    private fun bindFavorites() {
        favs = HomeRepo.favorites(act)
        val ready = status.visibility != VISIBLE && loading.visibility != VISIBLE
        edit.visibility = if (ready && favs.isNotEmpty()) VISIBLE else INVISIBLE
        chooseFavorites.visibility = if (ready && favs.isEmpty()) VISIBLE else INVISIBLE
        tiles.forEachIndexed { i, tile ->
            val id = favs.getOrNull(i)
            val v = if (ready && id != null) VISIBLE else INVISIBLE
            if (tile.visibility != v) tile.visibility = v
            if (id != null) bindTile(tile, id)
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
        val room = visibleRooms.getOrNull(i) ?: return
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
            c.loadPicture(art?.let { Images.ART + it }, cardW.toInt(), px(ROOM_H).toInt()) { c.image = it }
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
        val ri = visibleRooms.indexOfFirst { s.id in it.entityIds }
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
    fun openAll(byRoom: Boolean = false) {
        val p = host.page(FocusHomeAllPage::class.java) { FocusHomeAllPage(host) }
        p.bind(rooms, byRoom)
        host.push(p)
    }

    private fun open(c: MediaCard) {
        val room = c.payload as? Room ?: return
        if (room.entityIds.size == 1) return openDevice(room.entityIds[0], listOf(room))
        host.push(host.page(FocusRoomPage::class.java) { FocusRoomPage(host) }.also { it.bind(room) })
    }

    private companion object { const val ROOM_H = 288f }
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


/** A horizontal shelf of scenes. The heading opens the complete scene list for this scope. */
@SuppressLint("ViewConstructor")
internal class FocusSceneRow(
    ctx: Context,
    private val th: Theme,
    private val width: Float,
    columns: Int,
    cardHeight: Float,
    openScene: (HomeRepo.Scene) -> Unit,
    openList: () -> Unit,
) : FixedLayer(ctx) {
    private var scenes: List<HomeRepo.Scene> = emptyList()
    val hasScenes: Boolean get() = scenes.isNotEmpty()

    init { clipChildren = false; clipToPadding = false; visibility = GONE }

    private val title = RowLink(ctx, th, t("focus.home.scenes") + "  ›")
    private val gap = th.px(16f)
    val heightUnits = cardHeight + 56f
    private val cellH = th.px(cardHeight)
    private val cellW = (width - (columns - 1) * gap) / columns
    private val pad = rimPad(th)
    private val sideInset = th.px(14f) + pad
    private val row = RecyclingRow(ctx, cellW, cellH, gap, {
        MediaCard(ctx, th, row = true).also { card ->
            card.radius = th.px(10f)
            card.onClick = { (card.payload as? HomeRepo.Scene)?.let(openScene) }
            keys(card) { code -> code == KeyEvent.KEYCODE_DPAD_UP && title.requestFocus() }
        }
    }) { card, i ->
        val scene = scenes.getOrNull(i)
        card.payload = scene
        card.title = scene?.name.orEmpty()
        card.subtitle = if (scene == null) "" else t("home.scene")
        card.visibility = if (scene == null) INVISIBLE else VISIBLE
        card.loadPicture(th.tileArtUrl(i).takeIf { scene != null }, cellW.toInt(), cellH.toInt()) { card.image = it }
    }

    init {
        item(title, sideInset - th.px(14f), pad.toFloat(), title.wantedWidth, th.px(42f))
        title.onClick = openList
        keys(title) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && row.focusCurrent() }
        put(row, sideInset - pad, th.px(48f), width + 2 * pad, cellH + 2 * pad)
    }

    fun addTo(parent: FixedLayer, x: Float, y: Float) {
        parent.put(this, x - sideInset, y - pad, width + 2 * sideInset, th.px(heightUnits) + 2 * pad)
    }

    fun moveIn(parent: FixedLayer, y: Float) = parent.moveY(this, y - pad)
    fun first(): View? = title.takeIf { hasScenes }

    fun bind(items: List<HomeRepo.Scene>) {
        if (scenes != items) {
            scenes = items
            row.setCount(items.size)
            row.rebind()
        }
        visibility = if (hasScenes) VISIBLE else GONE
    }

}
