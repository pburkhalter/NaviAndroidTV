package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.Bg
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
import ch.pburkhalter.navitv.player.Player
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.Designs
import ch.pburkhalter.navitv.theme.ThemeArt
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
open class WatchScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "watch"
    private val library = LibraryPage(this)

    init {
        begin(library)
        // A section switched on or off while Ansehen shows (the API): the switch follows at once.
        Config.get(act).onChange(act) { if (act.current === this) library.syncSections() }
    }

    /** Built ahead: Für dich's data, and the series details' view (made now, so its first push makes no views). */
    override fun prepare() {
        library.load()
        buildAhead(SeriesPage::class.java) { SeriesPage(this) }
    }

    override fun onShow() {
        super.onShow()
        // The sections follow what is set up meanwhile (a library connected, live TV, `ui.navHide`).
        library.syncSections()
        library.refresh()
    }

    override fun showSection(section: String) {
        popToFirst()
        // A section that came since the page was last shown (Seerr signed in, live TV set up): the switch knows it first.
        library.syncSections()
        library.showSection(if (section == Nav.WATCH_DEFAULT || section == Nav.WATCH) null else section)
        if (act.current === this) { library.focusDefault(); act.refreshBackground() }
    }

    override fun home(section: String) = showSection(section)

    /** The API's view of Filme/Serien: their Alle overview (it opens in the look the config keeps for the library). */
    override fun showView(view: String): Boolean = view in LibraryView.Look.entries.map { it.id } && library.openAll()

    /** The API's item: a movie's details, a series' details (c1), an episode in its series' episodes, over the library. */
    override fun showItem(itemId: String): Boolean {
        MediaRepo.details(act, itemId) { d ->
            val item = d?.item ?: return@details
            popToFirst()
            openDetails(this, item)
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
    /** In a path the library is its section („Serien“), not Ansehen. */
    override val crumb: String? get() = Nav.get(section)?.title?.invoke()
    private val kind: MediaKind get() = if (section == "series") MediaKind.SERIES else MediaKind.MOVIE
    private val media: Boolean get() = section == "movies" || section == "series"

    private val backItem = back()
    private val head = heading("", "", subBase = 215f)
    private val switch = ArrayList<ChoicePill>()
    private val tabLabels = listOf(t("tab.for_you"), t("tab.all"), t("tab.genres"), t("tab.list"))
    private val tabGroup: TabGroup
    private val tabs: List<ChoicePill>
    /** Anfragen's tabs (H2, s2/s3): Entdecken · Meine Anfragen, where Filme/Serien have theirs. */
    private val rqTabs: TabGroup

    // Für dich (render.py "library"; owner 2026-11-29, drafts a1/a2, a5/a6, a7): the hero, its two actions, then the
    // rows in the order Einstellungen → Ansehen → Für dich keeps (those switched on and with titles): the one to continue
    // („Weiterschauen“, „Als Nächstes“), „Neu hinzugefügt“ with „Alle ansehen“, „Weil du … geschaut hast“, „Nochmals
    // ansehen“, 300 px apart from 642/670. The second row peeks in; with the focus in a lower row the layer scrolls so
    // that row and the two above it show from y 190, the title, switch and tabs go and the header names the place.
    private val forYou = object : ScrollLayer(context, px(SCROLL_CLIP), px(1080f), px(34f)) {
        override fun requestChildFocus(child: View?, focused: View?) {
            super.requestChildFocus(child, focused)
            follow(focused)
        }
    }
    private val heroTitle = forYou.text(textPaint(th.hero, th.ink, 700), m, px(347f), contentW * 0.65f)
    private val heroMeta = forYou.text(textPaint(th.bodyLarge, th.muted), m, px(391f), contentW)
    private val heroText = forYou.text(textPaint(th.bodyLarge, th.ink), m, px(427f), contentW * 0.56f, maxLines = 2)
    private val play = TextButton(context, th, "", primary = true, play = true)
    private val more = TextButton(context, th, "", primary = false)
    private val seeAll = ChoicePill(context, th, t("see_all") + "  ›", 0, inset = px(16f))
    /** Für dich's rows by id ([Config.FOR_YOU_ROWS]); [shown] those placed now, in order. */
    private val shelves = LinkedHashMap<String, Shelf>()
    private var shown: List<Shelf> = emptyList()
    /** Scrolled (a lower row has the focus): the place next to „‹ Zurück“ instead of the title, switch and tabs. */
    private val place = text(textPaint(th.body, th.muted), m + backItem.widthFor() - 2 * px(BackButton.INSET) + px(24f), px(80f), contentW * 0.5f)
    private var scrolled = false

    /** One of Für dich's rows: its title, its cards, its items and the second line of a card. */
    private inner class Shelf(val id: String, barRoom: Boolean, val options: () -> OptionsRow, val line: (MediaItem) -> String) {
        var items: List<MediaItem> = emptyList()
        var slot = -1
        /** The slot was placed among several rows (one row alone sits elsewhere). */
        var slotTwo = false
        val title = forYou.text(textPaint(th.section, th.ink, 700), m, px(ROW_TITLE), contentW * 0.7f)
        val row: RecyclingRow<MediaCard> = mediaRow(this@LibraryPage, forYou, { items }, y = ROW_CARDS, barRoom = barRoom, line = line, setup = { c ->
            c.onLongPress = { (c.payload as? MediaItem)?.let { showOptions(this@LibraryPage, c, it, options()) { load() } } }
            keys(c) { code -> code == KeyEvent.KEYCODE_DPAD_UP && up(this) || code == KeyEvent.KEYCODE_DPAD_DOWN && down(this) }
        }) { c -> (c.payload as? MediaItem)?.let { open(it) } }
    }
    private val loading = LoadingBlock(this, th)
    private val status = StatusBlock(this, th)
    private val appsBox = FixedLayer(context)
    private var appsGrid: CoverGrid<AppCard>? = null
    private var appsRequest = 0
    private var appsSelection = cfg.apps("watch")
    private val appsEmpty = appsBox.text(textPaint(th.body, th.muted), m, px(310f), contentW)
    private var apps: List<AppEntry> = emptyList()
    private var live: LiveSection? = null
    private var requests: RequestsSection? = null
    /** Between [onShown] and [onHidden]: only then the guide runs (a view built ahead asks nothing behind other apps). */
    private var showing = false

    private var hero: MediaItem? = null
    private var heroSeries: MediaItem? = null
    private var resume = false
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
        rqTabs = tabGroup(listOf(t("requests.tab.discover"), t("requests.tab.mine")))
        rqTabs.pills.forEachIndexed { i, p ->
            p.onClick = { requestTab(i) }
            keys(p) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && down() }
        }
        rqTabs.pills[0].chosen = true
        rqTabs.show(false)
        addView(forYou, FrameLayout.LayoutParams(-1, -1))
        forYou.item(play, m, px(490f), px(160f), th.buttonHeight)
        forYou.item(more, m + px(180f), px(490f), px(160f), th.buttonHeight)
        val sw = seeAll.let { textPaint(th.caption, th.ink).measureText(it.label) } + px(32f)
        forYou.item(seeAll, right + px(16f) - sw, px(ROW_TITLE) - px(27f), sw, px(40f))
        seeAll.onClick = { openTab(1) }
        keys(seeAll) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && shelves.getValue("new").row.focusCurrent() }
        // The rows (render.py: five cards a row); more than five scroll sideways. A long OK opens a card's options, the
        // row to continue with its own „Aus … entfernen“.
        shelves["continue"] = Shelf("continue", true, { if (section == "series") OptionsRow.NEXT_UP else OptionsRow.CONTINUE }) { continueLine(it) }
        shelves["new"] = Shelf("new", false, { OptionsRow.NONE }) { "" }
        shelves["because"] = Shelf("because", true, { OptionsRow.NONE }) { MediaText.likeLine(it) }
        shelves["again"] = Shelf("again", true, { OptionsRow.NONE }) { MediaText.watchedLine(it) }
        place.visibility = INVISIBLE
        play.onClick = { playHero() }
        more.onClick = { hero?.let { h -> if (h.kind == MediaKind.MOVIE) details(h) else episodes(heroSeries ?: h) } }
        // Explicit paths where the geometry would guess (the switch sits above "Details", the row's current card may be
        // any of five): the hero's actions Up → the chosen section, Down → the first row's current card.
        for (b in listOf(play, more)) keys(b) { code ->
            code == KeyEvent.KEYCODE_DPAD_UP && chosenPill()?.requestFocus() == true ||
                code == KeyEvent.KEYCODE_DPAD_DOWN && firstRow()?.focusCurrent() == true
        }
        addView(loading, FrameLayout.LayoutParams(-1, -1))
        addView(status, FrameLayout.LayoutParams(-1, -1))
        addView(appsBox, FrameLayout.LayoutParams(-1, -1))
        // Texts and visibility only; the data is asked when the page is prepared or shown.
        select(section, force = true, load = false)
        cfg.onChange(act) {
            if (showing && section == "apps" && cfg.apps("watch") != appsSelection) loadApps()
        }
    }

    override val art: String? get() = when (section) {
        "movies", "series" -> heroArt ?: th.pages[if (section == "series") "watch.series" else "watch"]
        else -> th.pages["watch"]
    }

    /** The section's cards (Für dich's first row, the apps): their current one is the first focus (design 01: focus_index 0). */
    override val content: Recycling? get() = when {
        status.visibility == VISIBLE -> null
        media -> firstRow().takeIf { forYou.visibility == VISIBLE }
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
            section == "requests" -> requests?.first() ?: chosenPill()
            else -> chosenPill() ?: backItem
        }
    }

    /** The shown section's pill of the switch. */
    private fun chosenPill(): View? = switch.firstOrNull { it.chosen } ?: switch.firstOrNull()

    /** Back from the content goes to the section switch (owner: „bis wir beim Chooser für Filme, Serien … sind“). */
    override fun chooser(): View? = chosenPill()

    /** Down from the header's tools: the chosen tab under them (Für dich), else (no tabs) the chosen section. */
    override fun headerDown(): View? = (tabs + rqTabs.pills).firstOrNull { it.chosen && it.visibility == VISIBLE } ?: chosenPill()

    /** Down from the section switch or a tab: ▷ of the hero, else the section's content. */
    private fun down(): Boolean = when {
        status.visibility == VISIBLE -> status.primary.requestFocus()
        media && forYou.visibility == VISIBLE -> play.visibility == VISIBLE && play.requestFocus() || firstRow()?.focusCurrent() == true
        section == "apps" -> appsGrid?.grid?.let { it.count > 0 && it.focusCurrent() } == true
        section == "live" -> live?.guide?.requestFocus() == true
        section == "requests" -> requests?.first()?.requestFocus() == true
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
            "live", "apps" -> ""
            else -> d?.subtitle?.invoke().orEmpty()
        }
        tabGroup.show(media)
        rqTabs.show(k == "requests")
        appsBox.visibility = if (k == "apps") VISIBLE else GONE
        live?.visibility = if (k == "live") VISIBLE else GONE
        if (k == "requests") requestsSection().let { r ->
            RequestsSection.nextTab.takeIf { it >= 0 }?.let { tab -> RequestsSection.nextTab = -1; r.show(tab) }
            rqTabs.pills.forEachIndexed { i, p -> p.chosen = i == r.tab }
            head.second.text = requestsSubtitle(r.tab)
            r.visibility = VISIBLE
        } else requests?.visibility = GONE
        if (changed) { hero = null; heroArt = null; shelves.values.forEach { it.items = emptyList() }; scroll(0) }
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
            "requests" -> requestsSection().load(force = requests?.tab == RequestsSection.MINE)
        }
        loadedAt = SystemClock.uptimeMillis()
        loadedChanges = MediaRepo.changes
    }

    /**
     * Shown again: the data is asked again when it is older than a minute (the cache answers younger ones) or something
     * was played meanwhile (progress, "Weiterschauen").
     */
    fun refresh() {
        if (section == "requests") return requests?.refresh() ?: Unit
        if (SystemClock.uptimeMillis() - loadedAt > 60_000 || media && hero == null || loadedChanges != MediaRepo.changes) load()
    }

    override fun onHidden() {
        showing = false
        live?.stop()
    }

    override fun onShown() {
        showing = true
        if (section == "live") liveSection().start()
        if (section == "apps" && cfg.apps("watch") != appsSelection) loadApps()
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
        val rows = rowsSetting()
        MediaRepo.forYou(act, kind, rows.filter { it.second }.map { it.first }.toSet()) { fy ->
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

    /** Für dich's rows of this section, in order and on or off (A7), for the library's account. */
    private fun rowsSetting(): List<Pair<String, Boolean>> =
        cfg.forYouRows(MediaRepo.account(act), if (section == "series") "series" else "movies")

    private fun bind(fy: MediaRepo.ForYou) {
        val focusIn = forYou.findFocus() != null
        tabGroup.show(!scrolled)
        hero = fy.hero
        heroSeries = fy.series
        resume = fy.resume
        shelves.getValue("continue").items = fy.continueRow
        shelves.getValue("new").items = fy.row
        shelves.getValue("because").items = fy.because?.items.orEmpty()
        shelves.getValue("again").items = fy.again
        val h = fy.hero
        val series = section == "series"
        head.second.text = if (h != null) "" else t(if (series) "series.subtitle" else "movies.subtitle")
        heroTitle.text = (fy.series ?: h)?.title.orEmpty()
        heroMeta.text = when {
            h == null -> ""
            h.kind == MediaKind.EPISODE -> MediaText.episode(h, minutes = false)
            fy.resume -> t("hero.resume", MediaText.runtime(h.remainingMinutes))
            series -> t("hero.new_series")
            else -> MediaText.movie(h, h.genres)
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
        shelves.getValue("continue").title.text = if (series) t("row.next_up") else t("row.continue_movies")
        shelves.getValue("new").title.text = t("row.new")
        shelves.getValue("because").title.text = fy.because?.let { t("row.because", it.source.title) }.orEmpty()
        shelves.getValue("again").title.text = t("row.again")
        placeRows()
        for (sh in shelves.values) { sh.row.setCount(sh.items.size); sh.row.rebind() }
        loading.visibility = GONE
        status.visibility = GONE
        forYou.visibility = VISIBLE
        val backdrop = (fy.series ?: h)?.image(ImageKind.BACKDROP, 1280)
        heroArt = if (th.id == Designs.FOCUS) ThemeArt.artOf(th, backdrop) else backdrop?.let { ThemeArt.LIBRARY_HERO + it }
        host.artChanged(this)
        // The view came up before its data (the focus on a stand-in, "Zurück" or nowhere): the first card takes it.
        if (!focusIn && isShown && unchosen()) firstRow()?.focusCurrent(0)
    }

    /** The row the hero's actions lead down to: the first one shown. */
    private fun firstRow(): RecyclingRow<MediaCard>? = shown.firstOrNull()?.row

    /**
     * The rows switched on and with titles, in their order, each in its slot (a1/a2: 642/670, 300 apart; one row alone
     * at render.py's 707/735); a row moves only when its slot changed. „Alle ansehen“ goes with „Neu hinzugefügt“.
     */
    private fun placeRows() {
        val on = rowsSetting().filter { it.second }.map { it.first }
        shown = on.mapNotNull { shelves[it] }.filter { it.items.isNotEmpty() }
        val pad = rimPad(th)
        for (sh in shelves.values) {
            val k = shown.indexOf(sh)
            val v = if (k < 0) GONE else VISIBLE
            if (sh.title.visibility != v) { sh.title.visibility = v; sh.row.visibility = v }
            if (k < 0 || k == sh.slot && shown.size > 1 == sh.slotTwo) continue
            sh.slot = k
            sh.slotTwo = shown.size > 1
            val (t, c) = slotY(k)
            forYou.moveY(sh.title, px(t) - sh.title.ascent)
            forYou.moveY(sh.row, px(c) - pad)
            if (sh.id == "new") forYou.move(seeAll, (seeAll.layoutParams as FrameLayout.LayoutParams).leftMargin + seeAll.pad.toFloat(), px(t) - px(27f))
        }
        seeAll.visibility = if (shelves.getValue("new") in shown) VISIBLE else GONE
        if (scrolled && forYou.findFocus() == null) scroll(0)
    }

    /** A slot's title baseline and cards' top (design px). */
    private fun slotY(k: Int): Pair<Float, Float> =
        if (shown.size <= 1) ROW_TITLE to ROW_CARDS else ROW1_TITLE + k * ROW_PITCH to ROW1_CARDS + k * ROW_PITCH

    /** Up from a row: the row above, else ▷ (else the chosen section). */
    private fun up(sh: Shelf): Boolean {
        val k = shown.indexOf(sh)
        if (k > 0) return shown[k - 1].row.focusCurrent()
        return play.visibility == VISIBLE && play.requestFocus() || chosenPill()?.requestFocus() == true
    }

    /** Down from a row: the row below (none: stay). */
    private fun down(sh: Shelf): Boolean {
        val k = shown.indexOf(sh)
        return k + 1 < shown.size && shown[k + 1].row.focusCurrent() || k + 1 >= shown.size
    }

    /**
     * The layer follows the focus (a5/a6): in the first row or above it rests at the top; in a lower row it scrolls so
     * that row and up to two above it show from y 190.
     */
    private fun follow(focused: View?) {
        val sh = shown.firstOrNull { focused?.parent === it.row || focused === seeAll && it.id == "new" }
        val k = sh?.let { shown.indexOf(it) } ?: 0
        if (k <= 0) return scroll(0)
        val first = maxOf(0, k - 2)
        scroll(px(slotY(first).first - SCROLLED_TITLE).toInt())
    }

    /** Scrolls the layer to [y]; scrolled, the title, the switch and the tabs give way to the place beside „‹ Zurück“. */
    private fun scroll(y: Int) {
        forYou.to(y, animate = y != forYou.scrollY && isShown)
        val now = y > 0
        if (now == scrolled) return
        scrolled = now
        place.text = if (now) "·   " + t("path", head.first.text, t("tab.for_you")) else ""
        val views = listOf(head.first, head.second) + switch + if (media) tabGroup.views else emptyList()
        for (v in views) v.visibility = if (now) INVISIBLE else VISIBLE
        place.visibility = if (now) VISIBLE else INVISIBLE
    }

    /** Back from a lower row (scrolled): up to the section switch first (owner 2026-11-25: „Zurück führt zuerst nach oben“). */
    override fun dismiss(): Boolean {
        if (section == "requests" && requests?.backToTop() == true) {
            chosenPill()?.requestFocus()
            return true
        }
        if (!scrolled) return false
        shown.forEach { it.row.toStart() }
        scroll(0)
        chosenPill()?.requestFocus()
        return true
    }

    /** The second line of a card to continue: „noch 42 Min.“ (a movie), „S2 · F4 · Die verlorene Stadt“ (an episode). */
    private fun continueLine(item: MediaItem): String = if (item.kind == MediaKind.EPISODE) MediaText.episodeLine(item) else MediaText.left(item)


    private fun playHero() {
        val h = hero ?: return
        if (h.kind != MediaKind.SERIES) { act.playMedia(h.id, play); return }
        // A series plays its next episode, unless the person left or the hero changed while it was asked.
        MediaRepo.nextUp(act, h.id) { ep -> if (isShown && hero === h) act.playMedia((ep ?: h).id, play) }
    }

    /** A card: a movie opens its details, a series its episodes, an episode plays. */
    private fun open(item: MediaItem) = openItem(host, item)

    private fun details(item: MediaItem) {
        if (host.openItem(item)) return
        host.push(host.page(DetailsPage::class.java) { DetailsPage(host) }.also { it.bind(item) })
    }

    private fun episodes(series: MediaItem) {
        if (host.openEpisodes(series)) return
        host.push(host.page(EpisodesPage::class.java) { EpisodesPage(host) }.also { it.bind(series) })
    }

    /** The Alle overview of Filme or Serien (the API's navigate with a view); false in the other sections. */
    fun openAll(): Boolean {
        if (!media) return false
        openTab(1)
        return true
    }

    /** Für dich stays here; Alle, Genres and Liste are views of their own. */
    private fun openTab(i: Int) {
        if (i == 0 || !media) return
        if (i == 2) { host.push(host.page(GenresPage::class.java) { GenresPage(host) }.also { it.show(kind) }); return }
        if (i == 1 && host.openAll(kind)) return
        val p = host.page(OverviewPage::class.java) { OverviewPage(host) }
        if (i == 1) p.showAll(kind) else p.showList(kind)
        host.push(p)
    }

    // ---- Apps -------------------------------------------------------------------------------------------------------

    private fun loadApps() {
        val grid = appsGrid?.grid ?: run {
            // App banners (16:9) five a row like the design's cards, rows 24 px apart.
            val g = CoverGrid(appsBox, th, px(350f), (contentW - 4 * th.cardGap) / 5 * 9 / 16, px(24f), { AppCard(context, th) }) { c, i ->
                val e = apps.getOrNull(i)
                c.entry = e
                c.onClick = { e?.let { act.launch(it.ref, c) } }
            }
            appsGrid = g
            g.grid
        }
        val request = ++appsRequest
        val selection = cfg.apps("watch")
        appsSelection = selection
        Bg.io.execute {
            val selected = selection.mapNotNull { Apps.resolve(act, it) }
            Bg.main.post {
                if (request == appsRequest) {
                    val focusInGrid = grid.hasFocus()
                    apps = selected
                    grid.setCount(selected.size)
                    grid.rebind()
                    appsEmpty.text = if (selected.isEmpty()) t("apps.none_selected") else ""
                    if (focusInGrid && selected.isEmpty() && section == "apps") chosenPill()?.requestFocus()
                }
            }
        }
    }

    // ---- Anfragen (H2) ------------------------------------------------------------------------------------------------

    private fun requestsSection(): RequestsSection = requests ?: RequestsSection(this).also {
        requests = it
        addView(it, FrameLayout.LayoutParams(-1, -1))
        it.visibility = if (section == "requests") VISIBLE else GONE
        it.onUp = { rqTabs.pills.firstOrNull { p -> p.chosen }?.requestFocus() == true }
    }

    /** Entdecken (0) or Meine Anfragen (1); Meine Anfragen is asked anew each time it opens. */
    private fun requestTab(i: Int) {
        val r = requestsSection()
        rqTabs.pills.forEachIndexed { j, p -> p.chosen = j == i }
        if (r.tab == i) return
        r.show(i)
        head.second.text = requestsSubtitle(i)
        r.load(force = i == RequestsSection.MINE)
    }

    private fun requestsSubtitle(tab: Int) =
        if (tab == RequestsSection.MINE) t("requests.mine.subtitle") else ""

    // ---- Live-TV ----------------------------------------------------------------------------------------------------

    private fun liveSection(): LiveSection = live ?: LiveSection(this).also {
        live = it
        putTvContent(it, px(250f))
        it.visibility = if (section == "live") VISIBLE else GONE
    }

    private companion object {
        /** a1/a2: the first row (title baseline, cards' top), the others [ROW_PITCH] apart. */
        const val ROW1_TITLE = 642f
        const val ROW1_CARDS = 670f
        const val ROW_PITCH = 300f
        /** One row alone (render.py's one row). */
        const val ROW_TITLE = 707f
        const val ROW_CARDS = 735f
        /** Scrolled (a5/a6): the first row shown has its title here. */
        const val SCROLLED_TITLE = 190f
        /** Scrolled, nothing draws above this line (under the header's „‹ Zurück“ and tools). */
        const val SCROLL_CLIP = 120f
    }
}

/** A card opens: a movie its details, a series its details (owner 2026-11-29, E1), an episode (or anything else) plays. */
internal fun openItem(host: StackHost, item: MediaItem) {
    if (item.kind == MediaKind.MOVIE && host.openItem(item)) return
    when (item.kind) {
        MediaKind.MOVIE -> host.push(host.page(DetailsPage::class.java) { DetailsPage(host) }.also { it.bind(item) })
        MediaKind.SERIES -> openSeries(host, item)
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
    cell = inkAlpha(th, 0x0C), cellFocus = th.veil, block = th.calm, blockRunning = th.calm,
    blockPast = inkAlpha(th, 0x18), blockFocus = th.focusFill, progress = th.ink, now = th.ink, tick = (th.ink and 0xFFFFFF) or 0x59000000,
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
 * A movie's details (11, 81 …; owner 2026-11-29, c2, e5, e6, e2): "Filmdetails", the title (in the library's case, like
 * 81 …), „2025 · ab 12 · 2 Std. 36 Min. · Drama · ★ 7.4“, the overview, the compact action bar (▷ Abspielen /
 * Weiterschauen / Erneut abspielen · Von vorne beginnen · Merken · Als gesehen markieren · ⌄ Mehr: Trailer), the pill
 * „Teil der Sammlung „…“ · Film 2 von 3 ›“ when it is part of one, then the rows Extras, Besetzung and Ähnliche Filme
 * (those it has), 300 px apart; in a lower row the page scrolls like Für dich. The focus starts on ▷.
 */
@SuppressLint("ViewConstructor")
class DetailsPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("details.title"), t("details.subtitle"), subBase = 215f)
    private val body: ScrollLayer = object : ScrollLayer(context, px(Shelves.CLIP), px(1080f), px(34f)) {
        override fun requestChildFocus(child: View?, focused: View?) {
            super.requestChildFocus(child, focused)
            shelves.follow(focused)
        }
    }
    private val shelves: Shelves = Shelves(body, th) { on -> scrolled(on) }
    private val heroTitle = body.text(textPaint(th.hero, th.ink, 700), m, px(347f), contentW)
    private val heroMeta = body.metaLine(th, m, px(391f), contentW, th.bodyLarge, th.muted)
    private val heroText = body.text(textPaint(th.bodyLarge, th.ink), m, px(443f), contentW)
    private val bar = ActionBar(body, th, m, px(490f))
    private val collectionPill = CollectionPill(context, th)
    private val place = text(textPaint(th.body, th.muted), m + backItem.widthFor() - 2 * px(BackButton.INSET) + px(24f), px(80f), contentW * 0.6f)
    private val seeAll = ChoicePill(context, th, t("see_all") + "  ›", 0, inset = px(16f))
    private val extrasRow: Shelves.Row
    private val castRow: Shelves.Row
    private val similarRow: Shelves.Row
    private val rows: List<Shelves.Row>
    private var similar: List<MediaItem> = emptyList()
    private var extras: List<MediaItem> = emptyList()
    private var people: List<ch.pburkhalter.navitv.core.Person> = emptyList()
    private var item: MediaItem? = null
    private var trailers: List<MediaItem> = emptyList()
    private var trailerUrls: List<String> = emptyList()
    private var collection: ch.pburkhalter.navitv.core.CollectionRef? = null
    private var genres: List<String> = emptyList()
    /** The request service's view of the film (H2: row 2's „+ Anfragen“, „⚠ Problem melden“), null without one. */
    private var rq: ch.pburkhalter.navitv.core.RequestDetails? = null
    private var req = 0
    private var itemArt: String? = null
    /** [MediaRepo.changes] when the details were asked (back from playback: "Weiterschauen" again). */
    private var askedChanges = 0

    init {
        addView(body, LayoutParams(-1, -1))
        place.visibility = INVISIBLE
        body.item(collectionPill, m, px(PILL_Y), px(400f), th.buttonHeight)
        collectionPill.visibility = GONE
        collectionPill.onClick = { collection?.let { c -> openCollection(host, c.id, c.name) } }
        keys(collectionPill) { code ->
            code == KeyEvent.KEYCODE_DPAD_UP && bar.focusLast() || code == KeyEvent.KEYCODE_DPAD_DOWN && firstRowFocus()
        }
        val sw = textPaint(th.caption, th.ink).measureText(seeAll.label) + px(32f)
        body.item(seeAll, right + px(16f) - sw, px(680f), sw, px(40f))
        seeAll.onClick = { host.push(host.page(OverviewPage::class.java) { OverviewPage(host) }.also { it.showAll(item?.kind ?: MediaKind.MOVIE) }) }
        val extrasCards = mediaRow(this, body, { extras }, line = { MediaText.runtime(it.runtimeMinutes) }, setup = { c ->
            c.playMark = true
            keys(c) { code -> rowKey(extrasRow, code) }
        }) { c -> (c.payload as? MediaItem)?.let { act.playMedia(it.id, c, 0L) } }
        extrasRow = Shelves.Row(body.text(textPaint(th.section, th.ink, 700), m, px(707f), contentW * 0.7f), extrasCards)
        val cast = castRow(this, body, { people }, 735f, setup = { c -> keys(c) { code -> rowKey(castRow, code) } },
            open = { p -> openPerson(host, p, item?.title.orEmpty()) }, all = { openCast(host, people, item?.title.orEmpty()) })
        castRow = Shelves.Row(body.text(textPaint(th.section, th.ink, 700), m, px(707f), contentW * 0.7f, text = t("cast.title")), cast,
            pitch = PersonCell.HEIGHT + 100f) // the portraits are taller than the cards (200 + 100)
        val similarCards = mediaRow(this, body, { similar }, barRoom = true, setup = { c ->
            c.onLongPress = { (c.payload as? MediaItem)?.let { showOptions(this, c, it) { reload() } } }
            keys(c) { code -> rowKey(similarRow, code) }
        }) { c -> (c.payload as? MediaItem)?.let { openItem(host, it) } }
        similarRow = Shelves.Row(body.text(textPaint(th.section, th.ink, 700), m, px(707f), contentW * 0.7f, text = t("details.similar")),
            similarCards, seeAll)
        rows = listOf(extrasRow, castRow, similarRow)
        keys(seeAll) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && similarCards.focusCurrent() }
        bar.down = { collectionPill.visibility == VISIBLE && collectionPill.requestFocus() || firstRowFocus() }
        bar.onOpen = { placeLower() }
    }

    override val art: String? get() = itemArt

    override fun defaultFocus(): View? = bar.first() ?: backItem

    /** Back from playback or a mark elsewhere: the details again (the resume point, "Weiterschauen", ✓). */
    override fun onShown() { item?.let { if (askedChanges != MediaRepo.changes) details(it) } }

    /** Back from a lower row goes up to the bar first. */
    override fun dismiss(): Boolean {
        if (!shelves.scrolled) return false
        shelves.top()
        bar.focus()
        return true
    }

    fun bind(it: MediaItem) {
        item = it
        heroTitle.text = it.title
        genres = emptyList()
        trailers = emptyList()
        trailerUrls = emptyList()
        collection = null
        rq = null
        heroText.text = it.overview.orEmpty()
        bar.reset()
        facts(it)
        similar = emptyList()
        extras = emptyList()
        people = emptyList()
        collectionPill.visibility = GONE
        shelves.place(rows, emptyList(), FIRST_ROW)
        rows.forEach { r -> (r.content as Recycling).let { if (it is RecyclingRow<*>) it.setCount(0, keepFocus = false) } }
        itemArt = ThemeArt.artOf(th, it.image(ImageKind.BACKDROP, 1280))
        details(it)
    }

    /** The details again after a change made here (a mark, „Merken“). */
    private fun reload() { item?.let { details(it) } }

    private fun details(it: MediaItem) {
        req++
        val r = req
        askedChanges = MediaRepo.changes
        MediaRepo.details(act, it.id) { d ->
            if (r != req || d == null) return@details
            item = d.item
            genres = d.genres
            trailers = d.trailers
            trailerUrls = d.trailerUrls
            d.item.overview?.takeIf { o -> o.isNotEmpty() }?.let { o -> heroText.text = o }
            facts(d.item)
            collection = d.collection
            d.collection?.let { c -> collectionPill.bind(t("collection.part_of", c.name, c.index, c.count)); body.resize(collectionPill, collectionPill.widthFor()) }
            collectionPill.visibility = if (d.collection != null) VISIBLE else GONE
            val same = similar.map { s -> s.id } == d.similar.map { s -> s.id }
            similar = d.similar
            extras = d.extras
            people = d.people
            extrasRow.title.text = t("details.extras", d.extras.size)
            (similarRow.content as RecyclingRow<*>).let { row -> row.setCount(similar.size, keepFocus = same); row.rebind() }
            (extrasRow.content as RecyclingRow<*>).let { row -> row.setCount(extras.size); row.rebind() }
            (castRow.content as RecyclingRow<*>).let { row -> row.setCount(castCount(people)); row.rebind() }
            placeLower()
            requestDetails(this, d.item) { rd -> if (r == req && rd != null) { rq = libraryView(rd); item?.let { i -> facts(i) } } }
        }
    }

    /**
     * The collection's pill and the rows under the bar: a row lower while „Mehr“ shows row 2 (like the series details,
     * c1-mehr), so row 2 never lies on the pill.
     */
    private fun placeLower() {
        val shift = if (bar.open) (th.buttonHeight + px(20f)) / px(1f) else 0f
        body.move(collectionPill, m, px(PILL_Y + shift))
        val first = (if (collectionPill.visibility == VISIBLE) FIRST_ROW + PILL_SHIFT else FIRST_ROW) + shift
        shelves.place(rows, rows.filter { (it.content as Recycling).count > 0 }, first)
    }

    /** The meta line and the bar for [movie]'s state (c2); „Mehr“: the trailer (its own, else one on the web, E4). */
    private fun facts(movie: MediaItem) {
        val line = MediaText.movieLine(movie, genres)
        val rated = movie.rating > 0f
        heroMeta.set(listOfNotNull(MetaPart.Text(if (rated && line.isNotEmpty()) "$line · " else line),
            if (rated) MetaPart.Icon(Glyphs.STAR, MediaText.rating(movie.rating), bold = true, fill = true) else null))
        val started = movie.progress in 0.01f..0.95f && !movie.played
        bar.set(listOf(
            ActionBar.Action(Glyphs.PLAY, t(when { movie.played -> "action.replay"; started -> "action.resume"; else -> "action.play" }), primary = true) {
                act.playMedia(movie.id, bar.first(), if (movie.played) 0L else Player.RESUME)
            },
            ActionBar.Action(Glyphs.START, t("action.from_start_long")) { act.playMedia(movie.id, bar.first(), 0L) },
            ActionBar.Action(Glyphs.BOOKMARK, t(if (movie.favorite) "action.unsave" else "action.save"), on = movie.favorite) { toggleFavorite(movie) },
            ActionBar.Action(Glyphs.TICK, t(if (movie.played) "action.mark_unplayed" else "action.mark_played"), on = movie.played) { togglePlayed(movie) },
        ), listOfNotNull(trailerAction(act, bar.first(), trailers, trailerUrls)) +
            requestActions(this, movie, rq, { findFocus() }, { reload() }))
    }

    private fun toggleFavorite(it: MediaItem) =
        MediaRepo.setFavorite(act, it.id, !it.favorite) { ok -> if (ok) reload() else act.say(t("action.failed"), 4) }

    private fun togglePlayed(it: MediaItem) =
        MediaRepo.setPlayed(act, it.id, !it.played) { ok -> if (ok) reload() else act.say(t("action.failed"), 4) }

    /** The first row's current card (Down from the bar or the collection's pill). */
    private fun firstRowFocus(): Boolean = (shelves.shown.firstOrNull()?.content as? Recycling)?.focusCurrent() == true

    /** Up and Down between the rows; Up from the first row to the collection's pill or the bar; „Alle ansehen“ when above. */
    private fun rowKey(r: Shelves.Row, code: Int): Boolean = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> {
            val focused = findFocus()
            val v = if (r === similarRow && focused != null) android.view.FocusFinder.getInstance().findNextFocus(this, focused, FOCUS_UP) else null
            if (v === seeAll) seeAll.requestFocus()
            else shelves.up(r) || collectionPill.visibility == VISIBLE && collectionPill.requestFocus() || bar.focusLast()
        }
        KeyEvent.KEYCODE_DPAD_DOWN -> shelves.down(r)
        else -> false
    }

    /** Scrolled: the head gives way to the title beside „‹ Zurück“. */
    private fun scrolled(on: Boolean) {
        place.text = if (on) "·   " + t("path", t("details.title"), item?.title.orEmpty()) else ""
        head.first.visibility = if (on) INVISIBLE else VISIBLE
        head.second.visibility = head.first.visibility
        place.visibility = if (on) VISIBLE else INVISIBLE
    }

    private companion object {
        /** The rows' first title (render.py 707); 30 lower under the collection's pill (e5). */
        const val FIRST_ROW = 707f
        const val PILL_SHIFT = 30f
        /** The collection's pill (e5), under row 1 of the bar. */
        const val PILL_Y = 590f
    }
}

/**
 * The trailer action of a details bar's row 2 (E4): the library's own trailer plays in Navi's player; a trailer on the
 * web goes to the box's app for it (YouTube's, through a view intent); none: no action.
 */
internal fun trailerAction(act: ch.pburkhalter.navitv.host.PageActivity, from: View?, local: List<MediaItem>, web: List<String>): ActionBar.Action? {
    local.firstOrNull()?.let { tr -> return ActionBar.Action(Glyphs.TRAILER, t("action.trailer")) { act.playMedia(tr.id, from, 0L) } }
    val url = web.firstOrNull() ?: return null
    return ActionBar.Action(Glyphs.TRAILER, t("action.trailer")) {
        act.startIntent(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK), from)
    }
}

/**
 * A series' seasons and episodes (12, 58, 59; owner 2026-11-29, draft b): season pills with their unwatched episodes
 * („Staffel 2  2 ungesehen“, a watched one ✓; more scroll sideways; a long OK marks the whole season after a question);
 * left the focused episode (picture with its bar, „Staffel 2 · Folge 4 · noch 12 Min.“, title, overview, ▷ and „✓
 * Gesehen“ for that episode), right the episode list (a [RecyclingGrid] of one column) with ✓ on watched thumbnails and
 * the bar and „noch 12 Min.“ on a started one. The focus starts on the episode to continue (or the one asked for).
 */
@SuppressLint("ViewConstructor")
class EpisodesPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading("", t("episodes.subtitle"))
    /** The season pills (render.py: 52 high at y 250, 20 apart; b: as wide as their texts); more than fit scroll sideways. */
    private val seasonRow: PillRow<SeasonPill>
    private val picture = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = th.coverRadius }
    private val meta = text(textPaint(th.body, th.muted), m, px(690f), px(570f))
    private val title = text(textPaint(th.displaySmall, th.ink, 700), m, px(742f), px(570f))
    private val overview = text(textPaint(th.body, th.ink), m, px(790f), px(570f), maxLines = 2)
    private val play = TextButton(context, th, "", primary = true, play = true)
    /** b (owner): the shown episode's watched state, short and beside ▷ („✓ Gesehen“ / „Ungesehen“). */
    private val seen = TextButton(context, th, "", primary = false, glyph = Glyphs.TICK)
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
        seasonRow = PillRow(context, px(52f), px(20f), {
            SeasonPill(context, th).also { p ->
                p.onClick = { (p.payload as? Int)?.let { i -> loadSeason(i, null) } }
                p.onLongPress = { (p.payload as? Int)?.let { i -> seasons.getOrNull(i)?.let { s -> confirmSeason(this, p, s, seriesName()) { refresh() } } } }
                keys(p) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && (list.focusCurrent() || play.requestFocus()) }
            }
        }, { p, i ->
            p.payload = i
            seasons.getOrNull(i)?.let { p.bind(it) }
            p.chosen = i == season
        }) { it.widthFor() }
        put(seasonRow, m - rp, px(250f) - rp, contentW + 2 * rp, px(52f) + 2 * rp)
        item(picture, m, px(335f), px(570f), px(300f))
        item(play, m, px(865f), px(200f), th.buttonHeight)
        item(seen, m + px(220f), px(865f), px(200f), th.buttonHeight)
        val pad = rimPad(th)
        val w = right - listX
        list = RecyclingGrid(context, 1, w, px(94f), 0f, px(112f), {
            ListRow(context, th, th.calm, th.body, px(150f), valueRight = true).also { row(it) }
        }) { c, i -> bindRow(c, i) }
        put(list, listX - pad, px(335f) - pad, w + 2 * pad, rowsHeight(th, px(335f), px(94f), px(112f)))
        list.onFocusIndex = { i -> show(i) }
        play.onClick = { episodes.getOrNull(list.focusIndex)?.let { act.playMedia(it.id, play) } }
        seen.onClick = { episodes.getOrNull(list.focusIndex)?.let { toggleSeen(it) } }
        // Explicit paths where the geometry would guess: the list's Up → the chosen season, Left → ▷; ▷'s and „Gesehen“'s
        // Right → the list (from ▷ first to „Gesehen“).
        keys(play) { code -> code == KeyEvent.KEYCODE_DPAD_UP && focusSeason() }
        keys(seen) { code -> code == KeyEvent.KEYCODE_DPAD_RIGHT && list.focusCurrent() || code == KeyEvent.KEYCODE_DPAD_UP && focusSeason() }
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

    /** Back from playback or a mark elsewhere: the seasons and episodes again (progress, ✓), the focus where it was. */
    override fun onShown() { if (series != null && askedChanges != MediaRepo.changes) refresh() }

    private fun seriesName(): String = series?.let { it.seriesName ?: it.title }.orEmpty()

    /**
     * [s]: a series, or an episode of it; [focus]: the episode to show first, else the season [seasonNumber] (its first
     * episode not watched), else the episode to continue.
     */
    fun bind(s: MediaItem, focus: MediaItem? = null, seasonNumber: Int? = null) {
        series = s
        head.first.text = s.seriesName ?: s.title
        seriesArt = ThemeArt.artOf(th, s.image(ImageKind.BACKDROP, 1280))
        episodes = emptyList()
        list.setCount(0, keepFocus = false)
        clearPanel()
        showBody()
        settled = false
        load(focus?.id, focus?.seasonNumber ?: seasonNumber)
    }

    /** The counts and marks again after a change (a mark here or elsewhere), the same season and episode in focus. */
    private fun refresh() {
        val shown = episodes.getOrNull(list.focusIndex)
        load(shown?.id, seasons.getOrNull(season)?.number, keepFocus = true)
    }

    /** The seasons, then [episodeId]'s season ([seasonNumber]) or the next episode's, then its episodes. */
    private fun load(episodeId: String?, seasonNumber: Int?, keepFocus: Boolean = false) {
        val s = series ?: return
        req++
        val r = req
        askedChanges = MediaRepo.changes
        val sid = s.seriesId ?: s.id
        loadingLater(r)
        MediaRepo.seasons(act, sid) { list0 ->
            if (r != req) return@seasons
            if (list0 == null) return@seasons failed { load(episodeId, seasonNumber, keepFocus) }
            seasons = list0
            seasonRow.setCount(seasons.size, keepFocus = false)
            if (episodeId != null || seasonNumber != null) {
                val i = seasons.indexOfFirst { it.number == seasonNumber }.coerceAtLeast(0)
                return@seasons loadSeason(i, episodeId, keepFocus)
            }
            MediaRepo.nextUp(act, sid) { next ->
                if (r != req) return@nextUp
                val i = seasons.indexOfFirst { it.number == next?.seasonNumber }.coerceAtLeast(0)
                loadSeason(i, next?.id)
            }
        }
    }

    private fun loadSeason(i: Int, focusId: String?, keepFocus: Boolean = false) {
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
            val at = episodes.indexOfFirst { it.id == focusId }.takeIf { it >= 0 } ?: episodes.indexOfFirst { !it.played }.coerceAtLeast(0)
            list.setCount(episodes.size, keepFocus = false)
            list.rebind()
            show(at)
            post {
                // Popped or covered meanwhile: no focus into a hidden view.
                if (!isShown) return@post
                val f = act.root.findFocus()
                // A mark from the panel or a season: the focus stays where it is, the list on the same episode.
                if (keepFocus && f != null && f.parent !== list && f.isShown) { list.moveTo(at); return@post }
                // On first showing (or when the focus was in the old list, or not placed yet) the episode to continue takes it.
                if (focusId != null || f == null || f.parent === list || !f.isShown || unchosen()) list.focusCurrent(at) else list.moveTo(at)
            }
        }
    }

    private fun clearPanel() {
        meta.text = ""; title.text = ""; overview.text = ""
        picture.image = null
        picture.progress = -1f
        play.visibility = INVISIBLE
        seen.visibility = INVISIBLE
    }

    /** The panel on the left shows episode [i] (focused, or the one to continue). */
    private fun show(i: Int) {
        val ep = episodes.getOrNull(i) ?: return clearPanel()
        val started = ep.progress in 0.01f..0.95f && !ep.played
        meta.text = if (started) MediaText.join(MediaText.episode(ep, minutes = false), MediaText.left(ep)) else MediaText.episode(ep)
        title.text = ep.name
        overview.text = ep.overview.orEmpty()
        play.visibility = VISIBLE
        play.label = if (started) t("action.resume") else t("action.watch_episode")
        val pw = play.widthFor()
        resize(play, pw)
        seen.visibility = VISIBLE
        seen.glyph = if (ep.played) Glyphs.RING else Glyphs.TICK
        seen.label = t(if (ep.played) "action.unplayed" else "action.played")
        resize(seen, seen.widthFor())
        move(seen, m + pw + px(20f), px(865f))
        picture.payload = ep
        picture.progress = if (started) ep.progress else -1f
        picture.loadPicture(ep.image(ImageKind.BACKDROP, px(570f).toInt()), px(570f).toInt(), px(300f).toInt()) { picture.image = it }
    }

    private fun bindRow(c: ListRow, i: Int) {
        val ep = episodes.getOrNull(i)
        c.payload = ep
        ep ?: return
        val n = if (ep.episodeNumber > 0) ep.episodeNumber else i + 1
        val started = ep.progress in 0.01f..0.95f && !ep.played
        c.title = (if (n < 10) "0$n" else "$n") + "  ·  " + ep.name
        c.value = if (started) MediaText.left(ep) else MediaText.runtime(ep.runtimeMinutes)
        c.strong = started
        c.watched = ep.played
        c.progress = if (started) ep.progress else -1f
        c.loadPicture(ep.image(ImageKind.CARD, px(150f).toInt()), px(150f).toInt(), px(86f).toInt()) { c.image = it }
    }

    /** A new list row: OK plays its episode, a long OK its options; Left goes to ▷, Up from the first row to the season. */
    private fun row(c: ListRow) {
        c.onClick = { (c.payload as? MediaItem)?.let { act.playMedia(it.id, c) } }
        c.onLongPress = { (c.payload as? MediaItem)?.let { showOptions(this, c, it) { refresh() } } }
        keys(c) { code ->
            code == KeyEvent.KEYCODE_DPAD_LEFT && seen.visibility == VISIBLE && seen.requestFocus() ||
                code == KeyEvent.KEYCODE_DPAD_UP && list.focusIndex == 0 && focusSeason()
        }
    }

    /** „✓ Gesehen“: the shown episode watched (or not), the counts and marks follow. */
    private fun toggleSeen(ep: MediaItem) =
        MediaRepo.setPlayed(act, ep.id, !ep.played) { ok -> if (ok) refresh() else act.say(t("action.failed"), 4) }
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
 * [RecyclingRow] over [items], each card with its title, [line] under it, the progress of a started title, the ✓ of a
 * watched one and its picture. [barRoom]: the row's texts stay clear of the bars (a1/a2); [setup] a new card (its long OK,
 * explicit paths).
 */
internal fun mediaRow(
    page: StackPage, layer: FixedLayer, items: () -> List<MediaItem>, y: Float = 735f, barRoom: Boolean = false,
    line: (MediaItem) -> String = { "" }, name: ((MediaItem) -> String)? = null, setup: (MediaCard) -> Unit = {},
    click: (MediaCard) -> Unit,
): RecyclingRow<MediaCard> {
    val th = page.host.th
    val m = th.margin
    val contentW = th.canvasW * th.scale - 2 * m
    val w = (contentW - 4 * th.cardGap) / 5
    val h = th.px(200f)
    val pad = rimPad(th)
    val row = RecyclingRow(page.context, w, h, th.cardGap, {
        MediaCard(page.context, th, row = true).also { c -> c.barRoom = barRoom; c.onClick = { click(c) }; setup(c) }
    }) { c, i ->
        val item = items().getOrNull(i)
        c.payload = item
        item ?: return@RecyclingRow
        c.title = name?.invoke(item) ?: item.seriesName ?: item.title
        c.subtitle = line(item)
        c.progress = if (item.progress in 0.01f..0.95f && !item.played && item.kind != MediaKind.SERIES) item.progress else -1f
        c.watched = item.played
        c.loadPicture(item.image(ImageKind.CARD, w.toInt()), w.toInt(), h.toInt()) { c.image = it }
    }
    layer.put(row, m - pad, th.px(y) - pad, contentW + 2 * pad, h + 2 * pad)
    return row
}
