package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.FocusFinder
import android.view.View
import android.view.ViewOutlineProvider
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.LibraryView.Look
import ch.pburkhalter.navitv.ui.pages.LibraryView.Size
import ch.pburkhalter.navitv.ui.stack.StackHost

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
