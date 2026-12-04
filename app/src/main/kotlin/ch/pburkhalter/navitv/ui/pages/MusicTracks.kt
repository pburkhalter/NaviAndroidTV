package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.view.View
import ch.pburkhalter.navitv.content.MusicEntry
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * An album's or playlist's tracks (13, 52): the panel with its title, "Ambient · Neoklassik" / "5 Titel · 28 Min." and
 * ▷, the tracks on the right ("01 · Anfang", their length; paged). A playlist whose tracks the service does not list
 * plays as a whole. OK on a track plays from there in its album or playlist.
 */
@SuppressLint("ViewConstructor")
class TrackListPage(host: StackHost) : SplitPage(host, playIcon = true) {
    private var entry: MusicEntry? = null
    private var tracks = ArrayList<MusicEntry>()
    private var more = true
    private var loading = false
    private var req = 0
    private var coverArt: String? = null
    /** A fixed list (an artist's tracks) instead of a container's. */
    private var fixed: List<MusicEntry>? = null

    override val art: String? get() = coverArt ?: th.pages["music"]

    /** ▷ first (one OK plays the album, owner 2026-11-24), the tracks when there is none. */
    override fun defaultFocus(): View? = action.takeIf { it.visibility == VISIBLE } ?: super.defaultFocus()

    fun bind(e: MusicEntry) {
        entry = e
        fixed = null
        val playlist = e.item.kind == MusicKind.PLAYLIST
        head.first.text = e.item.title
        head.second.text = if (playlist) t("music.playlist_path", e.item.subtitle.ifEmpty { t("music.your_music") })
            else listOf(t("music.album"), e.item.subtitle).filter { it.isNotEmpty() }.joinToString(" · ")
        hero.text = e.item.title
        meta.text = e.item.detail.orEmpty()
        desc.text = if (playlist) t("music.playlist_hint") else t("music.album_hint")
        actionLabel(if (playlist) t("music.play_playlist") else t("music.play_album"))
        action.onClick = { playAndShow(host, e) }
        // 13: "Zufallswiedergabe" where the service can shuffle (shuffle on, then the album or playlist).
        val canShuffle = MusicFeature.SHUFFLE in e.service.features && (playlist || e.item.kind == MusicKind.ALBUM)
        secondLabel(if (canShuffle) t("music.shuffle") else "") {
            MusicRepo.shuffle(e) { err -> if (!err.isNullOrEmpty()) host.main.say(err, 5) }
            showPlayer(host, e.item)
        }
        listLabel.text = t("music.tracks")
        coverArt = ThemeArt.artOf(th, e.item.largeImageUrl ?: e.item.imageUrl)
        reset()
        if (e.item.tracksHidden) { note.text = t("music.as_whole"); more = false; return }
        next()
    }

    /** An artist's tracks ("Alle Titel" on 14). */
    fun bindTracks(title: String, artist: MusicEntry, list: List<MusicEntry>) {
        entry = null
        fixed = list
        head.first.text = title
        head.second.text = t("music.artist")
        hero.text = artist.item.title
        meta.text = trackCount(list.size)
        desc.text = t("music.artist_hint")
        actionLabel(t("music.play_artist"))
        action.onClick = { playAndShow(host, artist) }
        secondLabel("")
        listLabel.text = t("music.tracks")
        coverArt = ThemeArt.artOf(th, artist.item.largeImageUrl ?: artist.item.imageUrl)
        reset()
        more = false
        tracks.addAll(list)
        list.setCountAndFocus()
    }

    private fun reset() {
        req++
        tracks = ArrayList()
        more = true
        loading = false
        note.text = ""
        list.setCount(0, keepFocus = false)
    }

    private fun List<MusicEntry>.setCountAndFocus() {
        this@TrackListPage.list.setCount(tracks.size, keepFocus = false)
        this@TrackListPage.list.rebind()
        if (isEmpty()) note.text = t("music.empty")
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
            // Failed: asked again when the list needs more (the next scroll).
            if (got == null) { if (start == 0) note.text = t("error.hero"); return@tracks }
            val l = got
            more = l.size >= MusicRepo.PAGE
            tracks.addAll(l)
            list.setCount(tracks.size, keepFocus = start > 0)
            list.rebind()
            if (start == 0) {
                if (tracks.isEmpty()) note.text = t("music.empty")
                // The playlist's length once its first page is there ("5 Titel · 28 Min."), the album's genre stays.
                if (e.item.kind == MusicKind.PLAYLIST || e.item.detail == null) {
                    val min = (tracks.sumOf { it.item.durationMs } / 60_000).toInt()
                    meta.text = listOf(trackCount(tracks.size) + if (more) "+" else "", MediaText.runtime(min).takeIf { !more && min > 0 })
                        .filterNotNull().joinToString(" · ")
                }
            }
        }
    }

    override fun bindRow(c: ListRow, i: Int) {
        val e = tracks.getOrNull(i)
        c.payload = e
        c.title = e?.let { (if (i < 9) "0${i + 1}" else "${i + 1}") + " · " + it.item.title }.orEmpty()
        c.value = e?.item?.durationMs?.takeIf { it > 0 }?.let { ch.pburkhalter.navitv.util.TimeText.duration(it) }.orEmpty()
        if (i >= tracks.size - 10) next()
    }

    override fun rowClicked(c: ListRow) { (c.payload as? MusicEntry)?.let { playAndShow(host, it) } }
}

/**
 * An artist (14): the round picture, the name, ▷ (plays the artist), "Alle Titel"; the row "Alben" (only the artist's
 * own) or, without any, "Weitere Interpreten".
 */
@SuppressLint("ViewConstructor")
class ArtistMusicPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading("", t("music.artist"))
    private val cover = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = th.artistRadius }
    private val hx = m + px(400f)
    private val heroTitle = text(textPaint(th.title, th.ink, 700), hx, px(364f), right - hx)
    private val heroMeta = text(textPaint(th.bodyLarge, th.muted), hx, px(410f), right - hx)
    private val heroText = text(textPaint(th.body, th.ink), hx, px(454f), right - hx)
    private val play = TextButton(context, th, t("music.play_artist"), primary = true, play = true)
    private val all = TextButton(context, th, t("music.all_tracks"), primary = false)
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(707f), contentW * 0.7f)
    private val cardW = (contentW - 4 * th.cardGap) / 5
    private val row: RecyclingRow<MediaCard>
    private val status = StatusBlock(this, th)
    private var entry: MusicEntry? = null
    private var items: List<MusicEntry> = emptyList()
    private var top: List<MusicEntry> = emptyList()
    private var coverArt: String? = null
    private var req = 0

    init {
        item(cover, m, px(270f), px(350f), px(350f))
        val pw = play.widthFor()
        item(play, hx, px(500f), pw, th.buttonHeight)
        item(all, hx + pw + px(20f), px(500f), all.widthFor(), th.buttonHeight)
        val pad = rimPad(th)
        row = RecyclingRow(context, cardW, px(200f), th.cardGap, {
            MediaCard(context, th, MediaCard.CARD, row = true).also { c -> c.onClick = { (c.payload as? MusicEntry)?.let { openMusic(host, it) } } }
        }) { c, i -> bindMusicCard(c, items.getOrNull(i), cardW.toInt(), px(200f).toInt()) }
        put(row, m - pad, px(735f) - pad, contentW + 2 * pad, px(200f) + 2 * pad)
        play.onClick = { entry?.let { playAndShow(host, it) } }
        all.onClick = { entry?.let { e -> MusicViews.allTracks(host, t("music.all_tracks"), e, top) } }
        addView(status, LayoutParams(-1, -1))
        status.visibility = GONE
    }

    override val art: String? get() = coverArt ?: th.pages["music"]

    /** ▷ first (one OK plays the artist, owner 2026-11-24); „Erneut versuchen“ when the service did not answer. */
    override fun defaultFocus(): View = if (status.visibility == VISIBLE) status.primary else play

    /** The picture, the texts, ▷, „Alle Titel“ and the row (hidden while the status view shows). */
    private val body: List<View> get() = listOf(cover, heroTitle, heroMeta, heroText, play, rowTitle, row)

    /** The artist's page could not be read (20): the reason and „Erneut versuchen“ instead of a page without albums. */
    private fun failed(e: MusicEntry) {
        status.bindUnreachable(e.service.name, MusicRepo.lastError) { bind(e) }
        body.forEach { it.visibility = INVISIBLE }
        all.visibility = INVISIBLE
        status.visibility = VISIBLE
        if (isShown && (unchosen() || play.isFocused)) status.primary.requestFocus()
    }

    /** The round picture comes back with the row's pictures. */
    override fun reloadPictures() {
        super.reloadPictures()
        val s = px(350f).toInt()
        cover.loadPicture(cover.payload as? String, s, s) { cover.image = it }
    }

    fun bind(e: MusicEntry) {
        entry = e
        val r = ++req
        head.first.text = e.item.title
        heroTitle.text = e.item.title
        heroMeta.text = e.item.detail.orEmpty()
        heroText.text = t("music.artist_hint")
        rowTitle.text = ""
        items = emptyList()
        top = emptyList()
        row.setCount(0, keepFocus = false)
        all.visibility = INVISIBLE
        val wasFailed = status.visibility == VISIBLE
        status.visibility = GONE
        body.forEach { it.visibility = VISIBLE }
        if (wasFailed && isShown) play.requestFocus()
        image(e.item.largeImageUrl ?: e.item.imageUrl)
        MusicRepo.artist(e) { page ->
            if (r != req) return@artist
            if (page == null) return@artist failed(e)
            val a = MusicEntry(e.service, page.artist)
            entry = a
            head.first.text = a.item.title
            heroTitle.text = a.item.title
            a.item.detail?.let { heroMeta.text = it }
            if (e.item.imageUrl == null) image(a.item.largeImageUrl ?: a.item.imageUrl)
            top = page.topTracks.map { MusicEntry(e.service, it) }
            all.visibility = if (top.isEmpty()) INVISIBLE else VISIBLE
            val own = page.albums.isNotEmpty()
            items = (if (own) page.albums else page.related).map { MusicEntry(e.service, it) }
            rowTitle.text = if (own) t("music.albums") else if (items.isNotEmpty()) t("music.more_artists") else ""
            row.setCount(items.size, keepFocus = false)
            row.rebind()
        }
    }

    private fun image(url: String?) {
        coverArt = ThemeArt.artOf(th, url)
        host.artChanged(this)
        cover.payload = url
        val s = px(350f).toInt()
        cover.loadPicture(url, s, s) { cover.image = it }
    }
}
