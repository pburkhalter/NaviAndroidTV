package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.player.Player
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/*
 * Collections (owner 2026-11-29, E5, drafts e5-sammlung and e5-teil-der-sammlung): a film's pill „Teil der Sammlung
 * „Die Orion-Reihe“ · Film 2 von 3 ›“ and the collection's page with its films in order.
 */

/** The film's collection as a control (e5): the stack icon, the label, ›; the light seam when focused. */
@SuppressLint("ViewConstructor")
class CollectionPill(ctx: Context, th: Theme) : FocusItem(ctx, th, seam = true) {
    private val text = textPaint(th.body, th.ink, 600)
    private val fill = fillPaint(th.surface)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = th.px(2.5f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = th.ink
    }
    private val icons = Path()
    private var label = ""

    init { fairyX = 0.95f; fairyY = 0f; fairyScale = 0.4f }

    fun bind(s: String) {
        label = s
        contentDescription = s
        invalidate()
    }

    /** The shape's width: the icon, the whole label, the ›. */
    fun widthFor(): Float = th.buttonHeight + text.measureText(label) + th.px(30f + 34f)

    override fun sized() {
        radius = box.height() / 2
        icons.rewind()
        val s = th.px(24f)
        Glyphs.add(icons, Glyphs.STACK, box.left + th.buttonHeight / 2 - s / 2, box.centerY() - s / 2, s)
        val c = th.px(20f)
        Glyphs.add(icons, Glyphs.CHEVRON, box.right - th.px(30f) - c / 2, box.centerY() - c / 2, c)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, fill)
        canvas.drawPath(icons, stroke)
        canvas.drawText(label, r.left + th.buttonHeight - th.px(4f), r.centerY() + text.textSize * 0.36f, text)
    }
}

internal fun openCollection(host: StackHost, id: String, name: String) =
    host.push(host.page(CollectionPage::class.java) { CollectionPage(host) }.also { it.bind(id, name) })

/**
 * A collection (e5-sammlung): „Sammlung“, „Filme · Sammlungen“, its name, „3 Filme · 2021–2025 · 6 Std. 48 Min. · 1
 * gesehen, 1 angefangen“, its overview, the bar (▷ „Weiterschauen: Teil 2 · noch 38 Min.“ / „Abspielen: Teil 3“ /
 * „Erneut abspielen“ · „Von vorne: Teil 1“ · Merken · „Alle als gesehen markieren“), then „In Reihenfolge“: „1 ·
 * Orion“, „2021 · gesehen“, „2023 · noch 38 Min.“, „2025 · neu“.
 */
@SuppressLint("ViewConstructor")
class CollectionPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("collection.title"), t("path", t("watch.tab.movies"), t("collection.plural")), subBase = 215f)
    private val heroTitle = text(textPaint(th.hero, th.ink, 700), m, px(347f), contentW)
    private val heroMeta = text(textPaint(th.bodyLarge, th.muted), m, px(391f), contentW)
    private val heroText = text(textPaint(th.bodyLarge, th.ink), m, px(443f), contentW)
    private val bar = ActionBar(this, th, m, px(490f))
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(707f), contentW, text = t("collection.in_order"))
    private val cards: RecyclingRow<MediaCard>
    private var films: List<MediaItem> = emptyList()
    private var id = ""
    private var self: MediaItem? = null
    private var req = 0
    private var itemArt: String? = null
    private var askedChanges = 0

    init {
        // The cards' titles carry their place: „1 · Orion“.
        cards = mediaRow(this, this, { films }, barRoom = true, line = { partLine(it) }, name = { "${films.indexOf(it) + 1} · ${it.title}" }, setup = { c ->
            c.onLongPress = { (c.payload as? MediaItem)?.let { showOptions(this, c, it) { load() } } }
            keys(c) { code -> code == KeyEvent.KEYCODE_DPAD_UP && bar.focus() }
        }) { c -> (c.payload as? MediaItem)?.let { openItem(host, it) } }
        bar.down = { cards.count > 0 && cards.focusCurrent() }
    }

    override val art: String? get() = itemArt

    override fun defaultFocus(): View? = bar.first() ?: backItem

    override fun onShown() { if (id.isNotEmpty() && askedChanges != MediaRepo.changes) load() }
    override fun libraryChanged() = onShown()

    fun bind(collectionId: String, name: String) {
        id = collectionId
        self = null
        heroTitle.text = name
        heroMeta.text = ""
        heroText.text = ""
        films = emptyList()
        cards.setCount(0, keepFocus = false)
        bar.reset()
        actions()
        load()
    }

    private fun load() {
        req++
        val r = req
        askedChanges = MediaRepo.changes
        MediaRepo.collection(act, id) { list ->
            if (r != req || list == null) return@collection
            films = list
            cards.setCount(list.size)
            cards.rebind()
            facts()
            actions()
            itemArt = ThemeArt.artOf(th, list.firstOrNull { it.progress in 0.01f..0.95f }?.image(ImageKind.BACKDROP, 1280)
                ?: list.firstOrNull()?.image(ImageKind.BACKDROP, 1280))
            host.artChanged(this)
        }
        // The collection's own facts (its overview, whether it is on the list), when the library knows the collection as an item.
        MediaRepo.details(act, id) { d ->
            if (r != req || d == null) return@details
            self = d.item
            heroTitle.text = d.item.title
            heroText.text = d.item.overview.orEmpty()
            actions()
        }
    }

    /** „3 Filme · 2021–2025 · 6 Std. 48 Min. · 1 gesehen, 1 angefangen“. */
    private fun facts() {
        val years = films.map { it.year }.filter { it > 0 }
        val span = if (years.isEmpty()) "" else if (years.min() == years.max()) "${years.min()}" else "${years.min()}–${years.max()}"
        val seen = films.count { it.played }
        val started = films.count { it.progress in 0.01f..0.95f && !it.played }
        val state = listOfNotNull(t("collection.seen", seen).takeIf { seen > 0 }, t("collection.started", started).takeIf { started > 0 }).joinToString(", ")
        heroMeta.text = MediaText.join(if (films.size == 1) t("collection.film_one") else t("collection.films", films.size), span,
            MediaText.runtime(films.sumOf { it.runtimeMinutes }), state)
    }

    /** The bar: the film to continue, else the first not watched, else again from the first; the whole collection's marks. */
    private fun actions() {
        val started = films.indexOfFirst { it.progress in 0.01f..0.95f && !it.played }
        val next = films.indexOfFirst { !it.played }
        val label = when {
            started >= 0 -> MediaText.join(t("collection.resume", started + 1), MediaText.left(films[started]))
            next >= 0 -> t("collection.play", next + 1)
            films.isNotEmpty() -> t("action.replay")
            else -> t("action.play")
        }
        val all = films.isNotEmpty() && films.all { it.played }
        val saved = self?.favorite == true
        bar.set(listOf(
            ActionBar.Action(Glyphs.PLAY, label, primary = true) {
                when {
                    started >= 0 -> act.playMedia(films[started].id, bar.first(), Player.RESUME)
                    next >= 0 -> act.playMedia(films[next].id, bar.first(), Player.RESUME)
                    films.isNotEmpty() -> act.playMedia(films[0].id, bar.first(), 0L)
                }
            },
            ActionBar.Action(Glyphs.START, t("collection.from_start")) { films.firstOrNull()?.let { act.playMedia(it.id, bar.first(), 0L) } },
            ActionBar.Action(Glyphs.BOOKMARK, t(if (saved) "action.unsave" else "action.save"), on = saved) {
                MediaRepo.setFavorite(act, id, !saved) { ok -> if (ok) load() else act.say(t("action.failed"), 4) }
            },
            ActionBar.Action(Glyphs.TICK, t(if (all) "collection.unmark_all" else "collection.mark_all"), on = all) { markAll(!all) },
        ), emptyList())
    }

    /** Every film of the collection watched or not (one call each: a collection's own mark may not reach its films). */
    private fun markAll(played: Boolean) {
        val list = films
        var left = list.size
        var failed = false
        for (f in list) MediaRepo.setPlayed(act, f.id, played) { ok ->
            if (!ok) failed = true
            if (--left == 0) { if (failed) act.say(t("action.failed"), 4); load() }
        }
    }

    /** A film's line in the row: „2021 · gesehen“, „2023 · noch 38 Min.“, „2025 · neu“. */
    private fun partLine(i: MediaItem): String = MediaText.join(if (i.year > 0) i.year.toString() else "", when {
        i.played -> t("media.watched")
        i.progress in 0.01f..0.95f -> MediaText.left(i)
        else -> t("media.new")
    })
}
