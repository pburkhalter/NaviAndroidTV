package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import ch.pburkhalter.navitv.content.HomeRepo
import ch.pburkhalter.navitv.content.MusicRepo
import ch.pburkhalter.navitv.content.SpeakerVolume
import ch.pburkhalter.navitv.core.EntityState
import ch.pburkhalter.navitv.core.Speaker
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Glyphs
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage

/**
 * One output in Fokus's Audioausgabe and grouping (docs/designs.md → Fokus): its name, a state chip (in the accent while
 * it plays), the volume „🔈 35 %“ (focused „‹ 35 % ›“), a tick when chosen or a chevron when it leads on. Idle a calm
 * fill; focused white with dark text. The same fields as Klar's [ch.pburkhalter.navitv.ui.pages.OutputRow]; texts are
 * measured when they change, never while drawing.
 */
@SuppressLint("ViewConstructor")
class FocusOutputRow(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    var title = ""
        set(v) { if (v == field) return; field = v; contentDescription = v; invalidate() }
    var chip = ""
        set(v) { if (v == field) return; field = v; chipW = if (v.isEmpty()) 0f else chipText.measureText(v); invalidate() }
    var chipLit = false
        set(v) { if (v == field) return; field = v; invalidate() }
    /** 0..100, < 0 = none. */
    var volume = -1
        set(v) {
            if (v == field) return
            field = v
            volumeText = if (v < 0) "" else t("format.percent", v)
            volumeFocused = if (v < 0) "" else "‹  $volumeText  ›"
            volumeW = valueText.measureText(volumeText)
            volumeFocusedW = valueText.measureText(volumeFocused)
            invalidate()
        }
    var checked = false
        set(v) { if (v == field) return; field = v; invalidate() }
    var link = false
        set(v) { if (v == field) return; field = v; invalidate() }
    var faded = false
        set(v) { if (v == field) return; field = v; invalidate() }

    private val idle = fillPaint(th.calm)
    private val lit = fillPaint(th.focusSolid ?: th.ink)
    private val name = textPaint(th.px(26f), th.ink, 500)
    private val nameFit = Fitted(name)
    private val chipText = textPaint(th.px(19f), th.ink, 600)
    private val chipCalm = fillPaint(th.calm)
    private val chipOn = fillPaint(th.on)
    private val valueText = textPaint(th.px(22f), th.ink, 500, Paint.Align.RIGHT)
    private val icon = Glyphs.paint(th.px(22f), th.ink)
    private val path = Path()
    private var chipW = 0f
    private var volumeText = ""
    private var volumeFocused = ""
    private var volumeW = 0f
    private var volumeFocusedW = 0f

    init {
        radius = th.px(14f)
        fairyX = 0.985f; fairyY = 0.06f; fairyScale = 0.4f
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        val ink = if (gainFocus) FocusHeader.FOCUS_INK else th.ink
        name.color = ink
        valueText.color = ink
        icon.color = ink
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
    }

    override fun onDraw(canvas: Canvas) {
        val r = box
        val focused = isFocused
        canvas.drawRoundRect(r, radius, radius, if (focused) lit else idle)
        name.alpha = if (faded) 128 else 255
        val cy = r.centerY()
        var end = r.right - th.px(24f)
        path.rewind()
        when {
            checked -> { Glyphs.add(path, Glyphs.TICK, end - th.px(24f), cy - th.px(12f), th.px(24f)); canvas.drawPath(path, icon); end -= th.px(24f + 22f) }
            link -> { Glyphs.add(path, Glyphs.CHEVRON, end - th.px(22f), cy - th.px(11f), th.px(22f)); canvas.drawPath(path, icon); end -= th.px(22f + 22f) }
        }
        if (volumeText.isNotEmpty()) {
            val text = if (focused) volumeFocused else volumeText
            canvas.drawText(text, end, cy + valueText.textSize * 0.36f, valueText)
            end -= (if (focused) volumeFocusedW else volumeW) + th.px(10f)
            path.rewind()
            Glyphs.add(path, Glyphs.SPEAKER, end - th.px(22f), cy - th.px(11f), th.px(22f))
            canvas.drawPath(path, icon)
            end -= th.px(22f + 22f)
        }
        if (chip.isNotEmpty()) {
            val h = th.px(32f)
            val w = chipW + th.px(26f)
            canvas.drawRoundRect(end - w, cy - h / 2, end, cy + h / 2, h / 2, h / 2, if (chipLit) chipOn else chipCalm)
            chipText.color = if (chipLit || focused) FocusHeader.FOCUS_INK else th.ink
            canvas.drawText(chip, end - w + th.px(13f), cy + chipText.textSize * 0.36f, chipText)
            end -= w + th.px(18f)
        }
        val x = r.left + th.px(24f)
        canvas.drawText(nameFit.of(title, end - x), x, cy + name.textSize * 0.36f, name)
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}
}

/**
 * Fokus's „Lautsprecher gruppieren“ (docs/designs.md → Fokus): the same panel as its Audioausgabe ([FocusOutputPage]):
 * the speaker that leads (its group's volume, Left/Right set every member) and the others; OK lets one play with the
 * leader or alone again. Logic like Klar's [ch.pburkhalter.navitv.ui.pages.MusicGroupPage]; states pushed.
 */
@SuppressLint("ViewConstructor")
class FocusGroupPage(host: StackHost) : StackPage(host) {
    private val cover = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false; radius = px(14f); alpha = 0.35f }
    private val panelX = right - px(PANEL_W)
    private val rowX = panelX + px(PAD)
    private val rowW = px(PANEL_W - 2 * PAD)
    private val heading = text(textPaint(px(30f), th.ink, 700), rowX, px(206f), rowW, text = t("music.group.title"))
    private val sub = text(textPaint(px(20f), th.mutedSurface, 500), rowX, px(244f), rowW)
    private val rows = ArrayList<FocusOutputRow>()
    private var speakers: List<Speaker> = emptyList()
    private val states = HashMap<String, EntityState>()
    private var watch: AutoCloseable? = null
    private var leader: Speaker? = null
    private var coverArt: String? = null

    init {
        item(cover, px(300f), px(210f), px(560f), px(560f))
        put(SpeakerPanel(context, th), panelX, px(140f), px(PANEL_W), px(PANEL_BOTTOM - 140f))
        heading.bringToFront()
        sub.bringToFront()
    }

    override val art: String? get() = coverArt
    override val crumb: String? get() = t("music.group.title")

    override fun defaultFocus(): View? = rows.firstOrNull { it.visibility == VISIBLE && it.payload !== leader } ?: rows.firstOrNull { it.visibility == VISIBLE }

    fun bind() {
        leader = null
        val np = MusicRepo.now?.np
        val url = np?.let { it.largeImageUrl ?: it.imageUrl }
        coverArt = url?.let { ThemeArt.COVER + it }
        host.artChanged(this)
        cover.payload = url
        val s = px(560f).toInt()
        cover.loadPicture(url, s, s) { cover.image = it }
        HomeRepo.speakers(act) { list ->
            speakers = list.orEmpty().filter { !it.group }
            for (sp in speakers) HomeRepo.state(sp.id)?.let { states[sp.id] = it }
            watch?.close()
            watch = if (isShown) HomeRepo.watch(act, speakers.map { it.id }) { st -> states[st.id] = st; lay() } else null
            lay()
            if (isShown && unchosen()) defaultFocus()?.requestFocus()
        }
    }

    override fun onShown() {
        if (watch == null && speakers.isNotEmpty()) watch = HomeRepo.watch(act, speakers.map { it.id }) { st -> states[st.id] = st; lay() }
    }

    override fun onHidden() {
        watch?.close()
        watch = null
    }

    override fun reloadPictures() {
        super.reloadPictures()
        val s = px(560f).toInt()
        cover.loadPicture(cover.payload as? String, s, s) { cover.image = it }
    }

    private fun lay() {
        val l = leader?.takeIf { it in speakers } ?: pickLeader()
        leader = l
        sub.text = if (l == null) t("music.output_path") else t("music.group.sub", l.name)
        val with = l?.let { states[it.id]?.media?.grouped }.orEmpty()
        val order = listOfNotNull(l) + speakers.filter { it !== l }
        while (rows.size < order.size) rows += item(FocusOutputRow(context, th), rowX, px(TOP), rowW, px(ROW_H)).also { r ->
            r.onClick = { (r.payload as? Speaker)?.let { s -> toggle(r, s) } }
            keys(r) { code ->
                val side = (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) && r.payload === leader
                if (side) HomeRepo.stepVolume(act, together(), code == KeyEvent.KEYCODE_DPAD_RIGHT) { e -> act.toast(e) }?.let { r.volume = it }
                side
            }
        }
        rows.forEachIndexed { i, r ->
            val s = order.getOrNull(i)
            r.visibility = if (s == null) GONE else VISIBLE
            s ?: return@forEachIndexed
            r.payload = s
            r.title = s.name
            r.chip = if (s === l) t("music.group.leads") else ""
            r.chipLit = s === l && states[s.id]?.media?.playing == true
            r.checked = s !== l && s.id in with
            r.volume = if (s === l) SpeakerVolume.of(together(), states) ?: -1 else -1
            move(r, rowX, px(TOP + i * (ROW_H + ROW_GAP)))
        }
    }

    /** The speaker Navi sent music to, else the leader of the group that plays, else the one that plays, else the first. */
    private fun pickLeader(): Speaker? {
        val sent = HomeRepo.sentTo?.let { id -> HomeRepo.speakersNow().firstOrNull { it.id == id } }
        speakers.firstOrNull { it.id == (sent?.members?.firstOrNull() ?: sent?.id) }?.let { return it }
        val p = speakers.firstOrNull { states[it.id]?.media?.playing == true } ?: return speakers.firstOrNull()
        val lead = states[p.id]?.media?.grouped?.firstOrNull()
        return speakers.firstOrNull { it.id == lead } ?: p
    }

    private fun together(): List<String> = leader?.let { l -> (listOf(l.id) + states[l.id]?.media?.grouped.orEmpty()).distinct() }.orEmpty()

    private fun toggle(r: FocusOutputRow, s: Speaker) {
        val l = leader ?: return
        if (s === l) return
        val on = !r.checked
        r.checked = on
        if (on) HomeRepo.group(act, l.id, listOf(s.id)) { e -> act.toast(e); r.checked = false }
        else HomeRepo.ungroup(act, s.id) { e -> act.toast(e); r.checked = true }
    }

    private companion object {
        const val PANEL_W = 640f
        const val PANEL_BOTTOM = 980f
        const val PAD = 30f
        const val TOP = 290f
        const val ROW_H = 72f
        const val ROW_GAP = 10f
    }
}

/** The panel's surface behind the speakers (one rounded fill of the design's sheet colour). */
@SuppressLint("ViewConstructor")
class SpeakerPanel(ctx: Context, th: Theme) : View(ctx) {
    private val fill = fillPaint((th.sheetTop and 0xFFFFFF) or 0xF0000000.toInt())
    private val r = th.px(18f)
    override fun onDraw(canvas: Canvas) = canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, fill)
    override fun hasOverlappingRendering() = false
}

/**
 * Fokus's queue (docs/designs.md → Fokus; mockup docs/designs/fokus/musik_warteschlange.png): a panel at the right over
 * the player, „Als Nächstes“, what plays now in the accent, then the next tracks with their artist. One focusable
 * view, as Klar's ([ch.pburkhalter.navitv.ui.pages.QueuePanel]): it opens from ⏯'s row and closes by any key that leaves
 * it. Texts are cut to their width when they change, not while drawing.
 */
@SuppressLint("ViewConstructor")
class FocusQueuePanel(ctx: Context, th: Theme) : FocusItem(ctx, th) {
    /** The next tracks: title and artist. */
    var items: List<Pair<String, String>> = emptyList()
        set(v) { if (v == field) return; field = v; cut(); invalidate() }
    /** What plays now: title and artist. */
    var now: Pair<String, String>? = null
        set(v) { if (v == field) return; field = v; cut(); invalidate() }
    var available = false
    var onOpen: (() -> Unit)? = null
    /** It shows or hides (the player dims behind it). */
    var onShown: ((Boolean) -> Unit)? = null
    private val bg = fillPaint((th.sheetTop and 0xFFFFFF) or 0xF5000000.toInt())
    private val line = fillPaint(th.divider)
    private val head = textPaint(th.px(26f), th.ink, 700)
    private val nowText = textPaint(th.px(24f), th.on, 600)
    private val title = textPaint(th.px(23f), th.ink, 500)
    private val sub = textPaint(th.px(19f), th.mutedSurface)
    private val num = textPaint(th.px(19f), th.mutedSurface, 400, Paint.Align.RIGHT)
    private val label = t("music.up_next")
    private var shown: List<Pair<String, String>> = emptyList()
    private var nowShown: Pair<String, String>? = null
    private val numbers = List(MAX) { (it + 1).toString() }

    init { radius = th.px(18f); contentDescription = label; fairyX = 0.9f; fairyY = 0.02f; fairyScale = 0.36f }

    override fun sized() { cut() }

    /** The texts cut to the panel's width (on change and size only). */
    private fun cut() {
        val w = box.width() - th.px(PAD * 2 + 40f)
        if (w <= 0) return
        fun fit(s: String, p: Paint) = if (p.measureText(s) <= w) s else {
            var n = s.length
            while (n > 1 && p.measureText(s, 0, n) + p.measureText("…") > w) n--
            s.substring(0, n) + "…"
        }
        nowShown = now?.let { (a, b) -> fit(a, nowText) to fit(b, sub) }
        shown = items.take(MAX).map { (a, b) -> fit(a, title) to fit(b, sub) }
    }

    fun open(): Boolean {
        if (!available) return false
        visibility = VISIBLE
        onShown?.invoke(true)
        onOpen?.invoke()
        return requestFocus()
    }

    /** Leaving it by any key closes it too. */
    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (!gainFocus && visibility == VISIBLE) { visibility = INVISIBLE; onShown?.invoke(false) }
    }

    fun close(back: View?): Boolean {
        if (visibility != VISIBLE) return false
        visibility = INVISIBLE
        onShown?.invoke(false)
        back?.requestFocus()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val r = box
        canvas.drawRoundRect(r, radius, radius, bg)
        val x = r.left + th.px(PAD)
        canvas.drawText(label, x, r.top + th.px(58f), head)
        var y = r.top + th.px(110f)
        nowShown?.let { (a, b) ->
            canvas.drawText(a, x, y, nowText)
            canvas.drawText(b, x, y + th.px(28f), sub)
            y += th.px(56f)
            canvas.drawRect(x, y, r.right - th.px(PAD), y + th.px(1.5f), line)
            y += th.px(46f)
        }
        shown.forEachIndexed { i, (a, b) ->
            if (y + th.px(28f) > r.bottom - th.px(16f)) return
            canvas.drawText(numbers[i], x + th.px(22f), y, num)
            canvas.drawText(a, x + th.px(40f), y, title)
            canvas.drawText(b, x + th.px(40f), y + th.px(26f), sub)
            y += th.px(ROW)
        }
    }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}

    private companion object {
        const val MAX = 8
        const val PAD = 30f
        const val ROW = 66f
    }
}
