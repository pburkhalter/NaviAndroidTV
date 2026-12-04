package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.MusicEntry
import ch.pburkhalter.navitv.content.MusicNow
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.CoverGrid
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.stack.StackScreen

/**
 * The library (03 Alben, 04 Interpreten): tabs at the right (Für dich · Alben · Interpreten · Playlists · Radio, those
 * some service offers; Für dich goes back to it, Playlists and Radio open their grids 25/26), a service switch in the centre when several services
 * are ready, the hero (an album's cover or an artist's round picture, its title, ▷), and the row "Deine Alben" /
 * "Deine Interpreten" (scrolls sideways beyond five) with "Alle ansehen ›" (27/28).
 */
@SuppressLint("ViewConstructor")
class MusicLibraryPage(host: StackHost) : StackPage(host) {
    private enum class Tab(val feature: MusicFeature) { ALBUMS(MusicFeature.ALBUMS), ARTISTS(MusicFeature.ARTISTS), PLAYLISTS(MusicFeature.PLAYLISTS), STATIONS(MusicFeature.STATIONS) }

    private var tab = Tab.ALBUMS
    private val backItem = back()
    private val head = heading("", "", subBase = 215f)
    private val tabPills = HashMap<Tab, ChoicePill>()
    private var tabGroup: TabGroup? = null
    private var tabKey = ""
    private val switchPills = ArrayList<ChoicePill>()
    private var switchKey = ""

    private val body = FixedLayer(context)
    private val cover = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = th.coverRadius }
    private val hx = m + px(400f)
    private val heroTitle = body.text(textPaint(th.title, th.ink, 700), hx, px(364f), right - hx)
    private val heroMeta = body.text(textPaint(th.bodyLarge, th.muted), hx, px(410f), right - hx)
    private val heroText = body.text(textPaint(th.body, th.ink), hx, px(454f), right - hx)
    private val play = TextButton(context, th, "", primary = true, play = true)
    private val more = TextButton(context, th, "", primary = false)
    private val rowTitle = body.text(textPaint(th.section, th.ink, 700), m, px(707f), contentW * 0.7f)
    /** Under the row's title when the list is empty: „Hier ist noch nichts.“ */
    private val rowNote = body.text(textPaint(th.bodyLarge, th.muted), m, px(770f), contentW)
    private val seeAll = ChoicePill(context, th, t("see_all") + "  ›", 0, inset = px(16f))
    private val cardW = (contentW - 4 * th.cardGap) / 5
    private val albumRow: RecyclingRow<MediaCard>
    private val artistRow: RecyclingRow<MediaCard>
    private val loading = LoadingBlock(this, th)
    private val status = StatusBlock(this, th)

    private var items: List<MusicEntry> = emptyList()
    private var hero: MusicEntry? = null
    private var nowShown: MusicNow? = null
    private var heroArt: String? = null
    private var req = 0
    /** The request whose answer (a list or a failure) came last: no loading view for it. */
    private var answered = 0

    init {
        addView(body, LayoutParams(-1, -1))
        body.item(cover, m, px(270f), px(350f), px(350f))
        body.item(play, hx, px(500f), px(160f), th.buttonHeight)
        body.item(more, hx + px(180f), px(500f), px(160f), th.buttonHeight)
        val sw = textPaint(th.caption, th.ink).measureText(seeAll.label) + px(32f)
        body.item(seeAll, right + px(16f) - sw, px(680f), sw, px(40f))
        seeAll.onClick = { openGrid(tab.feature) }
        val pad = rimPad(th)
        fun row(shape: Int) = RecyclingRow(context, cardW, px(200f), th.cardGap, {
            MediaCard(context, th, shape, row = true).also { c -> c.onClick = { (c.payload as? MusicEntry)?.let { openMusic(host, it) } } }
        }) { c, i -> bindMusicCard(c, items.getOrNull(i), cardW.toInt(), px(200f).toInt()) }
        albumRow = row(MediaCard.CARD)
        artistRow = row(MediaCard.ROUND)
        for (r in listOf(albumRow, artistRow)) body.put(r, m - pad, px(735f) - pad, contentW + 2 * pad, px(200f) + 2 * pad)
        play.onClick = { heroPlay() }
        more.onClick = { heroMore() }
        // Explicit paths where the geometry would guess: the hero's actions Up → the chosen switch segment or tab, Down →
        // the row's current card.
        for (b in listOf(play, more)) keys(b) { code ->
            code == KeyEvent.KEYCODE_DPAD_UP && chosenHeader()?.requestFocus() == true ||
                code == KeyEvent.KEYCODE_DPAD_DOWN && row().count > 0 && row().focusCurrent()
        }
        // Hidden until there is something to play (an empty ▷ must not take the first focus).
        play.visibility = INVISIBLE
        more.visibility = INVISIBLE
        addView(loading, LayoutParams(-1, -1))
        addView(status, LayoutParams(-1, -1))
        loading.visibility = GONE
        status.visibility = GONE
    }

    override val art: String? get() = heroArt ?: th.pages["music"]

    override val content: Recycling? get() = row().takeIf { status.visibility != VISIBLE }

    /** The row's current card when it can take the focus; until then ▷, else the chosen tab. */
    override fun defaultFocus(): View? = when {
        status.visibility == VISIBLE -> status.primary
        row().count > 0 && row().ready() -> row().cellFor(row().focusIndex)
        else -> play.takeIf { it.visibility == VISIBLE } ?: chosenHeader() ?: backItem
    }

    private fun row() = if (tab == Tab.ARTISTS) artistRow else albumRow

    /** The chosen service's segment when there is a switch, else the chosen tab. */
    private fun chosenHeader(): View? = switchPills.firstOrNull { it.chosen } ?: tabPills[tab] ?: tabPills.values.firstOrNull()

    /** Down from the header's tools: the chosen tab under them ("Alben"), else the chosen service's segment. */
    override fun headerDown(): View? = tabPills[tab]?.takeIf { it.isShown } ?: switchPills.firstOrNull { it.chosen && it.isShown }

    /** The hero's cover comes back with the row's pictures. */
    override fun reloadPictures() {
        super.reloadPictures()
        bindHero()
    }

    override fun onShown() {
        MusicRepo.watch(act, this) { n -> nowChanged(n) }
    }

    override fun onHidden() = MusicRepo.unwatch(this)

    /** Opened from Für dich's tab [f] (Alben or Interpreten). */
    fun open(f: MusicFeature) {
        tab = Tab.values().firstOrNull { it.feature == f } ?: Tab.ALBUMS
        tabPills.forEach { (k, p) -> p.chosen = k == tab }
        load()
    }

    /** Tabs and switch for the services now, then the data of the chosen tab. */
    fun load() {
        val svcs = MusicRepo.sources(act)
        buildSwitch(svcs.map { it.id to it.name })
        val features = MusicRepo.features(act)
        buildTabs(Tab.values().filter { it.feature in features })
        if (svcs.isEmpty()) {
            val m0 = MusicRepo.toConnect()
            head.first.text = t("music.title")
            head.second.text = t("music.subtitle")
            // Like every page's status view: the state, what the service says, what to do, and the way to do it.
            if (m0 != null) status.bind(t("music.none"), m0.text, t("music.none_text"), t("status.setup", m0.name), { act.open(m0.setupRoute) })
            else status.bind(t("music.none"), t("status.no_service"), t("music.none_text"), t("settings.cat.services_access"), { openServices(act) })
            body.visibility = GONE
            loading.visibility = GONE
            status.visibility = VISIBLE
            if (isShown && unchosen()) status.primary.requestFocus()
            return
        }
        status.visibility = GONE
        body.visibility = VISIBLE
        // A service without albums (playlists only): the playlists are the library's row.
        if (tab.feature !in features) tab = Tab.values().firstOrNull { it.feature in features && it.feature != MusicFeature.STATIONS } ?: Tab.ALBUMS
        show(tab)
    }

    /**
     * The row could not be read (the service did not answer): the status view like every page's (20), that it is not
     * reachable and why, „Erneut versuchen“.
     */
    private fun showFailed() {
        status.bindUnreachable(MusicRepo.sources(act).firstOrNull { it.id == MusicRepo.selected }?.name
            ?: MusicRepo.sources(act).firstOrNull()?.name ?: t("music.title"), MusicRepo.lastError) { load() }
        body.visibility = GONE
        loading.visibility = GONE
        status.visibility = VISIBLE
        if (isShown && unchosen()) status.primary.requestFocus()
    }

    /** The first answer takes a moment: the design's loading view (43) instead of an empty library. */
    private fun loadingLater(r: Int) = postDelayed({
        if (r != req || answered == r) return@postDelayed
        loading.bind(t("loading.hero"))
        body.visibility = INVISIBLE
        loading.visibility = VISIBLE
    }, 150)

    private fun buildTabs(tabs: List<Tab>) {
        val k = tabs.joinToString(",")
        if (k == tabKey) return
        tabKey = k
        tabGroup?.remove(this)
        tabPills.clear()
        // In their capsule up to the content edge; „Für dich“ first (it goes back to Musik's start view).
        val g = tabGroup(listOf(t("music.for_you")) + tabs.map { label(it) })
        tabGroup = g
        g.pills[0].onClick = { (host as? StackScreen)?.popTo(MusicForYouPage::class.java) }
        keys(g.pills[0]) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && down() }
        tabs.forEachIndexed { i, tb ->
            tabPills[tb] = g.pills[i + 1].apply {
                onClick = { if (tb == Tab.PLAYLISTS || tb == Tab.STATIONS) openGrid(tb.feature) else show(tb) }
                chosen = tb == tab
                keys(this) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && down() }
            }
        }
    }

    /** One pill per service (and "Alle") when more than one is ready; picking one narrows the page to it. */
    private fun buildSwitch(svcs: List<Pair<String, String>>) {
        val all = if (svcs.size > 1) listOf<Pair<String?, String>>(null to t("music.all_services")) + svcs else emptyList()
        val k = all.joinToString(",") { it.first.orEmpty() }
        if (k == switchKey) return
        switchKey = k
        switchPills.forEach { removeView(it) }
        switchPills.clear()
        // Centred on the page like Ansehen's switch.
        val paint = textPaint(th.caption, th.ink, 600)
        val ws = all.map { (_, name) -> maxOf(px(112f), paint.measureText(name) + px(40f)) }
        val xs = centred(ws)
        all.forEachIndexed { i, (id, name) ->
            switchPills += item(ChoicePill(context, th, name, th.chosen, boldChosen = false).apply {
                chosen = MusicRepo.selected == id
                onClick = {
                    MusicRepo.selected = id
                    switchPills.forEach { p -> p.chosen = p === this }
                    load()
                }
                keys(this) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && down() }
            }, xs[i], px(130f), ws[i], px(48f))
        }
    }

    /** Down from the switch or a tab: ▷ of the hero, else the row's current card. */
    private fun down(): Boolean = when {
        status.visibility == VISIBLE -> status.primary.requestFocus()
        play.visibility == VISIBLE -> play.requestFocus()
        else -> row().count > 0 && row().focusCurrent()
    }

    private fun label(tb: Tab) = when (tb) {
        Tab.ALBUMS -> t("music.albums")
        Tab.ARTISTS -> t("music.artists")
        Tab.PLAYLISTS -> t("music.playlists")
        Tab.STATIONS -> t("music.radio")
    }

    private fun show(tb: Tab) {
        val changed = tb != tab
        tab = tb
        tabPills.forEach { (k, p) -> p.chosen = k == tb }
        val artists = tb == Tab.ARTISTS
        head.first.text = label(tb)
        head.second.text = if (artists) t("music.artists_subtitle") else t("music.albums_subtitle")
        // The playlists as the library's row (a service without albums).
        val rowText = when (tb) { Tab.ARTISTS -> t("music.your_artists"); Tab.PLAYLISTS -> t("music.your_playlists"); else -> t("music.your_albums") }
        rowTitle.text = rowText
        rowNote.text = ""
        // "Deine Alben · 42" when the services can count them (the noun is in the title already).
        val kind = when (tb) { Tab.ARTISTS -> MusicKind.ARTIST; Tab.PLAYLISTS -> MusicKind.PLAYLIST; else -> MusicKind.ALBUM }
        MusicRepo.count(act, kind) { n -> if (tab == tb && n >= 0) rowTitle.text = withCount(rowText, n) }
        cover.radius = if (artists) th.artistRadius else th.coverRadius
        cover.invalidate()
        albumRow.visibility = if (artists) GONE else VISIBLE
        artistRow.visibility = if (artists) VISIBLE else GONE
        if (changed) { items = emptyList(); row().setCount(0, keepFocus = false) }
        val r = ++req
        loadingLater(r)
        MusicRepo.list(act, tb.feature, 0, MusicRepo.PAGE) { list ->
            if (r != req) return@list
            answered = r
            // Nothing came back (offline, every shelf failed): the reason, not an empty page.
            if (list == null) return@list showFailed()
            loading.visibility = GONE
            status.visibility = GONE
            body.visibility = VISIBLE
            items = list
            rowNote.text = if (list.isEmpty()) t("music.empty") else ""
            val focusIn = row().findFocus() != null
            row().setCount(items.size, keepFocus = !changed)
            row().rebind()
            bindHero()
            // The view came up before its items (the focus on a stand-in, "Zurück" or nowhere): the first card takes it.
            if (isShown && !focusIn && unchosen()) row().focusCurrent(0)
        }
    }

    // ---- hero: what plays (Alben), else the first of the row ----------------------------------------------------

    private fun nowChanged(n: MusicNow?) {
        nowShown = n?.takeIf { it.np.playing }
        // Also over the playlists (a service without albums shows them as its library).
        if (tab != Tab.ARTISTS) bindHero()
    }

    private fun bindHero() {
        val n = nowShown
        val e = items.firstOrNull()
        hero = e
        val artists = tab == Tab.ARTISTS
        if (n != null && !artists) {
            // Something plays: the hero shows it and opens the player.
            heroTitle.text = n.np.album ?: n.np.title
            heroMeta.text = t("music.now_meta", n.np.artist)
            heroText.text = listOfNotNull(n.np.title.takeIf { n.np.album != null }, n.np.device).joinToString(" · ")
            buttons(t("music.open_player"), t("music.show_tracks").takeIf { album(n) != null })
            image(n.np.largeImageUrl ?: n.np.imageUrl)
        } else if (e != null) {
            val playlist = e.item.kind == MusicKind.PLAYLIST
            heroTitle.text = e.item.title
            heroMeta.text = if (artists) e.item.detail.orEmpty() else listOfNotNull(e.item.subtitle.ifEmpty { null }, e.item.detail).joinToString(" · ")
            heroText.text = when { artists -> t("music.artist_hint"); playlist -> t("music.playlist_hint"); else -> t("music.album_hint") }
            buttons(when { artists -> t("music.play_artist"); playlist -> t("music.play_playlist"); else -> t("music.play_album") },
                if (artists) t("music.albums") else t("music.show_tracks"))
            image(e.item.largeImageUrl ?: e.item.imageUrl)
        } else {
            heroTitle.text = ""; heroMeta.text = ""; heroText.text = ""
            buttons("", null)
            image(null)
        }
    }

    private fun album(n: MusicNow): MusicEntry? = items.firstOrNull { it.item.uri == n.np.contextUri && it.service === n.service }

    private fun buttons(primary: String, secondary: String?) {
        play.label = primary
        val pw = play.widthFor()
        body.resize(play, pw)
        val playOn = primary.isNotEmpty()
        val moreOn = secondary != null && playOn
        // A focused action that goes away hands the focus on first (▷, else the row): a hidden view keeps no focus.
        if (playOn) play.visibility = VISIBLE
        if (more.isFocused && !moreOn && playOn) play.requestFocus()
        if ((play.isFocused && !playOn) || (more.isFocused && !moreOn)) (row().cellFor(row().focusIndex) ?: tabPills.values.firstOrNull() ?: backItem).requestFocus()
        if (!playOn) play.visibility = INVISIBLE
        more.visibility = if (moreOn) VISIBLE else INVISIBLE
        more.label = secondary.orEmpty()
        body.resize(more, more.widthFor())
        body.move(more, hx + pw + px(20f), px(500f))
    }

    private fun image(url: String?) {
        val newArt = ThemeArt.artOf(th, url)
        if (newArt != heroArt) { heroArt = newArt; host.artChanged(this) }
        // The same cover again (every now-playing answer): nothing to load.
        if (cover.payload == url && (url == null || cover.image != null || cover.request != null)) return
        cover.payload = url
        val s = px(350f).toInt()
        cover.loadPicture(url, s, s) { cover.image = it }
    }

    private fun heroPlay() {
        val n = nowShown
        if (n != null && tab != Tab.ARTISTS) { showPlayer(host); return }
        hero?.let { playAndShow(host, it) }
    }

    private fun heroMore() {
        val n = nowShown
        val e = if (n != null && tab != Tab.ARTISTS) album(n) else hero
        e?.let { if (tab == Tab.ARTISTS) MusicViews.artist(host, it) else openMusic(host, it) }
    }

    private fun openGrid(f: MusicFeature) =
        host.push(host.page(MusicGridPage::class.java) { MusicGridPage(host) }.also { it.show(f) })
}

/**
 * The music grids (27 Alle Alben, 28 Alle Interpreten, 25 Playlists, 26 Radio): 16:10 cards in a [RecyclingGrid], five
 * a row like the design ([CoverGrid]), further pages asked as the grid nears the end of what it has.
 */
@SuppressLint("ViewConstructor")
class MusicGridPage(host: StackHost) : StackPage(host) {
    private var feature = MusicFeature.ALBUMS
    private val backItem = back()
    private val head = heading("", "")
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(310f), contentW)
    private val covers: CoverGrid<MediaCard>
    private val grid: RecyclingGrid<MediaCard>
    private val note = text(textPaint(th.bodyLarge, th.muted), m, px(390f), contentW)
    private var items = ArrayList<MusicEntry>()
    private var more = true
    private var loading = false
    private var req = 0
    private var rowText = ""
    /** How many items the services have (their count), -1 = unknown: the grid stops asking at the total. */
    private var total = -1

    init {
        // render.py "grid": 200 px tall cards from y 350, rows 270 apart.
        covers = CoverGrid(this, th, px(350f), px(200f), px(70f), {
            MediaCard(context, th).also { c -> c.onClick = { (c.payload as? MusicEntry)?.let { openMusic(host, it) } } }
        }, fitViewport = true) { c, i ->
            bindMusicCard(c, items.getOrNull(i), covers.cellW.toInt(), covers.cellH.toInt())
            if (i >= items.size - 10) next()
        }
        grid = covers.grid
    }

    override val art: String? get() = th.pages["music.grid"] ?: th.pages["music"]

    override val content: Recycling get() = grid

    override fun defaultFocus(): View? = grid.cellFor(grid.focusIndex)?.takeIf { grid.ready() } ?: backItem

    /**
     * A list as it is (Für dich's „Zuletzt gehört“ and „Deine Top-Künstler“, owner 2026-11-29): [title] over it, no
     * further pages.
     */
    fun showList(title: String, list: List<MusicEntry>) {
        req++
        items = ArrayList(list)
        more = false
        loading = false
        total = list.size
        head.first.text = title
        head.second.text = t("path", t("music.title"), t("music.for_you"))
        rowTitle.text = withCount(title, list.size)
        rowText = title
        note.text = if (list.isEmpty()) t("music.empty") else ""
        grid.setCount(items.size, keepFocus = false)
        grid.rebind()
        if (isShown && items.isNotEmpty() && unchosen()) grid.focusCurrent(0)
    }

    fun show(f: MusicFeature) {
        feature = f
        req++
        items = ArrayList()
        more = true
        loading = false
        total = -1
        grid.setCount(0, keepFocus = false)
        note.text = ""
        val (title, path, row) = when (f) {
            MusicFeature.ARTISTS -> Triple(t("music.all_artists"), t("music.artists"), t("music.your_artists"))
            MusicFeature.PLAYLISTS -> Triple(t("music.playlists"), t("music.playlists"), t("music.your_playlists"))
            MusicFeature.STATIONS -> Triple(t("music.radio"), t("music.radio"), t("music.your_stations"))
            else -> Triple(t("music.all_albums"), t("music.albums"), t("music.your_albums"))
        }
        head.first.text = title
        head.second.text = t("path", t("music.title"), path)
        rowTitle.text = row
        rowText = row
        // "Deine Alben · 42": the grid knows how many there are.
        val r = req
        kindOf(f)?.let { k ->
            MusicRepo.count(act, k) { n ->
                if (r != req || n < 0) return@count
                total = n
                rowTitle.text = withCount(rowText, n)
                if (items.size >= n) more = false
            }
        }
        next()
    }

    /** The next page of items (one request at a time; stops at a short page). */
    private fun next() {
        if (loading || !more) return
        loading = true
        val r = req
        val start = items.size
        MusicRepo.list(act, feature, start, MusicRepo.PAGE) { list ->
            if (r != req) return@list
            loading = false
            // Failed: asked again when the grid needs more (the next scroll), or when the view opens again.
            if (list == null) { if (start == 0) note.text = t("error.hero"); return@list }
            val got = list
            items.addAll(got)
            more = got.isNotEmpty() && feature != MusicFeature.STATIONS && (total < 0 || items.size < total)
            val first = start == 0
            grid.setCount(items.size, keepFocus = !first)
            grid.rebind()
            if (first) {
                note.text = if (items.isEmpty()) t("music.empty") else ""
                if (isShown && items.isNotEmpty() && unchosen()) grid.focusCurrent(0)
            }
        }
    }
}
