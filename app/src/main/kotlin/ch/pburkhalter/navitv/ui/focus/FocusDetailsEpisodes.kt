package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.content.both
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.Season
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.player.Player
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.FRound
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.RecyclingList
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.ScrollLayer
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.MediaText
import ch.pburkhalter.navitv.ui.pages.OptionsSheet
import ch.pburkhalter.navitv.ui.pages.SheetEntry
import org.json.JSONObject

/**
 * The details' Folgen tab in Fokus (owner 2026-12-06, variant E, mockups `details-e/04`–`14`): one tab with three looks
 * chosen in the header's view tool („Darstellung“, only while this tab shows; [LooksPanel]):
 *
 * - **Liste** (the default): every episode of every season in one list ([RecyclingList]), each season's head between
 *   them; it starts at the next episode's season and Down from the tab lands on that episode. A head is only text (its
 *   name, ✓ when every episode is watched, „3 von 8 gesehen · F4 angefangen“); Up from its first episode focuses it like
 *   a row with the quiet hint „OK · Optionen der Staffel“, OK opens the season's options. Left/Right jump to the
 *   previous/next season.
 * - **Bilder**: a row of 16:9 stills per season, the seasons stacked with the same heads; Down goes to the next season's
 *   row, Up to the row's head and from there to the season above.
 * - **Staffeln** (owner 2026-12-06: „vertikal scrollen und so verkleinern, dass mindestens 6 sichtbar sind … mit
 *   Fadeout“): the seasons in a vertical [RecyclingGrid] — small cards with how far each is in its picture (beside the
 *   details five a row, two rows and the third cut with the scroll fade; without them nine a row; fewer seasons than a
 *   row fill it with larger cards, [EpisodeLogic.cardShape]; always with name and state), or as a list of rows
 *   („Staffeln als · Liste“: picture, name, „3 von 5 gesehen · F4 angefangen“, a bar, ✓). At the right (Darstellung's
 *   „Details rechts“, on by default) the focused season's state, a line about its next episode and its buttons
 *   (▷ Weiterschauen · F4, ✓ Staffel gesehen, ⋯; Right from a row's last card); without them the grid takes the whole
 *   width. OK on a season shows Liste from it (the look stays Staffeln: Back returns to it), a long OK its options (the
 *   head's sheet). Up from the first row goes to the tabs.
 *
 * „Darstellung“ also has Reihenfolge (Älteste/Neueste zuerst), Gesehene ausblenden, Beschreibung zeigen, while Staffeln
 * is the look a group „Staffeln“ (Staffeln als Cover/Liste, Details rechts) and „Springen zu“ a season; kept per profile
 * (the library's account) for every series (config `watch.episodes.<account>`; the older `watch.episodes` without an
 * account is read when a profile has none yet).
 *
 * OK on an episode plays it, a long OK opens its options, never empty: Weiterschauen/Abspielen, Von vorne, Als gesehen /
 * ungesehen markieren, Bis hier gesehen. A mark asks one question only when more than one episode or a saved position
 * changes, with the episodes that change outlined ([AskSheet]), then says what it did ([FocusToast]). Data only through
 * [MediaRepo]: the seasons and every episode of the series in one answer each.
 */
@SuppressLint("ViewConstructor")
internal class FolgenTab(private val page: FocusDetailsPage) : FixedLayer(page.context) {
    private val th = page.host.th
    private val act get() = page.host.main
    private val cfg = Config.get(page.context)
    private fun px(v: Float) = th.px(v)
    private val m = th.margin
    private val right = th.canvasW * th.scale - th.margin
    private val contentW = right - m
    private val pad = rimPad(th).toFloat()

    private var seriesId = ""
    private var seriesName = ""
    private var seasons: List<Season> = emptyList()
    private var all: List<MediaItem> = emptyList()
    private var groups: List<SeasonGroup> = emptyList()
    private var entries: List<EpisodeEntry> = emptyList()
    /** The episode to continue (the page's „Als Nächstes“). */
    var next: MediaItem? = null
        set(v) { field = v; if (groups.isNotEmpty()) showInfo(cardIndex) }
    /** The episode asked for (an episode opened from elsewhere), else [next]: where the tab starts. */
    private var wanted: MediaItem? = null
    private var req = 0
    /** Whether the series' episodes came (the first focus waits for them). */
    var loaded = false
        private set
    /** Episodes a question is about (outlined while it asks). */
    private val marked = HashSet<String>()

    // ---- the looks („Darstellung“, per profile) -------------------------------------------------------------------
    private var look = LISTE
    /** Liste from a season card (OK on it): the look shows Liste until Back. */
    private var drilled = -1
    private var withText = true
    private var hideSeen = false
    private var newestFirst = false
    /** Staffeln as cards (true) or as a list of rows. */
    private var seasonCovers = true
    /** Staffeln's right column with the focused season's details and buttons. */
    private var seasonInfo = true
    private val shownLook: String get() = if (drilled >= 0) LISTE else look

    // ---- Liste ----
    private val list: RecyclingList<EpisodeLine>

    // ---- Bilder ----
    private val pics = ScrollLayer(context, px(CLIP_TOP), px(CONTENT_BOTTOM), fade = false)
    private inner class Block(val head: EpisodeLine, val row: RecyclingRow<StillCell>) {
        var group = -1
        var items: List<MediaItem> = emptyList()
    }
    private val blocks = ArrayList<Block>()
    private var shownBlocks = 0

    // ---- Staffeln ----
    private val cards: RecyclingGrid<SeasonCard>
    /** The cards' shape now (their size follows the seasons shown and the room: [layoutSeasons]). */
    private var shape: CardShape
    private val rows: RecyclingGrid<SeasonRow>
    /** The grid Staffeln shows: the cards or the rows. */
    private val seasonGrid: RecyclingGrid<*> get() = if (seasonCovers) cards else rows
    private var cardGroups: List<Int> = emptyList()
    private var cardIndex = 0
    private val staffeln = FixedLayer(context)
    private val infoTitle: BaselineText
    private val infoMeta: BaselineText
    private val infoNext: BaselineText
    private val infoDesc: BaselineText
    private val infoPlay = FButton(context, th, "", R.drawable.ic_play_fill)
    private val infoMark = FButton(context, th, "", R.drawable.ic_check)
    private val infoMore = FRound(context, th, R.drawable.ic_more_horiz, t("focus.more"))

    private var panel: LooksPanel? = null
    /** Where the focus was when the panel opened (the view tool): it goes back there. */
    private var panelFrom: View? = null

    init {
        list = RecyclingList(context, { EpisodeLine(context, th, contentW).also { c -> wireLine(c) } }) { c, i -> bindLine(c, i) }
        list.sideways = { i, d -> EpisodeLogic.seasonJump(entries, i, d) }
        list.keepPrevious = { i -> entries.getOrNull(i - 1) is EpisodeEntry.Head }
        list.onFocusIndex = { i -> (entries.getOrNull(i) as? EpisodeEntry.Episode)?.let { page.followEpisode(it.item) } }
        put(list, m - pad, px(TOP) - pad, contentW + 2 * pad, px(CONTENT_BOTTOM - TOP) + pad)

        put(pics, 0f, 0f, px(1920f), px(1080f) * 12)

        shape = EpisodeLogic.cardShape(px(CARDS_W), 0, px(1f))
        // A cell is made for the shape of its time: a new shape makes new cells (RecyclingGrid.reshape).
        cards = RecyclingGrid(context, shape.columns, shape.picW, shape.cellH, shape.gap, shape.cellH + px(SEASON_ROW_GAP),
            { SeasonCard(context, th, shape.picW).also { c -> wireSeason(c) } }) { c, i ->
            val g = seasonAt(i)
            c.bind(g, g?.let { seasonName(it) }.orEmpty(), g?.let { SeasonWords.card(it) }.orEmpty())
        }
        rows = RecyclingGrid(context, 1, px(CARDS_W), px(SeasonRow.ROW_H), 0f, px(SeasonRow.ROW_SLOT),
            { SeasonRow(context, th).also { c -> wireSeason(c) } }) { c, i ->
            val g = seasonAt(i)
            c.bind(g, g?.let { seasonName(it) }.orEmpty(), g?.let { SeasonWords.state(it) }.orEmpty())
        }
        // Down to the content's bottom line: a row that does not fit is cut there and fades (more seasons below).
        for (grid in listOf(cards, rows)) {
            grid.onFocusIndex = { i -> showInfo(i) }
            staffeln.put(grid, m - pad, px(CARDS_TOP) - pad, px(CARDS_W) + 2 * pad, px(CONTENT_BOTTOM - CARDS_TOP) + pad)
        }
        val ix = px(INFO_X)
        val iw = right - ix
        infoTitle = staffeln.text(textPaint(px(48f), th.ink, 700), ix, px(292f), iw)
        infoMeta = staffeln.text(textPaint(px(22f), th.muted), ix, px(336f), iw)
        infoNext = staffeln.text(textPaint(px(23f), th.ink, 500), ix, px(390f), iw)
        infoDesc = staffeln.text(textPaint(px(23f), th.ink, 300), ix, px(428f), iw, maxLines = 2)
        val by = px(INFO_BUTTONS)
        staffeln.item(infoPlay, ix, by, px(300f), px(60f))
        staffeln.item(infoMark, ix + px(316f), by, px(264f), px(60f))
        staffeln.item(infoMore, ix + px(596f), by, px(60f), px(60f))
        infoPlay.onClick = { groups.getOrNull(cardGroupNow())?.let { g -> playSeason(g, from = infoPlay, fromStart = false) } }
        infoMark.onClick = { groups.getOrNull(cardGroupNow())?.let { g -> markSeason(g, !g.complete, infoMark) } }
        infoMore.onClick = { seasonOptions(cardGroupNow(), infoMore) }
        for (b in listOf(infoPlay, infoMark, infoMore)) keys(b) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> seasonGrid.focusCurrent()
                KeyEvent.KEYCODE_DPAD_DOWN -> true
                KeyEvent.KEYCODE_DPAD_LEFT -> b === infoPlay && seasonGrid.focusCurrent()
                KeyEvent.KEYCODE_DPAD_RIGHT -> b === infoMore
                else -> false
            }
        }
        put(staffeln, 0f, 0f, px(1920f), px(1080f))
        readLooks()
        layoutSeasons()
    }

    /** A season's card or row: OK shows Liste from it, a long OK its options; Right from a row's end to the buttons. */
    private fun wireSeason(c: FocusItem) {
        c.onClick = { (c.payload as? SeasonGroup)?.let { g -> drill(groups.indexOf(g)) } }
        c.onLongPress = { (c.payload as? SeasonGroup)?.let { g -> seasonOptions(groups.indexOf(g), c) } }
        keys(c) { code ->
            val grid = seasonGrid
            val i = grid.focusIndex
            when (code) {
                // The row's last card: on to the season's buttons (with the details), else nowhere.
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    val end = i % grid.columns == grid.columns - 1 || i == grid.count - 1
                    if (end && seasonInfo) infoPlay.requestFocus()
                    end
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> i % grid.columns == 0
                else -> false
            }
        }
    }

    private fun seasonAt(i: Int): SeasonGroup? = groups.getOrNull(cardGroups.getOrElse(i) { -1 })

    /**
     * Staffeln's shape for its settings and the seasons shown: the grid beside the details column ([CARDS_W]) or across
     * the whole width, the cards as many a row as fit there, or larger while fewer seasons than that fill the row
     * ([EpisodeLogic.cardShape]), the rows that wide; the details shown or not.
     */
    private fun layoutSeasons() {
        val w = if (seasonInfo) px(CARDS_W) else contentW
        shape = EpisodeLogic.cardShape(w, cardGroups.size, px(1f))
        cards.reshape(shape.columns, shape.picW, shape.cellH, shape.cellH + px(SEASON_ROW_GAP), shape.gap)
        rows.reshape(1, w, px(SeasonRow.ROW_H), px(SeasonRow.ROW_SLOT), 0f)
        for (grid in listOf(cards, rows)) {
            val lp = grid.layoutParams as LayoutParams
            val gw = (w + 2 * pad).toInt()
            if (lp.width != gw) { lp.width = gw; grid.layoutParams = lp }
        }
        cards.visibility = if (seasonCovers) VISIBLE else GONE
        rows.visibility = if (seasonCovers) GONE else VISIBLE
        val info = if (seasonInfo) VISIBLE else GONE
        for (v in listOf(infoTitle, infoMeta, infoNext, infoDesc, infoPlay, infoMark, infoMore)) v.visibility = info
    }

    // ---- data ------------------------------------------------------------------------------------------------------

    /** Series [id]'s episodes ([name] for the questions); [focus] the episode to start on (null: the next one). */
    fun bind(id: String, name: String, focus: MediaItem?) {
        val r = ++req
        seriesId = id
        seriesName = name
        wanted = focus
        loaded = false
        focusWhenLoaded = null
        drilled = -1
        seasons = emptyList(); all = emptyList(); groups = emptyList(); entries = emptyList(); cardGroups = emptyList()
        marked.clear()
        closePanel(focusBack = false)
        readLooks()
        layoutSeasons()
        list.setLines(0, { 0f }, { 0f }, keepFocus = false)
        cards.setCount(0, keepFocus = false)
        rows.setCount(0, keepFocus = false)
        for (b in blocks) b.row.setCount(0, keepFocus = false)
        load(r, keep = false)
    }

    /** The seasons and the episodes again in place (back from playback, a mark): the focus stays on its episode. */
    fun refresh() {
        if (seriesId.isEmpty()) return
        load(++req, keep = true)
    }

    /**
     * The seasons, the episodes and the next episode (the page's own request, answered once), asked side by side
     * ([both]; one after the other they took two round trips): the tab starts at the next episode, so it waits for it.
     */
    private fun load(r: Int, keep: Boolean) {
        val id = seriesId
        both<Pair<List<Season>?, List<MediaItem>?>, MediaItem>({ cb ->
            both<List<Season>, List<MediaItem>>({ c -> MediaRepo.seasons(act, id, c) }, { c -> MediaRepo.episodes(act, id, null, c) }) { ss, eps -> cb(ss to eps) }
        }, { cb -> MediaRepo.nextUp(act, id, cb) }) { got, nextUp ->
            if (r != req || id != seriesId) return@both
            nextUp?.let { next = it }
            seasons = got?.first.orEmpty()
            all = got?.second.orEmpty()
            groups = EpisodeLogic.group(seasons, all)
            loaded = true
            arrange(keep)
            page.episodesChanged()
            // Down on the tab came before them: the start takes the focus now, unless it moved meanwhile.
            focusWhenLoaded?.let { from ->
                focusWhenLoaded = null
                if (isShown && act.root.findFocus() === from) focusDefault()
            }
        }
    }

    /** Where the focus was when Down asked for the episodes before they came ([focusDefault]). */
    private var focusWhenLoaded: View? = null

    /** The episode count for the tab's label. */
    val count: Int get() = if (all.isNotEmpty()) all.size else seasons.sumOf { it.episodeCount }

    /**
     * Fills the shown look from the data and the looks' settings; [keep]: the focused episode (or season) stays where it
     * is, else the tab starts at the episode asked for or the next one.
     */
    private fun arrange(keep: Boolean) {
        val focusedId = focusedEpisode()?.id
        // A season's head with the focus (its options' mark) keeps it, wherever its season now stands.
        val focusedHead = (findFocus() as? EpisodeLine)?.let { c -> (entries.getOrNull(c.lineIndex) as? EpisodeEntry.Head)?.group }
        val hadFocus = hasFocus() && panel == null
        entries = EpisodeLogic.arrange(groups, hideSeen, newestFirst)
        showLook()
        val start = (if (keep) focusedHead?.let { EpisodeLogic.headOf(entries, it) }?.takeIf { it >= 0 } else null)
            ?: EpisodeLogic.indexOf(entries, if (keep) focusedId else null).takeIf { it >= 0 }
            ?: EpisodeLogic.startLine(entries, wanted ?: next)
        if (!keep) wanted = null
        // Liste: the lines anew, the start's season from the top (or the focused episode where it was).
        list.setLines(entries.size, { i -> if (entries[i] is EpisodeEntry.Head) px(EpisodeLine.HEAD_H) else px(EpisodeLine.ROW_H) },
            { i -> if (entries[i] is EpisodeEntry.Head) px(EpisodeLine.HEAD_SLOT) else px(EpisodeLine.ROW_SLOT) }, keepFocus = keep)
        if (!keep || list.focusIndex != start) {
            val head = EpisodeLogic.headOf(entries, entries.getOrNull(start)?.group ?: -1)
            if (shownLook == LISTE && hadFocus) list.focusCurrent(start)
            else if (head >= 0 && fitsBelowHead(head, start)) { list.moveTo(head, atTop = true); list.moveTo(start, atTop = false) }
            else list.moveTo(start, atTop = false)
        }
        // Bilder: a block per season shown, made only while Bilder shows (else when it is chosen).
        blocksStale = true
        if (shownLook == BILDER) buildBlocks()
        // Staffeln: the seasons' cards and rows (both kept at the same season, wherever it now stands).
        val wasGroup = cardGroups.getOrNull(cardIndex)
        cardGroups = seasonOrder().filter { g -> !hideSeen || !groups[g].complete }
        val startGroup = entries.getOrNull(start)?.group ?: 0
        (if (keep) wasGroup else startGroup)?.let { g -> cardGroups.indexOf(g).takeIf { it >= 0 }?.let { cardIndex = it } }
        cardIndex = cardIndex.coerceIn(0, (cardGroups.size - 1).coerceAtLeast(0))
        // The cards' size for this many seasons (a series with two seasons gets larger cards than one with twelve).
        layoutSeasons()
        for (grid in listOf(cards, rows)) {
            grid.setCount(cardGroups.size, keepFocus = keep)
            grid.rebind()
            if (!grid.hasFocus()) grid.moveTo(cardIndex)
            else if (grid.focusIndex != cardIndex) grid.focusCurrent(cardIndex)
        }
        showInfo(cardIndex)
        // A new card size made new cells (the focused one went with the old): the grid focuses its card once laid out.
        if (hadFocus && !hasFocus()) { if (shownLook == STAFFELN) seasonGrid.focusCurrent(cardIndex) else defaultFocus()?.requestFocus() }
        panel?.refresh()
    }

    /** Whether line [at] still shows with its season's head at the list's top. */
    private fun fitsBelowHead(head: Int, at: Int): Boolean {
        var y = 0f
        for (i in head until at) y += if (entries[i] is EpisodeEntry.Head) px(EpisodeLine.HEAD_SLOT) else px(EpisodeLine.ROW_SLOT)
        return y + px(EpisodeLine.ROW_H) + 2 * pad <= px(CONTENT_BOTTOM - TOP)
    }

    private fun seasonOrder(): List<Int> = if (newestFirst) groups.indices.reversed().toList() else groups.indices.toList()

    private fun focusedEpisode(): MediaItem? = (findFocus() as? FocusItem)?.payload as? MediaItem

    // ---- the looks -------------------------------------------------------------------------------------------------

    private fun account(): String = MediaRepo.account(act).ifEmpty { "default" }

    private fun readLooks() {
        val w = cfg.obj("watch").optJSONObject("episodes")
        // Per profile; the one setting before profiles had their own (`watch.episodes` itself) until a profile sets its own.
        val o = w?.optJSONObject(account()) ?: w?.takeIf { it.has("look") }
        look = when (o?.optString("look")) { BILDER, OLD_RASTER -> BILDER; STAFFELN -> STAFFELN; else -> LISTE }
        withText = o?.optBoolean("text", true) ?: true
        hideSeen = o?.optBoolean("hideSeen", false) ?: false
        newestFirst = o?.optBoolean("newestFirst", false) ?: false
        seasonCovers = o?.optString("seasons") != SEASONS_LIST
        seasonInfo = o?.optBoolean("seasonInfo", true) ?: true
    }

    private fun saveLooks() {
        val w = cfg.obj("watch")
        val all = w.optJSONObject("episodes")?.takeIf { !it.has("look") } ?: JSONObject()
        all.put(account(), JSONObject().put("look", look).put("text", withText).put("hideSeen", hideSeen).put("newestFirst", newestFirst)
            .put("seasons", if (seasonCovers) SEASONS_COVERS else SEASONS_LIST).put("seasonInfo", seasonInfo))
        w.put("episodes", all)
        cfg.changed()
    }

    private fun showLook() {
        val l = shownLook
        list.visibility = if (l == LISTE) VISIBLE else GONE
        pics.visibility = if (l == BILDER) VISIBLE else GONE
        staffeln.visibility = if (l == STAFFELN) VISIBLE else GONE
    }

    /** The recycler that holds the tab's first focus. */
    val content: Recycling?
        get() = when (shownLook) {
            LISTE -> list
            BILDER -> blocks.getOrNull(blockOfStart())?.row
            else -> seasonGrid
        }

    /** Where Down from the tab lands: the next episode (its season's card in Staffeln). */
    fun defaultFocus(): View? = when (shownLook) {
        LISTE -> list.cellFor(list.focusIndex)
        BILDER -> blocks.getOrNull(blockOfStart())?.let { b -> b.row.cellFor(b.row.focusIndex) }
        else -> seasonGrid.let { it.cellFor(it.focusIndex) }
    }

    /** Focuses [defaultFocus] (the recycler takes it over once it can). */
    fun focusDefault(): Boolean {
        // Before the episodes came the press is kept: they take the focus when they come ([load]).
        if (!loaded) { focusWhenLoaded = act.root.findFocus(); return true }
        val c = content ?: return false
        if (shownLook == BILDER) scrollToBlock(blockOfStart(), animate = false)
        return c.focusCurrent()
    }

    /** The block the tab starts on: the one with the focused or the next episode. */
    private fun blockOfStart(): Int {
        val id = (focusedEpisode() ?: wanted ?: next)?.id
        val i = blocks.take(shownBlocks).indexOfFirst { b -> b.items.any { it.id == id } }
        return if (i >= 0) i else lastBlock.coerceIn(0, (shownBlocks - 1).coerceAtLeast(0))
    }

    private var lastBlock = 0

    /** „Darstellung“ (the header's view tool on this tab). */
    fun openLooks() {
        if (panel != null || !loaded) return
        panelFrom = act.root.findFocus()
        val p = LooksPanel(context, th, PANEL_W)
        page.put(p, right - px(PANEL_W), px(LooksPanel.TOP), px(PANEL_W), 0f)
        p.onResize = { (p.layoutParams as LayoutParams).let { lp -> lp.height = p.wantedHeight.toInt(); p.layoutParams = lp } }
        panel = p
        showLines(p)
        for (v in listOf(list, pics, staffeln)) v.alpha = LooksPanel.DIM
    }

    /**
     * The panel's lines for the look now ([focusLooks]: the focus on the looks' pills, after a look was chosen): the
     * group „Staffeln“ only while Staffeln is the look, „Springen zu“ with the seasons the look shows.
     */
    private fun showLines(p: LooksPanel, focusLooks: Boolean = false) {
        val looks = listOf(LISTE, BILDER, STAFFELN)
        val seasonsShown = if (shownLook == STAFFELN) cardGroups else seasonOrder().filter { g -> entries.any { it.group == g } }
        val segments = LooksPanel.Line.Segments(listOf(t("view.list"), t("focus.episodes.pictures"), t("series.tab.seasons")),
            chosen = { looks.indexOf(look) }) { i ->
            val was = look
            setLook(looks[i])
            if (look != was) panel?.let { showLines(it, focusLooks = true) }
        }
        val lines = ArrayList<LooksPanel.Line>()
        lines += LooksPanel.Line.Label(t("view.panel"))
        lines += segments
        lines += LooksPanel.Line.Choice(t("focus.view.way"), { listOf(t("focus.episodes.oldest"), t("focus.episodes.newest")) },
            { if (newestFirst) 1 else 0 }) { i -> newestFirst = i == 1; saveLooks(); arrange(keep = true) }
        lines += LooksPanel.Line.Toggle(t("focus.episodes.hide_seen"), { hideSeen }) { on -> hideSeen = on; saveLooks(); arrange(keep = true) }
        lines += LooksPanel.Line.Toggle(t("focus.episodes.text"), { withText }) { on -> withText = on; saveLooks(); list.rebind() }
        if (look == STAFFELN) {
            lines += LooksPanel.Line.Separator
            lines += LooksPanel.Line.Label(t("series.tab.seasons"))
            lines += LooksPanel.Line.Choice(t("focus.seasons.as"), { listOf(t("focus.seasons.covers"), t("view.list")) },
                { if (seasonCovers) 0 else 1 }) { i -> setSeasonCovers(i == 0) }
            lines += LooksPanel.Line.Toggle(t("focus.seasons.details"), { seasonInfo }) { on -> setSeasonInfo(on) }
        }
        lines += LooksPanel.Line.Separator
        lines += LooksPanel.Line.Label(t("focus.episodes.jump"))
        lines += LooksPanel.Line.Chips(seasonsShown.map { seasonName(groups[it]) }, chosen = { seasonsShown.indexOf(currentGroup()) }) { i ->
            closePanel(focusBack = false)
            jumpTo(seasonsShown[i])
        }
        p.show(lines, if (focusLooks) segments else null)
        p.onResize()
    }

    private fun setLook(l: String) {
        if (l == look && drilled < 0) return
        look = l
        drilled = -1
        saveLooks()
        showLook()
        if (l == BILDER) { if (blocksStale) buildBlocks(); scrollToBlock(blockOfStart(), animate = false) }
        if (l == STAFFELN) showInfo(seasonGrid.focusIndex)
    }

    /** „Staffeln als“: the cards or the rows, at the same season. */
    private fun setSeasonCovers(on: Boolean) {
        if (on == seasonCovers) return
        seasonCovers = on
        saveLooks()
        layoutSeasons()
        seasonGrid.moveTo(cardIndex)
    }

    /** „Details rechts“: the details column, or the grid across the whole width. */
    private fun setSeasonInfo(on: Boolean) {
        if (on == seasonInfo) return
        seasonInfo = on
        saveLooks()
        layoutSeasons()
        showInfo(cardIndex)
    }

    /** Back in the tab: the panel's list, the panel, the Liste of a season card; false: nothing of its own was open. */
    fun dismiss(): Boolean {
        panel?.let { p -> if (!p.back()) closePanel(focusBack = true); return true }
        if (drilled >= 0) { undrill(); return true }
        return false
    }

    fun closePanel(focusBack: Boolean) {
        val p = panel ?: return
        panel = null
        for (v in listOf(list, pics, staffeln)) v.alpha = 1f
        if (focusBack) (panelFrom?.takeIf { it.isAttachedToWindow && it.isShown } ?: defaultFocus())?.requestFocus()
        else p.findFocus()?.clearFocus()
        page.removeView(p)
        panelFrom = null
    }

    val panelOpen: Boolean get() = panel != null

    /** The season the focus (or the list's top) is in. */
    private fun currentGroup(): Int = when (shownLook) {
        LISTE -> entries.getOrNull(list.focusIndex)?.group ?: 0
        BILDER -> blocks.getOrNull(lastBlock)?.group ?: 0
        else -> cardGroups.getOrElse(cardIndex) { 0 }
    }

    /** „Springen zu“: season [g]'s first episode (its card in Staffeln) takes the focus. */
    private fun jumpTo(g: Int) {
        when (shownLook) {
            LISTE -> {
                val head = EpisodeLogic.headOf(entries, g).takeIf { it >= 0 } ?: return
                val first = if (entries.getOrNull(head + 1) is EpisodeEntry.Episode) head + 1 else head
                list.moveTo(head, atTop = true)
                list.focusCurrent(first)
            }
            BILDER -> blocks.take(shownBlocks).indexOfFirst { it.group == g }.takeIf { it >= 0 }?.let { b -> focusBlock(b, top = true) }
            else -> cardGroups.indexOf(g).takeIf { it >= 0 }?.let { seasonGrid.focusCurrent(it) }
        }
    }

    // ---- Liste -----------------------------------------------------------------------------------------------------

    private fun wireLine(c: EpisodeLine) {
        c.onClick = {
            when (val e = entries.getOrNull(c.lineIndex)) {
                is EpisodeEntry.Head -> seasonOptions(e.group, c)
                is EpisodeEntry.Episode -> act.playMedia(e.item.id, c)
                null -> {}
            }
        }
        c.onLongPress = {
            when (val e = entries.getOrNull(c.lineIndex)) {
                is EpisodeEntry.Head -> seasonOptions(e.group, c)
                is EpisodeEntry.Episode -> episodeOptions(e.item, c)
                null -> {}
            }
        }
    }

    private fun bindLine(c: EpisodeLine, i: Int) {
        c.lineIndex = i
        when (val e = entries.getOrNull(i)) {
            is EpisodeEntry.Head -> groups.getOrNull(e.group)?.let { g -> c.bindHead(seasonName(g), g.complete, headState(g)) }
            is EpisodeEntry.Episode -> c.bindEpisode(e.item, withText, e.item.id in marked)
            null -> {}
        }
    }

    // ---- Bilder ----------------------------------------------------------------------------------------------------

    /** The blocks show older data than [groups] (built only while Bilder shows). */
    private var blocksStale = true

    private fun buildBlocks() {
        blocksStale = false
        val order = seasonOrder().filter { g -> EpisodeLogic.shown(groups[g], hideSeen, newestFirst).isNotEmpty() }
        while (blocks.size < order.size) blocks += makeBlock(blocks.size)
        order.forEachIndexed { k, g ->
            val b = blocks[k]
            b.group = g
            b.items = EpisodeLogic.shown(groups[g], hideSeen, newestFirst)
            b.head.bindHead(seasonName(groups[g]), groups[g].complete, headState(groups[g]))
            b.head.visibility = VISIBLE
            b.row.visibility = VISIBLE
            val focusedHere = b.row.hasFocus()
            b.row.setCount(b.items.size, keepFocus = focusedHere)
            // A row starts at its episode to continue (the next one, else the first not watched).
            if (!focusedHere) b.row.moveTo(b.items.indexOfFirst { it.id == (wanted ?: next)?.id }.takeIf { it >= 0 }
                ?: b.items.indexOfFirst { !it.played }.takeIf { it >= 0 } ?: 0)
            b.row.rebind()
        }
        for (k in order.size until blocks.size) {
            blocks[k].head.visibility = GONE
            blocks[k].row.visibility = GONE
            blocks[k].row.setCount(0, keepFocus = false)
        }
        shownBlocks = order.size
        lastBlock = blockOfStart()
        if (shownLook == BILDER && !hasFocus()) scrollToBlock(lastBlock, animate = false)
    }

    private fun makeBlock(k: Int): Block {
        val top = px(TOP + k * BLOCK_PITCH)
        val head = EpisodeLine(context, th, contentW)
        pics.item(head, m, top, contentW, px(EpisodeLine.HEAD_H))
        lateinit var block: Block
        val row = RecyclingRow(context, px(STILL_W), px(STILL_H + 80f), px(STILL_GAP), {
            StillCell(context, th, px(STILL_W), px(STILL_H)).also { c ->
                c.onClick = { (c.payload as? MediaItem)?.let { act.playMedia(it.id, c) } }
                c.onLongPress = { (c.payload as? MediaItem)?.let { episodeOptions(it, c) } }
                keys(c) { code ->
                    val i = blocks.indexOf(block)
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_UP -> { scrollToBlock(i, animate = true); block.head.requestFocus() }
                        KeyEvent.KEYCODE_DPAD_DOWN -> { if (i + 1 < shownBlocks) focusBlock(i + 1, top = false); true }
                        KeyEvent.KEYCODE_DPAD_LEFT -> block.row.focusIndex == 0
                        else -> false
                    }
                }
            }
        }) { c, i -> val it = block.items.getOrNull(i); c.bindEpisode(it, it?.id in marked) }
        row.onFocusIndex = { i -> lastBlock = blocks.indexOf(block); block.items.getOrNull(i)?.let { page.followEpisode(it) } }
        // To the screen's right edge: the next stills read on beyond the margin (mockup 12).
        pics.put(row, m + px(18f) - pad, top + px(EpisodeLine.HEAD_SLOT) - pad, px(1920f) - m - px(18f) + 2 * pad, px(STILL_H + 80f) + 2 * pad)
        block = Block(head, row)
        head.onClick = { seasonOptions(block.group, head) }
        head.onLongPress = { seasonOptions(block.group, head) }
        keys(head) { code ->
            val i = blocks.indexOf(block)
            when (code) {
                KeyEvent.KEYCODE_DPAD_DOWN -> block.row.focusCurrent()
                KeyEvent.KEYCODE_DPAD_UP -> if (i > 0) focusBlock(i - 1, top = false) else page.focusStrip()
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> true
                else -> false
            }
        }
        return block
    }

    private fun focusBlock(i: Int, top: Boolean): Boolean {
        val b = blocks.getOrNull(i) ?: return false
        lastBlock = i
        scrollToBlock(i, animate = !top)
        return b.row.focusCurrent()
    }

    /**
     * Scrolls so block [i]'s head stands at the top. Only the blocks in view (it and the one under it) take the focus:
     * the ones scrolled up under the tabs would catch the header's Left/Right (the geometry finds them there).
     */
    private fun scrollToBlock(i: Int, animate: Boolean) {
        pics.to(px(i * BLOCK_PITCH).toInt().coerceAtLeast(0), animate)
        blocks.forEachIndexed { k, b ->
            val shown = k == i || k == i + 1
            b.head.isFocusable = shown
            b.row.descendantFocusability = if (shown) FOCUS_AFTER_DESCENDANTS else FOCUS_BLOCK_DESCENDANTS
        }
    }

    // ---- Staffeln --------------------------------------------------------------------------------------------------

    private fun cardGroupNow(): Int = cardGroups.getOrElse(cardIndex) { -1 }

    /** The right column for card [i]: its season's name, state, the episode to watch there and its buttons' words. */
    private fun showInfo(i: Int) {
        cardIndex = i
        val g = groups.getOrNull(cardGroups.getOrElse(i) { -1 }) ?: run {
            infoTitle.text = ""; infoMeta.text = ""; infoNext.text = ""; infoDesc.text = ""
            return
        }
        infoTitle.text = seasonName(g)
        infoMeta.text = infoState(g)
        val ep = seasonNext(g)
        infoNext.text = ep?.let { MediaText.join(code(it), it.name) }.orEmpty()
        // The season's own description when the library has one, else the episode's it plays from.
        infoDesc.text = g.season.overview.takeIf { it.isNotBlank() }.orEmpty().ifEmpty { ep?.overview.orEmpty() }.replace('\n', ' ')
        val started = ep?.let { EpisodeLogic.started(it) } == true
        infoPlay.label = when {
            ep == null -> t("action.play")
            started -> t("focus.season.resume", ep.episodeNumber)
            g.complete -> t("focus.season.again", ep.episodeNumber)
            else -> t("focus.season.play", ep.episodeNumber)
        }
        infoMark.label = t(if (g.complete) "focus.season.unseen" else "focus.season.seen")
        infoMark.icon = if (g.complete) 0 else R.drawable.ic_check
        staffeln.resize(infoPlay, infoPlay.wantedWidth(px(60f)) - 2 * infoPlay.pad)
        val mx = px(INFO_X) + infoPlay.wantedWidth(px(60f)) - 2 * infoPlay.pad + px(16f)
        staffeln.move(infoMark, mx, px(INFO_BUTTONS))
        staffeln.resize(infoMark, infoMark.wantedWidth(px(60f)) - 2 * infoMark.pad)
        staffeln.move(infoMore, mx + infoMark.wantedWidth(px(60f)) - 2 * infoMark.pad + px(16f), px(INFO_BUTTONS))
    }

    /** The episode a season plays from: the started one, else the first not watched, else its first. */
    private fun seasonNext(g: SeasonGroup): MediaItem? =
        g.started ?: next?.takeIf { n -> g.episodes.any { it.id == n.id } } ?: g.episodes.firstOrNull { !it.played } ?: g.episodes.firstOrNull()

    /** OK on a card: Liste from its season (the look stays Staffeln; Back returns to the card). */
    private fun drill(g: Int) {
        if (g < 0) return
        drilled = cardGroups.indexOf(g)
        showLook()
        val head = EpisodeLogic.headOf(entries, g).takeIf { it >= 0 } ?: return
        val ep = seasonNext(groups[g])
        val at = EpisodeLogic.indexOf(entries, ep?.id).takeIf { it >= 0 } ?: (head + 1).coerceAtMost(entries.size - 1)
        list.moveTo(head, atTop = true)
        list.focusCurrent(at)
    }

    private fun undrill() {
        val k = drilled
        drilled = -1
        showLook()
        seasonGrid.focusCurrent(k)
    }

    // ---- the seasons' words ----------------------------------------------------------------------------------------

    private fun seasonName(g: SeasonGroup): String = SeasonWords.name(g.season)

    /** A head's state ([SeasonWords.state]). */
    private fun headState(g: SeasonGroup): String = SeasonWords.state(g)

    /** The right column's and the options' line ([SeasonWords.info]). */
    private fun infoState(g: SeasonGroup): String = SeasonWords.info(g)

    private fun code(e: MediaItem) = t("focus.episode_code", e.seasonNumber, e.episodeNumber)

    // ---- options and marks -----------------------------------------------------------------------------------------

    /** A season's options (its head's OK, a card's long OK, ⋯): Weiterschauen F4, Von vorne F1, mark it watched or not. */
    private fun seasonOptions(gi: Int, from: View) {
        val g = groups.getOrNull(gi) ?: return
        val ep = seasonNext(g)
        val first = g.episodes.firstOrNull()
        val entries = ArrayList<SheetEntry>()
        if (ep != null) {
            val started = EpisodeLogic.started(ep)
            entries += SheetEntry(Glyphs.PLAY, t(if (started) "action.resume" else "action.play"),
                MediaText.join(t("focus.episode_short", ep.episodeNumber), if (started) MediaText.left(ep) else "")) { playSeason(g, from, fromStart = false) }
        }
        if (first != null) entries += SheetEntry(Glyphs.START, t("action.from_start"), t("focus.episode_short", first.episodeNumber)) {
            act.playMedia(first.id, from, 0L)
        }
        if (g.watched < g.total || g.started != null) entries += SheetEntry(Glyphs.TICK, t("focus.season.mark_played")) { markSeason(g, true, from) }
        if (g.watched > 0) entries += SheetEntry(-1, t("focus.season.mark_unplayed")) { markSeason(g, false, from) }
        page.openSheet(OptionsSheet(page, from, seasonName(g), infoState(g), entries, emptyList()))
    }

    private fun playSeason(g: SeasonGroup, from: View, fromStart: Boolean) {
        val ep = seasonNext(g) ?: return
        act.playMedia(ep.id, from, if (fromStart) 0L else Player.RESUME)
    }

    /** An episode's options on a long OK (never empty): Weiterschauen/Abspielen, Von vorne, its mark, Bis hier gesehen. */
    private fun episodeOptions(e: MediaItem, from: View) {
        val started = EpisodeLogic.started(e)
        val entries = ArrayList<SheetEntry>()
        entries += SheetEntry(Glyphs.PLAY, t(if (started) "action.resume" else "action.play"), if (started) MediaText.left(e) else "") {
            act.playMedia(e.id, from, Player.RESUME)
        }
        if (started || e.played) entries += SheetEntry(Glyphs.START, t("action.from_start")) { act.playMedia(e.id, from, 0L) }
        entries += SheetEntry(Glyphs.TICK, t(if (e.played) "action.mark_unplayed" else "action.mark_played")) {
            mark(listOf(e), !e.played, from, t(if (e.played) "focus.mark.episode_unplayed_question" else "focus.mark.episode_question", code(e)),
                t(if (e.played) "focus.mark.episode_unplayed_done" else "focus.mark.episode_done", code(e)))
        }
        val upTo = EpisodeLogic.upTo(all, e)
        if (!upTo.empty) entries += SheetEntry(Glyphs.TICK, t("focus.mark.upto"), t("focus.mark.upto_hint", code(e))) {
            markChange(upTo, true, from, t("focus.mark.upto_question", code(e)), t("focus.mark.upto_done", code(e)))
        }
        val meta = MediaText.join(MediaText.runtime(e.runtimeMinutes),
            if (started && e.positionMs > 0) t("focus.resume_at_lower", MediaText.clock(e.positionMs)) else if (e.played) t("media.watched") else "")
        page.openSheet(OptionsSheet(page, from, MediaText.join(code(e), e.name), meta, entries, emptyList()))
    }

    private fun markSeason(g: SeasonGroup, played: Boolean, from: View) {
        mark(g.episodes, played, from, t(if (played) "season.confirm_played" else "season.confirm_unplayed", g.season.number),
            t(if (played) "focus.mark.season_done" else "focus.mark.season_unplayed_done", g.season.number))
    }

    /** The whole series (the page's ⋯): every episode watched or not. */
    fun markSeries(played: Boolean, from: View) {
        mark(all, played, from, t(if (played) "focus.mark.series_question" else "focus.mark.series_unplayed_question", seriesName),
            t(if (played) "focus.mark.series_done" else "focus.mark.series_unplayed_done"))
    }

    /** Whether the series has episodes watched ([played]) or not watched yet. */
    fun hasEpisodes(played: Boolean): Boolean = all.any { it.played == played }

    /** Every episode (for a random one). */
    val episodes: List<MediaItem> get() = all

    private fun mark(items: List<MediaItem>, played: Boolean, from: View, question: String, done: String) =
        markChange(EpisodeLogic.change(items, played), played, from, question, done)

    /**
     * Marks [change]'s episodes: at once when one episode without a position changes, else after one question with them
     * outlined; then the toast („Weiter mit S3 F1“ after a watched mark).
     */
    private fun markChange(change: EpisodeLogic.Change, played: Boolean, from: View, question: String, done: String) {
        if (change.empty) return
        val apply = {
            val ids = change.episodes.map { it.id }
            MediaRepo.setPlayedAll(act, EpisodeLogic.calls(groups, change), played) { ok ->
                if (!ok) { act.say(t("action.failed"), 4); return@setPlayedAll }
                val after = if (played) EpisodeLogic.nextAfter(all, ids) else null
                page.toast(done, after?.let { t("focus.mark.next", code(it)) }.orEmpty())
            }
        }
        if (!change.asks) return apply()
        marked.clear()
        change.episodes.forEach { marked += it.id }
        redraw()
        page.openSheet(AskSheet(page, from, question, body(change, played), t("action.mark"), onDone = { marked.clear(); redraw() }) { apply() })
    }

    private fun redraw() {
        list.rebind()
        for (k in 0 until shownBlocks) blocks[k].row.rebind()
    }

    /** What a mark changes, in words: the outlined episodes and the positions they forget. */
    private fun body(change: EpisodeLogic.Change, played: Boolean): String {
        val eps = change.episodes
        val oneSeason = eps.map { it.seasonNumber }.distinct().size == 1
        fun name(e: MediaItem) = if (oneSeason) t("focus.mark.episode_word", e.episodeNumber) else code(e)
        val run = EpisodeLogic.run(eps)
        val first = when {
            eps.size == 1 -> t(if (played) "focus.mark.one" else "focus.mark.one_off", name(eps[0]))
            run != null -> t(if (played) "focus.mark.run" else "focus.mark.run_off", run.first, run.last)
            else -> t(if (played) "focus.mark.many" else "focus.mark.many_off", eps.size)
        }
        val pos = change.positions
        // One episode that also loses its place: one sentence (mockup 10: „Folge 4 bekommt ✓ und vergisst ihre Stelle …“).
        if (played && eps.size == 1 && pos.size == 1) return t("focus.mark.one_position", name(eps[0]), MediaText.clock(eps[0].positionMs))
        val second = when {
            pos.size == 1 -> t("focus.mark.position", name(pos[0]), MediaText.clock(pos[0].positionMs))
            pos.size > 1 -> t("focus.mark.positions", pos.size)
            else -> ""
        }
        return if (second.isEmpty()) first else "$first $second"
    }

    override fun onDetachedFromWindow() {
        closePanel(focusBack = false)
        super.onDetachedFromWindow()
    }

    companion object {
        private const val LISTE = "list"
        private const val BILDER = "pictures"
        private const val STAFFELN = "seasons"
        /** The look „Raster“ of the episodes page before variant E: shown as Bilder. */
        private const val OLD_RASTER = "grid"
        /** The content's top under the tab row (a head's or a card's top). */
        const val TOP = 240f
        private const val CLIP_TOP = 230f
        private const val BLOCK_PITCH = 400f
        private const val STILL_W = 400f
        private const val STILL_H = 225f
        private const val STILL_GAP = 28f
        private const val CARDS_TOP = 250f
        /** Staffeln's grid beside the details column (five cards a row); without them the content's width. */
        private const val CARDS_W = 936f
        /** The room between two rows of cards (between two cards: [EpisodeLogic.CARD_GAP] at least). */
        private const val SEASON_ROW_GAP = 20f
        private const val SEASONS_COVERS = "covers"
        private const val SEASONS_LIST = "list"
        private const val INFO_X = 1120f
        private const val INFO_BUTTONS = 500f
        private const val PANEL_W = 500f
    }
}
