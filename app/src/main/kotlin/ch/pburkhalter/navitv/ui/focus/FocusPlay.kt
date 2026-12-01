package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.content.Console
import ch.pburkhalter.navitv.content.ConsoleState
import ch.pburkhalter.navitv.content.GamesRepo
import ch.pburkhalter.navitv.core.PlayedTitle
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.FairyAnchored
import ch.pburkhalter.navitv.ui.Sounds
import ch.pburkhalter.navitv.ui.Ui
import ch.pburkhalter.navitv.ui.pages.BaselineText
import ch.pburkhalter.navitv.ui.pages.FixedLayer
import ch.pburkhalter.navitv.ui.pages.GameCard
import ch.pburkhalter.navitv.ui.pages.RecyclingRow
import ch.pburkhalter.navitv.ui.pages.RoundImage
import ch.pburkhalter.navitv.ui.pages.StackHost
import ch.pburkhalter.navitv.ui.pages.StackPage
import ch.pburkhalter.navitv.ui.pages.StackScreen
import ch.pburkhalter.navitv.ui.pages.StatusBlock
import ch.pburkhalter.navitv.ui.pages.openSettings
import ch.pburkhalter.navitv.ui.pages.rimPad
import ch.pburkhalter.navitv.ui.pages.startConsole
import ch.pburkhalter.navitv.ui.pages.stateLine
import ch.pburkhalter.navitv.ui.pages.textPaint

/** Fokus's Spielen (docs/designs.md → Fokus → Spielen). */
internal fun focusPlay(act: PageActivity, th: Theme): Screen? = FocusPlayScreen(act, th)

/**
 * Spielen in Fokus: no console page; the consoles stand free on the colour field ([FocusConsolesPage]). „Quellen“ and
 * the HDMI view while the TV switches are Klar's views ([SourcesPage], HdmiPage) in Fokus's tokens.
 */
class FocusPlayScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "play"
    private val consoles = FocusConsolesPage(this)

    init { begin(consoles) }

    override fun prepare() = consoles.load()

    override fun warmPictures(done: () -> Unit) = consoles.warm(done)

    override fun onShow() {
        super.onShow()
        consoles.load()
    }

    override fun showSection(section: String) { popToFirst() }
}

/**
 * The consoles (owner 2026-12-01: „freistehend wie zuvor beim anderen Design statt als Card“; mockups spielen,
 * spielen_switch, spielen_eine, spielen_karussell): each console's own render (`sources/<id>_shot.png`) standing free,
 * its name and state under it. The focus is the console itself: in full light on a soft floor, the others dimmed
 * (alpha only). Left/Right change it — one console stands in the middle, two side by side, three or more turn into a
 * carousel with the focused one in the middle and its neighbours cut at the edges (moved by translation only). OK
 * starts the focused console like Klar's „Konsole starten“; Down reaches „Quellen“, then „Zuletzt gespielt auf …“,
 * which follows the focused console. The page's colour field is the focused console's card art.
 */
@SuppressLint("ViewConstructor")
class FocusConsolesPage(host: StackHost) : StackPage(host) {
    private val spots = ArrayList<Spot>()
    private val controls = put(FixedLayer(context), 0f, px(CONTROLS_Y), px(SHOT_W), px(CONTROLS_H))
    private val hint = controls.text(textPaint(px(20f), th.muted, 400, Paint.Align.CENTER), px(SHOT_W) / 2, px(22f), px(SHOT_W),
        text = t("play.ok_starts"))
    private val sources = FButton(context, th, t("play.sources"), centred = true)
    private val rowTitle = text(textPaint(px(21f), th.muted), m, px(ROW_LABEL), contentW)
    private val cardW = (contentW - 5 * px(GAP)) / 6
    private val cardH = cardW * 9 / 16
    private val row: RecyclingRow<GameCard>
    private val status = StatusBlock(this, th)
    private var all: List<Console> = emptyList()
    private var focusIndex = 0
    private var games: List<PlayedTitle> = emptyList()

    init {
        val w = sources.wantedWidth(px(56f))
        controls.item(sources, (px(SHOT_W) - w) / 2, px(44f), w, px(56f))
        sources.onClick = {
            host.push(host.page(FocusSourcesPage::class.java) { FocusSourcesPage(host) }.also { p -> GamesRepo.consoles(act) { p.bind(it) } })
        }
        keyed(sources) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> spots.getOrNull(focusIndex)?.requestFocus() == true
                KeyEvent.KEYCODE_DPAD_DOWN -> row.cellFor(row.focusIndex)?.requestFocus() == true
                else -> false
            }
        }
        val pad = rimPad(th)
        val cellH = cardH + px(GameCard.CAPTION)
        row = RecyclingRow(context, cardW, cellH, px(GAP), {
            GameCard(context, th, cardH).also { c -> c.onClick = { all.getOrNull(focusIndex)?.let { startConsole(host, it) } } }
        }) { c, i -> c.bind(games.getOrNull(i), i == 0 && all.getOrNull(focusIndex)?.playing != null) }
        put(row, m - pad, px(ROW_Y) - pad, contentW + 2 * pad, cellH + 2 * pad)
        addView(status, LayoutParams(-1, -1))
        status.visibility = GONE
        bind(GamesRepo.current(act))
    }

    /** The focused console's card art as the colour field (the page's own art without one). */
    override val art: String?
        get() = all.getOrNull(focusIndex)?.let { GamesRepo.artUrl(context, it.id) }?.let { ThemeArt.artOf(th, it) } ?: th.pages["play"]

    override fun defaultFocus(): View? = spots.getOrNull(focusIndex) ?: status.primary.takeIf { status.visibility == VISIBLE }

    override fun headerDown(): View? = spots.getOrNull(focusIndex)

    /** Up from the games goes back to „Quellen“, never to whatever lies above a card. */
    override fun focusSearch(focused: View?, direction: Int): View? {
        if (direction == FOCUS_UP && focused != null && focused.parent === row) return sources
        // Up from a console reaches the path (the geometry alone found the header's search above the carousel).
        if (direction == FOCUS_UP && focused is Spot) FocusHeader.lastPart(act.root)?.let { return it }
        return super.focusSearch(focused, direction)
    }

    fun load() = GamesRepo.consoles(act) { list -> bind(list) }

    /** Built ahead: every console's render decoded at its size, so the first move onto one finds it ready. */
    fun warm(done: () -> Unit) {
        var left = spots.size
        if (left == 0) return done()
        for (s in spots) s.load { if (--left == 0) done() }
    }

    override fun reloadPictures() {
        super.reloadPictures()
        for (s in spots) s.load {}
    }

    private fun bind(list: List<Console>) {
        val keep = all.getOrNull(focusIndex)?.id
        val same = all.map { it.id + it.name } == list.map { it.id + it.name }
        all = list
        if (!same) laySpots()
        for ((i, s) in spots.withIndex()) s.bind(list[i])
        if (list.isEmpty()) return showNone()
        status.visibility = GONE
        controls.visibility = VISIBLE
        focusIndex = list.indexOfFirst { it.id == keep }.takeIf { it >= 0 } ?: 0
        select(focusIndex, animate = false, force = true)
        if (isShown && unchosen()) spots[focusIndex].requestFocus()
    }

    /** One free-standing console per set-up console; rebuilt only when the consoles changed. */
    private fun laySpots() {
        spots.forEach { removeView(it) }
        spots.clear()
        val solo = all.size == 1
        val w = px(if (solo) SOLO_W else SHOT_W)
        val h = px(if (solo) SOLO_H else SHOT_H)
        for ((i, c) in all.withIndex()) {
            val s = Spot(context, th, w, h)
            s.bind(c)
            put(s, baseX(i, w), px(TOP), w, h + px(TEXT_H))
            s.setOnFocusChangeListener { _, has -> if (has) select(i, animate = true) }
            s.setOnClickListener { Sounds.play("select"); all.getOrNull(i)?.let { startConsole(host, it) } }
            keyed(s) { code ->
                when (code) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> { spots.getOrNull(i - 1)?.requestFocus(); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { spots.getOrNull(i + 1)?.requestFocus(); true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> sources.requestFocus()
                    else -> false
                }
            }
            spots += s
            s.load {}
        }
        // The controls sit under the focused console and are moved with it.
        bringChildToFront(controls)
    }

    /** Where console [i] stands before any carousel move (screen px). */
    private fun baseX(i: Int, w: Float): Float = when (all.size) {
        2 -> (px(CANVAS_W) - 2 * w - px(PAIR_GAP)) / 2 + i * (w + px(PAIR_GAP))
        else -> (px(CANVAS_W) - w) / 2
    }

    /** Console [i] takes the light: the others dim, a carousel slides it into the middle, its games and art follow. */
    private fun select(i: Int, animate: Boolean, force: Boolean = false) {
        if (i == focusIndex && !force && games.isNotEmpty()) return
        focusIndex = i
        val c = all.getOrNull(i) ?: return
        val carousel = all.size >= 3
        for ((k, s) in spots.withIndex()) {
            s.lit(k == i, animate)
            val tx = if (carousel) (k - i) * px(STEP) else 0f
            val a = if (k == i) 1f else DIM
            if (animate) s.animate().translationX(tx).alpha(a).setDuration(MOVE_MS).start() else { s.translationX = tx; s.alpha = a }
        }
        val lp = spots[i].layoutParams as LayoutParams
        val ctrlX = if (carousel) (px(CANVAS_W) - px(SHOT_W)) / 2 else lp.leftMargin + (lp.width - px(SHOT_W)) / 2
        if (animate) controls.animate().translationX(ctrlX).setDuration(MOVE_MS).start() else controls.translationX = ctrlX
        rowTitle.text = t("play.recent_on", c.name)
        val list = listOfNotNull(c.playing) + c.recent
        if (force || list.map { it.id } != games.map { it.id }) {
            games = list
            row.setCount(list.size, keepFocus = false)
        }
        row.rebind()
        row.visibility = if (list.isEmpty()) INVISIBLE else VISIBLE
        // No games: one quiet line why (Klar's panel, reduced).
        if (list.isEmpty()) {
            val acc = GamesRepo.account(c)
            rowTitle.text = when {
                acc == null -> t("play.no_list_text", c.short)
                !acc.ready -> t("play.no_account_text", c.short)
                c.error != null -> c.error.orEmpty()
                else -> t("play.no_games_text", c.short)
            }
        }
        host.artChanged(this)
    }

    /** No console set up: Klar's empty state („Quellen einrichten“, „Spielen ausblenden“). */
    private fun showNone() {
        controls.visibility = INVISIBLE
        rowTitle.text = ""
        games = emptyList()
        row.setCount(0, keepFocus = false)
        status.bind(t("play.none.title"), t("status.no_service"), t("play.none"), t("play.none.set_up"), { openSettings(act, "sources") },
            t("play.none.hide"), { openSettings(act, "general") })
        status.visibility = VISIBLE
    }

    private fun keyed(v: View, onKey: (Int) -> Boolean) =
        v.setOnKeyListener { _, code, ev -> ev.action == KeyEvent.ACTION_DOWN && onKey(code) }

    /**
     * One free-standing console: its render (or its card art in a rounded frame when it has none), a soft floor of
     * light under it while it has the focus (a child whose alpha changes, its gradient made once), its name and state.
     * Focusable as a whole; nothing inside takes the focus.
     */
    @SuppressLint("ViewConstructor")
    private class Spot(ctx: Context, th: Theme, private val w: Float, private val h: Float) : FixedLayer(ctx), FairyAnchored {
        private val floor = put(Floor(ctx), w * 0.17f, h * 0.84f, w * 0.66f, h * 0.2f)
        private val picture = put(Shot(ctx, th), 0f, 0f, w, h)
        private val name = text(textPaint(th.px(34f), th.ink, 500, Paint.Align.CENTER), w / 2, h + th.px(46f), w)
        private val statePaint = textPaint(th.px(22f), th.muted, 400, Paint.Align.CENTER)
        private val state: BaselineText = text(statePaint, w / 2, h + th.px(84f), w)
        private val on = th.on
        private val off = th.muted
        private var url: String? = null
        private var shot = true

        init {
            isFocusable = true
            isClickable = true
            defaultFocusHighlightEnabled = false
            descendantFocusability = FOCUS_BLOCK_DESCENDANTS
            floor.alpha = 0f
        }

        fun bind(c: Console) {
            contentDescription = c.name
            name.text = c.name
            val active = c.state == ConsoleState.READY || c.state == ConsoleState.ONLINE
            statePaint.color = if (active) on else off
            state.text = "● " + stateLine(c)
            state.invalidate()
            val s = GamesRepo.shotUrl(context, c.id)
            shot = s != null
            url = s ?: GamesRepo.artUrl(context, c.id)
        }

        /** Decodes the picture at the console's size (off the main thread, [Images]); [done] when it is there. */
        fun load(done: () -> Unit) {
            val u = url ?: return done()
            val pw = if (shot) w.toInt() else (w * 0.8f).toInt()
            val ph = if (shot) h.toInt() else (w * 0.8f * 9 / 16).toInt()
            Images.load(u, pw, ph) { b -> picture.set(b, shot); done() }
        }

        /** The light on this console (its floor; the dimming of the others is the page's alpha). */
        fun lit(on: Boolean, animate: Boolean) {
            val a = if (on) 1f else 0f
            if (animate) floor.animate().alpha(a).setDuration(MOVE_MS).start() else floor.alpha = a
        }

        override fun getFocusedRect(r: Rect) { r.set(0, 0, w.toInt(), h.toInt()) }

        /** The fairy hovers at the console's shoulder (the focused one stands untranslated in its place). */
        override fun fairyAnchor(pos: IntArray, out: FloatArray) {
            Ui.layoutPos(this, pos)
            out[0] = pos[0] + w * 0.68f
            out[1] = pos[1] + h * 0.1f
            out[2] = 0.5f
        }
    }

    /** The console's picture: the render filling the box, or the card art centred in a rounded frame. */
    @SuppressLint("ViewConstructor")
    private class Shot(ctx: Context, private val th: Theme) : View(ctx) {
        private var image: Bitmap? = null
        private var shot = true
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val round = RoundImage()
        private val full = RectF()
        private val card = RectF()

        fun set(b: Bitmap?, shot: Boolean) {
            if (b === image && shot == this.shot) return
            image = b
            this.shot = shot
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            full.set(0f, 0f, w.toFloat(), h.toFloat())
            val cw = w * 0.8f
            val ch = cw * 9 / 16
            card.set((w - cw) / 2, (h - ch) / 2, (w + cw) / 2, (h + ch) / 2)
        }

        override fun onDraw(canvas: Canvas) {
            val b = image ?: return
            if (shot) canvas.drawBitmap(b, null, full, paint) else round.draw(canvas, b, card, th.panelRadius)
        }

        override fun hasOverlappingRendering() = false
    }

    /** The soft floor of light under the focused console: a white ellipse fading out, its gradient made once. */
    private class Floor(ctx: Context) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val oval = RectF()

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            oval.set(0f, 0f, w.toFloat(), h.toFloat())
            paint.shader = RadialGradient(w / 2f, h / 2f, w / 2f, intArrayOf(0x3DFFFFFF, 0x00FFFFFF), floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
                .apply { setLocalMatrix(Matrix().apply { setScale(1f, h / w.toFloat(), w / 2f, h / 2f) }) }
        }

        override fun onDraw(canvas: Canvas) = canvas.drawOval(oval, paint)
        override fun hasOverlappingRendering() = false
    }

    private companion object {
        const val CANVAS_W = 1920f
        const val TOP = 110f
        /** Two or more consoles: the render's box (the shots are 3:2); one console a little larger. */
        const val SHOT_W = 660f
        const val SHOT_H = 440f
        const val SOLO_W = 720f
        const val SOLO_H = 480f
        /** Name and state under the picture. */
        const val TEXT_H = 100f
        const val PAIR_GAP = 120f
        /** A carousel's distance between two consoles: the neighbours are cut by the screen's edges. */
        const val STEP = 760f
        const val CONTROLS_Y = 652f
        const val CONTROLS_H = 110f
        const val ROW_LABEL = 800f
        const val ROW_Y = 824f
        const val GAP = 32f
        const val DIM = 0.42f
        const val MOVE_MS = 220L
    }
}
