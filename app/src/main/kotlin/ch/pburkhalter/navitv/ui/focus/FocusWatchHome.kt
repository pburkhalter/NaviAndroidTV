package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.ScrollLayer
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.MediaText
import ch.pburkhalter.navitv.ui.pages.openItem
import ch.pburkhalter.navitv.ui.pages.showOptions
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * Ansehen in Fokus (mockup `ansehen.png`): rows of pictures, each named by what it holds. „Weiterschauen“ (16:9 with the
 * progress), then a row per library section, its name a link („Filme ›“) that opens the section; the sections without
 * a row of their own are available from the header. Rows are recycled and the colour field follows the focused picture.
 * Keys by explicit rules ([FocusRowKeys], like Tizen's): Down from a card to the nearest card of the next row, Up first
 * to its row's heading, from there to the card left in the row above (from the first row the header's sections); a
 * heading's Down goes to its row, Left/Right on it stay.
 */
@SuppressLint("ViewConstructor")
internal class FocusAnsehenPage(host: StackHost) : StackPage(host) {
    private val cfg = Config.get(act)
    private val list = object : ScrollLayer(context, px(CLIP), px(CONTENT_BOTTOM)) {
        override fun requestChildFocus(child: View?, focused: View?) {
            super.requestChildFocus(child, focused)
            blocks.indexOfFirst { it.views.any { v -> v === child } }.takeIf { it >= 0 }?.let { rowFocused(it) }
            (focused as? MediaCard)?.let { c -> (c.payload as? MediaItem)?.let { follow(it) } }
        }
    }
    private val blocks = ArrayList<Block>()
    private var sections: List<String> = emptyList()
    private var pending: MediaItem? = null
    private val settle = Runnable { pending?.let { setArt(it) } }

    override var art: String? = null
        private set

    /** One row: its views (label, row), its top in the list, its heading when that is a link, its items. */
    private inner class Block(val key: String, val top: Float, val views: List<View>, val row: RecyclingRow<MediaCard>?, val link: RowLink?) {
        var items: List<MediaItem> = emptyList()
    }

    init {
        put(list, 0f, 0f, px(1920f), px(1080f) * 4)
        syncSections()
    }

    override val content: Recycling? get() = blocks.firstOrNull { it.row != null && it.items.isNotEmpty() }?.row

    override fun defaultFocus(): View? = content?.let { it.cellFor(it.focusIndex) } ?: FocusHeader.sectionPart(act.root)

    /** The sections that exist now; the rows are rebuilt when they changed. */
    fun syncSections() {
        val now = Nav.watchSections(cfg).map { it.key }
        if (now == sections && blocks.isNotEmpty()) return
        sections = now
        build()
        load()
    }

    private fun build() {
        for (b in blocks) for (v in b.views) list.removeView(v)
        blocks.clear()
        var y = px(TOP)
        blocks += cardRow(CONTINUE, t("focus.watch.continue"), null, y, px(CARD_W), px(CARD_H)).also { y += px(LABEL_H + CARD_H + GAP) }
        for (k in sections.filter { it == FocusWatchScreen.MOVIES || it == FocusWatchScreen.SERIES }) {
            blocks += cardRow(k, Nav.get(k)?.title?.invoke().orEmpty() + "  ›", k, y, px(POSTER_W), px(POSTER_H)).also { y += px(LABEL_H + POSTER_H + GAP) }
        }
    }

    /** A row of [w] × [h] pictures under its label; [section]: the label is a link to it. */
    private fun cardRow(key: String, title: String, section: String?, y: Float, w: Float, h: Float): Block {
        lateinit var block: Block
        val link = section?.let {
            RowLink(context, th, title).also { l ->
                l.onClick = { (host as? FocusWatchScreen)?.openSection(section) }
                list.item(l, m - px(14f), y - px(6f), l.wantedWidth, px(44f))
                keys(l) { code -> headingKey(block, code) }
            }
        }
        val label: View = link ?: list.text(textPaint(px(24f), th.ink, 500), m, y + px(24f), contentW, text = title)
        val pad = rimPad(th)
        val wide = section == null
        val row = RecyclingRow(context, w, h, px(if (wide) 40f else 40f), {
            MediaCard(context, th, if (wide) MediaCard.CARD else MediaCard.PICTURE).also { c ->
                c.radius = px(10f)
                c.onClick = { (c.payload as? MediaItem)?.let { if (wide) act.playMedia(it.id, c) else openItem(host, it) } }
                c.onLongPress = { (c.payload as? MediaItem)?.let { showOptions(this, c, it) { load() } } }
                keys(c) { code -> cardKey(block, code) }
            }
        }) { c, j -> bind(c, block.items.getOrNull(j), wide, w, h) }
        list.put(row, m - pad, y + px(LABEL_H) - pad, contentW + 2 * pad, h + 2 * pad)
        block = Block(key, y, listOf(label, row), row, link)
        return block
    }

    private fun bind(c: MediaCard, item: MediaItem?, wide: Boolean, w: Float, h: Float) {
        c.payload = item
        c.title = item?.let { if (wide) it.seriesName ?: it.title else it.title }.orEmpty()
        c.subtitle = if (wide && item != null) MediaText.left(item) else ""
        c.progress = item?.progress?.takeIf { it in 0.01f..0.95f } ?: -1f
        c.image = null
        val kind = if (wide) ImageKind.CARD else ImageKind.POSTER
        c.loadPicture(item?.image(kind, w.toInt()), w.toInt(), h.toInt()) { c.image = it }
    }

    /** [MediaRepo.changes] when the rows were asked (back from playback: „Weiterschauen“ and the bars again). */
    private var askedChanges = -1

    /** Asks every row's titles (the library's cache answers at once when it has them). */
    fun load() {
        askedChanges = MediaRepo.changes
        for (b in blocks) {
            val row = b.row ?: continue
            val set: (List<MediaItem>?) -> Unit = { l ->
                b.items = l.orEmpty()
                row.setCount(b.items.size)
                row.rebind()  // cells already placed keep their old item otherwise
                val vis = if (b.items.isEmpty()) View.GONE else View.VISIBLE
                b.views.forEach { if (it.visibility != vis) it.visibility = vis }
                if (art == null) b.items.firstOrNull()?.let { setArt(it) }
            }
            when (b.key) {
                CONTINUE -> MediaRepo.continueWatching(act, set)
                FocusWatchScreen.MOVIES -> MediaRepo.newest(act, MediaKind.MOVIE, set)
                FocusWatchScreen.SERIES -> MediaRepo.newest(act, MediaKind.SERIES, set)
            }
        }
    }

    /** Back on the page (after playing): the rows follow. */
    fun refresh() = load()

    override fun onShown() { if (askedChanges != MediaRepo.changes) load() }
    override fun libraryChanged() = onShown()

    // Keys by explicit rules ([FocusRowKeys]), never by the geometric search: the headings lie between the rows.

    private fun shape() = blocks.map { FocusRowKeys.Row(shown = it.row != null && it.items.isNotEmpty(), heading = it.link != null) }

    private fun keyOf(code: Int) = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> FocusRowKeys.Key.UP
        KeyEvent.KEYCODE_DPAD_DOWN -> FocusRowKeys.Key.DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> FocusRowKeys.Key.LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> FocusRowKeys.Key.RIGHT
        else -> null
    }

    /** A card of [block]'s row (the focused one: the row's focus index). */
    private fun cardKey(block: Block, code: Int): Boolean {
        val key = keyOf(code) ?: return false
        val row = block.row ?: return false
        val i = blocks.indexOf(block).takeIf { it >= 0 } ?: return false
        return go(FocusRowKeys.fromCard(shape(), i, row.focusIndex, key), row.left + row.centreX(row.focusIndex))
    }

    private fun headingKey(block: Block, code: Int): Boolean {
        val key = keyOf(code) ?: return false
        val i = blocks.indexOf(block).takeIf { it >= 0 } ?: return false
        return go(FocusRowKeys.fromHeading(shape(), i, key), null)
    }

    /** Carries out [move]; [x] the centre of the card it leaves (in the list), for the nearest card below or above. */
    private fun go(move: FocusRowKeys.Move, x: Float?): Boolean = when (move) {
        FocusRowKeys.Move.Stay -> true
        FocusRowKeys.Move.Along -> false
        FocusRowKeys.Move.Header -> {
            list.to(0, animate = true)
            FocusHeader.sectionPart(act.root)?.requestFocus() == true
        }
        is FocusRowKeys.Move.Heading -> blocks[move.row].link?.requestFocus() == true
        is FocusRowKeys.Move.Card -> {
            val row = blocks[move.row].row
            if (row != null) {
                if (move.nearest && x != null) row.focusCurrent(row.nearestTo(x - row.left)) else row.focusCurrent()
            }
            true
        }
    }

    private fun rowFocused(i: Int) {
        val b = blocks[i]
        list.to((b.top - px(TOP)).toInt().coerceAtLeast(0), animate = true)
    }

    private fun follow(item: MediaItem) {
        pending = item
        removeCallbacks(settle)
        postDelayed(settle, 350L)
    }

    private fun setArt(item: MediaItem) {
        val a = ThemeArt.artOf(th, item.image(ImageKind.BACKDROP, 1280) ?: item.image(ImageKind.POSTER, 640))
        if (a == art) return
        art = a
        host.artChanged(this)
    }

    override fun onHidden() {
        removeCallbacks(settle)
        super.onHidden()
    }

    private companion object {
        const val CONTINUE = "continue"
        const val TOP = 150f
        const val LABEL_H = 44f
        const val CARD_W = 402f
        const val CARD_H = 226f
        const val POSTER_W = 212f
        const val POSTER_H = 318f
        const val GAP = 44f
        const val CLIP = 128f
    }
}

/** A row's name that opens its section („Filme ›“): muted text; focused a white pill with dark text. */
@SuppressLint("ViewConstructor")
internal class RowLink(ctx: Context, th: Theme, private val label: String) : FocusItem(ctx, th) {
    private val idle = textPaint(th.px(24f), th.ink, 500)
    private val lit = textPaint(th.px(24f), FocusHeader.FOCUS_INK, 500)
    private val fill = fillPaint(th.focusSolid ?: th.ink)
    val wantedWidth = idle.measureText(label) + th.px(28f)

    init { contentDescription = label }

    override fun onDraw(canvas: Canvas) {
        val f = isFocused
        if (f) canvas.drawRoundRect(box, box.height() / 2, box.height() / 2, fill)
        val p = if (f) lit else idle
        canvas.drawText(label, box.left + th.px(14f), box.centerY() - (p.ascent() + p.descent()) / 2, p)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
}
