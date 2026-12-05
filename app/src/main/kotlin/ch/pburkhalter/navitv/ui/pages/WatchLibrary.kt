package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.ScrollLayer
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/** The library: section switch, tabs, and the chosen section's content (Für dich, Live-TV guide, Anfragen). */
@SuppressLint("ViewConstructor")
class LibraryPage(host: StackHost) : StackPage(host) {
    private val cfg = Config.get(act)
    /** The sections in the design's order that exist now ([available]); the switch is rebuilt when they change. */
    private var sections: List<String> = available()
    var section: String = sections.firstOrNull() ?: "movies"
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
    private val forYou = object : ScrollLayer(context, px(SCROLL_CLIP), px(1080f)) {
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
        // Texts and visibility only; the data is asked when the page is prepared or shown.
        select(section, force = true, load = false)
    }

    override val art: String? get() = when (section) {
        "movies", "series" -> heroArt ?: th.pages[if (section == "series") "watch.series" else "watch"]
        else -> th.pages["watch"]
    }

    /** The section's cards (Für dich's first row): their current one is the first focus (design 01: focus_index 0). */
    override val content: Recycling? get() = when {
        status.visibility == VISIBLE -> null
        media -> firstRow().takeIf { forYou.visibility == VISIBLE }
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
        if (section !in sections) select(sections.firstOrNull() ?: "movies", force = true)
        if (focused && isShown) (switch.firstOrNull { it.chosen } ?: switch.firstOrNull())?.requestFocus()
    }

    /** Shows [s] (a section key; null = the first one, the Für dich of Filme). */
    fun showSection(s: String?) {
        val k = s?.takeIf { it in sections } ?: sections.firstOrNull() ?: "movies"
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
            "live" -> ""
            else -> d?.subtitle?.invoke().orEmpty()
        }
        tabGroup.show(media)
        rqTabs.show(k == "requests")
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

    override fun libraryChanged() = refresh()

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
        // A design of colour fields shows the hero's picture as the page's field; else the library hero's photo.
        heroArt = if (th.fieldBackground) ThemeArt.artOf(th, backdrop) else backdrop?.let { ThemeArt.LIBRARY_HERO + it }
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
