package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.MusicEntry
import ch.pburkhalter.navitv.content.MusicNow
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.content.MusicSource
import ch.pburkhalter.navitv.core.LastPlayed
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.pages.MediaCard
import ch.pburkhalter.navitv.ui.pages.MusicViews
import ch.pburkhalter.navitv.ui.pages.MusicStart
import ch.pburkhalter.navitv.ui.pages.RecyclingRow
import ch.pburkhalter.navitv.ui.pages.ScrollLayer
import ch.pburkhalter.navitv.ui.pages.StackHost
import ch.pburkhalter.navitv.ui.pages.StackPage
import ch.pburkhalter.navitv.ui.pages.StatusBlock
import ch.pburkhalter.navitv.ui.pages.keys
import ch.pburkhalter.navitv.ui.pages.loadPicture
import ch.pburkhalter.navitv.ui.pages.openMusic
import ch.pburkhalter.navitv.ui.pages.openServices
import ch.pburkhalter.navitv.ui.pages.rimPad
import ch.pburkhalter.navitv.ui.pages.showPlayer
import ch.pburkhalter.navitv.ui.pages.textPaint

/**
 * Fokus's Musik start, Für dich (docs/designs.md → Fokus; mockup docs/designs/fokus/musik_home.png): the library as a line
 * of quiet pills (Alben · Interpreten · Playlists · Radio, those some service offers, and Gäste), what plays as one line
 * at the right of it (its accent sign; OK opens the player; with nothing playing what played last), then the rows
 * Zuletzt gehört (covers), Deine Top-Künstler (round) and Deine Playlists, pictures with a caption. A lower row scrolls
 * the page up; the colour field is the cover of what plays, else of the focused card. Data like Klar's Für dich
 * ([ch.pburkhalter.navitv.ui.pages.MusicForYouPage]), only through [MusicRepo].
 */
@SuppressLint("ViewConstructor")
class FocusMusicHomePage(host: StackHost) : StackPage(host), MusicStart {
    private val layer = object : ScrollLayer(context, px(CLIP), px(1080f)) {
        override fun requestChildFocus(child: View?, focused: View?) {
            super.requestChildFocus(child, focused)
            follow(focused)
        }
    }
    private val chips = ArrayList<FButton>()
    private var chipKey = ""
    private val guests = FButton(context, th, t("music.guests"), centred = true)
    private val nowLine = FButton(context, th, "", R.drawable.ic_music_note).apply { on = true }
    private val status = StatusBlock(this, th)
    private var now: MusicNow? = null
    private var last: Pair<MusicSource, LastPlayed>? = null
    private var focusArt: String? = null
    private var showing = false
    private var req = 0

    /** One row: its title and its recycled cards. */
    private inner class Row(val k: Int, val round: Boolean, val titleText: String, val open: () -> Unit) {
        var items: List<MusicEntry> = emptyList()
        val y = px(ROW0 + ROW_AT[k])
        val title = layer.text(textPaint(px(22f), th.muted, 500), m, y, contentW * 0.7f, text = titleText)
        val note = layer.text(textPaint(px(22f), th.muted), m, y + px(60f), contentW)
        private val n = if (round) 8 else 7
        val cellW = (contentW - (n - 1) * px(GAP)) / n
        private val pic = if (round) px(ROUND) else cellW
        val cellH = pic + px(if (round) MediaCard.ROUND_LABEL else MediaCard.SQUARE_LABEL)
        val row: RecyclingRow<MediaCard> = RecyclingRow(context, cellW, cellH, px(GAP), {
            MediaCard(context, th, if (round) MediaCard.ROUND else MediaCard.SQUARE, row = true).also { c ->
                c.onClick = { (c.payload as? MusicEntry)?.let { openMusic(host, it) } }
            }
        }) { c, i ->
            val e = items.getOrNull(i)
            c.payload = e
            c.visibility = if (e == null) INVISIBLE else VISIBLE
            if (e != null) {
                c.title = e.item.title
                c.subtitle = if (round) "" else e.item.subtitle
                if (!round) c.radius = if (e.item.kind == MusicKind.ARTIST) cellW / 2 else px(10f)
                c.loadPicture(e.item.imageUrl, pic.toInt(), pic.toInt()) { c.image = it }
            }
        }

        /** „Alle ansehen ›“ at the end of the title's line: the whole list or grid. */
        val all = FButton(context, th, t("see_all") + "  ›", centred = true)

        init {
            val pad = rimPad(th)
            layer.put(row, m - pad, y + px(CARDS_BELOW) - pad, contentW + 2 * pad, cellH + 2 * pad)
            val h = px(40f)
            val w = all.wantedWidth(h) - 2 * all.pad
            layer.item(all, right - w, y - px(30f), w, h)
            all.onClick = open
            all.visibility = INVISIBLE
            keys(all) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && row.count > 0 && row.focusCurrent() }
        }

        fun bind(list: List<MusicEntry>?) {
            items = list.orEmpty()
            all.visibility = if (items.isEmpty()) INVISIBLE else VISIBLE
            note.text = if (list != null && list.isEmpty()) t("music.empty") else ""
            row.setCount(items.size, keepFocus = row.findFocus() != null)
            row.rebind()
        }
    }

    private val rows: List<Row>

    init {
        addView(layer, FrameLayout.LayoutParams(-1, -1))
        rows = listOf(
            Row(0, round = false, titleText = t("music.recent")) { MusicViews.list(host, t("music.recent"), rows[0].items) },
            Row(1, round = true, titleText = t("music.top_artists")) { MusicViews.list(host, t("music.top_artists"), rows[1].items) },
            Row(2, round = false, titleText = t("music.your_playlists")) { MusicViews.grid(host, MusicFeature.PLAYLISTS) },
        )
        guests.onClick = { openSheet(FocusGuestSheet(this, guests)) }
        nowLine.onClick = { showPlayer(host) }
        nowLine.visibility = INVISIBLE
        addView(status, FrameLayout.LayoutParams(-1, -1))
        status.visibility = GONE
    }

    override val art: String? get() = now?.np?.let { ThemeArt.COVER + (it.largeImageUrl ?: it.imageUrl) }?.takeIf { now?.np?.imageUrl != null } ?: focusArt
    override val crumb: String? get() = t("music.title")

    /** The focused card's cover tints the page (the grids keep their own focus listeners). */
    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        (focused as? MediaCard)?.let { focused(it.payload as? MusicEntry) }
    }

    override fun defaultFocus(): View? = when {
        status.visibility == VISIBLE -> status.primary
        else -> rows.firstOrNull { it.items.isNotEmpty() }?.row?.let { r -> r.cellFor(r.focusIndex)?.takeIf { r.ready() } } ?: chips.firstOrNull() ?: guests
    }

    override fun headerDown(): View? = chips.firstOrNull() ?: defaultFocus()

    override fun onShown() {
        showing = true
        MusicRepo.watch(act, this) { n -> now = n; bindNow() }
    }

    override fun onHidden() {
        showing = false
        MusicRepo.unwatch(this)
    }

    /** Back from a lower row: up to the top first. */
    override fun dismiss(): Boolean {
        if (layer.scrollY == 0) return false
        rows.forEach { it.row.toStart() }
        layer.to(0, animate = true)
        (chips.firstOrNull() ?: guests).requestFocus()
        return true
    }

    override fun load() {
        val svcs = MusicRepo.sources(act)
        buildChips(listOf(MusicFeature.ALBUMS, MusicFeature.ARTISTS, MusicFeature.PLAYLISTS, MusicFeature.STATIONS).filter { it in MusicRepo.features(act) })
        if (svcs.isEmpty()) {
            val m0 = MusicRepo.toConnect()
            if (m0 != null) status.bind(t("music.none"), m0.text, t("music.none_text"), t("status.setup", m0.name), { act.open(m0.setupRoute) })
            else status.bind(t("music.none"), t("status.no_service"), t("music.none_text"), t("settings.cat.services_access"), { openServices(act) })
            layer.visibility = GONE
            status.visibility = VISIBLE
            if (isShown && unchosen()) status.primary.requestFocus()
            return
        }
        status.visibility = GONE
        layer.visibility = VISIBLE
        val r = ++req
        MusicRepo.lastPlayed(act) { l -> if (r == req) { last = l; bindNow() } }
        MusicRepo.recent(act) { l -> if (r == req) bindRow(0, l) }
        MusicRepo.topArtists(act) { l -> if (r == req) bindRow(1, l) }
        MusicRepo.list(act, MusicFeature.PLAYLISTS, 0, MusicRepo.PAGE) { l -> if (r == req) bindRow(2, l) }
    }

    private fun bindRow(k: Int, list: List<MusicEntry>?) {
        rows[k].bind(list)
        if (isShown && unchosen() && rows[k].items.isNotEmpty() && rows.take(k).none { it.items.isNotEmpty() }) rows[k].row.focusCurrent(0)
    }

    /** The library's pills, then Gäste; their line ends where „what plays“ starts. */
    private fun buildChips(features: List<MusicFeature>) {
        val key = features.joinToString(",")
        if (key == chipKey && guests.parent != null) return
        chipKey = key
        for (c in chips) layer.removeView(c)
        chips.clear()
        val h = px(CHIP_H)
        var x = m
        for (f in features) {
            val c = FButton(context, th, label(f), centred = true)
            c.onClick = { openGrid(f) }
            downKey(c)
            val w = c.wantedWidth(h) - 2 * c.pad
            layer.item(c, x, px(CHIP_Y), w, h)
            chips += c
            x += w + px(12f)
        }
        val gw = guests.wantedWidth(h) - 2 * guests.pad
        if (guests.parent == null) layer.item(guests, x + px(12f), px(CHIP_Y), gw, h) else layer.move(guests, x + px(12f), px(CHIP_Y))
        downKey(guests)
        if (nowLine.parent == null) layer.item(nowLine, right - px(NOW_W), px(CHIP_Y), px(NOW_W), h)
        downKey(nowLine)
    }

    private fun downKey(v: View) = keys(v) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && rows.firstOrNull { it.items.isNotEmpty() }?.row?.focusCurrent() == true }

    private fun label(f: MusicFeature) = when (f) {
        MusicFeature.ARTISTS -> t("music.artists")
        MusicFeature.PLAYLISTS -> t("music.playlists")
        MusicFeature.STATIONS -> t("music.radio")
        else -> t("music.albums")
    }

    private fun openGrid(f: MusicFeature) = MusicViews.grid(host, f)

    /** What plays (its accent sign), else what played last; nothing when neither. */
    private fun bindNow() {
        val n = now?.np
        val l = last?.second
        nowLine.label = when {
            n != null && n.title.isNotEmpty() -> if (n.artist.isEmpty()) n.title else n.title + "  ·  " + n.artist
            l != null -> t("focus.music.last", l.context.title)
            else -> ""
        }
        nowLine.on = n?.playing == true
        nowLine.visibility = if (nowLine.label.isEmpty()) INVISIBLE else VISIBLE
        if (n != null) host.artChanged(this)
    }

    /** The focused card's cover tints the page while nothing plays. */
    private fun focused(e: MusicEntry?) {
        val a = e?.item?.imageUrl?.let { ThemeArt.COVER + it } ?: return
        if (a == focusArt) return
        focusArt = a
        if (now?.np?.imageUrl == null) host.artChanged(this)
    }

    /** A lower row in view: the page scrolls so the row's title sits where the first one did. */
    private fun follow(focused: View?) {
        val i = rows.indexOfFirst { r -> focused != null && (focused.parent === r.row || focused === r.all) }
        val y = if (i <= 0) 0 else (rows[i].y - rows[0].y).toInt()
        if (y != layer.scrollY) layer.to(y, animate = isShown)
    }

    private companion object {
        const val CLIP = 120f
        const val CHIP_Y = 140f
        const val CHIP_H = 52f
        const val NOW_W = 560f
        const val ROW0 = 268f
        /** Each row's title below the first one's: a cover row is taller than the artists' round row. */
        val ROW_AT = floatArrayOf(0f, 372f, 672f)
        const val CARDS_BELOW = 22f
        const val GAP = 26f
        const val ROUND = 180f
    }
}
