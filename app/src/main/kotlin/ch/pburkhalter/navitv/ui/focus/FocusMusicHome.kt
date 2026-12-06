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
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.FRound
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.pages.MusicViews
import ch.pburkhalter.navitv.ui.pages.MusicStart
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.ScrollLayer
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.pages.StatusBlock
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.pages.openMusic
import ch.pburkhalter.navitv.ui.pages.openServices
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.pages.showPlayer
import ch.pburkhalter.navitv.ui.kit.textPaint

/**
 * Fokus's Musik start: the current cover and playback controls sit directly above the discovery rows.
 * The library and the guest sheet are reached through the header chooser. Data comes through [MusicRepo].
 * Keys by explicit rules ([FocusRowKeys], as Ansehen's Für dich), never by geometry — the headings („Deine
 * Top-Künstler ›“) lie between rows of different shapes (square covers, round artists): Down from a card to the nearest
 * card of the next row, Up to its row's heading, from there to the card left in the row above (the first row: the
 * playback controls, else the header's sections); Down on a heading to its row, Left/Right on it stay.
 */
@SuppressLint("ViewConstructor")
class FocusMusicHomePage(host: StackHost) : StackPage(host), MusicStart {
    private val layer = object : ScrollLayer(context, px(CLIP), px(CONTENT_BOTTOM)) {
        override fun requestChildFocus(child: View?, focused: View?) {
            super.requestChildFocus(child, focused)
            follow(focused)
        }
    }
    private val coverSize = px(PLAY_COVER)
    private val cover = MediaCard(context, th, MediaCard.PICTURE).apply {
        isFocusable = false
        radius = px(9f)
    }
    private val textX = m + coverSize + px(44f)
    private val title = layer.text(textPaint(px(50f), th.ink, 650), textX, px(306f), right - textX)
    private val nowLabel = layer.text(textPaint(px(22f), th.muted, 500), textX, px(238f), right - textX)
    private val artist = layer.text(textPaint(px(30f), th.muted), textX, px(353f), right - textX)
    private val previous = FRound(context, th, R.drawable.ic_skip_previous, t("music.previous"))
    private val toggle = FRound(context, th, R.drawable.ic_play_fill, t("music.play"))
    private val next = FRound(context, th, R.drawable.ic_skip_next, t("music.next"))
    private val player = FButton(context, th, t("music.open_player") + "  ›", centred = true, flat = true)
    private val playbackControls = listOf(previous, toggle, next, player)
    private var hasPlayback = false
    private var coverUrl: String? = null
    private val status = StatusBlock(this, th)
    private var now: MusicNow? = null
    private var last: Pair<MusicSource, LastPlayed>? = null
    private var focusArt: String? = null
    private var req = 0

    /** One row: its title and its recycled cards. */
    private inner class Row(val k: Int, val round: Boolean, val titleText: String, val open: () -> Unit) {
        var items: List<MusicEntry> = emptyList()
        val y get() = px((if (hasPlayback) ROW0 else ROW0_NO_PLAYBACK) + ROW_AT[k])
        private val title = layer.text(textPaint(px(22f), th.muted, 500), m, y, contentW * 0.7f, text = titleText)
        val link = RowLink(context, th, titleText + "  ›")
        val note = layer.text(textPaint(px(22f), th.muted), m, y + px(60f), contentW)
        private val n = if (round) 8 else 7
        val cellW = (contentW - (n - 1) * px(GAP)) / n
        private val pic = if (round) px(ROUND) else cellW
        val cellH = pic + px(if (round) MediaCard.ROUND_LABEL else MediaCard.SQUARE_LABEL)
        val row: RecyclingRow<MediaCard> = RecyclingRow(context, cellW, cellH, px(GAP), {
            MediaCard(context, th, if (round) MediaCard.ROUND else MediaCard.SQUARE, row = true).also { c ->
                c.onClick = { (c.payload as? MusicEntry)?.let { openMusic(host, it) } }
                keys(c) { code -> cardKey(this@Row, code) }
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

        init {
            val pad = rimPad(th)
            layer.put(row, m - pad, y + px(CARDS_BELOW) - pad, contentW + 2 * pad, cellH + 2 * pad)
            layer.item(link, m - px(14f), y - px(31f), link.wantedWidth, px(44f))
            link.onClick = open
            link.visibility = INVISIBLE
            keys(link) { code -> headingKey(this@Row, code) }
        }

        fun position() {
            layer.moveY(title, y - title.ascent)
            layer.moveY(note, y + px(60f) - note.ascent)
            layer.move(link, m - px(14f), y - px(31f))
            layer.moveY(row, y + px(CARDS_BELOW) - rimPad(th))
        }

        fun bind(list: List<MusicEntry>?) {
            items = list.orEmpty()
            title.visibility = if (items.isEmpty()) VISIBLE else INVISIBLE
            link.visibility = if (items.isEmpty()) INVISIBLE else VISIBLE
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
        layer.item(cover, m, px(PLAY_Y), coverSize, coverSize)
        val d = px(ACTION_H)
        for (button in listOf(previous, toggle, next)) layer.item(button, textX, px(ACTION_Y), d, d)
        layer.item(player, textX, px(ACTION_Y), player.wantedWidth(d) - 2 * player.pad, d)
        previous.onClick = { skip(MusicControl.PREVIOUS) }
        toggle.onClick = { togglePlayback() }
        next.onClick = { skip(MusicControl.NEXT) }
        player.onClick = { showPlayer(host, last?.second?.track?.takeIf { now?.np?.title.isNullOrEmpty() }) }
        for (button in playbackControls) {
            button.visibility = INVISIBLE
            keys(button) { code ->
                when (code) {
                    KeyEvent.KEYCODE_DPAD_UP -> focusSelector()
                    KeyEvent.KEYCODE_DPAD_DOWN -> firstShelf()?.row?.focusCurrent() == true
                    else -> false
                }
            }
        }
        addView(status, FrameLayout.LayoutParams(-1, -1))
        status.visibility = GONE
    }

    override val art: String?
        get() = focusArt ?: now?.np?.let { it.largeImageUrl ?: it.imageUrl }?.let { ThemeArt.COVER + it }
    override val crumb: String? get() = t("music.title")

    /** The focused card's cover tints the page (the grids keep their own focus listeners). */
    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        val entry = (focused as? MediaCard)?.payload as? MusicEntry
        val cover = entry?.item?.imageUrl?.let { ThemeArt.COVER + it }
        if (focusArt != cover) {
            focusArt = cover
            host.artChanged(this)
        }
    }

    private fun firstShelf() = rows.firstOrNull { it.items.isNotEmpty() }

    // Keys by explicit rules ([FocusRowKeys]): a row with cards shows its heading as a link.

    private fun shape() = rows.map { r -> r.items.isNotEmpty().let { FocusRowKeys.Row(shown = it, heading = it) } }

    /** A card of [r]'s row (the focused one: the row's focus index). */
    private fun cardKey(r: Row, code: Int): Boolean {
        val key = FocusRowKeys.key(code) ?: return false
        val row = r.row
        return go(FocusRowKeys.fromCard(shape(), r.k, row.focusIndex, key), row.left + row.centreX(row.focusIndex))
    }

    private fun headingKey(r: Row, code: Int): Boolean {
        val key = FocusRowKeys.key(code) ?: return false
        return go(FocusRowKeys.fromHeading(shape(), r.k, key), null)
    }

    /** Carries out [move]; [x] the centre of the card it leaves (in the layer), for the nearest card below. */
    private fun go(move: FocusRowKeys.Move, x: Float?): Boolean = when (move) {
        FocusRowKeys.Move.Stay -> true
        FocusRowKeys.Move.Along -> false
        // Above the first row: the playback controls, else the header's sections (the layer scrolls back up).
        FocusRowKeys.Move.Header -> {
            layer.to(0, animate = true)
            playbackFocus()?.requestFocus() ?: focusSelector()
            true
        }
        is FocusRowKeys.Move.Heading -> rows[move.row].link.requestFocus()
        is FocusRowKeys.Move.Card -> {
            val row = rows[move.row].row
            if (move.nearest && x != null) row.focusCurrent(row.nearestTo(x - row.left)) else row.focusCurrent()
            true
        }
    }

    private fun focusSelector() = FocusHeader.sectionPart(act.root)?.requestFocus() == true

    override fun defaultFocus(): View? = when {
        status.visibility == VISIBLE -> status.primary
        else -> firstShelf()?.row?.let { r -> r.cellFor(r.focusIndex)?.takeIf { r.ready() } } ?: playbackFocus()
    }

    override fun headerDown(): View? = playbackFocus() ?: defaultFocus()

    override fun chooser(): View? = FocusHeader.sectionPart(act.root) ?: headerDown()

    private fun playbackFocus(): View? = toggle.takeIf { it.visibility == VISIBLE } ?: player.takeIf { it.visibility == VISIBLE }

    override fun onShown() {
        MusicRepo.watch(act, this) { n -> now = n; bindNow() }
    }

    override fun onHidden() { MusicRepo.unwatch(this) }

    override fun dismiss(): Boolean {
        if (layer.scrollY == 0 || FocusHeader.sectionPart(act.root) != null) return false
        rows.forEach { it.row.toStart() }
        layer.to(0, animate = true)
        (playbackFocus() ?: defaultFocus())?.requestFocus() ?: focusSelector()
        return true
    }

    override fun load() {
        val svcs = MusicRepo.sources(act)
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

    private fun skip(action: MusicControl) {
        val source = now?.service ?: return
        MusicRepo.control(source, action) { it?.let(act::toast) }
    }

    private fun togglePlayback() {
        val live = now?.takeIf { it.np.title.isNotEmpty() }
        if (live != null) MusicRepo.control(live.service, MusicControl.TOGGLE) { it?.let(act::toast) }
        else last?.let { (source, played) -> MusicRepo.resume(source, played) { it?.let(act::toast) } }
    }

    private fun bindNow() {
        val live = now?.np?.takeIf { it.title.isNotEmpty() }
        val lastTrack = last?.second?.track
        val song = live?.title ?: lastTrack?.title.orEmpty()
        val performer = live?.artist ?: lastTrack?.subtitle.orEmpty()
        val image = if (live != null) live.largeImageUrl ?: live.imageUrl else lastTrack?.let { it.largeImageUrl ?: it.imageUrl }
        title.text = song
        val album = live?.album ?: lastTrack?.detail ?: last?.second?.context?.title.orEmpty()
        artist.text = listOf(performer, album).filter { it.isNotBlank() && it != song }.distinct().joinToString(" · ")
        nowLabel.text = if (song.isEmpty()) "" else t(if (live?.playing == true) "focus.music.now_playing" else "focus.music.last_played")
        val hasTrack = song.isNotEmpty()
        val canSkip = hasTrack && (live?.durationMs ?: 0L) > 0L
        val hadPlaybackFocus = playbackControls.any { it.isFocused }
        if (hasPlayback != hasTrack) {
            hasPlayback = hasTrack
            rows.forEach { it.position() }
        }
        toggle.visibility = if (hasTrack) VISIBLE else INVISIBLE
        player.visibility = toggle.visibility
        if (!canSkip && hasTrack && (previous.isFocused || next.isFocused)) toggle.requestFocus()
        previous.visibility = if (canSkip) VISIBLE else INVISIBLE
        next.visibility = previous.visibility
        cover.visibility = if (hasTrack && image != null) VISIBLE else INVISIBLE
        if (image != coverUrl) {
            coverUrl = image
            loadCover()
        }
        if (hasTrack) {
            val playing = live?.playing == true
            toggle.contentDescription = t(if (playing) "music.pause" else "music.play")
            toggle.icon = if (playing) R.drawable.ic_pause else R.drawable.ic_play_fill
            positionPlayback(canSkip)
        } else if (hadPlaybackFocus) {
            defaultFocus()?.requestFocus() ?: focusSelector()
        }
        host.artChanged(this)
    }

    private fun positionPlayback(canSkip: Boolean) {
        val y = px(ACTION_Y)
        val step = px(ACTION_H + 16f)
        layer.move(previous, textX, y)
        layer.move(toggle, textX + if (canSkip) step else 0f, y)
        layer.move(next, textX + 2 * step, y)
        layer.move(player, textX + step * (if (canSkip) 3 else 1), y)
    }

    private fun loadCover() {
        cover.loadPicture(coverUrl, coverSize.toInt(), coverSize.toInt()) { cover.image = it }
    }

    override fun reloadPictures() {
        super.reloadPictures()
        loadCover()
    }

    /** A lower row in view: the page scrolls so the row's title sits where the first one did. */
    private fun follow(focused: View?) {
        val i = rows.indexOfFirst { r -> focused != null && (focused.parent === r.row || focused === r.link) }
        val y = if (i <= 0) 0 else (rows[i].y - rows[0].y).toInt()
        if (y != layer.scrollY) layer.to(y, animate = isShown)
    }

    private companion object {
        const val CLIP = 120f
        const val PLAY_Y = 166f
        const val PLAY_COVER = 316f
        const val ACTION_Y = 384f
        const val ACTION_H = 60f
        const val ROW0 = 548f
        const val ROW0_NO_PLAYBACK = 165f
        /** Each row's title below the first one's: a cover row is taller than the artists' round row. */
        val ROW_AT = floatArrayOf(0f, 372f, 672f)
        const val CARDS_BELOW = 22f
        const val GAP = 26f
        const val ROUND = 180f
    }
}
