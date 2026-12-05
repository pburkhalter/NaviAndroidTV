package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.Season
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.rowsHeight
import ch.pburkhalter.navitv.ui.kit.seamPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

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
        put(list, listX - pad, px(335f) - pad, w + 2 * pad, rowsHeight(th, px(335f)))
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
    override fun libraryChanged() = onShown()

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
