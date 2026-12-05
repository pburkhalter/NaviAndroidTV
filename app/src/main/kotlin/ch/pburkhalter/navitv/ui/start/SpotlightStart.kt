package ch.pburkhalter.navitv.ui.start

import android.animation.ValueAnimator
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.LiveTvRepo
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.AppRef
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.player.Player
import ch.pburkhalter.navitv.summary.AppsSummary
import ch.pburkhalter.navitv.summary.ArtShape
import ch.pburkhalter.navitv.summary.DestinationSummary
import ch.pburkhalter.navitv.summary.HomeSummary
import ch.pburkhalter.navitv.summary.SpotlightSummaries
import ch.pburkhalter.navitv.summary.SummaryAction
import ch.pburkhalter.navitv.summary.SummaryPoller
import ch.pburkhalter.navitv.summary.WatchSummary
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.kit.AppTile
import ch.pburkhalter.navitv.ui.kit.BaselineText
import ch.pburkhalter.navitv.ui.kit.BellTool
import ch.pburkhalter.navitv.ui.kit.DateClock
import ch.pburkhalter.navitv.ui.kit.FButton
import ch.pburkhalter.navitv.ui.kit.FixedLayer
import ch.pburkhalter.navitv.ui.kit.HeaderTool
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.pages.HomeEntry
import ch.pburkhalter.navitv.ui.pages.homeIcon
import kotlin.math.roundToInt

/**
 * Full-screen Start, the same in every design ([StartStyles]). The header changes destinations, the content keys move
 * between direct actions.
 */
internal class SpotlightStart(act: PageActivity, skin: Theme) : Screen(act) {
    override val key = Nav.START
    override val fullscreen = true
    private val theme = Theme.spotlight(act, (skin.canvasW * skin.scale).roundToInt())
    override val root = FixedLayer(act)
    private val config = Config.get(act)
    private val margin = px(96f)
    private val canvasWidth = theme.canvasW * theme.scale
    private val images = List(2) { Wallpaper(act, theme) }
    private val captions = List(2) { Caption(act, theme) }
    private val action = FButton(act, theme, "", R.drawable.ic_play_fill)
    /**
     * Beside the action: „Programm“ on Live-TV's slide (Ansehen's guide), „Alle Apps ›“ on the Apps slide (b5), Zuhause's
     * second favourite ([extraAction]).
     */
    private val extra = FButton(act, theme, "", 0)
    /** The summary's control [extra] runs (Zuhause's second favourite); null: its fixed way ([bindExtra]). */
    private var extraAction: SummaryAction? = null
    /** The Apps slide's small banners (b5: „Ebenfalls zuletzt“), their bottom on the action's, the last on the margin. */
    private val minis = List(AppsSummary.MINIS) { AppTile(act, theme) }
    private val minisLabel = BaselineText(act, textPaint(px(20f), theme.muted, 400, android.graphics.Paint.Align.RIGHT))
    private var miniActions: List<SummaryAction?> = emptyList()
    private val clock = DateClock(act, theme)
    private val dots = Dots(act, theme)
    private val nav = linkedMapOf<String, MenuItem>()
    private val summaries = mutableMapOf<String, DestinationSummary>()
    /** The bell (owner 2026-12-04: first of the tools, on this header too); its list is the design's ([DesignKit.notifications]). */
    private val bell = BellTool(act, theme)
    private val tools = listOf(
        bell,
        HeaderTool(act, theme, HeaderTool.SEARCH, t("topbar.search")),
        HeaderTool(act, theme, HeaderTool.SETTINGS, t("settings.title")),
        HeaderTool(act, theme, HeaderTool.PROFILE, t("profile")),
    )
    private val poller = SummaryPoller(act, { SpotlightSummaries.source(act, it) }) { key, summary ->
        if (summary == null) summaries.remove(key) else summaries[key] = summary
        if (visible) update()
    }
    private var enabledKeys: List<String>? = null
    private var mediaAccount = ""
    private var demo = config.demo
    private var slides = emptyList<String>()
    private var selected: String? = null
    private var menuArea: String? = null
    private var displayed: DestinationSummary? = null
    private var displayedKey: String? = null
    private var front = 0
    private var animator: ValueAnimator? = null
    private var visible = false
    private var initialSelection = true

    /** The thin line between the tools and the clock (the pages' header's). */
    private val divider = View(act).apply {
        translationZ = 3f
        setBackgroundColor((theme.muted and 0xFFFFFF) or 0x80000000.toInt())
    }

    /**
     * The divider and the tools for a clock text [w] wide, as the pages' header places them ([HeaderTool]'s geometry):
     * the same room on both sides of the divider, the tools [HeaderTool.TOOL_PITCH] apart.
     */
    private fun placeTools(w: Float) {
        val dividerX = canvasWidth - margin - w - px(HeaderTool.DIVIDER_GAP)
        (divider.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
            if (lp.leftMargin != dividerX.toInt()) { lp.leftMargin = dividerX.toInt(); divider.layoutParams = lp }
        }
        val r = px(HeaderTool.TOOL_R)
        val lastCentre = dividerX - px(HeaderTool.DIVIDER_GAP) - r
        tools.forEachIndexed { index, tool ->
            root.move(tool, lastCentre - (tools.size - 1 - index) * px(HeaderTool.TOOL_PITCH) - r, px(HeaderTool.TOOL_Y) - r)
        }
    }

    private val clockTick = object : Runnable {
        override fun run() {
            clock.update()
            root.postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L)
        }
    }

    init {
        for (image in images) root.addView(image, -1, -1)
        for (caption in captions) {
            caption.translationZ = 2f
            root.addView(caption, -1, -1)
        }
        action.translationZ = 3f
        dots.translationZ = 3f
        clock.translationZ = 3f
        tools.forEach { it.translationZ = 3f }
        images[1].alpha = 0f
        captions[1].alpha = 0f
        val actionParams = FrameLayout.LayoutParams(0, (px(66f) + 2 * action.pad).roundToInt(), Gravity.BOTTOM or Gravity.LEFT)
        actionParams.leftMargin = (margin - action.pad).roundToInt()
        actionParams.bottomMargin = (px(164f) - action.pad).roundToInt()
        root.addView(action, actionParams)
        action.onClick = ::perform
        val row = listOf<View>(action, extra) + minis
        row.forEachIndexed { i, v ->
            keys(v) { code ->
                when (code) {
                    KeyEvent.KEYCODE_DPAD_UP -> focusMenu()
                    KeyEvent.KEYCODE_DPAD_LEFT -> { row.subList(0, i).lastOrNull { it.visibility == View.VISIBLE }?.requestFocus() ?: move(-1); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { row.drop(i + 1).firstOrNull { it.visibility == View.VISIBLE }?.requestFocus() ?: move(1); true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> true
                    else -> false
                }
            }
        }
        extra.translationZ = 3f
        extra.visibility = View.GONE
        val extraParams = FrameLayout.LayoutParams(0, (px(66f) + 2 * extra.pad).roundToInt(), Gravity.BOTTOM or Gravity.LEFT)
        extraParams.bottomMargin = actionParams.bottomMargin
        root.addView(extra, extraParams)
        extra.onClick = {
            val a = extraAction
            if (a != null) { if (animator?.isRunning != true) runAction(a.id, extra) }
            else act.navigate(if (displayedKey == Nav.APPS) Nav.APPS else "live")
        }
        // b5, aligned (owner 2026-12-04: „achte auf Symmetrien“): the banners' bottom on the action's bottom, equal gaps,
        // the last one's right edge on the page margin; their label right-aligned above them.
        val miniW = px(MINI_W)
        val miniH = px(MINI_H)
        val miniBottom = px(1080f) - px(164f)
        minis.forEachIndexed { i, m ->
            m.translationZ = 3f
            m.visibility = View.GONE
            m.radius = px(12f)
            root.item(m, canvasWidth - margin - (minis.size - i) * miniW - (minis.size - 1 - i) * px(MINI_GAP), miniBottom - miniH, miniW, miniH)
            m.onClick = { miniActions.getOrNull(i)?.let { a -> act.launch(AppRef(a.id.removePrefix(AppsSummary.OPEN)), m) } }
        }
        minisLabel.translationZ = 3f
        minisLabel.text = t("apps.also")
        minisLabel.visibility = View.GONE
        root.put(minisLabel, canvasWidth - margin - px(600f), miniBottom - miniH - px(18f) - minisLabel.ascent, px(600f), minisLabel.boxHeight.toFloat())

        val dotParams = FrameLayout.LayoutParams(-1, px(26f).roundToInt(), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        dotParams.bottomMargin = px(56f).roundToInt()
        root.addView(dots, dotParams)
        var x = margin
        for (key in AREAS) {
            val item = MenuItem(act, theme, Nav.get(key)?.title?.invoke().orEmpty())
            item.translationZ = 3f
            val w = item.wantedWidth()
            root.item(item, x - px(12f), px(45f), w, px(52f))
            nav[key] = item
            item.onClick = { act.navigate(key) }
            item.onFocusChangeListener = View.OnFocusChangeListener { _, gained ->
                if (gained) {
                    menuArea = key
                    if (key != areaOf(displayedKey)) showSlide(scrollKey(key), direction = 0)
                }
            }
            keys(item) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && returnToContent() }
            x += w + px(12f)
        }

        // The pages' header geometry ([HeaderTool]: tools, divider, clock), so the tools stand as on every page.
        val clockWidth = clock.wantedWidth()
        root.put(clock, canvasWidth - margin - clockWidth, px(HeaderTool.CLOCK_TOP), clockWidth, px(HeaderTool.CLOCK_H))
        root.put(divider, 0f, px(HeaderTool.DIVIDER_TOP), px(HeaderTool.DIVIDER_W), px(HeaderTool.DIVIDER_H))
        val r = px(HeaderTool.TOOL_R)
        tools.forEach { tool ->
            root.item(tool, 0f, px(HeaderTool.TOOL_Y) - r, 2 * r, 2 * r)
            keys(tool) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && returnToContent() }
        }
        placeTools(clockWidth)
        // The date's width changes once a day: the divider and the tools follow it, as on the pages' header.
        clock.onWidth = { placeTools(it) }
        tools[1].onClick = { act.open("search") }
        tools[2].onClick = { act.navigate("settings") }
        tools[3].onClick = { if (MediaRepo.ready(act)) act.open("profile") else act.kit.openServices(act) }

        poller.onAnswer = { if (visible) update() }
        config.onChange(act) { if (visible) configure() }
        showSlide(null, 0)
    }

    override fun onOpen() {
        initialSelection = true
        menuArea = null
    }

    override fun onShow() {
        visible = true
        // The design's bell behaviour exists once the activity decorated its window (after this page was built).
        act.kit.notifications?.addBell(bell)
        configure()
        poller.onShow()
        clockTick.run()
        // A normal entry starts on the content; Back can restore an already visible menu focus.
        if (!root.hasFocus()) action.requestFocus()
    }

    override fun onHide() {
        visible = false
        poller.onHide()
        root.removeCallbacks(clockTick)
        animator?.end()
    }

    override fun defaultFocus(): View = action

    override fun onBack(): Boolean = if (action.isFocused) focusMenu() else returnToContent()

    override fun dropPictures() {
        if (visible) return
        images.forEach { it.clear() }
        displayed = null
    }

    private fun configure() {
        nav.forEach { (key, item) ->
            val available = Nav.get(key)?.let { Nav.available(it, config) } == true
            item.visibility = if (available) View.VISIBLE else View.GONE
        }
        val allowed = KEYS.filter { key -> Nav.get(key)?.let { Nav.available(it, config) } == true }
        val account = MediaRepo.account(act)
        val changedSource = account != mediaAccount || demo != config.demo
        if (allowed != enabledKeys || changedSource) {
            enabledKeys = allowed
            mediaAccount = account
            demo = config.demo
            if (changedSource) {
                summaries.clear()
                initialSelection = true
            } else summaries.keys.retainAll(allowed.toSet())
            poller.setKeys(allowed)
        }
        update()
    }

    private fun update() {
        val first = WATCH_KEYS.mapNotNull { key -> summaries[key]?.let { key to it } }
            .filter { (_, summary) -> summary.resumeRank != Int.MAX_VALUE }
            .minByOrNull { (_, summary) -> summary.resumeRank }?.first
        val available = KEYS.filter { summaries[it] != null }
        slides = if (first == null) available else listOf(first) + available.filter { it != first }
        if (initialSelection && (summaries[first]?.resumeRank == 0 || poller.answered)) {
            selected = slides.firstOrNull()
            initialSelection = false
        } else if (selected !in slides) {
            selected = slides.firstOrNull()
        }
        val menu = menuArea
        val key = if (menu == null) selected
            else if (displayedKey in slides && areaOf(displayedKey) == menu) displayedKey
            else scrollKey(menu)
        showSlide(key, direction = 0)
    }

    private fun scrollKey(area: String): String = slides.firstOrNull { areaOf(it) == area } ?: area

    private fun areaOf(key: String?): String = if (key in WATCH_KEYS || key == null) Nav.WATCH else key.orEmpty()

    private fun move(step: Int) {
        if (slides.isEmpty()) return
        // The other slide's buttons differ: the focus goes back to its action.
        if (!action.isFocused) action.requestFocus()
        initialSelection = false
        val at = slides.indexOf(selected).coerceAtLeast(0)
        val next = (at + step).coerceIn(slides.indices)
        if (next == at) return
        selected = slides[next]
        showSlide(selected, direction = step)
    }

    private fun focusMenu(): Boolean {
        val item = nav[areaOf(displayedKey)]?.takeIf { it.visibility == View.VISIBLE }
            ?: nav.values.firstOrNull { it.visibility == View.VISIBLE }
            ?: tools.first()
        // Keep this particular film, episode or channel when the current area first gains focus.
        item.requestFocus()
        return true
    }

    private fun returnToContent(): Boolean {
        displayedKey?.takeIf { it in slides }?.let { selected = it }
        menuArea = null
        action.requestFocus()
        return true
    }

    private fun showSlide(key: String?, direction: Int) {
        val area = areaOf(key)
        val summary = summaries[key] ?: fallback(area)
        nav.forEach { (k, item) -> item.currentArea = k == area }
        dots.show(slides.size, slides.indexOf(key))
        if (displayedKey == key && displayed == summary) return
        val previous = displayed
        val changedSlide = key != displayedKey
        displayed = summary
        displayedKey = key

        animator?.end()
        if (!changedSlide && previous?.image == summary.image) {
            captions[front].bind(summary)
            bindButton(summary)
            return
        }

        val animate = previous != null && changedSlide && visible && ValueAnimator.areAnimatorsEnabled()
        if (!animate) {
            images[front].bind(summary)
            captions[front].bind(summary)
            bindButton(summary)
            return
        }

        val from = front
        val to = 1 - front
        images[to].bind(summary)
        captions[to].bind(summary)
        images[to].translationZ = 1f
        // Its picture, shade and cover are drawn once into a layer the fade then only blends (not every frame anew).
        images[to].setLayerType(View.LAYER_TYPE_HARDWARE, null)
        front = to
        val shift = px(22f) * direction
        var actionChanged = false
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            interpolator = LinearInterpolator()
            duration = 260L
            addUpdateListener {
                val p = it.animatedValue as Float
                val blend = p * p * (3f - 2f * p)
                images[to].alpha = blend
                captions[from].alpha = (1f - 2f * p).coerceAtLeast(0f)
                captions[to].alpha = ((p - .44f) / .56f).coerceIn(0f, 1f)
                captions[from].translationX = -shift * blend
                captions[to].translationX = shift * (1f - blend)
                if (p >= .5f && !actionChanged) {
                    bindButton(summary)
                    actionChanged = true
                }
                val caption = captions[if (actionChanged) to else from]
                action.alpha = caption.alpha
                action.translationX = caption.translationX
                extra.alpha = caption.alpha
                extra.translationX = caption.translationX
                for (m in minis) m.alpha = caption.alpha
                minisLabel.alpha = caption.alpha
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    images[from].alpha = 0f
                    images[to].translationZ = 0f
                    images[to].setLayerType(View.LAYER_TYPE_NONE, null)
                    captions[from].alpha = 0f
                    captions[to].alpha = 1f
                    captions[to].translationX = 0f
                    action.alpha = 1f
                    action.translationX = 0f
                    extra.alpha = 1f
                    extra.translationX = 0f
                    for (m in minis) m.alpha = 1f
                    minisLabel.alpha = 1f
                    animator = null
                }
            })
            start()
        }
    }

    private fun bindButton(summary: DestinationSummary) {
        val primary = primary(summary)
        action.label = primary?.label ?: summary.title
        action.icon = when {
            primary?.icon == "pause" -> R.drawable.ic_pause
            primary?.icon == "open" -> R.drawable.ic_arrow_forward
            primary?.icon?.startsWith(HomeSummary.KIND) == true -> homeIcon(HomeSummary.kindOf(primary.icon))
            displayedKey == "play" -> R.drawable.ic_input
            else -> R.drawable.ic_play_fill
        }
        // A favourite that is on: its sign in the accent.
        action.on = primary?.active == true
        val aw = action.wantedWidth(px(66f))
        action.layoutParams = action.layoutParams.apply { width = aw.roundToInt() }
        bindExtra(summary, aw)
    }

    /** „Programm“ (Live-TV), „Alle Apps ›“ (Apps) or the second favourite (Zuhause) beside the action, the Apps slide's small banners. */
    private fun bindExtra(summary: DestinationSummary, actionWidth: Float) {
        val key = displayedKey
        val second = if (key == "home") summary.actions.getOrNull(1) else null
        extraAction = second
        val label = when {
            second != null -> favoriteLabel(second)
            key == "live" && summary.actions.firstOrNull()?.id?.startsWith(SpotlightSummaries.CHANNEL) == true -> t("apps.guide")
            key == Nav.APPS && summaries[key] != null -> t("apps.all")
            else -> ""
        }
        if (label.isEmpty()) {
            if (extra.isFocused) action.requestFocus()
            extra.visibility = View.GONE
        } else {
            extra.label = label
            extra.icon = when {
                second != null -> homeIcon(HomeSummary.kindOf(second.icon))
                key == "live" -> R.drawable.ic_list
                else -> 0
            }
            extra.on = second?.active == true
            extra.visibility = View.VISIBLE
            (extra.layoutParams as FrameLayout.LayoutParams).let { lp ->
                lp.leftMargin = (margin - action.pad + actionWidth - 2 * action.pad + px(16f)).roundToInt()
                lp.width = extra.wantedWidth(px(66f)).roundToInt()
                extra.layoutParams = lp
            }
        }
        val tiles = if (key == Nav.APPS) summary.actions.filter { it.tile }.take(minis.size) else emptyList()
        // Right-aligned: with fewer than three, the first slots stay empty (the last banner on the margin).
        miniActions = List(minis.size - tiles.size) { null } + tiles
        minis.forEachIndexed { i, m ->
            val a = miniActions[i]
            if (a == null) {
                if (m.isFocused) action.requestFocus()
                m.visibility = View.GONE
            } else {
                m.entry = ch.pburkhalter.navitv.data.AppEntry(AppRef(a.id.removePrefix(AppsSummary.OPEN)), a.label)
                m.visibility = View.VISIBLE
            }
        }
        minisLabel.visibility = if (minis.any { it.visibility == View.VISIBLE }) View.VISIBLE else View.GONE
    }

    private fun primary(summary: DestinationSummary): SummaryAction? {
        if (summary.imageShape != ArtShape.ALBUM) {
            val first = summary.actions.firstOrNull() ?: return null
            return when (displayedKey) {
                "play" -> first.copy(label = t("start.fullscreen.console_open"))
                "home" -> first.copy(label = favoriteLabel(first))
                else -> first
            }
        }
        val toggle = summary.actions.firstOrNull { it.id == MusicControl.TOGGLE.id } ?: return null
        return toggle.copy(label = t(if (toggle.icon == "pause") "start.fullscreen.pause" else "start.fullscreen.music"))
    }

    /** Zuhause's favourite as a button: its name and live value („Licht Wohnzimmer · 75 %“), a scene by its name. */
    private fun favoriteLabel(a: SummaryAction): String = if (a.state.isEmpty()) a.label else "${a.label} · ${a.state}"

    private fun perform() {
        if (animator?.isRunning == true) return
        val summary = displayed ?: return
        runAction(primary(summary)?.id ?: return, action)
    }

    /** A control of the shown slide ([from]: the button, where a launch's animation starts). */
    private fun runAction(id: String, from: View) {
        val key = displayedKey
        when {
            id.startsWith(WatchSummary.RESUME) -> act.playMedia(id.removePrefix(WatchSummary.RESUME), from, Player.RESUME)
            id.startsWith(WatchSummary.DETAILS) -> { act.navigate(key ?: Nav.WATCH); act.current?.showItem(id.removePrefix(WatchSummary.DETAILS)) }
            SpotlightSummaries.startsAtBeginning(id) -> act.playMedia(SpotlightSummaries.startingItem(id), from, 0L)
            id.startsWith(AppsSummary.OPEN) -> act.launch(AppRef(id.removePrefix(AppsSummary.OPEN)), from)
            id.startsWith(SpotlightSummaries.CHANNEL) -> {
                val channel = LiveTvRepo.channels().firstOrNull { it.id == id.removePrefix(SpotlightSummaries.CHANNEL) }
                if (channel == null) act.navigate("live") else act.playChannel(channel, from)
            }
            // Zuhause's favourite: its control page over Zuhause's first view (Back: Zuhause), as from the live card.
            id.startsWith(HomeSummary.OPEN) -> { act.navigate("home"); (act.current as? HomeEntry)?.openFavorite(id.removePrefix(HomeSummary.OPEN)) }
            id == HomeSummary.PICK -> { act.navigate("home"); (act.current as? HomeEntry)?.openFavorites() }
            id in AREAS -> act.navigate(id)
            key != null -> poller.perform(key, id) { message -> act.say(message, 5) }
        }
    }

    private fun fallback(area: String): DestinationSummary {
        val d = Nav.get(area)
        val title = d?.title?.invoke().orEmpty()
        val asset = when (area) {
            "music" -> "lake"
            "play" -> "console"
            "home" -> "living-room"
            else -> "landscape"
        }
        return DestinationSummary("", title, image = Images.ASSET + "designs/clear/$asset.jpg",
            actions = listOf(SummaryAction(area, title, "chevron_right")))
    }

    private fun px(value: Float) = theme.px(value)

    private companion object {
        val WATCH_KEYS = listOf("movies", "series", "live")
        /** The slides in order; Zuhause last (owner 2026-12-05: Right on the Apps slide goes on to it). */
        val KEYS = WATCH_KEYS + listOf("music", "play", Nav.APPS, "home")
        val AREAS = listOf(Nav.WATCH, "music", "play", Nav.APPS, "home")
        /** b5: the Apps slide's banners 224 × 126, 22 apart. */
        const val MINI_W = 224f
        const val MINI_H = 126f
        const val MINI_GAP = 22f
    }
}
