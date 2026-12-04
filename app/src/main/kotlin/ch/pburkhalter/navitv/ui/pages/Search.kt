package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.content.SearchRepo
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.CoverGrid
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.ScrollList
import ch.pburkhalter.navitv.ui.kit.SlotText
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.stack.StackScreen
import ch.pburkhalter.navitv.ui.kit.designWidth
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.fit
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint

/**
 * Suche (design 16 search, 42 no hits, 54 results; the header's search tool opens it): the query
 * field, the on-screen keyboard (A–Z, 0–9, Leerzeichen, Löschen; a hardware keyboard types too), and on the right the
 * recent searches — while a query is typed, its hits from media, music and the home instead (live: [SearchRepo] asks
 * 300 ms after the last key, older answers are dropped). OK on a hit opens it in this page's stack (a movie's details, a
 * series' episodes, an album, a room, a device); "Alle Treffer" shows them as cards (54).
 */
class SearchScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "search"

    init { begin(SearchPage(this)) }
}

/** The query field (render.py `search`: 920 × 82, '#ffffff99', radius 18): ⌕, the query or the hint, a caret. */
@SuppressLint("ViewConstructor")
class SearchField(ctx: Context, private val th: Theme) : View(ctx) {
    var query = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    /** The keyboard has the focus: the caret shows where the next letter goes. */
    var typing = false
        set(v) { if (v == field) return; field = v; invalidate() }
    private val bg = fillPaint(th.focusFill)
    private val text = textPaint(th.bodyLarge, th.ink, 600)
    private val hint = textPaint(th.bodyLarge, th.muted)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2.5f); strokeCap = Paint.Cap.ROUND; color = th.muted
    }
    private val caret = fillPaint(th.ink)
    private val r = RectF()
    private val hintText = t("search.hint")
    /** Listening (H1, draft h1-sprachsuche): the microphone, „Ich höre zu …“ over the words so far, the loudness bars. */
    var listening = false
        set(v) { if (v == field) return; field = v; levels.fill(0f); invalidate() }
    private val levels = FloatArray(BARS)
    private val small = textPaint(th.caption, th.ink, 600)
    private val listenText = t("search.listening")
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2.5f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = th.ink }
    private val micPath = android.graphics.Path()

    /** The loudness now (0..1): the bars move one step on. */
    fun level(v: Float) {
        System.arraycopy(levels, 1, levels, 0, BARS - 1)
        levels[BARS - 1] = v
        invalidate()
    }

    init { isFocusable = false }

    override fun onDraw(canvas: Canvas) {
        r.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(r, th.fieldRadius, th.fieldRadius, bg)
        if (listening) { drawListening(canvas); return }
        // render.py: "⌕   …" at x + 30, baseline + 53; the glyph drawn as the header's magnifier, smaller.
        val base = th.px(53f)
        val cx = th.px(39f)
        val cy = base - th.px(9f)
        canvas.drawCircle(cx - th.px(1.5f), cy - th.px(1.5f), th.px(6f), stroke)
        canvas.drawLine(cx + th.px(3f), cy + th.px(3f), cx + th.px(8f), cy + th.px(8f), stroke)
        val x = th.px(30f) + designWidth("⌕   ", th.bodyLarge)
        if (query.isEmpty()) canvas.drawText(hintText, x, base, hint)
        else canvas.drawText(fit(query, text, width - x - th.px(40f)), x, base, text)
        if (typing) {
            // After the query; before the hint while there is none.
            val cxr = if (query.isEmpty()) x - th.px(8f) else x + minOf(text.measureText(query), width - x - th.px(40f)) + th.px(3f)
            canvas.drawRect(cxr, base - th.bodyLarge * 0.8f, cxr + th.px(2.5f), base + th.px(4f), caret)
        }
    }

    private fun drawListening(canvas: Canvas) {
        micPath.rewind()
        micGlyph(micPath, th.px(39f), height / 2f, th.px(1f))
        canvas.drawPath(micPath, ink)
        val x = th.px(76f)
        canvas.drawText(listenText, x, th.px(31f), small)
        if (query.isNotEmpty()) canvas.drawText(fit(query, text, width - x - th.px(200f)), x, th.px(64f), text)
        val cxr = x + minOf(text.measureText(query), width - x - th.px(200f)) + th.px(3f)
        canvas.drawRect(cxr, th.px(64f) - th.bodyLarge * 0.8f, cxr + th.px(2.5f), th.px(68f), caret)
        // Nine bars at the right, 6 wide and 10 apart, as loud as the last moments.
        val w = th.px(6f)
        val cy = height / 2f
        var bx = width - th.px(42f) - BARS * th.px(16f)
        for (v in levels) {
            val h = th.px(8f) + v * th.px(28f)
            canvas.drawRoundRect(bx, cy - h / 2, bx + w, cy + h / 2, w / 2, w / 2, bar)
            bx += th.px(16f)
        }
    }

    override fun hasOverlappingRendering() = false

    private companion object {
        const val BARS = 9
    }
}

/** The search view (16 / 42): field, keyboard, recent searches or the query's hits. */
@SuppressLint("ViewConstructor")
class SearchPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("search.title"), "")
    private val field = put(SearchField(context, th), m, px(275f), px(920f), px(82f))
    private val letters = (('A'..'Z') + ('0'..'9')).map { it.toString() }
    private val letterKeys = letters.mapIndexed { i, k ->
        item(KeyButton(context, th, k, inkAlpha(th, 0x16), th.focusFill, th.bodyLarge, th.keyRadius), m + (i % 9) * px(102f), px(390f) + (i / 9) * px(94f), px(86f), px(76f))
            .apply { onClick = { type(k) } }
    }
    // The bottom row (h1): Leerzeichen · Löschen · Sprechen.
    private val space = item(KeyButton(context, th, t("search.space"), th.calm, th.focusFill, th.body, th.keyRadius), m, px(780f), px(392f), px(76f))
    private val delete = item(KeyButton(context, th, t("search.delete"), th.calm, th.focusFill, th.body, th.keyRadius, backspace = true),
        m + px(408f), px(780f), px(290f), px(76f))
    private val speak = item(KeyButton(context, th, t("search.speak"), th.calm, th.focusFill, th.body, th.keyRadius, mic = true),
        m + px(714f), px(780f), px(188f), px(76f))
    private val voice = VoiceInput(act, object : VoiceInput.Listener {
        override fun listening(on: Boolean) = listeningUi(on)
        override fun partial(text: String) { field.query = text }
        override fun level(v: Float) = field.level(v)
        override fun done(text: String?, cancelled: Boolean) {
            if (text == null && !cancelled) act.say(t("search.voice.none"), 4)
            heard(text)
        }
    })
    private val rightX = right - px(648f)
    private val listTitle = text(textPaint(th.section, th.ink, 700), rightX, px(300f), px(648f))
    private val pad = rimPad(th)
    private val list = ScrollList(context)
    private val emptyHero = text(textPaint(th.displaySmall, th.ink, 700), rightX, px(380f), px(648f))
    private val emptyText = text(textPaint(th.body, th.muted), rightX, px(430f), px(648f), maxLines = 2)
    private val recentRows = ArrayList<ListRow>()
    private val hitRows = ArrayList<ListRow>()
    private val allRow = ListRow(context, th, th.calm, th.body).apply { link = true; onClick = { showAll() } }
    private var query = ""
    private var results: SearchRepo.Results? = null
    private val session = SearchRepo.Session(act) { r -> show(r) }
    /** Anfragen's search (H2, s2): the request service's titles only; Back hands the query to Entdecken. */
    private var forRequests: ((String) -> Unit)? = null
    /** „Nicht in der Bibliothek“ above the titles the library lacks (H2). */
    private val missingHead = SlotText(context, textPaint(th.body, th.muted, 600), px(62f), rimPad(th).toFloat())
    /** What the list shows now (recent searches or hits), so it is rebuilt only when that changes. */
    private var shownKey = ""

    init {
        put(list, rightX - pad, px(335f) - pad, px(648f) + 2 * pad, px(CONTENT_BOTTOM - 335f) + 2 * pad)
        space.onClick = { type(" ") }
        delete.onClick = { erase() }
        speak.onClick = { speak() }
        // The caret shows while the keyboard has the focus.
        val keyboard = letterKeys + space + delete + speak
        keyboard.forEach { k -> k.onFocusChangeListener = OnFocusChangeListener { _, _ -> post { field.typing = keyboard.any { it.isFocused } } } }
        // Right from the keyboard's last column goes to the list (its first row), never geometrically into the middle.
        keyboard.filterIndexed { i, _ -> i % 9 == 8 || i >= letterKeys.size }.forEach { k ->
            keys(k) { code -> code == KeyEvent.KEYCODE_DPAD_RIGHT && k !== space && k !== delete && list.first()?.requestFocus() == true }
        }
        listRecent()
    }

    override val art: String? get() = th.pages["search"] ?: th.pages["settings"]

    override fun defaultFocus(): View = letterKeys[0]

    override fun onShown() {
        // Back from a hit: the recent searches may have a new first entry; an unfinished query asks again.
        if (query.isEmpty()) listRecent()
        else if (results?.done != true) session.query(query)
    }

    override fun onHidden() {
        session.cancel()
        voice.cancel()
        forRequests?.invoke(query)
    }

    /**
     * This keyboard for Anfragen (H2, s2): only the request service is asked (every title it finds, with its state);
     * [done] gets the query when the page goes (Entdecken shows its hits).
     */
    fun forRequests(q: String, done: (String) -> Unit) {
        forRequests = done
        session.requestsOnly = true
        head.first.text = t("requests.search.title")
        head.second.text = t("requests.search.subtitle")
        query = q
        if (q.isEmpty()) { field.query = ""; listRecent() } else changed()
    }

    /** Back while listening: nothing is searched, the query before comes back. */
    override fun dismiss(): Boolean {
        if (!voice.active) return false
        voice.cancel()
        return true
    }

    /** A hardware keyboard (or the emulator's) types into the field too; listening, OK ends and nothing else moves. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (voice.active) {
            val code = event.keyCode
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) return super.dispatchKeyEvent(event)
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && (code == KeyEvent.KEYCODE_DPAD_CENTER ||
                    code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER)) voice.finish()
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.keyCode == KeyEvent.KEYCODE_DEL) { erase(); return true }
            val c = event.unicodeChar
            if (c > 0 && (Character.isLetterOrDigit(c) || c == ' '.code)) { type(String(Character.toChars(c))); return true }
        }
        return super.dispatchKeyEvent(event)
    }

    /** A key: letters are written as a name would be (capital at the start of a word). */
    private fun type(k: String) {
        if (k == " " && (query.isEmpty() || query.endsWith(" "))) return
        val start = query.isEmpty() || query.endsWith(" ")
        query += if (start) k.uppercase() else k.lowercase()
        changed()
    }

    /** „Sprechen“: the box listens, or the phone page's field takes the words (no recognizer or no microphone). */
    private fun speak() = voice.listen {
        PhoneDictation.await { text ->
            PhoneDictation.stop()
            if (act.current?.let { it !is SearchScreen } == true) act.back()
            heard(text)
        }
        act.open(ch.pburkhalter.navitv.nav.Routes.phone(ch.pburkhalter.navitv.api.WebSetup.ANCHOR_SEARCH))
    }

    private fun listeningUi(on: Boolean) {
        field.listening = on
        val a = if (on) DIM else 1f
        for (k in letterKeys + space + delete) k.alpha = a
        if (on) { field.query = ""; speak.requestFocus() }
    }

    /** The words heard (null: nothing; the query stays as it was): they are the query, as if typed. */
    private fun heard(text: String?) {
        if (text == null) { field.query = query; return }
        query = text.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        changed()
    }

    private fun erase() {
        if (query.isEmpty()) return
        query = query.dropLast(1)
        changed()
    }

    private fun changed() {
        field.query = query
        if (query.isBlank()) { query = ""; field.query = ""; session.query(""); return }
        // Until the hits come, the list keeps what it shows; the title says the search runs.
        if (results == null || results?.query.isNullOrEmpty()) { listTitle.text = t("search.searching"); hideEmpty() }
        session.query(query)
    }

    private fun hideEmpty() { emptyHero.text = ""; emptyText.text = "" }

    /** The recent searches ("Zuletzt gesucht"), or a line when there are none yet. */
    private fun listRecent() {
        results = null
        listTitle.text = t("search.recent")
        hideEmpty()
        // Read once on a worker (at once after that); typed meanwhile: the hits own the list.
        SearchRepo.recent(act) { recent -> if (results == null && query.isEmpty()) bindRecent(recent) }
    }

    private fun bindRecent(recent: List<String>) {
        if (recent.isEmpty()) emptyText.text = t("search.no_recent").also { emptyHero.text = "" }
        val key = "recent:" + recent.joinToString("\u0000")
        if (key == shownKey) return
        shownKey = key
        val f = act.root.findFocus()
        // The hits the focus was on go away: it moves to the first recent search, else to the keyboard.
        if (f != null && f.parent === list) post { if (isShown) (list.first() ?: letterKeys[0]).requestFocus() }
        list.set(recent.mapIndexed { i, q ->
            val r = recentRows.getOrNull(i) ?: row(0f, divided = true).also { recentRows += it }
            r.title = q; r.value = ""; r.payload = q
            r.loadPicture(null, 0, 0) { r.image = it }
            r to px(105f).toInt()
        })
    }

    private fun row(thumb: Float, divided: Boolean = false) = ListRow(context, th, th.calm, th.body, thumb, divided = divided).also { r ->
        r.link = true
        r.layoutParams = android.view.ViewGroup.LayoutParams(px(648f).toInt() + 2 * pad, px(84f).toInt() + 2 * pad)
        r.onClick = { picked(r) }
        // A long OK on a title: its options (owner 2026-11-29, D1); on anything else it is OK.
        r.onLongPress = { (r.payload as? SearchRepo.Hit)?.media?.let { showOptions(this, r, it) {} } ?: picked(r) }
    }

    private fun show(res: SearchRepo.Results) {
        if (res.query.isEmpty()) { listRecent(); return }
        // A partial answer with nothing yet keeps the old hits on screen (no flicker while typing).
        if (res.hits.isEmpty() && !res.done) return
        results = res
        val f = act.root.findFocus()
        val listFocused = f != null && f.parent === list
        if (res.hits.isEmpty()) {
            listTitle.text = ""
            // Nothing found because a source could not be asked (the library down): why, not „Prüfe die Schreibweise“.
            emptyHero.text = if (res.failures.isEmpty()) t("search.no_hits") else t("error.hero")
            emptyText.text = if (res.failures.isEmpty()) t("search.no_hits_text") else res.failures.joinToString(" ")
            shownKey = "none"
            list.set(emptyList())
            if (listFocused) letterKeys[0].requestFocus()
            return
        }
        hideEmpty()
        listTitle.text = if (res.hits.size == 1) t("search.one_hit") else t("search.n_hits", res.hits.size)
        // The library's own hits first; the titles it lacks after „Nicht in der Bibliothek“ (H2).
        val own = res.hits.filter { it.request == null }.take(MAX_ROWS)
        val missing = res.hits.filter { it.request != null }.take(MAX_REQUEST_ROWS)
        val shown = own + missing
        val key = res.query + ":" + shown.joinToString("\u0000") { it.title + it.what + (it.request?.status ?: "") }
        if (key == shownKey) return
        shownKey = key
        val rows = ArrayList<Pair<View, Int>>()
        shown.forEachIndexed { i, h ->
            if (h.request != null && i == own.size && forRequests == null) {
                missingHead.text = t("search.not_in_library")
                missingHead.layoutParams = android.view.ViewGroup.LayoutParams(px(648f).toInt() + 2 * pad, px(80f).toInt())
                rows += missingHead to px(80f).toInt()
            }
            val r = hitRows.getOrNull(i) ?: row(px(134f)).also { hitRows += it }
            r.title = h.title
            r.value = h.what
            r.payload = h
            r.chip = h.request?.let { RequestText.chip(it) }
            // A request's chip says where OK leads („Anfragen ›“); the row's own › would say it twice.
            r.link = h.request == null
            r.loadPicture(h.image, px(134f).toInt(), px(76f).toInt()) { r.image = it }
            rows += r to px(105f).toInt()
        }
        allRow.title = t("search.show_all")
        allRow.layoutParams = android.view.ViewGroup.LayoutParams(px(648f).toInt() + 2 * pad, px(84f).toInt() + 2 * pad)
        list.set(if (own.isEmpty() || forRequests != null) rows else rows + (allRow to px(105f).toInt()))
        // A focused row that stays keeps the focus (the list keeps it in place); one that went hands it to the first hit.
        if (listFocused && f?.parent !== list) list.first()?.requestFocus()
    }

    /** The hits' pictures come back (the list is no recycling view). */
    override fun reloadPictures() {
        for (r in hitRows) (r.payload as? SearchRepo.Hit)?.let { h -> r.loadPicture(h.image, px(134f).toInt(), px(76f).toInt()) { r.image = it } }
    }

    private fun picked(r: ListRow) {
        when (val p = r.payload) {
            is String -> { query = p; changed() }
            is SearchRepo.Hit -> { SearchRepo.remember(act, query); openHit(host, p) }
        }
    }

    /** The hits as cards (54). */
    private fun showAll() {
        val res = results ?: return
        SearchRepo.remember(act, query)
        host.push(host.page(SearchResultsPage::class.java) { SearchResultsPage(host) }.also { it.bind(res) })
    }

    companion object {
        /** Hits listed beside the keyboard; "Alle Treffer" shows every one as a card. */
        private const val MAX_ROWS = 12
        /** Titles the library lacks, after them (H2); Anfragen's own search lists this many. */
        private const val MAX_REQUEST_ROWS = 12
        /** The keys while listening (h1: faded behind the field). */
        private const val DIM = 0.4f
    }
}

/** A hit opens where it lives: a movie's details, a series' episodes, an album or artist, a room or a device. */
internal fun openHit(host: StackHost, h: SearchRepo.Hit) {
    h.request?.let { return openRequestTitle(host, it) }
    h.media?.let { return openItem(host, it) }
    h.music?.let { return openMusic(host, it) }
    val room = h.room ?: return
    val device = h.device ?: room.entityIds.singleOrNull()
    if (device != null) host.push(host.page(ControlPage::class.java) { ControlPage(host) }.also { it.bind(room, device) })
    else host.push(host.page(RoomPage::class.java) { RoomPage(host) }.also { it.bind(room) })
}

/**
 * The hits as cards (54, render.py `grid`): "Suchergebnisse", "Suche · Echo", "1 Treffer", 16:10 cards five a row like
 * the design ([CoverGrid]).
 */
@SuppressLint("ViewConstructor")
class SearchResultsPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("search.results"), "")
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(310f), contentW)
    private val covers: CoverGrid<MediaCard>
    private val grid: RecyclingGrid<MediaCard>
    private var hits: List<SearchRepo.Hit> = emptyList()

    init {
        // render.py "grid": 200 px tall cards from y 350, rows 270 apart.
        covers = CoverGrid(this, th, px(350f), px(200f), px(70f), { MediaCard(context, th).also { c ->
            c.onClick = { (c.payload as? SearchRepo.Hit)?.let { openHit(host, it) } }
            c.onLongPress = { (c.payload as? SearchRepo.Hit)?.let { h -> h.media?.let { showOptions(this, c, it) {} } ?: openHit(host, h) } }
        } }) { c, i -> bindCell(c, i) }
        grid = covers.grid
    }

    override val art: String? get() = th.pages["search"] ?: th.pages["settings"]

    override val content: Recycling get() = grid

    override fun defaultFocus(): View? = grid.cellFor(grid.focusIndex)?.takeIf { grid.ready() } ?: backItem

    fun bind(r: SearchRepo.Results) {
        hits = r.hits
        head.second.text = t("path", t("search.title"), r.query)
        rowTitle.text = if (hits.size == 1) t("search.one_hit") else t("search.n_hits", hits.size)
        grid.setCount(hits.size, keepFocus = false)
        grid.rebind()
    }

    private fun bindCell(c: MediaCard, i: Int) {
        val h = hits.getOrNull(i)
        c.payload = h
        c.title = h?.let { "${it.title} · ${it.what}" }.orEmpty()
        c.progress = -1f
        c.loadPicture(h?.image ?: th.tileArtUrl(i), covers.cellW.toInt(), covers.cellH.toInt()) { c.image = it }
    }
}
