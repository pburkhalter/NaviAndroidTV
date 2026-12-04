package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.MusicEntry
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.pages.MediaText
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.pages.playAndShow
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.rowsHeight
import ch.pburkhalter.navitv.ui.pages.showPlayer
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.trackCount
import ch.pburkhalter.navitv.util.TimeText

/**
 * Fokus's album and playlist (docs/designs.md → Fokus; mockup docs/designs/fokus/musik_album.png): the cover at the left
 * with ▶ Abspielen and Zufällig under it, together as wide as the cover; the title, the artist and its line at the
 * right, the tracks under them (number, title, length; the one that plays in the accent). Paged like Klar's
 * ([ch.pburkhalter.navitv.ui.pages.TrackListPage]); OK on a track plays from there in its album or playlist.
 */
@SuppressLint("ViewConstructor")
class FocusAlbumPage(host: StackHost) : StackPage(host) {
    private val cover = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = px(12f) }
    private val play = FButton(context, th, t("focus.music.play"), R.drawable.ic_play_fill)
    private val shuffle = FButton(context, th, t("focus.music.shuffle"), centred = true)
    private val colX = px(800f)
    private val title = text(textPaint(px(72f), th.ink, 700), colX, px(240f), right - colX)
    private val meta = text(textPaint(px(24f), th.muted), colX, px(292f), right - colX)
    private val note = text(textPaint(px(24f), th.muted), colX, px(400f), right - colX, maxLines = 2)
    private val list: RecyclingGrid<TrackRow>
    private var entry: MusicEntry? = null
    private var tracks = ArrayList<MusicEntry>()
    private var more = true
    private var loading = false
    private var req = 0
    private var coverArt: String? = null
    private var playingUri: String? = null

    override val art: String? get() = coverArt
    /** „Alle Titel“ names itself in the path (its artist is the place before it). */
    private var crumbText: String? = null
    override val crumb: String? get() = crumbText ?: entry?.item?.title

    init {
        val cw = px(520f)
        item(cover, px(176f), px(170f), cw, cw)
        val h = px(60f)
        val gap = px(16f)
        val shuffleW = shuffle.wantedWidth(h) - 2 * shuffle.pad
        item(play, px(176f), px(730f), cw - shuffleW - gap, h)
        item(shuffle, px(176f) + cw - shuffleW, px(730f), shuffleW, h)
        val pad = rimPad(th)
        val listY = px(352f)
        list = RecyclingGrid(context, 1, right - colX, px(64f), 0f, px(72f), {
            TrackRow(context, th).also { r ->
                r.onClick = { (r.payload as? MusicEntry)?.let { playAndShow(host, it) } }
                keys(r) { code -> code == KeyEvent.KEYCODE_DPAD_LEFT && play.requestFocus() }
            }
        }) { c, i -> bindRow(c, i) }
        put(list, colX - pad, listY - pad, right - colX + 2 * pad, rowsHeight(th, listY, px(64f), px(72f)))
        for (b in listOf(play, shuffle)) keys(b) { code ->
            code == KeyEvent.KEYCODE_DPAD_RIGHT && (b === shuffle || shuffle.visibility != VISIBLE) && list.count > 0 && list.focusCurrent()
        }
    }

    /** One OK plays the album (▶ first), like Klar's. */
    override fun defaultFocus(): View? = play

    override fun reloadPictures() {
        val url = cover.payload as? String
        val s = px(520f).toInt()
        cover.loadPicture(url, s, s) { cover.image = it }
    }

    fun bind(e: MusicEntry) {
        entry = e
        val playlist = e.item.kind == MusicKind.PLAYLIST
        pictures = playlist
        artistTracks = false
        crumbText = null
        title.text = e.item.title
        meta.text = listOf(e.item.subtitle, e.item.detail.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ")
        play.onClick = { playAndShow(host, e) }
        val canShuffle = MusicFeature.SHUFFLE in e.service.features && (playlist || e.item.kind == MusicKind.ALBUM)
        shuffle.visibility = if (canShuffle) VISIBLE else GONE
        shuffle.onClick = {
            MusicRepo.shuffle(e) { err -> if (!err.isNullOrEmpty()) host.main.say(err, 5) }
            showPlayer(host, e.item)
        }
        if (!canShuffle) resize(play, px(520f))
        else resize(play, px(520f) - (shuffle.wantedWidth(px(60f)) - 2 * shuffle.pad) - px(16f))
        val url = e.item.largeImageUrl ?: e.item.imageUrl
        cover.payload = url
        reloadPictures()
        coverArt = url?.let { ThemeArt.COVER + it }
        host.artChanged(this)
        reset()
        if (e.item.tracksHidden) { note.text = t("music.as_whole"); more = false; return }
        next()
    }

    override fun onShown() {
        // The track that plays now is in the accent: what the service tells while the page shows.
        MusicRepo.watch(act, this) { n ->
            val u = n?.np?.trackUri
            if (u != playingUri) { playingUri = u; list.rebind() }
        }
    }

    override fun onHidden() = MusicRepo.unwatch(this)

    private fun reset() {
        req++
        tracks = ArrayList()
        more = true
        loading = false
        note.text = ""
        list.setCount(0, keepFocus = false)
    }

    private fun next() {
        val e = entry ?: return
        if (loading || !more) return
        loading = true
        val r = req
        val start = tracks.size
        MusicRepo.tracks(e, start, MusicRepo.PAGE) { got ->
            if (r != req) return@tracks
            loading = false
            if (got == null) { if (start == 0) note.text = t("error.hero"); return@tracks }
            more = got.size >= MusicRepo.PAGE
            tracks.addAll(got)
            list.setCount(tracks.size, keepFocus = start > 0)
            list.rebind()
            if (start == 0) {
                if (tracks.isEmpty()) note.text = t("music.empty")
                // The length once the first page is there („10 Titel · 41 Min.“) after the artist.
                val min = (tracks.sumOf { it.item.durationMs } / 60_000).toInt()
                val count = listOfNotNull(trackCount(tracks.size) + if (more) "+" else "", MediaText.runtime(min).takeIf { !more && min > 0 })
                    .joinToString(" · ")
                // A playlist's own line already counts its tracks („Playlist · 5 Titel“): only its kind stays.
                val own = if (e.item.kind == MusicKind.PLAYLIST) e.item.subtitle.substringBefore(" · ") else e.item.subtitle
                meta.text = listOf(own, count).filter { it.isNotEmpty() }.joinToString(" · ")
            }
        }
    }

    /** The rows show each track's cover and artist (a playlist, „Alle Titel“). */
    private var pictures = false
    /** An artist's tracks: their second line would only repeat the artist. */
    private var artistTracks = false

    /**
     * An artist's „Alle Titel“ (Klar's [ch.pburkhalter.navitv.ui.pages.TrackListPage.bindTracks]): its picture, its name,
     * the tracks as they are (no further pages); ▶ plays the artist.
     */
    fun bindTracks(heading: String, artist: MusicEntry, all: List<MusicEntry>) {
        entry = artist
        pictures = true
        artistTracks = true
        crumbText = heading
        title.text = artist.item.title
        meta.text = heading + " · " + trackCount(all.size)
        play.onClick = { playAndShow(host, artist) }
        shuffle.visibility = GONE
        resize(play, px(520f))
        val url = artist.item.largeImageUrl ?: artist.item.imageUrl
        cover.payload = url
        reloadPictures()
        coverArt = url?.let { ThemeArt.COVER + it }
        host.artChanged(this)
        reset()
        more = false
        tracks = ArrayList(all)
        list.setCount(all.size, keepFocus = false)
        list.rebind()
        if (all.isEmpty()) note.text = t("music.empty")
    }

    private fun bindRow(c: TrackRow, i: Int) {
        val e = tracks.getOrNull(i)
        c.withPicture = pictures
        c.sub = if (pictures && !artistTracks) e?.item?.subtitle.orEmpty() else ""
        if (pictures && e != null) {
            val s = px(50f).toInt()
            c.loadPicture(e.item.imageUrl, s, s) { c.image = it }
        }
        c.payload = e
        c.number = if (e == null) "" else (i + 1).toString()
        c.title = e?.item?.title.orEmpty()
        c.length = e?.item?.durationMs?.takeIf { it > 0 }?.let { TimeText.duration(it) }.orEmpty()
        c.playing = e != null && e.item.uri == playingUri
        if (i >= tracks.size - 10) next()
    }
}

/** A track's row: its number, title and length; the one that plays in the accent; focused white with dark text. */
@SuppressLint("ViewConstructor")
class TrackRow(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    var number = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var title = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var length = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var playing = false
        set(v) { if (v == field) return; field = v; tint(); invalidate() }
    /** The track's own small cover and its artist after the title (a playlist, „Alle Titel“). */
    var withPicture = false
        set(v) { if (v == field) return; field = v; invalidate() }
    var sub = ""
        set(v) { if (v == field) return; field = v; invalidate() }
    var image: android.graphics.Bitmap? = null
        set(v) { if (v === field) return; field = v; invalidate() }
    private val thumb = RectF()
    private val thumbPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val thumbClip = android.graphics.Path()
    private val subPaint = textPaint(th.px(20f), th.muted, 400)
    private val subFit = Fitted(subPaint)
    private val num = textPaint(th.px(21f), th.muted, 400, Paint.Align.RIGHT)
    private val name = textPaint(th.px(24f), th.ink, 400)
    private val len = textPaint(th.px(21f), th.muted, 400, Paint.Align.RIGHT)
    private val lit = fillPaint(th.focusSolid ?: th.ink)
    private val fit = Fitted(name)

    init { tint() }

    override fun sized() {
        radius = th.px(12f)
        val s = box.height() - th.px(14f)
        thumb.set(box.left + th.px(70f), box.centerY() - s / 2, box.left + th.px(70f) + s, box.centerY() + s / 2)
        thumbClip.rewind()
        thumbClip.addRoundRect(thumb, th.px(6f), th.px(6f), android.graphics.Path.Direction.CW)
    }

    private fun tint() {
        val f = isFocused
        name.color = if (f) FocusHeader.FOCUS_INK else if (playing) th.on else th.ink
        num.color = if (f) FOCUS_MUTED else if (playing) th.on else th.muted
        len.color = if (f) FOCUS_MUTED else th.muted
        subPaint.color = if (f) FOCUS_MUTED else th.muted
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        tint()
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onDraw(canvas: Canvas) {
        if (isFocused) canvas.drawRoundRect(box, radius, radius, lit)
        val base = box.centerY() - (name.ascent() + name.descent()) / 2
        canvas.drawText(number, box.left + th.px(50f), base, num)
        canvas.drawText(length, box.right - th.px(20f), base, len)
        if (!withPicture) {
            canvas.drawText(fit.of(title, box.width() - th.px(200f)), box.left + th.px(74f), base, name)
            return
        }
        image?.let { b ->
            canvas.save()
            canvas.clipPath(thumbClip)
            canvas.drawBitmap(b, null, thumb, thumbPaint)
            canvas.restore()
        }
        val x = thumb.right + th.px(20f)
        val w = box.right - th.px(150f) - x
        val shown = fit.of(title, w * 0.62f)
        val tw = name.measureText(shown)
        canvas.drawText(shown, x, base, name)
        if (sub.isNotEmpty()) canvas.drawText(subFit.of(sub, w - tw - th.px(16f)), x + tw + th.px(16f), base, subPaint)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}

    companion object {
        /** The muted text on a focused (white) row. */
        private const val FOCUS_MUTED = 0xFF3A3D44.toInt()
    }
}
