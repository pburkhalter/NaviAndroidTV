package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.SystemClock
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.content.ActiveOutput
import ch.pburkhalter.navitv.content.ActiveOutputs
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.MusicEntry
import ch.pburkhalter.navitv.content.MusicNow
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.content.MusicSource
import ch.pburkhalter.navitv.content.SpeakerVolume
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.LastPlayed
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.Speaker
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.RoundImage
import ch.pburkhalter.navitv.ui.kit.ScrollLayer
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.Sheet
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.util.Idle
import ch.pburkhalter.navitv.util.TimeText

/**
 * Musik's start view, Für dich (owner 2026-11-29, variant A, drafts musik-a-*; docs/design.md → Musik): „Musik“ with
 * the tabs Für dich · Alben · Interpreten · Playlists (· Radio) and „Gäste“ left of them. The hero shows what plays —
 * on the music service, or on a speaker of the home (its state from Home Assistant, pushed; the controls go there) —
 * with its progress and transport controls. The player and audio controls sit at the right of the transport row.
 * When nothing is playing, the last track can be resumed or its context opened.
 * With the focus in a lower row the view scrolls, the title and tabs give way to the place, and while something plays a
 * slim strip with its cover, title and ⏯ stays at the top (OK on it scrolls back up to the hero). The backdrop is the
 * cover as a colour field ([ThemeArt.COVER]). Data only through [MusicRepo] and [HomeRepo].
 */
@SuppressLint("ViewConstructor")
class MusicForYouPage(host: StackHost) : StackPage(host), MusicStart {
    /** What the hero shows. */
    private sealed class Hero {
        class Now(val n: MusicNow) : Hero() { val out = ActiveOutput.Service(n) }
        class Spk(val out: ActiveOutput.Home) : Hero() { val speaker get() = out.speaker; val st get() = out.state }
        class Last(val src: MusicSource, val last: LastPlayed) : Hero()
        object None : Hero()
    }

    private val backItem = back()
    private val head = heading(t("music.title"), "")
    private var tabGroup: TabGroup? = null
    private var tabKey = ""
    private var tabFeatures: List<MusicFeature> = emptyList()
    private val guests = ToolPill(context, th, Glyphs.PEOPLE, segment = false).apply { label = t("music.guests") }
    private val place = text(textPaint(th.body, th.muted), m + backItem.widthFor() - 2 * px(BackButton.INSET) + px(24f), px(80f), contentW * 0.4f)

    private val layer = object : ScrollLayer(context, px(SCROLL_CLIP), px(1080f), px(34f)) {
        override fun requestChildFocus(child: View?, focused: View?) {
            super.requestChildFocus(child, focused)
            follow(focused)
        }
    }
    private val hx = m + px(400f)
    private val cover = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = th.coverRadius }
    private val title = layer.text(textPaint(th.title, th.ink, 700), hx, px(TITLE), right - hx)
    private val meta = layer.text(textPaint(th.bodyLarge, th.muted), hx, px(META), right - hx)
    private val player = ToolPill(context, th, Glyphs.EXPAND, segment = false).apply {
        label = t("music.player_short")
        contentDescription = t("music.open_player")
    }
    private val chip = ToolPill(context, th, Glyphs.SPEAKER, segment = false)
    private val volume = ChoicePill(context, th, "", th.primary, th.calm)
    private val outputActions = listOf(player, chip, volume)
    private val actionY = px(COVER_Y + COVER) - th.buttonHeight
    private val namePaint = textPaint(th.caption, th.ink)
    /** A volume set here, shown until the answers carry it ([ActiveOutputs.HOLD_MS]). */
    private var heldVolume = -1
    private var heldAt = 0L
    private var heldOutput: String? = null
    private val progress = HeroProgress(context, th)
    private val elapsed = layer.text(textPaint(th.caption, th.muted), hx, px(TIMES), px(200f))
    private val total = layer.text(textPaint(th.caption, th.muted, 400, android.graphics.Paint.Align.RIGHT), right, px(TIMES), px(200f))
    private val bar = ActionBar(layer, th, hx, actionY)
    private var barKey = ""

    /** One of the rows: its title, „Alle ansehen ›“, its cards and its items. */
    private inner class Row(val k: Int, val round: Boolean, val open: () -> Unit) {
        var items: List<MusicEntry> = emptyList()
        val y = px(rowTitle(k))
        val title = layer.text(textPaint(th.section, th.ink, 700), m, y, contentW * 0.7f)
        val note = layer.text(textPaint(th.bodyLarge, th.muted), m, y + px(80f), contentW)
        val all = ChoicePill(context, th, t("see_all") + "  ›", 0, inset = px(16f))
        private val n = if (round) 7 else 8
        val cellW = (contentW - (n - 1) * th.cardGap) / n
        val cellH = if (round) px(ROUND_D + MediaCard.ROUND_LABEL) else cellW + px(MediaCard.SQUARE_LABEL)
        val row: RecyclingRow<MediaCard> = RecyclingRow(context, cellW, cellH, th.cardGap, {
            MediaCard(context, th, if (round) MediaCard.ROUND else MediaCard.SQUARE, row = true).also { c ->
                c.onClick = { (c.payload as? MusicEntry)?.let { openMusic(host, it) } }
                keys(c) { code -> code == KeyEvent.KEYCODE_DPAD_UP && up(this) || code == KeyEvent.KEYCODE_DPAD_DOWN && down(this) }
            }
        }) { c, i ->
            val e = items.getOrNull(i)
            c.payload = e
            c.visibility = if (e == null) INVISIBLE else VISIBLE
            if (e != null) {
                c.title = e.item.title
                c.subtitle = if (round) "" else e.item.subtitle
                // An artist among the covers is round (draft musik-a-spielt: „Mira Feld · Künstlerin“).
                if (!round) c.radius = if (e.item.kind == MusicKind.ARTIST) cellW / 2 else th.cardRadius
                val pw = if (round) px(ROUND_D).toInt() else cellW.toInt()
                c.loadPicture(e.item.imageUrl, pw, pw) { c.image = it }
            }
        }

        init {
            val pad = rimPad(th)
            layer.put(row, m - pad, y + px(CARDS_BELOW) - pad, contentW + 2 * pad, cellH + 2 * pad)
            val sw = textPaint(th.caption, th.ink).measureText(all.label) + px(32f)
            layer.item(all, right + px(16f) - sw, y - px(27f), sw, px(40f))
            all.onClick = open
            keys(all) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && row.count > 0 && row.focusCurrent() }
        }

        fun bind(list: List<MusicEntry>?) {
            items = list.orEmpty()
            note.text = if (list != null && list.isEmpty()) t("music.empty") else ""
            all.visibility = if (items.isEmpty()) INVISIBLE else VISIBLE
            val focusIn = row.findFocus() != null
            row.setCount(items.size, keepFocus = focusIn)
            row.rebind()
        }
    }

    private val rows: List<Row>
    private val status = StatusBlock(this, th)
    private val strip = NowStrip(context, th)
    private val stripToggle = BarButton(context, th)

    private var now: MusicNow? = null
    private var last: Pair<MusicSource, LastPlayed>? = null
    private var hero: Hero = Hero.None
    private var speakers: List<Speaker> = emptyList()
    private val speakerStates = HashMap<String, EntityState>()
    private var speakerWatch: AutoCloseable? = null
    /** ⏯ was pressed: shown at once for [OPTIMISTIC_MS] (the service's answers follow a moment later). */
    private var optimistic: Boolean? = null
    private var optimisticAt = 0L
    private var heroArt: String? = null
    private var scrolled = false
    private var showing = false
    private var req = 0

    init {
        layer.item(cover, m, px(COVER_Y), px(COVER), px(COVER))
        for (control in outputActions) layer.item(control, hx, actionY, px(112f), th.buttonHeight)
        layer.put(progress, hx, px(BAR_TOP), right - hx, px(6f))
        addView(layer, FrameLayout.LayoutParams(-1, -1))
        rows = listOf(
            Row(0, round = false) { openList(t("music.recent"), rows[0].items) },
            Row(1, round = true) { openList(t("music.top_artists"), rows[1].items) },
            Row(2, round = false) { openGrid(MusicFeature.PLAYLISTS) },
        )
        rows[0].title.text = t("music.recent")
        rows[1].title.text = t("music.top_artists")
        rows[2].title.text = t("music.your_playlists")
        player.onClick = { showPlayer(host) }
        chip.onClick = { openOutput() }
        volume.onClick = {
            val output = activeOutput()
            if (output != null) shownVolume(output)?.let { level ->
                openSheet(VolumeSheet(outputKey(output), level))
            }
        }
        for (control in outputActions) keys(control) { code ->
            val visible = outputActions.filter { it.visibility == VISIBLE }
            val index = visible.indexOf(control)
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> visible.getOrNull(index - 1)?.requestFocus() ?: bar.focus()
                KeyEvent.KEYCODE_DPAD_RIGHT -> { visible.getOrNull(index + 1)?.requestFocus(); true }
                KeyEvent.KEYCODE_DPAD_UP -> bar.up()
                KeyEvent.KEYCODE_DPAD_DOWN -> bar.down()
                else -> false
            }
        }
        bar.up = { chosenTab()?.requestFocus() == true }
        bar.down = { rows.firstOrNull { it.items.isNotEmpty() }?.row?.focusCurrent() == true }
        bar.right = { outputActions.firstOrNull { it.visibility == VISIBLE }?.requestFocus() == true }
        guests.onClick = {
            val sheet = GuestSheet(this, guests, ::changeVolume)
            bindGuestPlayback(sheet)
            openSheet(sheet)
        }
        keys(guests) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && heroFocus() }
        // The strip: in the header line between the place and the tools, ⏯ beside it.
        item(strip, px(STRIP_X), px(STRIP_Y), px(STRIP_W), px(STRIP_H))
        item(stripToggle, px(STRIP_X + STRIP_W + 16f), px(STRIP_Y), th.buttonHeight, th.buttonHeight)
        resize(stripToggle, stripToggle.full)
        strip.onClick = { scroll(0); bar.focus() }
        stripToggle.icon = Glyphs.PAUSE
        stripToggle.onClick = { toggle() }
        for (v in listOf(strip, stripToggle)) keys(v) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && rows[0].row.focusCurrent() }
        strip.visibility = INVISIBLE
        stripToggle.visibility = INVISIBLE
        place.visibility = INVISIBLE
        addView(status, FrameLayout.LayoutParams(-1, -1))
        status.visibility = GONE
        bindHero()
    }

    override val art: String? get() = heroArt ?: th.pages["music"]

    override val content: Recycling? get() = if (hero is Hero.None && status.visibility != VISIBLE) rows.firstOrNull { it.items.isNotEmpty() }?.row else null

    /** The hero's primary (⏯, „Weiterhören“), else the first row's card. */
    override fun defaultFocus(): View? = when {
        status.visibility == VISIBLE -> status.primary
        hero !is Hero.None -> bar.current()
        else -> rows.firstOrNull { it.items.isNotEmpty() }?.row?.let { r -> r.cellFor(r.focusIndex)?.takeIf { r.ready() } } ?: chosenTab() ?: backItem
    }

    override fun headerDown(): View? = chosenTab()?.takeIf { it.isShown }

    private fun chosenTab(): View? = tabGroup?.pills?.firstOrNull()

    override fun reloadPictures() {
        super.reloadPictures()
        cover.payload = null
        strip.picture = null
        bindHero()
    }

    override fun onShown() {
        showing = true
        MusicRepo.watch(act, this) { n -> now = n; bindHero() }
        watchSpeakers()
        removeCallbacks(tick)
        post(tick)
    }

    override fun onHidden() {
        showing = false
        MusicRepo.unwatch(this)
        speakerWatch?.close()
        speakerWatch = null
        removeCallbacks(tick)
    }

    /** Back from a lower row: up to the hero's line first (owner 2026-11-25: „Zurück führt zuerst nach oben“). */
    override fun dismiss(): Boolean {
        if (!scrolled) return false
        rows.forEach { it.row.toStart() }
        scroll(0)
        heroFocus() || chosenTab()?.requestFocus() == true
        return true
    }

    /** The tabs for what the services offer, then the hero's and the rows' data. */
    override fun load() {
        val svcs = MusicRepo.sources(act)
        buildTabs(listOf(MusicFeature.ALBUMS, MusicFeature.ARTISTS, MusicFeature.PLAYLISTS, MusicFeature.STATIONS).filter { it in MusicRepo.features(act) })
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
        MusicRepo.lastPlayed(act) { l -> if (r == req) { last = l; bindHero() } }
        MusicRepo.recent(act) { l -> if (r == req) bindRow(0, l) }
        MusicRepo.topArtists(act) { l -> if (r == req) bindRow(1, l) }
        MusicRepo.list(act, MusicFeature.PLAYLISTS, 0, MusicRepo.PAGE) { l -> if (r == req) bindRow(2, l) }
        HomeRepo.speakers(act) { l ->
            if (r != req) return@speakers
            speakers = l.orEmpty()
            for (s in speakers) HomeRepo.state(s.id)?.let { speakerStates[s.id] = it }
            if (showing) watchSpeakers()
            bindHero()
        }
    }

    private fun bindRow(k: Int, list: List<MusicEntry>?) {
        val row = rows[k]
        row.bind(list)
        // The view came up before its items (nothing in the hero): the first card takes the focus.
        if (isShown && hero is Hero.None && unchosen() && row.items.isNotEmpty() && rows.take(k).none { it.items.isNotEmpty() }) row.row.focusCurrent(0)
    }

    /** The speakers' states pushed while the view shows (never polled). */
    private fun watchSpeakers() {
        speakerWatch?.close()
        speakerWatch = null
        if (speakers.isEmpty()) return
        speakerWatch = HomeRepo.watch(act, speakers.map { it.id }) { st ->
            speakerStates[st.id] = st
            bindHero()
        }
    }

    private fun buildTabs(features: List<MusicFeature>) {
        val k = features.joinToString(",")
        if (k == tabKey) return
        tabKey = k
        tabFeatures = features
        tabGroup?.remove(this)
        val g = tabGroup(listOf(t("music.for_you")) + features.map { label(it) })
        tabGroup = g
        g.pills.forEachIndexed { i, p ->
            p.chosen = i == 0
            p.onClick = { if (i > 0) openTab(features[i - 1]) }
            keys(p) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && heroFocus() }
        }
        // „Gäste“ left of the tabs, on their line.
        val left = (g.views.first().layoutParams as FrameLayout.LayoutParams).leftMargin.toFloat()
        val w = guests.widthFor()
        if (guests.parent == null) item(guests, left - px(24f) - w, px(130f), w, px(48f))
        else { move(guests, left - px(24f) - w, px(130f)); resize(guests, w) }
    }

    private fun label(f: MusicFeature) = when (f) {
        MusicFeature.ARTISTS -> t("music.artists")
        MusicFeature.PLAYLISTS -> t("music.playlists")
        MusicFeature.STATIONS -> t("music.radio")
        else -> t("music.albums")
    }

    private fun openTab(f: MusicFeature) = when (f) {
        MusicFeature.PLAYLISTS, MusicFeature.STATIONS -> openGrid(f)
        else -> host.push(host.page(MusicLibraryPage::class.java) { MusicLibraryPage(host) }.also { it.open(f) })
    }

    private fun openGrid(f: MusicFeature) = MusicViews.grid(host, f)

    private fun openList(title: String, list: List<MusicEntry>) = MusicViews.list(host, title, list)

    private fun openOutput() = MusicViews.output(host)

    // ---- the hero -----------------------------------------------------------------------------------------------

    /**
     * The active output ([ActiveOutputs.pick]: what the service plays, else a speaker of the home that plays, else what
     * the service holds paused), else what played last.
     */
    private fun pick(): Hero = when (val o = ActiveOutputs.pick(now, speakers, speakerStates, HomeRepo.sentTo)) {
        is ActiveOutput.Service -> Hero.Now(o.now)
        is ActiveOutput.Home -> Hero.Spk(o)
        null -> last?.let { (src, l) -> Hero.Last(src, l) } ?: Hero.None
    }

    private fun bindHero() {
        val h = pick()
        hero = h
        val playing = playingNow(h)
        var coverUrl: String? = null
        var field: String? = null
        when (h) {
            is Hero.Now -> {
                val np = h.n.np
                title.text = np.title
                meta.text = trackMeta(np.artist, np.album)
                chipLabel(ActiveOutputs.name(h.out, speakers))
                coverUrl = np.largeImageUrl ?: np.imageUrl
                field = np.imageUrl ?: coverUrl
                actions(playing)
            }
            is Hero.Spk -> {
                val md = h.st.media!!
                title.text = md.title.orEmpty()
                meta.text = trackMeta(md.artist, md.album)
                chipLabel(ActiveOutputs.name(h.out, speakers))
                coverUrl = md.image
                field = md.image
                actions(playing)
            }
            is Hero.Last -> {
                val l = h.last
                title.text = l.track.title.ifBlank { l.context.title }
                val album = l.track.detail?.takeIf { it.isNotBlank() }
                    ?: l.context.title.takeIf { l.context.kind == MusicKind.ALBUM }
                meta.text = trackMeta(l.track.subtitle, album)
                chipLabel(ActiveOutputs.NAVI)
                coverUrl = l.track.largeImageUrl ?: l.track.imageUrl ?: l.context.largeImageUrl ?: l.context.imageUrl
                field = l.track.imageUrl ?: l.context.imageUrl ?: coverUrl
                setActions("last:${h.src.id}:${l.context.uri}:${l.track.uri}:${l.positionMs}", listOf(
                    ActionBar.Action(Glyphs.PLAY, t("music.resume"), primary = true) { MusicRepo.resume(h.src, l) { e -> e?.let(act::toast) } },
                    ActionBar.Action(Glyphs.LINES, openLabel(l.context.kind), quiet = true, showLabel = true) {
                        openMusic(host, MusicEntry(h.src, l.context))
                    },
                ), first = 0)
            }
            Hero.None -> {
                title.text = ""; meta.text = ""
                setActions("none", emptyList(), first = 0)
            }
        }
        val moving = h is Hero.Now || h is Hero.Spk
        bindOutputActions(moving)
        cover.visibility = if (h is Hero.None) INVISIBLE else VISIBLE
        progress.visibility = if (moving) VISIBLE else INVISIBLE
        elapsed.visibility = progress.visibility
        total.visibility = progress.visibility
        position()
        image(coverUrl, field)
        bindStrip()
    }

    /** Whether the hero's music plays (an ⏯ pressed a moment ago counts as done). */
    private fun playingNow(h: Hero): Boolean {
        val real = when (h) { is Hero.Now -> h.n.np.playing; is Hero.Spk -> h.st.media?.playing == true; else -> false }
        val o = optimistic ?: return real
        if (SystemClock.uptimeMillis() - optimisticAt > OPTIMISTIC_MS || o == real) { optimistic = null; return real }
        return o
    }

    private fun trackMeta(artist: String?, album: String?) = listOfNotNull(
        artist?.takeIf { it.isNotBlank() && !it.equals(title.text, true) },
        album?.takeIf { it.isNotBlank() && !it.equals(title.text, true) && !it.equals(artist, true) },
    ).joinToString(" · ")

    private fun actions(playing: Boolean) {
        setActions("now:$playing", listOf(
            ActionBar.Action(Glyphs.PREVIOUS, t("music.previous")) { control(MusicControl.PREVIOUS) },
            ActionBar.Action(if (playing) Glyphs.PAUSE else Glyphs.PLAY, t(if (playing) "music.pause" else "music.play"), primary = true) { toggle() },
            ActionBar.Action(Glyphs.NEXT, t("music.next")) { control(MusicControl.NEXT) },
        ), first = 1)
    }

    private fun activeOutput(): ActiveOutput? = when (val h = hero) {
        is Hero.Now -> h.out
        is Hero.Spk -> h.out
        else -> null
    }

    private fun outputKey(o: ActiveOutput): String = when (o) {
        is ActiveOutput.Service -> "service:${o.now.service.id}:${o.now.np.deviceId ?: o.now.np.device.orEmpty()}"
        is ActiveOutput.Home -> "home:" + o.ids.sorted().joinToString(",")
    }

    private fun shownVolume(o: ActiveOutput): Int? {
        val real = ActiveOutputs.volume(o, speakerStates)
        if (heldOutput == outputKey(o) && heldVolume >= 0 && ActiveOutputs.clock() - heldAt < ActiveOutputs.HOLD_MS && heldVolume != real)
            return heldVolume
        heldVolume = -1
        heldOutput = null
        return real
    }

    private fun bindOutputActions(moving: Boolean) {
        val output = activeOutput()
        val level = output?.let(::shownVolume)
        val lostFocus = player.isFocused && !moving || volume.isFocused && level == null || chip.isFocused && hero is Hero.None
        player.visibility = if (moving) VISIBLE else INVISIBLE
        chip.visibility = if (hero is Hero.None) INVISIBLE else VISIBLE
        volume.visibility = if (level != null) VISIBLE else INVISIBLE
        if (level != null) {
            volume.label = t("format.percent", level)
            volume.contentDescription = t("music.volume") + " " + volume.label
        }
        var x = right
        for (control in outputActions.asReversed().filter { it.visibility == VISIBLE }) {
            val w = when (control) {
                player -> player.widthFor()
                chip -> chip.widthFor()
                else -> px(112f)
            }
            x -= w
            layer.resize(control, w)
            layer.move(control, x, actionY)
            x -= px(16f)
        }
        (sheet as? VolumeSheet)?.let {
            if (output == null || level == null || it.key != outputKey(output)) closeSheet()
            else it.bind(level)
        }
        (sheet as? GuestSheet)?.let(::bindGuestPlayback)
        if (lostFocus) bar.focus() || rows.firstOrNull { it.items.isNotEmpty() }?.row?.focusCurrent() == true
    }

    private fun bindGuestPlayback(sheet: GuestSheet) {
        val o = activeOutput() ?: speakers.sortedBy { it.group }.firstNotNullOfOrNull { speaker ->
            val state = SpeakerVolume.state(speaker, speakerStates)?.takeIf { !it.media?.title.isNullOrBlank() }
            state?.let { ActiveOutput.Home(speaker, it, SpeakerVolume.members(speaker, speakerStates, together = true)) }
        }
        sheet.bind(o, o?.let { ActiveOutputs.name(it, speakers) }, o?.let(::shownVolume))
    }

    private fun changeVolume(o: ActiveOutput, up: Boolean) {
        ActiveOutputs.step(act, o, shownVolume(o), up, act::toast)?.let { next ->
            heldOutput = outputKey(o)
            heldVolume = next
            heldAt = ActiveOutputs.clock()
            bindOutputActions(moving = activeOutput() != null)
        }
    }

    private inner class VolumeSheet(val key: String, level: Int) : Sheet(this@MusicForYouPage, volume) {
        override val centred = true
        private val control = ChoicePill(context, th, "", th.primary, th.calm)

        init {
            place(px(352f), px(196f))
            text(textPaint(th.section, th.ink, 700), box.left + px(36f), box.top + px(58f), box.width() - px(72f),
                text = t("music.volume"))
            item(control, box.left + px(36f), box.top + px(92f), box.width() - px(72f), th.buttonHeight)
            bind(level)
            control.onClick = { closeSheet() }
            keys(control) { code ->
                if (code != KeyEvent.KEYCODE_DPAD_UP && code != KeyEvent.KEYCODE_DPAD_DOWN) return@keys false
                val o = activeOutput()?.takeIf { outputKey(it) == key } ?: return@keys true
                changeVolume(o, code == KeyEvent.KEYCODE_DPAD_UP)
                true
            }
        }

        fun bind(level: Int) { control.label = "↑   " + t("format.percent", level) + "   ↓" }

        override fun first(): View = control
    }

    private fun setActions(key: String, list: List<ActionBar.Action>, first: Int) {
        if (key == barKey) return
        // Another kind of hero (not the same one with ⏯ flipped): its primary is the first focus again.
        val other = key.substringBefore(':') != barKey.substringBefore(':')
        barKey = key
        val focused = findFocus()?.let { f -> f is BarButton && f.parent === layer } == true
        if (other) bar.reset(first)
        bar.set(list, emptyList())
        when {
            list.isEmpty() && focused -> rows.firstOrNull { it.items.isNotEmpty() }?.row?.focusCurrent()
            other && focused -> bar.focus()
        }
    }

    private fun openLabel(kind: MusicKind) = when (kind) {
        MusicKind.PLAYLIST -> t("music.open_playlist")
        MusicKind.ARTIST -> t("music.open_artist")
        else -> t("music.open_album")
    }

    private fun chipLabel(device: String) {
        val arrow = "  ›"
        chip.label = TextUtils.ellipsize(device, namePaint, px(256f) - namePaint.measureText(arrow), TextUtils.TruncateAt.END).toString() + arrow
        chip.contentDescription = device + arrow
    }

    private fun toggle() {
        when (val h = hero) {
            is Hero.Now -> {
                optimistic = !playingNow(h); optimisticAt = SystemClock.uptimeMillis()
                MusicRepo.control(h.n.service, MusicControl.TOGGLE)
                bindHero()
            }
            is Hero.Spk -> HomeRepo.speakerControl(act, h.speaker.id, MusicControl.TOGGLE) { e -> act.toast(e) }
            else -> {}
        }
    }

    private fun control(action: MusicControl) {
        when (val h = hero) {
            is Hero.Now -> MusicRepo.control(h.n.service, action)
            is Hero.Spk -> HomeRepo.speakerControl(act, h.speaker.id, action) { e -> act.toast(e) }
            else -> {}
        }
    }

    /** The progress and its times now (the service's or the speaker's last answer, run on by the clock while it plays). */
    private fun position() {
        val (pos, dur) = when (val h = hero) {
            is Hero.Now -> h.n.positionMs() to h.n.np.durationMs
            is Hero.Spk -> ActiveOutputs.homePosition(h.out)
            else -> return
        }
        progress.set(pos, dur)
        elapsed.text = if (dur > 0) TimeText.duration(pos) else ""
        total.text = if (dur > 0) TimeText.duration(dur) else ""
    }

    /** Once a second while something plays: the progress runs on (two texts and a line); idle every 5 s. */
    private val tick = object : Runnable {
        override fun run() {
            if (!showing) return
            val idle = Idle.isIdle()
            if (!idle && playingNow(hero)) { position(); strip.invalidate() }
            postDelayed(this, if (idle) 5000 else 1000)
        }
    }

    /** The cover at its size, and the backdrop as its colour field ([ThemeArt.COVER], baked once per cover). */
    private fun image(url: String?, field: String?) {
        val a = field?.let { ThemeArt.COVER + it }
        if (a != heroArt) { heroArt = a; host.artChanged(this) }
        if (cover.payload == url && (url == null || cover.image != null || cover.request != null)) return
        cover.payload = url
        val s = px(COVER).toInt()
        cover.loadPicture(url, s, s) { cover.image = it }
    }

    // ---- scrolling and the strip --------------------------------------------------------------------------------

    /**
     * The focus in a lower row scrolls the view so the row above it has its title at [SCROLLED_TITLE] (the second row:
     * the first one above it, the third peeking in; the third: the second above it); in the first row the view stays
     * where it is (it shows at the top and scrolled); in the hero or the header it goes back to the top.
     */
    private fun follow(focused: View?) {
        val k = rows.indexOfFirst { r -> focused?.parent === r.row || focused === r.all }
        when {
            k >= 1 -> scroll(px(rowTitle(k - 1) - SCROLLED_TITLE).toInt())
            k == 0 -> {}
            else -> scroll(0)
        }
    }

    private fun scroll(y: Int) {
        layer.to(y, animate = y != layer.scrollY && isShown)
        val on = y > 0
        if (on == scrolled) return
        scrolled = on
        place.text = if (on) "·   " + t("path", t("music.title"), t("music.for_you")) else ""
        place.visibility = if (on) VISIBLE else INVISIBLE
        for (v in listOf(head.first, head.second, guests) + tabGroup?.views.orEmpty()) v.visibility = if (on) INVISIBLE else VISIBLE
        bindStrip()
    }

    /** The strip shows while scrolled and something plays (or is paused) on the service or a speaker. */
    private fun bindStrip() {
        val h = hero
        val on = scrolled && (h is Hero.Now || h is Hero.Spk)
        if (on) {
            val playing = playingNow(h)
            when (h) {
                is Hero.Now -> strip.bind(h.n.np.title, h.n.np.artist, h.n.np.imageUrl)
                is Hero.Spk -> strip.bind(h.st.media?.title.orEmpty(), h.st.media?.artist.orEmpty(), h.st.media?.image)
                else -> {}
            }
            stripToggle.icon = if (playing) Glyphs.PAUSE else Glyphs.PLAY
            stripToggle.label = t(if (playing) "music.pause" else "music.play")
            resize(stripToggle, stripToggle.full)
        }
        val v = if (on) VISIBLE else INVISIBLE
        if (strip.visibility == v) return
        val had = strip.isFocused || stripToggle.isFocused
        strip.visibility = v
        stripToggle.visibility = v
        if (!on && had) rows[0].row.focusCurrent()
    }

    /** Up from a row: the row above; from the first, the strip when it shows, else the hero (the view scrolls up). */
    private fun up(r: Row): Boolean {
        val k = rows.indexOf(r)
        rows.subList(0, k).lastOrNull { it.items.isNotEmpty() }?.let { return it.row.focusCurrent() }
        if (scrolled && strip.visibility == VISIBLE) return strip.requestFocus()
        return heroFocus() || chosenTab()?.requestFocus() == true
    }

    private fun down(r: Row): Boolean {
        val k = rows.indexOf(r)
        return rows.drop(k + 1).firstOrNull { it.items.isNotEmpty() }?.row?.focusCurrent() ?: true
    }

    private fun heroFocus(): Boolean {
        if (hero is Hero.None) return rows.firstOrNull { it.items.isNotEmpty() }?.row?.focusCurrent() == true
        scroll(0)
        return bar.focus()
    }

    private companion object {
        const val COVER_Y = 270f
        const val COVER = 350f
        const val TITLE = 362f
        const val META = 408f
        const val BAR_TOP = 458f
        const val TIMES = 495f
        /** The rows (drafts musik-a-*): the first title's baseline, the cards 32 below it. */
        const val ROW0 = 710f
        const val CARDS_BELOW = 32f
        const val ROUND_D = 160f
        /** A cover row's cover (8 a row, 24 apart, over the 1696 of content) and its second line's baseline under it. */
        const val COVER_CELL = (1696f - 7 * 24f) / 8
        const val COVER_LAST_LINE = 62f
        /** An artist row's name: its baseline under the circle (MediaCard.ROUND_LABEL − 4). */
        const val ROUND_LAST_LINE = ROUND_D + 35f
        /**
         * From a row's last line to the next heading (team-lead 2026-11-29: the room of Ansehen's Für dich, 72 from a
         * row's cards to the next title; + 8 for the line's descent).
         */
        const val ROW_GAP = 94f
        const val PITCH_SQUARE = CARDS_BELOW + COVER_CELL + COVER_LAST_LINE + ROW_GAP
        const val PITCH_ROUND = CARDS_BELOW + ROUND_LAST_LINE + ROW_GAP
        /** Scrolled (musik-a-weiter-unten): the first row's title here, nothing drawn above [SCROLL_CLIP]. */
        const val SCROLLED_TITLE = 170f
        const val SCROLL_CLIP = 120f
        /** The strip in the header line (its ⏯ 16 to its right). */
        const val STRIP_X = 660f
        const val STRIP_W = 560f
        const val STRIP_Y = 42f
        const val STRIP_H = 64f
        const val OPTIMISTIC_MS = 4000L

        fun rowTitle(k: Int): Float = ROW0 + (if (k >= 1) PITCH_SQUARE else 0f) + (if (k >= 2) PITCH_ROUND else 0f)
    }
}

/** The hero's progress line (variant A): the track and what has played, 6 px high. */
@SuppressLint("ViewConstructor")
internal class HeroProgress(ctx: Context, th: Theme) : View(ctx) {
    private val track = fillPaint(th.track)
    private val fill = fillPaint(th.ink)
    private var part = 0f

    fun set(pos: Long, dur: Long) {
        val p = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
        if (p == part) return
        part = p
        invalidate()
    }

    override fun hasOverlappingRendering() = false

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        canvas.drawRoundRect(0f, 0f, width.toFloat(), h, h / 2, h / 2, track)
        if (part > 0f) canvas.drawRoundRect(0f, 0f, width * part, h, h / 2, h / 2, fill)
    }
}

/**
 * The slim „Jetzt läuft“ strip at the top of the scrolled Für dich (owner 2026-11-29: „ja streifen stehen lassen“,
 * musik-a-weiter-unten): the cover, the title and the artist in a calm capsule; OK scrolls back up to the hero.
 */
@SuppressLint("ViewConstructor")
internal class NowStrip(ctx: Context, th: Theme) : FocusItem(ctx, th, seam = true) {
    private val calm = fillPaint(th.calm)
    private val placeholder = fillPaint(th.thumb)
    private val titleFit = Fitted(textPaint(th.body, th.ink, 600))
    private val artistFit = Fitted(textPaint(th.body, th.muted))
    private val round = RoundImage()
    private val pic = RectF()
    private var title = ""
    /** „  ·  Lena Merten“ (made when it changes, not per draw). */
    private var artist = ""
    private var url: String? = null
    var picture: Bitmap? = null
        set(v) { if (v === field) return; field = v; invalidate() }

    init { fairyX = 0.95f; fairyY = 0.1f; fairyScale = 0.36f }

    fun bind(title: String, artist: String, image: String?) {
        val a = if (artist.isEmpty()) "" else "  ·  $artist"
        if (title != this.title || a != this.artist) { this.title = title; this.artist = a; contentDescription = title; invalidate() }
        if (image == url && (image == null || picture != null || request != null)) return
        url = image
        payload = image
        val s = th.px(44f).toInt()
        loadPicture(image, s, s) { picture = it }
    }

    override fun sized() { radius = box.height() / 2 }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, calm)
        val s = th.px(44f)
        pic.set(r.left + th.px(10f), r.centerY() - s / 2, r.left + th.px(10f) + s, r.centerY() + s / 2)
        round.drawOr(canvas, picture, pic, th.px(8f), placeholder)
        val x = pic.right + th.px(16f)
        val w = r.right - th.px(24f) - x
        val base = r.centerY() + titleFit.paint.textSize * 0.36f
        val t = titleFit.of(title, w * 0.6f)
        canvas.drawText(t, x, base, titleFit.paint)
        if (artist.isEmpty()) return
        val tw = titleFit.paint.measureText(t)
        canvas.drawText(artistFit.of(artist, w - tw), x + tw, base, artistFit.paint)
    }
}

