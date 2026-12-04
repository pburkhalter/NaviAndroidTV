package ch.pburkhalter.navitv.ui.pages

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import ch.pburkhalter.navitv.R
import ch.pburkhalter.navitv.content.LiveTvRepo
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.MusicControl
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.host.Screen
import ch.pburkhalter.navitv.nav.Nav
import ch.pburkhalter.navitv.player.Player
import ch.pburkhalter.navitv.summary.ArtShape
import ch.pburkhalter.navitv.summary.DestinationSummary
import ch.pburkhalter.navitv.summary.SpotlightSummaries
import ch.pburkhalter.navitv.summary.SummaryAction
import ch.pburkhalter.navitv.summary.SummaryPoller
import ch.pburkhalter.navitv.summary.WatchSummary
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.focus.FButton
import ch.pburkhalter.navitv.ui.focus.FocusHeader
import kotlin.math.roundToInt

/** Full-screen Start. The header changes destinations, the content keys move between direct actions. */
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
    private val clock = FocusHeader.Clock(act, theme)
    private val dots = Dots(act, theme)
    private val nav = linkedMapOf<String, MenuItem>()
    private val summaries = mutableMapOf<String, DestinationSummary>()
    private val tools = listOf(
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
        keys(action) { code ->
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> focusMenu()
                KeyEvent.KEYCODE_DPAD_LEFT -> { move(-1); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { move(1); true }
                KeyEvent.KEYCODE_DPAD_DOWN -> true
                else -> false
            }
        }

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

        val clockWidth = clock.wantedWidth()
        root.put(clock, canvasWidth - margin - clockWidth, px(43f), clockWidth, px(65f))
        val dividerX = canvasWidth - margin - clockWidth - px(22f)
        val divider = View(act).apply {
            translationZ = 3f
            setBackgroundColor(0x55FFFFFF)
        }
        root.put(divider, dividerX, px(47f), px(1f), px(45f))
        tools.forEachIndexed { index, tool ->
            root.item(tool, dividerX - px(65f + (2 - index) * 65f), px(48f), px(46f), px(46f))
            keys(tool) { code -> code == KeyEvent.KEYCODE_DPAD_DOWN && returnToContent() }
        }
        tools[0].onClick = { act.open("search") }
        tools[1].onClick = { act.navigate("settings") }
        tools[2].onClick = { if (MediaRepo.ready(act)) act.open("profile") else act.kit.openServices(act) }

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
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    images[from].alpha = 0f
                    images[to].translationZ = 0f
                    captions[from].alpha = 0f
                    captions[to].alpha = 1f
                    captions[to].translationX = 0f
                    action.alpha = 1f
                    action.translationX = 0f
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
            displayedKey == "play" -> R.drawable.ic_input
            else -> R.drawable.ic_play_fill
        }
        action.layoutParams = action.layoutParams.apply { width = action.wantedWidth(px(66f)).roundToInt() }
    }

    private fun primary(summary: DestinationSummary): SummaryAction? {
        if (summary.imageShape != ArtShape.SQUARE) {
            val first = summary.actions.firstOrNull() ?: return null
            return if (displayedKey == "play") first.copy(label = t("start.fullscreen.console_open")) else first
        }
        val toggle = summary.actions.firstOrNull { it.id == MusicControl.TOGGLE.id } ?: return null
        return toggle.copy(label = t(if (toggle.icon == "pause") "start.fullscreen.pause" else "start.fullscreen.music"))
    }

    private fun perform() {
        if (animator?.isRunning == true) return
        val key = displayedKey
        val summary = displayed ?: return
        val id = primary(summary)?.id ?: return
        when {
            id.startsWith(WatchSummary.RESUME) -> act.playMedia(id.removePrefix(WatchSummary.RESUME), action, Player.RESUME)
            id.startsWith(WatchSummary.DETAILS) -> { act.navigate(key ?: Nav.WATCH); act.current?.showItem(id.removePrefix(WatchSummary.DETAILS)) }
            SpotlightSummaries.startsAtBeginning(id) -> act.playMedia(SpotlightSummaries.startingItem(id), action, 0L)
            id.startsWith(SpotlightSummaries.CHANNEL) -> {
                val channel = LiveTvRepo.channels().firstOrNull { it.id == id.removePrefix(SpotlightSummaries.CHANNEL) }
                if (channel == null) act.navigate("live") else act.playChannel(channel, action)
            }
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
        val KEYS = WATCH_KEYS + listOf("music", "play")
        val AREAS = listOf(Nav.WATCH, "music", "play", "home")
    }
}

@SuppressLint("ViewConstructor")
private class MenuItem(act: PageActivity, th: Theme, label: String) : FocusItem(act, th) {
    private val text = textPaint(th.px(27f), th.ink, 500)
    private val light = th.ink
    private val line = fillPaint(light)
    private val thickness = th.px(2f)
    private val inset = th.px(12f)
    var currentArea = false
        set(value) { if (field != value) { field = value; invalidate() } }

    init {
        contentDescription = label
    }

    fun wantedWidth(): Float = text.measureText(contentDescription.toString()) + 2 * inset

    override fun drawOver(canvas: Canvas, r: RectF, focused: Boolean) {}

    override fun onDraw(canvas: Canvas) {
        if (isFocused) canvas.drawRoundRect(box, box.height() / 2f, box.height() / 2f, line)
        text.color = if (isFocused) FocusHeader.FOCUS_INK else light
        canvas.drawText(contentDescription.toString(), box.left + inset,
            box.centerY() - (text.ascent() + text.descent()) / 2f, text)
        if (currentArea && !isFocused) {
            canvas.drawRect(box.left + inset, box.bottom - thickness, box.right - inset, box.bottom, line)
        }
    }
}

@SuppressLint("ViewConstructor")
private class Dots(act: PageActivity, private val theme: Theme) : View(act) {
    private val bright = fillPaint(0xFFF6F8FA.toInt())
    private val dim = fillPaint(0x80C0C9D1.toInt())
    private var total = 0
    private var active = -1

    fun show(count: Int, selected: Int) {
        if (total == count && active == selected) return
        total = count
        active = selected
        contentDescription = if (selected >= 0) t("start.fullscreen.pages", selected + 1, count) else null
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (total < 2) return
        val pitch = theme.px(21f)
        val x = (width - (total - 1) * pitch) / 2f
        for (i in 0 until total) canvas.drawCircle(x + i * pitch, height / 2f, theme.px(4.5f), if (i == active) bright else dim)
    }
}

@SuppressLint("ViewConstructor")
private class Caption(act: PageActivity, private val theme: Theme) : View(act) {
    private val kind = textPaint(theme.px(25f), 0xFFDCE2EA.toInt(), 500)
    private val title = textPaint(theme.px(116f), 0xFFF6F8FA.toInt(), 700)
    private val detail = textPaint(theme.px(29f), 0xFFD5DCE6.toInt())
    private val fitted = Fitted(title)
    private val detailFit = Fitted(detail)
    private val progress = fillPaint(0x55FFFFFF)
    private val position = fillPaint(0xFFF6F8FA.toInt())
    private val live = fillPaint(0xFFFFC181.toInt())
    private var summary: DestinationSummary? = null

    fun bind(summary: DestinationSummary) {
        this.summary = summary
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val item = summary ?: return
        val x = theme.px(96f)
        val bar = item.progress in 0f..1f && item.imageShape != ArtShape.SQUARE
        var base = height - theme.px(257f)
        if (bar) {
            val y = base - theme.px(5f)
            val w = theme.px(360f)
            canvas.drawRoundRect(x, y, x + w, y + theme.px(4f), theme.px(2f), theme.px(2f), progress)
            canvas.drawRoundRect(x, y, x + w * item.progress, y + theme.px(4f), theme.px(2f), theme.px(2f), position)
            base -= theme.px(34f)
        }
        val maxWidth = minOf(width - 2 * x, theme.px(1060f))
        canvas.drawText(detailFit.of(item.detail, maxWidth), x, base, detail)
        val titleY = base - theme.px(if (item.detail.isBlank()) 28f else 64f)
        canvas.drawText(fitted.of(item.title, maxWidth), x, titleY, title)
        val kindY = titleY - theme.px(119f)
        val isLive = item.actions.firstOrNull()?.id?.startsWith(SpotlightSummaries.CHANNEL) == true
        if (isLive) canvas.drawCircle(x + theme.px(5f), kindY - theme.px(8f), theme.px(5f), live)
        canvas.drawText(item.status, x + if (isLive) theme.px(21f) else 0f, kindY, kind)
    }
}

@SuppressLint("ViewConstructor")
private class Wallpaper(act: PageActivity, private val theme: Theme) : FrameLayout(act) {
    private val backdrop = ImageView(act).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val square = ImageView(act).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        translationY = -theme.px(40f)
        clipToOutline = true
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(0xFF171D28.toInt())
            cornerRadius = theme.px(12f)
        }
    }
    private val shade = Shade(act)
    private var wallRequest: Images.Request? = null
    private var coverRequest: Images.Request? = null
    private var imageKey: Pair<String?, ArtShape>? = null

    init {
        setBackgroundColor(0xFF0B0D12.toInt())
        addView(backdrop, -1, -1)
        addView(shade, -1, -1)
        val size = theme.px(500f).roundToInt()
        addView(square, LayoutParams(size, size, Gravity.RIGHT or Gravity.CENTER_VERTICAL).apply {
            rightMargin = theme.px(174f).roundToInt()
        })
        square.visibility = GONE
    }

    fun clear() {
        wallRequest?.cancel()
        coverRequest?.cancel()
        imageKey = null
        backdrop.setImageDrawable(null)
        square.setImageDrawable(null)
    }

    fun bind(summary: DestinationSummary) {
        val next = summary.image to summary.imageShape
        if (next == imageKey) return
        clear()
        imageKey = next
        val album = summary.imageShape == ArtShape.SQUARE
        shade.album = album
        square.visibility = if (album && summary.image != null) VISIBLE else GONE
        backdrop.setRenderEffect(if (album) RenderEffect.createBlurEffect(theme.px(58f), theme.px(58f), Shader.TileMode.CLAMP) else null)
        val url = summary.image ?: return
        val w = if (album) 230 else theme.px(1920f).roundToInt().coerceAtMost(1920)
        val h = w * 9 / 16
        wallRequest = Images.load(url, w, h, alignX = if (album) .5f else summary.imageAlignX) { image ->
            if (imageKey == next) backdrop.setImageBitmap(image)
        }
        if (album) {
            val size = theme.px(500f).roundToInt().coerceAtMost(640)
            coverRequest = Images.load(url, size, size) { image ->
                if (imageKey == next) square.setImageBitmap(image)
            }
        }
    }

    private class Shade(act: PageActivity) : View(act) {
        private val top = Paint()
        private val bottom = Paint()
        private val left = Paint()
        var album = false
            set(value) { if (value != field) { field = value; prepare(); invalidate() } }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = prepare()

        private fun prepare() {
            if (width == 0 || height == 0) return
            top.shader = LinearGradient(0f, 0f, 0f, height * .34f, 0xCC090D13.toInt(), 0x00090D13, Shader.TileMode.CLAMP)
            bottom.shader = LinearGradient(0f, height.toFloat(), 0f, height * .40f, 0xF7080B10.toInt(), 0x00080B10, Shader.TileMode.CLAMP)
            left.shader = LinearGradient(0f, 0f, width * .80f, 0f,
                if (album) 0xEE090D17.toInt() else 0xD9080B11.toInt(), 0x00090D17, Shader.TileMode.CLAMP)
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), top)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bottom)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), left)
        }
    }
}
