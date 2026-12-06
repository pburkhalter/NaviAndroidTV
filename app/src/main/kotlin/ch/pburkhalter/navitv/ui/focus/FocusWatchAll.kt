package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.content.both
import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.pages.LetterBar
import ch.pburkhalter.navitv.ui.pages.Letters
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.pages.LibraryView
import ch.pburkhalter.navitv.ui.pages.LibraryView.Look
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.pages.MediaText
import ch.pburkhalter.navitv.ui.pages.OverviewPage
import ch.pburkhalter.navitv.ui.pages.PosterCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.ScrollLayer
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.pages.TitleRow
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.pages.openDetails
import ch.pburkhalter.navitv.ui.pages.openItem
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.pages.showOptions
import ch.pburkhalter.navitv.ui.kit.textPaint

/**
 * Every title of a kind in Fokus (mockups `serien.png`, `filme_*.png`), path „Home · Filme“. Its default look is the
 * owner's reference: the library's genres as small labels, each with a row of posters (212 × 318, seven to a row,
 * pictures only; rows recycled, a genre asked when its row comes near). The header's view tool opens „Darstellung“
 * ([LooksPanel], owner 2026-12-06: pills for Poster · Breitbild · Liste · Kompakt, switches, choices with their list for
 * Sortierung, Genre and Jahr; the way, the filters Ungesehen, Angefangen, Favoriten; kept per library like Klar's,
 * config `watch.views.<key>`): any other look, sort or filter shows one
 * paged grid of every title in that look ([LibraryView]: its query and geometry), with the A–Z bar while sorted by name.
 * The colour field follows the focused title a moment after the focus rests.
 *
 * „Genres · Als Leiste“ in the panel (owner 2026-12-05, kept per library like the rest) puts the genres as a row of text
 * tabs under the header instead of the panel's „Genre“ row ([TabStrip]: „Alle“, then the library's genres, Anfragen's
 * tabs): OK on a tab shows that genre's titles (the same filter, one source of truth: the view's genre), „Alle“ the
 * overview as without it; the chosen tab keeps its line while the focus is below. Up from the content's first row goes
 * to the chosen tab, Up from the row to the header; everything under the row moves down by its height.
 *
 * The A–Z bar (sorted by name) can be switched off in the panel („A–Z-Leiste“, owner 2026-12-05; per library,
 * `watch.views.<key>.letters`): the cells keep their size and the grid's gaps widen until its last column ends on the
 * content's right edge ([LibraryView.fit], which also places a bar at the left once there is one).
 */
@SuppressLint("ViewConstructor")
internal class FocusAllPage(host: StackHost) : StackPage(host) {
    private val cfg = Config.get(act)
    private var kind: MediaKind? = null
    private var view = LibraryView()
    private var req = 0
    private var pending: MediaItem? = null
    private var selected: MediaItem? = null
    private val selectionTitle = text(textPaint(px(44f), th.ink, 650), m, px(181f), contentW - px(96f))
    private val selectionMeta = text(textPaint(px(24f), th.muted), m, px(220f), contentW - px(96f))
    private val settle = Runnable { pending?.let { setArt(it) } }
    private var menu: LooksPanel? = null
    /** Where the focus was when „Darstellung“ opened (the view tool, the empty page's button): it goes back there. */
    private var menuFrom: View? = null

    // ---- by genre ----
    private val list = object : ScrollLayer(context, px(CLIP), px(CONTENT_BOTTOM)) {
        override fun requestChildFocus(child: View?, focused: View?) {
            super.requestChildFocus(child, focused)
            val i = blocks.indexOfFirst { it.row === child }
            if (i >= 0) rowFocused(i)
            (focused as? FocusItem)?.let { c -> (c.payload as? MediaItem)?.let { follow(it) } }
        }
    }
    private val blocks = ArrayList<Block>()
    private val cellW = px(POSTER_W)
    private val cellH = px(POSTER_H)
    private val gap = (contentW - COLUMNS * cellW) / (COLUMNS - 1)

    // ---- one grid ----
    private var shape = LibraryView.shape(Look.WIDE, LibraryView.Size.MEDIUM, contentW, th.cardGap, th.scale)
    private var cellsLook = Look.WIDE
    private var items: Array<MediaItem?> = emptyArray()
    private var total = 0
    private val asked = HashSet<Int>()
    private val grid: RecyclingGrid<FocusItem>
    private val letters = LetterBar(context, th)
    private val jump = Runnable { jump() }
    private val empty = FixedLayer(context)
    private lateinit var emptyTitle: BaselineText
    private lateinit var emptyDetail: BaselineText
    private val resetFilters = FButton(context, th, t("focus.view.reset_filters"), centred = true)
    private val emptyLooks = FButton(context, th, t("focus.view.appearance") + "  ›", centred = true)
    /** Holds the focus while the first titles load (the header's tools would take it); the first poster takes it over. */
    private val holder = View(context).apply { isFocusable = true; defaultFocusHighlightEnabled = false }
    /** Right presses on [holder] while the titles loaded: the first focus lands that many titles on. */
    private var earlySteps = 0
    /** The genre row (its tabs made with the page) and the genres it shows after „Alle“. */
    private val genreRow = TabStrip(context, th, m, right)
    private var rowGenres: List<Genre> = emptyList()
    private val titleTop: Float
    private val metaTop: Float

    override val crumb: String get() = if (kind == MediaKind.SERIES) t("watch.tab.series") else t("watch.tab.movies")
    override var art: String? = null
        private set
    override val looks: (() -> Unit)? = { openLooks() }

    private inner class Block(val genre: Genre, val label: BaselineText, val row: RecyclingRow<MediaCard>) {
        var items: List<MediaItem> = emptyList()
        var asked = false
    }

    init {
        put(list, 0f, 0f, px(1920f), px(1080f) * 8)
        grid = RecyclingGrid(context, shape.columns, shape.cellW, shape.cellH, shape.gapX, shape.pitch, { cell() }) { c, i -> bindCell(c, i) }
        grid.onFocusIndex = { i ->
            items.getOrNull(i)?.let { follow(it) }
            if (letters.visibility == VISIBLE) items.getOrNull(i)?.let { letters.current = Letters.position(Letters.of(it.seriesName ?: it.title)) }
        }
        val pad = rimPad(th)
        put(grid, m - pad, px(TOP) - pad, contentW + 2 * pad, px(CONTENT_BOTTOM) - px(TOP) + pad)
        item(letters, right - px(LibraryView.BAR_W), px(TOP), px(LibraryView.BAR_W), px(CONTENT_BOTTOM - TOP))
        letters.onMove = { removeCallbacks(jump); postDelayed(jump, 400L) }
        letters.onClick = { grid.focusCurrent() }
        grid.visibility = GONE
        letters.visibility = GONE
        addView(empty, LayoutParams(-1, -1))
        emptyTitle = empty.text(textPaint(px(65f), th.ink, 650), m, px(395f), contentW)
        emptyDetail = empty.text(textPaint(px(28f), th.muted), m, px(451f), contentW)
        val h = px(64f)
        empty.item(resetFilters, m, px(485f), resetFilters.wantedWidth(h), h)
        empty.item(emptyLooks, m + resetFilters.wantedWidth(h) + px(12f), px(485f), emptyLooks.wantedWidth(h), h)
        resetFilters.onClick = { change(view.unfiltered()) }
        emptyLooks.onClick = { openLooks() }
        empty.visibility = GONE
        put(holder, m, px(TOP + LABEL_H), 1f, 1f)
        // While the first titles load the focus waits here, unseen: Left, Right, Down and OK are kept for them (the
        // geometry sent Right to the header's sections and Down nowhere); Right walks along the first titles once they
        // are there ([earlySteps]), Up still goes to the header.
        keys(holder) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { earlySteps++; true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { earlySteps = (earlySteps - 1).coerceAtLeast(0); true }
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> true
                else -> false
            }
        }
        put(genreRow, 0f, px(ROW_Y) - genreRow.pad, px(1920f), px(TabStrip.TAB_H) + 2 * genreRow.pad)
        genreRow.visibility = GONE
        genreRow.onChoose = { i -> chooseGenre(rowGenres.getOrNull(i - 1)) }
        genreRow.onUp = { FocusHeader.sectionPart(act.root)?.requestFocus() == true }
        genreRow.onDown = { (if (empty.visibility == VISIBLE) defaultFocus() else contentFocus())?.requestFocus() == true }
        titleTop = (selectionTitle.layoutParams as LayoutParams).topMargin.toFloat()
        metaTop = (selectionMeta.layoutParams as LayoutParams).topMargin.toFloat()
    }

    private val byGenre: Boolean get() = view.look == Look.POSTER && view.sort == MediaSort.NAME && !view.reversed &&
        view.filterCount(genrePage = false, listPage = false) == 0

    override val content: Recycling? get() = if (byGenre) blocks.firstOrNull()?.row else grid

    override fun defaultFocus(): View? =
        if (empty.visibility == VISIBLE) resetFilters.takeIf { it.visibility == VISIBLE } ?: emptyLooks
        else contentFocus() ?: holder

    private fun contentFocus(): View? =
        if (byGenre) blocks.firstOrNull()?.row?.let { it.cellFor(it.focusIndex) } else grid.cellFor(grid.focusIndex)

    override fun headerDown(): View? = if (view.genreRow) genreRow.current() else null

    /** Up from the content lands on the chosen genre, never on the tab that happens to lie above. */
    override fun focusSearch(focused: View?, direction: Int): View? {
        val v = super.focusSearch(focused, direction)
        if (direction != FOCUS_UP || v?.parent !== genreRow || focused?.parent === genreRow) return v
        return genreRow.current() ?: v
    }

    /** Shows every title of [k] in the look kept for its library; the same kind again keeps where it was. */
    fun show(k: MediaKind) {
        if (k == kind && (blocks.isNotEmpty() || grid.count > 0)) return
        // Another library has its own genres; its rows would also keep the other library's titles until they answer, and
        // the focused one would name them as the selection (the view shown again for the other library).
        if (k != kind) clearGenres()
        kind = k
        view = LibraryView.from(cfg.libraryView(key()))
        apply()
    }

    /** The API's look: kept for the library, applied at once. */
    fun setLook(look: Look) = change(view.copy(look = look))

    internal val sectionKey: String get() = if (kind == MediaKind.SERIES) "series" else "movies"

    private fun key() = sectionKey

    private fun change(v: LibraryView) {
        if (v == view) return
        val onlyLayout = v == view.copy(selectionInfo = v.selectionInfo, genreRow = v.genreRow)
        val onlyBar = v == view.copy(letters = v.letters)
        view = v
        cfg.setLibraryView(key(), v.toJson())
        when {
            onlyLayout -> layoutSelection()
            // The A–Z bar on or off: the same cells, other gaps (the titles stay).
            onlyBar -> if (!byGenre) reshape()
            else -> apply()
        }
    }

    /** A tab of the genre row: its titles ([g] null: „Alle“, the overview by genre). */
    private fun chooseGenre(g: Genre?) = change(view.copy(genreId = g?.id, genreName = g?.name.orEmpty()))

    private fun apply() {
        req++
        earlySteps = 0
        askedChanges = MediaRepo.changes
        if (empty.hasFocus()) holder.requestFocus()
        empty.visibility = GONE
        art = null
        pending = null
        selected = null
        removeCallbacks(settle)
        layoutSelection()
        if (view.genreRow) genreRow.choose(rowIndex())
        if (byGenre) {
            grid.visibility = GONE; letters.visibility = GONE; empty.visibility = GONE
            list.visibility = VISIBLE
            if (blocks.isEmpty()) loadGenres() else blocks.forEach { it.asked = false }.also { for (i in 0 until minOf(3, blocks.size)) ask(i) }
        } else {
            list.visibility = GONE
            grid.visibility = VISIBLE
            reshape()
            items = emptyArray(); total = 0; asked.clear()
            grid.setCount(0, keepFocus = false)
            need(0)
        }
    }

    /** [MediaRepo.changes] when the titles were asked (back from playback or a mark: ✓ and the bars again). */
    private var askedChanges = -1

    override fun onShown() { if (kind != null && askedChanges != MediaRepo.changes) refreshTitles() }
    override fun libraryChanged() = onShown()

    /**
     * The titles around the focus again, in place (the rows and the grid keep their cells and the focus): what played
     * meanwhile is near it. Farther ones are asked again when they come back into view only if they were never asked.
     */
    private fun refreshTitles() {
        askedChanges = MediaRepo.changes
        if (byGenre) {
            val at = blocks.indexOfFirst { it.row.hasFocus() }.coerceAtLeast(0)
            blocks.forEach { it.asked = false }
            for (i in at - 1..at + 2) ask(i)
        } else {
            val at = grid.focusIndex.coerceAtLeast(0)
            asked.remove(at / PAGE * PAGE)
            need(at)
        }
    }

    // ---- by genre ------------------------------------------------------------------------------------------------

    private fun loadGenres() {
        val k = kind ?: return
        val r = req
        clearGenres()
        MediaRepo.genres(act, k) { gs ->
            if (r != req || gs == null) return@genres
            build(gs)
            for (i in 0 until minOf(3, blocks.size)) ask(i)
            prefetchLooks()
            if (isShown) claimFocus(if (holder.isFocused) holder else null)
        }
    }

    private fun clearGenres() {
        for (b in blocks) { list.removeView(b.label); list.removeView(b.row) }
        blocks.clear()
        list.to(0, animate = false)
    }

    private fun build(genres: List<Genre>) {
        val pad = rimPad(th)
        val label = textPaint(px(21f), th.muted)
        genres.forEachIndexed { i, g ->
            val top = px(TOP + i * PITCH)
            val text = list.text(label, m, top + px(21f), contentW, text = g.name)
            lateinit var block: Block
            val row = RecyclingRow(context, cellW, cellH, gap, {
                MediaCard(context, th, MediaCard.PICTURE).also { c ->
                    c.radius = px(8f)
                    c.onClick = { (c.payload as? MediaItem)?.let { openDetails(host, it) } }
                    c.onLongPress = { (c.payload as? MediaItem)?.let { showOptions(this, c, it) { block.asked = false; ask(blocks.indexOf(block)) } } }
                }
            }) { c, j -> bindPoster(c, block.items.getOrNull(j)) }
            list.put(row, m - pad, top + px(LABEL_H) - pad, contentW + 2 * pad, cellH + 2 * pad)
            block = Block(g, text, row)
            blocks += block
        }
    }

    private fun bindPoster(c: MediaCard, item: MediaItem?) {
        c.payload = item
        c.title = item?.title.orEmpty()
        c.progress = item?.progress?.takeIf { it in 0.01f..0.95f } ?: -1f
        c.image = null
        c.loadPicture(item?.image(ImageKind.POSTER, cellW.toInt()), cellW.toInt(), cellH.toInt()) { c.image = it }
    }

    private fun ask(i: Int) {
        val b = blocks.getOrNull(i) ?: return
        val k = kind ?: return
        if (b.asked) return
        b.asked = true
        val r = req
        MediaRepo.page(act, MediaQuery(k, genre = b.genre.id, limit = ROW_LIMIT, image = ImageKind.POSTER, facts = LibraryView.facts(Look.COMPACT, k))) { p ->
            if (r != req) return@page
            b.items = p?.items.orEmpty()
            b.row.setCount(b.items.size)
            if (i == 0 && holder.isFocused && earlySteps > 0) b.row.moveTo(earlySteps)
            if (i == 0) earlySteps = 0
            b.row.rebind()  // cells already placed keep their old item otherwise
            b.label.visibility = if (b.items.isEmpty()) GONE else VISIBLE
            if (i == 0 && selected == null) b.items.firstOrNull()?.let { follow(it) }
        }
    }

    private fun rowFocused(i: Int) {
        list.to(px(i * PITCH).toInt(), animate = true)
        ask(i + 1)
        ask(i + 2)
    }

    // ---- one grid in the chosen look -------------------------------------------------------------------------------

    /** Where the A–Z bar stands now: only while sorted by name, and as the panel says. */
    private val barSide: LibraryView.BarSide get() = if (view.sort == MediaSort.NAME) view.letters else LibraryView.BarSide.OFF

    /**
     * The grid in the view's look beside the A–Z bar or without it ([LibraryView.fit]): the cells keep their size, the
     * gaps take the rest of the width; a change of the gaps alone moves the cells (none made anew).
     */
    private fun reshape() {
        val s = LibraryView.shape(view.look, view.size, contentW, th.cardGap, th.scale)
        shape = s
        val remake = cellsLook != view.look
        cellsLook = view.look
        val list = view.look == Look.LIST
        val cols = if (list) 1 else s.columns
        val side = barSide
        val fit = LibraryView.fit(side, cols, m, contentW, s.gapX, th.scale, list)
        val ch = if (list) s.cellH else fit.cellW * s.cellH / s.cellW
        val pitch = ch + (s.pitch - s.cellH)
        grid.reshape(cols, fit.cellW, ch, pitch, fit.gapX, remake)
        val pad = rimPad(th)
        val lp = grid.layoutParams as LayoutParams
        lp.leftMargin = (fit.x - pad).toInt()
        lp.width = (fit.width + 2 * pad).toInt()
        grid.layoutParams = lp
        barX = fit.barX
        letters.visibility = if (side.shown) VISIBLE else GONE
        placeBar()
    }

    /** Where [fit][LibraryView.fit] put the A–Z bar (its left edge). */
    private var barX = right - px(LibraryView.BAR_W)

    /**
     * The A–Z bar's place: at the right from the title details' top (today's), at the left beside the grid only, from
     * the grid's top, so the title details and the genre row keep the margin; both down to the content's bottom line.
     */
    private fun placeBar() {
        val row = if (view.genreRow) ROW_H else 0f
        val top = px(TOP + row) + if (barSide.atLeft && view.selectionInfo) px(SELECTION_H) else 0f
        val lp = letters.layoutParams as LayoutParams
        lp.leftMargin = (barX - letters.pad).toInt()
        lp.topMargin = (top - letters.pad).toInt()
        lp.height = (px(CONTENT_BOTTOM) - top + 2 * letters.pad).toInt()
        letters.layoutParams = lp
    }

    private fun cell(): FocusItem {
        val c: FocusItem = when (cellsLook) {
            Look.WIDE -> MediaCard(context, th).apply { radius = px(10f) }
            Look.POSTER -> PosterCard(context, th, compact = false)
            Look.LIST -> TitleRow(context, th)
            Look.COMPACT -> PosterCard(context, th, compact = true)
        }
        c.onClick = { (c.payload as? MediaItem)?.let { openItem(host, it) } }
        c.onLongPress = { (c.payload as? MediaItem)?.let { showOptions(this, c, it) { apply() } } }
        return c
    }

    private fun bindCell(c: FocusItem, i: Int) {
        val item = items.getOrNull(i)
        c.payload = item
        if (item == null) need(i)
        val now = System.currentTimeMillis()
        val w = grid.cellW
        val h = grid.cellH
        when (c) {
            is MediaCard -> {
                c.title = item?.let { it.seriesName ?: it.title }.orEmpty()
                c.progress = if (item != null && LibraryView.started(item)) item.progress else -1f
                c.watched = item?.played == true
                c.image = null
                c.loadPicture(item?.image(ImageKind.CARD, w.toInt()), w.toInt(), h.toInt()) { c.image = it }
            }
            is PosterCard -> {
                c.bind(item, now)
                c.image = null
                val ph = if (cellsLook == Look.POSTER) w * 1.5f else h
                c.loadPicture(item?.image(ImageKind.POSTER, w.toInt()), w.toInt(), ph.toInt()) { c.image = it }
            }
            is TitleRow -> {
                c.bind(item, now)
                c.image = null
                val ih = h - px(10f)
                c.loadPicture(item?.image(ImageKind.CARD, (ih * 104f / 58f).toInt()), (ih * 104f / 58f).toInt(), ih.toInt()) { c.image = it }
            }
        }
    }

    /** The page of titles that holds index [i] (once). */
    private fun need(i: Int) {
        val k = kind ?: return
        val start = i / PAGE * PAGE
        if (!asked.add(start)) return
        val r = req
        MediaRepo.page(act, view.query(k, start, PAGE)) { p ->
            if (r != req || p == null) return@page
            if (total != p.total || items.size != p.total) {
                total = p.total
                items = items.copyOf(p.total)
                grid.setCount(p.total, keepFocus = start > 0)
            }
            p.items.forEachIndexed { j, it -> if (start + j < items.size) items[start + j] = it }
            grid.rebind()
            empty.visibility = if (total == 0) VISIBLE else GONE
            val filtered = view != view.unfiltered()
            emptyTitle.text = t(if (k == MediaKind.MOVIE) "focus.view.no_films" else "focus.view.no_titles")
            emptyDetail.text = if (filtered) t("overview.none_meta") else ""
            resetFilters.visibility = if (filtered) VISIBLE else GONE
            empty.move(emptyLooks, if (resetFilters.visibility == VISIBLE) m + resetFilters.wantedWidth(px(64f)) + px(12f) else m, px(485f))
            letters.visibility = if (total > 0 && barSide.shown) VISIBLE else GONE
            if (total == 0 && isShown && menu == null && (holder.isFocused || grid.hasFocus())) {
                defaultFocus()?.requestFocus()
            }
            (grid.findFocus() as? FocusItem)?.let { c ->
                (c.payload as? MediaItem)?.let { follow(it) }
            }
            if (start == 0) {
                prefetchLooks()
                items.firstOrNull()?.let { if (selected == null) follow(it) }
                if (holder.isFocused && earlySteps > 0) grid.moveTo(earlySteps)
                earlySteps = 0
                if (isShown && grid.count > 0 && !grid.hasFocus() && menu == null) claimFocus(if (holder.isFocused) holder else null)
            }
        }
    }

    /** The A–Z bar rested on a letter: the grid moves to its first title (one count of the titles before it). */
    private fun jump() {
        val k = kind ?: return
        val letter = Letters.ALL[letters.current]
        val bound = Letters.bound(letter, view.reversed) ?: return grid.moveTo(0)
        val r = req
        MediaRepo.page(act, view.query(k, 0, 1).copy(nameLessThan = bound)) { p ->
            if (r != req || p == null || total == 0) return@page
            grid.moveTo(Letters.index(p.total, total, view.reversed).coerceAtMost(total - 1))
        }
    }

    // ---- „Darstellung“ ---------------------------------------------------------------------------------------------

    /**
     * „Darstellung“: the panel with the library's genres and years (asked side by side, and ahead once the first titles
     * came: [prefetchLooks]), so it opens at once rather than after two round trips.
     */
    private fun openLooks() {
        if (menu != null) return
        val k = kind ?: return
        both<List<Genre>, List<Int>>({ cb -> MediaRepo.genres(act, k, cb) }, { cb -> MediaRepo.years(act, k, cb) }) { gs, ys ->
            showLooks(gs.orEmpty(), ys.orEmpty())
        }
    }

    /** The panel's genres and years asked ahead (cached), after the titles: the view tool opens it without a wait. */
    private fun prefetchLooks() {
        val k = kind ?: return
        MediaRepo.genres(act, k) {}
        MediaRepo.years(act, k) {}
    }

    private fun showLooks(genres: List<Genre>, years: List<Int>) {
        if (menu != null || !isShown) return
        menuFrom = act.root.findFocus()
        val p = LooksPanel(context, th, PANEL_W)
        put(p, right - px(PANEL_W), px(LooksPanel.TOP), px(PANEL_W), 0f)
        p.onResize = { (p.layoutParams as LayoutParams).let { lp -> lp.height = p.wantedHeight.toInt(); p.layoutParams = lp } }
        menu = p
        dim(LooksPanel.DIM)
        val (lines, _) = lookLines(genres, years)
        p.show(lines)
        p.onResize()
    }

    /** The panel's lines for the view as it is now, and its „Genres“ line (the panel is made again when that changes). */
    private fun lookLines(genres: List<Genre>, years: List<Int>): Pair<List<LooksPanel.Line>, LooksPanel.Line> {
        val looks = listOf(Look.POSTER, Look.WIDE, Look.LIST, Look.COMPACT)
        val sorts = MediaSort.entries.filter { it != MediaSort.PLAYED || kind != null }
        val genreList = listOf<Genre?>(null) + genres
        val yearList = listOf(0) + years.sortedDescending()
        val genresWays = listOf(t("focus.view.genres_menu"), t("focus.view.genres_row"))
        // Im Menü · Als Leiste: the panel is made again, with or without its „Genre“ line.
        lateinit var genresLine: LooksPanel.Line
        genresLine = LooksPanel.Line.Choice(t("focus.view.genres"), { genresWays }, { if (view.genreRow) 1 else 0 }) { i ->
            change(view.copy(genreRow = i == 1))
            post { menu?.let { m -> val (l, g) = lookLines(genres, years); m.show(l, g); m.onResize() } }
        }
        // Filter first, then Darstellung with the genres' way, Zurücksetzen last (owner 2026-12-06).
        val lines = listOfNotNull(
            LooksPanel.Line.Label(t("view.filter")),
            LooksPanel.Line.Toggle(t("filter.unplayed"), { view.unplayed }) { on -> change(view.copy(unplayed = on)) },
            LooksPanel.Line.Toggle(t("filter.resumable"), { view.resumable }) { on -> change(view.copy(resumable = on)) },
            LooksPanel.Line.Toggle(t("filter.favorites"), { view.favorites }) { on -> change(view.copy(favorites = on)) },
            if (view.genreRow) null else LooksPanel.Line.Choice(t("filter.genre_title"), { genreList.map { it?.name ?: t("filter.any") } },
                { genreList.indexOfFirst { it?.id == view.genreId }.coerceAtLeast(0) }, list = true) { i ->
                val g = genreList[i]
                change(view.copy(genreId = g?.id, genreName = g?.name.orEmpty()))
            },
            LooksPanel.Line.Choice(t("filter.year_title"), { yearList.map { if (it > 0) it.toString() else t("filter.any") } },
                { yearList.indexOf(view.year).coerceAtLeast(0) }, list = true) { i -> change(view.copy(year = yearList[i])) },
            LooksPanel.Line.Separator,
            LooksPanel.Line.Label(t("view.panel")),
            LooksPanel.Line.Segments(listOf(t("view.poster"), t("view.wide"), t("view.list"), t("view.compact")),
                chosen = { looks.indexOf(view.look) }) { i -> change(view.copy(look = looks[i])) },
            LooksPanel.Line.Toggle(t("focus.view.selection_info"), { view.selectionInfo }) { on -> change(view.copy(selectionInfo = on)) },
            LooksPanel.Line.Choice(t("view.sort"), { sorts.map { OverviewPage.sortName(it) } }, { sorts.indexOf(view.sort) }, list = true) { i ->
                change(view.copy(sort = sorts[i]))
            },
            LooksPanel.Line.Choice(t("focus.view.way"), { listOf(OverviewPage.sortWay(view.sort, false), OverviewPage.sortWay(view.sort, true)) },
                { if (view.reversed) 1 else 0 }) { i -> change(view.copy(reversed = i == 1)) },
            LooksPanel.Line.Toggle(t("focus.view.letters"), { view.letters.shown }) { on ->
                change(view.copy(letters = if (on) LibraryView.BarSide.RIGHT else LibraryView.BarSide.OFF))
            },
            genresLine,
            LooksPanel.Line.Separator,
            LooksPanel.Line.Action(t("focus.view.reset")) { change(view.unfiltered().copy(look = Look.POSTER, sort = MediaSort.NAME, reversed = false)) },
        )
        return lines to genresLine
    }

    private fun closeLooks(focus: Boolean = true) {
        val m = menu ?: return
        menu = null
        dim(1f)
        if (!focus) m.findFocus()?.clearFocus()
        removeView(m)
        if (focus) (menuFrom?.takeIf { it.isAttachedToWindow && it.isShown } ?: defaultFocus())?.requestFocus()
        menuFrom = null
    }

    /** The titles under „Darstellung“ ([LooksPanel.DIM] while it is open). */
    private fun dim(a: Float) { for (v in listOf(list, grid, letters, genreRow, selectionTitle, selectionMeta)) v.alpha = a }

    override fun dismiss(): Boolean {
        val m = menu ?: return false
        if (!m.back()) closeLooks()
        return true
    }

    // ---- the colour field ------------------------------------------------------------------------------------------

    private fun layoutSelection() {
        val row = if (view.genreRow) ROW_H else 0f
        val offset = row + if (view.selectionInfo) SELECTION_H else 0f
        selectionTitle.visibility = if (view.selectionInfo) VISIBLE else GONE
        selectionMeta.visibility = selectionTitle.visibility
        moveY(selectionTitle, titleTop + px(row))
        moveY(selectionMeta, metaTop + px(row))
        moveY(list, px(offset))
        list.clipBottom = px(CONTENT_BOTTOM - offset)
        val top = px(TOP + offset)
        val pad = rimPad(th)
        val lp = grid.layoutParams as LayoutParams
        lp.topMargin = (top - pad).toInt()
        lp.height = (px(CONTENT_BOTTOM) - top + pad).toInt()
        grid.layoutParams = lp
        placeBar()
        moveY(holder, top + px(LABEL_H))
        showGenreRow()
        bindSelection(selected)
    }

    // ---- the genre row ---------------------------------------------------------------------------------------------

    /** Shows the row (its labels once the library's genres are known) or hides it; the focus in it goes below. */
    private fun showGenreRow() {
        if (!view.genreRow) {
            if (genreRow.hasFocus()) defaultFocus()?.requestFocus()
            genreRow.visibility = GONE
            return
        }
        genreRow.visibility = VISIBLE
        val k = kind ?: return
        val r = req
        MediaRepo.genres(act, k) { gs ->
            if (r != req || gs == null || !view.genreRow) return@genres
            if (gs != rowGenres || genreRow.chosen < 0) {
                rowGenres = gs
                genreRow.bind(listOf(t("tab.all")) + gs.map { it.name }, rowIndex())
            }
        }
    }

    /** The view's genre in the row: 0 „Alle“, else its tab (a genre the library no longer has: „Alle“'s place, -1). */
    private fun rowIndex(): Int {
        val id = view.genreId ?: return 0
        return rowGenres.indexOfFirst { it.id == id }.let { if (it < 0) -1 else it + 1 }
    }

    private fun bindSelection(item: MediaItem?) {
        selectionTitle.text = item?.title.orEmpty()
        selectionMeta.text = item?.let { MediaText.join(MediaText.posterLine(it), it.genres.firstOrNull().orEmpty(), MediaText.age(it.ageRating)) }.orEmpty()
    }

    private fun follow(item: MediaItem) {
        if (selected !== item) {
            selected = item
            bindSelection(item)
        }
        pending = item
        removeCallbacks(settle)
        postDelayed(settle, ART_DELAY_MS)
    }

    private fun setArt(item: MediaItem) {
        val a = ThemeArt.artOf(th, item.image(ImageKind.BACKDROP, 1280) ?: item.image(ImageKind.POSTER, 640))
        if (a == art) return
        art = a
        host.artChanged(this)
    }

    override fun onHidden() {
        removeCallbacks(settle)
        removeCallbacks(jump)
        menu?.let { removeView(it); menu = null; menuFrom = null; dim(1f) }
        super.onHidden()
    }

    companion object {
        private const val COLUMNS = 7
        private const val POSTER_W = 212f
        private const val POSTER_H = 318f
        private const val TOP = 150f
        private const val LABEL_H = 38f
        private const val PITCH = 392f
        private const val CLIP = 128f
        private const val ROW_LIMIT = 40
        private const val PAGE = 60
        private const val ART_DELAY_MS = 350L
        private const val PANEL_W = 520f
        /** The genre row's tabs (Anfragen's place) and what it moves the content down by. */
        private const val ROW_Y = 136f
        private const val ROW_H = 84f
        /** The title details' room above the content („Titeldetails oben“). */
        private const val SELECTION_H = 98f
    }
}
