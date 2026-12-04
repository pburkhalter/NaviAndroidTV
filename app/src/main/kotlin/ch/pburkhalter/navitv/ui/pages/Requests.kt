package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.content.RequestsRepo
import ch.pburkhalter.navitv.core.Availability
import ch.pburkhalter.navitv.core.DiscoverList
import ch.pburkhalter.navitv.core.MediaIssue
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaRequest
import ch.pburkhalter.navitv.core.RequestState
import ch.pburkhalter.navitv.core.RequestTitle
import ch.pburkhalter.navitv.core.IssueKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme

/**
 * Requests' words (owner 2026-11-29, H2, drafts s1–s4): the state of a title as a chip, a request's and a problem's
 * lines. Shared by the pages and the search.
 */
object RequestText {
    /** A chip: its icon ([Glyphs]), its label, an action (light, „+ Anfragen ›“) or a state (dark). */
    class Chip(val icon: Int, val label: String, val action: Boolean)

    fun kind(k: MediaKind): String = t(if (k == MediaKind.SERIES) "search.kind.series" else "search.kind.movie")

    /** „Film · 2024“. */
    fun kindYear(r: RequestTitle): String = MediaText.join(kind(r.kind), if (r.year > 0) r.year.toString() else "")

    /** s2's chips: ✓ Verfügbar, ◐ Teilweise verfügbar, 🕓 Angefragt, ⤓ Wird geladen · 45 %, + Anfragen ›. */
    fun chip(r: RequestTitle): Chip = when (r.status) {
        Availability.AVAILABLE -> Chip(Glyphs.CHECK, t("requests.status.available"), false)
        Availability.PARTIAL -> Chip(Glyphs.HALF, t("requests.status.partial"), false)
        Availability.REQUESTED -> Chip(Glyphs.CLOCK, t("requests.status.requested"), false)
        Availability.PROCESSING -> if (r.progress >= 0f) Chip(Glyphs.DOWNLOAD, t("requests.status.loading", percent(r.progress)), false)
            else Chip(Glyphs.CLOCK, t("requests.status.requested"), false)
        Availability.BLOCKED -> Chip(Glyphs.REMOVE, t("requests.status.blocked"), false)
        Availability.UNKNOWN -> Chip(Glyphs.PLUS, t("requests.action.request"), true)
    }

    fun percent(p: Float): Int = (p.coerceIn(0f, 1f) * 100).toInt()

    /** „Staffel 2“, „Staffel 3 und 4“, „Staffeln 1, 2 und 3“; "" for none. */
    fun seasons(list: List<Int>): String = when (list.size) {
        0 -> ""
        1 -> t("requests.season", list[0])
        2 -> t("requests.seasons_two", list[0], list[1])
        else -> t("requests.seasons", list.dropLast(1).joinToString(", "), list.last())
    }

    /** „vor 5 Min.“, „vor 2 Std.“, „am 24. Nov.“. */
    fun moment(ms: Long, now: Long = System.currentTimeMillis()): String {
        val min = (now - ms) / 60_000L
        return when {
            ms <= 0L -> ""
            min < 1 -> t("requests.when.now")
            min < 60 -> t("requests.when.minutes", min)
            min < 24 * 60 -> t("requests.when.hours", min / 60)
            else -> t("requests.when.day", MediaText.day(ms))
        }
    }

    /** „heute“, „gestern“, „24. Nov.“ (Verfügbar seit …). */
    fun since(ms: Long, now: Long = System.currentTimeMillis()): String {
        val d = (now - ms) / 86_400_000L
        return when { d <= 0 -> t("time.today"); d == 1L -> t("time.yesterday"); else -> MediaText.day(ms) }
    }

    /** s3's left line: „Serie · Staffel 2 · angefragt am 24. Nov.“, „Film · 4K · angefragt vor 5 Min.“. */
    fun line(r: MediaRequest): String = MediaText.join(kind(r.title.kind), seasons(r.seasons), if (r.is4k) "4K" else "",
        moment(r.requestedAt).takeIf { it.isNotEmpty() }?.let { t("requests.asked", it) }.orEmpty())

    fun issueKind(k: IssueKind): String = when (k) {
        IssueKind.VIDEO -> t("requests.issue.video")
        IssueKind.AUDIO -> t("requests.issue.audio")
        IssueKind.SUBTITLES -> t("requests.issue.subtitles")
        IssueKind.OTHER -> t("requests.issue.other")
    }

    fun issueLine(i: MediaIssue): String = MediaText.join(t("requests.problem"),
        when { i.episode > 0 -> t("requests.issue.episode", i.season, i.episode); i.season > 0 -> t("requests.season", i.season); else -> "" },
        moment(i.createdAt).takeIf { it.isNotEmpty() }?.let { t("requests.reported", it) }.orEmpty())

    /** s3's right side of a request: its icon, the state, under it a hint (or the bar). */
    class State(val icon: Int, val text: String, val hint: String, val progress: Float = -1f, val link: Boolean = false)

    fun state(r: MediaRequest): State = when {
        r.state == RequestState.DECLINED -> State(Glyphs.REMOVE, t("requests.state.declined"), t("requests.state.declined_hint"))
        r.state == RequestState.FAILED -> State(Glyphs.WARN, t("requests.state.failed"), t("requests.state.failed_hint"))
        r.title.status == Availability.AVAILABLE || r.state == RequestState.COMPLETED && r.title.status != Availability.PARTIAL ->
            State(Glyphs.CHECK, if (r.availableAt > 0) t("requests.state.available_since", since(r.availableAt)) else t("requests.status.available"),
                t("requests.state.in_library"), link = r.title.libraryId != null)
        r.progress >= 0f -> State(Glyphs.DOWNLOAD, MediaText.join(t("requests.state.downloading", percent(r.progress)),
            if (r.minutesLeft > 0) t("requests.state.minutes_left", r.minutesLeft) else ""), "", r.progress)
        r.title.status == Availability.PARTIAL -> State(Glyphs.HALF, t("requests.status.partial"), t("requests.state.partial_hint"),
            link = r.title.libraryId != null)
        r.state == RequestState.PENDING -> State(Glyphs.CLOCK, t("requests.state.pending"), t("requests.state.pending_hint"))
        else -> State(Glyphs.SEARCH, t("requests.state.searching"), t("requests.state.searching_hint"))
    }

    fun issueState(i: MediaIssue): State = State(Glyphs.WARN, t("requests.state.reported"),
        MediaText.join(issueKind(i.kind), t(if (i.open) "requests.issue.open" else "requests.issue.resolved")))
}

/**
 * s2's chips outside a card (a search row's state, H2): dark with light text for a state, light with ink and › for
 * „+ Anfragen“; drawn right-aligned at a given x. Paints made once.
 */
internal class ChipPainter(private val th: Theme) {
    private val dark = fillPaint(th.panelDark)
    private val lightFill = fillPaint(th.primary)
    private val lightText = textPaint(th.px(18f), th.light, 600)
    private val inkText = textPaint(th.px(18f), th.ink, 600)
    private val lightIcon = Glyphs.paint(th.px(17f), th.light)
    private val inkIcon = Glyphs.paint(th.px(17f), th.ink)
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val fill = Path()

    /** Draws [c] ending at [right], centred on [cy]; returns its left edge. */
    fun draw(canvas: Canvas, right: Float, cy: Float, c: RequestText.Chip): Float {
        val text = if (c.action) inkText else lightText
        val h = th.px(34f)
        val tail = if (c.action) th.px(18f) else 0f
        val w = th.px(28f + 22f) + text.measureText(c.label) + tail
        val l = right - w
        canvas.drawRoundRect(l, cy - h / 2, right, cy + h / 2, h / 2, h / 2, if (c.action) lightFill else dark)
        path.rewind(); fill.rewind()
        val s = th.px(17f)
        Glyphs.add(path, c.icon, l + th.px(12f), cy - s / 2, s)
        Glyphs.addFill(fill, c.icon, l + th.px(12f), cy - s / 2, s)
        canvas.drawPath(path, if (c.action) inkIcon else lightIcon)
        solid.color = text.color
        if (!fill.isEmpty) canvas.drawPath(fill, solid)
        val base = cy + text.textSize * 0.36f
        val x = l + th.px(14f + 22f)
        canvas.drawText(c.label, x, base, text)
        if (c.action) canvas.drawText("›", x + text.measureText(c.label) + th.px(6f), base, text)
        return l
    }
}

/**
 * A row of Meine Anfragen (s3): the poster at the left, the title and its line, at the right the state with its icon
 * and under it a hint or the download's bar (with the time left); focused the light fill with the rim.
 */
@SuppressLint("ViewConstructor")
class RequestRow(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    var title = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var line = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var state: RequestText.State? = null
        set(v) { field = v; shapeIcon(); invalidate() }
    var image: Bitmap? = null
        set(v) { if (v === field) return; field = v; invalidate() }
    private val idle = fillPaint(th.rowFill)
    private val focus = fillPaint(th.focusFill)
    private val titleFit = Fitted(textPaint(th.bodyLarge, th.ink, 700))
    private val lineFit = Fitted(textPaint(th.caption, th.muted))
    private val stateText = textPaint(th.body, th.ink, 600, Paint.Align.RIGHT)
    private val hintText = textPaint(th.caption, th.muted, 400, Paint.Align.RIGHT)
    private val stroke = Glyphs.paint(th.px(24f), th.ink)
    private val solid = fillPaint(th.ink)
    private val icon = Path()
    private val iconFill = Path()
    private val track = fillPaint(th.track)
    private val bar = fillPaint(th.ink)
    private val round = RoundImage()
    private val placeholder = fillPaint(th.thumb)
    private val pic = RectF()

    init {
        radius = th.rowRadius
        fairyX = 0.985f; fairyY = 0.06f; fairyScale = 0.4f
    }

    override fun sized() = shapeIcon()

    private fun shapeIcon() {
        icon.rewind(); iconFill.rewind()
        val s = state ?: return
        if (width == 0) return
        val sz = th.px(24f)
        val textW = stateText.measureText(s.text) + if (s.link) th.px(34f) else 0f
        val x = box.right - th.px(28f) - textW - th.px(12f) - sz
        val y = box.top + th.px(34f) - sz * 0.72f
        Glyphs.add(icon, s.icon, x, y, sz)
        Glyphs.addFill(iconFill, s.icon, x, y, sz)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, if (focused) focus else idle)
        // s3: the poster 4 px in, 2:3; the texts 26 after it; the state's baseline 34 and the hint's 63 from the top.
        val i = th.px(4f)
        val ph = r.height() - 2 * i
        pic.set(r.left + i, r.top + i, r.left + i + ph * 2 / 3, r.bottom - i)
        round.drawOr(canvas, image, pic, th.thumbRadius, placeholder)
        val x = pic.right + th.px(26f)
        val s = state
        var end = r.right - th.px(28f)
        if (s != null) {
            var textEnd = end
            if (s.link) { canvas.drawText("›", end, r.top + th.px(37f), stateText); textEnd -= th.px(34f) }
            canvas.drawText(s.text, textEnd, r.top + th.px(37f), stateText)
            canvas.drawPath(icon, stroke)
            if (!iconFill.isEmpty) canvas.drawPath(iconFill, solid)
            if (s.progress >= 0f) {
                val w = th.px(472f)
                val y = r.top + th.px(66f)
                val h = th.px(5f)
                canvas.drawRoundRect(end - w, y - h, end, y, h / 2, h / 2, track)
                canvas.drawRoundRect(end - w, y - h, end - w + w * s.progress.coerceIn(0f, 1f), y, h / 2, h / 2, bar)
            } else if (s.hint.isNotEmpty()) canvas.drawText(s.hint, end, r.top + th.px(66f), hintText)
            end -= maxOf(stateText.measureText(s.text) + th.px(70f), if (s.progress >= 0f) th.px(500f) else hintText.measureText(s.hint)) + th.px(24f)
        }
        canvas.drawText(titleFit.of(title, end - x), x, r.top + th.px(37f), titleFit.paint)
        canvas.drawText(lineFit.of(line, end - x), x, r.top + th.px(66f), lineFit.paint)
    }
}

/** The field of Entdecken (s2): the light field with ⌕ and the query (or the hint); OK opens the keyboard. */
@SuppressLint("ViewConstructor")
class RequestField(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    var query = ""
        set(v) { if (v == field) return; field = v; contentDescription = v.ifEmpty { hintText }; invalidate() }
    private val bg = fillPaint(th.focusFill)
    private val text = textPaint(th.bodyLarge, th.ink, 600)
    private val hint = textPaint(th.bodyLarge, th.muted)
    private val stroke = Glyphs.paint(th.px(26f), th.ink)
    private val icon = Path()
    private val hintText = t("requests.search.hint")

    init {
        radius = th.fieldRadius
        contentDescription = hintText
        fairyX = 0.97f; fairyY = 0.1f; fairyScale = 0.4f
    }

    override fun sized() {
        icon.rewind()
        val s = th.px(26f)
        Glyphs.add(icon, Glyphs.SEARCH, box.left + th.px(26f), box.centerY() - s / 2, s)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, bg)
        canvas.drawPath(icon, stroke)
        val x = r.left + th.px(72f)
        val base = r.centerY() + text.textSize * 0.36f
        if (query.isEmpty()) canvas.drawText(hintText, x, base, hint)
        else canvas.drawText(fit(query, text, r.width() - th.px(100f)), x, base, text)
    }
}

/**
 * Ansehen → Anfragen (owner 2026-11-29, H2, drafts s2/s3), the section's content under the title line: Entdecken (the
 * field, the hits of the last query, „Beliebt“ and „Demnächst“ as rows of posters with their state) and Meine Anfragen
 * (filter pills and the list of the person's requests and problems). Data only through [RequestsRepo]; asked when the
 * section shows, Meine Anfragen again each time it opens.
 */
@SuppressLint("ViewConstructor")
class RequestsSection(private val page: StackPage, private val inlineSearch: Boolean = true) : FrameLayout(page.context) {
    private val host = page.host
    private val act = host.main
    private val th = host.th
    private fun px(v: Float) = th.px(v)
    private val m = th.margin
    private val right = th.canvasW * th.scale - th.margin
    private val contentW = right - m

    /** 0 Entdecken, 1 Meine Anfragen. */
    var tab = DISCOVER
        private set
    /** Down from the section's pills (the switch, the tabs) and the page's first focus: set by [show]. */
    var onUp: () -> Boolean = { false }
    internal var onTitleFocus: ((RequestTitle) -> Unit)? = null

    // ---- Entdecken (s2) ----
    private val discover = object : ScrollLayer(
        context, px(if (inlineSearch) Shelves.CLIP else FOCUS_CLIP),
        px(if (inlineSearch) 1080f else CONTENT_BOTTOM),
        fadeTop = px(if (inlineSearch) 0f else 34f), fadeBottom = px(if (inlineSearch) 0f else 32f),
    ) {
        override fun requestChildFocus(child: View?, focused: View?) {
            super.requestChildFocus(child, focused)
            follow(focused)
        }
    }
    private val field = discover.item(RequestField(context, th), m, px(FIELD_Y), px(920f), px(72f))
    private val scope = discover.text(textPaint(th.body, th.muted), m + px(952f), px(FIELD_Y + 46f), px(500f), text = t("requests.search.scope"))
    private inner class Row(label: String = "") {
        var items: List<RequestTitle> = emptyList()
        var top = 0f
        val title = discover.text(textPaint(th.section, th.ink, 700), m, 0f, contentW * 0.7f, text = label)
        val count = discover.text(textPaint(th.caption, th.muted, 400, Paint.Align.RIGHT), right, 0f, px(400f))
        val row: RecyclingRow<MediaCard> = RecyclingRow(context, cardW, cardH, th.cardGap, {
            MediaCard(context, th, row = true).also { c ->
                c.onClick = { (c.payload as? RequestTitle)?.let { openTitle(it, c) } }
                c.chipOnlyOnFocus = !inlineSearch
                keys(c) { code -> code == KeyEvent.KEYCODE_DPAD_UP && up(this@Row) || code == KeyEvent.KEYCODE_DPAD_DOWN && down(this@Row) }
            }
        }) { c, i -> bindCard(c, items.getOrNull(i)) }.also { r ->
            r.onFocusIndex = { i -> items.getOrNull(i)?.let { onTitleFocus?.invoke(it) } }
            discover.put(r, m - rimPad(th), 0f, contentW + 2 * rimPad(th), cardH + 2 * rimPad(th))
        }
    }
    private val cardW = (contentW - 5 * th.cardGap) / 6
    private val cardH = cardW * 1.5f
    private val hits = Row()
    private val trending = Row(t("requests.trending"))
    private val upcoming = Row(t("requests.upcoming"))
    private val movies = Row(t("requests.popular_movies"))
    private val series = Row(t("requests.popular_series"))
    private val discoverRows = listOf(hits, trending, upcoming, movies, series)
    private var shownRows: List<Row> = emptyList()
    private var query = ""
    private val message = discover.text(
        textPaint(th.body, th.muted), m, px(if (inlineSearch) FIELD_Y + 150f else DISCOVER_TITLE + 25f), contentW, maxLines = 2,
    )

    // ---- Meine Anfragen (s3) ----
    private val mine = FixedLayer(context)
    private val filters = ArrayList<ChoicePill>()
    private var filter = ALL
    private val list = ScrollList(context)
    private val rows = ArrayList<RequestRow>()
    private var data: RequestsRepo.Mine? = null
    private val emptyHero = mine.text(textPaint(th.displaySmall, th.ink, 700), m, px(LIST_Y + 80f), contentW)
    private val emptyText = mine.text(textPaint(th.body, th.muted), m, px(LIST_Y + 130f), contentW, maxLines = 2)

    private var req = 0
    private var askedChanges = -1

    init {
        addView(discover, LayoutParams(-1, -1))
        addView(mine, LayoutParams(-1, -1))
        field.visibility = if (inlineSearch) VISIBLE else GONE
        scope.visibility = field.visibility
        field.onClick = { openSearch() }
        keys(field) { code -> code == KeyEvent.KEYCODE_DPAD_UP && onUp() || code == KeyEvent.KEYCODE_DPAD_DOWN && shownRows.firstOrNull()?.row?.focusCurrent() == true }
        // s3: four pills from the margin, 52 high; the list from 330, rows 105 high, 118 apart.
        val labels = listOf(t("requests.filter.all"), t("requests.filter.running"), t("requests.filter.available"), t("requests.filter.problems"))
        var x = m
        labels.forEachIndexed { i, l ->
            val p = ChoicePill(context, th, l, th.primary, th.calm, inset = px(20f))
            val w = textPaint(th.caption, th.ink, 600).measureText("$l  00") + px(44f)
            mine.item(p, x, px(FILTER_Y), w, px(52f))
            p.onClick = { choose(i) }
            p.chosen = i == filter
            keys(p) { code -> code == KeyEvent.KEYCODE_DPAD_UP && onUp() || code == KeyEvent.KEYCODE_DPAD_DOWN && list.first()?.requestFocus() == true }
            filters += p
            x += w + px(16f)
        }
        val pad = rimPad(th)
        list.pad = pad
        mine.put(list, m - pad, px(LIST_Y) - pad, contentW + 2 * pad, px(CONTENT_BOTTOM - LIST_Y) + 2 * pad)
        show(DISCOVER)
    }

    /** Shows Entdecken or Meine Anfragen (asking its data). */
    fun show(k: Int) {
        tab = k
        discover.visibility = if (k == DISCOVER) VISIBLE else GONE
        mine.visibility = if (k == MINE) VISIBLE else GONE
    }

    /** The data of the shown tab (cached answers at once); [force] asks Meine Anfragen anew. */
    fun load(force: Boolean = false) {
        req++
        askedChanges = RequestsRepo.changes
        if (tab == DISCOVER) loadDiscover() else loadMine(force)
    }

    /** Shown again: what a request changed meanwhile is asked anew. */
    fun refresh() { if (askedChanges != RequestsRepo.changes) load(force = true) }

    /** The first focus: the field (Entdecken), the first row of the list, else the chosen filter. */
    fun first(): View? = if (tab == MINE) list.first() ?: filters[filter]
        else if (inlineSearch) field
        else shownRows.firstOrNull()?.row?.let { it.cellFor(it.focusIndex) }

    internal fun focusFirst(): Boolean =
        if (tab == DISCOVER && !inlineSearch) shownRows.firstOrNull()?.row?.focusCurrent() == true
        else first()?.requestFocus() == true

    /** Back from the content: [StackPage.backToTop]'s chooser is the page's; the rows go to their start. */
    fun toTop() { shownRows.forEach { it.row.toStart() }; discover.to(0, false) }

    // ---- Entdecken -------------------------------------------------------------------------------------------------

    private fun loadDiscover() {
        val generation = req
        val search = query
        var waiting = if (search.isBlank()) 5 else 6
        var failure: String? = null
        fun finished() {
            placeRows()
            if (--waiting == 0 || shownRows.isNotEmpty()) {
                message.text = if (shownRows.isEmpty()) failure ?: t("requests.discover.empty") else ""
            }
        }

        fun load(category: DiscoverList, bind: (List<RequestTitle>) -> Unit) {
            RequestsRepo.discover(act, category) { items ->
                if (generation != req) return@discover
                if (items == null && failure == null) failure = RequestsRepo.lastError
                bind(items.orEmpty())
                finished()
            }
        }

        var upcomingMovies: List<RequestTitle>? = null
        var upcomingSeries: List<RequestTitle>? = null
        fun combineUpcoming() {
            val films = upcomingMovies ?: return
            val shows = upcomingSeries ?: return
            upcoming.items = zip(films, shows)
        }

        load(DiscoverList.TRENDING) { trending.items = it }
        load(DiscoverList.UPCOMING_MOVIES) { upcomingMovies = it; combineUpcoming() }
        load(DiscoverList.UPCOMING_SERIES) { upcomingSeries = it; combineUpcoming() }
        load(DiscoverList.POPULAR_MOVIES) { movies.items = it }
        load(DiscoverList.POPULAR_SERIES) { series.items = it }
        if (search.isNotBlank()) RequestsRepo.search(act, search) { found ->
            if (generation != req) return@search
            hits.items = found.orEmpty()
            finished()
        }
    }

    private fun zip(a: List<RequestTitle>, b: List<RequestTitle>): List<RequestTitle> {
        val out = ArrayList<RequestTitle>(a.size + b.size)
        for (i in 0 until maxOf(a.size, b.size)) { a.getOrNull(i)?.let(out::add); b.getOrNull(i)?.let(out::add) }
        return out.take(ROW_MAX)
    }

    /** The rows with titles, from under the field, [PITCH] apart (s2: title 375, cards 405, the next title 849). */
    private fun placeRows() {
        hits.title.text = if (query.isEmpty()) "" else t("requests.hits", query)
        hits.count.text = if (query.isEmpty()) "" else if (hits.items.size == 1) t("requests.count_one") else t("requests.count", hits.items.size)
        val show = discoverRows.filter { it.items.isNotEmpty() }
        var y = if (inlineSearch) ROW1_TITLE else DISCOVER_TITLE
        for (r in discoverRows) {
            val on = r in show
            val v = if (on) VISIBLE else GONE
            r.title.visibility = v; r.count.visibility = v; r.row.visibility = v
            if (!on) { r.row.setCount(0, keepFocus = false); continue }
            r.top = y
            discover.moveY(r.title, px(y) - r.title.ascent)
            discover.moveY(r.count, px(y) - r.count.ascent)
            discover.moveY(r.row, px(y + 30f) - rimPad(th))
            r.row.setCount(minOf(r.items.size, ROW_MAX))
            r.row.rebind()
            y += PITCH
        }
        shownRows = show
        discover.findFocus()?.let { follow(it) }
    }

    private fun bindCard(c: MediaCard, r: RequestTitle?) {
        c.payload = r
        r ?: return
        c.title = r.title
        c.subtitle = RequestText.kindYear(r)
        val chip = RequestText.chip(r)
        c.chip = chip.label
        c.chipKind = chip.icon
        c.chipAction = chip.action
        // Tall posters: the title and its line low on the card, clear of a download's bar (s2).
        c.barRoom = true
        c.progress = if (r.status == Availability.PROCESSING) r.progress else -1f
        c.loadPicture(r.poster, cardW.toInt(), cardH.toInt()) { c.image = it }
        if (c.isFocused) onTitleFocus?.invoke(r)
    }

    private fun up(r: Row): Boolean {
        val k = shownRows.indexOf(r)
        return if (k > 0) shownRows[k - 1].row.focusCurrent() else if (inlineSearch) field.requestFocus() else onUp()
    }

    private fun down(r: Row): Boolean {
        val k = shownRows.indexOf(r)
        return k + 1 >= shownRows.size || shownRows[k + 1].row.focusCurrent()
    }

    /** Keep the full focused poster and its caption above the TV's bottom safe area. */
    private fun follow(v: View?) {
        val index = shownRows.indexOfFirst { v != null && v.parent === it.row }
        if (index <= 0) return discover.to(0, discover.isShown)
        val preferredTop = if (inlineSearch) Shelves.SCROLLED_TITLE else FOCUS_CLIP + 20f
        val previousOffset = px(shownRows[index - 1].top - preferredTop)
        val focusedBottom = px(shownRows[index].top + 30f) + cardH + rimPad(th)
        val hasNext = index < shownRows.lastIndex
        val bottomSpace = when {
            inlineSearch -> 0f
            hasNext -> 96f // Leave room for the next shelf’s title and its faded top edge.
            else -> 32f
        }
        val requiredOffset = focusedBottom - px(CONTENT_BOTTOM - bottomSpace)
        discover.to(maxOf(0f, previousOffset, requiredOffset).toInt(), discover.isShown)
    }

    /** OK on the field: the keyboard (Suche's, its hits from the request service); Back brings the query here. */
    private fun openSearch() {
        host.push(host.page(SearchPage::class.java) { SearchPage(host) }.also { p ->
            p.forRequests(query) { q ->
                if (q == query) return@forRequests
                query = q
                field.query = q
                hits.items = emptyList()
                load()
            }
        })
    }

    private fun openTitle(r: RequestTitle, from: View) = openRequestTitle(host, r)

    // ---- Meine Anfragen --------------------------------------------------------------------------------------------

    private fun loadMine(force: Boolean) {
        val r = req
        RequestsRepo.lastMine()?.let { bindMine(it) }
        RequestsRepo.mine(act, { m ->
            if (r != req) return@mine
            if (m == null) {
                if (data == null) { emptyHero.text = t("error.hero"); emptyText.text = RequestsRepo.lastError.orEmpty() }
                return@mine
            }
            bindMine(m)
        }, force)
    }

    private fun bindMine(m: RequestsRepo.Mine) {
        data = m
        val counts = intArrayOf(m.requests.size + m.issues.size, m.requests.count(RequestsRepo::running),
            m.requests.count { it.title.status == Availability.AVAILABLE && !RequestsRepo.failed(it) },
            m.issues.count { it.open } + m.requests.count(RequestsRepo::failed))
        val labels = listOf(t("requests.filter.all"), t("requests.filter.running"), t("requests.filter.available"), t("requests.filter.problems"))
        filters.forEachIndexed { i, p -> p.label = labels[i] + "  " + counts[i] }
        bindList()
    }

    private fun choose(i: Int) {
        if (i == filter) return
        filter = i
        filters.forEachIndexed { j, p -> p.chosen = j == i }
        bindList()
    }

    /** The entries of the chosen filter: requests and problems by time, downloads first. */
    private fun bindList() {
        val m = data ?: return
        val entries: List<Any> = when (filter) {
            RUNNING -> m.requests.filter(RequestsRepo::running)
            AVAILABLE -> m.requests.filter { it.title.status == Availability.AVAILABLE && !RequestsRepo.failed(it) }
            PROBLEMS -> m.issues.filter { it.open } + m.requests.filter(RequestsRepo::failed)
            else -> m.requests + m.issues
        }.sortedWith(compareByDescending<Any> { (it as? MediaRequest)?.progress?.let { p -> p >= 0f } == true }
            .thenByDescending { (it as? MediaRequest)?.requestedAt ?: (it as MediaIssue).createdAt })
        emptyHero.text = if (entries.isEmpty()) t(if (filter == ALL) "requests.mine.empty" else "requests.mine.none") else ""
        emptyText.text = if (entries.isEmpty() && filter == ALL) t("requests.mine.empty_text") else ""
        val pad = rimPad(th)
        val focused = list.findFocus() != null
        list.set(entries.mapIndexed { i, e ->
            val row = rows.getOrNull(i) ?: RequestRow(context, th).also { rw ->
                rw.layoutParams = android.view.ViewGroup.LayoutParams((contentW + 2 * pad).toInt(), (px(ROW_H) + 2 * pad).toInt())
                rw.onClick = { (rw.payload)?.let { picked(it) } }
                rw.setOnFocusChangeListener { _, focused -> if (focused) requestTitle(rw.payload)?.let { onTitleFocus?.invoke(it) } }
                keys(rw) { code -> code == KeyEvent.KEYCODE_DPAD_UP && list.first() === rw && filters[filter].requestFocus() }
                rows += rw
            }
            when (e) {
                is MediaRequest -> { row.title = e.title.title; row.line = RequestText.line(e); row.state = RequestText.state(e) }
                is MediaIssue -> { row.title = e.title.title; row.line = RequestText.issueLine(e); row.state = RequestText.issueState(e) }
            }
            row.payload = e
            val title = requestTitle(e)
            if (row.isFocused && title != null) onTitleFocus?.invoke(title)
            val poster = title?.poster
            row.loadPicture(poster, px(70f).toInt(), px(97f).toInt()) { row.image = it }
            row to px(ROW_PITCH).toInt()
        }, keepScroll = true)
        if (focused && list.findFocus() == null) (list.first() ?: filters[filter]).requestFocus()
    }

    private fun requestTitle(entry: Any?) = (entry as? MediaRequest)?.title ?: (entry as? MediaIssue)?.title

    /** An available title opens in the library; any other its page at the service. */
    private fun picked(e: Any) {
        val title = requestTitle(e) ?: return
        openRequestTitle(host, title)
    }

    companion object {
        const val DISCOVER = 0
        const val MINE = 1
        /** The tab the section opens with next ([openMine]: a request's „Meine Anfragen ›“); main thread. */
        var nextTab = -1
        private const val ALL = 0
        private const val RUNNING = 1
        private const val AVAILABLE = 2
        private const val PROBLEMS = 3
        /** s2: the field 250–322; the first row's title at 375, its cards 30 below; rows 474 apart. */
        private const val FIELD_Y = 250f
        private const val ROW1_TITLE = 375f
        private const val DISCOVER_TITLE = 238f
        private const val FOCUS_CLIP = 206f
        private const val PITCH = 474f
        private const val ROW_MAX = 20
        /** s3: the filters at 250, the list from 330, rows 105 high and 118 apart. */
        private const val FILTER_Y = 250f
        private const val LIST_Y = 330f
        private const val ROW_H = 105f
        private const val ROW_PITCH = 118f
    }
}

/**
 * A title the request service named opens where it lives: in the library when it has it (its details), else its page
 * at the service ([RequestTitlePage]).
 */
internal fun openRequestTitle(host: StackHost, r: RequestTitle) {
    val id = r.libraryId
    if (id != null && ch.pburkhalter.navitv.content.MediaRepo.ready(host.main)) {
        ch.pburkhalter.navitv.content.MediaRepo.details(host.main, id) { d ->
            if (d != null) openItem(host, d.item)
            else if (!host.main.kit.openRequestTitle(host, r)) host.push(host.page(RequestTitlePage::class.java) { RequestTitlePage(host) }.also { it.bind(r) })
        }
        return
    }
    if (host.main.kit.openRequestTitle(host, r)) return
    host.push(host.page(RequestTitlePage::class.java) { RequestTitlePage(host) }.also { it.bind(r) })
}
