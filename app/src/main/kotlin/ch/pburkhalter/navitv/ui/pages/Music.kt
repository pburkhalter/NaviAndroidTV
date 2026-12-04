package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.content.MusicEntry
import ch.pburkhalter.navitv.content.MusicNow
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.MusicFeature
import ch.pburkhalter.navitv.core.MusicItem
import ch.pburkhalter.navitv.core.MusicKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.focus.FocusGuestSheet
import ch.pburkhalter.navitv.ui.focus.FocusHeader
import ch.pburkhalter.navitv.ui.focus.FocusMusicGridPage
import ch.pburkhalter.navitv.ui.focus.FocusMusicHomePage

/**
 * Musik (docs/design.md → Musik; design views 03 Alben, 04 Interpreten, 25 Playlists, 26 Radio, 27/28 all,
 * 13 album, 52 playlist, 14 artist, 08/38/44/53 player; owner 2026-11-29 variant A: Für dich first): Für dich
 * ([MusicForYouPage]), the library (tabs for what some service offers, a service switch when more than one is ready),
 * grids, track lists, the artist page, the Audioausgabe and the full-screen player. Data only through [MusicRepo]
 * (and [ch.pburkhalter.navitv.content.HomeRepo] for the home's speakers); ▷ plays on the service's device.
 */
class MusicScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "music"
    private val forYou = MusicViews.start(this)

    init { begin(forYou) }

    override fun prepare() {
        MusicRepo.checkAccounts(act)
        (forYou as? MusicStart)?.load()
    }

    override fun onShow() {
        // Another music account (a new Spotify login): its lists, not the old ones. The services get their players
        // ready now (Spotify wakes its app), so the first ▷ does not wait.
        MusicRepo.checkAccounts(act)
        MusicRepo.warmUp(act)
        super.onShow()
        (forYou as? MusicStart)?.load()
    }

    override fun showSection(section: String) { popToFirst() }

    internal fun focusSelection(): FocusHeader.Selection? {
        if (forYou !is FocusMusicHomePage) return null
        val feature = when (val page = top) {
            is FocusMusicHomePage -> null
            is FocusMusicGridPage -> page.libraryFeature ?: return null
            else -> return null
        }
        val available = MusicRepo.features(act)
        val labels = listOf(
            MusicFeature.ALBUMS to "music.albums",
            MusicFeature.ARTISTS to "music.artists",
            MusicFeature.PLAYLISTS to "music.playlists",
            MusicFeature.STATIONS to "music.radio",
        ).filter { it.first in available }
        val tabs = listOf(FocusHeader.Section(t("music.for_you")) {
            popToFirst()
            top.focusDefault()
        }) + labels.map { (key, label) ->
            FocusHeader.Section(t(label)) {
                if (top === forYou) MusicViews.grid(this, key)
                else if ((top as? FocusMusicGridPage)?.libraryFeature != key) {
                    replace(page(FocusMusicGridPage::class.java) { FocusMusicGridPage(this) }.also { it.show(key) })
                } else top.focusDefault()
            }
        } + FocusHeader.Section(t("music.guests")) { trigger ->
            top.openSheet(FocusGuestSheet(top, FocusHeader.sectionPart(act.root) ?: trigger))
        }
        return FocusHeader.Selection(tabs, labels.indexOfFirst { it.first == feature } + 1)
    }
}

/** Musik's first view loads its data (when Musik shows, and ahead in idle time). */
internal interface MusicStart {
    fun load()
}

/** Plays [e] and shows the player (the design: a track, an album, a playlist or a station opens 08 / 53). */
internal fun playAndShow(host: StackHost, e: MusicEntry) {
    MusicRepo.play(e) { err -> if (!err.isNullOrEmpty()) host.main.say(err, 5) }
    showPlayer(host, e.item)
}

internal fun showPlayer(host: StackHost, hint: MusicItem? = null) = MusicViews.player(host, hint)

/**
 * Musik's views a design draws its own way (Fokus: the player and the album page, `ui/focus/FocusMusic*`); Klar's
 * otherwise. Set once per process by the design's Musik page, before any of them opens.
 */
internal object MusicViews {
    /** Musik's first view (Für dich). */
    var start: (StackHost) -> StackPage = { MusicForYouPage(it) }
    /** An artist's page. */
    var artist: (StackHost, MusicEntry) -> Unit = { host, e ->
        host.push(host.page(ArtistMusicPage::class.java) { ArtistMusicPage(host) }.also { it.bind(e) })
    }
    /** A library grid ([MusicFeature]) and a list as it is (Für dich's rows). */
    var grid: (StackHost, MusicFeature) -> Unit = { host, f ->
        MusicViews.grid(host, f)
    }
    var list: (StackHost, String, List<MusicEntry>) -> Unit = { host, title, l ->
        host.push(host.page(MusicGridPage::class.java) { MusicGridPage(host) }.also { it.showList(title, l) })
    }
    /** An artist's „Alle Titel“. */
    var allTracks: (StackHost, String, MusicEntry, List<MusicEntry>) -> Unit = { host, title, artist, list ->
        host.push(host.page(TrackListPage::class.java) { TrackListPage(host) }.also { it.bindTracks(title, artist, list) })
    }
    /** The Audioausgabe. */
    var output: (StackHost) -> Unit = { host ->
        host.push(host.page(MusicOutputPage::class.java) { MusicOutputPage(host) }.also { it.bind() })
    }
    var player: (StackHost, MusicItem?) -> Unit = { host, hint ->
        host.push(host.page(MusicPlayerPage::class.java) { MusicPlayerPage(host) }.also { it.expect(hint) })
    }
    var trackList: (StackHost, MusicEntry) -> Unit = { host, e ->
        host.push(host.page(TrackListPage::class.java) { TrackListPage(host) }.also { it.bind(e) })
    }
}

/** An album, playlist, station or artist opens its view. */
internal fun openMusic(host: StackHost, e: MusicEntry) {
    when (e.item.kind) {
        MusicKind.ARTIST -> MusicViews.artist(host, e)
        MusicKind.STATION, MusicKind.TRACK -> playAndShow(host, e)
        else -> MusicViews.trackList(host, e)
    }
}

/** A card for a music item: square-ish cover with title and second line, or round for artists. */
internal fun bindMusicCard(c: MediaCard, e: MusicEntry?, w: Int, h: Int) {
    c.payload = e
    c.visibility = if (e == null) View.INVISIBLE else View.VISIBLE
    e ?: return
    c.title = e.item.title
    c.subtitle = if (e.item.kind == MusicKind.ARTIST) "" else e.item.subtitle
    c.loadPicture(e.item.imageUrl, w, h) { c.image = it }
}

/** „1 Titel“, „5 Titel“ (en "1 track", "5 tracks"). */
internal fun trackCount(n: Int) = if (n == 1) t("music.track_count_one", n) else t("music.track_count", n)

/** A row title with the library's count: "Deine Alben · 42" (the title names what is counted). */
internal fun withCount(title: String, n: Int): String = title + " · " + java.text.NumberFormat.getIntegerInstance(I18n.locale).format(n)

/** The library kind a grid or tab counts. */
internal fun kindOf(f: MusicFeature): MusicKind? = when (f) {
    MusicFeature.ALBUMS -> MusicKind.ALBUM
    MusicFeature.ARTISTS -> MusicKind.ARTIST
    MusicFeature.PLAYLISTS -> MusicKind.PLAYLIST
    else -> null
}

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


/**
 * The player (08, 38 paused, 44 with the queue, 53 a live station): full screen on the dark gradient with the cover as
 * a colour field (owner 2026-11-29, vol-a-player-gruppe); the cover, title, artist, room; ⏮ ⏯ ⏭ and the volume (variant
 * A: a round 🔈 that opens into „🔈 ‹ 35 % ›“ when focused, Left/Right in steps of 5) (a station: "Radio beenden"), the
 * progress with the times (Left/Right on it seek when the service can), "Als Nächstes" beside it (Right from the room
 * line). It follows the active output ([ActiveOutputs]): the service's playback, or a speaker of the home that plays
 * (its pushed state; the controls and the volume go through the home; the room line „Lautsprecher Wohnung · 3
 * Lautsprecher“). What the service plays is asked every 5 s while it shows; the progress runs on in between (only its
 * view redraws, once a second).
 */
@SuppressLint("ViewConstructor")
class MusicPlayerPage(host: StackHost) : StackPage(host) {
    override val fullscreen = true
    private val backItem = back(t("music.now_playing"), light = true)
    private val cover = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = th.panelRadius }
    private val title = text(textPaint(th.hero, th.light, 700), dx(800f), px(380f), right - dx(800f))
    private val artist = text(textPaint(th.section, th.light), dx(800f), px(430f), right - dx(800f))
    /**
     * The room line (the device and „Zufallswiedergabe an“) is a pill: OK opens the Audioausgabe (design 50: the account's
     * devices, ✓ on the one that plays; owner 2026-11-25, Navi itself is one of them). Its text sits on the title's axis.
     */
    private val output = ChoicePill(context, th, "", 0, size = th.body, inset = px(16f)).apply { light = true }
    private val prev = PlayerButton(context, th, PlayerButton.PREVIOUS)
    private val toggle = PlayerButton(context, th, PlayerButton.PAUSE)
    private val next = PlayerButton(context, th, PlayerButton.NEXT)
    private val volume = VolumeButton(context, th)
    /** A volume set here, shown until the answers carry it. */
    private var heldVolume = -1
    private var heldAt = 0L
    /** The output the page shows ([ActiveOutputs.pick]); the home's speakers and their pushed states for it. */
    private var out: ch.pburkhalter.navitv.content.ActiveOutput? = null
    private var speakers: List<ch.pburkhalter.navitv.core.Speaker> = emptyList()
    private val speakerStates = HashMap<String, ch.pburkhalter.navitv.core.EntityState>()
    private var speakerWatch: AutoCloseable? = null
    private val stop = TextButton(context, th, t("music.stop_radio"), primary = false, inverse = true)
    private val seek = PlayerSeek(context, th)
    private val liveText = text(textPaint(th.caption, th.light, 600), dx(800f), px(685f), px(400f), text = "●  " + t("music.live"))
    private val queue = QueuePanel(context, th)
    private var now: MusicNow? = null
    private var expected: MusicItem? = null
    /** When [expected] was asked to play: answers from before describe what played until then. */
    private var expectedAt = 0L
    /** [expected] has no answer of the service yet (a speaker's state does not replace it meanwhile). */
    private var waiting = false
    private var coverArt: String? = null
    private var showing = false
    /**
     * Where the last seek went and when: the progress runs on from there for [SEEK_HOLD_MS] (answers in between may
     * still describe the old position), and further seeks add to it (3 × Right = +90 s, not +30).
     */
    private var seekTo = 0L
    private var seekAt = 0L

    /** A design x (render.py places the player for the 112 px margin) moved with the margin token. */
    private fun dx(v: Float) = px(v) + m - px(112f)

    /** The cover comes back at once (not with the next answer). */
    override fun reloadPictures() = image(cover.payload as? String)

    init {
        item(cover, dx(200f), px(260f), px(500f), px(500f))
        // The body line at baseline 478 as before, the pill around it (48 px, text 16 px in).
        item(output, dx(800f) - px(16f), px(478f) - th.body * 0.36f - px(24f), px(200f), px(48f))
        output.onClick = { MusicViews.output(host) }
        // The design's glyphs "◀◀   ❚❚   ▶▶" at y 605 as three round buttons centred on them.
        val d = px(76f)
        item(prev, dx(830f) - d / 2, px(592f) - d / 2, d, d)
        item(toggle, dx(966f) - d / 2, px(592f) - d / 2, d, d)
        item(next, dx(1096f) - d / 2, px(592f) - d / 2, d, d)
        // vol-a-player-gruppe: the round 🔈 at 1226, growing to the right into its value when focused.
        item(volume, dx(1226f) - d / 2, px(592f) - d / 2, d, d)
        resize(volume, volume.full)
        volume.onStep = { up -> stepVolume(up) }
        keys(volume) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> next.requestFocus() || output.requestFocus()
                KeyEvent.KEYCODE_DPAD_RIGHT -> queue.open() || output.requestFocus()
                else -> false
            }
        }
        volume.visibility = INVISIBLE
        item(stop, dx(800f), px(560f), stop.widthFor(), th.buttonHeight)
        stop.onDark = true
        item(seek, dx(800f), px(664f), px(750f), px(80f))
        put(queue, right - px(208f) - queue.pad, px(260f) - queue.pad, px(208f) + 2 * queue.pad, px(500f) + 2 * queue.pad)
        prev.onClick = { control(MusicControl.PREVIOUS) }
        toggle.onClick = { control(MusicControl.TOGGLE) }
        next.onClick = { control(MusicControl.NEXT) }
        stop.onClick = { control(MusicControl.PAUSE); host.main.goBack() }
        seek.onSeek = { delta ->
            (out as? ch.pburkhalter.navitv.content.ActiveOutput.Service)?.now?.let { n ->
                val to = (position(n) + delta).coerceIn(0, n.np.durationMs)
                seekTo = to
                seekAt = android.os.SystemClock.uptimeMillis()
                seek.position(to)
                MusicRepo.seek(n.service, to)
            }
        }
        // „Als Nächstes“ from the room line (Right from ⏭ is the volume now).
        keys(output) { code -> code == KeyEvent.KEYCODE_DPAD_RIGHT && queue.open() }
        keys(queue) { code -> (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_BACK) && queue.close(output) }
        queue.visibility = INVISIBLE
        liveText.visibility = GONE
        stop.visibility = GONE
    }

    override val art: String? get() = ThemeArt.DARK_ART + (coverArt ?: "lake")

    /** The page's backdrop: the cover as a colour field on the dark gradient ([ThemeArt.COVER]). */
    private fun field(url: String?) {
        val a = url?.let { ThemeArt.COVER + it }
        if (a != coverArt) { coverArt = a; host.artChanged(this) }
    }

    override fun defaultFocus(): View? = if (stop.visibility == VISIBLE) stop else toggle

    /** What is about to play (shown at once, until the service answers). */
    fun expect(item: MusicItem?) {
        expected = item
        expectedAt = android.os.SystemClock.uptimeMillis()
        waiting = item != null
        if (item != null) {
            title.text = item.title
            artist.text = item.subtitle
            image(item.largeImageUrl ?: item.imageUrl)
            field(item.imageUrl ?: item.largeImageUrl)
            live(item.kind == MusicKind.STATION)
        }
    }

    override fun onShown() {
        showing = true
        MusicRepo.watch(act, this) { n -> bind(n) }
        ch.pburkhalter.navitv.content.HomeRepo.speakers(act) { list ->
            speakers = list.orEmpty()
            for (s in speakers) ch.pburkhalter.navitv.content.HomeRepo.state(s.id)?.let { speakerStates[s.id] = it }
            speakerWatch?.close()
            speakerWatch = if (!showing || speakers.isEmpty()) null else ch.pburkhalter.navitv.content.HomeRepo.watch(act, speakers.map { it.id }) { st ->
                speakerStates[st.id] = st
                bind(now)
            }
            bind(now)
        }
        removeCallbacks(tick)
        post(tick)
    }

    override fun onHidden() {
        showing = false
        MusicRepo.unwatch(this)
        speakerWatch?.close()
        speakerWatch = null
        removeCallbacks(tick)
        queue.close(null)
    }

    /**
     * Once a second while it plays: the progress runs on (one small view). Ten minutes without a key it rests (no
     * redraw; checked every 5 s, the next key brings it back).
     */
    private val tick = object : Runnable {
        override fun run() {
            if (!showing) return
            val idle = ch.pburkhalter.navitv.util.Idle.isIdle()
            if (!idle) when (val o = out) {
                is ch.pburkhalter.navitv.content.ActiveOutput.Service -> o.now.let { n -> if (n.np.playing && n.np.durationMs > 0) seek.position(position(n)) }
                is ch.pburkhalter.navitv.content.ActiveOutput.Home -> if (o.state.media?.playing == true) seek.position(ch.pburkhalter.navitv.content.ActiveOutputs.homePosition(o).first)
                null -> {}
            }
            postDelayed(this, if (idle) 5000 else 1000)
        }
    }

    /** The position now: from the last seek while it is fresh, else from the service's last answer. */
    private fun position(n: MusicNow): Long {
        val t = android.os.SystemClock.uptimeMillis()
        if (seekAt == 0L || t - seekAt >= SEEK_HOLD_MS) return n.positionMs(t)
        return if (n.np.playing) (seekTo + (t - seekAt)).coerceAtMost(maxOf(n.np.durationMs, seekTo)) else seekTo
    }

    private fun bind(n: MusicNow?) {
        if (n != null && expected != null && n.at < expectedAt) return
        now = n
        // Something asked to play here and not answered yet: it stays what the page shows.
        if (n != null && n.at >= expectedAt) waiting = false
        if (waiting) return
        val o = ch.pburkhalter.navitv.content.ActiveOutputs.pick(n, speakers, speakerStates, ch.pburkhalter.navitv.content.HomeRepo.sentTo)
        out = o
        bindVolume()
        if (o is ch.pburkhalter.navitv.content.ActiveOutput.Home) return bindHome(o)
        val np = n?.np ?: return
        title.text = np.title
        artist.text = np.artist
        // The room and, when the service tells, that it shuffles ("Wohnzimmer · Zufallswiedergabe an"), as the output pill.
        room(listOfNotNull(np.device, t("music.shuffle_on").takeIf { np.shuffle == true }).joinToString(" · "))
        toggle.kind = if (np.playing) PlayerButton.PAUSE else PlayerButton.PLAY
        val isLive = np.durationMs <= 0 && MusicRepo.live(expected)
        live(isLive)
        seek.duration = np.durationMs
        seek.seekable = ch.pburkhalter.navitv.core.MusicFeature.SEEK in n.service.features
        // Another track: an earlier seek no longer applies.
        if (np.trackUri != trackUri) { trackUri = np.trackUri; seekAt = 0L }
        seek.position(position(n))
        image(np.largeImageUrl ?: np.imageUrl)
        field(np.imageUrl ?: np.largeImageUrl)
        if (ch.pburkhalter.navitv.core.MusicFeature.QUEUE in n.service.features && queue.visibility == VISIBLE) loadQueue(n)
        queue.available = ch.pburkhalter.navitv.core.MusicFeature.QUEUE in n.service.features && !isLive
        queue.onOpen = { loadQueue(n) }
    }

    /** A speaker of the home plays: its track, its progress (no seeking, no queue), its room line „… · 3 Lautsprecher“. */
    private fun bindHome(o: ch.pburkhalter.navitv.content.ActiveOutput.Home) {
        val md = o.state.media ?: return
        title.text = md.title.orEmpty()
        artist.text = md.artist.orEmpty()
        room(ch.pburkhalter.navitv.content.ActiveOutputs.roomLine(o, speakers))
        toggle.kind = if (md.playing) PlayerButton.PAUSE else PlayerButton.PLAY
        live(false)
        val (pos, dur) = ch.pburkhalter.navitv.content.ActiveOutputs.homePosition(o)
        seek.duration = dur
        seek.seekable = false
        seek.position(pos)
        image(md.image)
        field(md.image)
        queue.close(output)
        queue.available = false
    }

    /** The room line as the output pill („Wohnzimmer · Zufallswiedergabe an“, „Lautsprecher Wohnung · 3 Lautsprecher“). */
    private fun room(line: String) {
        if (line != output.label.removeSuffix(OUTPUT_MARK)) {
            output.label = line + OUTPUT_MARK
            resize(output, textPaint(th.body, th.ink, 600).measureText(output.label) + px(32f))
        }
        output.visibility = if (line.isEmpty()) INVISIBLE else VISIBLE
    }

    /** The output's volume (variant A): shown while it is known; a value set here stays until the answers carry it. */
    private fun bindVolume() {
        val o = out
        val real = o?.let { ch.pburkhalter.navitv.content.ActiveOutputs.volume(it, speakerStates) }
        val v = if (heldVolume >= 0 && ch.pburkhalter.navitv.content.ActiveOutputs.clock() - heldAt < ch.pburkhalter.navitv.content.ActiveOutputs.HOLD_MS) heldVolume else real
        if (v == real) heldVolume = -1
        if (v == null && volume.isFocused) toggle.requestFocus()
        volume.visibility = if (v == null) INVISIBLE else VISIBLE
        if (v != null) volume.value = v
    }

    private fun stepVolume(up: Boolean) {
        val o = out ?: return
        ch.pburkhalter.navitv.content.ActiveOutputs.step(act, o, volume.value, up) { e -> act.toast(e) }
            ?.let { heldVolume = it; heldAt = ch.pburkhalter.navitv.content.ActiveOutputs.clock(); volume.value = it }
    }

    private fun loadQueue(n: MusicNow) = MusicRepo.queue(n.service) { q -> queue.items = q.orEmpty().take(8).map { it.item.title } }

    private fun live(on: Boolean) {
        // Only a focused control that is about to disappear hands the focus on (a station has only "Radio beenden"),
        // before it goes: every other answer leaves the focus where the person put it.
        val controls = listOf(prev, toggle, next, seek)
        val losing = if (on) controls.any { it.isFocused } else stop.isFocused
        val c = if (on) GONE else VISIBLE
        if (on) stop.visibility = VISIBLE else for (v in controls) if (v.visibility != c) v.visibility = c
        if (losing) (if (on) stop else toggle).requestFocus()
        if (on) { for (v in controls) if (v.visibility != c) v.visibility = c } else stop.visibility = GONE
        liveText.visibility = if (on) VISIBLE else GONE
    }

    private fun image(url: String?) {
        // The same cover again (every answer): nothing to load, unless its picture was dropped meanwhile.
        if (cover.payload == url && (url == null || cover.image != null || cover.request != null)) return
        cover.payload = url
        val s = px(500f).toInt()
        cover.loadPicture(url, s, s) { cover.image = it }
    }

    private var trackUri: String? = null

    private fun control(action: MusicControl) {
        val o = out ?: return
        // Shown at once; the real state follows a moment later.
        if (action == MusicControl.TOGGLE) toggle.kind = if (toggle.kind == PlayerButton.PAUSE) PlayerButton.PLAY else PlayerButton.PAUSE
        when (o) {
            is ch.pburkhalter.navitv.content.ActiveOutput.Service -> MusicRepo.control(o.now.service, action)
            is ch.pburkhalter.navitv.content.ActiveOutput.Home -> ch.pburkhalter.navitv.content.HomeRepo.speakerControl(act, o.speaker.id, action) { e -> act.toast(e) }
        }
    }
}

/** How long the player's progress follows its own last seek before the service's answers count again. */
private const val SEEK_HOLD_MS = 3000L

/** After the music player's output pill: it opens a choice. */
private const val OUTPUT_MARK = "  ›"

/**
 * The player's volume (owner 2026-11-29, variant A, vol-a-player-gruppe): a round 🔈 at the end of ⏮ ⏯ ⏭ that grows
 * into „🔈 ↑ 35 % ↓“ on the veil with the rim when focused; Up/Down ask [onStep]. Its view is as wide as the grown
 * pill (nothing lays out on a focus step).
 */
@SuppressLint("ViewConstructor")
class VolumeButton(ctx: android.content.Context, th: Theme) : FocusItem(ctx, th) {
    var value = 0
        set(v) {
            if (v == field) return
            field = v
            label = "↑  " + t("format.percent", v) + "  ↓"
            grown = round + text.measureText(label) + th.px(26f)
            contentDescription = t("music.volume") + " " + t("format.percent", v)
            if (isFocused && width > 0) box.right = box.left + grown
            invalidate()
        }
    var onStep: ((up: Boolean) -> Unit)? = null
    private val round = th.px(76f)
    private val text = textPaint(th.px(24f), th.light, 600)
    private val veil = fillPaint(th.veil)
    private val stroke = Glyphs.paint(th.px(30f), th.light)
    private val path = android.graphics.Path()
    private var label = "↑  " + t("format.percent", 0) + "  ↓"
    /** The view's width: the grown pill with the widest value („100 %“). */
    val full: Float = round + text.measureText("↑  " + t("format.percent", 100) + "  ↓") + th.px(26f)
    /** The grown pill around the value it shows. */
    private var grown = round + text.measureText(label) + th.px(26f)

    init { fairyX = 0.5f; fairyY = 0.1f; fairyScale = 0.38f }

    override fun sized() {
        radius = round / 2
        box.right = box.left + if (isFocused) grown else round
        path.rewind()
        val s = th.px(30f)
        Glyphs.add(path, Glyphs.SPEAKER, box.left + round / 2 - s / 2, box.centerY() - s / 2, s)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        if (width > 0) box.right = box.left + if (gainFocus) grown else round
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            onStep?.invoke(keyCode == KeyEvent.KEYCODE_DPAD_UP)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun drawOver(canvas: android.graphics.Canvas, r: android.graphics.RectF, focused: Boolean) {
        if (focused) canvas.drawRoundRect(r, radius, radius, veil)
        canvas.drawPath(path, stroke)
        if (focused) canvas.drawText(label, r.left + round - th.px(6f), r.centerY() + text.textSize * 0.36f, text)
    }
}

/** ⏮ ⏯ ⏭ of the player: light glyphs like the design's, a round focus shape. */
@SuppressLint("ViewConstructor")
class PlayerButton(ctx: android.content.Context, th: Theme, kind: Int) : FocusItem(ctx, th) {
    var kind = kind
        set(v) { if (v == field) return; field = v; contentDescription = desc(); invalidate() }
    private val glyph = fillPaint(th.light)
    private val focusFill = fillPaint(th.veil)
    private val path = android.graphics.Path()

    init {
        contentDescription = desc()
        fairyX = 0.82f
        fairyY = 0.12f
        fairyScale = 0.38f
    }

    private fun desc() = when (kind) { PREVIOUS -> t("music.previous"); NEXT -> t("music.next"); else -> t("music.play_pause") }

    override fun sized() { radius = box.height() / 2 }

    override fun drawOver(canvas: android.graphics.Canvas, r: android.graphics.RectF, focused: Boolean) {
        if (focused) canvas.drawCircle(r.centerX(), r.centerY(), r.width() / 2, focusFill)
        val cx = r.centerX()
        val cy = r.centerY()
        val h = th.px(26f)
        path.reset()
        fun tri(x0: Float, dir: Float) { path.moveTo(x0, cy - h / 2); path.lineTo(x0 + dir * h * 0.8f, cy); path.lineTo(x0, cy + h / 2); path.close() }
        when (kind) {
            PREVIOUS -> { tri(cx + th.px(1f), -1f); tri(cx + h * 0.8f + th.px(1f), -1f) }
            NEXT -> { tri(cx - th.px(1f), 1f); tri(cx - h * 0.8f - th.px(1f), 1f) }
            PLAY -> tri(cx - h * 0.32f, 1f)
            else -> {
                val w = th.px(7f)
                canvas.drawRect(cx - th.px(9f), cy - h / 2, cx - th.px(9f) + w, cy + h / 2, glyph)
                canvas.drawRect(cx + th.px(2f), cy - h / 2, cx + th.px(2f) + w, cy + h / 2, glyph)
                return
            }
        }
        canvas.drawPath(path, glyph)
    }

    companion object {
        const val PREVIOUS = 0
        const val PAUSE = 1
        const val PLAY = 2
        const val NEXT = 3
    }
}

/**
 * The player's progress (render.py: 750 × 8 at y 674, track '#ffffff55', the elapsed time below on the left, the
 * length on the right). Focusable when the service can seek: Left/Right jump −10 / +30 s.
 */
@SuppressLint("ViewConstructor")
class PlayerSeek(ctx: android.content.Context, th: Theme) : FocusItem(ctx, th) {
    var duration = 0L
        set(v) { if (v == field) return; field = v; invalidate() }
    var seekable = false
        set(v) { field = v; isFocusable = v }
    var onSeek: ((Long) -> Unit)? = null
    private var posMs = 0L
    private val track = fillPaint(th.calm)
    private val bar = fillPaint(th.light)
    private val l = textPaint(th.caption, th.light)
    private val rr = textPaint(th.caption, th.light, 400, android.graphics.Paint.Align.RIGHT)
    private var leftText = ""
    private var rightText = ""

    init { isFocusable = false; contentDescription = t("music.position") }

    fun position(ms: Long) {
        val l2 = ch.pburkhalter.navitv.util.TimeText.duration(ms)
        val r2 = if (duration > 0) ch.pburkhalter.navitv.util.TimeText.duration(duration) else ""
        if (ms == posMs && l2 == leftText && r2 == rightText) return
        posMs = ms; leftText = l2; rightText = r2
        invalidate()
    }

    override fun sized() { radius = th.px(4f) }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val d = when (keyCode) { KeyEvent.KEYCODE_DPAD_LEFT -> -10_000L; KeyEvent.KEYCODE_DPAD_RIGHT -> 30_000L; else -> 0L }
        if (d == 0L || !seekable) return super.onKeyDown(keyCode, event)
        onSeek?.invoke(d)
        return true
    }

    override fun onDraw(canvas: android.graphics.Canvas) {
        // render.py: the bar 8 px high at y 674, the times' baseline at 725; the focus is a knob with the rim (37).
        val h = th.px(8f)
        val y = box.top + th.px(10f)
        val w = box.width()
        val f = if (duration > 0) (posMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
        canvas.drawRoundRect(box.left, y, box.right, y + h, h / 2, h / 2, track)
        canvas.drawRoundRect(box.left, y, box.left + w * f, y + h, h / 2, h / 2, bar)
        canvas.drawText(leftText, box.left, y + th.px(51f), l)
        canvas.drawText(rightText, box.right, y + th.px(51f), rr)
        if (isFocused) {
            val kx = box.left + w * f
            val k = th.px(13f)
            knob.set(kx - k, y + h / 2 - k, kx + k, y + h / 2 + k)
            rimOuter(canvas, knob, k)
            canvas.drawRoundRect(knob, k, k, bar)
            rimInner(canvas, knob, k)
        }
    }

    private val knob = android.graphics.RectF()

    override fun drawOver(canvas: android.graphics.Canvas, r: android.graphics.RectF, focused: Boolean) {}

    /** The fairy sits on the knob. */
    override fun fairyAnchor(pos: IntArray, out: FloatArray) {
        ch.pburkhalter.navitv.ui.Ui.layoutPos(this, pos)
        val f = if (duration > 0) (posMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
        out[0] = pos[0] + box.left + box.width() * f + th.px(10f)
        out[1] = pos[1] + box.top
        out[2] = 0.36f
    }

}

/** "Als Nächstes" (44): a dark panel at the right with the next tracks; Right from the room line opens it, Left or Back closes it. */
@SuppressLint("ViewConstructor")
class QueuePanel(ctx: android.content.Context, th: Theme) : FocusItem(ctx, th) {
    var items: List<String> = emptyList()
        set(v) {
            if (v == field) return
            field = v
            lines = v.take(MAX).mapIndexed { i, s -> (if (i < 8) "0${i + 2}" else "${i + 2}") + " · " + s }
            invalidate()
        }
    var available = false
    var onOpen: (() -> Unit)? = null
    private val bg = fillPaint(th.panelDark)
    private val head = textPaint(th.caption, th.light, 600)
    private val line = textPaint(th.caption, th.light)
    /** "02 · Wege" … (made when the items change), each ellipsized once per width. */
    private var lines: List<String> = emptyList()
    private val fits = List(MAX) { Fitted(line) }
    private val label = t("music.up_next")

    init { radius = th.statusRadius; contentDescription = t("music.up_next"); fairyX = 0.9f; fairyY = 0.02f; fairyScale = 0.36f }

    fun open(): Boolean {
        if (!available) return false
        visibility = VISIBLE
        onOpen?.invoke()
        return requestFocus()
    }

    /** Leaving it by any key closes it too. */
    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (!gainFocus) visibility = INVISIBLE
    }

    fun close(back: View?): Boolean {
        if (visibility != VISIBLE) return false
        back?.requestFocus()
        visibility = INVISIBLE
        return true
    }

    override fun drawOver(canvas: android.graphics.Canvas, r: android.graphics.RectF, focused: Boolean) {
        canvas.drawRoundRect(r, radius, radius, bg)
        val x = r.left + th.px(24f)
        canvas.drawText(label, x, r.top + th.px(52f), head)
        lines.forEachIndexed { i, s ->
            val y = r.top + th.px(110f) + i * th.px(48f)
            if (y > r.bottom - th.px(20f)) return
            canvas.drawText(fits[i].of(s, r.width() - th.px(48f)), x, y, line)
        }
    }

    companion object {
        /** The most tracks it lists (the player asks for eight). */
        private const val MAX = 8
    }
}
