package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.Console
import ch.pburkhalter.navitv.content.ConsoleOrder
import ch.pburkhalter.navitv.content.GamesRepo
import ch.pburkhalter.navitv.core.PlayedTitle
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.theme.Designs
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.dropPicturesUnder
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.GameCard
import ch.pburkhalter.navitv.ui.pages.StatusBlock
import ch.pburkhalter.navitv.ui.pages.openSettings
import ch.pburkhalter.navitv.ui.pages.startConsole
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.stack.StackScreen

/** Fokus's Spielen (docs/designs.md → Fokus → Spielen). */
internal fun focusPlay(act: PageActivity, th: Theme): Screen? = FocusPlayScreen(act, th)

/**
 * Spielen in Fokus: the consoles standing free on the colour field above the games played last on the chosen one.
 */
class FocusPlayScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "play"
    private val consoles = FocusConsolesPage(this)

    init { begin(consoles) }

    override fun prepare() = consoles.load(fresh = false)

    override fun warmPictures(done: () -> Unit) = consoles.warm(done)

    override fun onShow() {
        // Shown anew: the look chosen in Einstellungen meanwhile, the console used last first and chosen. Before the
        // stack's own show, which asks the page where the first focus goes (a carousel built anew: its stand-in).
        consoles.load(fresh = true)
        // The activity brings the focus back to where the page was left (Focus.LAST: opened again from Start, the
        // Menu key's navi:play, Back from a page above): a console or game that is no longer the chosen one, and taking
        // the focus it would choose it again. The first focus is the chosen console's ([defaultFocus], 2026-12-06).
        if (top === consoles) lastFocus = null
        super.onShow()
    }

    override fun showSection(section: String) { popToFirst() }
}

/**
 * The consoles without a card (owner 2026-12-06, mockups `spielen-frei` T1–T3, S4, U1/U2): each console's render stands
 * free on the colour field, the one used last first ([ConsoleOrder], the same rule as Vollbild's Spielen); config
 * `play.look` (Einstellungen → Quellen → Spielen) chooses how:
 * - **Karussell** (default): every console the same size on one line ([FocusPlayLogic.carousel]: two as a centred pair,
 *   three across, four and more running out at the right with dots), the console's NAME is its button and its state
 *   line under it ([ConsoleCell]); the others dimmed. Left/Right walk the consoles, OK puts the chosen one on the TV
 *   (wakes it, switches; [startConsole], the HDMI view), Down goes to its games, Up to the header.
 * - **Liste**: the consoles as a list at the left („Konsolen“, [ConsoleRow]), the chosen one large at the right
 *   ([ConsoleStand]); Up/Down walk the list and the large console follows, OK starts it, Down from the last row goes to
 *   the games, Up from the first to the header.
 *
 * Both: the colour field (after the focus rests) and „Zuletzt gespielt auf <Konsole>“ follow the chosen console. No
 * „Quellen“ and no switch buttons on the page (owner: „den Knopf für die Quelle brauchen wir gar nicht, denn das machen
 * wir über die Einstellungen“): the sources are set in Einstellungen → Quellen.
 */
@SuppressLint("ViewConstructor")
class FocusConsolesPage(host: StackHost) : StackPage(host) {
    private val pad = rimPad(th)
    private val rowTitle = text(textPaint(px(26f), th.ink, 500), m, px(RECENT_BASE), contentW)
    private val cardW = (contentW - 5 * px(32f)) / 6
    private val cardH = cardW * 9 / 16
    private val games: RecyclingRow<GameCard>
    private val status = StatusBlock(this, th)
    private var all = emptyList<Console>()
    /** The chosen console's index in [all]. */
    private var sel = 0
    private var titles = emptyList<PlayedTitle>()
    /** The look shown (config `play.look`), "" before the first. */
    private var look = ""

    // Karussell: built for the number of consoles (its cells' size depends on it).
    private var carousel: RecyclingRow<ConsoleCell>? = null
    private var shape: FocusPlayLogic.Carousel? = null
    private val dots = CarouselDots(context, th)

    // Liste: built when it is first shown.
    private var listLabel: BaselineText? = null
    private var list: RecyclingGrid<ConsoleRow>? = null
    private var stand: ConsoleStand? = null

    /** The colour field shown: the chosen console's art, once the focus rested on it ([ART_REST_MS]). */
    private var artShown: String? = null
    private var pendingArt: String? = null
    private val showArt = Runnable {
        artShown = pendingArt
        host.artChanged(this)
        for (j in listOf(sel + 1, sel - 1)) all.getOrNull(j)?.let { n -> artOf(n)?.let { act.warmBackground(it) } }
    }

    /**
     * Holds the focus while the consoles' cells are not laid out yet (a carousel built anew for another number of
     * consoles, the list's first showing): the chosen cell takes it over ([claimFocus]). Keys pressed meanwhile are
     * kept (owner 2026-12-06, 0205d0a: no key is lost while something loads): they walk the consoles, Down (the
     * carousel) goes to the games, Up to the header, OK starts the chosen console.
     */
    private val holder = View(context).apply { isFocusable = true; defaultFocusHighlightEnabled = false }

    init {
        val cellH = cardH + px(GameCard.CAPTION)
        games = RecyclingRow(context, cardW, cellH, px(32f), {
            GameCard(context, th, cardH).apply {
                onClick = ::startCurrent
                keys(this) { code -> code == KeyEvent.KEYCODE_DPAD_UP && focusConsoles() }
            }
        }) { c, i -> c.bind(titles.getOrNull(i), i == 0 && all.getOrNull(sel)?.playing != null) }
        put(games, m - pad, px(RECENT_TOP) - pad, contentW + 2 * pad, cellH + 2 * pad)
        put(dots, 0f, px(DOTS_Y) - px(12f), th.canvasW * th.scale, px(24f))
        put(holder, m, px(CONSOLES_TOP + 400f), 1f, 1f)
        keys(holder) { code ->
            // The list walks up and down, the carousel sideways.
            val isList = look == Config.PLAY_LIST
            when {
                code == KeyEvent.KEYCODE_DPAD_LEFT || isList && code == KeyEvent.KEYCODE_DPAD_UP -> { early(-1); true }
                code == KeyEvent.KEYCODE_DPAD_RIGHT || isList && code == KeyEvent.KEYCODE_DPAD_DOWN -> { early(1); true }
                code == KeyEvent.KEYCODE_DPAD_DOWN -> focusGames()
                code == KeyEvent.KEYCODE_DPAD_UP -> FocusHeader.lastPart(act.root)?.requestFocus() == true
                else -> false
            }
        }
        holder.setOnClickListener { startCurrent() }
        dots.visibility = GONE
        addView(status, LayoutParams(-1, -1))
        bind(GamesRepo.current(act), fresh = true)
    }

    override val art: String?
        get() = artShown ?: th.pages["play"]

    /** The consoles' current container: the carousel or the list. */
    private val consolesView: Recycling? get() = if (look == Config.PLAY_LIST) list else carousel

    override val content: Recycling? get() = consolesView.takeIf { status.visibility != VISIBLE }

    override fun defaultFocus(): View? {
        if (status.visibility == VISIBLE) return status.primary
        val c = consolesView ?: return null
        return c.cellFor(sel)?.takeIf { c.ready() } ?: holder
    }

    override fun headerDown(): View? = defaultFocus()

    /** The consoles again ([fresh]: the page is shown anew — the look may have changed, the one used last is chosen). */
    fun load(fresh: Boolean) {
        var first = fresh
        GamesRepo.consoles(act) { bind(it, first); first = false }
    }

    /** The pictures of the look shown first, decoded ahead (the prebuild waits for them). */
    fun warm(done: () -> Unit) {
        val urls = if (look == Config.PLAY_LIST) {
            all.getOrNull(sel)?.let { c ->
                (GamesRepo.shotUrl(act, c.id) ?: GamesRepo.wallUrl(act, c.id))?.let { listOf(Triple(it, px(STAND_W).toInt(), px(STAND_H).toInt())) }
            }.orEmpty()
        } else {
            val s = shape ?: return done()
            all.take(CAROUSEL_WARM).mapNotNull { c ->
                (GamesRepo.shotUrl(act, c.id) ?: GamesRepo.artUrl(act, c.id))?.let { Triple(it, px(s.cellW).toInt(), px(s.shotH).toInt()) }
            }
        }
        if (urls.isEmpty()) return done()
        var left = urls.size
        for ((url, w, h) in urls) Images.load(url, w, h, fit = true) { if (--left == 0) done() }
    }

    override fun reloadPictures() {
        super.reloadPictures()
        stand?.reload()
    }

    private fun bind(found: List<Console>, fresh: Boolean) {
        val keep = if (fresh) null else all.getOrNull(sel)?.id
        val had = consolesFocused()
        val ordered = ConsoleOrder.usedLastFirst(found, GamesRepo.lastStartedNow())
        val sameOrder = ordered.map { it.id } == all.map { it.id }
        all = ordered
        val lookChanged = showLook(Config.get(act).playLook)
        if (all.isEmpty()) {
            showViews(false)
            rowTitle.visibility = GONE
            games.visibility = GONE
            games.setCount(0, keepFocus = false)
            status.bind(t("play.none.title"), t("status.no_service"), t("play.none"), t("play.none.set_up"),
                { openSettings(act, "sources") }, t("play.none.hide"), { openSettings(act, "general") })
            status.visibility = VISIBLE
            artShown = null
            host.artChanged(this)
            return
        }
        status.visibility = GONE
        rowTitle.visibility = VISIBLE
        sel = keep?.let { id -> all.indexOfFirst { it.id == id } }?.takeIf { it >= 0 } ?: 0
        val shapeChanged = if (look == Config.PLAY_LIST) false else shapeCarousel()
        if (look == Config.PLAY_LIST) {
            list?.setCount(all.size, keepFocus = sameOrder)
            list?.moveTo(sel)
            list?.rebind()
            stand?.show(all[sel])
        } else {
            carousel?.setCount(all.size, keepFocus = sameOrder && !shapeChanged)
            carousel?.moveTo(sel)
            carousel?.rebind()
            dots.count = all.size
            dots.index = sel
        }
        showViews(true)
        showConsole(rest = false)
        // The focus was on a console that moved, or on the look that went, or nowhere: it goes to the chosen console.
        val f = act.root.findFocus()
        val lost = f == null || !f.isShown
        if (isShown && (lost || had && (!sameOrder || lookChanged || shapeChanged || fresh))) {
            val c = consolesView
            if (c != null && c.ready()) c.focusCurrent(sel) else { holder.requestFocus(); claimFocus(holder) }
        }
    }

    /** Whether a console (of either look) has the focus. */
    private fun consolesFocused(): Boolean = (carousel?.hasFocus() == true) || (list?.hasFocus() == true)

    /** The views of the look shown ([any]: there are consoles); the other look's are gone. */
    private fun showViews(any: Boolean) {
        val isList = look == Config.PLAY_LIST
        carousel?.visibility = if (any && !isList) VISIBLE else GONE
        dots.visibility = if (any && !isList && shape?.runsOut == true) VISIBLE else GONE
        for (v in listOfNotNull(listLabel, list, stand)) v.visibility = if (any && isList) VISIBLE else GONE
    }

    /** Takes the look [want] (its views built when first needed); true when it changed. */
    private fun showLook(want: String): Boolean {
        if (want == look) return false
        look = want
        if (want == Config.PLAY_LIST && list == null) buildList()
        return true
    }

    /**
     * Builds the carousel for [all]'s number of consoles when its shape changed (two, three, four and more differ);
     * true when it was built anew.
     */
    private fun shapeCarousel(): Boolean {
        val s = FocusPlayLogic.carousel(all.size, th.canvasW.toFloat(), th.margin / th.scale)
        if (s == shape && carousel != null) return false
        val old = carousel
        shape = s
        val cellW = px(s.cellW)
        val shotH = px(s.shotH)
        val cellH = shotH + px(ConsoleCell.BELOW)
        val row = RecyclingRow(context, cellW, cellH, px(s.gap), {
            ConsoleCell(context, th, cellW, shotH).also { cell ->
                cell.onClick = ::startCurrent
                keys(cell) { code ->
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_UP -> FocusHeader.lastPart(act.root)?.requestFocus() == true
                        KeyEvent.KEYCODE_DPAD_DOWN -> focusGames()
                        // The first console: nothing to its left (the geometry would reach the header's path).
                        KeyEvent.KEYCODE_DPAD_LEFT -> cell.console?.id == all.firstOrNull()?.id
                        else -> false
                    }
                }
            }
        }) { c, i -> c.bind(all.getOrNull(i), i == sel) }
        row.onFocusIndex = { i -> choose(i) }
        val left = px(s.left) - pad
        val width = if (s.runsOut) th.canvasW * th.scale - left
            else all.size.coerceAtLeast(1) * cellW + (all.size.coerceAtLeast(1) - 1) * px(s.gap) + 2 * pad + 1
        if (old != null) { dropPicturesUnder(old); removeView(old) }
        put(row, left, px(CONSOLES_TOP) - pad, width, cellH + 2 * pad)
        carousel = row
        return true
    }

    private fun buildList() {
        val labelPaint = textPaint(px(22f), th.muted).also { if (th.mode == Designs.LIGHT) consoleSecondary(th, it, chosen = false) }
        listLabel = text(labelPaint, m + px(26f), px(LIST_LABEL_BASE), px(LIST_W), text = t("focus.play.consoles"))
        val grid = RecyclingGrid(context, 1, px(LIST_W), px(LIST_ROW_H), 0f, px(LIST_PITCH), {
            ConsoleRow(context, th).also { r ->
                r.onClick = ::startCurrent
                keys(r) { code ->
                    val i = (r.payload as? Console)?.let { c -> all.indexOfFirst { it.id == c.id } } ?: -1
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_UP -> i == 0 && FocusHeader.lastPart(act.root)?.requestFocus() == true
                        KeyEvent.KEYCODE_DPAD_DOWN -> i == all.size - 1 && focusGames()
                        // Nothing beside the list: the large console is no control.
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                        else -> false
                    }
                }
            }
        }) { r, i -> r.bind(all.getOrNull(i), i == sel) }
        grid.onFocusIndex = { i -> choose(i) }
        put(grid, m - pad, px(LIST_TOP) - pad, px(LIST_W) + 2 * pad, LIST_ROWS * px(LIST_PITCH) - px(LIST_PITCH - LIST_ROW_H) + 2 * pad)
        list = grid
        stand = put(ConsoleStand(context, th), px(STAND_X), px(STAND_Y), px(STAND_W), px(STAND_H))
    }

    /** The focus walked to console [i]: it is the chosen one. */
    /** A walk on [holder] before the cells could take the focus: the neighbour is chosen, its cell takes the focus. */
    private fun early(by: Int) {
        val i = (sel + by).coerceIn(0, (all.size - 1).coerceAtLeast(0))
        if (look == Config.PLAY_LIST) list?.moveTo(i) else carousel?.moveTo(i)
        choose(i)
    }

    private fun choose(i: Int) {
        if (i == sel || i !in all.indices) return
        sel = i
        consolesView?.rebind()
        dots.index = i
        if (look == Config.PLAY_LIST) stand?.show(all[i])
        showConsole(rest = true)
    }

    /** Down from the consoles: the chosen console's games (none: the focus stays). */
    private fun focusGames(): Boolean {
        if (games.visibility == VISIBLE && games.count > 0) games.focusCurrent()
        return true
    }

    /** Up from the games: the chosen console. */
    private fun focusConsoles(): Boolean = consolesView?.focusCurrent(sel) == true

    /** The chosen console's games and its colour field ([rest]: after the focus rested, the neighbours' baked ahead). */
    private fun showConsole(rest: Boolean) {
        val console = all.getOrNull(sel) ?: return
        val played = (listOfNotNull(console.playing) + console.recent).distinctBy { it.id }
        val changed = played.map { it.id } != titles.map { it.id }
        titles = played
        games.setCount(titles.size, keepFocus = !changed)
        games.rebind()
        games.visibility = if (titles.isEmpty()) GONE else VISIBLE
        rowTitle.text = if (titles.isNotEmpty()) t("play.recent_on", console.name) else {
            val account = GamesRepo.account(console)
            when {
                account == null -> t("play.no_list_text", console.short)
                !account.ready -> t("play.no_account_text", console.short)
                console.error != null -> console.error.orEmpty()
                else -> t("play.no_games_text", console.short)
            }
        }
        pendingArt = artOf(console)
        removeCallbacks(showArt)
        if (pendingArt == artShown) return
        if (!rest || artShown == null) showArt.run() else postDelayed(showArt, ART_REST_MS)
    }

    private fun artOf(c: Console): String? = GamesRepo.artUrl(context, c.id)?.let { ThemeArt.artOf(th, it) }

    private fun startCurrent() {
        all.getOrNull(sel)?.let { startConsole(host, it) }
    }

    companion object {
        /** The carousel's top, its dots (four and more), the games' title and row (canvas px; mockups T1, S4). */
        private const val CONSOLES_TOP = 140f
        private const val DOTS_Y = 694f
        private const val RECENT_BASE = 826f
        private const val RECENT_TOP = 848f
        /** The list: its label, rows and how many show at once; the large console at the right (mockups U1/U2). */
        private const val LIST_LABEL_BASE = 251f
        private const val LIST_TOP = 273f
        private const val LIST_W = 560f
        private const val LIST_ROW_H = 96f
        private const val LIST_PITCH = 106f
        private const val LIST_ROWS = 4
        private const val STAND_X = 760f
        private const val STAND_Y = 130f
        private const val STAND_W = 1060f
        private const val STAND_H = 640f
        /** Consoles whose pictures the prebuild decodes ahead (the carousel shows three and a cut fourth). */
        private const val CAROUSEL_WARM = 4
        /** The focus rests this long on a console before the colour field follows (Fokus's Start and Apps). */
        private const val ART_REST_MS = 250L
    }
}
