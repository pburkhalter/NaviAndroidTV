package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.UserActions
import ch.pburkhalter.navitv.content.Console
import ch.pburkhalter.navitv.content.ConsoleState
import ch.pburkhalter.navitv.content.GamesRepo
import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.PlayedTitle
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.util.TimeText
import kotlin.math.ceil
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.Recycling
import ch.pburkhalter.navitv.ui.kit.RecyclingGrid
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.kit.RoundImage
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.stack.StackScreen
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.kit.rowsHeight
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.kit.weight
import ch.pburkhalter.navitv.ui.kit.HoldsPictures

/**
 * Spielen (docs/design.md → Spielen; the owner's renderings 16/17 of 2026-11-25 for the consoles, design
 * views 29 Quellen, 15/45/46 details, 09/39/40/75/76 HDMI): the consoles in the scene with their games, source cards in
 * each console's colour, details, and the HDMI view while the TV switches to the console. Data only through
 * [GamesRepo]; "Zuletzt gespielt" is information, OK on a console (or its game) puts the console on the TV.
 */
class PlayScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = "play"
    private val consoles = ConsolesPage(this)

    init { begin(consoles) }

    override fun prepare() = consoles.load()

    override fun warmPictures(done: () -> Unit) = consoles.warm(done)

    override fun onShow() {
        super.onShow()
        consoles.load()
    }

    override fun showSection(section: String) { popToFirst() }
}

/** "Bereit", "Verbunden", "Aus" or "Eingang unbekannt". */
internal fun stateText(c: Console) = when (c.state) {
    ConsoleState.READY -> t("play.ready")
    ConsoleState.ONLINE -> t("play.online")
    ConsoleState.OFF -> t("play.off")
    ConsoleState.UNKNOWN -> t("play.unknown")
}

/** "Bereit · HDMI 1" (the input only when it is known). */
internal fun stateLine(c: Console) = listOf(stateText(c), c.input).filter { it.isNotEmpty() }.joinToString(" · ")

/** The design's console colours (05, 29) by id; other consoles get their configured colour, darkened. */
private val CONSOLE_COLORS = mapOf("ps5" to 0xFF152C56.toInt(), "switch" to 0xFF49243E.toInt(), "xbox" to 0xFF174137.toInt())

internal fun consoleColor(c: Console): Int = CONSOLE_COLORS[c.id] ?: run {
    fun ch(s: Int) = (((c.color shr s) and 255) * 0.45f).toInt() shl s
    (0xFF shl 24) or ch(16) or ch(8) or ch(0)
}

/** "Spielt gerade: …", "Zuletzt gespielt: Astro Bot · Horizon", or "". */
internal fun playedLine(c: Console) = when {
    c.playing != null -> t("play.playing", c.playing.name)
    c.recent.isNotEmpty() -> t("play.last", c.recent.take(2).joinToString(" · ") { it.name })
    else -> ""
}

/**
 * Starts [c]: the HDMI view while the TV switches (39); no signal or no input known: 40 with what to do. Answers that
 * come late act only while this start's view still shows (the page on top, its screen in front): Back, another page
 * or another console's start make them stale.
 */
internal fun startConsole(host: StackHost, c: Console) {
    val p = host.page(HdmiPage::class.java) { HdmiPage(host) }
    val token = p.connecting(c)
    host.push(p)
    GamesRepo.start(c) { err ->
        if (!p.showing(token)) return@start
        when {
            err == null -> checkSignal(host, p, token, c, SIGNAL_TRIES)
            else -> p.noSignal(c, err.ifEmpty { t("play.check_console") })
        }
    }
}

/**
 * The TV switched to [c]: where the source plugin can tell, asks a few times whether the console delivers a picture
 * (only while the view shows). A picture or no way to tell: quietly back to Start for when the person returns (the
 * TV shows the console). None after [SIGNAL_TRIES]: the TV shows the box again with 40 (what to check).
 */
private fun checkSignal(host: StackHost, p: HdmiPage, token: Int, c: Console, tries: Int) {
    GamesRepo.signal(c) { signal ->
        if (!p.showing(token)) return@signal
        when {
            signal == false && tries > 1 -> p.postDelayed({ if (p.showing(token)) checkSignal(host, p, token, c, tries - 1) }, SIGNAL_MS)
            signal == false -> { UserActions.showBox(host.main); p.noSignal(c, t("play.check_console")) }
            else -> UserActions.leftForSource(host.main)
        }
    }
}

/** How often and how far apart the picture is asked after switching (a console takes a moment to send one). */
private const val SIGNAL_TRIES = 3
private const val SIGNAL_MS = 1500L

internal fun openDetails(host: StackHost, c: Console, all: List<Console>) =
    host.push(host.page(ConsoleDetailsPage::class.java) { ConsoleDetailsPage(host) }.also { it.bind(c, all) })

/**
 * The consoles (owner 2026-11-25, renderings 16-a1 and 17-a2b, variant A): the shown console's name, state and what
 * runs on it next to its product picture ([ConsoleStage]), one row of console pills under it — Left/Right switch the
 * shown console at once, OK starts it, Down goes to its games — and „Zuletzt gespielt auf …“ with the console's games
 * as cards (OK starts the console too: a game cannot be started from here). Without games a calm panel says why (no
 * account yet: „Am Handy anmelden“). Every set-up console has its pill, no filter (owner 2026-11-27).
 */
@SuppressLint("ViewConstructor")
class ConsolesPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    // The stage first: its haze and picture lie under everything else.
    private val stage = put(ConsoleStage(context, th), px(ConsoleStage.X), px(ConsoleStage.Y), px(ConsoleStage.W), px(ConsoleStage.H))
    private val head = heading(t("play.title"), "")
    private val name = text(textPaint(th.hero, th.ink, 700), m, px(370f), px(ConsoleStage.X - 20f) - m)
    private val state = StateLine(context, th).also { put(it, m, px(416f) - it.ascent, px(700f), it.boxHeight.toFloat()) }
    private val extra = text(textPaint(th.body, th.muted), m, px(454f), contentW * 0.55f)
    private val pills = ArrayList<ConsolePill>()
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(664f), contentW)
    private val cardW = (contentW - 3 * th.cardGap) / 4
    private val cardH = cardW * 9 / 16
    private val row: RecyclingRow<GameCard>
    private val panel = put(PanelSurface(context, th.calm, th.cardRadius), m, px(694f), contentW, cardH)
    private val panelGlyph = put(Glyph(context, th, R.drawable.ic_console_pad), m + px(44f), px(752f), px(56f), px(56f))
    private val panelTitle = text(textPaint(th.section, th.ink, 700), m + px(132f), px(772f), contentW - px(176f))
    private val panelText = text(textPaint(th.body, th.muted), m + px(132f), px(812f), contentW - px(176f))
    private val signIn = TextButton(context, th, t("play.sign_in"), primary = false)
    /** No console set up (19): the state, what to do, „Quellen einrichten“ and „Spielen ausblenden“. */
    private val status = StatusBlock(this, th)
    /** Where „Am Handy anmelden“ leads (the console's game account), or null. */
    private var signInRoute: String? = null
    private var all: List<Console> = emptyList()
    private var shown: Console? = null
    /** The shown console's games: what runs now first, then the recently played. */
    private var games: List<PlayedTitle> = emptyList()

    init {
        val pad = rimPad(th)
        val cellH = cardH + px(GameCard.CAPTION)
        row = RecyclingRow(context, cardW, cellH, th.cardGap, {
            GameCard(context, th, cardH).also { c -> c.onClick = { shown?.let { startConsole(host, it) } } }
        }) { c, i -> c.bind(games.getOrNull(i), i == 0 && shown?.playing != null) }
        put(row, m - pad, px(694f) - pad, contentW + 2 * pad, cellH + 2 * pad)
        item(signIn, m + px(132f), px(836f), signIn.widthFor(), th.buttonHeight)
        signIn.onClick = { signInRoute?.let { act.open(it) } }
        addView(status, LayoutParams(-1, -1))
        status.visibility = GONE
        // The consoles as they stand (config, last game data; no network), so the first focus finds its pill.
        bind(GamesRepo.current(act))
    }

    override val art: String? get() = th.pages["play"]

    /** The shown console's pill; without any „Quellen einrichten“; before the consoles came "‹ Zurück". */
    override fun defaultFocus(): View? = shownPill() ?: status.primary.takeIf { status.visibility == VISIBLE } ?: backItem

    /** Down from the header's tools, and Back from the games ([chooser]): the shown console's pill. */
    override fun headerDown(): View? = shownPill()

    private fun shownPill(): ConsolePill? = pills.firstOrNull { it.console?.id == shown?.id }

    /**
     * Down from a pill goes to the shown console's games (the current card, or „Am Handy anmelden“), never to whatever
     * card lies under that pill; Up from the games goes back to the shown console's pill.
     */
    override fun focusSearch(focused: View?, direction: Int): View? {
        if (direction == FOCUS_DOWN && focused is ConsolePill) return below() ?: focused
        if (direction == FOCUS_UP && focused != null && (focused.parent === row || focused === signIn)) return shownPill() ?: focused
        return super.focusSearch(focused, direction)
    }

    private fun below(): View? = (if (row.visibility == VISIBLE) row.cellFor(row.focusIndex) else null)
        ?: signIn.takeIf { it.visibility == VISIBLE }

    /** The stage's picture comes back with the cards' ([StackPage.reloadPictures]). */
    override fun reloadPictures() {
        super.reloadPictures()
        shown?.let { stage.show(it) }
    }

    fun load() = GamesRepo.consoles(act) { list -> bind(list) }

    /** Built ahead, after [load]: the stage warms every console's picture ([ConsoleStage.warm]). */
    fun warm(done: () -> Unit) = stage.warm(all, done)

    override fun onShown() = stage.warmed()

    private fun bind(list: List<Console>) {
        all = list
        layPills()
        val sel = list.firstOrNull { it.id == shown?.id } ?: list.firstOrNull()
        if (sel != null) show(sel) else showNone()
        // The view came up before its consoles (the focus on a stand-in, "Zurück" or nowhere): the pill takes it.
        if (isShown && unchosen()) (shownPill() ?: status.primary.takeIf { status.visibility == VISIBLE })?.requestFocus()
    }

    /** One pill per console from the margin, each as wide as its bold name; rebuilt only when the consoles changed. */
    private fun layPills() {
        if (pills.map { it.console?.let { c -> c.id + c.name } } == all.map { it.id + it.name }) {
            pills.forEachIndexed { i, p -> p.console = all[i] }
            return
        }
        pills.forEach { removeView(it) }
        pills.clear()
        var x = m
        for (c in all) {
            val p = ConsolePill(context, th)
            p.console = c
            val w = p.widthFor()
            item(p, x, px(492f), w, px(64f))
            x += w + px(16f)
            p.onClick = { p.console?.let { startConsole(host, it) } }
            p.onFocusChangeListener = View.OnFocusChangeListener { _, has -> if (has) p.console?.let { focusConsole(it) } }
            pills += p
        }
    }

    /** A pill took the focus: its console shows at once (its games from the start when it already showed). */
    private fun focusConsole(c: Console) {
        if (c.id != shown?.id) show(c) else if (row.focusIndex != 0) row.toStart()
    }

    /** [c] in the stage, its texts and games (fresh data for the same console keeps the games' focus). */
    private fun show(c: Console) {
        val same = c.id == shown?.id
        shown = c
        status.visibility = GONE
        name.text = c.name
        state.bind(stateLine(c), active(c))
        extra.text = when {
            c.playing != null -> t("play.playing", c.playing.name)
            c.state == ConsoleState.UNKNOWN -> c.hint
            else -> ""
        }
        stage.show(c)
        for (p in pills) p.chosen = p.console?.id == c.id
        rowTitle.text = t("play.recent")
        val list = listOfNotNull(c.playing) + c.recent
        val changed = list.map { it.id } != games.map { it.id }
        games = list
        if (!same || changed) row.setCount(list.size, keepFocus = same)
        row.rebind()
        if (list.isNotEmpty()) return showGames(true)
        // No games: why, and the way to them where there is one.
        val acc = GamesRepo.account(c)
        val why = when {
            acc == null -> t("play.no_list") to t("play.no_list_text", c.short)
            !acc.ready -> t("play.no_account") to t("play.no_account_text", c.short)
            c.error != null -> t("play.games_error") to c.error
            else -> t("play.no_games") to t("play.no_games_text", c.short)
        }
        panelTitle.text = why.first
        panelText.text = why.second
        signInRoute = acc?.takeIf { !it.ready }?.setupRoute
        showGames(false)
    }

    /**
     * No console set up (the design's empty state, 19): that there is none, what to do, „Quellen einrichten“
     * (Einstellungen → Quellen) and „Spielen ausblenden“ (Einstellungen → Allgemein → Bereiche).
     */
    private fun showNone() {
        shown = null
        name.text = ""
        state.bind("", false)
        extra.text = ""
        stage.clear()
        rowTitle.text = ""
        games = emptyList()
        row.setCount(0, keepFocus = false)
        signInRoute = null
        showGames(false, panel = false)
        status.bind(t("play.none.title"), t("status.no_service"), t("play.none"), t("play.none.set_up"), { openSettings(act, "sources") },
            t("play.none.hide"), { openSettings(act, "general") })
        status.visibility = VISIBLE
    }

    /** The games' row, or the panel in its place (with „Am Handy anmelden“ where an account waits). */
    private fun showGames(on: Boolean, panel: Boolean = !on) {
        row.visibility = if (on) VISIBLE else INVISIBLE
        for (v in listOf(this.panel, panelGlyph, panelTitle, panelText)) v.visibility = if (panel) VISIBLE else INVISIBLE
        signIn.visibility = if (panel && signInRoute != null) VISIBLE else INVISIBLE
    }
}

/** Ready or online: the console's dot is green. */
private fun active(c: Console) = c.state == ConsoleState.READY || c.state == ConsoleState.ONLINE

/**
 * The shown console in the scene (renderings 16-a1, 17-a2b): a soft haze of light behind it (gradients; the Switch's
 * with a blue and a red tint like its controllers) and its product picture (`sources/<id>_shot.png`: the device with
 * its floor shadow and reflection, made by tools/consoleshot for exactly this stage). A console without one shows its
 * card art in the haze. Not focusable; redrawn only when the console changes.
 */
@SuppressLint("ViewConstructor")
class ConsoleStage(ctx: Context, private val th: Theme) : View(ctx), HoldsPictures {
    private val cool by lazy { HAZE_COOL.map { paint(it) } }
    private val tinted by lazy { HAZE_SWITCH.map { paint(it) } }
    private var haze: List<Paint> = emptyList()
    private val round = RoundImage()
    private val bitmap = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val full = RectF()
    private val card = RectF(th.px(CARD_X - X), th.px(CARD_Y - Y), th.px(CARD_X - X + CARD_W), th.px(CARD_Y - Y + CARD_H))
    private var image: Bitmap? = null
    private var shot = false
    private var id: String? = null
    /** The consoles' pictures warmed ahead ([warm]): drawn invisibly while the page is built ahead; let go when it shows. */
    private val warming = ArrayList<Bitmap>()
    private val warmPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 1 }
    private val warmBox = RectF()

    /** One radial haze: its centre and radii on the canvas (design px) and its stops. */
    private class Haze(val cx: Float, val cy: Float, val rx: Float, val ry: Float, val colors: IntArray, val stops: FloatArray)

    /** What the stage shows for a console: the picture's address, its size, the staged shot or the card art. */
    private class Picture(val url: String, val w: Int, val h: Int, val shot: Boolean)

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun paint(h: Haze) = Paint().apply {
        val cx = th.px(h.cx - X)
        val cy = th.px(h.cy - Y)
        shader = RadialGradient(cx, cy, th.px(h.rx), h.colors, h.stops, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(1f, h.ry / h.rx, cx, cy) })
        }
    }

    fun show(c: Console) {
        if (c.id == id) return
        id = c.id
        haze = if (c.id == "switch") tinted else cool
        image = null
        invalidate()
        val p = picture(c) ?: return
        shot = p.shot
        Images.load(p.url, p.w, p.h) { b -> if (id == c.id) { image = b; invalidate() } }
    }

    /** No console to show. */
    fun clear() {
        id = null
        haze = emptyList()
        image = null
        invalidate()
    }

    /** Its view left the page: the picture goes. */
    fun drop() { id = null; image = null; warming.clear() }

    override fun dropPicture() = drop()

    /**
     * Built ahead: every console's picture decoded at the stage's size (the first move onto a console finds it in the
     * image cache) and drawn once, invisibly, with the page's GPU frame; [done] when they are decoded.
     */
    fun warm(consoles: List<Console>, done: () -> Unit) {
        warming.clear()
        val pics = consoles.mapNotNull { picture(it) }.distinctBy { it.url }
        var left = pics.size
        if (left == 0) return done()
        for (p in pics) Images.load(p.url, p.w, p.h) { b ->
            if (b != null) warming += b
            if (--left == 0) { invalidate(); done() }
        }
    }

    /** The page shows: the warmed pictures were drawn; the image cache keeps them for the first moves. */
    fun warmed() { if (warming.isNotEmpty()) { warming.clear(); invalidate() } }

    private fun picture(c: Console): Picture? {
        GamesRepo.shotUrl(context, c.id)?.let { return Picture(it, th.px(W).toInt(), th.px(H).toInt(), true) }
        return GamesRepo.artUrl(context, c.id)?.let { Picture(it, card.width().toInt(), card.height().toInt(), false) }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        full.set(0f, 0f, w.toFloat(), h.toFloat())
        warmBox.set(w / 2f, h / 2f, w / 2f + 4f, h / 2f + 4f)
    }

    override fun onDraw(canvas: Canvas) {
        for (b in warming) canvas.drawBitmap(b, null, warmBox, warmPaint)
        for (p in haze) canvas.drawRect(full, p)
        val b = image ?: return
        if (shot) canvas.drawBitmap(b, null, full, bitmap) else round.draw(canvas, b, card, th.panelRadius)
    }

    override fun hasOverlappingRendering() = false

    companion object {
        /** The stage on the canvas (design px): tools/consoleshot/stage.swift crops the pictures to exactly this. */
        const val X = 900f
        const val Y = 90f
        const val W = 1020f
        const val H = 680f
        /** A console's card art without a staged picture: 560 × 301 centred on the haze. */
        private const val CARD_X = 1100f
        private const val CARD_Y = 250f
        private const val CARD_W = 560f
        private const val CARD_H = 301f
        // The renderings' CSS gradients (#rrggbbaa → 0xAARRGGBB), bottom layer first.
        private val HAZE_COOL = listOf(
            Haze(1380f, 400f, 560f, 380f, intArrayOf(0xE6FFFFFF.toInt(), 0xB3E9EEFF.toInt(), 0x40C9D4FF, 0x00FFFFFF), floatArrayOf(0f, 0.32f, 0.58f, 0.78f)),
        )
        private val HAZE_SWITCH = listOf(
            Haze(1720f, 430f, 280f, 240f, intArrayOf(0x33FF9AA3, 0x00FF9AA3), floatArrayOf(0f, 0.7f)),
            Haze(1150f, 450f, 280f, 240f, intArrayOf(0x338FD3FF, 0x008FD3FF), floatArrayOf(0f, 0.7f)),
            Haze(1430f, 440f, 640f, 400f, intArrayOf(0xE0FFFFFF.toInt(), 0xA6EEF0FF.toInt(), 0x40D9DCF0, 0x00FFFFFF), floatArrayOf(0f, 0.34f, 0.6f, 0.8f)),
        )
    }
}

/** A glyph of the page (the pad left of the console's name, in the panel), tinted with the ink. */
@SuppressLint("ViewConstructor")
class Glyph(ctx: Context, th: Theme, res: Int) : View(ctx) {
    private val d = ctx.getDrawable(res)!!.mutate().also { it.setTint(th.ink) }

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = d.setBounds(0, 0, w, h)

    override fun onDraw(canvas: Canvas) = d.draw(canvas)
}

/** „● Bereit · HDMI 3“: a 12 px dot (`ready` while ready or online, else `inactive`) 12 px before the text (body_large). */
@SuppressLint("ViewConstructor")
class StateLine(ctx: Context, private val th: Theme) : View(ctx) {
    private val paint = textPaint(th.bodyLarge, th.ink)
    private val dot = fillPaint(th.ready)
    private val fit = Fitted(paint)
    private var text = ""

    /** Distance from the view's top to the baseline, and the view's height (the paint's size is fixed: read once). */
    val ascent: Float = -paint.fontMetrics.ascent
    val boxHeight: Int = ceil(ascent + paint.fontMetrics.descent).toInt() + 1

    init {
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun bind(s: String, on: Boolean) {
        val c = if (on) th.ready else th.inactive
        if (s == text && c == dot.color) return
        text = s
        dot.color = c
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (text.isEmpty()) return
        // The rendering's dot sits 2 px above the baseline (its centre 8 px above it).
        canvas.drawCircle(th.px(6f), ascent - th.px(8f), th.px(6f), dot)
        canvas.drawText(fit.of(text, width - th.px(24f)), th.px(24f), ascent, paint)
    }

    override fun hasOverlappingRendering() = false
}

/**
 * A console of the Spielen row (renderings 16): its glyph (26 px), name (body) and a 12 px state dot, 64 px tall,
 * `calm`; the shown console's pill `chosen` with its name bold, the focused one the light seam. Its width comes from
 * [widthFor] (the bold name, so nothing moves when it is chosen).
 */
@SuppressLint("ViewConstructor")
class ConsolePill(ctx: Context, th: Theme) : FocusItem(ctx, th, seam = true) {
    var console: Console? = null
        set(v) {
            field = v
            contentDescription = v?.name
            icon = when (v?.id) { "ps5" -> R.drawable.ic_console_tower; "switch" -> R.drawable.ic_console_handheld; "xbox" -> R.drawable.ic_console_box; else -> R.drawable.ic_sports_esports }
            dot.color = if (v != null && active(v)) th.ready else th.inactive
            invalidate()
        }
    var chosen = false
        set(v) { if (v == field) return; field = v; invalidate() }
    private var icon = R.drawable.ic_sports_esports
    private val icons = IconSet(ctx, th.ink)
    private val text = textPaint(th.body, th.ink)
    private val measure = textPaint(th.body, th.ink, 600)
    private val idle = fillPaint(th.calm)
    private val pick = fillPaint(th.chosen)
    private val dot = fillPaint(th.ready)

    init { fairyX = 0.9f; fairyY = 0f; fairyScale = 0.4f }

    fun widthFor(): Float = th.px(PAD_L + ICON + GAP + DOT_GAP + DOT + PAD_R) + measure.measureText(console?.name.orEmpty())

    override fun sized() { radius = box.height() / 2 }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        if (!focused) canvas.drawRoundRect(r, radius, radius, if (chosen) pick else idle)
        val x = r.left + th.px(PAD_L)
        drawIcon(canvas, icons[icon], x + th.px(ICON) / 2, r.centerY(), th.px(ICON))
        text.typeface = weight(if (focused || chosen) 600 else 400)
        val label = console?.name.orEmpty()
        val tx = x + th.px(ICON + GAP)
        canvas.drawText(label, tx, r.centerY() + text.textSize * 0.36f, text)
        canvas.drawCircle(tx + text.measureText(label) + th.px(DOT_GAP + DOT / 2), r.centerY(), th.px(DOT / 2), dot)
    }

    companion object {
        // The rendering's pill: 24 in, the 26 px glyph, 12 to the name, 14 to the dot (12 px), 30 to the end.
        private const val PAD_L = 24f
        private const val ICON = 26f
        private const val GAP = 12f
        private const val DOT_GAP = 14f
        private const val DOT = 12f
        private const val PAD_R = 30f
    }
}

/**
 * A game of „Zuletzt gespielt auf …“ (renderings 16): its picture 16:9 ([picH] high, the rim around it only), the title
 * (body, 600) 36 px and „Gestern · 42 Std.“ (caption, muted) 66 px under it. Without a picture the design's
 * placeholder gradient.
 */
@SuppressLint("ViewConstructor")
class GameCard(ctx: Context, th: Theme, private val picH: Float) : FocusItem(ctx, th), HoldsPictures {
    var image: Bitmap? = null
        set(v) { if (v === field) return; field = v; invalidate() }

    override fun dropPicture() { image = null }
    private var title = ""
    private var meta = ""
    private val round = RoundImage()
    private val placeholder = Paint(Paint.ANTI_ALIAS_FLAG)
    private val titleFit = Fitted(textPaint(th.body, th.ink, 600))
    private val metaFit = Fitted(textPaint(th.caption, th.muted))

    init { fairyX = 0.95f; fairyY = 0.04f }

    /** Shows [g] ([playing]: it runs now); its picture is loaded at the card's size. */
    fun bind(g: PlayedTitle?, playing: Boolean) {
        payload = g
        title = g?.name.orEmpty()
        contentDescription = title
        meta = g?.let { playedMeta(it, playing) }.orEmpty()
        invalidate()
        val w = (layoutParams?.width ?: 0) - 2 * pad
        loadPicture(g?.imageUrl, w, picH.toInt()) { image = it }
    }

    /** The shape is the picture; the texts lie under it, inside the view. */
    override fun sized() {
        box.bottom = box.top + picH
        placeholder.shader = LinearGradient(box.left, box.top, box.right, box.bottom, th.placeholderTop, th.placeholderBottom, Shader.TileMode.CLAMP)
    }

    override fun drawUnder(canvas: Canvas, r: RectF) = round.drawOr(canvas, image, r, radius, placeholder)

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawText(titleFit.of(title, r.width()), r.left, r.bottom + th.px(36f), titleFit.paint)
        canvas.drawText(metaFit.of(meta, r.width()), r.left, r.bottom + th.px(66f), metaFit.paint)
    }

    companion object {
        /** Room under the picture for the title and the line under it (design px). */
        const val CAPTION = 76f
    }
}

/** „Gestern · 42 Std.“, „Läuft gerade · 3 Std.“: when it was played (or that it runs now) and how long in all. */
internal fun playedMeta(g: PlayedTitle, playing: Boolean): String {
    val start = if (playing) t("play.playing_now")
        else g.lastPlayed?.let { TimeText.ago(it).replaceFirstChar { c -> c.titlecase(I18n.locale) } }
    val time = g.playMinutes?.takeIf { it > 0 }?.let { if (it >= 60) t("play.hours", it / 60) else t("play.minutes", it) }
    return listOfNotNull(start, time).joinToString(" · ")
}

/** A console card of the row (05): its colour, name and "Bereit · HDMI 1". */
@SuppressLint("ViewConstructor")
class DeviceCard(ctx: Context, th: Theme, private val tall: Boolean = false) : FocusItem(ctx, th) {
    var console: Console? = null
        set(v) {
            field = v
            contentDescription = v?.name
            line = v?.let { stateLine(it) }.orEmpty()
            bg.color = v?.let { consoleColor(it) } ?: th.consoleCard
            invalidate()
        }
    /** "Bereit · HDMI 1" (made when the console is set, not per draw). */
    private var line = ""
    private val bg = fillPaint(th.consoleCard)
    private val name = Fitted(textPaint(th.section, th.light, 700))
    private val state = Fitted(textPaint(if (tall) th.body else th.caption, th.light))
    private val link = textPaint(th.caption, th.light, 600)
    private val details = t("action.details") + "  ›"

    init { fairyX = 0.95f; fairyY = 0.04f; fairyScale = 0.5f }

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        val c = console ?: return
        canvas.drawRoundRect(r, radius, radius, bg)
        val w = r.width() - th.px(56f)
        if (tall) {
            // render.py source-grid: name at 80, state at 128, "Details ›" at 204 of 240, 28 px in.
            canvas.drawText(name.of(c.name, w), r.left + th.px(28f), r.top + th.px(80f), name.paint)
            canvas.drawText(state.of(line, w), r.left + th.px(28f), r.top + th.px(128f), state.paint)
            canvas.drawText(details, r.left + th.px(28f), r.top + th.px(204f), link)
        } else {
            // render.py library "device": name at 82, state at 126 of 200, 24 px in.
            canvas.drawText(name.of(c.name, w), r.left + th.px(24f), r.top + th.px(82f), name.paint)
            canvas.drawText(state.of(line, w), r.left + th.px(24f), r.top + th.px(126f), state.paint)
        }
    }
}

/** The sources (29): every console as a tall card in its colour with "Details ›". */
@SuppressLint("ViewConstructor")
class SourcesPage(host: StackHost) : StackPage(host) {
    private val backItem = back()
    private val head = heading(t("play.sources"), t("path", t("play.nav"), t("play.sources")))
    private val rowTitle = text(textPaint(th.section, th.ink, 700), m, px(310f), contentW, text = t("play.available"))
    private val cellW = (contentW - 2 * th.cardGap) / 3
    private val grid: RecyclingGrid<DeviceCard>
    private var all: List<Console> = emptyList()

    init {
        val pad = rimPad(th)
        grid = RecyclingGrid(context, 3, cellW, px(240f), th.cardGap, px(264f), {
            DeviceCard(context, th, tall = true).also { c -> c.onClick = { c.console?.let { openDetails(host, it, all) } } }
        }) { c, i -> c.console = all.getOrNull(i) }
        put(grid, m - pad, px(350f) - pad, contentW + 2 * pad, rowsHeight(th, px(350f), px(240f), px(264f)))
    }

    override val art: String? get() = th.pages["play"]

    override val content: Recycling get() = grid

    // Before the grid has its cells "Zurück" holds the focus; the card takes it as soon as they exist.
    override fun defaultFocus(): View? = grid.cellFor(grid.focusIndex)?.takeIf { grid.ready() } ?: backItem

    /** The consoles; asked again (fresh game data) with the same consoles, the focus stays where it is. */
    fun bind(list: List<Console>) {
        val same = all.map { it.id } == list.map { it.id }
        all = list
        grid.setCount(list.size, keepFocus = same)
        grid.rebind()
        if (isShown && !same) grid.focusCurrent(0)
    }
}

/**
 * A console's details (15, 45, 46): the panel with its state ("Bereit", "Quelle verbunden", what was played or which
 * input it is on) and "Konsole starten" / "Quelle öffnen"; the list of all sources ("HDMI 1 · PlayStation 5 ›") — OK
 * on another shows that one here.
 */
@SuppressLint("ViewConstructor")
class ConsoleDetailsPage(host: StackHost) : SplitPage(host, playIcon = false) {
    private var console: Console? = null
    private var all: List<Console> = emptyList()

    init { action.onClick = { console?.let { startConsole(host, it) } } }

    override val art: String? get() = th.pages["play"]

    fun bind(c: Console, list: List<Console>) {
        all = list
        show(c)
        this.list.setCount(list.size, keepFocus = false)
        this.list.rebind()
        // The design (15, 45, 46) focuses the console's own row; it takes the focus as soon as the list has its cells.
        this.list.focusCurrent(list.indexOfFirst { it.id == c.id }.coerceAtLeast(0))
    }

    /** The console's own row takes the focus once the list has its cells (the action stands in until then). */
    override val content: Recycling get() = list

    private fun show(c: Console) {
        console = c
        head.first.text = c.name
        head.second.text = listOf(t("play.console"), c.input).filter { it.isNotEmpty() }.joinToString(" · ")
        hero.text = stateText(c)
        val active = c.state == ConsoleState.READY || c.state == ConsoleState.ONLINE
        meta.text = if (active) t("play.source_connected") else t("play.source_inactive")
        desc.text = playedLine(c).ifEmpty {
            if (c.input.isNotEmpty()) t("play.assigned", c.name, c.input) else c.hint
        }
        actionLabel(if (active) t("play.start") else t("play.open_source"))
        listLabel.text = t("play.available")
        list.rebind()
    }

    override fun bindRow(c: ListRow, i: Int) {
        val s = all.getOrNull(i)
        c.payload = s
        c.title = s?.let { listOf(it.input, it.name).filter { x -> x.isNotEmpty() }.joinToString(" · ") }.orEmpty()
        c.value = ""
    }

    override fun rowClicked(c: ListRow) { (c.payload as? Console)?.let { show(it) } }
}

/**
 * The HDMI view (09, 39 connecting, 40/76 no signal, 75): full screen on the dark gradient without art; the input,
 * the console's name and the state; without a signal what to check and "Quelle wechseln" (the sources, 29).
 */
@SuppressLint("ViewConstructor")
class HdmiPage(host: StackHost) : StackPage(host) {
    override val fullscreen = true
    private val backItem = back(t("play.source"), light = true)
    private val input = text(textPaint(th.section, th.light), m, px(460f), contentW)
    private val title = text(textPaint(th.hero, th.light, 700), m, px(540f), contentW)
    private val status = text(textPaint(th.bodyLarge, th.light), m, px(590f), contentW)
    private val hint = text(textPaint(th.body, th.light), m, px(640f), contentW)
    private val change = TextButton(context, th, t("play.change_source"), primary = true)
    private var console: Console? = null
    /** Counts the starts shown here: an answer for an older one (this pooled view shows another console now) is stale. */
    private var token = 0

    init {
        item(change, m, px(685f), change.widthFor(), th.buttonHeight)
        // A design that centres it (Fokus, spielen_hdmi: `look.hdmi`): the lines and the button centred on the page, the
        // path leads back (no „‹ Quelle“).
        if (th.centredHdmi) {
            for (v in listOf(input, title, status, hint)) v.paint.textAlign = android.graphics.Paint.Align.CENTER
            move(change, (th.canvasW * th.scale - change.widthFor()) / 2, px(685f))
        }
        change.onDark = true
        change.onClick = { host.push(host.page(SourcesPage::class.java) { SourcesPage(host) }.also { p -> GamesRepo.consoles(act) { p.bind(it) } }) }
    }

    override val art: String? get() = ThemeArt.DARK

    /** The view of a start: leaving Spielen (the console is on the TV, back to Start) takes it off the stack. */
    override val transient: Boolean get() = true

    override fun defaultFocus(): View? = change.takeIf { it.visibility == VISIBLE } ?: backItem

    private fun show(c: Console, state: String, h: String, button: Boolean) {
        console = c
        input.text = c.input
        title.text = c.name
        status.text = state
        hint.text = h
        change.visibility = if (button) VISIBLE else GONE
        if (button && isShown) change.requestFocus()
    }

    /** A new start of [c] (the view is reused): its token, which [showing] checks for the answers. */
    fun connecting(c: Console): Int {
        show(c, t("play.connecting"), "", false)
        return ++token
    }

    /** Still the start [t], on top of its stack and in front (late answers act only then). */
    fun showing(t: Int): Boolean = t == token && isShown && act.current === (host as? ch.pburkhalter.navitv.host.Screen)

    fun noSignal(c: Console, why: String) = show(c, t("play.no_signal"), why, true)
}
