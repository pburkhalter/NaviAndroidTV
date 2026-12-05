package ch.pburkhalter.navitv.ui.focus

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.View
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.Console
import ch.pburkhalter.navitv.content.GamesRepo
import ch.pburkhalter.navitv.core.PlayedTitle
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.pages.GameCard
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.RecyclingRow
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.stack.StackScreen
import ch.pburkhalter.navitv.ui.pages.StatusBlock
import ch.pburkhalter.navitv.ui.pages.openSettings
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.pages.startConsole
import ch.pburkhalter.navitv.ui.pages.stateLine
import ch.pburkhalter.navitv.ui.kit.textPaint

/** Fokus's Spielen (docs/designs.md → Fokus → Spielen). */
internal fun focusPlay(act: PageActivity, th: Theme): Screen? = FocusPlayScreen(act, th)

/**
 * Spielen in Fokus puts the selected console and its switch action above its recent games.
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

@SuppressLint("ViewConstructor")
class FocusConsolesPage(host: StackHost) : StackPage(host) {
    private val heroWidth = contentW * .485f
    private val heroHeight = px(458f)
    private val infoX = m + heroWidth + px(58f)
    private val infoWidth = right - infoX
    private val picture = MediaCard(context, th, MediaCard.PICTURE).apply {
        isFocusable = false
        radius = px(12f)
    }
    private val state = text(textPaint(px(24f), th.muted), infoX, px(305f), infoWidth)
    private val title = text(textPaint(px(78f), th.ink, 700), infoX, px(407f), infoWidth)
    private val primary = FButton(context, th, t("focus.play.switch"), R.drawable.ic_input)
    private val sources = FButton(context, th, t("play.sources") + "  ›", centred = true)
    private val other = FButton(context, th, t("focus.play.other"), centred = true, flat = true)
    private val rowTitle = text(textPaint(px(26f), th.ink, 500), m, px(747f), contentW)
    private val cardW = (contentW - 5 * px(32f)) / 6
    private val cardH = cardW * 9 / 16
    private val row: RecyclingRow<GameCard>
    private val status = StatusBlock(this, th)
    private var all = emptyList<Console>()
    private var focusIndex = 0
    private var games = emptyList<PlayedTitle>()
    private var pictureUrl: String? = null

    init {
        item(picture, m, px(200f), heroWidth, heroHeight)
        val h = px(62f)
        item(primary, infoX, px(443f), primary.wantedWidth(h), h)
        item(sources, infoX + primary.wantedWidth(h) + px(12f), px(443f), sources.wantedWidth(h), h)
        item(other, infoX, px(521f), infoWidth.coerceAtMost(px(490f)), px(52f))
        primary.onClick = ::startCurrent
        sources.onClick = {
            host.push(host.page(FocusSourcesPage::class.java) { FocusSourcesPage(host) }.also { p ->
                GamesRepo.consoles(act) { p.bind(it) }
            })
        }
        other.onClick = { step(1) }
        keys(primary) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> step(-1)
                KeyEvent.KEYCODE_DPAD_UP -> FocusHeader.lastPart(act.root)?.requestFocus() == true
                KeyEvent.KEYCODE_DPAD_DOWN -> if (other.isShown) other.requestFocus() else row.focusCurrent()
                else -> false
            }
        }
        keys(sources) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> primary.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> if (other.isShown) other.requestFocus() else row.focusCurrent()
                else -> false
            }
        }
        keys(other) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> step(-1)
                KeyEvent.KEYCODE_DPAD_RIGHT -> step(1)
                KeyEvent.KEYCODE_DPAD_UP -> primary.requestFocus()
                KeyEvent.KEYCODE_DPAD_DOWN -> row.focusCurrent()
                else -> false
            }
        }
        val pad = rimPad(th)
        val cellH = cardH + px(GameCard.CAPTION)
        row = RecyclingRow(context, cardW, cellH, px(32f), {
            GameCard(context, th, cardH).apply {
                onClick = ::startCurrent
                keys(this) { code -> code == KeyEvent.KEYCODE_DPAD_UP && primary.requestFocus() }
            }
        }) { c, i -> c.bind(games.getOrNull(i), i == 0 && all.getOrNull(focusIndex)?.playing != null) }
        put(row, m - pad, px(775f) - pad, contentW + 2 * pad, cellH + 2 * pad)
        addView(status, LayoutParams(-1, -1))
        bind(GamesRepo.current(act))
    }

    override val art: String?
        get() = all.getOrNull(focusIndex)?.let { GamesRepo.artUrl(context, it.id) }?.let { ThemeArt.artOf(th, it) }
            ?: th.pages["play"]

    override fun defaultFocus(): View = if (status.visibility == VISIBLE) status.primary else primary
    override fun headerDown(): View = defaultFocus()

    fun load() = GamesRepo.consoles(act) { bind(it) }

    fun warm(done: () -> Unit) = loadPicture(done)
    override fun reloadPictures() { super.reloadPictures(); loadPicture {} }

    private fun loadPicture(done: () -> Unit) {
        picture.loadPicture(pictureUrl, heroWidth.toInt(), heroHeight.toInt()) {
            picture.image = it
            done()
        }
    }

    private fun bind(list: List<Console>) {
        val keep = all.getOrNull(focusIndex)?.id
        all = list
        val hasConsole = list.isNotEmpty()
        listOf(picture, state, title, primary, sources, rowTitle).forEach { it.visibility = if (hasConsole) VISIBLE else GONE }
        if (!hasConsole) {
            other.visibility = GONE
            row.visibility = GONE
            row.setCount(0, keepFocus = false)
            status.bind(t("play.none.title"), t("status.no_service"), t("play.none"), t("play.none.set_up"),
                { openSettings(act, "sources") }, t("play.none.hide"), { openSettings(act, "general") })
            status.visibility = VISIBLE
            return
        }
        status.visibility = GONE
        focusIndex = list.indexOfFirst { it.id == keep }.coerceAtLeast(0)
        showConsole()
        if (isShown && unchosen()) primary.requestFocus()
    }

    private fun step(by: Int): Boolean {
        if (all.size < 2) return false
        focusIndex = (focusIndex + by + all.size) % all.size
        showConsole()
        return true
    }

    private fun showConsole() {
        val console = all.getOrNull(focusIndex) ?: return
        title.text = console.name
        state.text = stateLine(console)
        other.label = all[(focusIndex + 1) % all.size].name + "  ›"
        other.visibility = if (all.size > 1) VISIBLE else GONE
        // The hero is wider than the card picture (≈ 840 px): the whole 1920 one, decoded at the hero's size.
        val next = GamesRepo.wallUrl(act, console.id) ?: GamesRepo.shotUrl(act, console.id)
        if (pictureUrl != next) {
            pictureUrl = next
            picture.image = null
            loadPicture {}
        }
        val titles = (listOfNotNull(console.playing) + console.recent).distinctBy { it.id }
        val changed = titles.map { it.id } != games.map { it.id }
        games = titles
        row.setCount(games.size, keepFocus = !changed)
        row.rebind()
        row.visibility = if (games.isEmpty()) GONE else VISIBLE
        rowTitle.text = if (games.isNotEmpty()) t("play.recent_on", console.name) else {
            val account = GamesRepo.account(console)
            when {
                account == null -> t("play.no_list_text", console.short)
                !account.ready -> t("play.no_account_text", console.short)
                console.error != null -> console.error.orEmpty()
                else -> t("play.no_games_text", console.short)
            }
        }
        host.artChanged(this)
    }

    private fun startCurrent() {
        all.getOrNull(focusIndex)?.let { startConsole(host, it) }
    }
}
