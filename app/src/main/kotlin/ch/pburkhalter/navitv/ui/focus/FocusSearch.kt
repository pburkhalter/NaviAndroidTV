package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.SearchRepo
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.PhoneDictation
import ch.pburkhalter.navitv.ui.pages.RequestText
import ch.pburkhalter.navitv.ui.pages.VoiceInput
import ch.pburkhalter.navitv.ui.pages.openHit
import ch.pburkhalter.navitv.ui.pages.showOptions
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.stack.StackScreen

/** Fokus's Suche (docs/designs/fokus/suche.png). */
internal fun focusSearch(act: PageActivity, th: Theme): Screen = FocusSearchScreen(act, th)

class FocusSearchScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "search"

    init { begin(FocusSearchPage(this)) }
}

/**
 * Suche in Fokus: at the left the query as big text over a hairline, a quiet keyboard (a–z, ä ö ü, 0–9, Leerzeichen,
 * Löschen, Sprechen) and the recent searches as pills; at the right the hits as pictures, grouped — titles of the
 * library and the request service as posters, music as squares, the home's rooms and devices as pills. Data and timing
 * are Klar's ([SearchRepo.Session]: asked after the last key, older answers dropped); OK on a hit opens it in this
 * page's stack, a long OK on a title its options.
 */
@SuppressLint("ViewConstructor")
class FocusSearchPage(host: StackHost) : StackPage(host) {
    private val keyW = px(80f)
    private val keyH = px(70f)
    private val gap = px(10f)
    private val field = text(textPaint(px(52f), th.ink, 400), m, px(205f), px(620f))
    private val caret = put(Bar(context, th.ink), m, px(160f), px(3f), px(56f))
    private val letters = "abcdefghijklmnopqrstuvwxyzäöü0123456789".map { it.toString() }
    private val letterKeys = letters.mapIndexed { i, k ->
        item(FKey(context, th, k), m + (i % COLS) * (keyW + gap), px(KEYS_TOP) + (i / COLS) * (keyH + gap), keyW, keyH).apply { onClick = { type(k) } }
    }
    private val bottomY = px(KEYS_TOP) + ((letters.size + COLS - 1) / COLS) * (keyH + gap)
    private val space = item(FKey(context, th, t("search.space")), m, bottomY, 3 * keyW + 2 * gap, keyH)
    private val delete = item(FKey(context, th, t("search.delete")), m + 3 * (keyW + gap), bottomY, 2 * keyW + gap, keyH)
    private val speak = item(FKey(context, th, t("search.speak")), m + 5 * (keyW + gap), bottomY, 2 * keyW + gap, keyH)
    private val recentTitle = text(textPaint(px(21f), th.muted, 500), m, bottomY + keyH + px(56f), px(620f), text = t("search.recent"))
    private val recentPills = ArrayList<FButton>()
    private val recentTop = bottomY + keyH + px(76f)

    private val rightX = m + px(RIGHT_X)
    private val rightW = right - rightX
    private val hint = text(textPaint(px(24f), th.muted, 300), rightX, px(190f), rightW, maxLines = 2)
    private val groups: List<Group>
    private var query = ""
    private var results: SearchRepo.Results? = null
    private val session = SearchRepo.Session(act) { r -> show(r) }
    private var shownKey = ""
    private val voice = VoiceInput(act, object : VoiceInput.Listener {
        override fun listening(on: Boolean) {
            val a = if (on) 0.4f else 1f
            for (k in letterKeys + space + delete) k.alpha = a
            if (on) { field.text = ""; speak.requestFocus() }
        }
        override fun partial(text: String) { field.text = text }
        override fun level(v: Float) {}
        override fun done(text: String?, cancelled: Boolean) {
            if (text == null && !cancelled) act.say(t("search.voice.none"), 4)
            heard(text)
        }
    })

    override val crumb: String get() = t("search.title")

    /** The colour field of the hit in focus (none while the keyboard has it). */
    private var focusedArt: String? = null
    override val art: String? get() = focusedArt

    init {
        put(Bar(context, (th.ink and 0x00FFFFFF) or 0x40000000), m, px(226f), px(620f), px(2f))
        groups = listOf(
            Group(t("search.group.titles"), POSTER_W, POSTER_H, true),
            Group(t("search.group.music"), SQUARE, SQUARE, true),
            Group(t("search.group.home"), 0f, 0f, false),
        )
        space.onClick = { type(" ") }
        delete.onClick = { erase() }
        speak.onClick = { speak() }
        val keyboard = letterKeys + space + delete + speak
        keyboard.forEach { k -> k.onFocusChangeListener = OnFocusChangeListener { _, _ -> post { caret.visibility = if (keyboard.any { it.isFocused }) VISIBLE else INVISIBLE } } }
        // Right from the keyboard's last column goes to the first hit, never geometrically into the middle of them.
        keyboard.filterIndexed { i, _ -> i % COLS == COLS - 1 || i >= letterKeys.size }.forEach { k ->
            keys(k) { code -> code == KeyEvent.KEYCODE_DPAD_RIGHT && k !== space && k !== delete && firstHit()?.requestFocus() == true }
        }
        layoutGroups()
        listRecent()
        updateField()
    }

    override fun defaultFocus(): View = letterKeys[0]

    override fun onShown() {
        if (query.isEmpty()) listRecent() else if (results?.done != true) session.query(query)
    }

    override fun onHidden() {
        session.cancel()
        voice.cancel()
    }

    override fun dismiss(): Boolean {
        if (!voice.active) return false
        voice.cancel()
        return true
    }

    /** A hardware keyboard types too; while listening OK ends it and nothing else moves. */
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

    private fun type(k: String) {
        if (k == " " && (query.isEmpty() || query.endsWith(" "))) return
        val start = query.isEmpty() || query.endsWith(" ")
        query += if (start) k.uppercase() else k.lowercase()
        changed()
    }

    private fun erase() {
        if (query.isEmpty()) return
        query = query.dropLast(1)
        changed()
    }

    private fun speak() = voice.listen {
        PhoneDictation.await { text ->
            PhoneDictation.stop()
            if (act.current?.let { it !is FocusSearchScreen } == true) act.back()
            heard(text)
        }
        act.open(ch.pburkhalter.navitv.nav.Routes.phone(ch.pburkhalter.navitv.api.WebSetup.ANCHOR_SEARCH))
    }

    private fun heard(text: String?) {
        if (text == null) { updateField(); return }
        query = text.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
        changed()
    }

    private fun changed() {
        if (query.isBlank()) query = ""
        updateField()
        session.query(query)
        if (query.isNotEmpty() && results == null) hint.text = t("search.searching")
    }

    /** The query, the caret right after it. */
    private fun updateField() {
        field.text = query
        caret.translationX = field.paint.measureText(query) + px(4f)
    }

    private fun listRecent() {
        results = null
        shownKey = ""
        for (g in groups) g.bind(emptyList())
        hint.text = t("search.subtitle")
        SearchRepo.recent(act) { recent -> if (query.isEmpty()) bindRecent(recent) }
    }

    /** The recent searches as pills under the keyboard (wrapping); OK types them. */
    private fun bindRecent(recent: List<String>) {
        recentTitle.visibility = if (recent.isEmpty()) INVISIBLE else VISIBLE
        var x = m
        var y = recentTop
        val shown = recent.take(MAX_RECENT)
        shown.forEachIndexed { i, q ->
            val p = recentPills.getOrNull(i) ?: item(FButton(context, th, ""), 0f, 0f, px(10f), px(PILL_H)).also { b ->
                recentPills += b
                b.onClick = { (b.payload as? String)?.let { query = it; changed() } }
            }
            p.label = q
            p.payload = q
            val w = p.wantedWidth(px(PILL_H)) - 2 * p.pad
            if (x + w > m + px(620f)) { x = m; y += px(PILL_H) + px(12f) }
            move(p, x, y)
            resize(p, w)
            p.visibility = VISIBLE
            x += w + px(12f)
        }
        for (i in shown.size until recentPills.size) recentPills[i].visibility = GONE
    }

    private fun show(res: SearchRepo.Results) {
        if (res.query.isEmpty()) { listRecent(); return }
        if (res.hits.isEmpty() && !res.done) return
        results = res
        val focusedHit = groups.any { g -> g.cells.any { it.isFocused } }
        if (res.hits.isEmpty()) {
            shownKey = "none"
            for (g in groups) g.bind(emptyList())
            hint.text = if (res.failures.isEmpty()) t("search.no_hits") + ". " + t("search.no_hits_text") else res.failures.joinToString(" ")
            if (focusedHit) letterKeys[0].requestFocus()
            return
        }
        val key = res.query + ":" + res.hits.joinToString("\u0000") { it.title + it.what + (it.request?.status ?: "") }
        if (key == shownKey) return
        shownKey = key
        hint.text = ""
        groups[0].bind(res.hits.filter { it.media != null || it.request != null })
        groups[1].bind(res.hits.filter { it.music != null })
        groups[2].bind(res.hits.filter { it.room != null })
        layoutGroups()
        if (focusedHit && groups.none { g -> g.cells.any { it.isFocused } }) firstHit()?.requestFocus()
    }

    /** The groups that have hits stacked from the top. */
    private fun layoutGroups() {
        var y = px(GROUPS_TOP)
        for (g in groups) if (g.count > 0) { g.place(y); y = g.bottom + px(30f) }
    }

    private fun firstHit(): View? = groups.firstNotNullOfOrNull { g -> g.cells.firstOrNull { it.visibility == VISIBLE } }

    override fun reloadPictures() { for (g in groups) g.reload() }

    private fun pick(h: SearchRepo.Hit) {
        SearchRepo.remember(act, query)
        openHit(host, h)
    }

    /**
     * A group of hits: its label and up to five cells in a row — pictures with a caption under each ([pictures]), or
     * pills (the home's rooms and devices).
     */
    private inner class Group(title: String, val w: Float, val h: Float, val pictures: Boolean) {
        val label: BaselineText = text(textPaint(px(21f), th.muted, 500), rightX, px(GROUPS_TOP + 22f), rightW, text = title)
        val cells = ArrayList<View>()
        private val names = ArrayList<BaselineText>()
        private val whats = ArrayList<BaselineText>()
        private var hits: List<SearchRepo.Hit> = emptyList()
        var count = 0
            private set
        var bottom = 0f
            private set

        init {
            for (i in 0 until PER_GROUP) {
                if (pictures) {
                    val x = rightX + i * (px(w) + px(GAP))
                    val c = item(MediaCard(context, th, MediaCard.PICTURE), x, px(GROUPS_TOP + 40f), px(w), px(h))
                    c.radius = px(8f)
                    c.onClick = { hits.getOrNull(i)?.let { pick(it) } }
                    c.onLongPress = { hits.getOrNull(i)?.let { hit -> hit.media?.let { showOptions(this@FocusSearchPage, c, it) {} } ?: pick(hit) } }
                    c.onFocusChangeListener = OnFocusChangeListener { _, has ->
                        if (has) hits.getOrNull(i)?.let { hit ->
                            val a = ThemeArt.artOf(th, hit.image)
                            if (a != focusedArt) { focusedArt = a; host.artChanged(this@FocusSearchPage) }
                        }
                    }
                    cells += c
                    names += text(textPaint(px(21f), th.ink), x, px(GROUPS_TOP + 40f) + px(h) + px(34f), px(w))
                    whats += text(textPaint(px(18f), th.muted), x, px(GROUPS_TOP + 40f) + px(h) + px(60f), px(w))
                } else {
                    val b = item(FButton(context, th, ""), rightX, px(GROUPS_TOP + 40f), px(10f), px(PILL_H))
                    b.onClick = { hits.getOrNull(i)?.let { pick(it) } }
                    cells += b
                }
            }
        }

        /** The group's top at [top] (screen px): everything moves by translation (no layout of the siblings). */
        fun place(top: Float) {
            val dy = top - px(GROUPS_TOP)
            label.translationY = dy
            var x = rightX
            for (i in cells.indices) {
                val c = cells[i]
                c.translationY = dy
                if (pictures) { names[i].translationY = dy; whats[i].translationY = dy }
                else if (c.visibility == VISIBLE) {
                    val b = c as FButton
                    val bw = b.wantedWidth(px(PILL_H)) - 2 * b.pad
                    move(b, x, px(GROUPS_TOP + 40f))
                    resize(b, bw)
                    x += bw + px(12f)
                }
            }
            bottom = top + px(40f) + if (pictures) px(h) + px(70f) else px(PILL_H)
        }

        fun bind(list: List<SearchRepo.Hit>) {
            hits = list.take(PER_GROUP)
            count = hits.size
            label.visibility = if (count > 0) VISIBLE else INVISIBLE
            for (i in cells.indices) {
                val hit = hits.getOrNull(i)
                val c = cells[i]
                c.visibility = if (hit != null) VISIBLE else GONE
                if (pictures) {
                    names[i].text = hit?.title.orEmpty()
                    whats[i].text = hit?.let { hh -> hh.request?.let { RequestText.chip(it).label } ?: hh.what }.orEmpty()
                    val card = c as MediaCard
                    card.payload = hit
                    card.contentDescription = hit?.title
                    if (hit != null) card.loadPicture(hit.image, px(w).toInt(), px(h).toInt()) { card.image = it }
                } else (c as FButton).label = hit?.let { "${it.title} · ${it.what}" }.orEmpty()
            }
        }

        fun reload() {
            if (!pictures) return
            for (i in 0 until count) {
                val c = cells[i] as MediaCard
                c.loadPicture(hits[i].image, px(w).toInt(), px(h).toInt()) { c.image = it }
            }
        }
    }

    /** A plain bar of one colour (the caret, the hairline under the query). */
    @SuppressLint("ViewConstructor")
    private class Bar(ctx: Context, color: Int) : View(ctx) {
        private val p = fillPaint(color)
        override fun onDraw(canvas: Canvas) = canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
    }

    private companion object {
        const val COLS = 7
        const val KEYS_TOP = 262f
        const val RIGHT_X = 724f
        const val GROUPS_TOP = 150f
        const val POSTER_W = 168f
        const val POSTER_H = 252f
        const val SQUARE = 168f
        const val GAP = 28f
        const val PER_GROUP = 5
        const val PILL_H = 52f
        const val MAX_RECENT = 6
    }
}

/** A key of Fokus's keyboard: [FButton]'s fills on a rounded square, the label centred. */
@SuppressLint("ViewConstructor")
class FKey(ctx: Context, th: Theme, label: String) : FButton(ctx, th, label, centred = true) {
    override fun sized() {
        super.sized()
        radius = th.px(10f)
    }
}
