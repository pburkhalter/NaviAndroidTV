package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.core.Studio
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.CoverGrid
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.HoldsPictures
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.RoundImage
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/*
 * Studios and networks (owner 2026-11-29, F5, drafts f5-studios and f5-studio-seite): the library's tab „Studios“
 * (series: „Sender“) opens a grid of logo-free tiles, the most titles first; a tile opens the studio's titles, the
 * newest first.
 */

/** „12 Filme“, „1 Serie“. */
internal fun titleCount(kind: MediaKind, n: Int): String = when {
    kind == MediaKind.SERIES -> if (n == 1) t("count.series_one") else t("count.series", n)
    else -> if (n == 1) t("count.movie_one") else t("count.movies", n)
}

/** A studio as a tile (f5): its name, „12 Filme“ and three stills of its titles at the bottom; no logo. */
@SuppressLint("ViewConstructor")
class StudioTile(ctx: Context, th: Theme) : FocusItem(ctx, th), HoldsPictures {
    var name = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var count = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    private val stills = arrayOfNulls<Bitmap>(STILLS)
    private val requests = arrayOfNulls<Images.Request>(STILLS)
    private val round = Array(STILLS) { RoundImage() }
    private val fill = fillPaint(th.calm)
    private val placeholder = Paint(Paint.ANTI_ALIAS_FLAG)
    private val nameFit = Fitted(textPaint(th.px(29f), th.ink, 700))
    private val countPaint = textPaint(th.body, th.ink)
    private val still = RectF()

    init { fairyX = 0.92f; fairyY = 0.05f; fairyScale = 0.42f }

    /** Loads [urls]' stills (at most three) for what the tile shows now; the previous ones are dropped first. */
    fun stills(urls: List<String>) {
        drop()
        val p = payload
        val w = th.px(STILL_W).toInt()
        val h = th.px(STILL_H).toInt()
        for (i in 0 until STILLS) {
            val url = urls.getOrNull(i) ?: continue
            requests[i] = Images.load(url, w, h) { b -> if (payload === p) { requests[i] = null; stills[i] = b; invalidate() } }
        }
    }

    /** No stills (a recycled tile, a trim). */
    fun drop() {
        for (i in 0 until STILLS) { requests[i]?.cancel(); requests[i] = null; stills[i] = null }
        invalidate()
    }

    override fun dropPicture() = drop()

    override fun sized() {
        radius = th.cardRadius
        placeholder.shader = LinearGradient(box.left, box.top, box.right, box.bottom, th.placeholderTop, th.placeholderBottom, Shader.TileMode.CLAMP)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, fill)
        val x = r.left + th.px(24f)
        canvas.drawText(nameFit.of(name, r.width() - th.px(48f)), x, r.top + th.px(56f), nameFit.paint)
        canvas.drawText(count, x, r.top + th.px(92f), countPaint)
        val top = r.top + th.px(124f)
        for (i in 0 until STILLS) {
            val l = x + i * th.px(STILL_W + 8f)
            still.set(l, top, l + th.px(STILL_W), top + th.px(STILL_H))
            round[i].drawOr(canvas, stills[i], still, th.px(8f), placeholder)
        }
    }

    companion object {
        const val STILLS = 3
        const val STILL_W = 64f
        const val STILL_H = 52f
    }
}

internal fun openStudios(host: StackHost, kind: MediaKind) =
    host.push(host.page(StudiosPage::class.java) { StudiosPage(host) }.also { it.show(kind) })

/**
 * The studios (f5-studios; series: the networks): „Studios · 10“ with „Nach Anzahl“, a grid of five tiles a row from
 * y 350, rows 270 apart (render.py's grid), the most titles first; OK opens a studio's titles ([StudioPage]).
 */
@SuppressLint("ViewConstructor")
class StudiosPage(host: StackHost) : StackPage(host) {
    private var kind = MediaKind.MOVIE
    private val backItem = back()
    private val head = heading("", "")
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(310f), contentW * 0.7f)
    private val order = text(textPaint(th.body, th.ink, 400, Paint.Align.RIGHT), right, px(310f), contentW * 0.3f, text = t("studios.by_count"))
    private val covers: CoverGrid<StudioTile>
    private val grid: RecyclingGrid<StudioTile>
    private val loading = LoadingBlock(this, th)
    private val status = StatusBlock(this, th)
    private var studios: List<Studio> = emptyList()
    private var req = 0

    init {
        covers = CoverGrid(this, th, px(350f), px(200f), px(70f), { StudioTile(context, th).also { c -> c.onClick = { clicked(c) } } }) { c, i -> bindTile(c, i) }
        grid = covers.grid
        addView(loading, LayoutParams(-1, -1))
        addView(status, LayoutParams(-1, -1))
        status.visibility = GONE
    }

    override val art: String? get() = th.pages[if (kind == MediaKind.SERIES) "watch.series" else "watch"]

    override val content: Recycling? get() = grid.takeIf { status.visibility != VISIBLE }

    override fun defaultFocus(): View? = status.primary.takeIf { status.visibility == VISIBLE }
        ?: grid.cellFor(grid.focusIndex)?.takeIf { grid.count > 0 && grid.ready() } ?: backItem

    fun show(k: MediaKind) {
        kind = k
        req++
        studios = emptyList()
        grid.setCount(0, keepFocus = false)
        val series = k == MediaKind.SERIES
        head.first.text = if (series) t("studios.series") else t("studios.movies")
        head.second.text = t("path", if (series) t("watch.tab.series") else t("watch.tab.movies"), if (series) t("tab.networks") else t("tab.studios"))
        val r = req
        loading.bind(t("loading.hero"))
        rowTitle.visibility = INVISIBLE
        order.visibility = INVISIBLE
        grid.visibility = INVISIBLE
        status.visibility = GONE
        loading.visibility = VISIBLE
        MediaRepo.studios(act, k) { list ->
            if (r != req) return@studios
            loading.visibility = GONE
            if (list == null) {
                status.bindUnreachable(MediaRepo.status(act)?.name.orEmpty(), MediaRepo.lastError) { show(k) }
                status.visibility = VISIBLE
                if (isShown && unchosen()) status.primary.requestFocus()
                return@studios
            }
            studios = list
            rowTitle.text = t("path", if (series) t("tab.networks") else t("tab.studios"), list.size.toString())
            rowTitle.visibility = VISIBLE
            order.visibility = VISIBLE
            grid.visibility = VISIBLE
            grid.setCount(list.size, keepFocus = false)
            grid.rebind()
            if (isShown) grid.post { if (isShown && unchosen()) grid.focusCurrent(0) }
        }
    }

    private fun bindTile(c: StudioTile, i: Int) {
        val s = studios.getOrNull(i)
        c.payload = s
        c.name = s?.name.orEmpty()
        c.count = s?.let { titleCount(kind, it.count) }.orEmpty()
        c.stills(s?.images.orEmpty())
    }

    private fun clicked(c: StudioTile) {
        val s = c.payload as? Studio ?: return
        host.push(host.page(StudioPage::class.java) { StudioPage(host) }.also { it.show(kind, s) })
    }
}

/**
 * A studio's titles (f5-studio-seite): its name, „Filme · Studios · 12 Filme“, „12 Filme“ with „Neueste zuerst“, the
 * cards five a row from y 340, rows 260 apart, with their year, ✓ and progress; OK opens a title's details.
 */
@SuppressLint("ViewConstructor")
class StudioPage(host: StackHost) : StackPage(host) {
    private var kind = MediaKind.MOVIE
    private val backItem = back()
    private val head = heading("", "")
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(300f), contentW * 0.7f)
    private val order = text(textPaint(th.body, th.ink, 400, Paint.Align.RIGHT), right, px(300f), contentW * 0.3f, text = t("sort.newest"))
    private val covers: CoverGrid<MediaCard>
    private val grid: RecyclingGrid<MediaCard>
    private val loading = LoadingBlock(this, th)
    private val status = StatusBlock(this, th)
    private var items: List<MediaItem> = emptyList()
    private var studio: Studio? = null
    private var req = 0
    private var askedChanges = 0

    init {
        covers = CoverGrid(this, th, px(340f), px(200f), px(60f), {
            MediaCard(context, th).also { c ->
                c.barRoom = true
                c.onClick = { (c.payload as? MediaItem)?.let { openItem(host, it) } }
                c.onLongPress = { (c.payload as? MediaItem)?.let { showOptions(this, c, it) { load() } } }
            }
        }) { c, i -> bindCard(c, i) }
        grid = covers.grid
        addView(loading, LayoutParams(-1, -1))
        addView(status, LayoutParams(-1, -1))
        status.visibility = GONE
    }

    override val art: String? get() = th.pages[if (kind == MediaKind.SERIES) "watch.series" else "watch"]

    override val content: Recycling? get() = grid.takeIf { status.visibility != VISIBLE }

    override fun defaultFocus(): View? = status.primary.takeIf { status.visibility == VISIBLE }
        ?: grid.cellFor(grid.focusIndex)?.takeIf { grid.count > 0 && grid.ready() } ?: backItem

    /** Back from playback or a mark: the cards' ✓ and progress again. */
    override fun onShown() { if (studio != null && askedChanges != MediaRepo.changes) load() }
    override fun libraryChanged() = onShown()

    fun show(k: MediaKind, s: Studio) {
        kind = k
        studio = s
        items = emptyList()
        grid.setCount(0, keepFocus = false)
        head.first.text = s.name
        val series = k == MediaKind.SERIES
        val path = t("path", if (series) t("watch.tab.series") else t("watch.tab.movies"), if (series) t("tab.networks") else t("tab.studios"))
        head.second.text = t("path", path, titleCount(k, s.count))
        rowTitle.text = titleCount(k, s.count)
        loading.bind(t("loading.hero"))
        rowTitle.visibility = INVISIBLE
        order.visibility = INVISIBLE
        grid.visibility = INVISIBLE
        status.visibility = GONE
        loading.visibility = VISIBLE
        load()
    }

    private fun load() {
        val s = studio ?: return
        req++
        val r = req
        askedChanges = MediaRepo.changes
        MediaRepo.page(act, MediaQuery(kind, MediaSort.RELEASED, studio = s.id, limit = LIMIT, facts = emptySet(), image = ImageKind.CARD)) { p ->
            if (r != req) return@page
            loading.visibility = GONE
            if (p == null) {
                status.bindUnreachable(MediaRepo.status(act)?.name.orEmpty(), MediaRepo.lastError) { load() }
                status.visibility = VISIBLE
                if (isShown && unchosen()) status.primary.requestFocus()
                return@page
            }
            val same = items.map { it.id } == p.items.map { it.id }
            items = p.items
            rowTitle.text = titleCount(kind, p.total)
            head.second.text = t("path", t("path", if (kind == MediaKind.SERIES) t("watch.tab.series") else t("watch.tab.movies"),
                if (kind == MediaKind.SERIES) t("tab.networks") else t("tab.studios")), titleCount(kind, p.total))
            rowTitle.visibility = VISIBLE
            order.visibility = VISIBLE
            grid.visibility = VISIBLE
            grid.setCount(items.size, keepFocus = same)
            grid.rebind()
            if (isShown && !same) grid.post { if (isShown && unchosen()) grid.focusCurrent(0) }
        }
    }

    private fun bindCard(c: MediaCard, i: Int) {
        val item = items.getOrNull(i)
        c.payload = item
        c.title = item?.title.orEmpty()
        c.subtitle = item?.year?.takeIf { it > 0 }?.toString().orEmpty()
        c.watched = item?.played == true
        c.progress = if (item != null && LibraryView.started(item)) item.progress else -1f
        c.loadPicture(item?.image(ImageKind.CARD, covers.cellW.toInt()), covers.cellW.toInt(), covers.cellH.toInt()) { c.image = it }
    }

    private companion object {
        /** A studio's titles in one answer (the cards only). */
        const val LIMIT = 300
    }
}
