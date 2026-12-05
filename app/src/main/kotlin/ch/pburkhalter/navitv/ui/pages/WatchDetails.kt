package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.player.Player
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.MetaPart
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.ScrollLayer
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.metaLine
import ch.pburkhalter.navitv.ui.kit.textPaint

/**
 * A movie's details (11, 81 …; owner 2026-11-29, c2, e5, e6, e2): "Filmdetails", the title (in the library's case, like
 * 81 …), „2025 · ab 12 · 2 Std. 36 Min. · Drama · ★ 7.4“, the overview, the compact action bar (▷ Abspielen /
 * Weiterschauen / Erneut abspielen · Von vorne beginnen · Merken · Als gesehen markieren · ⌄ Mehr: Trailer), the pill
 * „Teil der Sammlung „…“ · Film 2 von 3 ›“ when it is part of one, then the rows Extras, Besetzung and Ähnliche Filme
 * (those it has), 300 px apart; in a lower row the page scrolls like Für dich. The focus starts on ▷.
 */
@SuppressLint("ViewConstructor")
class DetailsPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("details.title"), t("details.subtitle"), subBase = 215f)
    private val body: ScrollLayer = object : ScrollLayer(context, px(Shelves.CLIP), px(1080f)) {
        override fun requestChildFocus(child: View?, focused: View?) {
            super.requestChildFocus(child, focused)
            shelves.follow(focused)
        }
    }
    private val shelves: Shelves = Shelves(body, th) { on -> scrolled(on) }
    private val heroTitle = body.text(textPaint(th.hero, th.ink, 700), m, px(347f), contentW)
    private val heroMeta = body.metaLine(th, m, px(391f), contentW, th.bodyLarge, th.muted)
    private val heroText = body.text(textPaint(th.bodyLarge, th.ink), m, px(443f), contentW)
    private val bar = ActionBar(body, th, m, px(490f))
    private val collectionPill = CollectionPill(context, th)
    private val place = text(textPaint(th.body, th.muted), m + backItem.widthFor() - 2 * px(BackButton.INSET) + px(24f), px(80f), contentW * 0.6f)
    private val seeAll = ChoicePill(context, th, t("see_all") + "  ›", 0, inset = px(16f))
    private val extrasRow: Shelves.Row
    private val castRow: Shelves.Row
    private val similarRow: Shelves.Row
    private val rows: List<Shelves.Row>
    private var similar: List<MediaItem> = emptyList()
    private var extras: List<MediaItem> = emptyList()
    private var people: List<ch.pburkhalter.navitv.core.Person> = emptyList()
    private var item: MediaItem? = null
    private var trailers: List<MediaItem> = emptyList()
    private var trailerUrls: List<String> = emptyList()
    private var collection: ch.pburkhalter.navitv.core.CollectionRef? = null
    private var genres: List<String> = emptyList()
    /** The request service's view of the film (H2: row 2's „+ Anfragen“, „⚠ Problem melden“), null without one. */
    private var rq: ch.pburkhalter.navitv.core.RequestDetails? = null
    private var req = 0
    private var itemArt: String? = null
    /** [MediaRepo.changes] when the details were asked (back from playback: "Weiterschauen" again). */
    private var askedChanges = 0

    init {
        addView(body, LayoutParams(-1, -1))
        place.visibility = INVISIBLE
        body.item(collectionPill, m, px(PILL_Y), px(400f), th.buttonHeight)
        collectionPill.visibility = GONE
        collectionPill.onClick = { collection?.let { c -> openCollection(host, c.id, c.name) } }
        keys(collectionPill) { code ->
            code == KeyEvent.KEYCODE_DPAD_UP && bar.focusLast() || code == KeyEvent.KEYCODE_DPAD_DOWN && firstRowFocus()
        }
        val sw = textPaint(th.caption, th.ink).measureText(seeAll.label) + px(32f)
        body.item(seeAll, right + px(16f) - sw, px(680f), sw, px(40f))
        seeAll.onClick = { host.push(host.page(OverviewPage::class.java) { OverviewPage(host) }.also { it.showAll(item?.kind ?: MediaKind.MOVIE) }) }
        val extrasCards = mediaRow(this, body, { extras }, line = { MediaText.runtime(it.runtimeMinutes) }, setup = { c ->
            c.playMark = true
            keys(c) { code -> rowKey(extrasRow, code) }
        }) { c -> (c.payload as? MediaItem)?.let { act.playMedia(it.id, c, 0L) } }
        extrasRow = Shelves.Row(body.text(textPaint(th.section, th.ink, 700), m, px(707f), contentW * 0.7f), extrasCards)
        val cast = castRow(this, body, { people }, 735f, setup = { c -> keys(c) { code -> rowKey(castRow, code) } },
            open = { p -> openPerson(host, p, item?.title.orEmpty()) }, all = { openCast(host, people, item?.title.orEmpty()) })
        castRow = Shelves.Row(body.text(textPaint(th.section, th.ink, 700), m, px(707f), contentW * 0.7f, text = t("cast.title")), cast,
            pitch = PersonCell.HEIGHT + 100f) // the portraits are taller than the cards (200 + 100)
        val similarCards = mediaRow(this, body, { similar }, barRoom = true, setup = { c ->
            c.onLongPress = { (c.payload as? MediaItem)?.let { showOptions(this, c, it) { reload() } } }
            keys(c) { code -> rowKey(similarRow, code) }
        }) { c -> (c.payload as? MediaItem)?.let { openItem(host, it) } }
        similarRow = Shelves.Row(body.text(textPaint(th.section, th.ink, 700), m, px(707f), contentW * 0.7f, text = t("details.similar")),
            similarCards, seeAll)
        rows = listOf(extrasRow, castRow, similarRow)
        keys(seeAll) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && similarCards.focusCurrent() }
        bar.down = { collectionPill.visibility == VISIBLE && collectionPill.requestFocus() || firstRowFocus() }
        bar.onOpen = { placeLower() }
    }

    override val art: String? get() = itemArt

    override fun defaultFocus(): View? = bar.first() ?: backItem

    /** Back from playback or a mark elsewhere: the details again (the resume point, "Weiterschauen", ✓). */
    override fun onShown() { item?.let { if (askedChanges != MediaRepo.changes) details(it) } }
    override fun libraryChanged() = onShown()

    /** Back from a lower row goes up to the bar first. */
    override fun dismiss(): Boolean {
        if (!shelves.scrolled) return false
        shelves.top()
        bar.focus()
        return true
    }

    fun bind(it: MediaItem) {
        item = it
        heroTitle.text = it.title
        genres = emptyList()
        trailers = emptyList()
        trailerUrls = emptyList()
        collection = null
        rq = null
        heroText.text = it.overview.orEmpty()
        bar.reset()
        facts(it)
        similar = emptyList()
        extras = emptyList()
        people = emptyList()
        collectionPill.visibility = GONE
        shelves.place(rows, emptyList(), FIRST_ROW)
        rows.forEach { r -> (r.content as Recycling).let { if (it is RecyclingRow<*>) it.setCount(0, keepFocus = false) } }
        itemArt = ThemeArt.artOf(th, it.image(ImageKind.BACKDROP, 1280))
        details(it)
    }

    /** The details again after a change made here (a mark, „Merken“). */
    private fun reload() { item?.let { details(it) } }

    private fun details(it: MediaItem) {
        req++
        val r = req
        askedChanges = MediaRepo.changes
        MediaRepo.details(act, it.id) { d ->
            if (r != req || d == null) return@details
            item = d.item
            genres = d.genres
            trailers = d.trailers
            trailerUrls = d.trailerUrls
            d.item.overview?.takeIf { o -> o.isNotEmpty() }?.let { o -> heroText.text = o }
            facts(d.item)
            collection = d.collection
            d.collection?.let { c -> collectionPill.bind(t("collection.part_of", c.name, c.index, c.count)); body.resize(collectionPill, collectionPill.widthFor()) }
            collectionPill.visibility = if (d.collection != null) VISIBLE else GONE
            val same = similar.map { s -> s.id } == d.similar.map { s -> s.id }
            similar = d.similar
            extras = d.extras
            people = d.people
            extrasRow.title.text = t("details.extras", d.extras.size)
            (similarRow.content as RecyclingRow<*>).let { row -> row.setCount(similar.size, keepFocus = same); row.rebind() }
            (extrasRow.content as RecyclingRow<*>).let { row -> row.setCount(extras.size); row.rebind() }
            (castRow.content as RecyclingRow<*>).let { row -> row.setCount(castCount(people)); row.rebind() }
            placeLower()
            requestDetails(this, d.item) { rd -> if (r == req && rd != null) { rq = libraryView(rd); item?.let { i -> facts(i) } } }
        }
    }

    /**
     * The collection's pill and the rows under the bar: a row lower while „Mehr“ shows row 2 (like the series details,
     * c1-mehr), so row 2 never lies on the pill.
     */
    private fun placeLower() {
        val shift = if (bar.open) (th.buttonHeight + px(20f)) / px(1f) else 0f
        body.move(collectionPill, m, px(PILL_Y + shift))
        val first = (if (collectionPill.visibility == VISIBLE) FIRST_ROW + PILL_SHIFT else FIRST_ROW) + shift
        shelves.place(rows, rows.filter { (it.content as Recycling).count > 0 }, first)
    }

    /** The meta line and the bar for [movie]'s state (c2); „Mehr“: the trailer (its own, else one on the web, E4). */
    private fun facts(movie: MediaItem) {
        val line = MediaText.movieLine(movie, genres)
        val rated = movie.rating > 0f
        heroMeta.set(listOfNotNull(MetaPart.Text(if (rated && line.isNotEmpty()) "$line · " else line),
            if (rated) MetaPart.Icon(Glyphs.STAR, MediaText.rating(movie.rating), bold = true, fill = true) else null))
        val started = movie.progress in 0.01f..0.95f && !movie.played
        bar.set(listOf(
            ActionBar.Action(Glyphs.PLAY, t(when { movie.played -> "action.replay"; started -> "action.resume"; else -> "action.play" }), primary = true) {
                act.playMedia(movie.id, bar.first(), if (movie.played) 0L else Player.RESUME)
            },
            ActionBar.Action(Glyphs.START, t("action.from_start_long")) { act.playMedia(movie.id, bar.first(), 0L) },
            ActionBar.Action(Glyphs.BOOKMARK, t(if (movie.favorite) "action.unsave" else "action.save"), on = movie.favorite) { toggleFavorite(movie) },
            ActionBar.Action(Glyphs.TICK, t(if (movie.played) "action.mark_unplayed" else "action.mark_played"), on = movie.played) { togglePlayed(movie) },
        ), listOfNotNull(trailerAction(act, bar.first(), trailers, trailerUrls)) +
            requestActions(this, movie, rq, { findFocus() }, { reload() }))
    }

    private fun toggleFavorite(it: MediaItem) =
        MediaRepo.setFavorite(act, it.id, !it.favorite) { ok -> if (ok) reload() else act.say(t("action.failed"), 4) }

    private fun togglePlayed(it: MediaItem) =
        MediaRepo.setPlayed(act, it.id, !it.played) { ok -> if (ok) reload() else act.say(t("action.failed"), 4) }

    /** The first row's current card (Down from the bar or the collection's pill). */
    private fun firstRowFocus(): Boolean = (shelves.shown.firstOrNull()?.content as? Recycling)?.focusCurrent() == true

    /** Up and Down between the rows; Up from the first row to the collection's pill or the bar; „Alle ansehen“ when above. */
    private fun rowKey(r: Shelves.Row, code: Int): Boolean = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> {
            val focused = findFocus()
            val v = if (r === similarRow && focused != null) android.view.FocusFinder.getInstance().findNextFocus(this, focused, FOCUS_UP) else null
            if (v === seeAll) seeAll.requestFocus()
            else shelves.up(r) || collectionPill.visibility == VISIBLE && collectionPill.requestFocus() || bar.focusLast()
        }
        KeyEvent.KEYCODE_DPAD_DOWN -> shelves.down(r)
        else -> false
    }

    /** Scrolled: the head gives way to the title beside „‹ Zurück“. */
    private fun scrolled(on: Boolean) {
        place.text = if (on) "·   " + t("path", t("details.title"), item?.title.orEmpty()) else ""
        head.first.visibility = if (on) INVISIBLE else VISIBLE
        head.second.visibility = head.first.visibility
        place.visibility = if (on) VISIBLE else INVISIBLE
    }

    private companion object {
        /** The rows' first title (render.py 707); 30 lower under the collection's pill (e5). */
        const val FIRST_ROW = 707f
        const val PILL_SHIFT = 30f
        /** The collection's pill (e5), under row 1 of the bar. */
        const val PILL_Y = 590f
    }
}

/**
 * The trailer action of a details bar's row 2 (E4): the library's own trailer plays in Navi's player; a trailer on the
 * web goes to the box's app for it (YouTube's, through a view intent); none: no action.
 */
internal fun trailerAction(act: ch.pburkhalter.navitv.host.PageActivity, from: View?, local: List<MediaItem>, web: List<String>): ActionBar.Action? {
    local.firstOrNull()?.let { tr -> return ActionBar.Action(Glyphs.TRAILER, t("action.trailer")) { act.playMedia(tr.id, from, 0L) } }
    val url = web.firstOrNull() ?: return null
    return ActionBar.Action(Glyphs.TRAILER, t("action.trailer")) {
        act.startIntent(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK), from)
    }
}
