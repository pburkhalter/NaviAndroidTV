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
import ch.pburkhalter.navitv.core.DiscoverPage
import ch.pburkhalter.navitv.core.RequestGenre
import ch.pburkhalter.navitv.core.MediaIssue
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaRequest
import ch.pburkhalter.navitv.core.RequestState
import ch.pburkhalter.navitv.core.RequestTitle
import ch.pburkhalter.navitv.core.IssueKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.CoverSize
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.HeadingLink
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.RoundImage
import ch.pburkhalter.navitv.ui.kit.ScrollLayer
import ch.pburkhalter.navitv.ui.kit.ScrollList
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.fit
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.rowsHeight
import ch.pburkhalter.navitv.ui.kit.textPaint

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
 * field, search hits, trending, popular films, popular series, upcoming titles and genres) and Meine Anfragen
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
    private val cardW = CoverSize.cellWidth(contentW, th.cardGap, 6)
    private val cardH = cardW * 1.5f
    private val pad = rimPad(th)
    private inner class Row(val titleKey: String, val feeds: List<RequestFeed> = emptyList()) {
        var items: List<RequestTitle> = emptyList()
        var top = 0f
        val title = discover.text(textPaint(th.section, th.ink, 700), m, 0f, contentW * 0.7f)
        val count = discover.text(textPaint(th.caption, th.muted, 400, Paint.Align.RIGHT), right, 0f, px(400f))
        /** The title that opens the whole row („Im Trend ›“; owner 2026-12-04: the title, not „Alle ansehen“). */
        val link = HeadingLink(context, th, t(titleKey) + "  ›")
        val row: RecyclingRow<MediaCard> = RecyclingRow(context, cardW, cardH, th.cardGap, {
            MediaCard(context, th, row = true).also { c ->
                c.onClick = { (c.payload as? RequestTitle)?.let { openRequestTitle(host, it) } }
                keys(c) { code ->
                    code == KeyEvent.KEYCODE_DPAD_UP && (focusLink() || up(this@Row)) ||
                        code == KeyEvent.KEYCODE_DPAD_DOWN && down(this@Row)
                }
            }
        }) { c, i -> items.getOrNull(i)?.let { bindRequestPoster(c, it, cardW, cardH) } }

        private fun focusLink(): Boolean = link.isShown && link.requestFocus()

        /** Down enters the linked title first, or the cards when this row has none. */
        fun focusHeadingOrCards(): Boolean = focusLink() || row.focusCurrent()

        init {
            row.onFocusIndex = { i -> items.getOrNull(i)?.let { onTitleFocus?.invoke(it) } }
            discover.put(row, m - pad, 0f, contentW + 2 * pad, cardH + 2 * pad)
            if (feeds.isNotEmpty()) {
                discover.item(link, m - px(HeadingLink.INSET), 0f, link.wantedWidth, px(LINK_H))
                link.onClick = { openBrowse(t(titleKey), feeds) }
                keys(link) { code ->
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_UP -> up(this)
                        KeyEvent.KEYCODE_DPAD_DOWN -> row.focusCurrent()
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                        else -> false
                    }
                }
            }
        }
    }

    private val hits = Row("")
    private val rowsToLoad = listOf(
        Row("requests.trending", listOf(RequestFeed(DiscoverList.TRENDING))),
        Row("requests.popular_movies", listOf(RequestFeed(DiscoverList.POPULAR_MOVIES))),
        Row("requests.popular_series", listOf(RequestFeed(DiscoverList.POPULAR_SERIES))),
        Row("requests.upcoming", listOf(RequestFeed(DiscoverList.UPCOMING_MOVIES), RequestFeed(DiscoverList.UPCOMING_SERIES))),
    )
    private val allRows = listOf(hits) + rowsToLoad
    private var shownRows: List<Row> = emptyList()
    private var genreGroups: List<List<RequestGenre>> = emptyList()
    private var genreTop = 0f
    private val genreTitle = discover.text(textPaint(th.section, th.ink, 700), m, 0f, contentW, text = t("tab.genres"))
    private val genreW = CoverSize.cellWidth(contentW, th.cardGap, 4)
    private val genreH = genreW * 9 / 16
    private val genres = requestGenreRow(context, th, genreW, genreH, { genreGroups.getOrNull(it) }, ::openGenres) { code ->
        code == KeyEvent.KEYCODE_DPAD_UP && (shownRows.lastOrNull()?.row?.focusCurrent() ?: if (inlineSearch) field.requestFocus() else onUp()) ||
            code == KeyEvent.KEYCODE_DPAD_DOWN
    }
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
        discover.put(genres, m - pad, 0f, contentW + 2 * pad, genreH + 2 * pad)
        genreTitle.visibility = GONE
        genres.visibility = GONE
        keys(field) { code ->
            code == KeyEvent.KEYCODE_DPAD_UP && onUp() ||
                code == KeyEvent.KEYCODE_DPAD_DOWN && (shownRows.firstOrNull()?.focusHeadingOrCards() ?: genres.focusCurrent())
        }
        // s3: four pills from the margin, 52 high; the list from 330, rows 105 high, 118 apart, as many whole rows as end
        // above the overscan band (6 at 1080p).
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
        // The rows carry their rim (their views are 2 × pad larger than the shape), so the list adds no pad of its own:
        // its view starts a pad above 330 and ends a pad below the last whole row (like the grids' [rowsHeight]).
        val pad = rimPad(th)
        mine.put(list, m - pad, px(LIST_Y) - pad, contentW + 2 * pad, rowsHeight(th, px(LIST_Y), px(ROW_H), px(ROW_PITCH)))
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

    /** Back from the scrolled content returns to the chooser with Entdecken at the top. */
    fun backToTop(): Boolean {
        if (tab != DISCOVER || discover.scrollY == 0) return false
        shownRows.forEach { it.row.toStart() }
        genres.toStart()
        discover.to(0, false)
        return true
    }

    // ---- Entdecken -------------------------------------------------------------------------------------------------

    private fun loadDiscover() {
        val r = req
        var waiting = rowsToLoad.size
        var failed: String? = null
        for (row in rowsToLoad) {
            loadRequestFeeds(act, row.feeds, 1) { pages ->
                if (r != req) return@loadRequestFeeds
                if (pages.values.all { it == null }) failed = RequestsRepo.lastError
                row.items = interleaveTitles(pages, ROW_MAX)
                placeRows()
                if (--waiting == 0) message.text = if (shownRows.isEmpty()) failed ?: t("requests.discover.empty") else ""
            }
        }
        val byKind = LinkedHashMap<MediaKind, List<RequestGenre>>()
        for (kind in listOf(MediaKind.MOVIE, MediaKind.SERIES)) RequestsRepo.genres(act, kind) { offered ->
            if (r != req) return@genres
            byKind[kind] = offered.orEmpty()
            if (byKind.size == 2) {
                genreGroups = (byKind[MediaKind.MOVIE].orEmpty() + byKind[MediaKind.SERIES].orEmpty()).groupBy { it.id }.values.toList()
                placeRows()
            }
        }

        if (query.isNotBlank()) RequestsRepo.search(act, query) { found ->
            if (r != req) return@search
            hits.items = found.orEmpty()
            placeRows()
        }
    }

    private fun openBrowse(title: String, feeds: List<RequestFeed>) {
        host.push(host.page(RequestBrowsePage::class.java) { RequestBrowsePage(host) }.also { it.bind(title, feeds) })
    }

    private fun openGenres(group: List<RequestGenre>) {
        host.push(host.page(RequestBrowsePage::class.java) { RequestBrowsePage(host) }.also {
            it.bind(t("watch.tab.requests"), genreFeeds(group), genreGroups, group)
        })
    }

    /** Stable slots during asynchronous loads, with a shared clipping line below the title. */
    private fun placeRows() {
        hits.title.text = if (query.isEmpty()) "" else t("requests.hits", query)
        hits.count.text = if (query.isEmpty()) "" else if (hits.items.size == 1) t("requests.count_one") else t("requests.count", hits.items.size)
        shownRows = allRows.filter { it.items.isNotEmpty() }
        var y = if (inlineSearch) ROW1_TITLE else DISCOVER_TITLE
        for (r in allRows) {
            val on = r in shownRows
            val v = if (on) VISIBLE else GONE
            val linked = r.feeds.isNotEmpty()
            r.title.visibility = if (on && !linked) VISIBLE else GONE
            r.count.visibility = if (on && r === hits) VISIBLE else GONE
            r.link.visibility = if (on && linked) VISIBLE else GONE
            r.row.visibility = v
            if (!on) {
                if (r.row.count > 0) r.row.setCount(0, keepFocus = false)
                continue
            }
            if (r !== hits) { r.title.text = t(r.titleKey); r.link.label = t(r.titleKey) + "  ›" }
            r.top = y
            discover.moveY(r.title, px(y) - r.title.ascent)
            discover.moveY(r.count, px(y) - r.count.ascent)
            // The linked title's text on the plain titles' baseline.
            if (linked) discover.moveY(r.link, px(y) - r.link.baselineIn(px(LINK_H)) - r.link.pad)
            discover.moveY(r.row, px(y + 30f) - pad)
            val count = minOf(r.items.size, ROW_MAX)
            if (r.row.count != count) r.row.setCount(count)
            r.row.rebind()
            y += PITCH
        }
        genreTop = y
        genreTitle.visibility = if (genreGroups.isEmpty()) GONE else VISIBLE
        genres.visibility = genreTitle.visibility
        discover.moveY(genreTitle, px(y) - genreTitle.ascent)
        discover.moveY(genres, px(y + 30f) - pad)
        if (genres.count != genreGroups.size) genres.setCount(genreGroups.size)
        genres.rebind()
        follow(discover.findFocus())
    }

    private fun up(r: Row): Boolean {
        val k = shownRows.indexOf(r)
        return if (k > 0) shownRows[k - 1].row.focusCurrent() else if (inlineSearch) field.requestFocus() else onUp()
    }

    private fun down(r: Row): Boolean {
        val k = shownRows.indexOf(r)
        return shownRows.getOrNull(k + 1)?.focusHeadingOrCards() ?: (genres.focusCurrent() || k >= 0)
    }

    /** Focused rows scroll to a line with enough room for their heading, full posters and focus ring. */
    private fun follow(v: View?) {
        val top = when {
            v == null -> return
            v.parent === genres -> genreTop
            else -> shownRows.asSequence().drop(1).firstOrNull { v.parent === it.row || v === it.link }?.top ?: 0f
        }
        // A focused linked title needs its pill's room above the baseline, or the clip cuts it.
        val preferred = (if (inlineSearch) SCROLL_TITLE else FOCUS_CLIP + 20f) + if (v is HeadingLink) LINK_ROOM else 0f
        val focusedHeight = if (v.parent === genres) genreH else cardH
        val required = if (inlineSearch || top == 0f) 0f else top + 30f + (focusedHeight + pad) / th.scale - (CONTENT_BOTTOM - 36f)
        discover.to(px(maxOf(0f, top - preferred, required)).toInt(), discover.isShown)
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
        /** The search field and the row headings have space between them and their posters. */
        private const val FIELD_Y = 266f
        private const val ROW1_TITLE = 403f
        private const val PITCH = 496f
        /** The linked row title's box height (its text on the plain titles' baseline). */
        private const val LINK_H = 48f
        /** How much more room a focused linked title wants above its baseline than a plain one (its pill and rim). */
        private const val LINK_ROOM = 24f
        private const val SCROLL_TITLE = 300f
        private const val DISCOVER_TITLE = 238f
        private const val FOCUS_CLIP = 206f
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

private data class RequestFeed(val list: DiscoverList, val genreId: Int? = null)

private fun genreFeeds(genres: List<RequestGenre>): List<RequestFeed> = genres.map {
    RequestFeed(if (it.kind == MediaKind.MOVIE) DiscoverList.POPULAR_MOVIES else DiscoverList.POPULAR_SERIES, it.id)
}

/** Both halves of a mixed row use the same page number. A failed half keeps the other usable. */
private fun loadRequestFeeds(ctx: Context, feeds: List<RequestFeed>, page: Int, done: (Map<RequestFeed, DiscoverPage?>) -> Unit) {
    val results = LinkedHashMap<RequestFeed, DiscoverPage?>()
    for (feed in feeds) RequestsRepo.discover(ctx, feed.list, page, feed.genreId) { result ->
        results[feed] = result
        if (results.size == feeds.size) done(feeds.associateWith { results[it] })
    }
}

private fun interleaveTitles(pages: Map<RequestFeed, DiscoverPage?>, limit: Int = Int.MAX_VALUE): List<RequestTitle> {
    val lists = pages.values.map { it?.titles.orEmpty() }
    return (0 until (lists.maxOfOrNull { it.size } ?: 0))
        .flatMap { index -> lists.mapNotNull { it.getOrNull(index) } }
        .distinctBy { it.key }.take(limit)
}

private fun bindRequestPoster(card: MediaCard, item: RequestTitle, width: Float, height: Float) {
    card.payload = item
    card.title = item.title
    card.subtitle = RequestText.kindYear(item)
    val chip = RequestText.chip(item)
    card.chip = chip.label
    card.chipKind = chip.icon
    card.chipAction = chip.action
    card.quietWhenUnfocused = true
    card.barRoom = true
    card.progress = if (item.status == Availability.PROCESSING) item.progress else -1f
    card.contentDescription = MediaText.join(item.title, card.subtitle, chip.label)
    card.loadPicture(item.poster, width.toInt(), height.toInt()) { card.image = it }
}

private fun requestGenreRow(
    ctx: Context, th: Theme, width: Float, height: Float,
    at: (Int) -> List<RequestGenre>?, open: (List<RequestGenre>) -> Unit, key: (Int) -> Boolean,
): RecyclingRow<MediaCard> = RecyclingRow(ctx, width, height, th.cardGap, {
    MediaCard(ctx, th, row = true).also { card ->
        card.onClick = { at(card.tag as Int)?.let(open) }
        keys(card, key)
    }
}) { card, index ->
    val group = at(index) ?: return@RecyclingRow
    card.tag = index
    card.title = group.first().name
    val image = group.firstNotNullOfOrNull { it.backdrop }
    card.loadPicture(image, width.toInt(), height.toInt()) { card.image = it }
}

/** Full lists reached from a discover row, and results below the genre strip. */
@SuppressLint("ViewConstructor")
private class RequestBrowsePage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading("", "")
    private val loading = LoadingBlock(this, th)
    private val status = StatusBlock(this, th)
    private val cardW = CoverSize.cellWidth(contentW, th.cardGap, 6)
    private val cardH = cardW * 1.5f
    private val pad = rimPad(th)
    private val genreW = CoverSize.cellWidth(contentW, th.cardGap, 4)
    private val genreH = genreW * 9 / 16
    private val genreTop = px(290f)
    private val genreLabel = text(textPaint(th.section, th.ink, 700), m, genreTop - px(18f), contentW, text = t("tab.genres"))
    private val genreResults = text(textPaint(th.section, th.ink, 700), m, genreTop + genreH + px(50f), contentW)
    private var genreGroups: List<List<RequestGenre>> = emptyList()
    private val genres = requestGenreRow(context, th, genreW, genreH, { genreGroups.getOrNull(it) }, ::chooseGenre) { code ->
        code == KeyEvent.KEYCODE_DPAD_DOWN && grid.focusCurrent()
    }
    private val items = ArrayList<RequestTitle>()
    private val seen = HashSet<String>()
    private val grid: RecyclingGrid<MediaCard> = RecyclingGrid(context, 6, cardW, cardH, th.cardGap, cardH + px(20f), {
        MediaCard(context, th, row = true).apply {
            onClick = { (payload as? RequestTitle)?.let { openRequestTitle(host, it) } }
            keys(this) { code ->
                code == KeyEvent.KEYCODE_DPAD_UP && firstPosterRow() && genres.focusCurrent()
            }
        }
    }) { card, index -> items.getOrNull(index)?.let { bindRequestPoster(card, it, cardW, cardH) } }
    private fun firstPosterRow() = grid.focusIndex < grid.columns

    private var activeFeeds: List<RequestFeed> = emptyList()
    private var nextPage = 1
    private var querying = false
    private var request = 0

    init {
        put(genres, m - pad, genreTop - pad, contentW + 2 * pad, genreH + 2 * pad)
        put(grid, m - pad, 0f, contentW + 2 * pad, 0f)
        addView(loading, FrameLayout.LayoutParams(-1, -1))
        addView(status, FrameLayout.LayoutParams(-1, -1))
        grid.onFocusIndex = { if (it >= items.size - 6) loadNext() }
    }

    override val content: Recycling? get() = grid.takeIf { genreGroups.isEmpty() && it.visibility == VISIBLE }

    override fun defaultFocus(): View? = when {
        status.visibility == VISIBLE -> status.primary
        genreGroups.isNotEmpty() -> genres.cellFor(genres.focusIndex) ?: backItem
        else -> grid.cellFor(grid.focusIndex) ?: backItem
    }

    override fun onShown() {
        super.onShown()
        if (genreGroups.isNotEmpty() && (findFocus() == null || findFocus() === backItem)) genres.focusCurrent()
    }

    fun bind(title: String, feeds: List<RequestFeed>, groups: List<List<RequestGenre>> = emptyList(), genre: List<RequestGenre>? = null) {
        head.first.text = title
        head.second.text = if (groups.isEmpty()) t("watch.tab.requests") else t("requests.genres.subtitle")
        genreGroups = groups
        genres.visibility = if (groups.isEmpty()) GONE else VISIBLE
        genreLabel.visibility = genres.visibility
        genreResults.visibility = genres.visibility
        genres.setCount(groups.size, keepFocus = false)
        genres.rebind()
        val cardsTop = if (groups.isEmpty()) px(252f) else genreTop + genreH + px(73f)
        grid.layoutParams = (grid.layoutParams as FrameLayout.LayoutParams).apply {
            topMargin = (cardsTop - pad).toInt()
            height = ((px(CONTENT_BOTTOM) - cardsTop).coerceAtLeast(cardH) + 2 * pad).toInt()
        }
        if (genre != null) {
            genreResults.text = genre.first().name
            genres.focusCurrent(groups.indexOf(genre))
        }
        loading.bind(title)
        reset(feeds)
    }

    private fun chooseGenre(group: List<RequestGenre>) {
        genreResults.text = group.first().name
        reset(genreFeeds(group))
    }

    private fun reset(feeds: List<RequestFeed>) {
        request++
        items.clear()
        seen.clear()
        grid.setCount(0, keepFocus = false)
        grid.rebind()
        activeFeeds = feeds
        nextPage = 1
        querying = false
        status.visibility = GONE
        loading.visibility = if (genreGroups.isEmpty()) VISIBLE else GONE
        loadNext()
    }

    private fun loadNext() {
        if (querying || activeFeeds.isEmpty()) return
        val token = request
        querying = true
        loadRequestFeeds(act, activeFeeds, nextPage) { pages ->
            if (token != request) return@loadRequestFeeds
            querying = false
            loading.visibility = GONE
            val combined = interleaveTitles(pages).filter { seen.add(it.key) }
            items += combined
            if (pages.values.any { it != null }) {
                activeFeeds = pages.filterValues { it?.hasMore == true }.keys.toList()
                nextPage++
            }
            grid.setCount(items.size)
            grid.rebind()
            if (items.isEmpty() && activeFeeds.isNotEmpty() && pages.values.any { it != null }) {
                post { if (token == request) loadNext() }
            } else if (items.isEmpty()) {
                val error = if (pages.values.all { it == null }) RequestsRepo.lastError else null
                if (genreGroups.isNotEmpty()) genreResults.text = error ?: t("requests.discover.empty")
                else {
                    status.bind(t("requests.discover.empty"), "", error.orEmpty(),
                        if (error != null) t("action.retry") else t("common.back"), {
                            if (error != null) loadNext() else backItem.performClick()
                        })
                    status.visibility = VISIBLE
                    if (isShown) status.primary.requestFocus()
                }
            } else {
                status.visibility = GONE
                if (isShown && genreGroups.isEmpty() && (unchosen() || findFocus() === backItem)) grid.focusCurrent()
            }
        }
    }
}
