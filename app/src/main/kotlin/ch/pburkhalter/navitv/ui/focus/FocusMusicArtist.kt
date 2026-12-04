package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.MusicEntry
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.pages.StatusBlock
import ch.pburkhalter.navitv.ui.pages.MusicViews
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.pages.openMusic
import ch.pburkhalter.navitv.ui.pages.playAndShow
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint

/**
 * Fokus's artist (docs/designs.md → Fokus; mockup docs/designs/fokus/musik_kuenstler.png): the round picture at the left
 * with ▶ Abspielen and Zufällig under it, together as wide as the picture; at the right the name, its line, „Beliebt“
 * (the top five tracks: OK plays from there) and the albums (or related artists) as a row of covers. The colour field is
 * the picture's. Data like Klar's artist page ([ch.pburkhalter.navitv.ui.pages.ArtistMusicPage]): [MusicRepo.artist].
 */
@SuppressLint("ViewConstructor")
class FocusArtistPage(host: StackHost) : StackPage(host) {
    private val picture = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = px(PIC) / 2 }
    private val play = FButton(context, th, t("focus.music.play"), R.drawable.ic_play_fill)
    private val shuffle = FButton(context, th, t("focus.music.shuffle"), centred = true)
    private val colX = px(COL)
    private val name = text(textPaint(px(72f), th.ink, 700), colX, px(240f), right - colX)
    private val meta = text(textPaint(px(24f), th.muted), colX, px(292f), right - colX)
    private val topTitle = text(textPaint(px(22f), th.muted, 500), colX, px(368f), right - colX, text = t("focus.music.popular"))
    private val topRows = List(TOP_N) { TrackRow(context, th) }
    private val allTracks = FButton(context, th, t("music.all_tracks"), centred = true)
    private val rowTitle = text(textPaint(px(22f), th.muted, 500), m, px(ROW_Y), contentW)
    private val cellW = (contentW - 6 * px(GAP)) / 7
    private val row: RecyclingRow<MediaCard>
    private val status = StatusBlock(this, th)
    private var entry: MusicEntry? = null
    private var top: List<MusicEntry> = emptyList()
    private var items: List<MusicEntry> = emptyList()
    private var art0: String? = null
    private var req = 0

    override val art: String? get() = art0
    override val crumb: String? get() = entry?.item?.title

    init {
        val pw = px(PIC)
        item(picture, px(176f), px(170f), pw, pw)
        val h = px(60f)
        val gap = px(16f)
        val sw = shuffle.wantedWidth(h) - 2 * shuffle.pad
        item(play, px(176f), px(170f) + pw + px(36f), pw - sw - gap, h)
        item(shuffle, px(176f) + pw - sw, px(170f) + pw + px(36f), sw, h)
        topRows.forEachIndexed { i, r ->
            item(r, colX - px(20f), px(392f) + i * px(66f), right - colX + px(20f), px(60f))
            r.number = (i + 1).toString()
            r.onClick = { top.getOrNull(i)?.let { playAndShow(host, it) } }
            keys(r) { code -> code == KeyEvent.KEYCODE_DPAD_LEFT && play.requestFocus() }
        }
        val pad = rimPad(th)
        val ch = cellW + px(MediaCard.SQUARE_LABEL)
        row = RecyclingRow(context, cellW, ch, px(GAP), {
            MediaCard(context, th, MediaCard.SQUARE, row = true).also { c -> c.onClick = { (c.payload as? MusicEntry)?.let { openMusic(host, it) } } }
        }) { c, i ->
            val e = items.getOrNull(i)
            c.payload = e
            c.visibility = if (e == null) INVISIBLE else VISIBLE
            if (e != null) {
                c.title = e.item.title
                c.subtitle = e.item.subtitle
                c.radius = px(10f)
                c.loadPicture(e.item.imageUrl, cellW.toInt(), cellW.toInt()) { c.image = it }
            }
        }
        put(row, m - pad, px(ROW_Y + 22f) - pad, contentW + 2 * pad, ch + 2 * pad)
        play.onClick = { entry?.let { playAndShow(host, it) } }
        shuffle.onClick = { entry?.let { e -> MusicRepo.shuffle(e) { err -> err?.let(act::toast) } } }
        addView(status, FrameLayout.LayoutParams(-1, -1))
        status.visibility = GONE
    }

    override fun defaultFocus(): View = if (status.visibility == VISIBLE) status.primary else play

    override fun reloadPictures() {
        super.reloadPictures()
        val s = px(PIC).toInt()
        picture.loadPicture(picture.payload as? String, s, s) { picture.image = it }
    }

    fun bind(e: MusicEntry) {
        entry = e
        val r = ++req
        name.text = e.item.title
        meta.text = e.item.detail.orEmpty()
        top = emptyList()
        items = emptyList()
        bindTop()
        rowTitle.text = ""
        row.setCount(0, keepFocus = false)
        status.visibility = GONE
        image(e.item.largeImageUrl ?: e.item.imageUrl)
        MusicRepo.artist(e) { page ->
            if (r != req) return@artist
            if (page == null) {
                status.bindUnreachable(e.service.name, MusicRepo.lastError) { bind(e) }
                status.visibility = VISIBLE
                if (isShown && unchosen()) status.primary.requestFocus()
                return@artist
            }
            val a = MusicEntry(e.service, page.artist)
            entry = a
            name.text = a.item.title
            a.item.detail?.let { meta.text = it }
            if (e.item.imageUrl == null) image(a.item.largeImageUrl ?: a.item.imageUrl)
            top = page.topTracks.map { MusicEntry(e.service, it) }
            bindTop()
            val own = page.albums.isNotEmpty()
            items = (if (own) page.albums else page.related).map { MusicEntry(e.service, it) }
            rowTitle.text = if (own) t("music.albums") else if (items.isNotEmpty()) t("music.more_artists") else ""
            row.setCount(items.size, keepFocus = false)
            row.rebind()
        }
    }

    /** „Beliebt“: the first five tracks; „Alle Titel ›“ when there are more. */
    private fun bindTop() {
        topTitle.visibility = if (top.isEmpty()) INVISIBLE else VISIBLE
        topRows.forEachIndexed { i, r ->
            val e = top.getOrNull(i)
            r.visibility = if (e == null) GONE else VISIBLE
            r.title = e?.item?.title.orEmpty()
            // A track's second line is its artist: the page names it already.
            r.length = ""
        }
        if (top.size > TOP_N) {
            if (allTracks.parent == null) {
                val h = px(48f)
                item(allTracks, colX, px(392f) + TOP_N * px(66f) + px(6f), allTracks.wantedWidth(h) - 2 * allTracks.pad, h)
                allTracks.onClick = { entry?.let { e -> MusicViews.allTracks(host, t("music.all_tracks"), e, top) } }
            }
            allTracks.visibility = VISIBLE
        } else allTracks.visibility = GONE
    }

    private fun image(url: String?) {
        art0 = url?.let { ThemeArt.COVER + it }
        host.artChanged(this)
        picture.payload = url
        val s = px(PIC).toInt()
        picture.loadPicture(url, s, s) { picture.image = it }
    }

    private companion object {
        const val PIC = 420f
        const val COL = 720f
        const val TOP_N = 5
        const val ROW_Y = 820f
        const val GAP = 26f
    }
}
