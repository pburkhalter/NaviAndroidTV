package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.RectF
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
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.FRound
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.MetaPart
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.metaLine
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.MediaText
import ch.pburkhalter.navitv.ui.pages.PersonCell
import ch.pburkhalter.navitv.ui.pages.bindPerson
import ch.pburkhalter.navitv.ui.pages.libraryView
import ch.pburkhalter.navitv.ui.pages.openDetails
import ch.pburkhalter.navitv.ui.pages.openPerson
import ch.pburkhalter.navitv.ui.pages.playItem
import ch.pburkhalter.navitv.ui.pages.requestActions
import ch.pburkhalter.navitv.ui.pages.requestDetails
import ch.pburkhalter.navitv.ui.pages.trailerAction
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * A movie's or a series' details in Fokus (mockups `film_details`, `details`, `*_mehr`): the poster at the left (420 ×
 * 630) with ▶ (Weiter bei … / Weiter · S2 F4 / Abspielen), ☆ and „…“ under it, together exactly as wide as the poster;
 * „…“ opens the other ways above the buttons over the dimmed poster (Von vorne, the trailer, gesehen / ungesehen
 * markieren). At the right the title, one line of facts, the chapters Übersicht · Folgen › (a series) · Ähnliche ·
 * Besetzung, and the chosen chapter beside them; a chapter is chosen by focusing it. The colour field is the title's
 * backdrop. Data only through [MediaRepo].
 */
@SuppressLint("ViewConstructor")
internal class FocusDetailsPage(host: StackHost) : StackPage(host) {
    private var item: MediaItem? = null
    private var details: MediaDetails? = null
    private var next: MediaItem? = null
    private var req = 0
    /** [MediaRepo.changes] when the details were asked (back from playback: the resume point, the next episode, ✓). */
    private var askedChanges = -1

    private val poster = item(MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = px(10f) },
        px(176f), px(170f), px(POSTER_W), px(630f))
    private val play = item(FButton(context, th, t("action.play"), R.drawable.ic_play_fill, centred = true),
        px(176f), px(840f), px(POSTER_W - 2 * (BTN + GAP)), px(BTN))
    private val star = item(FRound(context, th, R.drawable.ic_home_star_outline, t("action.save")),
        px(176f + POSTER_W - 2 * BTN - GAP), px(840f), px(BTN), px(BTN))
    private val more = item(FRound(context, th, R.drawable.ic_more_horiz, t("focus.more")),
        px(176f + POSTER_W - BTN), px(840f), px(BTN), px(BTN))
    private val title = text(textPaint(px(76f), th.ink, 700), px(COL), px(228f), right - px(COL))
    private val meta = text(textPaint(px(22f), th.muted), px(COL), px(285f), right - px(COL))
    /** The request service's word on a library title („◐ Teilweise verfügbar“ while a season is missing, H2). */
    private val chip = metaLine(th, px(COL), px(334f), right - px(COL), px(22f), th.muted)
    private var request: RequestDetails? = null

    private val chapters = ArrayList<Chapter>()
    private val bodies = ArrayList<FixedLayer>()
    private val bodyW = right - px(BODY)

    // Übersicht: the overview, who made it and who is in it, the rating.
    private val overview = FixedLayer(context)
    private val desc = overview.text(textPaint(px(23f), th.ink, 300), 0f, px(30f), bodyW, maxLines = 4)
    private val factKeys = ArrayList<BaselineText>()
    private val factValues = ArrayList<BaselineText>()
    private val score = overview.text(textPaint(px(34f), th.ink, 500), 0f, 0f, bodyW)
    private val scoreLabel = overview.text(textPaint(px(19f), th.muted), 0f, 0f, bodyW)

    // Folgen: what the series has, OK opens its episodes.
    private val episodes = FixedLayer(context)
    private val seasonsLine = episodes.text(textPaint(px(26f), th.ink, 500), 0f, px(34f), bodyW)
    private val nextLine = episodes.text(textPaint(px(22f), th.muted), 0f, px(74f), bodyW, maxLines = 2)

    // Ähnliche and Besetzung: recycled rows of posters and people.
    private var similar: List<MediaItem> = emptyList()
    private var people: List<Person> = emptyList()
    private val similarBody = FixedLayer(context)
    private val similarRow: RecyclingRow<MediaCard>
    private val castBody = FixedLayer(context)
    private val castRow: RecyclingRow<PersonCell>

    private var menu: Menu? = null
    private var chosen = 0

    override val crumb: String? get() = item?.title
    override var art: String? = null
        private set

    init {
        for (i in 0 until FACTS) {
            factKeys += overview.text(textPaint(px(22f), th.muted), 0f, 0f, px(150f))
            factValues += overview.text(textPaint(px(22f), th.ink), px(150f), 0f, bodyW - px(150f), maxLines = 2)
        }
        val pad = rimPad(th)
        val sw = px(180f)
        similarRow = RecyclingRow(context, sw, px(270f), px(32f), {
            MediaCard(context, th, MediaCard.PICTURE).also { c ->
                c.radius = px(8f)
                c.onClick = { (c.payload as? MediaItem)?.let { openDetails(host, it) } }
            }
        }) { c, i ->
            val it = similar.getOrNull(i)
            c.payload = it
            c.title = it?.title.orEmpty()
            c.image = null
            c.loadPicture(it?.image(ImageKind.POSTER, sw.toInt()), sw.toInt(), px(270f).toInt()) { b -> c.image = b }
        }
        similarBody.put(similarRow, -pad.toFloat(), -pad.toFloat(), bodyW + 2 * pad, px(270f) + 2 * pad)
        val cw = (bodyW - 3 * px(24f)) / 4
        castRow = RecyclingRow(context, cw, px(PersonCell.HEIGHT), px(24f), {
            PersonCell(context, th).also { c -> c.onClick = { (c.payload as? Person)?.let { p -> openPerson(host, p, item?.title.orEmpty()) } } }
        }) { c, i -> bindPerson(c, people, i, px(PersonCell.RADIUS * 2).toInt(), cut = false) }
        castBody.put(castRow, -pad.toFloat(), -pad.toFloat(), bodyW + 2 * pad, px(PersonCell.HEIGHT) + 2 * pad)

        play.onClick = { item?.let { start(it, Player.RESUME) } }
        star.onClick = { toggleSaved() }
        more.onClick = { openMenu() }
        for (b in listOf(play, star, more)) keys(b) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN }
    }

    override fun defaultFocus(): View = play

    override fun onShown() { item?.let { if (askedChanges != MediaRepo.changes) refresh(it) } }
    override fun libraryChanged() = onShown()

    /** Shows [it]; its details, the next episode (a series) and the poster follow from the library. */
    fun bind(it: MediaItem) {
        val r = ++req
        closeMenu()
        item = it
        details = null
        request = null
        chip.set(emptyList())
        next = null
        similar = emptyList()
        people = emptyList()
        similarRow.setCount(0, keepFocus = false)
        castRow.setCount(0, keepFocus = false)
        poster.image = null
        poster.title = it.title
        poster.loadPicture(it.image(ImageKind.POSTER, px(POSTER_W).toInt()), px(POSTER_W).toInt(), px(630f).toInt()) { b -> poster.image = b }
        art = ThemeArt.artOf(th, it.image(ImageKind.BACKDROP, 1280))
        buildChapters(it.kind == MediaKind.SERIES)
        fill(it)
        askedChanges = MediaRepo.changes
        MediaRepo.details(act, it.id) { d ->
            if (r != req || d == null) return@details
            details = d
            item = d.item
            similar = d.similar
            people = d.people
            similarRow.setCount(similar.size, keepFocus = false)
            similarRow.rebind()  // cells already placed keep their old item otherwise
            castRow.setCount(people.size, keepFocus = false)
            castRow.rebind()  // cells already placed keep their old item otherwise
            fill(d.item)
            // The request service's view of it (when one is ready): what is missing, the request and problem actions.
            requestDetails(this, d.item) { rd ->
                if (r != req || rd == null) return@requestDetails
                val v = libraryView(rd, d.seasons.filter { s -> s.episodeCount > 0 }.map { s -> s.number }.toSet())
                request = v
                chip.set(if (v.title.status == Availability.PARTIAL) listOf(MetaPart.Chip(t("requests.status.partial"), Glyphs.HALF)) else emptyList())
            }
            host.artChanged(this)
            act.kit.onShow(act.current ?: return@details)
        }
        if (it.kind == MediaKind.SERIES) MediaRepo.nextUp(act, it.id) { ep ->
            if (r != req) return@nextUp
            next = ep
            fill(item ?: return@nextUp)
        }
        host.artChanged(this)
    }

    /**
     * The details of [it] again in place (the rows, the chapter and the focus stay): what played meanwhile shows on the
     * play button, the next episode and ✓. Before the first answer came, [bind] once more.
     */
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
        if (it.kind == MediaKind.SERIES) MediaRepo.nextUp(act, it.id) { ep ->
            if (r != req) return@nextUp
            next = ep
            fill(item ?: return@nextUp)
        }
    }

    /** The texts of [it] (and its details and next episode, when they came). */
    private fun fill(it: MediaItem) {
        val d = details
        val series = it.kind == MediaKind.SERIES
        title.text = it.title
        val genres = (d?.genres ?: it.genres).take(2).joinToString(", ")
        meta.text = listOf(
            if (series) MediaText.years(it) else if (it.year > 0) it.year.toString() else "",
            genres,
            if (series) MediaText.join(MediaText.seasons(it.seasonCount), if (d != null) episodesOf(d) else "") else MediaText.runtime(it.runtimeMinutes),
            MediaText.age(it.ageRating),
        ).filter { s -> s.isNotEmpty() }.joinToString("   |   ")
        desc.text = it.overview.orEmpty()
        star.icon = if (it.favorite) R.drawable.ic_home_star else R.drawable.ic_home_star_outline
        star.on = it.favorite
        play.label = playLabel(it)
        layoutFacts(d)
        val n = next
        seasonsLine.text = MediaText.seasons(it.seasonCount)
        nextLine.text = if (n != null) t("focus.next_episode", MediaText.episodeLine(n)) else t("focus.episodes_hint")
    }

    private fun episodesOf(d: MediaDetails): String = d.seasons.sumOf { it.episodeCount }.takeIf { it > 0 }?.let { MediaText.episodes(it) }.orEmpty()

    private fun playLabel(it: MediaItem): String {
        if (it.kind == MediaKind.SERIES) {
            val n = next ?: return t("action.play")
            val first = n.seasonNumber <= 1 && n.episodeNumber <= 1 && n.progress < 0.01f
            return if (first) t("action.play") else t("focus.resume_episode", n.seasonNumber, n.episodeNumber)
        }
        return if (it.progress in 0.01f..0.95f && it.positionMs > 0) t("focus.resume_at", MediaText.clock(it.positionMs)) else t("action.play")
    }

    /** Regie / Idee and the first three actors, then the rating (the library's community rating, when it has one). */
    private fun layoutFacts(d: MediaDetails?) {
        val ppl = d?.people.orEmpty()
        val made = ppl.filter { it.kind == PersonKind.DIRECTOR || it.kind == PersonKind.WRITER }.take(1)
        val cast = ppl.filter { it.kind == PersonKind.ACTOR }.take(3)
        val rows = ArrayList<Pair<String, String>>()
        made.firstOrNull()?.let { rows += (if (it.kind == PersonKind.DIRECTOR) t("cast.kind.director") else t("cast.kind.writer")) to it.name }
        if (cast.isNotEmpty()) rows += t("focus.with") to cast.joinToString(", ") { it.name }
        var y = px(30f) + desc.boxHeight + px(30f)
        for (i in 0 until FACTS) {
            val r = rows.getOrNull(i)
            factKeys[i].text = r?.first.orEmpty()
            factValues[i].text = r?.second.orEmpty()
            overview.moveY(factKeys[i], y - factKeys[i].ascent)
            overview.moveY(factValues[i], y - factValues[i].ascent)
            if (r != null) y += px(34f) * (if (factValues[i].paint.measureText(r.second) > bodyW - px(150f)) 2 else 1) + px(10f)
        }
        val rating = item?.rating ?: 0f
        score.text = if (rating > 0f) MediaText.rating(rating) + "/10" else ""
        scoreLabel.text = if (rating > 0f) t("focus.community") else ""
        y += px(40f)
        overview.moveY(score, y)
        overview.moveY(scoreLabel, y + score.boxHeight.toFloat())
    }

    private fun buildChapters(series: Boolean) {
        val labels = ArrayList<Pair<String, FixedLayer>>()
        labels += t("focus.chapter.overview") to overview
        if (series) labels += t("action.episodes") to episodes
        labels += t("focus.chapter.similar") to similarBody
        labels += t("cast.title") to castBody
        if (chapters.size == labels.size && chapters.map { it.label } == labels.map { it.first }) { choose(0); return }
        for (c in chapters) removeView(c)
        for (b in bodies) removeView(b)
        chapters.clear(); bodies.clear()
        labels.forEachIndexed { i, (l, body) ->
            val c = item(Chapter(context, th, l), px(COL - 22f), px(400f + i * 64f), px(240f), px(56f))
            c.onFocus = { choose(i) }
            if (body === episodes) c.onClick = { openEpisodes() }
            c.arrow = body === episodes
            chapters += c
            bodies += body
            if (body.parent == null) put(body, px(BODY), px(400f), bodyW, px(560f))
        }
        choose(0)
    }

    private fun choose(i: Int) {
        chosen = i
        chapters.forEachIndexed { j, c -> c.chosen = j == i }
        bodies.forEachIndexed { j, b -> b.visibility = if (j == i) View.VISIBLE else View.GONE }
    }

    private fun openEpisodes() {
        val it = item ?: return
        host.push(host.page(FocusEpisodesPage::class.java) { FocusEpisodesPage(host) }.also { p -> p.bind(it.id, it.title, next) })
    }

    private fun start(it: MediaItem, startMs: Long) {
        if (it.kind == MediaKind.SERIES) playItem(this, it, play, startMs) else act.playMedia(it.id, play, startMs)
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

    // ---- „…“: the other ways, above the buttons --------------------------------------------------------------------

    private fun openMenu() {
        val it = item ?: return
        val entries = ArrayList<Menu.Entry>()
        val series = it.kind == MediaKind.SERIES
        // The request service's actions first (owner's mockup `details_serie_fehlt`), then the other ways.
        val asks = requestActions(this, it, request, { more }, { bind(it) }, current = { next })
        for (a in asks) entries += Menu.Entry(a.label) { a.run() }
        if (asks.isNotEmpty()) entries += Menu.Entry(null)
        entries += Menu.Entry(t("action.from_start_long")) {
            if (!series) act.playMedia(it.id, more, 0L)
            else MediaRepo.episodes(act, it.id, null) { all -> all?.firstOrNull()?.let { ep -> if (isShown) act.playMedia(ep.id, more, 0L) } }
        }
        trailerAction(act, more, details?.trailers.orEmpty(), details?.trailerUrls.orEmpty())?.let { a -> entries += Menu.Entry(a.label) { a.run() } }
        entries += Menu.Entry(t("focus.tracks"), trackHint()) { post { openTracks() } }
        entries += Menu.Entry(null) {}
        entries += Menu.Entry(t(if (it.played) "action.mark_unplayed" else if (series) "focus.mark_series_played" else "action.mark_played")) {
            // The library's change brings the details again ([libraryChanged]).
            MediaRepo.setPlayed(act, it.id, !it.played) { ok -> if (!ok) act.say(t("action.failed"), 4) }
        }
        showMenu(Menu(context, th, entries, { closeMenu() }))
    }

    // ---- Audio & Untertitel: chosen before playing, passed to the player as wishes (languages, „aus“) ---------------

    private var audioPick = 0
    private var subtitlePick = 0

    private fun trackHint(): String = if (audioPick == 0 && subtitlePick == 0) t("focus.tracks.default")
        else listOf(AUDIO[audioPick], SUBS[subtitlePick]).joinToString(" · ") { langName(it, audio = it === AUDIO[audioPick]) }

    private fun langName(code: String?, audio: Boolean): String = when (code) {
        null -> t("focus.tracks.default")
        OFF -> t("focus.tracks.off")
        else -> java.util.Locale.forLanguageTag(code).getDisplayLanguage(ch.pburkhalter.navitv.core.I18n.locale)
    }

    private fun openTracks() {
        val it = item ?: return
        val entries = listOf(
            Menu.Entry(t("focus.tracks.audio"), langName(AUDIO[audioPick], true), step = { d ->
                audioPick = (audioPick + d + AUDIO.size) % AUDIO.size; langName(AUDIO[audioPick], true) }),
            Menu.Entry(t("focus.tracks.subtitles"), langName(SUBS[subtitlePick], false), step = { d ->
                subtitlePick = (subtitlePick + d + SUBS.size) % SUBS.size; langName(SUBS[subtitlePick], false) }),
            Menu.Entry(null),
            Menu.Entry(t("focus.tracks.play")) { startWith(it) },
        )
        showMenu(Menu(context, th, entries, { closeMenu() }))
    }

    /** Plays [it] (a series: its next episode) with the chosen languages. */
    private fun startWith(it: MediaItem) {
        val a = AUDIO[audioPick]
        val s = SUBS[subtitlePick]
        if (it.kind != MediaKind.SERIES) return act.playMedia(it.id, more, Player.RESUME, a, s)
        val ep = next ?: return start(it, Player.RESUME)
        act.playMedia(ep.id, more, Player.RESUME, a, s)
    }

    private fun showMenu(m: Menu) {
        val h = m.wantedHeight
        put(m, px(176f), px(840f - 16f) - h, px(MENU_W), h)
        poster.alpha = 0.45f
        menu = m
        m.focusFirst()
    }

    private fun closeMenu() {
        val m = menu ?: return
        removeView(m)
        menu = null
        poster.alpha = 1f
        more.requestFocus()
    }

    override fun dismiss(): Boolean {
        if (menu == null) return false
        closeMenu()
        return true
    }

    override fun onHidden() {
        menu?.let { removeView(it); menu = null; poster.alpha = 1f }
        super.onHidden()
    }

    /** A chapter of the list: idle muted, the chosen one in ink with a line at its left, focused filled white. */
    @SuppressLint("ViewConstructor")
    private class Chapter(ctx: Context, th: Theme, val label: String) : FocusItem(ctx, th) {
        private val idle = textPaint(th.px(26f), th.muted, 400)
        private val on = textPaint(th.px(26f), th.ink, 500)
        private val lit = textPaint(th.px(26f), FocusHeader.FOCUS_INK, 500)
        private val fill = fillPaint(th.focusSolid ?: th.ink)
        private val bar = fillPaint(th.ink)
        var chosen = false
            set(v) { if (v == field) return; field = v; invalidate() }
        var arrow = false
        var onFocus: () -> Unit = {}

        init { contentDescription = label }

        override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
            super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
            // Only a focus that stays: Android parks it here for a moment when a row's cell leaves its window.
            removeCallbacks(settled)
            if (gainFocus) postDelayed(settled, SETTLE_MS)
        }

        private val settled = Runnable { if (isFocused) onFocus() }

        override fun onDraw(canvas: Canvas) {
            val f = isFocused
            val r = box.height() / 2
            if (f) canvas.drawRoundRect(box, r, r, fill)
            else if (chosen) canvas.drawRect(box.left, box.top, box.left + th.px(3f), box.bottom, bar)
            val p = if (f) lit else if (chosen) on else idle
            val text = if (arrow) "$label  ›" else label
            canvas.drawText(text, box.left + th.px(22f), box.centerY() - (p.ascent() + p.descent()) / 2, p)
        }

        override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}

        private companion object { const val SETTLE_MS = 120L }
    }

    companion object {
        private const val POSTER_W = 420f
        private const val BTN = 60f
        private const val GAP = 16f
        private const val COL = 720f
        private const val BODY = 1000f
        private const val MENU_W = 470f
        private const val FACTS = 2
        private const val OFF = "off"
        /** The wishes the player understands (docs/api.md → play): a language, „off“; null = Navi's defaults. */
        private val AUDIO = listOf(null, "de", "en", "fr", "it")
        private val SUBS = listOf(null, OFF, "de", "en", "fr", "it")
    }
}

/**
 * Fokus's list of further ways (the details' „…“): rows on a dark panel, a hairline between groups ([Entry] without a
 * label); focused a row fills white with dark text. Up/Down stay inside, Left/Right do nothing, OK runs the row and
 * closes the list, Back closes it ([onClose]).
 */
@SuppressLint("ViewConstructor")
internal class Menu(ctx: Context, private val th: Theme, entries: List<Entry>, private val onClose: () -> Unit, width: Float = 470f) : FixedLayer(ctx) {
    /**
     * A row: OK runs [run] and closes the list; with [step] the row is a choice instead („Sortierung ‹ Name ›“):
     * Left/Right and OK step its value (−1/+1), [step] answers the new value's name, the list stays open.
     */
    class Entry(val label: String?, hint: String = "", val step: ((Int) -> String)? = null, val run: () -> Unit = {}) {
        var hint = hint
    }

    private val panel = fillPaint(0xF518191D.toInt())
    private val line = fillPaint(th.divider)
    private val rows = ArrayList<Row>()
    private val hairlines = ArrayList<Float>()
    val wantedHeight: Float
    private val radius = th.px(18f)

    init {
        setWillNotDraw(false)
        var y = th.px(12f)
        val w = th.px(width - 24f)
        for (e in entries) {
            if (e.label == null) { hairlines += y + th.px(8f); y += th.px(17f); continue }
            val r = item(Row(context, th, e.label, e), th.px(12f), y, w, th.px(58f))
            r.onClick = { val st = e.step; if (st != null) { e.hint = st(1); r.invalidate() } else { onClose(); e.run() } }
            rows += r
            y += th.px(58f)
        }
        wantedHeight = y + th.px(12f)
        rows.forEachIndexed { i, r ->
            keys(r) { code ->
                when (code) {
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        r.entry.step?.let { st -> r.entry.hint = st(if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1); r.invalidate() }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> { rows.getOrNull(i - 1)?.requestFocus(); true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> { rows.getOrNull(i + 1)?.requestFocus(); true }
                    else -> false
                }
            }
        }
    }

    fun focusFirst() { rows.firstOrNull()?.requestFocus() }

    /** Focuses [e]'s row (a panel made again keeps its place). */
    fun focus(e: Entry) { (rows.firstOrNull { it.entry === e } ?: rows.firstOrNull())?.requestFocus() }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, panel)
        for (y in hairlines) canvas.drawRect(th.px(24f), y, width - th.px(24f), y + th.px(1f), line)
    }

    @SuppressLint("ViewConstructor")
    private class Row(ctx: Context, th: Theme, val label: String, val entry: Entry) : FocusItem(ctx, th) {
        private val text = textPaint(th.px(23f), th.ink, 400)
        private val lit = textPaint(th.px(23f), FocusHeader.FOCUS_INK, 400)
        private val hintPaint = textPaint(th.px(20f), th.muted, 400, android.graphics.Paint.Align.RIGHT)
        private val fill = fillPaint(th.focusSolid ?: th.ink)

        init { contentDescription = label }

        override fun onDraw(canvas: Canvas) {
            val f = isFocused
            if (f) canvas.drawRoundRect(box, th.px(12f), th.px(12f), fill)
            val p = if (f) lit else text
            val base = box.centerY() - (p.ascent() + p.descent()) / 2
            canvas.drawText(label, box.left + th.px(20f), base, p)
            val hint = entry.hint
            if (entry.step != null) {
                hintPaint.color = if (f) FocusHeader.FOCUS_INK else th.ink
                canvas.drawText("‹  $hint  ›", box.right - th.px(20f), base, hintPaint)
            } else if (hint.isNotEmpty()) {
                hintPaint.color = if (f) FocusHeader.FOCUS_INK else th.muted
                canvas.drawText(hint, box.right - th.px(20f), base, hintPaint)
            }
        }

        override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
    }
}
