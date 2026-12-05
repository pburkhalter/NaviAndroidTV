package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaDetails
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.Season
import ch.pburkhalter.navitv.core.SeriesStatus
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.player.Player
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.MetaPart
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.metaLine
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * A series' details (owner 2026-11-29, E1, drafts c1/c1-mehr): "Seriendetails", the title, „2023– · ab 12 · 3 Staffeln ·
 * [Fortlaufend] · Drama · Science-Fiction“, the badges („📅 Nächste Folge: 14. Jan. (S4 · F1)   ★ 7.8“), the overview,
 * the compact action bar (▷ Weiterschauen S2 · F4 / Abspielen / Erneut abspielen · Von vorne beginnen · Merken · Als
 * gesehen markieren · ⌄ Mehr: Trailer, Zufällige Folge), the „Weiterschauen“ card at the right, a hairline and the
 * tabs: Staffeln (OK: the season's episodes; a long OK marks it after a question) · Folgen (from the next one) · Ähnlich.
 * Tabs without content are left out. Built ahead with Ansehen ([WatchScreen.prepare]); data only through [MediaRepo].
 */
@SuppressLint("ViewConstructor")
class SeriesPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("series_details.title"), t("series_details.subtitle"), subBase = 215f)
    /** c1: the Weiterschauen card is 480 wide at the right; the texts end 40 before it. */
    private val textW = contentW - px(CARD_W + 40f)
    private val heroTitle = text(textPaint(th.hero, th.ink, 700), m, px(330f), textW)
    private val meta = metaLine(th, m, px(374f), textW, th.bodyLarge, th.muted)
    private val badges = metaLine(th, m, px(423f), textW, th.px(22f), th.ink)
    private val overview = text(textPaint(th.bodyLarge, th.ink), m, px(472f), px(1120f), maxLines = 2)
    private val bar = ActionBar(this, th, m, px(BAR_Y))
    private val next = MediaCard(context, th).apply { barRoom = true; chip = t("action.resume") }
    /** What lies under the bar (the hairline, the tabs, their row): moved down while „Mehr“ shows row 2. */
    private val lower = FixedLayer(context)
    private var tabs: TabGroup? = null
    private var tabKeys: List<Int> = emptyList()
    private var tab = SEASONS
    private val row: RecyclingRow<MediaCard>
    /** The Besetzung tab's portraits (e2), in place of [row] while it is chosen. */
    private val cast: RecyclingRow<PersonCell>

    private var series: MediaItem? = null
    private var details: MediaDetails? = null
    private var nextUp: MediaItem? = null
    private var episodes: List<MediaItem> = emptyList()
    /** The request service's view of the series (H2): its missing seasons' cards, row 2's actions, the chip. */
    private var rq: ch.pburkhalter.navitv.core.RequestDetails? = null
    /** The seasons the request service adds (missing, coming, asked: c1's „Fehlt“, „Demnächst“). */
    private var extraSeasons: List<ch.pburkhalter.navitv.core.RequestSeason> = emptyList()
    /** Every episode (the problem sheet's „Betrifft“), asked with the request service's view. */
    private var allEpisodes: List<MediaItem> = emptyList()
    private var req = 0
    private var itemArt: String? = null
    private var askedChanges = 0

    init {
        item(next, right - px(CARD_W), px(BAR_Y) + th.buttonHeight - px(CARD_H), px(CARD_W), px(CARD_H))
        next.visibility = INVISIBLE
        next.onClick = { nextUp?.let { act.playMedia(it.id, next, Player.RESUME) } }
        next.onLongPress = { nextUp?.let { showOptions(this, next, it) { reload() } } }
        keys(next) { code ->
            code == KeyEvent.KEYCODE_DPAD_LEFT && bar.focus() || code == KeyEvent.KEYCODE_DPAD_DOWN && focusTab()
        }
        addView(lower, LayoutParams(-1, -1))
        // c1: the hairline 36 under the bar (ink at 20 %), the tabs 32 under it, the cards 28 under the tabs.
        lower.put(View(context).apply { setBackgroundColor(th.divider); isFocusable = false }, m, px(LINE_Y), contentW, 1f)
        val pad = rimPad(th)
        val w = (contentW - 4 * th.cardGap) / 5
        row = RecyclingRow(context, w, px(200f), th.cardGap, {
            MediaCard(context, th, row = true).also { c ->
                c.barRoom = true
                c.onClick = { clicked(c) }
                c.onLongPress = { longPressed(c) }
                keys(c) { code -> code == KeyEvent.KEYCODE_DPAD_UP && focusTab() }
            }
        }) { c, i -> bindCard(c, i, w.toInt()) }
        lower.put(row, m - pad, px(ROW_Y) - pad, contentW + 2 * pad, px(200f) + 2 * pad)
        cast = castRow(this, lower, { details?.people.orEmpty() }, ROW_Y, setup = { c ->
            keys(c) { code -> code == KeyEvent.KEYCODE_DPAD_UP && focusTab() }
        }, open = { p -> openPerson(host, p, series?.title.orEmpty()) }, all = { openCast(host, details?.people.orEmpty(), series?.title.orEmpty()) })
        cast.visibility = GONE
        bar.down = { focusTab() }
        bar.right = { next.visibility == VISIBLE && next.requestFocus() }
        bar.onOpen = { open -> moveLower(open) }
    }

    override val art: String? get() = itemArt

    override fun defaultFocus(): View? = bar.first() ?: backItem

    /** Down from the header's tools: the Weiterschauen card under them, else the bar. */
    override fun headerDown(): View? = next.takeIf { it.visibility == VISIBLE } ?: bar.first()

    /** Back from the tab's cards goes to the chosen tab first. */
    override fun chooser(): View? = chosenTab()

    /** Back from playback or a mark elsewhere: the details again (progress, ✓, the next episode). */
    override fun onShown() { if (series != null && askedChanges != MediaRepo.changes) reload() }
    override fun libraryChanged() = onShown()

    /** Shows the series of [item] (a series, or an episode of it: its series' details). */
    fun bind(item: MediaItem) {
        series = item
        details = null
        nextUp = null
        episodes = emptyList()
        rq = null
        extraSeasons = emptyList()
        allEpisodes = emptyList()
        tab = SEASONS
        heroTitle.text = item.seriesName ?: item.title
        meta.set(emptyList())
        badges.set(emptyList())
        overview.text = if (item.kind == ch.pburkhalter.navitv.core.MediaKind.SERIES) item.overview.orEmpty() else ""
        next.visibility = INVISIBLE
        bar.reset()
        if (bar.open) bar.set(emptyList(), emptyList())
        setTabs(listOf(SEASONS))
        row.setCount(0, keepFocus = false)
        itemArt = ThemeArt.artOf(th, item.image(ImageKind.BACKDROP, 1280))
        actions()
        reload()
    }

    private val seriesId: String? get() = series?.let { it.seriesId ?: it.id }

    /** Asks the series' details and its next episode (both cached, usually built ahead from Für dich). */
    private fun reload() {
        val sid = seriesId ?: return
        req++
        val r = req
        askedChanges = MediaRepo.changes
        MediaRepo.details(act, sid) { d ->
            if (r != req || d == null) return@details
            details = d
            series = d.item
            heroTitle.text = d.item.title
            overview.text = d.item.overview.orEmpty()
            facts(d)
            setTabs(listOfNotNull(SEASONS.takeIf { d.seasons.isNotEmpty() }, EPISODES.takeIf { d.seasons.any { it.episodeCount > 0 } },
                CAST.takeIf { d.people.isNotEmpty() }, EXTRAS.takeIf { d.extras.isNotEmpty() },
                SIMILAR.takeIf { d.similar.isNotEmpty() }).ifEmpty { listOf(SEASONS) })
            actions()
            showRow()
            itemArt = ThemeArt.artOf(th, d.item.image(ImageKind.BACKDROP, 1280))
            host.artChanged(this)
            requestDetails(this, d.item) { rd ->
                if (r != req || rd == null) return@requestDetails
                // What the library has is there, whatever the service says (its scan lags): its seasons with episodes.
                val view = libraryView(rd, d.seasons.filter { it.episodeCount > 0 }.map { it.number }.toSet())
                rq = view
                extraSeasons = missingSeasons(view, d.seasons.map { it.number }.toSet())
                facts(d)
                actions()
                if (tab == SEASONS) showRow()
                if (rd.mediaId > 0) MediaRepo.episodes(act, sid, null) { all -> if (r == req && all != null) allEpisodes = all }
            }
        }
        MediaRepo.nextUp(act, sid) { n ->
            if (r != req) return@nextUp
            nextUp = n
            showNext()
            actions()
            if (tab == EPISODES) loadEpisodes()
        }
    }

    /** The meta line and the badges (c1). */
    private fun facts(d: MediaDetails) {
        val i = d.item
        val first = MediaText.join(MediaText.years(i), MediaText.age(i.ageRating), MediaText.seasons(d.seasons.size.takeIf { it > 0 } ?: i.seasonCount))
        val status = when (i.status) {
            SeriesStatus.CONTINUING -> t("series.continuing")
            SeriesStatus.ENDED -> t("series.ended")
            SeriesStatus.UNKNOWN -> ""
        }
        val genres = d.genres.take(3).joinToString(" · ")
        meta.set(buildList {
            add(MetaPart.Text(if (status.isNotEmpty() && first.isNotEmpty()) "$first ·" else first))
            if (status.isNotEmpty()) add(MetaPart.Chip(status))
            if (genres.isNotEmpty()) add(MetaPart.Text(if (status.isNotEmpty() || first.isNotEmpty()) "· $genres" else genres))
        })
        badges.set(buildList {
            // H2 (c1): „◐ Teilweise verfügbar“ while the request service says seasons are missing.
            if (rq?.title?.status == ch.pburkhalter.navitv.core.Availability.PARTIAL) {
                add(MetaPart.Chip(t("requests.status.partial"), Glyphs.HALF))
            }
            d.upcoming?.takeIf { it.premiereAt > 0 }?.let { u ->
                val code = MediaText.episodeCode(u)
                add(MetaPart.Icon(Glyphs.CALENDAR, if (code.isEmpty()) t("series.next_episode_day", MediaText.day(u.premiereAt))
                    else t("series.next_episode", MediaText.day(u.premiereAt), code)))
            }
            if (i.rating > 0f) {
                if (isNotEmpty()) add(MetaPart.Gap(px(28f)))
                add(MetaPart.Icon(Glyphs.STAR, MediaText.rating(i.rating), bold = true, fill = true))
            }
        })
    }

    /** The bar for the series' state: what ▷ does, its list and watched state; „Mehr“ with the trailer and a random episode. */
    private fun actions() {
        val s = series ?: return
        val d = details
        val seasons = d?.seasons.orEmpty()
        val watched = seasons.sumOf { (it.episodeCount - it.unplayedCount).coerceAtLeast(0) }
        val n = nextUp
        val label = when {
            n == null && watched > 0 -> t("action.replay")
            n != null && (watched > 0 || n.progress >= 0.01f) && n.seasonNumber > 0 && n.episodeNumber > 0 ->
                t("action.resume_episode", n.seasonNumber, n.episodeNumber)
            n != null && (watched > 0 || n.progress >= 0.01f) -> t("action.resume")
            else -> t("action.play")
        }
        val played = d?.item?.played ?: s.played
        val saved = d?.item?.favorite ?: s.favorite
        bar.set(listOf(
            ActionBar.Action(Glyphs.PLAY, label, primary = true) { playNext() },
            ActionBar.Action(Glyphs.START, t("action.from_start_long")) { playFirst() },
            ActionBar.Action(Glyphs.BOOKMARK, t(if (saved) "action.unsave" else "action.save"), on = saved) { change { id, cb -> MediaRepo.setFavorite(act, id, !saved, cb) } },
            ActionBar.Action(Glyphs.TICK, t(if (played) "action.mark_unplayed" else "action.mark_played"), on = played) { change { id, cb -> MediaRepo.setPlayed(act, id, !played, cb) } },
        ), buildList {
            trailerAction(act, bar.first(), d?.trailers.orEmpty(), d?.trailerUrls.orEmpty())?.let { add(it) }
            if (seasons.any { it.episodeCount > 0 }) add(ActionBar.Action(Glyphs.SHUFFLE, t("action.shuffle")) { playRandom() })
            addAll(requestActions(this@SeriesPage, s, rq, { findFocus() }, { reload() }, { allEpisodes }, { nextUp }))
        })
    }

    /** [block] changes the series (its id given), then the page asks again; a failure the fairy says. */
    private fun change(block: (String, (Boolean) -> Unit) -> Unit) {
        val sid = seriesId ?: return
        block(sid) { ok -> if (ok) reload() else act.say(t("action.failed"), 4) }
    }

    /** ▷: the next episode where it stopped; none next (all watched): the first from the start. */
    private fun playNext() {
        val n = nextUp ?: return playFirst()
        act.playMedia(n.id, bar.first(), Player.RESUME)
    }

    /** „Von vorne beginnen“: the series' first episode from the start. */
    private fun playFirst() = withEpisodes { all -> all.firstOrNull()?.let { act.playMedia(it.id, bar.first(), 0L) } }

    /** „Zufällige Folge“: any episode, from the start. */
    private fun playRandom() = withEpisodes { all -> all.randomOrNull()?.let { act.playMedia(it.id, bar.first(), 0L) } }

    private fun withEpisodes(then: (List<MediaItem>) -> Unit) {
        val sid = seriesId ?: return
        MediaRepo.episodes(act, sid, null) { all -> if (isShown && all != null) then(all) }
    }

    /** The Weiterschauen card (c1): the next episode's still, „S2 · F4 · Die verlorene Stadt“, „noch 12 Min.“, its bar. */
    private fun showNext() {
        val n = nextUp
        if (n == null) { next.visibility = INVISIBLE; return }
        next.payload = n
        next.title = MediaText.episodeLine(n)
        next.subtitle = MediaText.left(n).ifEmpty { MediaText.runtime(n.runtimeMinutes) }
        next.progress = if (n.progress in 0.01f..0.95f) n.progress else -1f
        next.visibility = VISIBLE
        next.loadPicture(n.image(ImageKind.BACKDROP, px(CARD_W).toInt()), px(CARD_W).toInt(), px(CARD_H).toInt()) { next.image = it }
    }

    // ---- tabs and their row --------------------------------------------------------------------------------------

    /** The tabs [shown] (left on the content edge in their capsule); built anew only when they change. */
    private fun setTabs(shown: List<Int>) {
        if (shown == tabKeys) return
        val focused = tabs?.pills?.any { it.isFocused } == true
        tabs?.remove(lower)
        tabKeys = shown
        if (tab !in shown) tab = shown.first()
        val g = tabGroup(shown.map { label(it) }, y = px(TABS_Y), left = true, layer = lower)
        g.pills.forEachIndexed { i, p ->
            p.chosen = shown[i] == tab
            p.onClick = { choose(shown[i]) }
            keys(p) { code ->
                code == KeyEvent.KEYCODE_DPAD_UP && (bar.focusLast()) ||
                    code == KeyEvent.KEYCODE_DPAD_DOWN && shownRow().let { r -> r.count > 0 && r.focusCurrent() }
            }
        }
        tabs = g
        if (focused) chosenTab()?.requestFocus()
    }

    private fun label(k: Int) = when (k) {
        EPISODES -> t("series.tab.episodes")
        CAST -> t("series.tab.cast")
        EXTRAS -> t("series.tab.extras")
        SIMILAR -> t("series.tab.similar")
        else -> t("series.tab.seasons")
    }

    /** The row the chosen tab shows: the portraits for Besetzung, else the cards. */
    private fun shownRow(): Recycling = if (tab == CAST) cast else row

    private fun chosenTab(): View? = tabs?.pills?.getOrNull(tabKeys.indexOf(tab))

    private fun focusTab(): Boolean = chosenTab()?.requestFocus() == true

    private fun choose(k: Int) {
        if (k == tab) return
        tab = k
        tabs?.pills?.forEachIndexed { i, p -> p.chosen = tabKeys[i] == k }
        row.setCount(0, keepFocus = false)
        if (k == EPISODES) loadEpisodes() else showRow()
    }

    /** The Folgen tab: the episodes from the next one on (all watched: from the first), up to a row's worth. */
    private fun loadEpisodes() {
        val sid = seriesId ?: return
        val r = req
        MediaRepo.episodes(act, sid, null) { all ->
            if (r != req || all == null) return@episodes
            val from = nextUp?.let { n -> all.indexOfFirst { it.id == n.id } }?.takeIf { it >= 0 } ?: 0
            episodes = all.drop(from).take(MediaRepo.ROW)
            if (tab == EPISODES) showRow()
        }
    }

    private fun showRow() {
        val castShows = tab == CAST
        if (cast.visibility == VISIBLE != castShows) { cast.visibility = if (castShows) VISIBLE else GONE; row.visibility = if (castShows) GONE else VISIBLE }
        if (castShows) { cast.setCount(castCount(details?.people.orEmpty())); cast.rebind(); return }
        val n = when (tab) {
            SEASONS -> (details?.seasons?.size ?: 0) + extraSeasons.size
            EPISODES -> episodes.size
            EXTRAS -> details?.extras?.size ?: 0
            else -> details?.similar?.size ?: 0
        }
        row.setCount(n)
        row.rebind()
    }

    private fun bindCard(c: MediaCard, i: Int, w: Int) {
        c.watched = false
        c.progress = -1f
        c.subtitle = ""
        c.playMark = false
        c.chip = ""
        val own = details?.seasons?.size ?: 0
        if (tab == SEASONS && i >= own) return bindMissing(c, extraSeasons.getOrNull(i - own), w)
        when (tab) {
            SEASONS -> {
                val s = details?.seasons?.getOrNull(i)
                c.payload = s
                s ?: return
                c.title = s.title.ifEmpty { t("media.season", s.number) }
                c.subtitle = MediaText.seasonLine(s.episodeCount, s.unplayedCount)
                c.watched = s.played
                val seen = s.episodeCount - s.unplayedCount
                c.progress = if (s.episodeCount > 0 && seen in 1 until s.episodeCount) seen.toFloat() / s.episodeCount else -1f
                c.loadPicture(s.image ?: series?.image(ImageKind.CARD, w), w, th.px(200f).toInt()) { c.image = it }
            }
            else -> {
                val item = (when (tab) { EPISODES -> episodes; EXTRAS -> details?.extras.orEmpty(); else -> details?.similar.orEmpty() }).getOrNull(i)
                c.payload = item
                c.playMark = tab == EXTRAS
                item ?: return
                val episode = tab == EPISODES
                c.title = if (episode || tab == EXTRAS) item.name else item.title
                c.subtitle = when (tab) {
                    EPISODES -> MediaText.join(MediaText.episodeCode(item), MediaText.left(item).ifEmpty { MediaText.runtime(item.runtimeMinutes) })
                    EXTRAS -> MediaText.runtime(item.runtimeMinutes)
                    else -> ""
                }
                c.watched = item.played
                c.progress = if (item.progress in 0.01f..0.95f && !item.played && episode) item.progress else -1f
                c.loadPicture(item.image(ImageKind.CARD, w), w, th.px(200f).toInt()) { c.image = it }
            }
        }
    }

    /**
     * A season the library lacks (H2, c1): „○ Fehlt“ with „5 Folgen · nicht vorhanden“, „📅 Demnächst“ with „ab 14.
     * Jan.“, an asked one „🕓 Angefragt“; the series' picture.
     */
    private fun bindMissing(c: MediaCard, s: ch.pburkhalter.navitv.core.RequestSeason?, w: Int) {
        c.payload = s
        s ?: return
        c.title = t("media.season", s.number)
        val coming = s.airDate > System.currentTimeMillis()
        val asked = s.status != ch.pburkhalter.navitv.core.Availability.UNKNOWN
        val episodes = if (s.episodes == 1) t("requests.one_episode") else if (s.episodes > 1) t("requests.episodes", s.episodes) else ""
        c.subtitle = when {
            asked -> MediaText.join(episodes, t("requests.season_asked"))
            coming -> t("requests.season_from", MediaText.day(s.airDate))
            else -> MediaText.join(episodes, t("requests.season.not_here"))
        }
        c.chip = t(when { asked -> "requests.status.requested"; coming -> "requests.season.soon"; else -> "requests.season.missing" })
        c.chipKind = when { asked -> Glyphs.CLOCK; coming -> Glyphs.CALENDAR; else -> Glyphs.RING }
        c.chipAction = false
        c.loadPicture(series?.image(ImageKind.CARD, w), w, th.px(200f).toInt()) { c.image = it }
    }

    /** A season opens its episodes (12); an episode plays; a similar series opens its details. */
    private fun clicked(c: MediaCard) {
        when (val p = c.payload) {
            is ch.pburkhalter.navitv.core.RequestSeason -> rq?.let { d ->
                if (p.status == ch.pburkhalter.navitv.core.Availability.UNKNOWN) openSheet(RequestSheet(this, c, d, setOf(p.number)) { reload() })
                else act.say(t("requests.season_asked_say", p.number), 4)
            }
            is Season -> series?.let { s -> host.push(host.page(EpisodesPage::class.java) { EpisodesPage(host) }.also { it.bind(s, seasonNumber = p.number) }) }
            is MediaItem -> when (tab) {
                EPISODES -> act.playMedia(p.id, c)
                EXTRAS -> act.playMedia(p.id, c, 0L)
                else -> openItem(host, p)
            }
        }
    }

    /** A season's long OK marks it (after a question); an episode's or a series' its options. */
    private fun longPressed(c: MediaCard) {
        when (val p = c.payload) {
            is Season -> confirmSeason(this, c, p, series?.title.orEmpty()) { reload() }
            is MediaItem -> if (tab != EXTRAS) showOptions(this, c, p) { reload() }
        }
    }

    /** „Mehr“ shows row 2: everything under the bar moves down by a row (c1-mehr), once per toggle. */
    private fun moveLower(open: Boolean) = moveY(lower, if (open) th.buttonHeight + px(20f) else 0f)

    private companion object {
        const val SEASONS = 0
        const val EPISODES = 1
        const val SIMILAR = 2
        const val CAST = 3
        const val EXTRAS = 4
        /** c1: the bar's top, the Weiterschauen card (its bottom on the bar's line), the hairline, the tabs, the cards. */
        const val BAR_Y = 540f
        const val CARD_W = 480f
        const val CARD_H = 300f
        const val LINE_Y = 640f
        const val TABS_Y = 672f
        const val ROW_Y = 748f
    }
}
