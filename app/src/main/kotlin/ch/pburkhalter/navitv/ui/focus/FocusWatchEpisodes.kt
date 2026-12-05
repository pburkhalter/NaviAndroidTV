package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.Season
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.CONTENT_BOTTOM
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.RoundImage
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.MediaText
import ch.pburkhalter.navitv.ui.pages.showOptions
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * A series' episodes in Fokus (mockup `folgen_bilder`), a view of its own over the whole width: the seasons as text
 * tabs (the chosen one bright with a line under it), the season's episodes as large stills (760 × 428) in a row with
 * the number and title, the length (or what is left) and two lines of the episode's text under each; a watched one
 * carries ✓, a started one its bar. The focus starts on the episode to continue (or the one asked for); OK plays it,
 * a long OK opens its options. The colour field follows the focused episode. Raster, Liste and the Darstellung panel
 * come later (docs/designs.md → Fokus).
 */
@SuppressLint("ViewConstructor")
internal class FocusEpisodesPage(host: StackHost) : StackPage(host) {
    private var seriesId = ""
    private var seasons: List<Season> = emptyList()
    private var season: Season? = null
    private var items: List<MediaItem> = emptyList()
    private var wanted: MediaItem? = null
    private var req = 0
    /** [MediaRepo.changes] when the episodes were asked (back from playback: ✓, the bars and the seasons' ✓ again). */
    private var askedChanges = -1
    /** The seasons' own ask: a season's episodes asked meanwhile (a mark's reload) must not drop their ✓. */
    private var seasonsReq = 0
    private val tabs = ArrayList<SeasonTab>()
    private val cellW = px(STILL_W)
    private val row: RecyclingRow<EpisodeCell>
    /** Raster: four stills a row; Liste: one row each (mockups `folgen_raster`, `folgen_liste`). */
    private val grid: RecyclingGrid<EpisodeCell>
    private val rows: RecyclingGrid<EpisodeRow>
    private var shown: List<MediaItem> = emptyList()
    private val cfg = Config.get(act)
    private var look = BILDER
    private var withText = true
    private var hideSeen = false
    private var newestFirst = false
    private var menu: Menu? = null
    private var pending: MediaItem? = null
    private val settle = Runnable { pending?.let { setArt(it) } }

    override val crumb: String get() = t("action.episodes")
    override var art: String? = null
        private set
    override val content: Recycling get() = when (look) { RASTER -> grid; LISTE -> rows; else -> row }
    override val looks: (() -> Unit)? = { openLooks() }

    init {
        val pad = rimPad(th)
        row = RecyclingRow(context, cellW, px(CELL_H), px(GAP), {
            EpisodeCell(context, th, px(STILL_H)).also { c ->
                c.onClick = { (c.payload as? MediaItem)?.let { act.playMedia(it.id, c) } }
                c.onLongPress = { (c.payload as? MediaItem)?.let { showOptions(this, c, it) { loadSeason(season, keep = true) } } }
            }
        }) { c, i -> c.bind(shown.getOrNull(i), withText) }
        // One cell wide: the focused episode stands at the margin; the next ones (and the previous one, when it is
        // still bound) draw beyond the row's edge, so the row reads on to the right like the mockup.
        put(row, m - pad, px(232f) - pad, cellW + 2 * pad, px(CELL_H) + 2 * pad)
        row.clipChildren = false
        clipChildren = false
        grid = RecyclingGrid(context, 4, px(GRID_W), px(GRID_CELL_H), px(40f), px(GRID_CELL_H + 34f), {
            EpisodeCell(context, th, px(GRID_H), px(GRID_W), compact = true).also { c -> wire(c) }
        }) { c, i -> c.bind(shown.getOrNull(i), false) }
        put(grid, m - pad, px(232f) - pad, contentW + 2 * pad, px(CONTENT_BOTTOM) - px(232f) + pad)
        rows = RecyclingGrid(context, 1, contentW, px(LIST_H), 0f, px(LIST_H + 8f), {
            EpisodeRow(context, th).also { c -> wire(c) }
        }) { c, i -> c.bind(shown.getOrNull(i), withText) }
        put(rows, m - pad, px(232f) - pad, contentW + 2 * pad, px(CONTENT_BOTTOM) - px(232f) + pad)
        for (r in listOf<Recycling>(grid, rows)) (r as View).visibility = GONE
        readLooks()
    }

    private fun wire(c: FocusItem) {
        c.onClick = { (c.payload as? MediaItem)?.let { act.playMedia(it.id, c) } }
        c.onLongPress = { (c.payload as? MediaItem)?.let { showOptions(this, c, it) { loadSeason(season, keep = true) } } }
    }

    // ---- „Darstellung“ of the episodes (kept in config `watch.episodes`: look, text, hideSeen, newestFirst) ---------

    private fun readLooks() {
        val o = cfg.obj("watch").optJSONObject("episodes")
        look = o?.optString("look")?.takeIf { it in listOf(BILDER, RASTER, LISTE) } ?: BILDER
        withText = o?.optBoolean("text", true) ?: true
        hideSeen = o?.optBoolean("hideSeen", false) ?: false
        newestFirst = o?.optBoolean("newestFirst", false) ?: false
        showLook()
    }

    private fun saveLooks() {
        cfg.obj("watch").put("episodes", org.json.JSONObject().put("look", look).put("text", withText)
            .put("hideSeen", hideSeen).put("newestFirst", newestFirst))
        cfg.changed()
    }

    private fun showLook() {
        row.visibility = if (look == BILDER) VISIBLE else GONE
        grid.visibility = if (look == RASTER) VISIBLE else GONE
        rows.visibility = if (look == LISTE) VISIBLE else GONE
    }

    /** The episodes as shown: without the watched ones when asked, the newest first when asked. */
    private fun arrange() {
        var l = items
        if (hideSeen) l = l.filter { !it.played }
        if (newestFirst) l = l.reversed()
        shown = l
        row.setCount(shown.size, keepFocus = true)
        grid.setCount(shown.size, keepFocus = true)
        rows.setCount(shown.size, keepFocus = true)
        row.rebind(); grid.rebind(); rows.rebind()
    }

    private fun openLooks() {
        if (menu != null) return
        val names = mapOf(BILDER to t("focus.episodes.pictures"), RASTER to t("focus.episodes.grid"), LISTE to t("view.list"))
        val order = listOf(BILDER, RASTER, LISTE)
        fun onOff(b: Boolean) = if (b) t("focus.on") else t("focus.off")
        val entries = listOf(
            Menu.Entry(t("view.look"), names.getValue(look), step = { d ->
                look = order[(order.indexOf(look) + d + order.size) % order.size]; saveLooks(); showLook(); arrange(); names.getValue(look) }),
            Menu.Entry(null),
            Menu.Entry(t("focus.episodes.text"), onOff(withText), step = { _ -> withText = !withText; saveLooks(); arrange(); onOff(withText) }),
            Menu.Entry(t("focus.episodes.hide_seen"), onOff(hideSeen), step = { _ -> hideSeen = !hideSeen; saveLooks(); arrange(); onOff(hideSeen) }),
            Menu.Entry(t("focus.episodes.newest"), onOff(newestFirst), step = { _ -> newestFirst = !newestFirst; saveLooks(); arrange(); onOff(newestFirst) }),
        )
        val m = Menu(context, th, entries, { closeLooks() }, width = 520f)
        put(m, right - px(520f), px(112f), px(520f), m.wantedHeight)
        menu = m
        m.focusFirst()
    }

    private fun closeLooks() {
        val m = menu ?: return
        removeView(m)
        menu = null
        content.let { it.cellFor(it.focusIndex) ?: tabs.firstOrNull() }?.requestFocus()
    }

    override fun dismiss(): Boolean {
        if (menu == null) return false
        closeLooks()
        return true
    }

    override fun defaultFocus(): View? = content.let { it.cellFor(it.focusIndex) }

    override fun onShown() { if (seriesId.isNotEmpty() && askedChanges != MediaRepo.changes) refresh() }
    override fun libraryChanged() = onShown()

    /** The seasons and the shown season's episodes again, in place: the focus stays where it is. */
    private fun refresh() {
        val r = ++seasonsReq
        val id = seriesId
        askedChanges = MediaRepo.changes
        MediaRepo.seasons(act, id) { ss ->
            if (r != seasonsReq || id != seriesId || ss == null) return@seasons
            val tabbed = tabs.indexOfFirst { it.isFocused }
            if (ss.map { it.id to it.played } != seasons.map { it.id to it.played }) {
                seasons = ss
                buildTabs()
                tabs.getOrNull(tabbed)?.requestFocus()
            }
            loadSeason(ss.firstOrNull { it.id == season?.id } ?: season, keep = true)
        }
    }

    /** The episodes of series [id] ([name] for the options); [focus] the episode to start on (null: the one to continue). */
    fun bind(id: String, name: String, focus: MediaItem?) {
        val r = ++req
        seasonsReq++
        seriesId = id
        askedChanges = MediaRepo.changes
        wanted = focus
        items = emptyList()
        shown = emptyList()
        row.setCount(0, keepFocus = false)
        grid.setCount(0, keepFocus = false)
        rows.setCount(0, keepFocus = false)
        MediaRepo.seasons(act, id) { ss ->
            if (r != req) return@seasons
            seasons = ss.orEmpty()
            buildTabs()
            val start = focus?.let { f -> seasons.firstOrNull { it.number == f.seasonNumber } }
                ?: seasons.firstOrNull { it.unplayedCount > 0 } ?: seasons.firstOrNull()
            loadSeason(start, keep = false)
        }
    }

    private fun buildTabs() {
        for (t in tabs) removeView(t)
        tabs.clear()
        var x = m - px(16f)
        for (s in seasons) {
            val tab = SeasonTab(context, th, s.title.ifEmpty { t("media.season", s.number) }, s.played)
            val w = tab.wantedWidth
            item(tab, x, px(136f), w, px(56f))
            tab.onFocus = { if (season?.id != s.id) loadSeason(s, keep = false) }
            tabs += tab
            x += w + px(12f)
        }
    }

    private fun loadSeason(s: Season?, keep: Boolean) {
        s ?: return
        val r = ++req
        season = s
        tabs.forEachIndexed { i, tab -> tab.chosen = seasons.getOrNull(i)?.id == s.id }
        MediaRepo.episodes(act, seriesId, s.id) { eps ->
            if (r != req) return@episodes
            items = eps.orEmpty()
            var l = items
            if (hideSeen) l = l.filter { !it.played }
            if (newestFirst) l = l.reversed()
            shown = l
            val w = wanted
            val at = w?.let { f -> shown.indexOfFirst { it.id == f.id } }?.takeIf { it >= 0 }
                ?: shown.indexOfFirst { !it.played }.takeIf { it >= 0 } ?: 0
            wanted = null
            val c = content
            row.setCount(shown.size, keepFocus = keep); grid.setCount(shown.size, keepFocus = keep); rows.setCount(shown.size, keepFocus = keep)
            // A cell can keep its index from the season before without being bound again: every cell anew.
            row.rebind(); grid.rebind(); rows.rebind()
            // From a season's tab the row shows that season from its first episode (the focus stays on the tab);
            // otherwise the episode to continue takes the focus.
            if (!keep) { if (tabsFocused() || menu != null) c.toStart() else c.focusCurrent(at).also { c.cellFor(at)?.requestFocus() } }
            if (!keep) shown.getOrNull(at)?.let { setArt(it) }
        }
    }

    private fun tabsFocused(): Boolean = tabs.any { it.isFocused }

    override fun requestChildFocus(child: View?, focused: View?) {
        super.requestChildFocus(child, focused)
        (focused as? FocusItem)?.let { c -> (c.payload as? MediaItem)?.let { follow(it) } }
    }

    private fun follow(item: MediaItem) {
        pending = item
        removeCallbacks(settle)
        postDelayed(settle, 350L)
    }

    private fun setArt(item: MediaItem) {
        val a = ThemeArt.artOf(th, item.image(ImageKind.BACKDROP, 1280))
        if (a == art) return
        art = a
        host.artChanged(this)
    }

    override fun onHidden() {
        removeCallbacks(settle)
        menu?.let { removeView(it); menu = null }
        super.onHidden()
    }

    /** A season's tab: muted; chosen in ink with a line under it; focused filled white; ✓ after its name when watched. */
    @SuppressLint("ViewConstructor")
    private class SeasonTab(ctx: Context, th: Theme, val label: String, private val seen: Boolean) : FocusItem(ctx, th) {
        private val idle = textPaint(th.px(26f), th.muted, 500)
        private val on = textPaint(th.px(26f), th.ink, 500)
        private val lit = textPaint(th.px(26f), FocusHeader.FOCUS_INK, 500)
        private val fill = fillPaint(th.focusSolid ?: th.ink)
        private val textW = idle.measureText(label)
        val wantedWidth = textW + th.px(32f) + if (seen) th.px(TICK_W) else 0f
        var chosen = false
            set(v) { if (v == field) return; field = v; invalidate() }
        var onFocus: () -> Unit = {}

        init {
            contentDescription = if (seen) "$label ✓" else label
            for (p in listOf(idle, on, lit)) { p.strokeWidth = th.px(2.5f); p.strokeCap = Paint.Cap.ROUND }
        }

        override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
            super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
            // Only a focus that stays: Android parks it here for a moment when a row's cell leaves its window.
            removeCallbacks(settled)
            if (gainFocus) postDelayed(settled, SETTLE_MS)
        }

        private val settled = Runnable { if (isFocused) onFocus() }

        override fun onDraw(canvas: Canvas) {
            val f = isFocused
            if (f) canvas.drawRoundRect(box, box.height() / 2, box.height() / 2, fill)
            val p = if (f) lit else if (chosen) on else idle
            val base = box.centerY() - (p.ascent() + p.descent()) / 2
            canvas.drawText(label, box.left + th.px(16f), base, p)
            if (seen) {
                // A tick of strokes in the label's colour, sitting on the text's middle.
                val x = box.left + th.px(16f) + textW + th.px(10f); val cy = box.centerY()
                canvas.drawLine(x, cy, x + th.px(5f), cy + th.px(5f), p)
                canvas.drawLine(x + th.px(5f), cy + th.px(5f), x + th.px(14f), cy - th.px(5f), p)
            }
            if (chosen && !f) canvas.drawRoundRect(box.left + th.px(16f), box.bottom - th.px(4f), box.right - th.px(16f), box.bottom - th.px(1f),
                th.px(2f), th.px(2f), on)
        }

        override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}

        private companion object { const val SETTLE_MS = 120L; const val TICK_W = 24f }
    }

    /**
     * One episode: its still (the focus rim goes round the still only) and under it the number and title, the length or
     * what is left, two lines of its text. Texts are laid out when it is bound, never while drawing.
     */
    @SuppressLint("ViewConstructor")
    private class EpisodeCell(ctx: Context, th: Theme, private val stillH: Float, private val stillW: Float = th.px(760f),
                              private val compact: Boolean = false) : FocusItem(ctx, th) {
        private val round = RoundImage()
        private val placeholder = fillPaint(th.placeholderBottom)
        private val numPaint = textPaint(th.px(21f), th.muted, 400)
        private val titlePaint = textPaint(th.px(if (compact) 23f else 28f), th.ink, 500)
        private val subPaint = textPaint(th.px(if (compact) 19f else 21f), th.muted, 400)
        private val descPaint = TextPaint(textPaint(th.px(22f), th.ink, 300)).apply { alpha = 210 }
        private val track = fillPaint(th.track)
        private val bar = fillPaint(th.light)
        private val badge = fillPaint(0x8C000000.toInt())
        private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(3f); color = th.light; strokeCap = Paint.Cap.ROUND }
        private val still = RectF()
        var image: Bitmap? = null
            set(v) { field = v; invalidate() }
        private var num = ""
        private var title = ""
        private var sub = ""
        private var desc: StaticLayout? = null
        private var progress = -1f
        private var seen = false

        init { radius = th.px(10f) }

        override fun sized() {
            // The focus and the D-pad's geometry are the still's; the texts hang below it.
            box.bottom = box.top + stillH
            still.set(box)
        }

        fun bind(it: MediaItem?, withText: Boolean) {
            payload = it
            num = it?.episodeNumber?.takeIf { n -> n > 0 }?.toString().orEmpty()
            title = TextUtils.ellipsize(it?.name.orEmpty(), titlePaint, stillW - th.px(60f), TextUtils.TruncateAt.END).toString()
            sub = it?.let { e -> MediaText.left(e).ifEmpty { MediaText.runtime(e.runtimeMinutes) } }.orEmpty()
            progress = it?.progress?.takeIf { p -> p in 0.01f..0.95f } ?: -1f
            seen = it?.played == true
            contentDescription = it?.name
            val text = it?.overview.orEmpty()
            desc = if (text.isEmpty() || !withText || compact) null else StaticLayout.Builder.obtain(text, 0, text.length, descPaint, (stillW - th.px(40f)).toInt())
                .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(th.px(9f), 1f).build()
            image = null
            val w = stillW.toInt()
            loadPicture(it?.image(ImageKind.BACKDROP, w), w, stillH.toInt()) { b -> image = b }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val f = isFocused
            if (f) rimOuter(canvas, still, radius)
            round.drawOr(canvas, image, still, radius, placeholder)
            if (progress >= 0f) {
                val x = still.left + th.px(20f); val w = still.width() - th.px(40f); val y = still.bottom - th.px(18f); val h = th.px(5f)
                canvas.drawRoundRect(x, y - h, x + w, y, h / 2, h / 2, track)
                canvas.drawRoundRect(x, y - h, x + w * progress, y, h / 2, h / 2, bar)
            }
            if (seen) {
                val cx = still.right - th.px(30f); val cy = still.top + th.px(30f)
                canvas.drawCircle(cx, cy, th.px(17f), badge)
                canvas.drawLine(cx - th.px(7f), cy, cx - th.px(2f), cy + th.px(5f), tick)
                canvas.drawLine(cx - th.px(2f), cy + th.px(5f), cx + th.px(7f), cy - th.px(5f), tick)
            }
            if (f) rimInner(canvas, still, radius)
            val y = still.bottom + th.px(if (compact) 36f else 48f)
            var x = still.left
            if (num.isNotEmpty()) { canvas.drawText(num, x, y, numPaint); x += numPaint.measureText(num) + th.px(10f) }
            canvas.drawText(title, x, y, titlePaint)
            canvas.drawText(sub, still.left, y + th.px(if (compact) 28f else 34f), subPaint)
            desc?.let { l ->
                canvas.save()
                canvas.translate(still.left, y + th.px(52f))
                l.draw(canvas)
                canvas.restore()
            }
        }

        override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
    }

    /**
     * One episode as a row of Liste (mockup `folgen_liste`): its number, a small still (with the bar of a started one),
     * the title and one line of its text, the length or what is left at the right, ✓ when watched; focused the row
     * shows the rim. Texts are cut when bound, never while drawing.
     */
    @SuppressLint("ViewConstructor")
    private class EpisodeRow(ctx: Context, th: Theme) : FocusItem(ctx, th) {
        private val round = RoundImage()
        private val placeholder = fillPaint(th.placeholderBottom)
        private val lit = fillPaint(0x1AFFFFFF)
        private val numPaint = textPaint(th.px(26f), th.muted, 400, Paint.Align.RIGHT)
        private val titlePaint = textPaint(th.px(26f), th.ink, 500)
        private val linePaint = textPaint(th.px(21f), th.muted, 400)
        private val lenPaint = textPaint(th.px(21f), th.muted, 400, Paint.Align.RIGHT)
        private val track = fillPaint(th.track)
        private val bar = fillPaint(th.light)
        private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th.px(2.5f); color = th.ink; strokeCap = Paint.Cap.ROUND }
        private val still = RectF()
        var image: Bitmap? = null
            set(v) { field = v; invalidate() }
        private var num = ""
        private var title = ""
        private var line = ""
        private var len = ""
        private var progress = -1f
        private var seen = false

        init { radius = th.px(14f) }

        override fun sized() {
            still.set(box.left + th.px(74f), box.centerY() - th.px(54f), box.left + th.px(74f + 192f), box.centerY() + th.px(54f))
        }

        fun bind(it: MediaItem?, withText: Boolean) {
            payload = it
            num = it?.episodeNumber?.takeIf { n -> n > 0 }?.toString().orEmpty()
            val textW = box.width().takeIf { w -> w > 0 } ?: th.px(1728f)
            val avail = textW - th.px(74f + 192f + 28f + 220f)
            title = TextUtils.ellipsize(it?.name.orEmpty(), titlePaint, avail, TextUtils.TruncateAt.END).toString()
            line = if (withText) TextUtils.ellipsize(it?.overview.orEmpty().replace('\n', ' '), linePaint, avail, TextUtils.TruncateAt.END).toString() else ""
            len = it?.let { e -> MediaText.left(e).ifEmpty { MediaText.runtime(e.runtimeMinutes) } }.orEmpty()
            progress = it?.progress?.takeIf { p -> p in 0.01f..0.95f } ?: -1f
            seen = it?.played == true
            contentDescription = it?.name
            image = null
            loadPicture(it?.image(ImageKind.BACKDROP, th.px(192f).toInt()), th.px(192f).toInt(), th.px(108f).toInt()) { b -> image = b }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val f = isFocused
            if (f) { rimOuter(canvas, box, radius); canvas.drawRoundRect(box, radius, radius, lit) }
            val cy = box.centerY()
            canvas.drawText(num, box.left + th.px(50f), cy - (numPaint.ascent() + numPaint.descent()) / 2, numPaint)
            round.drawOr(canvas, image, still, th.px(8f), placeholder)
            if (progress >= 0f) {
                val x = still.left + th.px(10f); val w = still.width() - th.px(20f); val y = still.bottom - th.px(9f); val h = th.px(4f)
                canvas.drawRoundRect(x, y - h, x + w, y, h / 2, h / 2, track)
                canvas.drawRoundRect(x, y - h, x + w * progress, y, h / 2, h / 2, bar)
            }
            val tx = still.right + th.px(28f)
            if (line.isEmpty()) canvas.drawText(title, tx, cy - (titlePaint.ascent() + titlePaint.descent()) / 2, titlePaint)
            else {
                canvas.drawText(title, tx, cy - th.px(6f), titlePaint)
                canvas.drawText(line, tx, cy + th.px(28f), linePaint)
            }
            val rx = box.right - th.px(if (seen) 70f else 24f)
            canvas.drawText(len, rx, cy - (lenPaint.ascent() + lenPaint.descent()) / 2, lenPaint)
            if (seen) {
                val cx = box.right - th.px(36f)
                canvas.drawLine(cx - th.px(9f), cy, cx - th.px(3f), cy + th.px(6f), tick)
                canvas.drawLine(cx - th.px(3f), cy + th.px(6f), cx + th.px(9f), cy - th.px(6f), tick)
            }
            if (f) rimInner(canvas, box, radius)
        }

        override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
    }

    companion object {
        private const val BILDER = "pictures"
        private const val RASTER = "grid"
        private const val LISTE = "list"
        private const val GRID_W = 402f
        private const val GRID_H = 226f
        private const val GRID_CELL_H = 296f
        private const val LIST_H = 124f
        private const val STILL_W = 760f
        private const val STILL_H = 428f
        private const val CELL_H = 640f
        private const val GAP = 40f
    }
}
