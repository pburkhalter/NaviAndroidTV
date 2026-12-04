package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.host.PageActivity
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
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.Ui
import java.text.Collator
import kotlin.math.abs

/**
 * Zuhause (docs/design.md → Zuhause; approved renderings 06 Übersicht with favourites, 07 Alle Geräte, 08 a
 * favourite set; design 60 a room's devices, 10/41/47/48/77/78 light, 61/79 blinds, 62/80 heating, 30 scenes,
 * 56/69/71/73 a scene, 57/70/72/74 its confirmation, 20 no connection): a stack of views over [HomeRepo]. Each view
 * watches the entities it shows while it is on top (Home Assistant pushes, nothing polls) and closes the watch when it
 * is covered or the page is hidden. Changes are optimistic; the pushed state corrects them.
 */
/** What Start's live card asks of Zuhause, whatever the design builds it as (Klar's [HomeScreen], Fokus's own). */
interface HomeEntry {
    /** A favourite's control page (a scene's page) over Zuhause's first view. */
    fun openFavorite(id: String)
    /** The favourites page over Zuhause's first view („Favoriten wählen ›“). */
    fun openFavorites()
}

class HomeScreen(act: PageActivity, th: Theme) : StackScreen(act, th), HomeEntry {
    override val key = "home"
    private val home = HomePage(this)

    init { begin(home) }

    /** Built ahead (idle after start): the rooms are asked now (no watch until the page shows). */
    override fun prepare() = home.load(force = false)

    /** Start's live card: a favourite's control page (a scene's page) over Zuhause's first view; Back returns to it. */
    override fun openFavorite(id: String) {
        popToFirst()
        home.openFavorite(id)
    }

    /** Start's live card without favourites („Favoriten wählen ›“): the favourites page over Zuhause's first view. */
    override fun openFavorites() {
        popToFirst()
        home.openEdit()
    }

    /** The first view's Alle Geräte with its first row focused (the edit page without favourites). */
    fun showAllDevices() {
        popToFirst()
        home.showAll()
    }

    /** The API's view: "overview" (Übersicht) or "all" (Alle Geräte). */
    override fun showView(view: String): Boolean {
        when (view) {
            "all" -> showAllDevices()
            "overview" -> { popToFirst(); home.showOverview() }
            else -> return false
        }
        return true
    }
}

/**
 * The art of a room's views: the design's bedroom or kitchen picture by the room's name, else the page's (living room).
 * Matched by whole words: a word that starts with a room word ("Schlafzimmer", "Esszimmer", "Kinderzimmer") or ends with
 * one ("Wohnküche", "Elternschlafzimmer"); never inside a word ("Fitness", "Tessa" are no kitchen).
 */
internal fun roomArt(th: Theme, name: String?): String? {
    val words = name.orEmpty().lowercase().split(NON_LETTERS).filter { it.isNotEmpty() }
    fun any(starts: List<String>, ends: List<String>) = words.any { w -> starts.any { w.startsWith(it) } || ends.any { w.endsWith(it) } }
    val art = when {
        any(listOf("schlaf", "bed", "kinder", "gäste", "gaeste", "guest"), listOf("schlafzimmer", "bedroom")) -> "bedroom"
        any(listOf("küche", "kueche", "kitchen", "ess", "dining"), listOf("küche", "kueche", "kitchen")) -> "kitchen"
        else -> null
    }
    return art?.takeIf { it in th.art } ?: th.pages["home"]
}

private val NON_LETTERS = Regex("[^\\p{L}]+")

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

/** A device in no room (a favourite set elsewhere): its control page's title says "Ganzes Haus". */
internal fun wholeHome(id: String): Room =
    Room("", t("home.whole_home"), listOf(id), mapOf(id to (HomeRepo.state(id)?.kind ?: DeviceKind.OTHER)))

/** A device's value on a tile or row: "75 %", "21 °C", "Aus", "Zu" (closed blinds, 07), "Offline" while unreachable. */
internal fun deviceValue(s: EntityState?): String = when {
    s != null && !s.available -> t("home.offline")
    s?.kind == DeviceKind.COVER && s.level == 0 -> t("home.shut")
    else -> HomeText.value(s)
}

/** Whether the value reads bold ink (on, a position, an appliance's state) or regular muted ("Aus", "Offline"). */
internal fun strongValue(s: EntityState?): Boolean =
    s != null && s.available && (HomeBoard.isOn(s) || s.kind == DeviceKind.COVER || HomeFeature.TOGGLE !in s.controls)

/**
 * Binds favourite tiles (Zuhause's Übersicht and its edit page): a device by its state ([HomeRepo], pushed) and its
 * room ("Wohnzimmer · Warmweiss"), a scene by [scene] (a chosen one by its label, else one the home has, asked once per
 * id; when found, `again` binds anew).
 */
internal class FavoriteBinder(private val act: PageActivity, private val th: Theme) {
    var rooms: List<Room> = emptyList()
    private val scenes = HashMap<String, HomeRepo.Scene>()
    private val asked = HashSet<String>()

    /**
     * The scene behind favourite [id]: a chosen one (config `home.scenes`, whatever state its entity has: a switch used
     * as „Gute Nacht“), one [HomeRepo.scene] found, or an entity of a scene's kind; null for a device (or not known yet).
     */
    fun scene(id: String): HomeRepo.Scene? = scenes[id] ?: HomeRepo.chosenScene(act, id)
        ?: HomeRepo.state(id)?.takeIf { it.kind == DeviceKind.SCENE || it.kind == DeviceKind.SCRIPT }?.let { HomeRepo.Scene(id, HomeRepo.name(id)) }

    fun bind(tile: FavoriteTile, id: String, again: () -> Unit) {
        val s = HomeRepo.state(id)
        val room = rooms.firstOrNull { id in it.entityIds }
        val sc = scene(id)
        if (sc != null) {
            val n = sc.members.size
            val line = when (n) { 0 -> t("home.scene"); 1 -> t("home.scene_devices_one", n); else -> t("home.scene_devices", n) }
            tile.bind(R.drawable.ic_home_scene, inkAlpha(th, 0x14), false, sc.name, line, line, "", false, -1, scene = true)
            return
        }
        // No state and in no room: perhaps a scene (the home's or a chosen one); asked once.
        if (s == null && room == null && asked.add(id)) HomeRepo.scene(act, id) { f -> if (f != null) { scenes[id] = f; Bg.main.post(again) } }
        val kind = s?.kind ?: room?.kind(id) ?: DeviceKind.OTHER
        val level = s?.takeIf { it.available && HomeFeature.LEVEL in it.controls }?.level?.let { if (s.active || kind == DeviceKind.COVER) it else 0 } ?: -1
        val where = room?.name ?: t("home.whole_home")
        val line = listOfNotNull(where, detail(s)).joinToString(" · ")
        tile.bind(homeIcon(kind), discFill(th, s, 0x14), HomeBoard.isOn(s), HomeRepo.name(id), line, where, deviceValue(s), strongValue(s), level, scene = false)
    }

    /** No favourites yet: one tile that leads to the favourites page (every device and scene from there). */
    fun placeholder(tile: FavoriteTile) {
        val line = t("home.fav_choose_line")
        tile.bind(R.drawable.ic_home_star_outline, inkAlpha(th, 0x14), false, t("home.fav_choose"), line, line, "", false, -1, scene = false)
    }

    /** The state after the room: a light's colour, "Heizen", whether the blinds are open ("offen"). */
    private fun detail(s: EntityState?): String? {
        if (s == null || !s.available) return null
        return when (s.kind) {
            DeviceKind.COVER -> (if ((s.level ?: if (s.active) 100 else 0) > 0) t("home.state.open") else t("home.state.closed")).lowercase(I18n.locale)
            DeviceKind.LIGHT, DeviceKind.CLIMATE, DeviceKind.MEDIA -> s.detail?.takeIf { s.active }
            else -> null
        }
    }
}

/** „1 Szene“, „4 Szenen“. */
internal fun nScenes(n: Int) = if (n == 1) t("home.n_scenes_one", n) else t("home.n_scenes", n)

/** Einstellungen at "Dienste & Zugänge" (a page whose service has no plugin at all). */
internal fun openServices(act: PageActivity) = openSettings(act, "services")

/** Einstellungen with category [id] ([ch.pburkhalter.navitv.settings.SettingsModel.IDS]) open. */
internal fun openSettings(act: PageActivity, id: String) {
    act.navigate("settings")
    act.current?.showSection(id)
}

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

/**
 * „Favoriten bearbeiten“ (Zuhause's „Favoriten bearbeiten ›“, a full list's link): the favourites as on Zuhause (one
 * row of tiles at 350) with „Entfernen“ under each. OK picks a tile up (`primary`), the arrows move it (Left/Up one place
 * earlier, Right/Down one later), OK puts it down; the order is stored then, and when the view is left with one still
 * picked up. The ways to add one: „Alle Geräte“ and „Szenen“ (owner 2026-11-28: scenes are favourites too; there OK
 * opens a device's or a scene's page with „☆ Zu Favoriten“), under „Weitere hinzufügen“, or under the sentence while
 * there are none; with six, none.
 */
@SuppressLint("ViewConstructor")
class FavoritesPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("home.edit_title"), t("path", t("home.title"), t("home.favorites")))
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(310f), contentW * 0.6f, text = t("home.favorites"))
    private val count = text(textPaint(th.caption, th.muted, 400, android.graphics.Paint.Align.RIGHT), right, px(310f), px(400f))
    private val tileW = (contentW - (HomeFavorites.MAX - 1) * th.cardGap) / HomeFavorites.MAX
    private val tiles = List(HomeFavorites.MAX) { i ->
        item(FavoriteTile(context, th).apply { onClick = { pick(i) } }, m + i * (tileW + th.cardGap), px(350f), tileW, px(190f))
    }
    private val removes = List(HomeFavorites.MAX) { i ->
        val p = IconPill(context, th, t("home.remove"), R.drawable.ic_home_remove, th.caption, px(22f), px(18f), px(10f), px(22f), th.calm)
        val w = p.widthFor()
        item(p.apply { onClick = { remove(i) } }, m + i * (tileW + th.cardGap) + (tileW - w) / 2, px(564f), w, px(48f))
    }
    private val hint = text(textPaint(th.body, th.muted), m, px(690f), contentW)
    private val empty = text(textPaint(th.bodyLarge, th.muted), m, px(390f), contentW, text = t("home.edit_empty"))
    private val addTitle = text(textPaint(th.section, th.ink, 700), m, px(790f), contentW * 0.6f, text = t("home.fav_more"))
    private val allButton = TextButton(context, th, t("home.all"), primary = true)
    private val scenesButton = TextButton(context, th, t("home.scenes"), primary = false)
    private val binder = FavoriteBinder(act, th)
    private var list: List<String> = emptyList()
    /** The home has scenes to offer („Szenen“ shows then). */
    private var hasScenes = false
    private var picked = -1
    private var watch: AutoCloseable? = null

    init {
        item(allButton, m, px(440f), allButton.widthFor(), th.buttonHeight)
        item(scenesButton, m + allButton.widthFor() + px(20f), px(440f), scenesButton.widthFor(), th.buttonHeight)
        allButton.onClick = { showAllDevices(act) }
        scenesButton.onClick = { host.push(host.page(ScenesPage::class.java) { ScenesPage(host) }.also { it.bind(null) }) }
        // Carrying a tile: the arrows move it (and only it) until OK puts it down.
        tiles.forEachIndexed { i, tile -> keys(tile) { code -> picked == i && carry(code) } }
    }

    override val art: String? get() = th.pages["home"]

    override fun defaultFocus(): View? = if (list.isEmpty()) allButton else tiles[0]

    override fun onShown() {
        picked = -1
        list = HomeRepo.favorites(act)
        HomeRepo.rooms(act) { r -> if (r != null) { binder.rooms = r; bindTiles() } }
        HomeRepo.scenes(act, null) { s -> hasScenes = !s.isNullOrEmpty(); bindTiles() }
        bindTiles()
        watch?.close()
        watch = HomeRepo.watch(act, list) { s -> list.indexOf(s.id).takeIf { it >= 0 }?.let { i -> binder.bind(tiles[i], s.id) { bindTiles() } } }
    }

    override fun onHidden() {
        drop()
        watch?.close()
        watch = null
    }

    private fun bindTiles() {
        tiles.forEachIndexed { i, tile ->
            val id = list.getOrNull(i)
            val v = if (id == null) INVISIBLE else VISIBLE
            if (tile.visibility != v) tile.visibility = v
            if (removes[i].visibility != v) removes[i].visibility = v
            tile.picked = i == picked
            if (id != null) binder.bind(tile, id) { bindTiles() }
        }
        val none = list.isEmpty()
        val full = list.size >= HomeFavorites.MAX
        count.text = t("home.n_of_max", list.size, HomeFavorites.MAX)
        empty.visibility = if (none) VISIBLE else INVISIBLE
        addTitle.visibility = if (none || full) INVISIBLE else VISIBLE
        // The ways to add: under the sentence without favourites, under „Weitere hinzufügen“ with some, none with six.
        val y = px(if (none) 440f else 830f)
        move(allButton, m, y)
        move(scenesButton, m + allButton.widthFor() + px(20f), y)
        allButton.visibility = if (full) INVISIBLE else VISIBLE
        scenesButton.visibility = if (full || !hasScenes) INVISIBLE else VISIBLE
        hint.text = when {
            none -> ""
            picked >= 0 -> t("home.edit_moving", label(list[picked]))
            else -> t("home.edit_hint")
        }
    }

    private fun label(id: String) = binder.scene(id)?.name ?: HomeRepo.name(id)

    /** OK on a tile: picks it up, or puts the one carried down. */
    private fun pick(i: Int) {
        if (picked == i) { drop(); return }
        if (picked >= 0 || i >= list.size) return
        picked = i
        bindTiles()
    }

    /** An arrow while a tile is carried: it moves one place (and the focus with it); the row is not left. */
    private fun carry(code: Int): Boolean {
        val d = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> -1
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> 1
            else -> return false
        }
        val to = (picked + d).coerceIn(0, list.size - 1)
        if (to != picked) {
            list = HomeFavorites.move(list, picked, to)
            picked = to
            bindTiles()
            tiles[to].requestFocus()
        }
        return true
    }

    /** Puts the carried tile down and stores the order. */
    private fun drop() {
        if (picked < 0) return
        picked = -1
        HomeRepo.setFavorites(act, list)
        bindTiles()
    }

    private fun remove(i: Int) {
        drop()
        val id = list.getOrNull(i) ?: return
        list = HomeFavorites.remove(list, id)
        HomeRepo.setFavorites(act, list)
        bindTiles()
        // The focus stays in the row: "Entfernen" at the same place, else the last one, else "Alle Geräte".
        (if (list.isEmpty()) allButton else removes[minOf(i, list.size - 1)]).requestFocus()
    }
}

/** Zuhause's Alle Geräte (from the edit page without favourites, wherever it was opened). */
internal fun showAllDevices(act: PageActivity) {
    act.navigate("home")
    (act.current as? HomeScreen)?.showAllDevices()
}


/**
 * The scenes (30): picture cards in the grid of five like the design ([CoverGrid]), its tile art; OK opens the
 * scene's page.
 */
@SuppressLint("ViewConstructor")
class ScenesPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("home.scenes"), "")
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(310f), contentW, text = t("home.scenes_row"))
    private val covers: CoverGrid<MediaCard>
    private val grid: RecyclingGrid<MediaCard>
    private val status = StatusBlock(this, th)
    private var room: Room? = null
    private var scenes: List<HomeRepo.Scene> = emptyList()
    private var req = 0

    init {
        // render.py "grid": 200 px tall cards from y 350, rows 270 apart.
        covers = CoverGrid(this, th, px(350f), px(200f), px(70f), { MediaCard(context, th).also { c -> c.onClick = { open(c) } } }) { c, i -> bindCell(c, i) }
        grid = covers.grid
        addView(status, LayoutParams(-1, -1))
        status.visibility = GONE
    }

    override val art: String? get() = th.pages["home.scenes"] ?: "landscape"

    override val content: Recycling? get() = grid.takeIf { status.visibility != VISIBLE }

    override fun defaultFocus(): View? = when {
        status.visibility == VISIBLE -> status.primary
        else -> grid.cellFor(grid.focusIndex)?.takeIf { grid.ready() } ?: backItem
    }

    fun bind(r: Room?) {
        val same = r?.id == room?.id && scenes.isNotEmpty()
        room = r
        head.second.text = t("path", r?.name ?: t("home.title"), t("home.scenes"))
        val n = ++req
        if (!same) { scenes = emptyList(); grid.setCount(0, keepFocus = false) }
        status.visibility = GONE
        HomeRepo.scenes(act, r?.id) { all ->
            if (n != req) return@scenes
            // A room's scenes are its own where the home tells their rooms (the card on the room counts those).
            val s = if (all != null && r != null) HomeRepo.roomScenes(all, r.id) else all
            if (s == null || s.isEmpty()) {
                status.bind(if (s == null) t("error.hero") else t("home.no_scenes"), if (s == null) HomeRepo.lastError ?: t("status.unreachable_text") else "", "",
                    if (s == null) t("action.retry") else t("common.back"), { if (s == null) bind(room) else act.goBack() })
                status.visibility = VISIBLE
                grid.visibility = INVISIBLE
                rowTitle.visibility = INVISIBLE
                if (isShown) status.primary.requestFocus()
                return@scenes
            }
            scenes = s
            grid.visibility = VISIBLE
            rowTitle.visibility = VISIBLE
            grid.setCount(s.size, keepFocus = same)
            grid.rebind()
            if (isShown && unchosen()) grid.post { if (isShown) grid.focusCurrent() }
        }
    }

    private fun bindCell(c: MediaCard, i: Int) {
        val s = scenes.getOrNull(i)
        c.payload = s
        c.title = s?.name.orEmpty()
        c.progress = -1f
        c.loadPicture(th.tileArtUrl(i), covers.cellW.toInt(), covers.cellH.toInt()) { c.image = it }
    }

    private fun open(c: MediaCard) {
        val s = c.payload as? HomeRepo.Scene ?: return
        host.push(host.page(ScenePage::class.java) { ScenePage(host) }.also { it.bind(s, room) })
    }
}


/**
 * A scene (56, 69, 71, 73; render.py `split-list`): the info panel with its name, "Wohnzimmer · Szene", what it does and
 * "Szene aktivieren" (focused: one OK runs it), the devices it sets on the right (where the home tells them).
 */
@SuppressLint("ViewConstructor")
class ScenePage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading("", t("path", t("home.title"), t("home.scene")))
    private val panel = put(PanelSurface(context, th.panel, th.panelRadius), m, px(278f), px(570f), px(540f))
    private val hero = text(textPaint(th.displaySmall, th.ink, 700), m + px(36f), px(350f), px(498f))
    private val meta = text(textPaint(th.body, th.muted), m + px(36f), px(398f), px(498f))
    private val description = text(textPaint(th.body, th.ink), m + px(36f), px(453f), px(498f), maxLines = 2)
    private val action = TextButton(context, th, t("home.activate"), primary = true)
    private val listX = m + px(646f)
    private val rowsTitle = text(textPaint(th.section, th.ink, 700), listX, px(302f), right - listX, text = t("home.devices_short"))
    private val rows = List(5) { i -> item(ListRow(context, th).apply { isFocusable = false }, listX, px(332f + i * 100f), right - listX, px(82f)) }
    /** 08 for scenes: under "Szene aktivieren" (the panel is too narrow beside it), its line in two lines of the panel. */
    private val favorite = FavoriteControl(this, th, px(498f), hintLines = 2)
    private var scene: HomeRepo.Scene? = null
    private var room: Room? = null
    private var busy = false

    init {
        item(action, m + px(36f), px(520f), action.widthFor(), th.buttonHeight)
        action.onClick = { run() }
        favorite.place(m + px(36f), px(604f), m + px(36f))
    }

    /** Back from the edit page (a favourite removed there). */
    override fun onShown() = favorite.refresh()

    override val art: String? get() = roomArt(th, room?.name)

    override fun defaultFocus(): View = action

    fun bind(s: HomeRepo.Scene, r: Room?) {
        scene = s
        room = r
        busy = false
        head.first.text = s.name
        hero.text = s.name
        favorite.bind(s.id, s.name)
        meta.text = listOfNotNull(r?.name, t("home.scene")).joinToString(" · ")
        // Opened from all scenes (no room): the scene's own room where the home tells it ("Wohnzimmer · Szene", 69).
        if (r == null && s.roomId != null) HomeRepo.rooms(act) { list ->
            val own = list?.firstOrNull { it.id == s.roomId } ?: return@rooms
            if (scene !== s) return@rooms
            room = own
            meta.text = own.name + " · " + t("home.scene")
            host.artChanged(this)
        }
        description.text = if (s.confirm) t("home.scene_confirm_text") else t("home.scene_text")
        // What it sets, by the members' names (none for a script).
        HomeRepo.sceneDevices(act, s) { devices ->
            if (scene !== s) return@sceneDevices
            rowsTitle.visibility = if (devices.isEmpty()) INVISIBLE else VISIBLE
            rows.forEachIndexed { i, row -> row.title = devices.getOrNull(i).orEmpty(); row.visibility = if (i < devices.size) VISIBLE else INVISIBLE }
        }
    }

    private fun run() {
        val s = scene ?: return
        if (busy) return
        busy = true
        act.fairy.wake()
        HomeRepo.activate(act, s) { err ->
            busy = false
            if (err != null) { act.say(err, 5); return@activate }
            // Left meanwhile (Back, another page): the scene ran, no confirmation over whatever shows now.
            if (scene !== s || !isShown) return@activate
            val done = host.page(SceneDonePage::class.java) { SceneDonePage(host) }.also { it.bind(s, room) }
            (host as? StackScreen)?.replace(done) ?: host.push(done)
        }
    }
}

/**
 * The confirmation (57, 70, 72, 74; render.py `status`): "Szene aktiviert", "Filmabend · Wohnzimmer", Fertig (back to the
 * scenes) and "Geräte ansehen" (the room's devices), the devices it set as plain cards.
 */
@SuppressLint("ViewConstructor")
class SceneDonePage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading("", t("path", t("home.title"), t("home.scene")))
    private val status = StatusBlock(this, th)
    private var room: Room? = null

    init { addView(status, LayoutParams(-1, -1)) }

    override val art: String? get() = roomArt(th, room?.name)

    /** The confirmation belongs to its moment: leaving Zuhause (the Menu key) takes it off the stack. */
    override val transient: Boolean get() = true

    override fun defaultFocus(): View = status.primary

    @Suppress("DEPRECATION")
    fun bind(s: HomeRepo.Scene, r: Room?) {
        room = r
        head.first.text = s.name
        shown = s
        HomeRepo.sceneDevices(act, s) { devices ->
            if (shown !== s) return@sceneDevices
            status.bind(
                t("home.scene_activated"), listOfNotNull(s.name, r?.name).joinToString(" · "), t("home.scene_done_text"),
                t("home.done"), { act.goBack() },
                if (r != null) t("home.show_devices") else "", { showDevices() },
                if (devices.isEmpty()) "" else t("home.devices_short"), devices.map { it to {} },
            )
        }
    }

    private var shown: HomeRepo.Scene? = null

    /** Back to the room's devices (the page below the scenes), else the room's page anew. */
    private fun showDevices() {
        val r = room ?: return
        val stack = host as? StackScreen
        if (stack != null && stack.popTo(RoomPage::class.java)) return
        host.push(host.page(RoomPage::class.java) { RoomPage(host) }.also { it.bind(r) })
    }
}
