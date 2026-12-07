package ch.pburkhalter.navitv.player

import android.media.MediaPlayer
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import ch.pburkhalter.navitv.core.Bg
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaLibrary
import ch.pburkhalter.navitv.core.PlaybackSource
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.util.TimeText

/**
 * The player's menu (docs/design.md → player → menu): the control bar and its panels — Audio, Untertitel (with their
 * look and delay), Qualität, Geschwindigkeit, Bild, Kapitel, Folgen, Info. Panels are built when they open (from the
 * stream that plays) and are GONE otherwise: closed, nothing of them runs or draws. The activity routes keys and applies
 * the choices ([Host]); this class keeps them for the player's life (quality, picture) or the item's (speed, delay).
 * Main thread.
 */
internal class PlayerMenu(private val ui: PlayerOverlay, private val lib: MediaLibrary, private val host: Host) {

    /** What the menu asks of the activity. */
    interface Host {
        /** The stream that plays now, or null between streams. */
        fun session(): PlaybackSession?
        /** ⏮ −10 ⏯ +30 ⏭ pressed on the bar. */
        fun transport(b: ControlBar.Button)
        /** A server index of the source, or a platform track index when the source lists none. */
        fun pickAudio(index: Int)
        fun pickSubtitle(index: Int)
        /** The external subtitle [index] is being fetched. */
        fun subtitleLoading(index: Int): Boolean
        /** A new stream at another bit rate limit ([Quality]). */
        fun pickQuality(q: Int)
        /** False when the platform refuses [speed] (passthrough audio cannot be sped up). */
        fun pickSpeed(speed: Float): Boolean
        fun pickFit(f: Fit)
        fun seekTo(ms: Long)
        /** Another episode of the series. */
        fun play(item: MediaItem)
        /** The subtitles' look ([style]) or delay ([delayMs]) changed. */
        fun subtitlesChanged()
        /** A panel opened or closed (timers, what the chrome shows). */
        fun panelChanged()
        /** The decoder's picture size ([Fit.pack]; 0 = not known yet). */
        fun videoSize(): Long
        /** „Als gesehen markieren“: the item is marked watched once its stop is reported; the next episode plays, else the player ends. */
        fun markWatched()
    }

    enum class Panel { NONE, TRACKS, OPTIONS, AUDIO, SUBTITLES, QUALITY, SPEED, PICTURE, CHAPTERS, EPISODES, INFO }

    private val st = ui.st
    private val ctx = ui.root.context
    private val cfg = Config.get(ctx)
    val bar = ControlBar(ctx, st)
    private val list = MenuPanel(ctx, st).apply { visibility = View.GONE }
    private val strip = CardStrip(ctx, st).apply { visibility = View.GONE }
    private val info = InfoPanel(ctx, st).apply { visibility = View.GONE }

    var panel = Panel.NONE
        private set(v) { field = v; bar.panelOpen = v != Panel.NONE }
    val open: Boolean get() = panel != Panel.NONE
    private var parentPanel = Panel.NONE

    /** "Qualität" for this player (kept for the next episode, not saved). */
    var quality = Quality.AUTO
        private set
    /** Geschwindigkeit and subtitle delay: for the item that plays (a new item starts at 1× and 0 s). */
    var speed = 1f
        private set
    var delayMs = 0L
        private set
    var fit = Fit.FIT
        private set
    /** How Navi draws text subtitles (saved as the default: Einstellungen → Ansehen shows the same). */
    var style = SubtitleStyle.of(cfg)
        private set

    private var itemId = ""
    /** The season's episodes once asked for (Folgen, ⏮), for [episodesOf]. */
    private var episodes: List<MediaItem>? = null
    private var episodesOf: String? = null
    private var loadingEpisodes = false
    private var speedRefused = false
    /** „Merken“: the list is of movies and series, so an episode's is its series'; [saved] null until its details answer. */
    private var savedOf = ""
    private var saved: Boolean? = null
    private var savePill: Pill? = null
    private val requests = ArrayList<Images.Request>()
    /** While Info shows (only then): its values again every [INFO_MS] (the display mode changes with the frame rate). */
    private val infoRun = object : Runnable {
        override fun run() {
            if (panel != Panel.INFO) return
            fillInfo()
            Bg.main.postDelayed(this, INFO_MS)
        }
    }

    /** Adds the bar to the chrome (it fades with it) and the panels to the root, above the floaters, under the dialog. */
    fun attach() {
        ui.chrome.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, st.ipx(ControlBar.HEIGHT)).apply {
            topMargin = st.ipx(ControlBar.TOP)
        })
        val at = ui.root.indexOfChild(ui.dialog)
        ui.root.addView(list, at, panelParams(st, fullWidth = false))
        ui.root.addView(info, at, panelParams(st, fullWidth = false))
        ui.root.addView(strip, at, panelParams(st, fullWidth = true))
    }

    /** A stream opened: the bar offers what this item has; a new item starts at normal speed and no delay. */
    fun bind(src: PlaybackSource) {
        close()
        if (src.itemId != itemId) {
            itemId = src.itemId
            speed = 1f
            delayMs = 0L
            speedRefused = false
        }
        val key = src.seriesId + "/" + src.seasonId
        if (key != episodesOf) { episodes = null; episodesOf = key }
        loadSaved(src)
    }

    private fun listIdOf(src: PlaybackSource): String? =
        if (src.kind == MediaKind.EPISODE) src.seriesId?.takeIf { it.isNotEmpty() } else src.itemId

    private fun loadSaved(src: PlaybackSource) {
        val id = listIdOf(src) ?: return
        if (id == savedOf) return
        savedOf = id
        saved = null
        // The details are usually cached from the page the item was started on.
        MediaRepo.details(ctx, id) { d ->
            if (savedOf != id || d == null) return@details
            saved = d.item.favorite
            savePill?.checked = d.item.favorite
        }
    }

    /** The stream plays at [v] (a speed the platform refused at the start of a new stream is 1× again). */
    fun speedIs(v: Float) { speed = v }

    // ---- open, close -----------------------------------------------------------------------------------------------

    /** OK on the bar: a transport button acts, a menu button opens its panel. */
    fun activate() {
        when (val button = bar.selected) {
            null -> Unit
            ControlBar.Button.TRACKS -> open(Panel.TRACKS)
            ControlBar.Button.OPTIONS -> open(Panel.OPTIONS)
            else -> host.transport(button)
        }
    }

    fun open(p: Panel) = show(p, if (p == panel) parentPanel else Panel.NONE)

    fun back() {
        if (parentPanel == Panel.NONE) close() else show(parentPanel, Panel.NONE)
    }

    private fun show(p: Panel, parent: Panel) {
        val s = host.session() ?: return
        if (!s.prepared) return
        hideViews()
        panel = p
        parentPanel = parent
        bar.selected = buttonOf(p)
        val focus: View? = when (p) {
            Panel.TRACKS -> tracks()
            Panel.OPTIONS -> options(s)
            Panel.AUDIO -> audio(s)
            Panel.SUBTITLES -> subtitles(s)
            Panel.QUALITY -> quality(s)
            Panel.SPEED -> speeds()
            Panel.PICTURE -> picture()
            Panel.CHAPTERS -> chapters(s)
            Panel.EPISODES -> episodes(s)
            Panel.INFO -> { fillInfo(); Bg.main.postDelayed(infoRun, INFO_MS); null }
            Panel.NONE -> null
        }
        when (p) {
            Panel.CHAPTERS, Panel.EPISODES -> strip.visibility = View.VISIBLE
            Panel.INFO -> info.visibility = View.VISIBLE
            else -> list.visibility = View.VISIBLE
        }
        // Fokus (player_menu): a list or the info stands above its name in the text row, inside the margins.
        if (st.minimal && p != Panel.CHAPTERS && p != Panel.EPISODES) {
            val v = if (p == Panel.INFO) info else list
            val b = buttonOf(p)
            v.post {
                val want = bar.rowStart(b).coerceIn(st.px(st.margin), st.px(st.right) - v.width)
                v.translationX = want - v.left
            }
        }
        focus?.requestFocus()
        host.panelChanged()
    }

    fun close() {
        if (panel == Panel.NONE) return
        panel = Panel.NONE
        parentPanel = Panel.NONE
        ui.root.findFocus()?.clearFocus()
        hideViews()
        host.panelChanged()
    }

    private fun hideViews() {
        Bg.main.removeCallbacks(infoRun)
        for (r in requests) r.cancel()
        requests.clear()
        list.visibility = View.GONE
        strip.visibility = View.GONE
        info.visibility = View.GONE
        // Rows and cards go with the panel: nothing of a closed panel stays in memory (stills included).
        list.rows.removeAllViews()
        strip.cards.removeAllViews()
        savePill = null
    }

    private fun buttonOf(p: Panel) = when (p) {
        Panel.TRACKS, Panel.AUDIO, Panel.SUBTITLES -> ControlBar.Button.TRACKS
        else -> ControlBar.Button.OPTIONS
    }

    // ---- the panels ------------------------------------------------------------------------------------------------

    private fun tracks(): View {
        list.reset(t("player.menu.tracks"))
        val first = list.choice(t("player.tracks.audio") + "  ›", false) { show(Panel.AUDIO, Panel.TRACKS) }
        list.choice(t("player.tracks.subtitles") + "  ›", false) { show(Panel.SUBTITLES, Panel.TRACKS) }
        return first
    }

    private fun options(s: PlaybackSession): View {
        list.reset(t("player.menu.options"))
        val first = option("player.menu.picture", Panel.PICTURE)
        option("player.menu.quality", Panel.QUALITY)
        option("player.menu.speed", Panel.SPEED)
        val src = s.source
        if (src.chapters.size > 1) option("player.menu.chapters", Panel.CHAPTERS)
        if (src.kind == MediaKind.EPISODE && !src.seriesId.isNullOrEmpty()) {
            option("player.menu.episodes", Panel.EPISODES)
            if (src.episodeNumber > 1 || src.seasonNumber > 1) episodeOption("player.bar.previous", ControlBar.Button.PREVIOUS)
        }
        if (src.next != null) episodeOption("player.bar.next", ControlBar.Button.NEXT)
        val listId = listIdOf(src)
        if (listId != null) savePill = list.choice(t("action.save"), saved == true) { toggleSaved(listId) }
        list.choice(t(if (src.next != null) "player.menu.watched_next" else "player.menu.watched_end"), false) {
            close()
            host.markWatched()
        }
        option("player.menu.info", Panel.INFO)
        return first
    }

    private fun toggleSaved(id: String) {
        val to = saved != true
        saved = to
        savePill?.checked = to
        MediaRepo.setFavorite(ctx, id, to) { ok ->
            if (ok || savedOf != id) return@setFavorite
            saved = !to
            savePill?.checked = !to
        }
    }

    private fun option(key: String, p: Panel): View =
        list.choice(t(key) + "  ›", false) { show(p, Panel.OPTIONS) }

    private fun episodeOption(key: String, button: ControlBar.Button) {
        list.choice(t(key), false) { close(); host.transport(button) }
    }

    private fun audio(s: PlaybackSession): View? {
        val src = s.source
        list.reset(t("player.tracks.audio"))
        var focus: View? = null
        if (src.audioTracks.isNotEmpty()) {
            val cur = s.audio ?: src.audioTracks.firstOrNull { it.isDefault }?.index ?: src.audioTracks.first().index
            src.audioTracks.forEachIndexed { n, tr ->
                val row = list.choice(PlayerText.audio(tr, n + 1), tr.index == cur) { close(); host.pickAudio(tr.index) }
                if (tr.index == cur || focus == null) focus = row
            }
        } else {
            // A library without track lists: the platform's own tracks of the file.
            val infos = s.tracks()
            val sel = s.selectedAudio()
            s.localAudio.forEachIndexed { n, i ->
                val row = list.choice(PlayerText.local(infos.getOrNull(i)?.language, n + 1), i == sel) { close(); host.pickAudio(i) }
                if (i == sel || focus == null) focus = row
            }
            if (s.localAudio.isEmpty()) list.note(t("player.menu.none"))
        }
        return focus
    }

    private fun subtitles(s: PlaybackSession): View? {
        val src = s.source
        list.reset(t("player.tracks.subtitles"))
        var focus: View? = null
        if (src.subtitleTracks.isNotEmpty()) {
            focus = list.choice(t("player.tracks.off"), s.subtitle < 0) { close(); host.pickSubtitle(-1) }
            src.subtitleTracks.forEachIndexed { n, tr ->
                val label = PlayerText.subtitle(tr, n + 1)
                val row = list.choice(if (host.subtitleLoading(tr.index)) "$label · ${t("player.tracks.loading")}" else label,
                    tr.index == s.subtitle) { close(); host.pickSubtitle(tr.index) }
                if (tr.index == s.subtitle) focus = row
            }
        } else {
            val infos = s.tracks()
            val text = infos.indices.filter { infos[it].type == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_TIMEDTEXT }
            if (text.isEmpty()) list.note(t("player.menu.no_subtitles"))
            else {
                focus = list.choice(t("player.tracks.off"), s.subtitle < 0) { close(); host.pickSubtitle(-1) }
                text.forEachIndexed { n, i ->
                    val row = list.choice(PlayerText.local(infos[i].language, n + 1), i == s.subtitle) { close(); host.pickSubtitle(i) }
                    if (i == s.subtitle) focus = row
                }
            }
        }
        // Their look: only text subtitles (Navi draws them); a picture track is burnt into the video by the server.
        list.section(t("player.subs.style"))
        // Above the rows (a note below them would never scroll into view: it takes no focus).
        val burned = src.subtitleTracks.firstOrNull { it.index == s.subtitle }?.picture == true
        list.note(if (burned) t("player.subs.picture_note") else t("player.subs.text_note"))
        val first = list.value(t("player.subs.size"), { PlayerText.subtitleSize(style.size) }) { d ->
            setStyle(SubtitleStyle(step(Config.SUBTITLE_SIZES, style.size, d), style.background, style.position))
        }
        list.value(t("player.subs.background"), { PlayerText.subtitleBackground(style.background) }) { d ->
            setStyle(SubtitleStyle(style.size, step(Config.SUBTITLE_BACKGROUNDS, style.background, d), style.position))
        }
        list.value(t("player.subs.position"), { PlayerText.subtitlePosition(style.position) }) { d ->
            setStyle(SubtitleStyle(style.size, style.background, step(Config.SUBTITLE_POSITIONS, style.position, d)))
        }
        list.value(t("player.subs.delay"), { PlayerText.delay(delayMs) }) { d ->
            delayMs = (delayMs + d * DELAY_STEP_MS).coerceIn(-MAX_DELAY_MS, MAX_DELAY_MS)
            host.subtitlesChanged()
        }
        return focus ?: first
    }

    /** The next (or previous, [d] -1) of [values] after [cur], going round. */
    private fun step(values: List<String>, cur: String, d: Int): String {
        val i = values.indexOf(cur).coerceAtLeast(0)
        return values[((i + d) % values.size + values.size) % values.size]
    }

    private fun setStyle(s: SubtitleStyle) {
        style = s
        // Saved as the default for every video (Einstellungen → Ansehen shows the same values).
        cfg.subtitleSize = s.size
        cfg.subtitleBackground = s.background
        cfg.subtitlePosition = s.position
        host.subtitlesChanged()
    }

    private fun quality(s: PlaybackSession): View? {
        list.reset(t("player.menu.quality"))
        val file = s.source.facts?.bitrate ?: 0L
        if (file > 0) list.note(t("player.quality.file", PlayerText.mbit(file)))
        var focus: View? = null
        for (q in Quality.options(file)) {
            val row = list.choice(PlayerText.quality(q), q == quality) {
                close()
                chooseQuality(q)
            }
            if (q == quality || focus == null) focus = row
        }
        return focus
    }

    private fun speeds(): View? {
        list.reset(t("player.menu.speed"))
        if (speedRefused) list.note(t("player.speed.refused"))
        var focus: View? = null
        for (v in Speeds.ALL) {
            val row = list.choice(PlayerText.speed(v), v == speed) {
                if (v == speed) { close(); return@choice }
                if (chooseSpeed(v)) close() else open(Panel.SPEED)
            }
            if (v == speed) focus = row
        }
        return focus
    }

    private fun picture(): View? {
        list.reset(t("player.menu.picture"))
        var focus: View? = null
        for (f in Fit.values()) {
            val row = list.choice(PlayerText.fit(f), f == fit) { close(); chooseFit(f) }
            if (f == fit) focus = row
        }
        return focus
    }

    // ---- choices (the panels' rows and the control API: docs/api.md → player) -------------------------------------

    /** "Qualität" [q] ([Quality]): a new stream when it differs. */
    fun chooseQuality(q: Int) {
        if (q != quality) { quality = q; host.pickQuality(q) }
    }

    /** "Geschwindigkeit" [v]; false when the platform refuses it (the panel says so the next time it opens). */
    fun chooseSpeed(v: Float): Boolean {
        if (v == speed) return true
        if (!host.pickSpeed(v)) { speedRefused = true; return false }
        speed = v
        speedRefused = false
        return true
    }

    /** "Bild" [f]. */
    fun chooseFit(f: Fit) {
        if (f != fit) { fit = f; host.pickFit(f) }
    }

    private fun chapters(s: PlaybackSession): View? {
        val src = s.source
        strip.reset(t("player.menu.chapters"))
        val pos = s.position()
        val now = src.chapters.indexOfLast { it.startMs <= pos }.coerceAtLeast(0)
        src.chapters.forEachIndexed { i, ch ->
            strip.add(card(i, ch.name, TimeText.duration(ch.startMs), ch.image, progress = -1f, current = i == now) {
                close(); host.seekTo(ch.startMs)
            })
        }
        strip.near(now, ::loadStill)
        return strip.cards.getChildAt(now)
    }

    private fun episodes(s: PlaybackSession): View? {
        val src = s.source
        strip.reset(if (src.seasonNumber > 0) t("player.episodes.season", src.seasonNumber) else t("player.menu.episodes"),
            t("player.episodes.loading"))
        val have = episodes
        if (have != null) return fillEpisodes(have, src.itemId)
        loadEpisodes(src) { list -> if (panel == Panel.EPISODES) fillEpisodes(list, src.itemId)?.requestFocus() }
        return null
    }

    private fun fillEpisodes(items: List<MediaItem>, current: String): View? {
        if (items.isEmpty()) { strip.reset(t("player.menu.episodes"), t("player.episodes.none")); return null }
        val now = items.indexOfFirst { it.id == current }.coerceAtLeast(0)
        items.forEachIndexed { i, e ->
            val line = listOfNotNull(
                e.episodeNumber.takeIf { it > 0 }?.let { t("player.episode.number", it) },
                when {
                    e.played -> t("player.episode.watched")
                    e.remainingMinutes > 0 && e.progress > 0f -> t("player.episode.left", e.remainingMinutes)
                    e.runtimeMinutes > 0 -> t("player.episode.minutes", e.runtimeMinutes)
                    else -> null
                },
            ).joinToString(" · ")
            strip.add(card(i, e.name, line, e.image(ImageKind.CARD, st.ipx(MenuCard.CARD_W)),
                progress = if (e.played || e.id == current) -1f else e.progress, current = e.id == current) {
                close()
                if (e.id != current) host.play(e)
            })
        }
        strip.near(now, ::loadStill)
        return strip.cards.getChildAt(now)
    }

    /** The season's episodes (once per season, on a worker); [done] on the main thread, not after another item. */
    private fun loadEpisodes(src: PlaybackSource, done: (List<MediaItem>) -> Unit) {
        val series = src.seriesId ?: return
        if (loadingEpisodes) return
        loadingEpisodes = true
        val key = episodesOf
        Bg.io.execute {
            val l = try { lib.episodes(series, src.seasonId) } catch (e: Exception) { Log.w(TAG, "episodes: ${e.message}"); emptyList() }
            Bg.main.post {
                loadingEpisodes = false
                if (key != episodesOf) return@post
                episodes = l
                done(l)
            }
        }
    }

    /**
     * ⏮: the episode before the one that plays — in its season, else the last one of the season before (the whole
     * series is asked only then). [done] gets null when there is none.
     */
    fun previousEpisode(done: (MediaItem?) -> Unit) {
        val src = host.session()?.source ?: return
        val series = src.seriesId ?: return done(null)
        val have = episodes
        val inSeason = have?.let { Episodes.before(it, src.itemId) }
        if (inSeason != null) return done(inSeason)
        if (have == null) { loadEpisodes(src) { l -> Episodes.before(l, src.itemId)?.let(done) ?: wholeSeries(series, src.itemId, done) }; return }
        wholeSeries(series, src.itemId, done)
    }

    private fun wholeSeries(series: String, current: String, done: (MediaItem?) -> Unit) {
        Bg.io.execute {
            val all = try { lib.episodes(series, null) } catch (e: Exception) { Log.w(TAG, "episodes: ${e.message}"); emptyList() }
            Bg.main.post { if (host.session()?.source?.itemId == current) done(Episodes.before(all, current)) }
        }
    }

    private fun card(i: Int, title: String, line: String, image: String?, progress: Float, current: Boolean, pick: () -> Unit) =
        MenuCard(ctx, st).apply {
            bind(title, line)
            this.image = image
            this.progress = progress
            this.current = current
            onClick = pick
            setOnFocusChangeListener { _, has -> if (has) strip.near(i, ::loadStill) }
        }

    private fun loadStill(c: MenuCard) {
        val url = c.image ?: return
        Images.load(url, st.ipx(MenuCard.CARD_W), st.ipx(MenuCard.CARD_H)) { bmp -> if (bmp != null) c.setBitmap(bmp) }?.let { requests += it }
    }

    private fun fillInfo() {
        val s = host.session() ?: return
        val size = host.videoSize()
        info.show(t("player.info.title"), PlayerText.info(s.source, s.audio, s.subtitle, speed, quality,
            Fit.width(size), Fit.height(size), DeviceCaps.outputFacts(ctx)))
    }

    // ---- the remote's own keys -------------------------------------------------------------------------------------

    /** KEYCODE_CAPTIONS: subtitles off, or on again (the preferred language's track, else the first text track). */
    fun toggleSubtitles() {
        val s = host.session() ?: return
        val tracks = s.source.subtitleTracks
        if (s.subtitle >= 0) { host.pickSubtitle(-1); return }
        if (tracks.isEmpty()) { open(Panel.SUBTITLES); return }
        val lang = cfg.subtitleLanguage.ifEmpty { I18n.language }
        val pick = tracks.firstOrNull { Langs.same(it.language, lang) && !it.forced && !it.picture }
            ?: tracks.firstOrNull { !it.forced && !it.picture } ?: tracks.first()
        host.pickSubtitle(pick.index)
    }

    /** KEYCODE_MEDIA_AUDIO_TRACK: the next audio track. */
    fun cycleAudio() {
        val s = host.session() ?: return
        val tracks = s.source.audioTracks
        if (tracks.size < 2) { open(Panel.AUDIO); return }
        val i = tracks.indexOfFirst { it.index == s.audio }
        host.pickAudio(tracks[(i + 1) % tracks.size].index)
    }

    /** KEYCODE_TV_ZOOM_MODE: the next picture size. */
    fun cycleFit() {
        fit = Fit.values()[(fit.ordinal + 1) % Fit.values().size]
        host.pickFit(fit)
    }

    companion object {
        private const val TAG = "NaviPlayer"
        private const val INFO_MS = 2000L
        const val DELAY_STEP_MS = 250L
        const val MAX_DELAY_MS = 10_000L
    }
}

/** The order of a season's (or series') episodes. */
internal object Episodes {
    /** The episode before [id] in [list] (in the library's order), or null. */
    fun before(list: List<MediaItem>, id: String): MediaItem? {
        val i = list.indexOfFirst { it.id == id }
        return if (i > 0) list[i - 1] else null
    }
}
