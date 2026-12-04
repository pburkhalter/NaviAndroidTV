package ch.pburkhalter.navitv.ui.focus

import android.view.View
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.content.Profiles
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.player.Player
import ch.pburkhalter.navitv.summary.HomeSummary
import ch.pburkhalter.navitv.summary.SummaryPoller
import ch.pburkhalter.navitv.summary.WatchSummary
import ch.pburkhalter.navitv.summary.Summaries
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.util.Greeting
import java.util.Calendar

/**
 * Fokus's Home: the greeting as the title and its line like Klar's Start, then Start's entries (config `start`,
 * [Nav.startEntries]) as minimal live cards ([FocusLiveCard]) side by side: the same summaries ([SummaryPoller], demo
 * data with `ui.demo`), the same actions and the same loaded contract for the fairy ([loading]). Behind the page the
 * colour field of the focused card's picture. Nothing is selected after opening; the first key selects the first card.
 */
internal class FocusHomeScreen(act: PageActivity, private val th: Theme) : Screen(act) {
    override val key = Nav.START
    /** The focused card's picture as the page's colour field (none before a card is chosen). */
    override var art: String? = null
        private set
    private val layer = FixedLayer(act)
    override val root: View = layer
    private val m = th.margin
    private val contentW = th.canvasW * th.scale - 2 * m
    private val title = layer.text(textPaint(th.px(64f), th.ink, 700), m, th.px(210f), contentW)
    private var hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    private var askedProfiles = false
    private val row = Row()
    private var cards: List<FocusLiveCard> = emptyList()
    private var builtKey = ""
    private val poller = SummaryPoller(act, { key ->
        if (key == "home") HomeSummary(act, featureScene = true) else Summaries.source(act, key)
    }) { k, s -> cards.firstOrNull { it.entry.key == k }?.bind(s) }
    private var whenLoaded: (() -> Unit)? = null
    private var checkPosted = false

    init {
        layer.text(textPaint(th.px(26f), th.muted, 300), m, th.px(262f), contentW, text = t("start.subtitle"))
        layer.put(row, m - th.px(ROW_ROOM), 0f, th.canvasW * th.scale - m + th.px(ROW_ROOM), th.px(1080f))
        greet()
        build()
        Config.get(act).onChange(act) { build(); greet() }
        poller.onAnswer = ::loadChanged
    }

    override fun loading(whenLoaded: () -> Unit): Boolean {
        if (loaded()) return false
        this.whenLoaded = whenLoaded
        return true
    }

    private fun loaded(): Boolean = poller.answered && cards.all { it.pictureLoaded }

    /** An answer or a picture came: once all is there, [whenLoaded] runs after the frame that draws it. */
    private fun loadChanged() {
        if (whenLoaded == null || checkPosted || !loaded()) return
        checkPosted = true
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

    /** The hour's greeting with the active profile's first name (Klar's Start does the same). */
    private fun greet() {
        val lib = MediaRepo.library(act)
        val name = if (lib == null) null else Profiles.activeProfile(act)?.takeIf { !it.guest }?.firstName
        if (lib != null && name == null && !askedProfiles && lib.status().ready) {
            askedProfiles = true
            Profiles.list(act) { greet(); act.kit.profileInitial() }
        }
        title.text = Greeting.title(hour, name)
        val end = m + title.paint.measureText(title.text)
        act.fairy.homeX = maxOf(th.px(1330f), end + th.px(150f)).coerceAtMost(th.px(1480f))
    }

    /** The cards for Start's entries; rebuilt only when the entries or the data source changed. */
    private fun build() {
        val cfg = Config.get(act)
        val list = Nav.startEntries(cfg)
        val k = list.joinToString(",") { it.key } + "|" + cfg.demo
        if (k == builtKey) return
        builtKey = k
        val f = act.root.findFocus()
        val focusAt = cards.indexOfFirst { f != null && (f === it.face || f === it.heading) }
        cards.forEach { row.removeView(it) }
        val n = maxOf(1, list.size)
        val shared = minOf(n, MAX_SHARED)
        val gap = th.px(GAP)
        val w = (contentW - gap * (shared - 1)) / shared
        row.setup(w + gap, n)
        val h = th.px(CARD_H)
        val y = th.px(CARD_TOP)
        cards = list.mapIndexed { i, e ->
            val card = FocusLiveCard(act, th, e, i, w, { d -> cards.getOrNull(i + d) }, ::perform,
                { act.navigate(e.key) }, ::pictureLoaded, ::pictureFocused)
            val o = card.room.toFloat()
            row.put(card, row.x0 + i * (w + gap) - o, y - o, w + 2 * o, h + 2 * o)
        }
        if (focusAt >= 0) cards.getOrNull(minOf(focusAt, cards.size - 1))?.face?.requestFocus()
        poller.setKeys(list.map { it.key })
        loadChanged()
    }

    /** OK on a card's control: the same ways as Klar's Start (resume at once, open a favourite, the summary's action). */
    private fun perform(key: String, id: String) {
        act.fairy.wake()
        when {
            id.startsWith(HomeSummary.OPEN) -> { act.navigate("home"); (act.current as? ch.pburkhalter.navitv.ui.pages.HomeEntry)?.openFavorite(id.removePrefix(HomeSummary.OPEN)) }
            id == HomeSummary.PICK -> { act.navigate("home"); (act.current as? ch.pburkhalter.navitv.ui.pages.HomeEntry)?.openFavorites() }
            // The Apps card: the app used last (the operator's TV app resumes live TV).
            id.startsWith(ch.pburkhalter.navitv.summary.AppsSummary.OPEN) ->
                act.launch(ch.pburkhalter.navitv.data.AppRef(id.removePrefix(ch.pburkhalter.navitv.summary.AppsSummary.OPEN)), act.root.findFocus())
            id.startsWith(WatchSummary.RESUME) -> act.playMedia(id.removePrefix(WatchSummary.RESUME), act.root.findFocus(), Player.RESUME)
            id.startsWith(WatchSummary.DETAILS) -> { act.navigate(key); act.current?.showItem(id.removePrefix(WatchSummary.DETAILS)) }
            else -> poller.perform(key, id) { msg -> act.say(msg, 5) }
        }
    }

    /**
     * A card's picture came: its colour field is baked ahead, so the card's first focus fades to it at once (on the
     * box the first key's bake waited behind Start's work, and the field came with the second key).
     */
    private fun pictureLoaded() {
        loadChanged()
        for (c in cards) if (c.pictureLoaded) ThemeArt.artOf(th, c.pictureUrl)?.let { act.warmBackground(it) }
    }

    /**
     * A card (or one of its controls) got the focus: its picture becomes the page's colour field, after a short rest
     * (moving along the cards crossfades once, to where the focus stays, not through every card).
     */
    private fun pictureFocused(url: String?) {
        val a = ThemeArt.artOf(th, url) ?: return
        pendingArt = a
        layer.removeCallbacks(showArt)
        if (a != art) layer.postDelayed(showArt, if (art == null) 0L else ART_REST_MS)
    }

    private var pendingArt: String? = null
    private val showArt = Runnable {
        val a = pendingArt ?: return@Runnable
        if (a == art) return@Runnable
        art = a
        if (root.isShown && act.current?.key == key) act.refreshBackground()
    }

    /**
     * The cards side by side; with more than [MAX_SHARED] the row scrolls sideways so the focused card is whole on
     * screen (180 ms, its own scroll offset; nothing is laid out again).
     */
    private inner class Row : FixedLayer(act) {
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
            val i = cards.indexOfFirst { it === child }
            if (i < 0 || count <= MAX_SHARED) return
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

    override fun defaultFocus(): View? = cards.firstOrNull()?.face

    /** Back from a card's control returns to its card first (then the activity deselects). */
    override fun onBack(): Boolean {
        val f = act.root.findFocus() ?: return false
        val card = cards.firstOrNull { f === it.heading } ?: return false
        card.face.requestFocus()
        return true
    }

    override fun onShow() {
        onHour(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
        build()
        poller.onShow()
    }

    override fun onHide() = poller.onHide()

    private companion object {
        /** Cards that share the content width; more scroll sideways. */
        const val MAX_SHARED = 5
        /** Room left of the first card (its rim). */
        const val ROW_ROOM = 24f
        /** The mockup: cards 560 tall from 330, 28 apart. */
        const val CARD_TOP = 344f
        const val CARD_H = 590f
        const val GAP = 28f
        /** The focus rests this long on a card before the colour field follows (Ansehen's hero: 350 ms). */
        const val ART_REST_MS = 250L
    }
}
