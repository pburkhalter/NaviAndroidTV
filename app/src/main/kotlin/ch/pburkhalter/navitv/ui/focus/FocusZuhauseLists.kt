package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.graphics.Paint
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
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.Room
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.rowsHeight
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.FavoriteBinder
import ch.pburkhalter.navitv.ui.pages.deviceValue
import ch.pburkhalter.navitv.ui.pages.homeIcon
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import java.text.Collator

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
        put(grid, m - pad, px(200f) - pad, contentW + 2 * pad, rowsHeight(th, px(200f)))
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
            // Before the view shows (a cached answer) its opening places the first focus ([claimFocus]); a slow home's
            // answer only while the person has not moved the focus since ([unmoved]: not from the search they went to).
            val place = !isShown || unmoved()
            grid.setCount(scenes.size, keepFocus = !place)
            grid.rebind()
            if (place && isShown && scenes.isNotEmpty()) grid.post { if (isShown && unmoved()) grid.focusCurrent() }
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
