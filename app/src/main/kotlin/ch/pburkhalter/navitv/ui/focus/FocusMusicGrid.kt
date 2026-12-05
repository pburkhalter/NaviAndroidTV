package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import ch.pburkhalter.navitv.content.MusicEntry
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.kindOf
import ch.pburkhalter.navitv.ui.pages.openMusic
import ch.pburkhalter.navitv.ui.pages.withCount
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * Fokus's library grid (docs/designs.md → Fokus): Alben, Interpreten (round), Playlists, Radio or a list of Für dich as
 * covers with their caption, eight to a row, under one small label with the count; paged like Klar's
 * ([ch.pburkhalter.navitv.ui.pages.MusicGridPage]). The path names the grid; the colour field follows the focused cover.
 */
@SuppressLint("ViewConstructor")
class FocusMusicGridPage(host: StackHost) : StackPage(host) {
    private var feature = MusicFeature.ALBUMS
    internal var libraryFeature: MusicFeature? = null
        private set
    private var title = ""
    private val label = text(textPaint(px(22f), th.muted, 500), m, px(LABEL_Y), contentW)
    private val note = text(textPaint(px(24f), th.muted), m, px(LABEL_Y + 70f), contentW)
    private val cellW = (contentW - (COLS - 1) * px(GAP)) / COLS
    private val cellH = cellW + px(MediaCard.SQUARE_LABEL)
    private val grid: RecyclingGrid<MediaCard>
    private var items = ArrayList<MusicEntry>()
    private var more = true
    private var loading = false
    private var req = 0
    private var total = -1
    private var focusArt: String? = null

    init {
        val pad = rimPad(th)
        val top = px(LABEL_Y + 26f)
        grid = RecyclingGrid(context, COLS, cellW, cellH, px(GAP), cellH + px(GAP_Y), {
            MediaCard(context, th, MediaCard.SQUARE, row = true).also { c ->
                c.onClick = { (c.payload as? MusicEntry)?.let { openMusic(host, it) } }
                // Up from the first row: the header's active section (the switch between the grids), never by geometry:
                // the search did not reach it from Interpreten's round cards (Tizen's rule).
                keys(c) { code ->
                    code == KeyEvent.KEYCODE_DPAD_UP && grid.focusIndex < COLS && libraryFeature != null &&
                        FocusHeader.sectionPart(act.root)?.requestFocus() == true
                }
            }
        }) { c, i ->
            val e = items.getOrNull(i)
            c.payload = e
            c.visibility = if (e == null) INVISIBLE else VISIBLE
            if (e != null) {
                c.title = e.item.title
                c.subtitle = if (e.item.kind == MusicKind.ARTIST) "" else e.item.subtitle
                c.radius = if (e.item.kind == MusicKind.ARTIST) cellW / 2 else px(10f)
                c.loadPicture(e.item.imageUrl, cellW.toInt(), cellW.toInt()) { c.image = it }
            }
            if (i >= items.size - 10) next()
        }
        putTvContent(grid, top - pad, m - pad, (contentW + 2 * pad).toInt(), WRAP_CONTENT)
    }

    /** The focused card's cover tints the page (the grids keep their own focus listeners). */
    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        (focused as? MediaCard)?.let { focused(it.payload as? MusicEntry) }
    }

    override val art: String? get() = focusArt
    override val crumb: String? get() = title.takeIf { it.isNotEmpty() }
    override val content: Recycling get() = grid

    override fun defaultFocus(): View? = grid.cellFor(grid.focusIndex)?.takeIf { grid.ready() }

    /** A list as it is (Für dich's rows): no further pages. */
    fun showList(t0: String, list: List<MusicEntry>) {
        libraryFeature = null
        req++
        title = t0
        items = ArrayList(list)
        more = false
        loading = false
        total = list.size
        label.text = withCount(t0, list.size)
        note.text = if (list.isEmpty()) t("music.empty") else ""
        grid.setCount(items.size, keepFocus = false)
        grid.rebind()
        if (isShown && items.isNotEmpty() && unchosen()) grid.focusCurrent(0)
    }

    fun show(f: MusicFeature) {
        libraryFeature = f
        feature = f
        req++
        items = ArrayList()
        more = true
        loading = false
        total = -1
        grid.setCount(0, keepFocus = false)
        note.text = ""
        title = when (f) {
            MusicFeature.ARTISTS -> t("music.artists")
            MusicFeature.PLAYLISTS -> t("music.playlists")
            MusicFeature.STATIONS -> t("music.radio")
            else -> t("music.albums")
        }
        val row = when (f) {
            MusicFeature.ARTISTS -> t("music.your_artists")
            MusicFeature.PLAYLISTS -> t("music.your_playlists")
            MusicFeature.STATIONS -> t("music.your_stations")
            else -> t("music.your_albums")
        }
        label.text = row
        val r = req
        kindOf(f)?.let { k ->
            MusicRepo.count(act, k) { n ->
                if (r != req || n < 0) return@count
                total = n
                label.text = withCount(row, n)
                if (items.size >= n) more = false
            }
        }
        next()
    }

    /** The next page (one request at a time; stops at a short page or the total). */
    private fun next() {
        if (loading || !more) return
        loading = true
        val r = req
        val start = items.size
        MusicRepo.list(act, feature, start, MusicRepo.PAGE) { list ->
            if (r != req) return@list
            loading = false
            if (list == null) { if (start == 0) note.text = t("error.hero"); return@list }
            items.addAll(list)
            more = list.isNotEmpty() && feature != MusicFeature.STATIONS && (total < 0 || items.size < total)
            val first = start == 0
            grid.setCount(items.size, keepFocus = !first)
            grid.rebind()
            if (first) {
                note.text = if (items.isEmpty()) t("music.empty") else ""
                if (isShown && items.isNotEmpty() && unchosen()) grid.focusCurrent(0)
            }
        }
    }

    private fun focused(e: MusicEntry?) {
        val a = e?.item?.imageUrl?.let { ThemeArt.COVER + it } ?: return
        if (a != focusArt) { focusArt = a; host.artChanged(this) }
    }

    private companion object {
        const val COLS = 8
        const val GAP = 26f
        const val GAP_Y = 14f
        const val LABEL_Y = 160f
    }
}
