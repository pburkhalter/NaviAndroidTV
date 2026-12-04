package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.graphics.Paint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.ProfilePreferences
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.ui.pages.LibraryView.Look
import ch.pburkhalter.navitv.ui.pages.LibraryView.Size
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint

/**
 * A library's titles (docs/design.md → Overview views; design renderings 01–05): all movies or series (21/22), a
 * genre's titles (55 …) and the person's list (Liste; empty: the status view 19), in four views — Breitbild (render.py's
 * 16:10 grid), Poster (2:3 with the title and a line under each), Liste (one row each) and Kompakt (posters only, the
 * focused title's facts above them, an A–Z bar while sorted by name) — each in three sizes. The toolbar on the title
 * line switches the view with one press; „⇅ Sortierung“ and „Filter“ open the „Darstellung“ panel (view, size, sort,
 * filters; every choice applies at once, Back closes it). Filme and Serien each keep theirs (config `watch.views.<key>`).
 * One [RecyclingGrid] for every view (another view makes its few cells anew, once); the items come page by page as the
 * grid needs them, with only the facts and the picture the view shows. Rows under the content's bottom line peek in
 * like the design's, the focus scrolls them up first.
 */
@SuppressLint("ViewConstructor")
class OverviewPage(host: StackHost) : StackPage(host), ViewPanel.Listener {
    private enum class Mode { ALL, GENRE, LIST }

    private val cfg = Config.get(act)
    private var mode = Mode.ALL
    private var kind = MediaKind.MOVIE
    private var genre: Genre? = null
    private var view = LibraryView()
    private var preferenceAccount: ProfilePreferences.Account? = null
    private val backItem = back()
    private val head = heading("", "")
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(310f), contentW)
    private val info = InfoLine(context, th)
    private val screenH = px(1080f)
    /** The view the grid's cells are made for (another one makes them anew). */
    private var cellsLook = view.look
    private var shape = LibraryView.shape(view.look, view.size, contentW, th.cardGap, th.scale)
    private val grid: RecyclingGrid<FocusItem>
    private val letters = LetterBar(context, th)
    // The toolbar (design 01): four view segments on one calm pill, the sort and the filter pill, right-aligned.
    private val segmentsBack = PanelSurface(context, th.calm, px(24f))
    private val segments: List<ToolPill>
    private val tips: List<BaselineText>
    private val sortPill = ToolPill(context, th, Glyphs.SORT, segment = false)
    private val filterPill = ToolPill(context, th, Glyphs.FILTER, segment = false)
    private val loading = LoadingBlock(this, th)
    private val status = StatusBlock(this, th)
    private val scrim = View(context)
    private var panel: ViewPanel? = null
    /** The pill that opened the panel (the focus returns there). */
    private var opener: View? = null
    private var items: Array<MediaItem?> = emptyArray()
    /** The request [items] belong to: a page of another list (sort, filters changed meanwhile) is never mixed in. */
    private var itemsReq = -1
    private var total = 0
    /** The titles without the filters (0: not asked, or no filter on). */
    private var allTotal = 0
    /** The library's age ratings for an age limit (asked when one is set; per kind). */
    private var ratings: List<String>? = null
    private val pending = HashSet<Int>()
    /** Page starts answered for the current request: asked once each (see the review's paging fix). */
    private val answered = HashSet<Int>()
    private var req = 0
    private val jump = Runnable { jump() }

    init {
        val pad = rimPad(th)
        grid = RecyclingGrid(context, shape.columns, shape.cellW, shape.cellH, shape.gapX, shape.pitch, { cell() }) { c, i -> bindCell(c, i) }
        put(grid, m - pad, shape.top - pad, shape.width + 2 * pad, screenH - shape.top + pad)
        // Below the content's bottom line rows only peek in (the focus never rests there).
        grid.peek = (screenH - px(CONTENT_BOTTOM) - pad).toInt()
        grid.onFocusIndex = { i -> focused(i) }
        put(info, m, px(300f) - px(40f), contentW - px(LibraryView.BAR_W + 24f), px(40f) + info.descent)
        item(letters, right - px(LibraryView.BAR_W), px(262f), px(LibraryView.BAR_W), px(782f))
        letters.onMove = { removeCallbacks(jump); postDelayed(jump, JUMP_MS) }
        letters.onClick = { grid.focusCurrent() }
        keys(letters) { code -> code == KeyEvent.KEYCODE_DPAD_LEFT && grid.focusCurrent() }
        put(segmentsBack, 0f, px(130f), px(64f) * Look.entries.size, px(48f))
        segments = Look.entries.map { l ->
            item(ToolPill(context, th, Glyphs.of(l), segment = true).apply { label = lookName(l); onClick = { onLook(l) } }, 0f, px(130f), px(64f), px(48f))
        }
        // The focused segment names its view under it (design 01: "Poster" at baseline 209).
        tips = segments.map { text(textPaint(th.caption, th.ink, 600, Paint.Align.CENTER), 0f, px(209f), px(160f)) }
        segments.forEachIndexed { i, s -> s.onFocusChangeListener = OnFocusChangeListener { _, has -> tips[i].text = if (has) s.label else "" } }
        item(sortPill, 0f, px(130f), px(120f), px(48f))
        item(filterPill, 0f, px(130f), px(120f), px(48f))
        sortPill.onClick = { openPanel(sortPill) }
        filterPill.onClick = { openPanel(filterPill) }
        for (v in segments + sortPill + filterPill) keys(v) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && down() }
        addView(loading, LayoutParams(-1, -1))
        addView(status, LayoutParams(-1, -1))
        scrim.setBackgroundColor(th.scrim)
        scrim.visibility = GONE
        addView(scrim, LayoutParams(-1, -1))
        loading.visibility = GONE
        status.visibility = GONE
        apply(view)
        cfg.onChange(act) {
            if (isShown) showPreferences()
        }
    }

    override val art: String? get() = th.pages[if (kind == MediaKind.SERIES) "watch.series" else "watch"]

    override val content: Recycling? get() = grid.takeIf { status.visibility != VISIBLE && grid.visibility == VISIBLE }

    override fun defaultFocus(): View? = when {
        status.visibility == VISIBLE -> status.primary
        grid.count > 0 && grid.ready() -> grid.cellFor(grid.focusIndex)
        else -> backItem
    }

    /** Down from the header's tools: the chosen view's segment. */
    override fun headerDown(): View = segments[view.look.ordinal]

    /**
     * Up from the grid's top row goes to the chosen view's segment, the page's own control (the geometry found the
     * header's tools or "‹ Zurück", whichever lay nearer; a list row spans the whole width). Zurück: the remote's Back,
     * or Up and Left from the header's tools.
     */
    override fun focusSearch(focused: View?, direction: Int): View? {
        val v = super.focusSearch(focused, direction)
        if (direction == FOCUS_UP && focused != null && focused.parent === grid && v != null && v.parent !== grid) return headerDown()
        return v
    }

    override fun onShown() {
        buildPanelAhead()
        showPreferences()
        ProfilePreferences.sync(act)
    }

    private fun showPreferences() {
        val saved = LibraryView.from(ProfilePreferences.view(cfg, preferenceAccount, key))
        if (saved != view) showChangedView(saved)
    }

    override fun onHidden() {
        removeCallbacks(jump)
        closePanel(focus = false)
    }

    override fun dismiss(): Boolean {
        val p = panel ?: return false
        if (p.visibility != VISIBLE) return false
        if (!p.back()) closePanel(focus = true)
        return true
    }

    // ---- what it shows ------------------------------------------------------------------------------------------

    fun showAll(k: MediaKind) {
        open(Mode.ALL, k, null)
        head.first.text = if (k == MediaKind.SERIES) t("all.series") else t("all.movies")
        rowTitle.text = if (k == MediaKind.SERIES) t("all.series_row") else t("all.movies_row")
        loadItems()
    }

    fun showGenre(k: MediaKind, g: Genre) {
        open(Mode.GENRE, k, g)
        head.first.text = g.name
        rowTitle.text = if (k == MediaKind.SERIES) t("genre.series_row", g.name) else t("genre.movies_row", g.name)
        loadItems()
    }

    fun showList(k: MediaKind) {
        open(Mode.LIST, k, null)
        head.first.text = t("list.title")
        rowTitle.text = t("list.row")
        loadItems()
    }

    /** The library's own look (Filme and Serien each keep theirs). */
    private val key: String get() = if (kind == MediaKind.SERIES) "series" else "movies"

    private fun open(md: Mode, k: MediaKind, g: Genre?) {
        if (k != kind) ratings = null
        mode = md
        kind = k
        genre = g
        closePanel(focus = false)
        preferenceAccount = ProfilePreferences.account(act)
        apply(LibraryView.from(ProfilePreferences.view(cfg, preferenceAccount, key)))
        req++
        items = emptyArray()
        itemsReq = -1
        total = 0
        pending.clear()
        answered.clear()
        grid.setCount(0, keepFocus = false)
        subtitle()
    }

    /** Shows [v]: the grid's shape, the toolbar, the panel. */
    private fun apply(v: LibraryView) {
        view = v
        val bar = barShown(v)
        val s = LibraryView.shape(v.look, v.size, contentW, th.cardGap, th.scale, bar)
        val remake = cellsLook != v.look
        cellsLook = v.look
        shape = s
        val pad = rimPad(th)
        val lp = grid.layoutParams as LayoutParams
        lp.leftMargin = (m - pad).toInt()
        lp.topMargin = (s.top - pad).toInt()
        lp.width = (s.width + 2 * pad).toInt()
        lp.height = (screenH - s.top + pad).toInt()
        grid.layoutParams = lp
        grid.reshape(s.columns, s.cellW, s.cellH, s.pitch, s.gapX, remake)
        info.visibility = if (v.look == Look.COMPACT) VISIBLE else GONE
        letters.visibility = if (bar) VISIBLE else GONE
        rowTitle.visibility = if (v.look == Look.WIDE && grid.visibility == VISIBLE) VISIBLE else INVISIBLE
        segments.forEachIndexed { i, sg -> sg.chosen = i == v.look.ordinal }
        sortPill.label = sortName(v.sort)
        sortPill.value = if (v.reversed) sortWay(v.sort, true) else ""
        val n = v.filterCount(mode == Mode.GENRE, mode == Mode.LIST)
        filterPill.label = t("view.filter")
        filterPill.value = when (n) {
            0 -> ""
            1 -> filterNames(v).first()
            else -> n.toString()
        }
        layoutToolbar()
        panel?.bind(v, kind, mode == Mode.GENRE, mode == Mode.LIST, s, filterNames(v))
        if (v.look == Look.COMPACT) showInfo(grid.focusIndex)
    }

    private fun barShown(v: LibraryView) = v.look == Look.COMPACT && v.sort == MediaSort.NAME

    /** Right-aligned on the content's edge at y 130: the segments, 16, the sort pill, 16, the filter pill. */
    private fun layoutToolbar() {
        val y = px(130f)
        val gap = px(16f)
        var x = right - filterPill.widthFor()
        resize(filterPill, filterPill.widthFor())
        move(filterPill, x, y)
        x -= gap + sortPill.widthFor()
        resize(sortPill, sortPill.widthFor())
        move(sortPill, x, y)
        val w = px(64f)
        x -= gap + w * segments.size
        place(segmentsBack, x, y)
        segments.forEachIndexed { i, s ->
            move(s, x + i * w, y)
            place(tips[i], x + i * w + w / 2 - tips[i].layoutParams.width / 2f, (tips[i].layoutParams as LayoutParams).topMargin.toFloat())
        }
    }

    /** Moves a plain view's top left to [x], [y]. */
    private fun place(v: View, x: Float, y: Float) {
        val lp = v.layoutParams as LayoutParams
        if (lp.leftMargin != x.toInt() || lp.topMargin != y.toInt()) { lp.leftMargin = x.toInt(); lp.topMargin = y.toInt(); v.layoutParams = lp }
    }

    /** "Serien · Alle · 22 Titel". */
    private fun subtitle() {
        val words = if (kind == MediaKind.SERIES) t("watch.tab.series") else t("watch.tab.movies")
        val tab = when (mode) {
            Mode.ALL -> t("tab.all")
            Mode.GENRE -> t("tab.genres")
            Mode.LIST -> t("tab.list")
        }
        val path = t("path", words, tab)
        head.second.text = when {
            itemsReq != req || total == 0 -> path
            filtered() && allTotal > 0 -> t("path", path, t("overview.n_of_m", total, allTotal))
            else -> t("path", path, if (total == 1) t("overview.title_one") else t("overview.titles", total))
        }
    }

    // ---- data ---------------------------------------------------------------------------------------------------

    private fun query(start: Int, limit: Int = PAGE, v: LibraryView = view) =
        v.query(kind, start, limit, genre = if (mode == Mode.GENRE) genre?.id else null, list = mode == Mode.LIST, ratings = ratings.orEmpty())

    /**
     * Asks the first page of the list. [keep]: the same list in another view (other facts and pictures): the items
     * shown stay as stand-ins until their pages come again; otherwise the grid keeps what it shows until the answer
     * (no loading view unless it takes more than 150 ms and nothing shows).
     */
    private fun loadItems(keep: Boolean = false) {
        val r = req
        // An age limit needs the library's ratings first (cached by the repository).
        if (view.ageMax >= 0 && ratings == null) {
            MediaRepo.ageRatings(act, kind) { rs -> if (r == req) { ratings = rs.orEmpty(); loadItems(keep) } }
            return
        }
        pending.clear()
        answered.clear()
        countAll(r)
        if (keep) itemsReq = r
        postDelayed({ if (r == req && itemsReq != r && grid.count == 0 && status.visibility != VISIBLE) showLoading() }, LOADING_MS)
        pending += 0
        MediaRepo.page(act, query(0)) { p ->
            if (r != req) return@page
            pending -= 0
            if (p == null) {
                if (itemsReq == r && grid.count > 0) return@page
                status.bind(t("error.hero"), t("watch.unreachable.text"), MediaRepo.lastError.orEmpty(), t("action.retry"), { reload() })
                showStatus()
                return@page
            }
            answered += 0
            if (itemsReq != r || p.total != items.size) items = arrayOfNulls(p.total)
            itemsReq = r
            p.items.forEachIndexed { i, it -> if (i < items.size) items[i] = it }
            total = p.total
            subtitle()
            panel?.counts(total, allTotal, filtered())
            if (p.total == 0) { showEmpty(); return@page }
            showGrid(keep)
        }
    }

    private fun reload() {
        req++
        loadItems()
    }

    /** With filters on: the titles without them, for „12 von 36 Titeln“ (one count, no items). */
    private fun countAll(r: Int) {
        allTotal = 0
        if (!filtered()) return
        MediaRepo.page(act, query(0, limit = 0, v = view.unfiltered())) { p ->
            if (r != req || p == null) return@page
            allTotal = p.total
            subtitle()
            panel?.counts(total, allTotal, true)
        }
    }

    /** The same list again after a title changed (a mark, „Merken“): the shown titles stay until their pages come. */
    private fun refresh() {
        req++
        loadItems(keep = true)
    }

    /** Loads the page around [i] (the grid scrolled there); each page once per request, a failed one again later. */
    private fun need(i: Int) {
        if (itemsReq != req) return
        val start = i / PAGE * PAGE
        if (start in answered || !pending.add(start)) return
        val r = req
        MediaRepo.page(act, query(start)) { p ->
            if (r != req) return@page
            pending -= start
            if (p == null) return@page
            answered += start
            var filled = false
            p.items.forEachIndexed { k, it -> val j = start + k; if (j < items.size && items[j] !== it) { items[j] = it; filled = true } }
            // Only new items bind again (a cached answer comes at once: no rebind without anything new).
            if (filled) { grid.rebind(); showInfo(grid.focusIndex) }
        }
    }

    private fun showLoading() {
        loading.bind(t("loading.hero"))
        rowTitle.visibility = INVISIBLE
        grid.visibility = INVISIBLE
        info.visibility = GONE
        status.visibility = GONE
        loading.visibility = VISIBLE
    }

    private fun showStatus() {
        rowTitle.visibility = INVISIBLE
        grid.visibility = INVISIBLE
        info.visibility = GONE
        letters.visibility = GONE
        loading.visibility = GONE
        status.visibility = VISIBLE
        // The view came up with the focus on "Zurück" while it loaded: the primary action takes it now.
        if (isShown && unchosen()) status.primary.requestFocus()
    }

    private fun showGrid(keep: Boolean) {
        loading.visibility = GONE
        status.visibility = GONE
        grid.visibility = VISIBLE
        rowTitle.visibility = if (view.look == Look.WIDE) VISIBLE else INVISIBLE
        info.visibility = if (view.look == Look.COMPACT) VISIBLE else GONE
        letters.visibility = if (barShown(view)) VISIBLE else GONE
        if (!keep || grid.count != items.size) grid.setCount(items.size, keepFocus = keep)
        grid.rebind()
        focused(grid.focusIndex)
        if (!keep && isShown) grid.post { if (isShown && unchosen()) grid.focusCurrent(0) }
    }

    /** Nothing: the list's own empty view (19), else "Keine Titel" with the way back (filters off). */
    private fun showEmpty() {
        val filtered = view.filterCount(mode == Mode.GENRE, mode == Mode.LIST) > 0
        if (mode == Mode.LIST && !filtered) {
            status.bind(t("list.empty"), t("list.empty_meta"), t("list.empty_text"), t("list.discover_movies"),
                { host.home("movies") }, t("list.discover_series"), { host.home("series") }, t("list.discover"),
                listOf(t("watch.tab.movies") to { host.home("movies") }, t("watch.tab.series") to { host.home("series") }))
        } else if (filtered) {
            status.bind(t("overview.none"), t("overview.none_meta"), t("overview.none_text"), t("overview.reset"),
                { change(view.unfiltered()) })
        } else {
            status.bind(t("overview.none"), "", "", t("action.retry"), { reload() })
        }
        grid.setCount(0, keepFocus = false)
        showStatus()
    }

    // ---- cells --------------------------------------------------------------------------------------------------

    /** A cell for the grid's view. */
    private fun cell(): FocusItem {
        val c: FocusItem = when (cellsLook) {
            Look.WIDE -> MediaCard(context, th)
            Look.POSTER -> PosterCard(context, th, compact = false)
            Look.LIST -> TitleRow(context, th)
            Look.COMPACT -> PosterCard(context, th, compact = true)
        }
        c.onClick = { (c.payload as? MediaItem)?.let { openItem(host, it) } }
        // A long OK: the title's options (owner 2026-11-29, D1); a change shows at once.
        c.onLongPress = { (c.payload as? MediaItem)?.let { showOptions(this, c, it) { refresh() } } }
        return c
    }

    private fun bindCell(c: FocusItem, i: Int) {
        val item = items.getOrNull(i)
        c.payload = item
        // Not there yet, or a stand-in from the view before: its page comes (once).
        if (item == null || i / PAGE * PAGE !in answered) need(i)
        val now = System.currentTimeMillis()
        when (c) {
            is MediaCard -> {
                c.title = item?.let { it.seriesName ?: it.title }.orEmpty()
                c.progress = if (item != null && LibraryView.started(item)) item.progress else -1f
                c.watched = item?.played == true
                picture(c, item, ImageKind.CARD, shape.cellW, shape.cellH) { c.image = it }
            }
            is PosterCard -> {
                c.bind(item, now)
                picture(c, item, ImageKind.POSTER, shape.cellW, shape.pictureH) { c.image = it }
            }
            is TitleRow -> {
                c.bind(item, now)
                val h = shape.cellH - px(10f)
                picture(c, item, ImageKind.CARD, h * 104f / 58f, h) { c.image = it }
            }
        }
    }

    /** [item]'s picture of [kind] decoded at [w] × [h] (the server scales it to the width). */
    private fun picture(c: FocusItem, item: MediaItem?, kind: ImageKind, w: Float, h: Float, set: (android.graphics.Bitmap?) -> Unit) =
        c.loadPicture(item?.image(kind, w.toInt()), w.toInt(), h.toInt(), set)

    /** The focus moved to [i]: the compact view's line, the A–Z bar's letter. */
    private fun focused(i: Int) {
        showInfo(i)
        if (letters.visibility == VISIBLE) items.getOrNull(i)?.let { letters.current = Letters.position(Letters.of(it.seriesName ?: it.title)) }
    }

    private fun showInfo(i: Int) {
        if (view.look == Look.COMPACT) info.show(items.getOrNull(i), System.currentTimeMillis())
    }

    /** Down from the toolbar: the grid's current title (or the status view's action). */
    private fun down(): Boolean = when {
        status.visibility == VISIBLE -> status.primary.requestFocus()
        grid.count > 0 -> grid.focusCurrent()
        else -> false
    }

    /**
     * The A–Z bar rested on a letter: the grid moves to its first title (one count of the titles before it), the
     * focus stays on the bar (Left or OK takes it there).
     */
    private fun jump() {
        val letter = Letters.ALL[letters.current]
        val bound = Letters.bound(letter, view.reversed) ?: return landAt(0)
        val r = req
        MediaRepo.page(act, query(0, limit = 1).copy(nameLessThan = bound)) { p ->
            if (r != req || p == null || total == 0) return@page
            landAt(Letters.index(p.total, total, view.reversed).coerceAtMost(total - 1))
        }
    }

    private fun landAt(i: Int) {
        grid.moveTo(i)
        showInfo(i)
    }

    // ---- the „Darstellung“ panel ----------------------------------------------------------------------------------

    /** The panel, built (hidden) on first need: ahead in an idle moment after the first show ([buildPanelAhead]), else now. */
    private fun panel(): ViewPanel = panel ?: ViewPanel(host, this).also { p ->
        panel = p
        put(p, px(1168f), px(112f), px(640f), px(932f))
        p.visibility = GONE
    }

    /**
     * The first opening is never built in the key's frame (about 17 rows and their texts): a moment after the overview
     * first shows (its entry and first pictures done), the panel is built hidden when the main thread is idle.
     */
    private fun buildPanelAhead() {
        if (panel != null) return
        postDelayed({
            if (panel == null && isShown) android.os.Looper.myQueue().addIdleHandler { if (panel == null && isShown) panel(); false }
        }, PANEL_AHEAD_MS)
    }

    private fun openPanel(from: View) {
        val p = panel()
        p.bind(view, kind, mode == Mode.GENRE, mode == Mode.LIST, shape, filterNames(view))
        p.counts(total, allTotal, filtered())
        opener = from
        scrim.visibility = VISIBLE
        p.visibility = VISIBLE
        p.focusAt(if (from === sortPill) ViewPanel.SORT else ViewPanel.FILTER)
    }

    private fun closePanel(focus: Boolean) {
        val p = panel ?: return
        if (p.visibility != VISIBLE) return
        p.close()
        p.visibility = GONE
        scrim.visibility = GONE
        if (focus && isShown) (opener ?: segments[view.look.ordinal]).requestFocus()
    }

    /** A new look: kept for the library, shown at once; the list asked again only when it is another one. */
    private fun change(v: LibraryView) {
        val old = view
        if (v == old) return
        val fields = buildSet {
            if (old.look != v.look) add("view")
            if (old.size != v.size) add("size")
        }
        ProfilePreferences.saveView(cfg, preferenceAccount, key, v.toJson(), fields)
        showChangedView(v)
    }

    private fun showChangedView(v: LibraryView) {
        val old = view
        apply(v)
        val sameList = old.copy(look = v.look, size = v.size) == v
        when {
            !sameList -> reload()
            // The same titles in another view: other facts and pictures, the shown ones stay until they come.
            old.look != v.look -> { req++; loadItems(keep = true) }
        }
    }

    override fun onLook(look: Look) = change(view.copy(look = look))

    override fun onSize(size: Size) = change(view.copy(size = size))

    /** The chosen sort again turns its order round. */
    override fun onSort(sort: MediaSort) =
        change(if (sort == view.sort) view.copy(reversed = !view.reversed) else view.copy(sort = sort, reversed = false))

    override fun onFilter(name: String) = change(when (name) {
        LibraryView.UNPLAYED -> view.copy(unplayed = !view.unplayed)
        LibraryView.FAVORITES -> view.copy(favorites = !view.favorites)
        LibraryView.UHD -> view.copy(uhd = !view.uhd)
        LibraryView.SUBTITLES -> view.copy(subtitles = !view.subtitles)
        else -> view.copy(resumable = !view.resumable)
    })

    override fun onAudio(code: String?) = change(view.copy(audio = code))

    override fun onAge(max: Int) = change(view.copy(ageMax = max))

    override fun onStudio(id: String?, name: String) = change(view.copy(studioId = id, studioName = if (id == null) "" else name))

    /** Every filter off; a genre's page keeps its genre, Liste its favourites (they are the page, not filters). */
    override fun onReset() = change(view.unfiltered())

    override fun onGenre(id: String?, name: String) = change(view.copy(genreId = id, genreName = if (id == null) "" else name))

    override fun onYear(year: Int) = change(view.copy(year = year))

    /** The names of the filters that are on (the toolbar names one). */
    private fun filterNames(v: LibraryView): List<String> = listOfNotNull(
        t("filter.unplayed").takeIf { v.unplayed },
        t("filter.favorites").takeIf { v.favorites && mode != Mode.LIST },
        t("filter.resumable").takeIf { v.resumable },
        v.genreName.takeIf { v.genreId != null && mode != Mode.GENRE },
        v.year.takeIf { it > 0 }?.toString(),
        t("filter.uhd").takeIf { v.uhd },
        t("filter.subtitles").takeIf { v.subtitles },
        v.audio?.let { ViewPanel.languageName(it) },
        v.ageMax.takeIf { it >= 0 }?.let { ViewPanel.ageName(it) },
        v.studioName.takeIf { v.studioId != null },
    )

    private fun filtered() = view.filterCount(mode == Mode.GENRE, mode == Mode.LIST) > 0

    companion object {
        private const val PAGE = 60
        private const val LOADING_MS = 150L
        /** The A–Z bar jumps when a letter rests this long (holding Up/Down asks nothing in between). */
        private const val JUMP_MS = 250L
        /** After the first show: the view's entry and first pictures come first, then the panel is built. */
        private const val PANEL_AHEAD_MS = 1000L

        fun lookName(l: Look): String = when (l) {
            Look.WIDE -> t("view.wide")
            Look.POSTER -> t("view.poster")
            Look.LIST -> t("view.list")
            Look.COMPACT -> t("view.compact")
        }

        fun sortName(s: MediaSort): String = when (s) {
            MediaSort.NAME -> t("sort.name")
            MediaSort.ADDED -> t("sort.added")
            MediaSort.RELEASED -> t("sort.released")
            MediaSort.RATING -> t("sort.rating")
            MediaSort.PLAYED -> t("sort.played")
        }

        /** Which way [s] runs ([reversed]: turned round): "A–Z", "Neueste zuerst" … */
        fun sortWay(s: MediaSort, reversed: Boolean): String = when (s) {
            MediaSort.NAME -> if (reversed) t("sort.za") else t("sort.az")
            MediaSort.RATING -> if (reversed) t("sort.worst") else t("sort.best")
            else -> if (reversed) t("sort.oldest") else t("sort.newest")
        }
    }
}
