package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.view.View
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.ui.kit.CoverGrid
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * The genres (render.py "grid", 23/24): a card per genre (its picture, else the design's card art) in its grid
 * of five ([CoverGrid]); OK opens the genre's titles ([OverviewPage]).
 */
@SuppressLint("ViewConstructor")
class GenresPage(host: StackHost) : StackPage(host) {
    private var kind = MediaKind.MOVIE
    private val backItem = back()
    private val head = heading("", "")
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(310f), contentW, text = t("genres.row"))
    private val covers: CoverGrid<MediaCard>
    private val grid: RecyclingGrid<MediaCard>
    private val loading = LoadingBlock(this, th)
    private val status = StatusBlock(this, th)
    private var genres: List<Genre> = emptyList()
    private var req = 0

    init {
        // render.py "grid": 200 px tall cards from y 350, rows 270 apart.
        covers = CoverGrid(this, th, px(350f), px(200f), px(70f), { MediaCard(context, th).also { c -> c.onClick = { clicked(c) } } }) { c, i -> bindCell(c, i) }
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
        genres = emptyList()
        grid.setCount(0, keepFocus = false)
        head.first.text = if (k == MediaKind.SERIES) t("genres.series") else t("genres.movies")
        head.second.text = t("path", if (k == MediaKind.SERIES) t("watch.tab.series") else t("watch.tab.movies"), t("tab.genres"))
        val r = req
        loading.bind(t("loading.hero"))
        rowTitle.visibility = INVISIBLE
        grid.visibility = INVISIBLE
        status.visibility = GONE
        loading.visibility = VISIBLE
        MediaRepo.genres(act, k) { list ->
            if (r != req) return@genres
            loading.visibility = GONE
            // The library did not answer (20): the reason and „Erneut versuchen“, not an empty grid under „Filmgenres“.
            if (list == null) {
                status.bindUnreachable(MediaRepo.status(act)?.name.orEmpty(), MediaRepo.lastError) { show(k) }
                status.visibility = VISIBLE
                if (isShown && unchosen()) status.primary.requestFocus()
                return@genres
            }
            genres = list
            rowTitle.visibility = VISIBLE
            grid.visibility = VISIBLE
            grid.setCount(genres.size, keepFocus = false)
            grid.rebind()
            if (isShown) grid.post { if (isShown && unchosen()) grid.focusCurrent(0) }
        }
    }

    private fun bindCell(c: MediaCard, i: Int) {
        val g = genres.getOrNull(i)
        c.payload = g
        c.title = g?.name.orEmpty()
        c.progress = -1f
        c.loadPicture(g?.image ?: th.tileArtUrl(i), covers.cellW.toInt(), covers.cellH.toInt()) { c.image = it }
    }

    private fun clicked(c: MediaCard) {
        val g = c.payload as? Genre ?: return
        host.push(host.page(OverviewPage::class.java) { OverviewPage(host) }.also { it.showGenre(kind, g) })
    }
}
