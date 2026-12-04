package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.FocusFinder
import android.view.KeyEvent
import android.view.View
import android.view.ViewOutlineProvider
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

/**
 * The „Darstellung“ panel (design 05, draft f1): an opaque panel on the right, inside the margins under the header, over
 * a light scrim, in two pages. The view page (from „⇅ Sortierung“): Ansicht (the four views), Grösse (Gross · Mittel ·
 * Klein, "7 Poster pro Reihe"), Sortierung (the chosen one with its direction and ✓; again turns it round) and the row
 * „Filter  Ungesehen, 4K ⌄“. The filter page (from „Filter“): the row „Ansicht · Poster, Mittel, Name A–Z ⌃“, Filter
 * (Ungesehen, Favoriten, Angefangen), Bild, Ton und Untertitel (4K, Untertitel vorhanden), Eingrenzen (Tonsprache,
 * Altersfreigabe „bis 12“, Studio / Sender, Genre, Jahr: each opens a list in the panel) and „12 von 36 Titeln“ with
 * „Zurücksetzen“. Every choice applies at once ([Listener]); the focus stays inside; Back closes the list, then the panel.
 * No HDR chip: the library cannot filter by it (F1, measured 2026-11-29).
 */
@SuppressLint("ViewConstructor")
class ViewPanel(private val host: StackHost, private val listener: Listener) : FixedLayer(host.main) {
    interface Listener {
        fun onLook(look: Look)
        fun onSize(size: Size)
        fun onSort(sort: MediaSort)
        /** [name]: [LibraryView.UNPLAYED], [LibraryView.FAVORITES], [LibraryView.RESUMABLE], [LibraryView.UHD] or [LibraryView.SUBTITLES] turned on or off. */
        fun onFilter(name: String)
        /** [id] null: any genre. */
        fun onGenre(id: String?, name: String)
        /** 0: any year. */
        fun onYear(year: Int)
        /** A sound language ([LibraryView.AUDIO]); null: any. */
        fun onAudio(code: String?)
        /** Rated for this age or younger; -1: any. */
        fun onAge(max: Int)
        /** [id] null: any studio. */
        fun onStudio(id: String?, name: String)
        /** „Zurücksetzen“: every filter off. */
        fun onReset()
    }

    private enum class Pick { AUDIO, AGE, STUDIO, GENRE, YEAR }

    private val th = host.th
    private fun px(v: Float) = th.px(v)
    private val pad = px(36f)
    private val iw = px(640f) - 2 * pad
    private val main = FixedLayer(context)
    private val filters = FixedLayer(context)
    private val pick = FixedLayer(context)
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f; color = th.focusFill }
    private val r = RectF()
    private val radius = th.panelRadius
    private val sub: BaselineText
    private val filterSub: BaselineText
    private val sizeNote: BaselineText
    private val tiles: List<PanelTile>
    private val sizes: List<ChoicePill>
    private val sorts: List<PanelRow>
    private val filterRow = PanelRow(context, th).apply { link = Glyphs.DOWN; label = t("view.filter") }
    private val viewRow = PanelRow(context, th).apply { link = Glyphs.UP }
    private val unplayed = Chip(context, th)
    private val favorites = Chip(context, th)
    private val resumable = Chip(context, th)
    private val uhd = Chip(context, th)
    private val subtitles = Chip(context, th)
    private val audioRow = PanelRow(context, th).apply { link = Glyphs.CHEVRON; label = t("filter.audio_title") }
    private val ageRow = PanelRow(context, th).apply { link = Glyphs.CHEVRON; label = t("filter.age_title") }
    private val studioRow = PanelRow(context, th).apply { link = Glyphs.CHEVRON }
    private val genreRow = PanelRow(context, th).apply { link = Glyphs.CHEVRON; label = t("filter.genre_title") }
    private val yearRow = PanelRow(context, th).apply { link = Glyphs.CHEVRON; label = t("filter.year_title") }
    private val count: BaselineText
    private val reset: ChoicePill
    private val pickTitle: BaselineText
    private val pickSub: BaselineText
    private val pickList: RecyclingGrid<PanelRow>
    private var view = LibraryView()
    private var kind = MediaKind.MOVIE
    private var genrePage = false
    private var listPage = false
    /** The list open in the panel and the row it came from; null: a page. */
    private var picking: Pick? = null
    private var pickFrom: View? = null
    /** The list's choices: an id (null: any) and its label. */
    private var choices: List<Pair<String?, String>> = emptyList()
    private var chosen = 0
    private var req = 0
    /** What the library offers for the rows (null: not asked yet); a row without choices is left out. */
    private var years: List<Int>? = null
    private var ratings: List<String>? = null
    private var studios: List<ch.pburkhalter.navitv.core.Studio>? = null

    init {
        setWillNotDraw(false)
        // The panel lifts off the page (design: a soft shadow 24 px below it): its outline casts it, drawn by HWUI.
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, radius)
        }
        elevation = px(24f)
        outlineAmbientShadowColor = th.ink
        outlineSpotShadowColor = th.ink
        isClickable = true
        visibility = GONE
        addView(main, LayoutParams(-1, -1))
        addView(filters, LayoutParams(-1, -1))
        addView(pick, LayoutParams(-1, -1))
        filters.visibility = GONE
        pick.visibility = GONE
        val title = textPaint(th.symbol, th.ink, 700)
        val head = textPaint(th.body, th.ink, 600)
        // The view page.
        main.text(title, pad, px(66f), iw, text = t("view.panel"))
        sub = main.text(textPaint(th.caption, th.muted), pad, px(102f), iw)
        main.text(head, pad, px(150f), iw, text = t("view.look"))
        val tw = (iw - 3 * px(12f)) / 4
        tiles = Look.entries.mapIndexed { j, l ->
            main.item(PanelTile(context, th, Glyphs.of(l), OverviewPage.lookName(l)).apply { onClick = { listener.onLook(l) } },
                pad + j * (tw + px(12f)), px(166f), tw, px(92f))
        }
        main.text(head, pad, px(306f), iw, text = t("view.size"))
        sizeNote = main.text(textPaint(th.caption, th.muted, 400, Paint.Align.RIGHT), pad + iw, px(306f), iw / 2)
        main.put(PanelSurface(context, th.calm, px(26f)), pad, px(322f), iw, px(52f))
        val sw = iw / 3
        sizes = Size.entries.mapIndexed { j, s ->
            main.item(ChoicePill(context, th, sizeName(s), th.primary, 0, px(22f)).apply { onClick = { listener.onSize(s) } }, pad + j * sw, px(322f), sw, px(52f))
        }
        main.text(head, pad, px(422f), iw, text = t("view.sort"))
        sorts = MediaSort.entries.mapIndexed { j, s ->
            main.item(PanelRow(context, th).apply { label = OverviewPage.sortName(s); onClick = { listener.onSort(s) } }, pad, px(438f) + j * px(58f), iw, px(50f))
        }
        main.item(filterRow, pad, px(766f), iw, px(52f))
        filterRow.onClick = { showPage(filters, unplayed) }
        // The filter page (f1).
        filters.text(title, pad, px(66f), iw, text = t("view.panel"))
        filterSub = filters.text(textPaint(th.caption, th.muted), pad, px(102f), iw)
        filters.item(viewRow, pad, px(126f), iw, px(48f))
        viewRow.onClick = { showPage(main, tiles[view.look.ordinal]) }
        filters.text(head, pad, px(222f), iw, text = t("view.filter"))
        filters.text(head, pad, px(330f), iw, text = t("filter.av"))
        filters.text(head, pad, px(438f), iw, text = t("filter.narrow"))
        unplayed.label = t("filter.unplayed")
        favorites.label = t("filter.favorites")
        resumable.label = t("filter.resumable")
        uhd.label = t("filter.uhd")
        subtitles.label = t("filter.subtitles")
        unplayed.onClick = { listener.onFilter(LibraryView.UNPLAYED) }
        favorites.onClick = { listener.onFilter(LibraryView.FAVORITES) }
        resumable.onClick = { listener.onFilter(LibraryView.RESUMABLE) }
        uhd.onClick = { listener.onFilter(LibraryView.UHD) }
        subtitles.onClick = { listener.onFilter(LibraryView.SUBTITLES) }
        for (c in listOf(unplayed, favorites, resumable)) filters.item(c, pad, px(238f), px(120f), px(48f))
        for (c in listOf(uhd, subtitles)) filters.item(c, pad, px(346f), px(120f), px(48f))
        for (row in listOf(audioRow, ageRow, studioRow, genreRow, yearRow)) filters.item(row, pad, px(454f), iw, px(52f))
        audioRow.onClick = { showPick(Pick.AUDIO, audioRow) }
        ageRow.onClick = { showPick(Pick.AGE, ageRow) }
        studioRow.onClick = { showPick(Pick.STUDIO, studioRow) }
        genreRow.onClick = { showPick(Pick.GENRE, genreRow) }
        yearRow.onClick = { showPick(Pick.YEAR, yearRow) }
        // The footer (f1): the count and „Zurücksetzen“ on one line, centred at 804.
        val countPaint = textPaint(th.bodyLarge, th.ink)
        count = filters.text(countPaint, pad, px(FOOTER) + countPaint.textSize * 0.36f, iw * 0.6f)
        reset = ChoicePill(context, th, t("filter.reset"), th.calm, th.calm, th.body)
        val rw = textPaint(th.body, th.ink, 600).measureText(reset.label) + px(64f)
        filters.item(reset, pad + iw - rw, px(FOOTER) - th.buttonHeight / 2, rw, th.buttonHeight)
        reset.chosen = true
        reset.onClick = { listener.onReset() }
        // The lists (rows like the sorts', the chosen one with ✓; whole rows down to the panel's padding).
        pickTitle = pick.text(title, pad, px(66f), iw)
        pickSub = pick.text(textPaint(th.caption, th.muted), pad, px(102f), iw)
        val rp = rimPad(th)
        pickList = RecyclingGrid(context, 1, iw, px(50f), 0f, px(58f), {
            PanelRow(context, th).also { row -> row.onClick = { (row.payload as? Int)?.let { picked(it) } } }
        }) { row, i ->
            row.payload = i
            row.label = choices.getOrNull(i)?.second.orEmpty()
            row.chosen = i == chosen
        }
        val rows = ((px(932f) - pad - px(140f) - px(50f)) / px(58f)).toInt() + 1
        pick.put(pickList, pad - rp, px(140f) - rp, iw + 2 * rp, (rows - 1) * px(58f) + px(50f) + 2 * rp)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        r.set(0f, 0f, w.toFloat(), h.toFloat())
        // The page's own light, lifted (design: #e1e4f1 → #c6cde1 from top left to bottom right).
        bg.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), th.sheetTop, th.sheetBottom, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRoundRect(r, radius, radius, bg)
        r.inset(0.5f, 0.5f)
        canvas.drawRoundRect(r, radius, radius, edge)
        r.inset(-0.5f, -0.5f)
    }

    /** The focus stays inside the panel (the page under it does not take it). */
    override fun focusSearch(focused: View?, direction: Int): View? =
        FocusFinder.getInstance().findNextFocus(this, focused, direction) ?: focused

    /**
     * Shows [v] for [k]'s titles ([genrePage]: a genre's own page, no genre filter; [listPage]: Liste, no favourites);
     * [on] the names of the filters that are on (the view page's „Filter“ row).
     */
    fun bind(v: LibraryView, k: MediaKind, genrePage: Boolean, listPage: Boolean, shape: LibraryView.Shape, on: List<String>) {
        if (k != kind) { years = null; ratings = null; studios = null }
        view = v
        kind = k
        this.genrePage = genrePage
        this.listPage = listPage
        sub.text = if (k == MediaKind.SERIES) t("view.applies_series") else t("view.applies_movies")
        filterSub.text = sub.text
        tiles.forEachIndexed { j, tile -> tile.chosen = j == v.look.ordinal }
        sizes.forEachIndexed { j, s -> s.chosen = j == v.size.ordinal }
        sizeNote.text = when (v.look) {
            Look.LIST -> t("view.rows", shape.wholeRows)
            Look.WIDE -> t("view.per_row_cards", shape.columns)
            else -> t("view.per_row_posters", shape.columns)
        }
        sorts.forEachIndexed { j, row ->
            row.chosen = j == v.sort.ordinal
            row.value = if (row.chosen) OverviewPage.sortWay(v.sort, v.reversed) else ""
        }
        filterRow.value = if (on.isEmpty()) t("filter.none") else on.joinToString(", ")
        val sort = if (v.sort == MediaSort.NAME) OverviewPage.sortName(v.sort) + " " + OverviewPage.sortWay(v.sort, v.reversed)
            else OverviewPage.sortName(v.sort) + if (v.reversed) " (" + OverviewPage.sortWay(v.sort, true) + ")" else ""
        viewRow.label = t("path", t("view.look"), listOf(OverviewPage.lookName(v.look), sizeName(v.size), sort).joinToString(", "))
        unplayed.on = v.unplayed
        favorites.on = v.favorites
        resumable.on = v.resumable
        uhd.on = v.uhd
        subtitles.on = v.subtitles
        favorites.visibility = if (listPage) GONE else VISIBLE
        audioRow.value = v.audio?.let { languageName(it) } ?: t("filter.any")
        ageRow.value = if (v.ageMax < 0) t("filter.any") else ageName(v.ageMax)
        studioRow.label = if (k == MediaKind.SERIES) t("filter.network_title") else t("filter.studio_title")
        studioRow.value = if (v.studioId == null) t("filter.any") else v.studioName
        genreRow.value = if (v.genreId == null) t("filter.any") else v.genreName
        yearRow.value = if (v.year > 0) v.year.toString() else t("filter.any")
        layoutChips()
        layoutRows()
        // The rows the library has choices for (asked once per kind; cached by the repository besides).
        if (years == null) MediaRepo.years(host.main, k) { ys -> if (kind == k) { years = ys.orEmpty(); layoutRows() } }
        if (ratings == null) MediaRepo.ageRatings(host.main, k) { rs -> if (kind == k) { ratings = rs.orEmpty(); layoutRows() } }
        if (studios == null) MediaRepo.studios(host.main, k) { ss -> if (kind == k) { studios = ss.orEmpty(); layoutRows() } }
    }

    /** „12 von 36 Titeln“ ([all] the titles without the filters; filters on), else „36 Titel“. */
    fun counts(shown: Int, all: Int, filtered: Boolean) {
        count.text = when {
            filtered && all > 0 -> t("overview.n_of_m", shown, all)
            shown == 1 -> t("overview.title_one")
            else -> t("overview.titles", shown)
        }
    }

    /** The chips one after the other from the left, 12 apart (f1: row 1 at 238, row 2 at 346). */
    private fun layoutChips() {
        for ((row, y) in listOf(listOf(unplayed, favorites, resumable) to 238f, listOf(uhd, subtitles) to 346f)) {
            var x = pad
            for (c in row) {
                if (c.visibility != VISIBLE) continue
                val w = c.widthFor()
                filters.resize(c, w)
                filters.move(c, x, px(y))
                x += w + px(12f)
            }
        }
    }

    /** Eingrenzen's rows from 454, 60 apart: those the library has choices for (or that are set). */
    private fun layoutRows() {
        val shown = listOf(
            audioRow to true,
            ageRow to (ratings == null || LibraryView.ages(ratings.orEmpty()).isNotEmpty() || view.ageMax >= 0),
            studioRow to (studios == null || studios.orEmpty().isNotEmpty() || view.studioId != null),
            genreRow to !genrePage,
            yearRow to (years == null || years.orEmpty().isNotEmpty() || view.year > 0),
        )
        var y = px(454f)
        for ((row, on) in shown) {
            row.visibility = if (on) VISIBLE else GONE
            if (!on) continue
            filters.move(row, pad, y)
            y += px(60f)
        }
    }

    /** Puts the focus on the chosen sort ([SORT], the view page) or the first filter ([FILTER], the filter page). */
    fun focusAt(section: Int) {
        closePick()
        if (section == SORT) showPage(main, sorts[view.sort.ordinal]) else showPage(filters, unplayed)
    }

    private fun showPage(page: FixedLayer, focus: View) {
        main.visibility = if (page === main) VISIBLE else GONE
        filters.visibility = if (page === filters) VISIBLE else GONE
        post { if (isShown) focus.requestFocus() }
    }

    /** Back: the list closes (true), else nothing here (false: the page closes the panel). */
    fun back(): Boolean {
        if (picking == null) return false
        val from = pickFrom
        closePick()
        from?.requestFocus()
        return true
    }

    /** The panel closes: its list too. */
    fun close() = closePick()

    private fun closePick() {
        if (picking == null) return
        picking = null
        req++
        pick.visibility = GONE
        filters.visibility = VISIBLE
    }

    /** Opens [what]'s list from [row]; the chosen choice takes the focus. */
    private fun showPick(what: Pick, row: PanelRow) {
        picking = what
        pickFrom = row
        pickTitle.text = row.label
        pickSub.text = sub.text
        val r = ++req
        fun show(list: List<Pair<String?, String>>, current: String?) {
            if (r != req) return
            choices = listOf<Pair<String?, String>>(null to t("filter.any")) + list
            chosen = if (current == null) 0 else 1 + list.indexOfFirst { it.first == current }.coerceAtLeast(-1)
            filters.visibility = GONE
            pick.visibility = VISIBLE
            pickList.setCount(choices.size, keepFocus = false)
            pickList.rebind()
            pickList.focusCurrent(chosen)
        }
        when (what) {
            Pick.AUDIO -> show(LibraryView.AUDIO.map { it to (languageName(it)) }, view.audio)
            Pick.AGE -> MediaRepo.ageRatings(host.main, kind) { rs ->
                show(LibraryView.ages(rs.orEmpty()).map { it.toString() to ageName(it) }, view.ageMax.takeIf { it >= 0 }?.toString())
            }
            Pick.STUDIO -> MediaRepo.studios(host.main, kind) { ss -> show(ss.orEmpty().map { it.id to it.name }, view.studioId) }
            Pick.GENRE -> MediaRepo.genres(host.main, kind) { list -> show(list.orEmpty().map { it.id to it.name }, view.genreId) }
            Pick.YEAR -> MediaRepo.years(host.main, kind) { ys ->
                show(ys.orEmpty().map { it.toString() to it.toString() }, view.year.takeIf { it > 0 }?.toString())
            }
        }
    }

    private fun picked(i: Int) {
        val what = picking ?: return
        val (id, label) = choices.getOrNull(i) ?: return
        when (what) {
            Pick.AUDIO -> listener.onAudio(id)
            Pick.AGE -> listener.onAge(id?.toIntOrNull() ?: -1)
            Pick.STUDIO -> listener.onStudio(id, label)
            Pick.GENRE -> listener.onGenre(id, label)
            Pick.YEAR -> listener.onYear(id?.toIntOrNull() ?: 0)
        }
        back()
    }

    override fun hasOverlappingRendering() = false

    companion object {
        const val SORT = 0
        const val FILTER = 1
        private const val FOOTER = 804f

        fun sizeName(s: Size): String = when (s) {
            Size.LARGE -> t("view.size_large")
            Size.MEDIUM -> t("view.size_medium")
            Size.SMALL -> t("view.size_small")
        }

        /** „Deutsch“ for "ger" (the box's language). */
        fun languageName(code: String): String = ch.pburkhalter.navitv.player.Langs.name(code, ch.pburkhalter.navitv.core.I18n.locale) ?: code

        /** „bis 12“; 0: „ohne Altersgrenze“. */
        fun ageName(age: Int): String = if (age == 0) t("filter.age_zero") else t("filter.age_upto", age)
    }
}
