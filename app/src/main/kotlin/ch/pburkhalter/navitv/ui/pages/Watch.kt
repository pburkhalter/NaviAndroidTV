package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.Season
import ch.pburkhalter.navitv.core.TvChannel
import ch.pburkhalter.navitv.core.TvProgram
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.AppEntry
import ch.pburkhalter.navitv.data.Apps
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.GuideController
import ch.pburkhalter.navitv.ui.GuidePalette
import ch.pburkhalter.navitv.ui.GuideView
import ch.pburkhalter.navitv.ui.Sounds
import ch.pburkhalter.navitv.util.TimeText

/**
 * Ansehen (docs/design.md → Ansehen; design views 01/02 library, 21/22 all, 23/24 genres, 55… genre results,
 * 11 details, 12/58/59 episodes, 19 empty list, 43 loading): one screen with a stack of views. The first is the library
 * with the section switch (Filme · Serien · Live-TV · Apps, those available) and the tabs (Für dich · Alle · Genres ·
 * Liste); a tab, a card or "Details" pushes a view, Back pops it and restores its focus, Back on the library leaves
 * Ansehen. Data only through [MediaRepo]; the background follows the view's selected item (baked by the kit).
 */
class WatchScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "watch"
    private val library = LibraryPage(this)

    init {
        begin(library)
        // A section switched on or off while Ansehen shows (the API): the switch follows at once.
        Config.get(act).onChange(act) { if (act.current === this) library.syncSections() }
    }

    override fun prepare() = library.load()

    override fun onShow() {
        super.onShow()
        // The sections follow what is set up meanwhile (a library connected, live TV, `ui.navHide`).
        library.syncSections()
        library.refresh()
    }

    override fun showSection(section: String) {
        popToFirst()
        library.showSection(if (section == Nav.WATCH_DEFAULT || section == Nav.WATCH) null else section)
        if (act.current === this) { library.focusDefault(); act.refreshBackground() }
    }

    override fun home(section: String) = showSection(section)

    /** The API's view of Filme/Serien: their Alle overview (it opens in the look the config keeps for the library). */
    override fun showView(view: String): Boolean = view in LibraryView.Look.entries.map { it.id } && library.openAll()

    /** The API's item: a movie's details, a series' (or an episode's series') episodes, over the library. */
    override fun showItem(itemId: String): Boolean {
        MediaRepo.details(act, itemId) { d ->
            val item = d?.item ?: return@details
            popToFirst()
            if (item.kind == MediaKind.SERIES || item.kind == MediaKind.EPISODE) push(page(EpisodesPage::class.java) { EpisodesPage(this) }.also { it.bind(item) })
            else push(page(DetailsPage::class.java) { DetailsPage(this) }.also { it.bind(item) })
        }
        return true
    }
}

/** The library: section switch, tabs, and the chosen section's content (Für dich, Live-TV guide, apps). */
@SuppressLint("ViewConstructor")
class LibraryPage(host: StackHost) : StackPage(host) {
    private val cfg = Config.get(act)
    /** The sections in the design's order that exist now ([available]); the switch is rebuilt when they change. */
    private var sections: List<String> = available()
    var section: String = sections.firstOrNull() ?: "apps"
        private set
    private val kind: MediaKind get() = if (section == "series") MediaKind.SERIES else MediaKind.MOVIE
    private val media: Boolean get() = section == "movies" || section == "series"

    private val backItem = back()
    private val head = heading("", "", subBase = 215f)
    private val switch = ArrayList<ChoicePill>()
    private val tabLabels = listOf(t("tab.for_you"), t("tab.all"), t("tab.genres"), t("tab.list"))
    private val tabGroup: TabGroup
    private val tabs: List<ChoicePill>

    // Für dich (render.py "library"): the hero, its two actions, the row with "Alle ansehen".
    private val forYou = FixedLayer(context)
    private val heroTitle = forYou.text(textPaint(th.hero, th.ink, 700), m, px(347f), contentW)
    private val heroMeta = forYou.text(textPaint(th.bodyLarge, th.muted), m, px(391f), contentW)
    private val heroText = forYou.text(textPaint(th.bodyLarge, th.ink), m, px(443f), contentW)
    private val play = TextButton(context, th, "", primary = true, play = true)
    private val more = TextButton(context, th, "", primary = false)
    private val rowTitle = forYou.text(textPaint(th.section, th.ink, 700), m, px(707f), contentW * 0.7f)
    private val seeAll = ChoicePill(context, th, t("see_all") + "  ›", 0, inset = px(16f))
    private val cards: RecyclingRow<MediaCard>

    private val loading = LoadingBlock(this, th)
    private val status = StatusBlock(this, th)
    private val appsBox = FixedLayer(context)
    private var appsGrid: CoverGrid<AppCard>? = null
    private var apps: List<AppEntry> = emptyList()
    private var live: LiveSection? = null
    /** Between [onShown] and [onHidden]: only then the guide runs (a view built ahead asks nothing behind other apps). */
    private var showing = false

    private var hero: MediaItem? = null
    private var heroSeries: MediaItem? = null
    private var resume = false
    private var row: List<MediaItem> = emptyList()
    /** Answers to an older request are dropped. */
    private var req = 0
    private var loadedAt = 0L
    /** [MediaRepo.changes] when the data was asked: back from playback the hero ("Weiterschauen") is asked again. */
    private var loadedChanges = 0
    private var heroArt: String? = null

    init {
        buildSwitch()
        // Tabs at the right end, in their capsule up to the content edge.
        tabGroup = tabGroup(tabLabels)
        tabs = tabGroup.pills
        tabs.forEachIndexed { i, p -> p.onClick = { openTab(i) } }
        tabs[0].chosen = true
        tabs.forEach { keys(it) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && down() } }
        addView(forYou, FrameLayout.LayoutParams(-1, -1))
        forYou.item(play, m, px(490f), px(160f), th.buttonHeight)
        forYou.item(more, m + px(180f), px(490f), px(160f), th.buttonHeight)
        val sw = seeAll.let { textPaint(th.caption, th.ink).measureText(it.label) } + px(32f)
        forYou.item(seeAll, right + px(16f) - sw, px(707f) - px(7f) - px(20f), sw, px(40f))
        seeAll.onClick = { openTab(1) }
        // The row (render.py: five cards from y 735); more than five scroll sideways.
        cards = mediaRow(forYou) { c -> (c.payload as? MediaItem)?.let { open(it) } }
        play.onClick = { playHero() }
        more.onClick = { hero?.let { h -> if (h.kind == MediaKind.MOVIE) details(h) else episodes(heroSeries ?: h) } }
        // Explicit paths where the geometry would guess (the switch sits above "Details", the row's current card may be
        // any of five): the hero's actions Up → the chosen section, Down → the row's current card.
        for (b in listOf(play, more)) keys(b) { code ->
            code == KeyEvent.KEYCODE_DPAD_UP && chosenPill()?.requestFocus() == true ||
                code == KeyEvent.KEYCODE_DPAD_DOWN && cards.count > 0 && cards.focusCurrent()
        }
        addView(loading, FrameLayout.LayoutParams(-1, -1))
        addView(status, FrameLayout.LayoutParams(-1, -1))
        addView(appsBox, FrameLayout.LayoutParams(-1, -1))
        // Texts and visibility only; the data is asked when the page is prepared or shown.
        select(section, force = true, load = false)
    }

    override val art: String? get() = when (section) {
        "movies", "series" -> heroArt ?: th.pages[if (section == "series") "watch.series" else "watch"]
        else -> th.pages["watch"]
    }

    /** The section's cards (Für dich's row, the apps): their current one is the first focus (design 01: focus_index 0). */
    override val content: Recycling? get() = when {
        status.visibility == VISIBLE -> null
        media -> cards.takeIf { forYou.visibility == VISIBLE }
        section == "apps" -> appsGrid?.grid
        else -> null
    }

    /** The first card when it can take the focus; until then ▷, else the chosen section's pill. */
    override fun defaultFocus(): View? {
        val c = content
        return when {
            status.visibility == VISIBLE -> status.primary
            c != null && c.count > 0 && c.ready() -> c.cellFor(c.focusIndex)
            media && forYou.visibility == VISIBLE && play.visibility == VISIBLE -> play
            section == "live" -> live?.guide ?: chosenPill()
            else -> chosenPill() ?: backItem
        }
    }

    /** The shown section's pill of the switch. */
    private fun chosenPill(): View? = switch.firstOrNull { it.chosen } ?: switch.firstOrNull()

    /** Back from the content goes to the section switch (owner: „bis wir beim Chooser für Filme, Serien … sind“). */
    override fun chooser(): View? = chosenPill()

    /** Down from the header's tools: the chosen tab under them (Für dich), else (no tabs) the chosen section. */
    override fun headerDown(): View? = tabs.firstOrNull { it.chosen && it.visibility == VISIBLE } ?: chosenPill()

    /** Down from the section switch or a tab: ▷ of the hero, else the section's content. */
    private fun down(): Boolean = when {
        status.visibility == VISIBLE -> status.primary.requestFocus()
        media && forYou.visibility == VISIBLE -> play.visibility == VISIBLE && play.requestFocus() || cards.count > 0 && cards.focusCurrent()
        section == "apps" -> appsGrid?.grid?.let { it.count > 0 && it.focusCurrent() } == true
        section == "live" -> live?.guide?.requestFocus() == true
        else -> false
    }

    /**
     * The sections in the design's order, those that exist (Filme/Serien with a library, Live-TV with its plugin, none
     * switched off in `ui.navHide`; with demo data the made-up ones, [Nav]).
     */
    private fun available(): List<String> = Nav.watchSections(cfg).map { it.key }

    /** One pill per section, centred on the page however many there are (render.py: 112 wide, 130 apart; [centred]). */
    private fun buildSwitch() {
        switch.forEach { removeView(it) }
        switch.clear()
        val xs = centred(sections.map { px(112f) })
        sections.forEachIndexed { j, k ->
            switch += item(ChoicePill(context, th, Nav.get(k)?.title?.invoke().orEmpty(), th.chosen, boldChosen = false).apply {
                onClick = { select(k) }
                chosen = k == section
                keys(this) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && down() }
            }, xs[j], px(130f), px(112f), px(48f))
        }
    }

    /** The sections available now; the switch is rebuilt when they changed (the shown one gone: the first one). */
    fun syncSections() {
        val now = available()
        if (now == sections) return
        val focused = switch.any { it.isFocused }
        sections = now
        buildSwitch()
        if (section !in sections) select(sections.firstOrNull() ?: "apps", force = true)
        if (focused && isShown) (switch.firstOrNull { it.chosen } ?: switch.firstOrNull())?.requestFocus()
    }

    /** Shows [s] (a section key; null = the first one, the Für dich of Filme). */
    fun showSection(s: String?) {
        val k = s?.takeIf { it in sections } ?: sections.firstOrNull() ?: "apps"
        select(k, force = true)
    }

    private fun select(k: String, force: Boolean = false, load: Boolean = true) {
        if (k == section && !force) return
        val changed = k != section
        // The guide is asked only while it shows.
        if (changed && section == "live") live?.stop()
        section = k
        switch.forEachIndexed { j, p -> p.chosen = sections[j] == k }
        val d = Nav.get(k)
        head.first.text = d?.title?.invoke().orEmpty()
        head.second.text = when (k) {
            "movies" -> t("movies.subtitle")
            "series" -> t("series.subtitle")
            else -> d?.subtitle?.invoke().orEmpty()
        }
        tabGroup.show(media)
        appsBox.visibility = if (k == "apps") VISIBLE else GONE
        live?.visibility = if (k == "live") VISIBLE else GONE
        if (changed) { hero = null; heroArt = null; row = emptyList() }
        // The section's content again when its data is there (a cached answer arrives before the next frame).
        forYou.visibility = if (media && hero != null) VISIBLE else GONE
        status.visibility = GONE
        loading.visibility = GONE
        if (load) this.load()
        host.artChanged(this)
    }

    /** Asks for the section's data (cached answers come at once); the live guide starts only while the view shows. */
    fun load() {
        req++
        when (section) {
            "movies", "series" -> loadForYou()
            "apps" -> loadApps()
            "live" -> liveSection().let { if (showing) it.start() }
        }
        loadedAt = SystemClock.uptimeMillis()
        loadedChanges = MediaRepo.changes
    }

    /**
     * Shown again: the data is asked again when it is older than a minute (the cache answers younger ones) or something
     * was played meanwhile (progress, "Weiterschauen").
     */
    fun refresh() {
        if (SystemClock.uptimeMillis() - loadedAt > 60_000 || media && hero == null || loadedChanges != MediaRepo.changes) load()
    }

    override fun onHidden() {
        showing = false
        live?.stop()
    }

    override fun onShown() {
        showing = true
        if (section == "live") liveSection().start()
    }

    // ---- Für dich ---------------------------------------------------------------------------------------------------

    private fun loadForYou() {
        val r = req
        val lib = MediaRepo.status(act)
        // The status views of every page say the state, then what the service says, what to do, and offer it (G9).
        if (lib == null) {
            showStatus(t("watch.none"), t("status.no_service"), t("watch.none_text"), t("settings.cat.services_access")) { openServices(act) }
            return
        }
        if (!lib.ready) {
            showStatus(t("watch.none"), lib.text, t("watch.none_text"), t("status.setup", lib.name)) { act.open(lib.setupRoute) }
            return
        }
        // The loading view only when the answer takes a moment (a cached one comes before the next frame).
        postDelayed({ if (r == req && hero == null && status.visibility != VISIBLE) showLoading() }, 150)
        MediaRepo.forYou(act, kind) { fy ->
            if (r != req) return@forYou
            if (fy == null) showStatus(t("error.hero"), t("status.unreachable", lib.name), MediaRepo.lastError ?: t("status.unreachable_text"), t("action.retry")) { load() }
            else bind(fy)
        }
    }

    private fun showLoading() {
        loading.bind(t("loading.hero"))
        head.second.text = t("loading.subtitle")
        forYou.visibility = GONE
        loading.visibility = VISIBLE
    }

    private fun showStatus(hero: String, meta: String, text: String, action: String, onAction: () -> Unit) {
        status.bind(hero, meta, text, action, onAction)
        forYou.visibility = GONE
        loading.visibility = GONE
        // Nothing to filter without a library: no tabs (Für dich · Alle · Genres · Liste).
        tabGroup.show(false)
        status.visibility = VISIBLE
        if (isShown && unchosen()) status.primary.requestFocus()
    }

    private fun bind(fy: MediaRepo.ForYou) {
        val focusIn = cards.findFocus() != null
        tabGroup.show(true)
        hero = fy.hero
        heroSeries = fy.series
        resume = fy.resume
        row = fy.row
        val h = fy.hero
        val series = section == "series"
        head.second.text = if (series) t("series.subtitle") else t("movies.subtitle")
        heroTitle.text = (fy.series ?: h)?.title.orEmpty()
        heroMeta.text = when {
            h == null -> ""
            h.kind == MediaKind.EPISODE -> MediaText.episode(h, minutes = false)
            fy.resume -> t("hero.resume", MediaText.runtime(h.remainingMinutes))
            series -> t("hero.new_series")
            else -> t("hero.new_movie")
        }
        heroText.text = (fy.series?.overview ?: h?.overview).orEmpty()
        play.label = when { fy.resume -> t("action.resume"); series -> t("action.watch_episode"); else -> t("action.watch_movie") }
        more.label = if (series) t("action.episodes") else t("action.details")
        val pw = play.widthFor()
        forYou.resize(play, pw)
        forYou.resize(more, more.widthFor())
        forYou.move(more, m + pw + px(20f), px(490f))
        play.visibility = if (h == null) INVISIBLE else VISIBLE
        more.visibility = play.visibility
        rowTitle.text = if (series) t("row.series") else t("row.picks")
        cards.setCount(row.size)
        cards.rebind()
        loading.visibility = GONE
        status.visibility = GONE
        forYou.visibility = VISIBLE
        // The page's background: the hero's picture (the design: the selected item's art at 24 %).
        heroArt = PageKit.artOf(th, (fy.series ?: h)?.image(ImageKind.BACKDROP, 1280))
        host.artChanged(this)
        // The view came up before its data (the focus on a stand-in, "Zurück" or nowhere): the first card takes it.
        if (!focusIn && isShown && unchosen()) cards.focusCurrent(0)
    }

    private fun mediaRow(layer: FixedLayer, click: (MediaCard) -> Unit) = mediaRow(this, layer, { row }, click)

    private fun playHero() {
        val h = hero ?: return
        if (h.kind != MediaKind.SERIES) { act.playMedia(h.id, play); return }
        // A series plays its next episode, unless the person left or the hero changed while it was asked.
        MediaRepo.nextUp(act, h.id) { ep -> if (isShown && hero === h) act.playMedia((ep ?: h).id, play) }
    }

    /** A card: a movie opens its details, a series its episodes, an episode plays. */
    private fun open(item: MediaItem) = openItem(host, item)

    private fun details(item: MediaItem) = host.push(host.page(DetailsPage::class.java) { DetailsPage(host) }.also { it.bind(item) })

    private fun episodes(series: MediaItem) = host.push(host.page(EpisodesPage::class.java) { EpisodesPage(host) }.also { it.bind(series) })

    /** The Alle overview of Filme or Serien (the API's navigate with a view); false in the other sections. */
    fun openAll(): Boolean {
        if (!media) return false
        openTab(1)
        return true
    }

    /** Für dich stays here; Alle, Genres and Liste are views of their own (21/22 and 01–05, 23/24, 19). */
    private fun openTab(i: Int) {
        if (i == 0 || !media) return
        if (i == 2) { host.push(host.page(GenresPage::class.java) { GenresPage(host) }.also { it.show(kind) }); return }
        val p = host.page(OverviewPage::class.java) { OverviewPage(host) }
        if (i == 1) p.showAll(kind) else p.showList(kind)
        host.push(p)
    }

    // ---- Apps -------------------------------------------------------------------------------------------------------

    private fun loadApps() {
        val grid = appsGrid?.grid ?: run {
            appsBox.text(textPaint(th.section, th.ink, 700), m, px(310f), contentW, text = t("apps.row"))
            // App banners (16:9) five a row like the design's cards, rows 24 px apart.
            val g = CoverGrid(appsBox, th, px(350f), (contentW - 4 * th.cardGap) / 5 * 9 / 16, px(24f), { AppCard(context, th) }) { c, i ->
                val e = apps.getOrNull(i)
                c.entry = e
                c.onClick = { e?.let { act.launch(it.ref, c) } }
            }
            appsGrid = g
            g.grid
        }
        Apps.all(act) { all ->
            apps = all
            grid.setCount(all.size)
            grid.rebind()
        }
    }

    // ---- Live-TV ----------------------------------------------------------------------------------------------------

    private fun liveSection(): LiveSection = live ?: LiveSection(this).also {
        live = it
        // From under the switch to the content's bottom line (the guide shows whole rows above it).
        addView(it, FrameLayout.LayoutParams(-1, (px(CONTENT_BOTTOM) - px(250f)).toInt()).apply { topMargin = px(250f).toInt() })
        it.visibility = if (section == "live") VISIBLE else GONE
    }
}

/** A card opens: a movie its details, a series its episodes, an episode (or anything else) plays. */
internal fun openItem(host: StackHost, item: MediaItem) {
    when (item.kind) {
        MediaKind.MOVIE -> host.push(host.page(DetailsPage::class.java) { DetailsPage(host) }.also { it.bind(item) })
        MediaKind.SERIES -> host.push(host.page(EpisodesPage::class.java) { EpisodesPage(host) }.also { it.bind(item) })
        else -> host.main.playMedia(item.id, null)
    }
}

/**
 * The guide in the design's colours and type scale: calm channel cells and blocks, running ones in the focused rows' fill,
 * ink text (titles and channel names in the body size, times and the ruler in the caption size) and the now line (ink at
 * 35 %, its dot on the ruler full) behind the titles; the focus as rim (dark edge + light line) with a light veil (the
 * focus layer lies over the texts), whole rows only.
 */
internal fun guidePalette(th: Theme) = GuidePalette(
    cell = th.calm, cellFocus = th.veil, block = th.calm, blockRunning = th.focusFill,
    blockPast = th.inverse, blockFocus = th.veil, progress = th.ink, now = th.ink, tick = (th.ink and 0xFFFFFF) or 0x59000000,
    text = th.ink, textDim = th.muted, textFaint = (th.muted and 0xFFFFFF) or 0x99000000.toInt(), focusRim = th.focusColor,
    focusWidth = th.focusWidth, focusOuter = th.focusOuter, edge = th.margin.toInt(),
    titleSize = th.body, lineSize = th.caption, focusRoom = rimPad(th) + 1,
    nowLine = (th.ink and 0xFFFFFF) or 0x59000000,
)

/**
 * Live-TV in the library: the programme guide ([GuideView]) in the design's colours, driven by its [GuideController]
 * (what runs at most every 5 minutes, more hours as the focus moves right, nothing while it is hidden or idle; the plugin
 * resolved at every show).
 */
@SuppressLint("ViewConstructor")
class LiveSection(private val page: StackPage) : FrameLayout(page.context) {
    private val act = (page.host).main
    private val th = page.host.th
    val guide = GuideView(context, guidePalette(th))
    private val live = GuideController(120, 60, object : GuideController.Listener {
        override fun onChannels(list: List<TvChannel>) = guide.setChannels(list)
        override fun onLogo(id: String, b: android.graphics.Bitmap) = guide.setLogo(id, b)
        override fun onGuide(from: Long, to: Long, max: Long, programs: Map<String, List<TvProgram>>) {
            guide.emptyText = t("watch.guide.no_info")
            guide.setGuide(from, to, max, programs)
        }
        override fun onMinute() = guide.tick()
    })

    init {
        addView(guide, LayoutParams(-1, -1))
        guide.onPlay = { c -> act.playChannel(c, guide) }
        guide.onLater = { _, p -> act.say(t("watch.guide.later", p.title, TimeText.clock(p.start)), 5) }
        guide.onMoved = { act.fairy.follow(guide); Sounds.play("tick") }
        guide.onNeedMore = { to -> live.more(to) }
        guide.emptyText = t("watch.guide.loading")
    }

    fun start() { live.start() }

    fun stop() = live.stop()
}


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

/**
 * A movie's details (11, 81 …): "Filmdetails", the title (in the library's case, like 81 …), "2025 · Drama · 2 Std.
 * 36 Min.", the overview, ▷ Film ansehen (Weiterschauen when started) and Merken, then "Ähnliche Filme". The focus starts
 * on the primary action (one OK plays it). Rating, age rating and cast stay unshown: the design's details (11, 81 …)
 * show none of them.
 */
@SuppressLint("ViewConstructor")
class DetailsPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("details.title"), t("details.subtitle"), subBase = 215f)
    private val heroTitle = text(textPaint(th.hero, th.ink, 700), m, px(347f), contentW)
    private val heroMeta = text(textPaint(th.bodyLarge, th.muted), m, px(391f), contentW)
    private val heroText = text(textPaint(th.bodyLarge, th.ink), m, px(443f), contentW)
    private val play = TextButton(context, th, "", primary = true, play = true)
    private val save = TextButton(context, th, "", primary = false)
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(707f), contentW * 0.7f, text = t("details.similar"))
    private val seeAll = ChoicePill(context, th, t("see_all") + "  ›", 0, inset = px(16f))
    private val cards: RecyclingRow<MediaCard>
    private var similar: List<MediaItem> = emptyList()
    private var item: MediaItem? = null
    private var favorite = false
    private var req = 0
    private var itemArt: String? = null
    /** [MediaRepo.changes] when the details were asked (back from playback: "Weiterschauen" again). */
    private var askedChanges = 0

    init {
        item(play, m, px(490f), px(160f), th.buttonHeight)
        item(save, m + px(180f), px(490f), px(160f), th.buttonHeight)
        val sw = textPaint(th.caption, th.ink).measureText(seeAll.label) + px(32f)
        item(seeAll, right + px(16f) - sw, px(680f), sw, px(40f))
        cards = mediaRow(this, this, { similar }) { c -> (c.payload as? MediaItem)?.let { openItem(host, it) } }
        play.onClick = { item?.let { act.playMedia(it.id, play) } }
        save.onClick = { toggleFavorite() }
        seeAll.onClick = { host.push(host.page(OverviewPage::class.java) { OverviewPage(host) }.also { it.showAll(item?.kind ?: MediaKind.MOVIE) }) }
    }

    override val art: String? get() = itemArt

    override fun defaultFocus(): View = play

    /** Back from playback: the details again (the resume point, "Weiterschauen"). */
    override fun onShown() { item?.let { if (askedChanges != MediaRepo.changes) details(it) } }

    fun bind(it: MediaItem) {
        item = it
        heroTitle.text = it.title
        heroMeta.text = MediaText.movie(it)
        heroText.text = it.overview.orEmpty()
        favorite = it.favorite
        labels(it)
        similar = emptyList()
        cards.setCount(0, keepFocus = false)
        itemArt = PageKit.artOf(th, it.image(ImageKind.BACKDROP, 1280))
        details(it)
    }

    private fun details(it: MediaItem) {
        req++
        val r = req
        askedChanges = MediaRepo.changes
        MediaRepo.details(act, it.id) { d ->
            if (r != req || d == null) return@details
            heroMeta.text = MediaText.movie(d.item, d.genres)
            d.item.overview?.takeIf { o -> o.isNotEmpty() }?.let { o -> heroText.text = o }
            favorite = d.item.favorite
            labels(d.item)
            val same = similar.map { s -> s.id } == d.similar.map { s -> s.id }
            similar = d.similar
            cards.setCount(similar.size, keepFocus = same)
            cards.rebind()
            rowTitle.visibility = if (d.similar.isEmpty()) INVISIBLE else VISIBLE
            seeAll.visibility = rowTitle.visibility
        }
    }

    private fun labels(it: MediaItem) {
        play.label = if (it.progress in 0.01f..0.95f) t("action.resume") else t("action.watch_movie")
        save.label = if (favorite) t("action.saved") else t("action.save")
        val pw = play.widthFor()
        resize(play, pw)
        resize(save, save.widthFor())
        move(save, m + pw + px(20f), px(490f))
    }

    private fun toggleFavorite() {
        val it = item ?: return
        val want = !favorite
        favorite = want
        labels(it)
        MediaRepo.setFavorite(act, it.id, want) { ok -> if (!ok && item === it) { favorite = !want; labels(it) } }
    }
}

/**
 * A series' seasons and episodes (12, 58, 59): season pills; left the focused episode (picture, "Staffel 2 · Folge 4 ·
 * 51 Min.", title, overview, ▷), right the episode list (a [RecyclingGrid] of one column). The focus starts on the
 * episode to continue.
 */
@SuppressLint("ViewConstructor")
class EpisodesPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading("", t("episodes.subtitle"))
    /** The season pills (render.py: 155 × 52 at y 250, 175 apart); more than fit scroll sideways. */
    private val seasonRow: RecyclingRow<ChoicePill>
    private val picture = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = th.coverRadius }
    private val meta = text(textPaint(th.body, th.muted), m, px(690f), px(570f))
    private val title = text(textPaint(th.displaySmall, th.ink, 700), m, px(742f), px(570f))
    private val overview = text(textPaint(th.body, th.ink), m, px(790f), px(570f), maxLines = 2)
    private val play = TextButton(context, th, "", primary = true, play = true)
    private val listX = m + px(646f)
    private val list: RecyclingGrid<ListRow>
    private val loading = LoadingBlock(this, th)
    private val status = StatusBlock(this, th)
    private var series: MediaItem? = null
    private var seasons: List<Season> = emptyList()
    private var season = 0
    private var episodes: List<MediaItem> = emptyList()
    private var req = 0
    private var seriesArt: String? = null
    /** [MediaRepo.changes] when the episodes were asked (back from playback: progress and the next episode again). */
    private var askedChanges = 0
    /** The series' first answer came (episodes or a failure): no loading view any more. */
    private var settled = false

    init {
        val rp = seamPad(th)
        seasonRow = RecyclingRow(context, px(155f), px(52f), px(20f), {
            ChoicePill(context, th, "", th.chosen, th.calm).also { p ->
                p.onClick = { (p.payload as? Int)?.let { i -> loadSeason(i, null) } }
                keys(p) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && (list.focusCurrent() || play.requestFocus()) }
            }
        }) { p, i ->
            p.payload = i
            p.label = seasons.getOrNull(i)?.let { s -> s.title.ifEmpty { t("media.season", s.number) } }.orEmpty()
            p.chosen = i == season
        }
        put(seasonRow, m - rp, px(250f) - rp, contentW + 2 * rp, px(52f) + 2 * rp)
        item(picture, m, px(335f), px(570f), px(300f))
        item(play, m, px(865f), px(200f), th.buttonHeight)
        val pad = rimPad(th)
        val w = right - listX
        list = RecyclingGrid(context, 1, w, px(94f), 0f, px(112f), {
            ListRow(context, th, th.calm, th.body, px(150f), valueRight = true).also { row(it) }
        }) { c, i -> bindRow(c, i) }
        put(list, listX - pad, px(335f) - pad, w + 2 * pad, rowsHeight(th, px(335f), px(94f), px(112f)))
        list.onFocusIndex = { i -> show(i) }
        play.onClick = { episodes.getOrNull(list.focusIndex)?.let { act.playMedia(it.id, play) } }
        // Explicit paths where the geometry would guess: the list's Up → the chosen season, Left → ▷; ▷'s Right → list.
        keys(play) { code -> code == KeyEvent.KEYCODE_DPAD_RIGHT && list.focusCurrent() || code == KeyEvent.KEYCODE_DPAD_UP && focusSeason() }
        addView(loading, LayoutParams(-1, -1))
        addView(status, LayoutParams(-1, -1))
        loading.visibility = GONE
        status.visibility = GONE
    }

    override val art: String? get() = seriesArt

    override val content: Recycling? get() = list.takeIf { status.visibility != VISIBLE }

    override fun defaultFocus(): View? = status.primary.takeIf { status.visibility == VISIBLE }
        ?: list.cellFor(list.focusIndex)?.takeIf { list.ready() } ?: play.takeIf { it.visibility == VISIBLE } ?: backItem

    /** The seasons, the episode's panel and the list (hidden while the loading or the status view shows). */
    private val body: List<View> get() = listOf(seasonRow, picture, meta, title, overview, list)

    /** The first answer takes a moment: the design's loading view (43) instead of an empty page. */
    private fun loadingLater(r: Int) = postDelayed({
        if (r != req || settled) return@postDelayed
        loading.bind(t("loading.hero"))
        body.forEach { it.visibility = INVISIBLE }
        loading.visibility = VISIBLE
    }, 150)

    /** The library did not answer (20): the reason and „Erneut versuchen“ ([retry]) instead of an empty series. */
    private fun failed(retry: () -> Unit) {
        settled = true
        clearPanel()
        status.bindUnreachable(MediaRepo.status(act)?.name.orEmpty(), MediaRepo.lastError, retry)
        body.forEach { it.visibility = INVISIBLE }
        loading.visibility = GONE
        status.visibility = VISIBLE
        if (isShown && unchosen()) status.primary.requestFocus()
    }

    /** The page's own views, no loading or status view (an answer came: the episode to continue takes the focus, [loadSeason]). */
    private fun showBody() {
        if (loading.visibility == GONE && status.visibility == GONE) return
        loading.visibility = GONE
        status.visibility = GONE
        body.forEach { it.visibility = VISIBLE }
    }

    /** The focused episode's picture comes back with the rows. */
    override fun reloadPictures() {
        super.reloadPictures()
        if (episodes.isNotEmpty()) show(list.focusIndex)
    }

    private fun focusSeason(): Boolean = seasons.isNotEmpty() && seasonRow.focusCurrent(season)

    /** Back from the episodes goes to the chosen season. */
    override fun chooser(): View? = if (seasons.isEmpty()) null else seasonRow.cellFor(season)

    /** Back from playback: the episodes again (progress), the focus on the one to continue. */
    override fun onShown() { series?.let { if (askedChanges != MediaRepo.changes) bind(it) } }

    fun bind(s: MediaItem) {
        series = s
        req++
        val r = req
        askedChanges = MediaRepo.changes
        head.first.text = s.seriesName ?: s.title
        seriesArt = PageKit.artOf(th, s.image(ImageKind.BACKDROP, 1280))
        val sid = s.seriesId ?: s.id
        episodes = emptyList()
        list.setCount(0, keepFocus = false)
        clearPanel()
        showBody()
        settled = false
        loadingLater(r)
        MediaRepo.seasons(act, sid) { list0 ->
            if (r != req) return@seasons
            if (list0 == null) return@seasons failed { bind(s) }
            seasons = list0
            buildSeasons()
            MediaRepo.nextUp(act, sid) { next ->
                if (r != req) return@nextUp
                val i = seasons.indexOfFirst { it.number == next?.seasonNumber }.coerceAtLeast(0)
                loadSeason(i, next?.id)
            }
        }
    }

    /** render.py: x = margin + i × 175, 155 × 52 at y 250, the chosen one light; more scroll sideways. */
    private fun buildSeasons() {
        seasonRow.setCount(seasons.size, keepFocus = false)
        seasonRow.rebind()
    }

    private fun loadSeason(i: Int, focusId: String?) {
        season = i
        seasonRow.rebind()
        val s = seasons.getOrNull(i)
        val sid = series?.let { it.seriesId ?: it.id } ?: return
        val r = req
        MediaRepo.episodes(act, sid, s?.id) { eps ->
            if (r != req || season != i) return@episodes
            if (eps == null) return@episodes failed { loadSeason(i, focusId) }
            settled = true
            showBody()
            episodes = eps
            val at = episodes.indexOfFirst { it.id == focusId }.coerceAtLeast(0)
            list.setCount(episodes.size, keepFocus = false)
            list.rebind()
            show(at)
            post {
                // Popped or covered meanwhile: no focus into a hidden view.
                if (!isShown) return@post
                val f = act.root.findFocus()
                // On first showing (or when the focus was in the old list, or not placed yet) the episode to continue takes it.
                if (focusId != null || f == null || f.parent === list || !f.isShown || unchosen()) list.focusCurrent(at)
            }
        }
    }

    private fun clearPanel() {
        meta.text = ""; title.text = ""; overview.text = ""
        picture.image = null
        play.visibility = INVISIBLE
    }

    /** The panel on the left shows episode [i] (focused, or the one to continue). */
    private fun show(i: Int) {
        val ep = episodes.getOrNull(i) ?: return clearPanel()
        meta.text = MediaText.episode(ep)
        title.text = ep.name
        overview.text = ep.overview.orEmpty()
        play.visibility = VISIBLE
        play.label = if (ep.progress in 0.01f..0.95f) t("action.resume") else t("action.watch_episode")
        resize(play, play.widthFor())
        picture.payload = ep
        picture.loadPicture(ep.image(ImageKind.BACKDROP, px(570f).toInt()), px(570f).toInt(), px(300f).toInt()) { picture.image = it }
    }

    private fun bindRow(c: ListRow, i: Int) {
        val ep = episodes.getOrNull(i)
        c.payload = ep
        ep ?: return
        val n = if (ep.episodeNumber > 0) ep.episodeNumber else i + 1
        c.title = (if (n < 10) "0$n" else "$n") + "  ·  " + ep.name
        c.value = MediaText.runtime(ep.runtimeMinutes)
        c.loadPicture(ep.image(ImageKind.CARD, px(150f).toInt()), px(150f).toInt(), px(86f).toInt()) { c.image = it }
    }

    /** A new list row: OK plays its episode; Left goes to ▷ of the panel, Up from the first row to the chosen season. */
    private fun row(c: ListRow) {
        c.onClick = { (c.payload as? MediaItem)?.let { act.playMedia(it.id, c) } }
        keys(c) { code ->
            code == KeyEvent.KEYCODE_DPAD_LEFT && play.visibility == VISIBLE && play.requestFocus() ||
                code == KeyEvent.KEYCODE_DPAD_UP && list.focusIndex == 0 && focusSeason()
        }
    }
}

/** An app as a card of the Apps section: its TV banner, else its icon and name on the calm surface. */
@SuppressLint("ViewConstructor")
class AppCard(ctx: android.content.Context, th: Theme) : FocusItem(ctx, th) {
    var entry: AppEntry? = null
        set(v) { if (v === field) return; field = v; art = null; contentDescription = v?.label; invalidate(); v?.let { askArt(it) } }
    private val surface = fillPaint(th.surface)
    private val label = Fitted(textPaint(th.body, th.ink, 600, android.graphics.Paint.Align.CENTER))
    private val clip = android.graphics.Path()
    /** The app's picture at the card's size ([Apps.art]: decoded when the card is bound, cached in a small LRU). */
    private var art: ch.pburkhalter.navitv.data.AppArt? = null
    private val artPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
    private val iconRect = android.graphics.RectF()

    override fun sized() { clip.reset(); clip.addRoundRect(box, radius, radius, android.graphics.Path.Direction.CW); entry?.let { askArt(it) } }

    private fun askArt(e: AppEntry) {
        if (box.width() <= 0f) return
        Apps.art(context, e, box.width().toInt(), box.height().toInt(), (box.height() * 0.42f).toInt()) { a -> if (entry === e) { art = a; invalidate() } }
    }

    override fun drawUnder(canvas: android.graphics.Canvas, r: android.graphics.RectF) {
        val a = art ?: return
        if (a.banner) {
            canvas.save()
            canvas.clipPath(clip)
            canvas.drawBitmap(a.bitmap, null, r, artPaint)
            canvas.restore()
        }
    }

    override fun drawOver(canvas: android.graphics.Canvas, r: android.graphics.RectF, focused: Boolean) {
        val e = entry ?: return
        if (art?.banner == true) return
        canvas.drawRoundRect(r, radius, radius, surface)
        val s = r.height() * 0.42f
        art?.let { a ->
            iconRect.set(r.centerX() - s / 2, r.top + r.height() * 0.14f, r.centerX() + s / 2, r.top + r.height() * 0.14f + s)
            canvas.drawBitmap(a.bitmap, null, iconRect, artPaint)
        }
        canvas.drawText(label.of(e.label, r.width() - th.px(24f)), r.centerX(), r.bottom - r.height() * 0.16f, label.paint)
    }
}

/**
 * A row of media cards on [page] (render.py library: five 16:10 cards from y 735, more scroll sideways): a
 * [RecyclingRow] over [items], each card with its title, progress and picture.
 */
internal fun mediaRow(page: StackPage, layer: FixedLayer, items: () -> List<MediaItem>, click: (MediaCard) -> Unit): RecyclingRow<MediaCard> {
    val th = page.host.th
    val m = th.margin
    val contentW = th.canvasW * th.scale - 2 * m
    val w = (contentW - 4 * th.cardGap) / 5
    val h = th.px(200f)
    val pad = rimPad(th)
    val row = RecyclingRow(page.context, w, h, th.cardGap, { MediaCard(page.context, th, row = true).also { c -> c.onClick = { click(c) } } }) { c, i ->
        val item = items().getOrNull(i)
        c.payload = item
        item ?: return@RecyclingRow
        c.title = item.seriesName ?: item.title
        c.progress = if (item.progress in 0.01f..0.95f) item.progress else -1f
        c.loadPicture(item.image(ImageKind.CARD, w.toInt()), w.toInt(), h.toInt()) { c.image = it }
    }
    layer.put(row, m - pad, th.px(735f) - pad, contentW + 2 * pad, h + 2 * pad)
    return row
}
