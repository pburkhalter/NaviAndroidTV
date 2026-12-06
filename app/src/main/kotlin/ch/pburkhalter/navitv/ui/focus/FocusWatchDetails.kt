package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.Availability
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaDetails
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.Person
import ch.pburkhalter.navitv.core.PersonKind
import ch.pburkhalter.navitv.core.RequestDetails
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.player.Player
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.FRound
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.MetaLine
import ch.pburkhalter.navitv.ui.kit.MetaPart
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.kit.wrap
import ch.pburkhalter.navitv.ui.pages.MediaText
import ch.pburkhalter.navitv.ui.pages.OptionsSheet
import ch.pburkhalter.navitv.ui.pages.PersonCell
import ch.pburkhalter.navitv.ui.pages.PosterCard
import ch.pburkhalter.navitv.ui.pages.SheetEntry
import ch.pburkhalter.navitv.ui.pages.bindPerson
import ch.pburkhalter.navitv.ui.pages.kindWord
import ch.pburkhalter.navitv.ui.pages.libraryView
import ch.pburkhalter.navitv.ui.pages.openDetails
import ch.pburkhalter.navitv.ui.pages.openPerson
import ch.pburkhalter.navitv.ui.pages.requestActions
import ch.pburkhalter.navitv.ui.pages.requestDetails
import ch.pburkhalter.navitv.ui.pages.trailerAction
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * A movie's or a series' details in Fokus, variant E (owner 2026-12-06: „Variante E mit der Übersicht E1c; Folgen und
 * Staffeln sind ein Reiter, umschaltbar über das Ansichts-Icon“; mockups and rules in `details-e`, docs/designs.md →
 * Fokus → Details). Under the header a row of text tabs like Filme's genres ([TabStrip]): a series Übersicht · Folgen ·
 * Besetzung · Ähnliche · Extras, a film the same without Folgen; a tab without content is left out, Folgen and Extras
 * carry their count.
 *
 * - **Übersicht** (E1c): the poster at the left, the title, one line of facts (★ in it), the overview, „Regie / Idee …
 *   · Mit …“ and the buttons: ▷ with what it plays („Weiter · S2 F4 · noch 18 Min.“, „Weiter bei 1:12 · noch 40 Min.“),
 *   a film's round ✓ (watched or not without a question; the toast offers „Rückgängig“), ☆, ⋯ (a series: Von vorne
 *   S1 F1, Zufällige Folge, the series watched or not, the request service's Problem melden; a film: Von vorne, the
 *   trailer, Problem melden).
 * - **Folgen** ([FolgenTab]): Liste, Bilder or Staffeln, chosen in the header's view tool, which shows on this tab only.
 * - **Besetzung**: the cast as a grid of portraits (OK: the person's page); **Ähnliche**: posters (OK: their details,
 *   Back comes back to this tab); **Extras**: the library's trailers and extras as 16:9 stills (OK plays).
 *
 * Keys: Up from the content's first row → the chosen tab; Left/Right on the row change the tab, its content shows at
 * once; Down → into the content (on Folgen: the next episode); Back in the content → the row, Back on the row leaves the
 * page. OK plays, a long OK opens the options. The colour field is the title's backdrop (on Folgen the focused
 * episode's, a moment after the focus rests). Data only through [MediaRepo].
 */
@SuppressLint("ViewConstructor")
internal class FocusDetailsPage(host: StackHost) : StackPage(host) {
    enum class Tab { OVERVIEW, EPISODES, CAST, SIMILAR, EXTRAS }

    private var item: MediaItem? = null
    private var details: MediaDetails? = null
    private var next: MediaItem? = null
    /** The library answered which episode is next ([next], null: none). */
    private var nextKnown = false
    /** ▷ was pressed before that answer: it plays when it comes ([start]). */
    private var startWaiting = false
    private var req = 0
    /** [MediaRepo.changes] when the details were asked (back from playback: the resume point, the next episode, ✓). */
    private var askedChanges = -1
    private var request: RequestDetails? = null

    private val strip = TabStrip(context, th, m, right)
    private var tabs: List<Tab> = listOf(Tab.OVERVIEW)
    private var chosen = Tab.OVERVIEW
    private val bodies = HashMap<Tab, View>()
    /** Presses of Right past the last tab while the details were on their way ([buildTabs] walks them then). */
    private var tabSteps = 0
    private var downAfterSteps = false

    // ---- Übersicht (E1c) ----
    private val overview = FixedLayer(context)
    private val poster = overview.item(MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = px(10f) },
        m, px(POSTER_Y), px(POSTER_W), px(POSTER_H))
    private val title = overview.text(textPaint(px(84f), th.ink, 700), px(HERO_X), px(370f), px(HERO_W))
    private val meta = MetaLine(context, th, px(22f), th.muted)
    private val desc = overview.text(textPaint(px(23f), th.ink, 300).apply { alpha = 0xD8 }, px(HERO_X), px(DESC_TOP), px(HERO_W - 40f), maxLines = 3)
    private val credits = CreditLine(context, th)
    private val play = FButton(context, th, t("action.play"), R.drawable.ic_play_fill)
    private val seen = FRound(context, th, R.drawable.ic_check, t("action.mark_played"))
    private val star = FRound(context, th, R.drawable.ic_home_star_outline, t("action.save"))
    private val more = FRound(context, th, R.drawable.ic_more_horiz, t("focus.more"))

    // ---- Folgen, Besetzung, Ähnliche, Extras ----
    private val folgen = FolgenTab(this)
    private var people: List<Person> = emptyList()
    private var similar: List<MediaItem> = emptyList()
    private var extras: List<MediaItem> = emptyList()
    private val cast: RecyclingGrid<PersonCell>
    private val similarGrid: RecyclingGrid<PosterCard>
    private val extrasGrid: RecyclingGrid<StillCell>

    private val toast = FocusToast(context, th)
    /** The colour field of the focused episode on Folgen (null: the title's). */
    private var episodeArt: String? = null
    private var titleArt: String? = null
    private var pendingArt: MediaItem? = null
    private val settleArt = Runnable { pendingArt?.let { setEpisodeArt(it) } }

    override val crumb: String? get() = item?.title
    override val art: String? get() = if (chosen == Tab.EPISODES) episodeArt ?: titleArt else titleArt
    override val looks: (() -> Unit)? get() = if (chosen == Tab.EPISODES && folgen.loaded) openLooks else null
    private val openLooks: () -> Unit = { folgen.openLooks() }

    init {
        overview.put(meta, px(HERO_X), px(META_Y), px(HERO_W), meta.lineHeight.toFloat())
        overview.put(credits, px(HERO_X), px(600f), px(HERO_W), px(30f))
        for (b in listOf(play, seen, star, more)) overview.item(b, px(HERO_X), px(BUTTONS_Y), px(BTN), px(BTN))
        play.onClick = { item?.let { start(it) } }
        seen.onClick = { toggleSeen() }
        star.onClick = { toggleSaved() }
        more.onClick = { openMore() }
        for (b in listOf(play, seen, star, more)) keys(b) { code ->
            when (code) {
                // Down: the toast's „Rückgängig“ while it shows, else nothing lies below.
                KeyEvent.KEYCODE_DPAD_DOWN -> { if (toast.showing) toast.action.requestFocus(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> b === play
                KeyEvent.KEYCODE_DPAD_RIGHT -> b === more
                else -> false
            }
        }
        put(overview, 0f, 0f, px(1920f), px(1080f))
        bodies[Tab.OVERVIEW] = overview
        put(folgen, 0f, 0f, px(1920f), px(1080f))
        bodies[Tab.EPISODES] = folgen

        val pad = rimPad(th).toFloat()
        val pw = (contentW - (CAST_COLUMNS - 1) * px(CAST_GAP)) / CAST_COLUMNS
        cast = RecyclingGrid(context, CAST_COLUMNS, pw, px(PersonCell.HEIGHT), px(CAST_GAP), px(CAST_PITCH), {
            PersonCell(context, th).also { c -> c.onClick = { (c.payload as? Person)?.let { p -> openPerson(host, p, item?.title.orEmpty()) } } }
        }) { c, i -> bindPerson(c, people, i, px(PersonCell.RADIUS * 2).toInt(), cut = false) }
        put(cast, m - pad, px(CAST_TOP) - pad, contentW + 2 * pad, px(CONTENT_BOTTOM - CAST_TOP) + pad)
        bodies[Tab.CAST] = cast

        val sw = px(SIMILAR_W)
        val sgap = (contentW - SIMILAR_COLUMNS * sw) / (SIMILAR_COLUMNS - 1)
        similarGrid = RecyclingGrid(context, SIMILAR_COLUMNS, sw, px(SIMILAR_H), sgap, px(SIMILAR_PITCH), {
            PosterCard(context, th, compact = false).also { c ->
                c.onClick = { (c.payload as? MediaItem)?.let { openDetails(host, it) } }
                c.onLongPress = { (c.payload as? MediaItem)?.let { ch.pburkhalter.navitv.ui.pages.showOptions(this, c, it) {} } }
            }
        }) { c, i ->
            val it = similar.getOrNull(i)
            c.payload = it
            c.bind(it, System.currentTimeMillis())
            c.loadPicture(it?.image(ImageKind.POSTER, sw.toInt()), sw.toInt(), (sw * 1.5f).toInt()) { b -> c.image = b }
        }
        put(similarGrid, m - pad, px(LIST_TOP) - pad, contentW + 2 * pad, px(CONTENT_BOTTOM - LIST_TOP) + pad)
        bodies[Tab.SIMILAR] = similarGrid

        val ew = (contentW - (EXTRAS_COLUMNS - 1) * px(EXTRAS_GAP)) / EXTRAS_COLUMNS
        extrasGrid = RecyclingGrid(context, EXTRAS_COLUMNS, ew, ew * 9 / 16 + px(80f), px(EXTRAS_GAP), ew * 9 / 16 + px(120f), {
            StillCell(context, th, ew, ew * 9 / 16).also { c -> c.onClick = { (c.payload as? MediaItem)?.let { act.playMedia(it.id, c, 0L) } } }
        }) { c, i -> c.bindExtra(extras.getOrNull(i)) }
        put(extrasGrid, m - pad, px(LIST_TOP) - pad, contentW + 2 * pad, px(CONTENT_BOTTOM - LIST_TOP) + pad)
        bodies[Tab.EXTRAS] = extrasGrid

        put(strip, 0f, px(STRIP_Y) - strip.pad, px(1920f), px(TabStrip.TAB_H) + 2 * strip.pad)
        strip.chooseOnFocus = true
        strip.onChoose = { i -> tabs.getOrNull(i)?.let { choose(it) } }
        // Down after such presses goes into the tab they lead to, once it is there.
        strip.onDown = { if (tabSteps > 0) { downAfterSteps = true; true } else contentFocus() }
        // Right past the last tab before the details came (only Übersicht · Folgen so far): kept for the tabs to come.
        strip.onPastEnd = { if (details == null && !downAfterSteps) tabSteps++ }
        put(toast, 0f, px(TOAST_Y), px(1920f), px(FocusToast.HEIGHT))
        toast.onLeave = { (if (seen.visibility == VISIBLE) seen else play).requestFocus() }
        choose(Tab.OVERVIEW)
    }

    override fun defaultFocus(): View? = when (chosen) {
        Tab.OVERVIEW -> play
        Tab.EPISODES -> folgen.defaultFocus() ?: strip.current()
        else -> (content as? RecyclingGrid<*>)?.let { it.cellFor(it.focusIndex) } ?: strip.current()
    }

    override val content: Recycling?
        get() = when (chosen) {
            Tab.OVERVIEW -> null
            Tab.EPISODES -> folgen.content
            Tab.CAST -> cast
            Tab.SIMILAR -> similarGrid
            Tab.EXTRAS -> extrasGrid
        }

    override fun headerDown(): View? = strip.current()

    /** Down from the tabs: into the chosen tab's content (on Folgen: the episode to continue). */
    private fun contentFocus(): Boolean = when (chosen) {
        Tab.OVERVIEW -> play.requestFocus()
        Tab.EPISODES -> folgen.focusDefault()
        else -> content?.focusCurrent() == true
    }

    /** The chosen tab takes the focus (a Folgen look's head Up from its first season). */
    fun focusStrip(): Boolean = strip.current()?.requestFocus() == true

    /**
     * Up out of the content lands on the chosen tab, never on the tab or the header's part that happens to lie above;
     * inside the content Up stays the content's.
     */
    override fun focusSearch(focused: View?, direction: Int): View? {
        val v = super.focusSearch(focused, direction)
        // Up from the tabs goes to the header, never into content scrolled up under them (Bilder's seasons above).
        if (direction == FOCUS_UP && focused?.parent === strip) return if (v != null && inside(v)) FocusHeader.lastPart(act.root) ?: v else v
        if (direction != FOCUS_UP || focused == null || focused.parent === strip || !inside(focused)) return v
        if (v == null || v.parent === strip || !inside(v)) return strip.current() ?: v
        return v
    }

    private fun inside(v: View): Boolean {
        var p = v.parent
        while (p != null) { if (p === this) return true; p = p.parent }
        return false
    }

    override fun onShown() { item?.let { if (askedChanges != MediaRepo.changes) refresh(it) } }
    override fun libraryChanged() = onShown()

    /**
     * Shows [it] on [tab] ([focus]: the episode Folgen starts on, an episode opened from elsewhere); its details, the next
     * episode (a series) and the poster follow from the library.
     */
    fun bind(it: MediaItem, tab: Tab = Tab.OVERVIEW, focus: MediaItem? = null) {
        val r = ++req
        closeSheet(focusBack = false)
        folgen.closePanel(focusBack = false)
        toast.dismiss()
        item = it
        details = null
        request = null
        next = null
        nextKnown = false
        startWaiting = false
        folgen.next = null
        people = emptyList(); similar = emptyList(); extras = emptyList()
        tabSteps = 0
        downAfterSteps = false
        cast.setCount(0, keepFocus = false); similarGrid.setCount(0, keepFocus = false); extrasGrid.setCount(0, keepFocus = false)
        poster.image = null
        poster.title = it.title
        poster.progress = -1f
        poster.loadPicture(it.image(ImageKind.POSTER, px(POSTER_W).toInt()), px(POSTER_W).toInt(), px(POSTER_H).toInt()) { b -> poster.image = b }
        titleArt = ThemeArt.artOf(th, it.image(ImageKind.BACKDROP, 1280))
        episodeArt = null
        val series = it.kind == MediaKind.SERIES
        if (series) folgen.bind(it.id, it.title, focus)
        chosen = if (series) tab else Tab.OVERVIEW
        buildTabs()
        fill(it)
        askedChanges = MediaRepo.changes
        MediaRepo.details(act, it.id) { d ->
            if (r != req || d == null) return@details
            details = d
            item = d.item
            people = d.people
            similar = d.similar
            extras = d.trailers + d.extras
            cast.setCount(people.size, keepFocus = false); cast.rebind()
            similarGrid.setCount(similar.size, keepFocus = false); similarGrid.rebind()
            extrasGrid.setCount(extras.size, keepFocus = false); extrasGrid.rebind()
            buildTabs()
            fill(d.item)
            // The request service's view of it (when one is ready): what is missing, the request and problem actions.
            requestDetails(this, d.item) { rd ->
                if (r != req || rd == null) return@requestDetails
                request = libraryView(rd, d.seasons.filter { s -> s.episodeCount > 0 }.map { s -> s.number }.toSet())
                fill(item ?: return@requestDetails)
            }
            host.artChanged(this)
            headerChanged()
        }
        if (series) MediaRepo.nextUp(act, it.id) { ep ->
            if (r != req) return@nextUp
            next = ep
            nextKnown = true
            folgen.next = ep
            fill(item ?: return@nextUp)
        }
        host.artChanged(this)
    }

    /** The details again in place (back from playback, a mark): the tab, the rows and the focus stay. */
    private fun refresh(it: MediaItem) {
        if (details == null) return bind(it)
        val r = ++req
        askedChanges = MediaRepo.changes
        MediaRepo.details(act, it.id) { d ->
            if (r != req || d == null) return@details
            details = d
            item = d.item
            fill(d.item)
        }
        if (it.kind == MediaKind.SERIES) {
            folgen.refresh()
            MediaRepo.nextUp(act, it.id) { ep ->
                if (r != req) return@nextUp
                next = ep
                folgen.next = ep
                fill(item ?: return@nextUp)
            }
        }
    }

    // ---- the tabs --------------------------------------------------------------------------------------------------

    /** The tabs with content (Folgen for a series, the others once they have something); the chosen one stays. */
    private fun buildTabs() {
        val it = item ?: return
        val d = details
        val list = ArrayList<Tab>()
        list += Tab.OVERVIEW
        if (it.kind == MediaKind.SERIES) list += Tab.EPISODES
        if (d != null && d.people.isNotEmpty()) list += Tab.CAST
        if (d != null && d.similar.isNotEmpty()) list += Tab.SIMILAR
        if (extras.isNotEmpty()) list += Tab.EXTRAS
        val at = strip.focusedIndex()
        tabs = list
        if (chosen !in tabs) chosen = Tab.OVERVIEW
        strip.bind(tabs.map { label(it) }, tabs.indexOf(chosen), tabs.map { countOf(it) })
        choose(chosen)
        // Right was pressed past the last tab while the others were on their way: the focus walks on now.
        val steps = tabSteps
        val down = downAfterSteps
        tabSteps = 0
        downAfterSteps = false
        if (steps == 0 || at < 0 || strip.focusedIndex() != at) return
        val to = minOf(at + steps, tabs.size - 1)
        strip.focusTab(to)
        if (down) { strip.settleNow(to); contentFocus() }
    }

    private fun label(tab: Tab): String = when (tab) {
        Tab.OVERVIEW -> t("focus.chapter.overview")
        Tab.EPISODES -> t("action.episodes")
        Tab.CAST -> t("cast.title")
        Tab.SIMILAR -> t("focus.chapter.similar")
        Tab.EXTRAS -> t("series.tab.extras")
    }

    private fun countOf(tab: Tab): String = when (tab) {
        Tab.EPISODES -> folgen.count.takeIf { it > 0 }?.toString().orEmpty()
        Tab.EXTRAS -> extras.size.takeIf { it > 0 }?.toString().orEmpty()
        else -> ""
    }

    /** Folgen's episodes came or changed: its count in the tab, the view tool, the first focus waiting for them. */
    fun episodesChanged() {
        strip.bind(tabs.map { label(it) }, tabs.indexOf(chosen), tabs.map { countOf(it) })
        if (chosen == Tab.EPISODES) headerChanged()
    }

    /** Shows [tab]'s content (the focus stays where it is: on the tab row while Left/Right walk it). */
    private fun choose(tab: Tab) {
        val was = chosen
        chosen = tab
        strip.choose(tabs.indexOf(tab))
        for ((t, v) in bodies) v.visibility = if (t == tab) VISIBLE else GONE
        if (tab != Tab.EPISODES) folgen.closePanel(focusBack = false)
        if (was != tab) {
            if (was == Tab.EPISODES || tab == Tab.EPISODES) host.artChanged(this)
            headerChanged()
        }
    }

    /** The header follows: the view tool only on Folgen. */
    private fun headerChanged() {
        if (!isShown) return
        act.current?.let { act.kit.onShow(it) }
    }

    // ---- Übersicht -------------------------------------------------------------------------------------------------

    /** The texts of [it] (with its details and next episode once they came) and the buttons after them. */
    private fun fill(it: MediaItem) {
        val d = details
        val series = it.kind == MediaKind.SERIES
        title.text = it.title
        val facts = listOf(
            if (series) MediaText.years(it) else if (it.year > 0) it.year.toString() else "",
            (d?.genres ?: it.genres).take(2).joinToString(", "),
            if (series) MediaText.seasons(it.seasonCount) else MediaText.runtime(it.runtimeMinutes),
            MediaText.age(it.ageRating),
            if (it.rating > 0f) "★ " + MediaText.rating(it.rating) else "",
        ).filter { s -> s.isNotEmpty() }
        val parts = ArrayList<MetaPart>()
        facts.forEachIndexed { i, s -> if (i > 0) parts += MetaPart.Text(SEP); parts += MetaPart.Text(s) }
        if (request?.title?.status == Availability.PARTIAL) parts += MetaPart.Chip(t("requests.status.partial"), Glyphs.HALF)
        meta.set(parts)
        desc.text = it.overview.orEmpty().replace('\n', ' ')
        val cp = creditParts(d)
        credits.set(cp)
        credits.visibility = if (cp.isEmpty()) GONE else VISIBLE
        poster.progress = if (!series && EpisodeLogic.started(it)) it.progress else -1f
        star.icon = if (it.favorite) R.drawable.ic_home_star else R.drawable.ic_home_star_outline
        star.on = it.favorite
        seen.visibility = if (series) GONE else VISIBLE
        seen.on = it.played
        seen.contentDescription = t(if (it.played) "action.mark_unplayed" else "action.mark_played")
        play.label = playLabel(it)
        layoutHero()
    }

    /** „Regie Anna Keller · Mit Lea Brunner, Jonas Imhof, Sara Tanner“ (who made it, then the first three actors). */
    private fun creditParts(d: MediaDetails?): List<Pair<String, Boolean>> {
        val ppl = d?.people.orEmpty()
        val made = ppl.firstOrNull { it.kind == PersonKind.DIRECTOR || it.kind == PersonKind.WRITER }
        val actors = ppl.filter { it.kind == PersonKind.ACTOR }.take(3)
        val out = ArrayList<Pair<String, Boolean>>()
        made?.let { out += (kindWord(it.kind) + " ") to false; out += it.name to true }
        if (actors.isNotEmpty()) {
            if (out.isNotEmpty()) out += "  ·  " to false
            out += (t("focus.with") + " ") to false
            out += actors.joinToString(", ") { it.name } to true
        }
        return out
    }

    /** The overview's lines under each other (its wrapped lines decide where the credits and the buttons stand). */
    private fun layoutHero() {
        val lines = if (desc.text.isEmpty()) 0 else wrap(desc.text, desc.paint, px(HERO_W - 40f), 3).size
        // [DESC_TOP] is the overview's first baseline; the credits' line 26 under its last one (mockup 01).
        val credY = if (lines == 0) px(DESC_TOP) - px(30f) else px(DESC_TOP) + (lines - 1) * desc.lineHeight + px(26f)
        overview.moveY(credits, credY)
        val by = credY + px(if (credits.visibility == VISIBLE) 68f else 20f)
        var x = px(HERO_X)
        val pw = play.wantedWidth(px(BTN)) - 2 * play.pad + px(10f)
        overview.move(play, x, by); overview.resize(play, pw); x += pw + px(16f)
        for (b in listOf(seen, star, more)) {
            if (b.visibility != VISIBLE) continue
            overview.move(b, x, by)
            x += px(BTN + 16f)
        }
    }

    /**
     * ▷'s words: a series „Weiter · S2 F4 · noch 18 Min.“ (the next episode, what is left of it when it is started), its
     * first episode „Abspielen“; a film „Weiter bei 1:12 · noch 40 Min.“ or „Abspielen“. Watched to the end (a film, or
     * a series with no next episode left): „Erneut abspielen“ (owner 2026-12-06).
     */
    private fun playLabel(it: MediaItem): String {
        if (it.kind == MediaKind.SERIES) {
            val n = next ?: return t(if (it.played) "action.play_again" else "action.play")
            val first = n.seasonNumber <= 1 && n.episodeNumber <= 1 && n.progress < 0.01f
            if (first) return t("action.play")
            return MediaText.join(t("focus.resume_episode", n.seasonNumber, n.episodeNumber), if (EpisodeLogic.started(n)) MediaText.left(n) else "")
        }
        return if (EpisodeLogic.started(it) && it.positionMs > 0) MediaText.join(t("focus.resume_at", MediaText.clock(it.positionMs)), MediaText.left(it))
        else t(if (it.played) "action.play_again" else "action.play")
    }

    private fun start(it: MediaItem) {
        if (it.kind != MediaKind.SERIES) return act.playMedia(it.id, play, Player.RESUME)
        // ▷ before the library said which episode is next: it plays that one once it is known (not the first).
        if (!nextKnown) {
            if (startWaiting) return
            startWaiting = true
            val r = req
            MediaRepo.nextUp(act, it.id) { ep ->
                startWaiting = false
                if (r != req || !isShown) return@nextUp
                next = ep
                nextKnown = true
                start(it)
            }
            return
        }
        val n = next
        if (n != null) act.playMedia(n.id, play, Player.RESUME)
        else folgen.episodes.firstOrNull()?.let { ep -> act.playMedia(ep.id, play, 0L) }
            ?: MediaRepo.episodes(act, it.id, null) { all -> all?.firstOrNull()?.let { ep -> if (isShown) act.playMedia(ep.id, play, 0L) } }
    }

    private fun toggleSaved() {
        val it = item ?: return
        val to = !it.favorite
        MediaRepo.setFavorite(act, it.id, to) { ok ->
            if (!ok) { act.say(t("action.failed"), 4); return@setFavorite }
            star.icon = if (to) R.drawable.ic_home_star else R.drawable.ic_home_star_outline
            star.on = to
            MediaRepo.details(act, it.id) { d -> if (d != null && d.item.id == item?.id) { item = d.item; details = d } }
        }
    }

    /** A film's ✓ (owner 2026-12-06): watched or not at once, the toast offers „Rückgängig“. */
    private fun toggleSeen() {
        val it = item ?: return
        val to = !it.played
        MediaRepo.setPlayed(act, it.id, to) { ok ->
            if (!ok) { act.say(t("action.failed"), 4); return@setPlayed }
            seen.on = to
            toast(t(if (to) "focus.mark.film_done" else "focus.mark.film_unplayed_done"), "", t("focus.undo")) {
                MediaRepo.setPlayed(act, it.id, !to) { back -> if (!back) act.say(t("action.failed"), 4) }
            }
        }
    }

    /** Says what a change did (Folgen's marks too); with [action] the toast offers it („Rückgängig“). */
    fun toast(text: String, hint: String = "", action: String? = null, run: () -> Unit = {}) = toast.show(text, hint, action, run)

    // ---- ⋯ -------------------------------------------------------------------------------------------------------

    private fun openMore() {
        val it = item ?: return
        val series = it.kind == MediaKind.SERIES
        val ways = ArrayList<SheetEntry>()
        val marks = ArrayList<SheetEntry>()
        val asks = requestActions(this, it, request, { more }, { bind(it) }, episodes = { folgen.episodes }, current = { next })
            .map { a -> SheetEntry(a.icon, a.label) { a.run() } }
        if (series) {
            val first = folgen.episodes.firstOrNull()
            ways += SheetEntry(Glyphs.START, t("action.from_start"), first?.let { e -> t("focus.episode_code", e.seasonNumber, e.episodeNumber) }.orEmpty()) {
                // Before Folgen's episodes came: the library's first one (the same request, answered once).
                first?.let { e -> act.playMedia(e.id, more, 0L) }
                    ?: MediaRepo.episodes(act, it.id, null) { all -> all?.firstOrNull()?.let { e -> if (isShown) act.playMedia(e.id, more, 0L) } }
            }
            if (folgen.episodes.isNotEmpty()) ways += SheetEntry(Glyphs.SHUFFLE, t("action.shuffle")) {
                folgen.episodes.randomOrNull()?.let { e -> act.playMedia(e.id, more, 0L) }
            }
            if (folgen.hasEpisodes(played = false)) marks += SheetEntry(Glyphs.TICK, t("focus.mark_series_played")) { folgen.markSeries(true, more) }
            if (folgen.hasEpisodes(played = true)) marks += SheetEntry(-1, t("focus.mark_series_unplayed")) { folgen.markSeries(false, more) }
        } else {
            ways += SheetEntry(Glyphs.START, t("action.from_start")) { act.playMedia(it.id, more, 0L) }
            trailerAction(act, more, details?.trailers.orEmpty(), details?.trailerUrls.orEmpty())?.let { a -> ways += SheetEntry(a.icon, a.label) { a.run() } }
        }
        val metaLine = if (series) MediaText.join(MediaText.seasons(it.seasonCount),
            folgen.count.takeIf { n -> n > 0 }?.let { n -> MediaText.episodes(n) }.orEmpty(),
            folgen.episodes.count { e -> e.played }.takeIf { n -> n > 0 }?.let { n -> t("focus.season.watched_n", n) }.orEmpty())
        else MediaText.join(MediaText.runtime(it.runtimeMinutes),
            if (EpisodeLogic.started(it) && it.positionMs > 0) t("focus.resume_at_lower", MediaText.clock(it.positionMs)) else "")
        openSheet(OptionsSheet(this, more, it.title, metaLine, listOf(ways, marks, asks)))
    }

    // ---- the colour field ------------------------------------------------------------------------------------------

    /** Folgen's focused episode: its still becomes the colour field once the focus rests. */
    fun followEpisode(ep: MediaItem) {
        pendingArt = ep
        removeCallbacks(settleArt)
        postDelayed(settleArt, ART_DELAY_MS)
    }

    private fun setEpisodeArt(ep: MediaItem) {
        val a = ThemeArt.artOf(th, ep.image(ImageKind.BACKDROP, 1280))
        if (a == episodeArt) return
        episodeArt = a
        if (chosen == Tab.EPISODES) host.artChanged(this)
    }

    // ---- Back --------------------------------------------------------------------------------------------------------

    /** Back: Folgen's own (its panel, a season card's Liste) first, then from the content to the tab row. */
    override fun dismiss(): Boolean {
        if (chosen == Tab.EPISODES && folgen.dismiss()) return true
        if (hasFocus() && !strip.hasFocus()) return focusStrip()
        return false
    }

    override fun onHidden() {
        removeCallbacks(settleArt)
        folgen.closePanel(focusBack = false)
        toast.dismiss()
        super.onHidden()
    }

    companion object {
        private const val STRIP_Y = 136f
        private const val POSTER_Y = 262f
        private const val POSTER_W = 400f
        private const val POSTER_H = 600f
        private const val HERO_X = 592f
        private const val HERO_W = 1000f
        private const val META_Y = 404f
        private const val DESC_TOP = 492f
        private const val BUTTONS_Y = 658f
        private const val BTN = 60f
        private const val SEP = "   |   "
        private const val LIST_TOP = 250f
        private const val CAST_TOP = 260f
        private const val CAST_COLUMNS = 8
        private const val CAST_GAP = 24f
        private const val CAST_PITCH = 248f
        private const val SIMILAR_COLUMNS = 7
        private const val SIMILAR_W = 212f
        private const val SIMILAR_H = 396f
        private const val SIMILAR_PITCH = 411f
        private const val EXTRAS_COLUMNS = 4
        private const val EXTRAS_GAP = 40f
        private const val TOAST_Y = 940f
        private const val ART_DELAY_MS = 350L
    }
}
