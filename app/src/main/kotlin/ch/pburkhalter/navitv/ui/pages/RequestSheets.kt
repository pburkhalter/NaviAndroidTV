package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.RequestsRepo
import ch.pburkhalter.navitv.core.Availability
import ch.pburkhalter.navitv.core.IssueKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.RequestDetails
import ch.pburkhalter.navitv.core.RequestSeason
import ch.pburkhalter.navitv.core.RequestTitle
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.MetaPart
import ch.pburkhalter.navitv.ui.kit.ScrollList
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.fit
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.metaLine
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.kit.withAlpha
import ch.pburkhalter.navitv.ui.stack.Sheet
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * A row of the request and problem sheets (s1, s4): a box ([CHECK]: ☐/☑), a radio ([RADIO]: ○/◉) or a season the
 * library has ([HAVE]: the muted ✓ disc, not focusable), its label (bold when on), a muted hint at the right; [link] a
 * row that opens something („Notiz hinzufügen … ›“, [icon] before it). Focused: the sheet's light fill with the rim.
 */
@SuppressLint("ViewConstructor")
class CheckRow(ctx: Context, th: Theme, private val mode: Int, var label: String, var hint: String = "", private val icon: Int = -1) :
    FocusItem(ctx, th) {
    var on = false
        set(v) { if (v == field) return; field = v; invalidate() }
    var link = false
    private val text = textPaint(th.bodyLarge, th.ink, 400)
    private val bold = textPaint(th.bodyLarge, th.ink, 700)
    private val hintPaint = textPaint(th.px(20f), th.ink, 400, Paint.Align.RIGHT)
    private val focusFill = fillPaint(th.focusSolid ?: th.primary)
    private val ink = fillPaint(th.ink)
    private var lit = false
    private val muted = fillPaint(withAlpha(th.ink, 0x40))
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2.5f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }
    private val light = Paint(stroke).apply { color = th.light; strokeWidth = th.px(3f) }
    private val path = Path()
    private val mark = Path()
    private val fitted = Fitted(text)
    private val fittedBold = Fitted(bold)

    init {
        contentDescription = label
        isFocusable = mode != HAVE
        fairyX = 0.97f; fairyY = 0.1f; fairyScale = 0.4f
    }

    override fun sized() {
        radius = box.height() / 2
        path.rewind(); mark.rewind()
        val s = th.px(24f)
        val x = box.left + th.px(26f)
        val cy = box.centerY()
        when {
            icon >= 0 -> Glyphs.add(path, icon, x, cy - s / 2, s)
            mode == CHECK -> path.addRoundRect(x, cy - s / 2, x + s, cy + s / 2, th.px(5f), th.px(5f), Path.Direction.CW)
            mode == RADIO -> path.addCircle(x + s / 2, cy, s / 2, Path.Direction.CW)
        }
        Glyphs.add(mark, Glyphs.CHECK, x + th.px(3f), cy - th.px(9f), th.px(18f))
        if (link) Glyphs.add(path, Glyphs.CHEVRON, box.right - th.px(44f), cy - th.px(10f), th.px(20f))
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        if (focused) canvas.drawRoundRect(r, radius, radius, focusFill)
        // A design with solid focus (Fokus): the row's marks and texts turn dark on it (set on change only).
        val dark = focused && th.focusSolid != null
        if (dark != lit) {
            lit = dark
            val c = if (dark) th.focusInk else th.ink
            text.color = c; bold.color = c; hintPaint.color = c; ink.color = c; stroke.color = c
            light.color = if (dark) th.focusSolid!! else th.light
        }
        val s = th.px(24f)
        val x = r.left + th.px(26f)
        val cy = r.centerY()
        when {
            mode == HAVE -> {
                canvas.drawCircle(x + s / 2, cy, s / 2, muted)
                canvas.drawPath(mark, light)
            }
            mode == CHECK && on -> {
                canvas.drawRoundRect(x, cy - s / 2, x + s, cy + s / 2, th.px(5f), th.px(5f), ink)
                canvas.drawPath(mark, light)
            }
            mode == RADIO && on -> { canvas.drawPath(path, stroke); canvas.drawCircle(x + s / 2, cy, s / 4, ink) }
            else -> canvas.drawPath(path, stroke)
        }
        val base = cy + text.textSize * 0.36f
        var end = r.right - th.px(if (link) 60f else 26f)
        if (hint.isNotEmpty()) { canvas.drawText(hint, end, base, hintPaint); end -= hintPaint.measureText(hint) + th.px(20f) }
        val lx = x + s + th.px(18f)
        val f = if (on) fittedBold else fitted
        canvas.drawText(f.of(label, end - lx), lx, base, f.paint)
    }

    companion object {
        const val CHECK = 0
        const val RADIO = 1
        const val HAVE = 2
        const val LINK = 3
    }
}

/**
 * „Serie anfragen“ / „Film anfragen“ (owner 2026-11-29, H2, draft s1): „Alle Staffeln“, every season (those the library
 * has with ✓ and „vorhanden“, asked ones „angefragt“, the others to tick: „5 Folgen“ or „ab 14. Jan.“), „In 4K anfragen“
 * only when the server offers it, a line where to follow it, „Abbrechen“ · „Anfrage senden“. [preset] ticks only those
 * seasons (a season card's OK); without it every missing one is ticked.
 */
@SuppressLint("ViewConstructor")
class RequestSheet(page: StackPage, from: View?, private val d: RequestDetails, preset: Set<Int>? = null,
                   /** A film the library has, asked for in 4K only („4K anfragen“). */
                   private val only4k: Boolean = false, private val done: () -> Unit = {}) :
    Sheet(page, from) {
    /** s1: the whole page dimmed (the button it came from has shrunk back to its circle). */
    override val lit = false
    private val open = d.seasons.filter { it.status == Availability.UNKNOWN }
    private val all: CheckRow?
    private val seasonRows = ArrayList<Pair<RequestSeason, CheckRow>>()
    private val quality = ArrayList<ChoicePill>(2)
    private var is4k = only4k
    private val send = TextButton(context, th, t("requests.send"), primary = true)
    private val cancel = TextButton(context, th, t("action.cancel"), primary = false)
    private val line = fillPaint(th.divider)
    private val lines = ArrayList<RectF>()

    init {
        measureHole()
        val series = d.title.kind == MediaKind.SERIES
        val pad = px(34f)
        val w = px(720f)
        val rowH = px(64f)
        val visible = if (series) minOf(d.seasons.size, MAX_ROWS) else 0
        val listH = if (series) rowH * (visible + 1) else 0f
        val showQuality = d.can4k && !only4k
        val h = pad + px(78f) + px(18f) + listH + (if (showQuality) rowH else 0f) + px(70f) + th.buttonHeight + pad
        place(w, h)
        val x = box.left + pad
        val iw = w - 2 * pad
        text(textPaint(px(32f), th.ink, 700), x, box.top + pad + px(30f), iw,
            text = t(if (only4k) "requests.title_ask_4k" else "requests.title_ask", d.title.title))
        text(textPaint(th.caption, th.mutedSurface), x, box.top + pad + px(66f), iw,
            text = t(if (series) "requests.choose_season" else "search.kind.movie"))
        var y = box.top + pad + px(78f)
        lines += RectF(x, y, x + iw, y + 1)
        y += px(18f)
        if (showQuality) {
            for ((index, label) in listOf("HD", "4K").withIndex()) {
                val pill = ChoicePill(context, th, label, th.primary, th.calm)
                pill.chosen = index == 0
                item(pill, x + index * px(94f), y, px(80f), px(48f))
                quality += pill
                pill.onClick = {
                    is4k = index == 1
                    quality.forEachIndexed { j, q -> q.chosen = j == index }
                }
                keys(pill) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && (all ?: send).requestFocus() }
            }
            y += rowH
        }
        if (series) {
            val list = ScrollList(context)
            val rp = rimPad(th)
            list.pad = rp
            put(list, x - px(14f) - rp, y - rp, iw + px(28f) + 2 * rp, listH + 2 * rp)
            val allRow = CheckRow(context, th, CheckRow.CHECK, t("requests.all_seasons")).also { it.onClick = { toggleAll() } }
            all = allRow
            val made = ArrayList<Pair<View, Int>>()
            // A row's view is its slot (the rim inside it), so the list shows every whole row.
            fun lp(v: View) { v.layoutParams = android.view.ViewGroup.LayoutParams((iw + px(28f) + 2 * rp).toInt(), rowH.toInt()) }
            lp(allRow); made += allRow to rowH.toInt()
            for (s in d.seasons) {
                val have = s.status == Availability.AVAILABLE
                val asked = s.status == Availability.REQUESTED || s.status == Availability.PROCESSING || s.status == Availability.PARTIAL
                val row = CheckRow(context, th, if (have || asked) CheckRow.HAVE else CheckRow.CHECK, t("media.season", s.number), when {
                    have -> t("requests.season_have")
                    asked -> t("requests.season_asked")
                    s.airDate > System.currentTimeMillis() -> t("requests.season_from", MediaText.day(s.airDate))
                    s.episodes > 0 -> if (s.episodes == 1) t("requests.one_episode") else t("requests.episodes", s.episodes)
                    else -> ""
                })
                if (!have && !asked) {
                    row.on = preset?.contains(s.number) ?: (!d.partial || s == open.firstOrNull())
                    // A server without season choice takes the series whole: the boxes follow „Alle Staffeln“.
                    if (d.partial) row.onClick = { row.on = !row.on; syncSelection() } else row.isFocusable = false
                }
                lp(row); made += row to rowH.toInt()
                seasonRows += s to row
            }
            list.set(made)
            for ((v, _) in made) keys(v) { code ->
                code == KeyEvent.KEYCODE_DPAD_DOWN && v === lastRow() && send.requestFocus() ||
                    code == KeyEvent.KEYCODE_DPAD_UP && v === all && qualityFocus()
            }
            y += listH
        } else all = null
        text(textPaint(th.caption, th.ink), x, y + px(44f), iw, text = t("requests.dialog.note"))
        val by = box.bottom - pad - th.buttonHeight
        val cancelW = cancel.widthFor()
        item(send, box.right - pad, by, 0f, th.buttonHeight)
        item(cancel, box.right - pad, by, cancelW, th.buttonHeight)
        syncSelection()
        send.onClick = { submit() }
        cancel.onClick = { page.closeSheet() }
        for (button in listOf(send, cancel)) keys(button) { code ->
            code == KeyEvent.KEYCODE_DPAD_UP && (lastRow()?.requestFocus() ?: qualityFocus())
        }
    }

    private fun lastRow(): View? = seasonRows.lastOrNull { it.second.isFocusable }?.second ?: all

    private fun toggleAll() {
        val on = !(all?.on ?: false)
        for ((s, r) in seasonRows) if (s.status == Availability.UNKNOWN) r.on = on
        syncSelection()
    }

    private fun qualityFocus(): Boolean = quality.getOrNull(if (is4k) 1 else 0)?.requestFocus() == true

    private fun syncSelection() {
        val selected = seasonRows.filter { it.first.status == Availability.UNKNOWN && it.second.on }
        all?.on = open.isNotEmpty() && selected.size == open.size
        send.label = selected.singleOrNull()?.first?.number?.takeIf { d.partial }
            ?.let { t("requests.ask_one_season", it) } ?: t("requests.send")
        val w = send.widthFor()
        val right = box.right - px(34f)
        val y = box.bottom - px(34f) - th.buttonHeight
        resize(send, w)
        move(send, right - w, y)
        move(cancel, right - w - px(16f) - cancel.widthFor(), y)
    }

    override fun first(): View? =
        seasonRows.firstOrNull { it.second.on && it.second.isFocusable }?.second ?: all ?: send

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (i in lines.indices) canvas.drawRect(lines[i], line)
    }

    private fun submit() {
        val series = d.title.kind == MediaKind.SERIES
        val chosen = seasonRows.filter { it.first.status == Availability.UNKNOWN && it.second.on }.map { it.first.number }
        if (series && chosen.isEmpty()) { page.host.main.say(t("requests.choose_season"), 4); return }
        val seasons = chosen.takeIf { series && d.partial }
        page.closeSheet()
        val act = page.host.main
        RequestsRepo.request(act, d.title.kind, d.title.tmdbId, seasons, is4k) { err ->
            act.say(err ?: t("requests.sent", d.title.title), if (err == null) 4 else 6)
            if (err == null) done()
        }
    }

    private companion object {
        /** Seasons shown at once; more scroll inside the list. */
        const val MAX_ROWS = 7
    }
}

/**
 * „Problem melden“ (owner 2026-11-29, H2, draft s4): „Betrifft“ (‹ the whole title / an episode ›, Left/Right), Bild ·
 * Ton · Untertitel · Anderes with what each means, „Notiz hinzufügen · optional, am Handy ›“ (the phone page's field;
 * the words come back here), „Abbrechen“ · „Melden“.
 */
@SuppressLint("ViewConstructor")
class IssueSheet(page: StackPage, from: View?, private val title: RequestTitle, episodes: List<MediaItem>, current: MediaItem?) :
    Sheet(page, from) {
    override val lit = false
    /** What it is about: (season, episode, label); (0, 0) the whole title. */
    private val about: List<Triple<Int, Int, String>> = listOf(Triple(0, 0, t(if (title.kind == MediaKind.SERIES) "requests.report.whole_series" else "requests.report.whole_movie"))) +
        episodes.filter { it.seasonNumber > 0 && it.episodeNumber > 0 }.map { Triple(it.seasonNumber, it.episodeNumber, t("requests.issue.episode", it.seasonNumber, it.episodeNumber)) }
    private var at = current?.let { c -> about.indexOfFirst { it.first == c.seasonNumber && it.second == c.episodeNumber } }?.takeIf { it > 0 } ?: 0
    private val aboutRow: AboutRow
    private val kinds = ArrayList<Pair<IssueKind, CheckRow>>()
    private val note: CheckRow
    private var noteText = ""
    /** The phone page is open for the note: the sheet waits behind it (it would close with its screen). */
    private var waitingNote = false
    override val keepOnHide: Boolean get() = waitingNote
    private val send = TextButton(context, th, t("requests.report.send"), primary = true)
    private val cancel = TextButton(context, th, t("action.cancel"), primary = false)
    private val line = fillPaint(th.divider)
    private val lines = ArrayList<RectF>()

    init {
        measureHole()
        val pad = px(34f)
        val w = px(720f)
        val rowH = px(64f)
        val h = pad + px(78f) + px(18f) + rowH + px(18f) + 4 * rowH + px(18f) + rowH + px(30f) + th.buttonHeight + pad
        place(w, h)
        val x = box.left + pad
        val iw = w - 2 * pad
        text(textPaint(px(32f), th.ink, 700), x, box.top + pad + px(30f), iw, text = t("requests.report.title"))
        text(textPaint(th.caption, th.mutedSurface), x, box.top + pad + px(66f), iw, text = t("requests.report.meta"))
        var y = box.top + pad + px(78f)
        lines += RectF(x, y, x + iw, y + 1)
        y += px(9f)
        aboutRow = item(AboutRow(context, th, t("requests.report.about")), x - px(14f), y, iw + px(28f), rowH)
        aboutRow.value = about[at].third
        aboutRow.arrows = about.size > 1
        keys(aboutRow) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { step(-1); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { step(1); true }
                else -> false
            }
        }
        y += rowH + px(9f)
        lines += RectF(x, y, x + iw, y + 1)
        y += px(9f)
        for ((k, hint) in listOf(IssueKind.VIDEO to "requests.issue.video_hint", IssueKind.AUDIO to "requests.issue.audio_hint",
                IssueKind.SUBTITLES to "requests.issue.subtitles_hint", IssueKind.OTHER to "")) {
            val r = item(CheckRow(context, th, CheckRow.RADIO, RequestText.issueKind(k), if (hint.isEmpty()) "" else t(hint)), x - px(14f), y, iw + px(28f), rowH)
            r.onClick = { kinds.forEach { it.second.on = it.second === r } }
            kinds += k to r
            y += rowH
        }
        y += px(9f)
        lines += RectF(x, y, x + iw, y + 1)
        y += px(9f)
        note = CheckRow(context, th, CheckRow.LINK, t("requests.report.note"), t("requests.report.note_hint"), Glyphs.PHONE).apply { link = true }
        item(note, x - px(14f), y, iw + px(28f), rowH)
        note.onClick = { askNote() }
        val by = box.bottom - pad - th.buttonHeight
        val sw = send.widthFor()
        val cw = cancel.widthFor()
        item(send, box.right - pad - sw, by, sw, th.buttonHeight)
        item(cancel, box.right - pad - sw - px(16f) - cw, by, cw, th.buttonHeight)
        send.onClick = { submit() }
        cancel.onClick = { PhoneDictation.stop(); waitingNote = false; page.closeSheet() }
    }

    private fun step(d: Int) {
        if (about.size < 2) return
        at = (at + d + about.size) % about.size
        aboutRow.value = about[at].third
    }

    /** The note on the phone (H1's dictation path): its words come back to the sheet, which stays open. */
    private fun askNote() {
        val act = page.host.main
        val screen = act.current
        waitingNote = true
        PhoneDictation.await { text ->
            PhoneDictation.stop()
            waitingNote = false
            val onPhone = act.current !== screen
            if (onPhone) act.back()
            // The sheet was closed meanwhile (Back on the phone's page, then on the sheet): the words go nowhere.
            else if (!isAttachedToWindow) return@await
            noteText = text.trim().take(2000)
            note.label = if (noteText.isEmpty()) t("requests.report.note") else t("requests.report.note_added")
            note.hint = if (noteText.isEmpty()) t("requests.report.note_hint") else fit(noteText, textPaint(px(20f), th.ink), px(300f))
            note.invalidate()
            send.requestFocus()
        }
        act.open(ch.pburkhalter.navitv.nav.Routes.phone(ch.pburkhalter.navitv.api.WebSetup.ANCHOR_NOTE))
    }

    override fun first(): View = kinds.first().second

    /** Closed while the phone page waits for the note: the phone page's field goes again. */
    override fun onClosed() {
        if (waitingNote) PhoneDictation.stop()
        waitingNote = false
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (i in lines.indices) canvas.drawRect(lines[i], line)
    }

    private fun submit() {
        val kind = kinds.firstOrNull { it.second.on }?.first
        val act = page.host.main
        if (kind == null) { act.say(t("requests.report.choose"), 4); kinds.first().second.requestFocus(); return }
        val (season, episode, _) = about[at]
        PhoneDictation.stop()
        waitingNote = false
        page.closeSheet()
        RequestsRepo.report(act, title.kind, title.tmdbId, kind, season, episode, noteText) { err ->
            act.say(err ?: t("requests.reported_done"), if (err == null) 4 else 6)
        }
    }
}

/** „Betrifft    ‹ Staffel 2, Folge 4 ›“ (s4): the label, the value at the right with arrows when there is a choice. */
@SuppressLint("ViewConstructor")
class AboutRow(ctx: Context, th: Theme, private val label: String) : FocusItem(ctx, th) {
    var value = ""
        set(v) { if (v == field) return; field = v; contentDescription = "$label $v"; invalidate() }
    var arrows = false
    private val text = textPaint(th.bodyLarge, th.ink, 600)
    private val valuePaint = textPaint(th.bodyLarge, th.ink, 400, Paint.Align.RIGHT)
    private val focusFill = fillPaint(th.focusSolid ?: th.primary)

    override fun sized() { radius = box.height() / 2 }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        if (focused) canvas.drawRoundRect(r, radius, radius, focusFill)
        val c = if (focused && th.focusSolid != null) th.focusInk else th.ink
        if (text.color != c) { text.color = c; valuePaint.color = c }
        val base = r.centerY() + text.textSize * 0.36f
        canvas.drawText(label, r.left + th.px(26f), base, text)
        val end = r.right - th.px(26f)
        if (!arrows) { canvas.drawText(value, end, base, valuePaint); return }
        canvas.drawText("›", end, base, valuePaint)
        val vEnd = end - th.px(30f)
        canvas.drawText(value, vEnd, base, valuePaint)
        canvas.drawText("‹", vEnd - valuePaint.measureText(value) - th.px(16f), base, valuePaint)
    }
}

/**
 * A title the library does not have, as the request service shows it (owner 2026-11-29, H2: a search hit's OK): the
 * poster at the right, the title, „Film · 2024“ with its state, the overview, and the bar: „+ Anfragen“ (series with
 * seasons missing: „Fehlende Staffeln anfragen“), else „Meine Anfragen ›“ for what is on its way; „Trailer“ beside it
 * when the service knows one (owner 2026-12-05: in the display language, else the original's or English; YouTube's app).
 */
@SuppressLint("ViewConstructor")
class RequestTitlePage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading("", t("requests.page.subtitle"), subBase = 215f)
    private val textW = contentW - px(POSTER_W + 60f)
    private val heroTitle = text(textPaint(th.hero, th.ink, 700), m, px(347f), textW)
    private val meta = metaLine(th, m, px(391f), textW, th.bodyLarge, th.muted)
    /** Three lines: a fourth would touch the bar (live 2026-11-29, Seerr's long German overviews). */
    private val overview = text(textPaint(th.bodyLarge, th.ink), m, px(443f), textW, maxLines = 3)
    private val bar = ActionBar(this, th, m, px(BAR_Y))
    private val poster = MediaCard(context, th, MediaCard.PICTURE)
    private var title: RequestTitle? = null
    private var details: RequestDetails? = null
    private var trailer: String? = null
    private var req = 0
    private var askedChanges = -1

    init {
        put(poster, right - px(POSTER_W), px(250f), px(POSTER_W), px(POSTER_W * 1.5f))
        poster.isFocusable = false
    }

    override val art: String? get() = title?.backdrop?.let { ThemeArt.artOf(th, it) } ?: th.pages["watch"]

    override fun defaultFocus(): View? = bar.first() ?: backItem

    override fun onShown() { if (askedChanges != RequestsRepo.changes) title?.let { load(it) } }

    fun bind(r: RequestTitle) {
        title = r
        details = null
        trailer = null
        head.first.text = t(if (r.kind == MediaKind.SERIES) "series_details.title" else "details.title")
        heroTitle.text = r.title
        overview.text = r.overview.orEmpty()
        facts(r)
        bar.reset()
        actions()
        poster.loadPicture(r.poster, px(POSTER_W).toInt(), px(POSTER_W * 1.5f).toInt()) { poster.image = it }
        host.artChanged(this)
        load(r)
        RequestsRepo.trailer(act, r.kind, r.tmdbId) { url ->
            if (title?.key != r.key || url == null) return@trailer
            trailer = url
            actions()
        }
    }

    private fun load(r: RequestTitle) {
        req++
        val k = req
        askedChanges = RequestsRepo.changes
        RequestsRepo.details(act, r.kind, r.tmdbId) { d ->
            if (k != req || d == null) return@details
            details = d
            title = d.title
            heroTitle.text = d.title.title
            d.title.overview?.let { overview.text = it }
            facts(d.title)
            actions()
        }
    }

    private fun facts(r: RequestTitle) {
        val chip = RequestText.chip(r)
        meta.set(listOfNotNull(MetaPart.Text(RequestText.kindYear(r)), if (chip.action) null else MetaPart.Chip(chip.label, chip.icon)))
    }

    private fun actions() {
        val r = title ?: return
        val d = details
        val missing = d != null && d.seasons.any { it.status == Availability.UNKNOWN }
        val primary = when {
            r.kind == MediaKind.SERIES && missing && r.status != Availability.UNKNOWN ->
                ActionBar.Action(Glyphs.PLUS, t("requests.action.ask_missing"), primary = true) { ask() }
            r.status == Availability.UNKNOWN -> ActionBar.Action(Glyphs.PLUS, t("requests.action.request"), primary = true) { ask() }
            else -> ActionBar.Action(Glyphs.CHEVRON, t("requests.action.mine"), primary = true) { openMine(act) }
        }
        bar.set(listOfNotNull(primary, trailerAction(act, bar.first(), emptyList(), listOfNotNull(trailer))), emptyList())
    }

    private fun ask() {
        val d = details ?: return act.say(t("requests.loading"), 3)
        openSheet(RequestSheet(this, bar.first(), d) { title?.let { load(it) } })
    }

    private companion object {
        const val POSTER_W = 320f
        const val BAR_Y = 560f
    }
}

/** Ansehen → Anfragen → Meine Anfragen (a request's „Meine Anfragen ›“). */
internal fun openMine(act: ch.pburkhalter.navitv.host.PageActivity) {
    RequestsSection.nextTab = RequestsSection.MINE
    act.navigate("requests")
}

/**
 * The request parts of a library title's details (owner 2026-11-29, H2, draft c1-mehr), on [libraryView]'s details: a
 * series' „Fehlende Staffeln anfragen“ while a season is missing (aired or to come), a film's „+ 4K anfragen“ when the
 * server offers 4K and has no 4K version, and „⚠ Problem melden“ (the library has the title; the service knows it). A
 * library title never gets „+ Anfragen“: that is for the titles only the service knows ([RequestTitlePage]). Empty
 * without a ready service or a TMDB number.
 */
internal fun requestActions(page: StackPage, item: MediaItem, d: RequestDetails?, from: () -> View?, done: () -> Unit,
                            episodes: () -> List<MediaItem> = { emptyList() }, current: () -> MediaItem? = { null }): List<ActionBar.Action> {
    d ?: return emptyList()
    val out = ArrayList<ActionBar.Action>()
    if (item.kind == MediaKind.SERIES) {
        if (d.seasons.any { it.status == Availability.UNKNOWN }) out += ActionBar.Action(Glyphs.PLUS, t("requests.action.ask_missing")) {
            page.openSheet(RequestSheet(page, from(), d, done = done))
        }
    } else if (d.can4k && d.title.status4k == Availability.UNKNOWN) {
        out += ActionBar.Action(Glyphs.PLUS, t("requests.action.request_4k")) {
            page.openSheet(RequestSheet(page, from(), d, only4k = true, done = done))
        }
    }
    if (d.mediaId > 0) out += ActionBar.Action(Glyphs.WARN, t("requests.action.report")) {
        page.openSheet(IssueSheet(page, from(), d.title, episodes(), current()))
    }
    return out
}

/**
 * The request service's view of a library title, corrected by the library (owner 2026-11-29: Seerr's scan lags behind
 * the library's): what the library has is there whatever the service says. A film is available; every season with
 * episodes in the library ([have]) is; a series is partly available while a season that has aired is missing, else
 * available.
 */
internal fun libraryView(d: RequestDetails, have: Set<Int> = emptySet()): RequestDetails {
    val seasons = d.seasons.map { s ->
        if (s.number in have && s.status != Availability.AVAILABLE) RequestSeason(s.number, s.episodes, Availability.AVAILABLE, s.airDate) else s
    }
    val now = System.currentTimeMillis()
    val status = if (d.title.kind == MediaKind.SERIES && seasons.any { it.status != Availability.AVAILABLE && it.airDate <= now })
        Availability.PARTIAL else Availability.AVAILABLE
    val t = d.title
    return RequestDetails(RequestTitle(t.kind, t.tmdbId, t.title, t.year, t.overview, t.poster, t.backdrop, status, t.status4k, t.progress,
        t.libraryId), seasons, d.can4k, d.partial, d.mediaId)
}

/** The request service's view of a library title (its TMDB number), when it is ready; [cb] null otherwise. */
internal fun requestDetails(page: StackPage, item: MediaItem, cb: (RequestDetails?) -> Unit) {
    if (item.tmdbId <= 0 || !RequestsRepo.ready() || item.kind != MediaKind.MOVIE && item.kind != MediaKind.SERIES) return cb(null)
    RequestsRepo.details(page.host.main, item.kind, item.tmdbId, cb)
}

/** The season cards a series' details add for what the library lacks (c1: „Fehlt“, „Demnächst“, asked ones). */
internal fun missingSeasons(d: RequestDetails?, have: Set<Int>): List<RequestSeason> =
    d?.seasons.orEmpty().filter { it.number !in have && it.status != Availability.AVAILABLE }
