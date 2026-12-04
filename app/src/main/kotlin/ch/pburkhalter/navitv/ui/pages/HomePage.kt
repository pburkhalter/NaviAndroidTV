package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.HomeBoard
import ch.pburkhalter.navitv.content.HomeFavorites
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.HomeText
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.DeviceKind
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.Room
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.ui.Ui
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.ScrollLayer
import ch.pburkhalter.navitv.ui.kit.focusLater
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.rowsHeight
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import java.text.Collator
import kotlin.math.abs

/**
 * Zuhause's first view: the switch on the title line („Übersicht“ / „Alle Geräte“, 06/07; the chosen view stays while
 * Navi runs) and the chosen view. Übersicht (06): the favourites (config `home.favorites`: up to six tiles with their
 * live values, „Favoriten bearbeiten ›“), the scenes (owner 2026-11-28, „Können wir die Szenen auch einfügen?“: the
 * chosen ones, else the home's, as 30's picture cards) and the rooms (a card per room with how many devices are on and a
 * chip or two). Taller than the screen with scenes: it scrolls the rooms up under the scenes while a room has the focus
 * ([ScrollLayer]). Alle Geräte (07): every device of the rooms in columns ([DeviceBoard]) by room, name or kind,
 * optionally only those that are on. OK on a device opens its control page (owner, 2026-11-24: no toggle on OK); OK on
 * a scene starts it (a favourite's "▶ Starten" too; one that also switches things off asks on its page first). While
 * shown it watches the favourites and the rooms' devices: a push binds the tile, card or row that shows the device;
 * nothing is rebuilt.
 */
@SuppressLint("ViewConstructor")
class HomePage(host: StackHost) : StackPage(host) {
    private val binder = FavoriteBinder(act, th)
    private var rooms: List<Room> = emptyList()
    private var favs: List<String> = emptyList()
    private var scenes: List<HomeRepo.Scene> = emptyList()
    private var allMode = false
    private var sort = HomeBoard.Sort.ROOM
    private var onlyOn = false
    private var devices: List<HomeBoard.Device> = emptyList()
    private var watch: AutoCloseable? = null
    private var watched: Set<String> = emptySet()
    private var shown = false
    private var req = 0
    private var loadedAt = 0L
    /** Names in the UI language's order: ICU's collation tables, loaded on a worker while the page is built ([init]). */
    private val collator by lazy { Collator.getInstance(I18n.locale).apply { strength = Collator.SECONDARY }.let { c -> Comparator<String> { a, b -> c.compare(a, b) } } }

    private val backItem = back()
    private val head = heading(t("home.title"), "")

    /** In a path (Fokus): Alle Geräte names itself; the Übersicht is the destination. */
    override val crumb: String? get() = if (allMode) t("home.all") else super.crumb

    // The title line (07: 48 px pills, 16 apart, ending at the content edge): the switch, and in Alle Geräte the sort and
    // the filter. The switch's segments keep their width when chosen (measured bold).
    private val segW = listOf(t("home.overview"), t("home.all")).map { textPaint(th.caption, th.ink, 600).measureText(it) + px(40f) }
    private val segBg = put(PanelSurface(context, th.calm, px(24f)), 0f, px(130f), segW.sum(), px(48f))
    private val segs = listOf(t("home.overview"), t("home.all")).mapIndexed { i, l ->
        item(ChoicePill(context, th, l, th.chosen).apply { onClick = { select(i == 1) } }, 0f, px(130f), segW[i], px(48f))
    }
    private val sortPill = item(toolbarPill(sortLabel(), R.drawable.ic_home_sort).apply { onClick = { nextSort() } }, 0f, px(130f), px(160f), px(48f))
    private val filterPill = item(toolbarPill(t("home.only_on"), R.drawable.ic_home_filter).apply { onClick = { toggleFilter() } }, 0f, px(130f), px(160f), px(48f))

    private val overview = ScrollLayer(context, px(CLIP_TOP), px(ROW_TOP + SHIFT + PEEK), edgeFade = px(20f))
    private val favTitle = overview.text(textPaint(th.section, th.ink, 700), m, px(310f), contentW * 0.6f, text = t("home.favorites"))
    private val editLink = ChoicePill(context, th, "", 0, th.calm)
    private val favoriteDivider = overview.put(PanelSurface(context, inkAlpha(th, 0x20), 0f), m, px(346f), contentW, px(1f))
    private val tileW = (contentW - (HomeFavorites.MAX - 1) * th.cardGap) / HomeFavorites.MAX
    private val tiles = List(HomeFavorites.MAX) { i ->
        overview.item(FavoriteTile(context, th).apply { onClick = { openTile(i) } }, m + i * (tileW + th.cardGap), px(350f), tileW, px(190f))
    }
    private val hint = overview.text(textPaint(th.caption, th.muted), m, px(584f), contentW)
    private val scenesTitle = overview.text(textPaint(th.section, th.ink, 700), m, px(ROW_TITLE), contentW * 0.6f, text = t("home.scenes_row"))
    private val lastScene = overview.text(textPaint(th.caption, th.muted, 400, android.graphics.Paint.Align.RIGHT), right, px(ROW_TITLE), contentW * 0.35f)
    private val sceneW = (contentW - 4 * th.cardGap) / 5
    private val sceneRow = RecyclingRow(context, sceneW, px(SCENE_H), th.cardGap,
        { MediaCard(context, th, row = true).also { c -> c.onClick = { (c.payload as? HomeRepo.Scene)?.let { startScene(it) } } } }) { c, i -> bindScene(c, i) }
    private val roomsTitle = overview.text(textPaint(th.section, th.ink, 700), m, px(ROW_TITLE), contentW, text = t("home.rooms_row"))
    private val grid: RecyclingGrid<RoomCard>

    // Alle Geräte (07).
    private val board = DeviceBoard(context, th, { row, d -> bindRow(row, d) }, { g -> g.devices.count { HomeBoard.isOn(HomeRepo.state(it.id)) } },
        { v -> above(v) }) { id -> openDevice(id) }
    private val boardEmpty = board.text(textPaint(th.bodyLarge, th.muted), m, px(400f), contentW)

    private val loading = LoadingBlock(this, th)
    private val status = StatusBlock(this, th)

    init {
        Bg.cpu.execute { collator }
        overview.item(editLink, right, px(283f), 0f, px(40f))
        editLink.onClick = { openEdit() }
        val cw = (contentW - 4 * th.cardGap) / 5
        val pad = rimPad(th)
        overview.put(sceneRow, m - pad, px(ROW_TOP) - pad, contentW + 2 * pad, px(SCENE_H) + 2 * pad)
        grid = RecyclingGrid(context, 5, cw, px(250f), th.cardGap, px(274f), { RoomCard(context, th).also { c -> c.onClick = { open(c) } } }) { c, i -> bindCard(c, i) }
        overview.put(grid, m - pad, px(ROW_TOP) - pad, contentW + 2 * pad, rowsHeight(th, px(ROW_TOP), px(250f), px(274f)))
        placeRows()
        board.text(textPaint(th.caption, th.muted), m, px(1000f), contentW, text = t("home.all_hint"))
        addView(overview, LayoutParams(-1, -1))
        addView(board, LayoutParams(-1, -1))
        addView(loading, LayoutParams(-1, -1))
        addView(status, LayoutParams(-1, -1))
        loading.visibility = GONE
        status.visibility = GONE
        showMode()
        // The phone page (or the API) changed the favourites or the chosen scenes while Zuhause shows.
        Config.get(act).onChange(act) {
            if (!shown) return@onChange
            if (favs != HomeRepo.favorites(act)) { bindFavorites(); subscribe() }
            HomeRepo.scenes(act, null) { s -> if (s != null && shown) bindScenes(s) }
        }
    }

    private fun toolbarPill(label: String, icon: Int) =
        IconPill(context, th, label, icon, th.caption, px(22f), px(18f), px(10f), px(22f), th.calm)

    override val art: String? get() = th.pages["home"]

    /** The first row under the favourites: the scenes, else the rooms. */
    private val firstRow: Recycling get() = if (scenes.isNotEmpty()) sceneRow else grid

    /** Without favourites the first row's current card is the first focus (it may take it only once the row is laid out). */
    override val content: Recycling? get() = firstRow.takeIf { status.visibility != VISIBLE && !allMode && favs.isEmpty() }

    override fun defaultFocus(): View? = when {
        status.visibility == VISIBLE -> status.primary
        allMode -> board.firstRow() ?: segs[1]
        favs.isNotEmpty() -> tiles[0]
        else -> firstRow.takeIf { it.count > 0 && it.ready() }?.let { it.cellFor(it.focusIndex) } ?: editLink
    }

    override fun focusSearch(focused: View?, direction: Int): View? {
        if (!allMode && favs.isEmpty() && overview.visibility == VISIBLE) {
            if (direction == FOCUS_UP && focused?.parent === firstRow) return editLink
            if (direction == FOCUS_DOWN && focused === editLink)
                return firstRow.cellFor(firstRow.focusIndex) ?: focused
        }
        return super.focusSearch(focused, direction)
    }

    /** Every focus in the page: the Übersicht follows it ([follow]). */
    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        follow(focused, animate = isShown)
    }

    /** Down from the header's tools: the chosen view's segment under them. */
    override fun headerDown(): View? = segs[if (allMode) 1 else 0].takeIf { it.visibility == VISIBLE }

    override fun onShown() {
        shown = true
        bindFavorites()
        bindLastScene()
        // Again after a while (rooms are cached for 10 minutes; a refresh that fails keeps them).
        load(force = SystemClock.uptimeMillis() - loadedAt > 60_000 && rooms.isNotEmpty())
    }

    override fun onHidden() {
        shown = false
        watch?.close()
        watch = null
        watched = emptySet()
    }

    /**
     * Asks the rooms and the scenes (cached answers come at once) and, while shown, watches the favourites and the rooms'
     * devices.
     */
    fun load(force: Boolean) {
        val r = ++req
        val h = HomeRepo.status(act)
        // The status views of every page say the state, then what the service says, what to do, and offer it.
        if (h == null) {
            showStatus(t("home.none.hero"), t("status.no_service"), t("home.none_text"), t("settings.cat.services_access"), { openServices(act) })
            return
        }
        if (!h.ready) {
            showStatus(t("home.none.hero"), h.text, t("home.none_text"), t("status.setup", h.name), { act.open(h.setupRoute) })
            return
        }
        // A home without rooms answers with an empty list: the timer must not show the loading view after the answer.
        var answered = false
        postDelayed({ if (r == req && !answered && rooms.isEmpty() && status.visibility != VISIBLE) showLoading() }, 150)
        HomeRepo.rooms(act, force) { list ->
            if (r != req) return@rooms
            answered = true
            loadedAt = SystemClock.uptimeMillis()
            if (list == null) {
                showStatus(t("error.hero"), t("status.unreachable", h.name), HomeRepo.lastError ?: t("status.unreachable_text"), t("action.retry"),
                    { load(force = true) }, t("action.setup")) { act.open(h.setupRoute) }
                return@rooms
            }
            rooms = list
            binder.rooms = list
            bind()
            if (shown) subscribe()
        }
        // The chosen scenes answer at once, the home's from the cache (a failure keeps the row as it is).
        HomeRepo.scenes(act, null) { s -> if (r == req && s != null) bindScenes(s) }
    }

    private fun showLoading() {
        loading.bind(t("home.loading"))
        status.visibility = GONE
        chrome(false)
        loading.visibility = VISIBLE
    }

    private fun showStatus(hero: String, meta: String, text: String, action: String, onAction: () -> Unit,
                           second: String = "", onSecond: () -> Unit = {}) {
        status.bind(hero, meta, text, action, onAction, second, onSecond)
        loading.visibility = GONE
        chrome(false)
        status.visibility = VISIBLE
        val f = act.root.findFocus()
        if (isShown && (f?.isShown != true || f === backItem || f.parent === grid || f.parent === sceneRow || f.parent === overview || f.parent === board))
            status.primary.requestFocus()
    }

    /** The views and the title line's switch, hidden while the loading or status view shows. */
    private fun chrome(on: Boolean) {
        val v = if (on) VISIBLE else INVISIBLE
        segBg.visibility = v
        segs.forEach { it.visibility = v }
        if (on) showMode() else { overview.visibility = INVISIBLE; board.visibility = GONE; sortPill.visibility = GONE; filterPill.visibility = GONE }
    }

    private fun bind() {
        loading.visibility = GONE
        status.visibility = GONE
        chrome(true)
        grid.setCount(rooms.size)
        grid.rebind()
        placeRows()
        bindFavorites()
        if (allMode) bindBoard(keep = true)
        // The page came up before its rooms (focus on "Zurück"): the content takes the focus when they arrive.
        if (waiting()) when {
            allMode -> board.firstRow()?.requestFocus()
            favs.isNotEmpty() -> tiles[0].requestFocus()
            else -> focusLater(firstRow) { waiting() }
        }
    }

    /**
     * The focus waits for the content: nowhere, on "Zurück" or on a status view that is gone. (Not [isShown]: right after
     * a cold start the window is not attached yet when the rooms arrive.)
     */
    private fun waiting(): Boolean = visibility == VISIBLE && act.current === (host as? ch.pburkhalter.navitv.host.Screen) &&
        act.root.findFocus().let { it == null || it.visibility != VISIBLE || it === backItem || it === status.primary }

    // ---- the switch ----------------------------------------------------------------------------------------------

    /** Alle Geräte, its first row focused (else its segment). */
    fun showAll() {
        select(true)
        (board.firstRow() ?: segs[1]).requestFocus()
    }

    /** Übersicht with its default focus (the API's navigate). */
    fun showOverview() {
        select(false)
        if (act.current === host) focusDefault()
    }

    private fun select(all: Boolean) {
        if (all == allMode) return
        allMode = all
        showMode()
        if (all) bindBoard(keep = false)
    }

    /** The chosen view, its segment, the title line's pills (Alle Geräte only) and the subtitle. */
    private fun showMode() {
        segs[0].chosen = !allMode
        segs[1].chosen = allMode
        sortPill.visibility = if (allMode) VISIBLE else GONE
        filterPill.visibility = sortPill.visibility
        overview.visibility = if (allMode) GONE else VISIBLE
        board.visibility = if (allMode) VISIBLE else GONE
        placeToolbar()
        subtitle()
    }

    /** Right-aligned at the content edge: [filter] [sort] (Alle Geräte), then the switch to their left. */
    private fun placeToolbar() {
        val y = px(130f)
        var x = right
        if (allMode) {
            for (p in listOf(filterPill, sortPill)) {
                val w = p.widthFor()
                x -= w
                resize(p, w)
                move(p, x, y)
                x -= px(16f)
            }
        }
        x -= segW.sum()
        move(segs[0], x, y)
        move(segs[1], x + segW[0], y)
        val lp = segBg.layoutParams as LayoutParams
        if (lp.leftMargin != x.toInt()) { lp.leftMargin = x.toInt(); segBg.layoutParams = lp }
    }

    private fun subtitle() {
        head.second.text = if (!allMode) ""
        else devices.count { HomeBoard.isOn(HomeRepo.state(it.id)) }.let { on ->
            if (devices.size == 1) t("home.all_sub_one", 1, on) else t("home.all_sub", devices.size, on)
        }
    }

    private fun sortLabel(): String = when (sort) {
        HomeBoard.Sort.ROOM -> t("home.sort_room")
        HomeBoard.Sort.NAME -> t("home.sort_name")
        HomeBoard.Sort.KIND -> t("home.sort_kind")
    }

    /** "⇅ Nach Raum" → "Nach Name" → "Nach Typ" → … */
    private fun nextSort() {
        sort = HomeBoard.Sort.entries[(sort.ordinal + 1) % HomeBoard.Sort.entries.size]
        sortPill.label = sortLabel()
        placeToolbar()
        bindBoard(keep = false)
    }

    private fun toggleFilter() {
        onlyOn = !onlyOn
        filterPill.on = onlyOn
        bindBoard(keep = false)
    }

    // ---- Alle Geräte -----------------------------------------------------------------------------------------------

    private fun bindBoard(keep: Boolean) {
        devices = HomeBoard.devices(rooms, HomeRepo::state, HomeRepo::name)
        val g = HomeBoard.groups(devices, sort, onlyOn, DeviceBoard.ROWS, HomeText::kindLabel, collator)
        board.setGroups(g, keep)
        boardEmpty.text = when {
            g.isNotEmpty() -> ""
            onlyOn -> t("home.none_on")
            else -> t("home.no_devices")
        }
        subtitle()
    }

    private fun bindRow(row: DeviceRow, d: HomeBoard.Device) {
        val s = HomeRepo.state(d.id)
        // By name or kind the columns mix rooms: the room after the name tells the two "Deckenlicht" apart.
        val name = HomeRepo.name(d.id).let { if (sort == HomeBoard.Sort.ROOM) it else "$it · ${d.room}" }
        row.bind(homeIcon(s?.kind ?: d.kind), discFill(th, s, 0x0F), HomeBoard.isOn(s), s?.available == false, name,
            deviceValue(s), strongValue(s), d.id in favs)
    }

    /** Up from a column's first row: the title line's element nearest above it. */
    private fun above(v: View): View? {
        val cx = v.left + v.width / 2f
        return listOf(segs[0], segs[1], sortPill, filterPill).filter { it.visibility == VISIBLE }.minByOrNull { abs(it.left + it.width / 2f - cx) }
    }

    // ---- Übersicht -------------------------------------------------------------------------------------------------

    /** The favourites and their edit action, or one compact action when the list is empty. */
    private fun bindFavorites() {
        favs = HomeRepo.favorites(act)
        val empty = favs.isEmpty()
        editLink.label = t(if (empty) "home.fav_choose" else "home.edit_favorites") + "  ›"
        val width = textPaint(th.caption, th.ink, 600).measureText(editLink.label) + px(36f)
        overview.resize(editLink, width)
        overview.move(editLink, right - width, px(283f))
        favoriteDivider.visibility = if (empty) VISIBLE else INVISIBLE
        hint.text = if (empty) "" else t("home.fav_hint")
        tiles.forEachIndexed { i, tile ->
            val id = favs.getOrNull(i)
            val v = if (id != null) VISIBLE else INVISIBLE
            if (tile.visibility != v) tile.visibility = v
            if (id != null) binder.bind(tile, id) { bindFavorites() }
        }
        placeRows()
        follow(act.root.findFocus(), animate = false)
    }

    /** The scenes' row: anew only when the scenes changed (their names and order), so no picture blinks. */
    private fun bindScenes(list: List<HomeRepo.Scene>) {
        if (list.map { it.id to it.name } == scenes.map { it.id to it.name }) return
        scenes = list
        sceneRow.setCount(list.size)
        sceneRow.rebind()
        placeRows()
        follow(act.root.findFocus(), animate = false)
        // The page came up without favourites before its scenes: the first scene takes the focus.
        if (list.isNotEmpty() && favs.isEmpty() && !allMode && waiting()) focusLater(sceneRow) { waiting() }
    }

    /** A scene's picture card (30): its name on the design's tile art. */
    private fun bindScene(c: MediaCard, i: Int) {
        val s = scenes.getOrNull(i)
        c.payload = s
        c.title = s?.name.orEmpty()
        c.progress = -1f
        c.loadPicture(th.tileArtUrl(i), sceneW.toInt(), px(SCENE_H).toInt()) { c.image = it }
    }

    /** „Filmabend zuletzt“ at the scenes' right: the scene run last from Navi. */
    private fun bindLastScene() {
        lastScene.text = HomeRepo.lastScene?.let { t("home.last_scene", it) }.orEmpty()
    }

    private fun placeRows() {
        val v = if (scenes.isEmpty()) INVISIBLE else VISIBLE
        if (sceneRow.visibility != v) { scenesTitle.visibility = v; lastScene.visibility = v; sceneRow.visibility = v }
        roomsTitle.visibility = if (rooms.isEmpty()) INVISIBLE else VISIBLE
        val titleY = if (favs.isEmpty()) 406f else ROW_TITLE
        val cardY = titleY + (ROW_TOP - ROW_TITLE)
        val dy = when {
            scenes.isEmpty() -> 0f
            favs.isEmpty() -> px(284f)
            else -> px(SHIFT)
        }
        overview.moveY(scenesTitle, px(titleY) - scenesTitle.ascent)
        overview.moveY(lastScene, px(titleY) - lastScene.ascent)
        overview.moveY(sceneRow, px(cardY) - rimPad(th))
        overview.moveY(roomsTitle, px(titleY) + dy - roomsTitle.ascent)
        overview.moveY(grid, px(cardY) + dy - rimPad(th))
    }

    private fun follow(focused: View?, animate: Boolean) {
        val down = favs.isNotEmpty() && scenes.isNotEmpty() && focused != null && Ui.contains(grid, focused)
        overview.to(if (down) px(SHIFT).toInt() else 0, animate)
    }

    private fun bindCard(c: RoomCard, i: Int) {
        val room = rooms.getOrNull(i) ?: return
        c.payload = room
        c.title = room.name
        val states = room.entityIds.map { HomeRepo.state(it) }
        val on = states.count { HomeBoard.isOn(it) }
        c.line = when {
            on > 0 -> t("home.n_of_m_on", on, room.entityIds.size)
            states.any { it == null } -> room.entityIds.size.let { n -> if (n == 1) t("home.n_devices_one", n) else t("home.n_devices", n) }
            else -> t("home.all_off")
        }
        // Up to two chips: the temperature, the blinds, an appliance's state (06).
        val chips = ArrayList<Pair<Int, String>>(2)
        states.firstOrNull { it?.kind == DeviceKind.CLIMATE && it.available }?.let { s ->
            chips += R.drawable.ic_home_climate to (s.current?.let { HomeText.temperature(it, s.unit) } ?: HomeText.value(s))
        }
        states.firstOrNull { it?.kind == DeviceKind.COVER && it.available }?.let { s ->
            val lvl = s.level
            chips += R.drawable.ic_home_cover to when {
                lvl == 0 || lvl == null && !s.active -> t("home.shut")
                lvl != null -> t("format.percent", lvl)
                else -> t("home.state.open")
            }
        }
        if (chips.size < 2) states.firstOrNull { it?.kind == DeviceKind.OTHER && it.available && it.display.isNotBlank() }?.let { s ->
            chips += R.drawable.ic_home_device to s.display
        }
        c.chips(chips.getOrNull(0)?.first ?: 0, chips.getOrNull(0)?.second.orEmpty(), chips.getOrNull(1)?.first ?: 0, chips.getOrNull(1)?.second.orEmpty())
    }

    /** Watches the favourites and every device of the rooms while the page is shown (one watch, opened again when they change). */
    private fun subscribe() {
        val ids = LinkedHashSet<String>(favs)
        for (r in rooms) ids += r.entityIds
        if (ids == watched && watch != null) return
        watch?.close()
        watched = ids
        watch = HomeRepo.watch(act, ids) { s -> pushed(s) }
    }

    /** A pushed state: the tile, the card and the row that show it, nothing else. */
    private fun pushed(s: EntityState) {
        val fi = favs.indexOf(s.id)
        if (fi >= 0) binder.bind(tiles[fi], s.id) { bindFavorites() }
        val ri = rooms.indexOfFirst { s.id in it.entityIds }
        if (ri >= 0) grid.cellFor(ri)?.let { bindCard(it, ri) }
        if (!allMode) return
        val d = devices.firstOrNull { it.id == s.id }
        // Only those that are on: a device that went on or off joins or leaves its column.
        if (onlyOn && d != null && d.on != HomeBoard.isOn(s)) bindBoard(keep = true) else { board.changed(s.id); subtitle() }
    }

    // ---- opening -----------------------------------------------------------------------------------------------------

    private fun openTile(i: Int) {
        val id = favs.getOrNull(i) ?: return
        val sc = binder.scene(id)
        if (sc != null) startScene(sc) else openDevice(id)
    }

    /** A device's control page; [list] the rooms to find it in (its room's name is the page's title). */
    private fun openDevice(id: String, list: List<Room> = rooms) {
        val room = list.firstOrNull { id in it.entityIds } ?: wholeHome(id)
        host.push(host.page(ControlPage::class.java) { ControlPage(host) }.also { it.bind(room, id) })
    }

    /** Start's live card: the favourite's control page, or its scene's page. */
    fun openFavorite(id: String) {
        binder.scene(id)?.let { return openScene(it) }
        HomeRepo.scene(act, id) { sc ->
            if (sc != null) openScene(sc)
            else HomeRepo.rooms(act) { list -> openDevice(id, list ?: rooms) }
        }
    }

    private fun openScene(sc: HomeRepo.Scene) =
        host.push(host.page(ScenePage::class.java) { ScenePage(host) }.also { it.bind(sc, rooms.firstOrNull { r -> r.id == sc.roomId }) })

    /** A scene card or tile: the scene runs (the fairy says so); one that also switches things off asks first on its page. */
    private fun startScene(sc: HomeRepo.Scene) {
        if (sc.confirm) return openScene(sc)
        act.fairy.wake()
        HomeRepo.activate(act, sc) { err ->
            if (err != null) { act.say(err, 5); return@activate }
            act.say(t("home.scene_done", sc.name), 3)
            bindLastScene()
        }
    }

    /** The favourites page („Favoriten bearbeiten ›“; Start's „Favoriten wählen ›“). */
    fun openEdit() = host.push(host.page(FavoritesPage::class.java) { FavoritesPage(host) })

    private fun open(c: RoomCard) {
        val room = c.payload as? Room ?: return
        // A room with one device opens its control at once (design: Schlafzimmer → 47).
        if (room.entityIds.size == 1) { host.push(host.page(ControlPage::class.java) { ControlPage(host) }.also { it.bind(room, room.entityIds[0]) }); return }
        host.push(host.page(RoomPage::class.java) { RoomPage(host) }.also { it.bind(room) })
    }

    companion object {
        /** The row under the favourites (Deine Szenen, else Deine Räume): its title's baseline and its cards' top (design px). */
        private const val ROW_TITLE = 668f
        private const val ROW_TOP = 708f
        /** The scenes' picture cards (30). */
        private const val SCENE_H = 200f
        /** Deine Räume under the scenes: their cards, then 84 to its title like the hint above (06), its cards 40 lower. */
        private const val SHIFT = SCENE_H + 124f
        /** Scrolled, nothing of the Übersicht draws above this (the subtitle and the switch stay clear). */
        private const val CLIP_TOP = 280f
        /** At the top, the rooms under the scenes peek in this far: their cards' edge, not yet their names. */
        private const val PEEK = 20f
    }
}
