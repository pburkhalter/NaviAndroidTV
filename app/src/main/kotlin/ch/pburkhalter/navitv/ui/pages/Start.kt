package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.BlendModeColorFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.summary.DestinationSummary
import ch.pburkhalter.navitv.summary.HomeSummary
import ch.pburkhalter.navitv.summary.WatchSummary
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.nav.StartEntry
import ch.pburkhalter.navitv.player.Player
import ch.pburkhalter.navitv.summary.SummaryPoller
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.util.Greeting
import java.util.Calendar
import ch.pburkhalter.navitv.ui.kit.Fitted
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.FocusItem
import ch.pburkhalter.navitv.ui.kit.RoundImage
import ch.pburkhalter.navitv.ui.kit.fillPaint
import ch.pburkhalter.navitv.ui.kit.textPaint

/**
 * Start (design 00-start): the greeting as the title („Guten Abend, Patrik.“: the hour and the active profile's first
 * name; owner 2026-11-29, it replaced „Willkommen zu Hause.“ and the small greeting at the top left), the subtitle, and
 * Start's entries (config `start`, [Nav.startEntries]) across the content width in one of two looks (config
 * `ui.startStyle`, Einstellungen → Allgemein → Bedienung → Startseite; applies at once): live cards (`cards`, the
 * default, [LiveCard]: the owner's card system, one layout for every card, with an action row) or the design's
 * tall art cards (`design`), each with one live line from its [ch.pburkhalter.navitv.summary.SummarySource]
 * ("Weiterschauen · Nordlicht", "Jetzt läuft · Waldlicht"). Both ask the same [SummaryPoller] (demo data with `ui.demo`).
 * Start counts as loaded ([loading]) once every card has its first answer and its pictures, drawn: the fairy waits for
 * that (MainActivity).
 * Nothing is selected after opening; the first key selects the first card.
 */
class StartScreen(act: PageActivity, private val th: Theme) : Screen(act) {
    override val key = "start"
    override val art: String? get() = th.pages["start"]
    private val layer = FixedLayer(act)
    override val root: View = layer
    private val m = th.margin
    private val contentW = th.canvasW * th.scale - 2 * m
    private val title = layer.text(textPaint(th.hero, th.ink, 700), m, th.px(195f), contentW)
    private var hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    /** The profiles were asked once for the greeting's name (they are read by the picker otherwise). */
    private var askedProfiles = false
    /**
     * The cards' row (owner 2026-11-29): up to five share the content width; with more, each keeps the five-card width
     * and the row scrolls sideways in whole-card steps as the focus moves (the next card peeks in the right margin).
     * From the content's left edge (less the rim's room) to the screen's right edge.
     */
    private val row = CardRow()
    /** The design's art cards, or the live cards (one list is empty). */
    private var cards: List<StartCard> = emptyList()
    private var live: List<LiveCard> = emptyList()
    private var builtKey = ""
    // Zuhause's live card shows the favourites (OK opens their control page here, [openFavorite]; none: [pickFavorites]).
    private val poller = SummaryPoller(act) { k, s ->
        cards.firstOrNull { it.entry.key == k }?.let { it.line = line(it.entry, s) }
        live.firstOrNull { it.entry.key == k }?.bind(s)
    }
    /** The art cards' pictures still on their way (of the cards built last: [built] counts the builds). */
    private var artPending = 0
    private var built = 0
    /** Waits for Start to be loaded ([loading]); a check is posted for the frame that draws the last piece. */
    private var whenLoaded: (() -> Unit)? = null
    private var checkPosted = false

    init {
        layer.text(textPaint(th.section, th.muted), m, th.px(245f), contentW, text = t("start.subtitle"))
        // From the content's left edge less the cards' rim room to the screen's right edge.
        layer.put(row, m - th.px(ROW_ROOM), 0f, th.canvasW * th.scale - m + th.px(ROW_ROOM), th.px(1080f))
        greet()
        build()
        // The entries and look (`start`, `ui.startStyle`) and a profile's name (`profiles.names`) follow at once.
        Config.get(act).onChange(act) { build(); greet() }
        poller.onAnswer = ::loadChanged
    }

    override fun loading(whenLoaded: () -> Unit): Boolean {
        if (loaded()) return false
        this.whenLoaded = whenLoaded
        return true
    }

    /** Every card has its first answer and the pictures it shows (decoded; drawn is the frame after, [loadChanged]). */
    private fun loaded(): Boolean = poller.answered && artPending == 0 && live.all { it.pictureLoaded }

    /** An answer or a picture came: once all is there, [whenLoaded] runs after the frame that draws it. */
    private fun loadChanged() {
        if (whenLoaded == null || checkPosted || !loaded()) return
        checkPosted = true
        // This frame's animation step runs before its traversal; the message posted from there runs after the draw.
        layer.postOnAnimation {
            layer.post {
                checkPosted = false
                if (loaded()) whenLoaded?.let { whenLoaded = null; it() }
            }
        }
    }

    override fun onHour(hour: Int) {
        this.hour = hour
        greet()
    }

    /**
     * The title: the hour's greeting with the active profile's first name (none without a media library). The profiles
     * are asked once when nobody read them yet (the picker reads them otherwise). The fairy's spot without a focus
     * stays right of the title, however long the name.
     */
    fun greet() {
        val lib = ch.pburkhalter.navitv.content.MediaRepo.library(act)
        // The guest („Gast“) is greeted without a name.
        val name = if (lib == null) null else ch.pburkhalter.navitv.content.Profiles.activeProfile(act)?.takeIf { !it.guest }?.firstName
        if (lib != null && name == null && !askedProfiles && lib.status().ready) {
            askedProfiles = true
            // The header's initial follows the same answer.
            ch.pburkhalter.navitv.content.Profiles.list(act) { greet(); act.kit.profileInitial() }
        }
        title.text = Greeting.title(hour, name)
        val end = m + title.paint.measureText(title.text)
        // ClearKit's spot (1330), moved right when the greeting's name reaches it.
        act.fairy.homeX = maxOf(th.px(1330f), end + th.px(150f)).coerceAtMost(th.px(1480f))
    }

    /** The cards for Start's entries; rebuilt only when the look, the entries or the data source changed. */
    private fun build() {
        val cfg = Config.get(act)
        val list = Nav.startEntries(cfg)
        val liveStyle = cfg.startStyle == Config.START_CARDS
        val k = (if (liveStyle) "live|" else "design|") + list.joinToString(",") { it.key } + "|" + cfg.demo
        if (k == builtKey) return
        builtKey = k
        // The entry with the focus (a card or one of its controls) keeps it in the new look.
        val f = act.root.findFocus()
        val focusAt = if (f == null) -1 else maxOf(cards.indexOfFirst { it === f }, live.indexOfFirst { it === f.parent })
        cards.forEach { row.removeView(it) }
        live.forEach { row.removeView(it) }
        val gen = ++built
        artPending = 0
        // render.py "start": the entries share the content width, 24 px apart, 480 px tall from y 340, radius 26; the live
        // cards (card_varianten.py) 550 px tall from y 318. Fewer entries: wider cards, nothing else changes.
        val n = maxOf(1, list.size)
        // Never narrower than five cards (their labels and controls fit whole); more than five scroll.
        val w = (contentW - th.cardGap * (minOf(n, MAX_SHARED) - 1)) / minOf(n, MAX_SHARED)
        row.setup(w + th.cardGap, n)
        val h = th.px(if (liveStyle) 550f else 480f)
        val y = th.px(if (liveStyle) 318f else 340f)
        if (liveStyle) {
            cards = emptyList()
            live = list.mapIndexed { i, e ->
                val card = LiveCard(act, th, e, i, w, h, { d -> live.getOrNull(i + d)?.face }, { key, id ->
                    act.fairy.wake()
                    when {
                        id.startsWith(HomeSummary.OPEN) -> openFavorite(id.removePrefix(HomeSummary.OPEN))
                        id == HomeSummary.PICK -> pickFavorites()
                        // „Weiter ansehen ›“ resumes at once (no „Fortsetzen ab …“ question), the pages' own way to play.
                        // The Apps card: the app used last (the operator's TV app resumes live TV).
                        id.startsWith(ch.pburkhalter.navitv.summary.AppsSummary.OPEN) ->
                            act.launch(ch.pburkhalter.navitv.data.AppRef(id.removePrefix(ch.pburkhalter.navitv.summary.AppsSummary.OPEN)), act.root.findFocus())
                        id.startsWith(WatchSummary.RESUME) -> act.playMedia(id.removePrefix(WatchSummary.RESUME), act.root.findFocus(), Player.RESUME)
                        // Filme's or Serien's „Ansehen ›“: the title's details on that section.
                        id.startsWith(WatchSummary.DETAILS) -> { act.navigate(key); act.current?.showItem(id.removePrefix(WatchSummary.DETAILS)) }
                        else -> poller.perform(key, id) { msg -> act.say(msg, 5) }
                    }
                }, ::loadChanged)
                card.face.onClick = { act.navigate(e.key) }
                val o = card.room
                row.put(card, row.x0 + i * (w + th.cardGap) - o, y - o, w + 2 * o, h + 2 * o)
            }
        } else {
            live = emptyList()
            cards = list.mapIndexed { i, e ->
                row.item(StartCard(act, th, e), row.x0 + i * (w + th.cardGap), y, w, h).apply {
                    onClick = { act.navigate(e.key) }
                    val url = th.startCardOf(e.key)?.let { Images.ASSET + it } ?: th.tileArtUrl(i)
                    if (url != null) {
                        artPending++
                        Images.load(url, w.toInt(), h.toInt()) { b ->
                            image = b
                            if (gen == built) { artPending--; loadChanged() }
                        }
                    }
                }
            }
        }
        if (focusAt >= 0) mains().let { it.getOrNull(minOf(focusAt, it.size - 1))?.requestFocus() }
        poller.setKeys(list.map { it.key })
        loadChanged()
    }

    /** A favourite's mini tile on Zuhause's card: Zuhause with the favourite's control page on top (Back: Zuhause). */
    private fun openFavorite(entity: String) {
        act.navigate("home")
        (act.current as? ch.pburkhalter.navitv.ui.pages.HomeEntry)?.openFavorite(entity)
    }

    /** „Favoriten wählen ›“ on Zuhause's card (none yet): Zuhause with its favourites page on top (Back: Zuhause). */
    private fun pickFavorites() {
        act.navigate("home")
        (act.current as? ch.pburkhalter.navitv.ui.pages.HomeEntry)?.openFavorites()
    }

    /**
     * Start's cards side by side; with more than [MAX_SHARED] it scrolls sideways in whole-card steps so the focused
     * card is whole on screen (180 ms like the other rows; its own scroll offset, nothing is laid out again). It begins
     * at the content's left edge less the cards' rim room, so a card scrolled out to the left is gone, and reaches the
     * screen's right edge, where the next card peeks in.
     */
    private inner class CardRow : FixedLayer(act) {
        /** Where the first card's shape starts in the row (the rim's room before it). */
        val x0: Float get() = th.px(ROW_ROOM)
        private var pitch = 1f
        private var count = 0
        private var first = 0
        private var anim: android.animation.ValueAnimator? = null

        init { clipChildren = true }

        fun setup(pitch: Float, count: Int) {
            this.pitch = pitch
            this.count = count
            first = 0
            anim?.cancel()
            scrollTo(0, 0)
        }

        override fun requestChildFocus(child: View?, focused: View?) {
            super.requestChildFocus(child, focused)
            val i = live.indexOfFirst { it === child }.takeIf { it >= 0 } ?: cards.indexOfFirst { it === child }
            if (i >= 0) reveal(i)
        }

        /** Scrolls only as far as card [i] needs to be whole on screen. */
        private fun reveal(i: Int) {
            if (count <= MAX_SHARED) return
            val f = when {
                i < first -> i
                i > first + MAX_SHARED - 1 -> i - MAX_SHARED + 1
                else -> first
            }.coerceIn(0, count - MAX_SHARED)
            if (f == first) return
            first = f
            anim?.cancel()
            anim = android.animation.ValueAnimator.ofInt(scrollX, (f * pitch).toInt()).setDuration(180).apply {
                interpolator = ch.pburkhalter.navitv.ui.GlassCard.DECEL
                addUpdateListener { scrollTo(it.animatedValue as Int, 0) }
                start()
            }
        }

        override fun hasOverlappingRendering() = false
    }

    /** The views that stand for the entries (Left/Right between them, OK opens the destination). */
    private fun mains(): List<View> = if (live.isNotEmpty()) live.map { it.face } else cards

    override fun defaultFocus(): View? = live.firstOrNull()?.face ?: cards.firstOrNull()

    /** Back from a live card's control returns to its card first (then the activity deselects). */
    override fun onBack(): Boolean {
        val f = act.root.findFocus() ?: return false
        val card = live.firstOrNull { f in it.controls } ?: return false
        card.face.requestFocus()
        return true
    }

    override fun onShow() {
        // Back from the picker or another profile chosen over the API: its name.
        onHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
        build()
        poller.onShow()
    }

    override fun onHide() = poller.onHide()

    /** One short live line per destination from its summary; without one, the entry's Start subtitle. */
    private fun line(e: StartEntry, s: DestinationSummary?): String {
        s ?: return e.subtitle
        fun join(a: String, b: String) = listOf(a, b).filter { it.isNotEmpty() }.joinToString(" · ")
        return when (e.key) {
            "watch", "movies", "series" -> join(s.status, s.title)
            "music" -> if (s.actions.any { it.icon == "pause" }) t("start.now_playing", s.title) else join(s.status, s.title)
            "play" -> s.title.ifEmpty { s.status }
            "home" -> join(s.title, s.detail)
            else -> s.status
        }.ifEmpty { e.subtitle }
    }

    private companion object {
        /** Cards that share the content width; more scroll sideways (each keeps this many's width). */
        const val MAX_SHARED = 5
        /** Room left of the first card in the row (its rim: more than any card's pad). */
        const val ROW_ROOM = 24f
    }
}

/**
 * A Start card (render.py "start"): the destination's art cropped tall, the design's veil (#17213b at 33 %), the title
 * (display size, bold, light) and one live line (body, light) near its bottom. Under the texts the media cards' shade
 * from 55 % of the card's height down (not in render.py: live lines are longer than the design's "Bereit", and light
 * text over bright art such as the white controller was unreadable).
 */
@SuppressLint("ViewConstructor")
class StartCard(ctx: Context, th: Theme, val entry: StartEntry) : FocusItem(ctx, th) {
    var image: Bitmap? = null
        set(v) { if (v === field) return; field = v; invalidate() }
    var line: String = entry.subtitle
        set(v) { if (v == field) return; field = v; invalidate() }
    /**
     * The design's uniform veil over the art, folded into the art's draw (SRC_ATOP of the veil colour over an opaque
     * picture = the veil drawn over it): the shade under the texts is then the only overlay (V3, one full fill less).
     */
    private val veil = BlendModeColorFilter(th.startVeil, BlendMode.SRC_ATOP)
    private val round = RoundImage(veil)
    private val placeholder = fillPaint(th.placeholderTop).apply { colorFilter = veil }
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadeBox = RectF()
    private val title = Fitted(textPaint(th.displaySmall, th.light, 700))
    private val sub = Fitted(textPaint(th.body, th.light))

    init {
        radius = th.startRadius
        contentDescription = entry.title
        fairyX = 0.94f
        fairyY = 0.03f
        fairyScale = 0.55f
    }

    override fun sized() {
        shadeBox.set(box.left, box.top + box.height() * SHADE_FROM, box.right, box.bottom)
        shade.shader = LinearGradient(0f, shadeBox.top, 0f, shadeBox.bottom, th.shadeBottom and 0xFFFFFF, th.shadeBottom, Shader.TileMode.CLAMP)
    }

    override fun drawUnder(canvas: Canvas, r: RectF) = round.drawOr(canvas, image, r, radius, placeholder)

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {
        canvas.drawRoundRect(shadeBox, radius, radius, shade)
        // Baselines 390 and 436 px below the card's top (730 and 776 at y 340), 28 px in.
        val x = r.left + th.px(28f)
        val w = r.width() - th.px(56f)
        canvas.drawText(title.of(entry.title, w), x, r.top + r.height() * 390 / 480, title.paint)
        canvas.drawText(sub.of(line, w), x, r.top + r.height() * 436 / 480, sub.paint)
    }

    companion object {
        /** Where the shade under the texts starts (fraction of the card's height). */
        private const val SHADE_FROM = 0.55f
    }
}
