package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.view.View
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.core.Room
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.ui.kit.CoverGrid
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.stack.StackScreen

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
