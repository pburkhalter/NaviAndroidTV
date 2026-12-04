package ch.pburkhalter.navitv.ui.pages

import android.view.View
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.host.OmniContent
import ch.pburkhalter.navitv.host.PageActivity
import ch.pburkhalter.navitv.nav.Routes
import ch.pburkhalter.navitv.player.Player
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.theme.ThemeArt
import ch.pburkhalter.navitv.ui.kit.MediaCard
import ch.pburkhalter.navitv.ui.kit.keys
import ch.pburkhalter.navitv.ui.kit.loadPicture
import ch.pburkhalter.navitv.ui.kit.textPaint
import ch.pburkhalter.navitv.ui.stack.StackHost
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.ui.stack.StackScreen

/** A foreground presentation opened by an explicit request; Back returns to the previous Navi screen. */
internal class OmniScreen(act: PageActivity, th: Theme) : StackScreen(act, th) {
    override val key = Routes.OMNI
    override val oneShot = true
    private val presentation = OmniPage(this)

    init { begin(presentation) }

    fun present(content: OmniContent) {
        popToFirst()
        presentation.bind(content)
        presentation.focusDefault()
        if (content is OmniContent.Audio && content.play) playAndShow(this, content.entry)
    }
}

private class OmniPage(host: StackHost) : StackPage(host) {
    override val fullscreen = true
    override var art: String? = null
        private set

    private val backItem = back()
    private val clock = HeaderClock(context, th)
    private val copyW = contentW * .55f
    private val kind = text(textPaint(th.bodyLarge, th.muted, 600), m, px(375f), copyW)
    private val title = text(textPaint(th.px(88f), th.ink, 700), m, px(490f), copyW, maxLines = 2)
    private val meta = text(textPaint(th.bodyLarge, th.ink), m, 0f, copyW)
    private val summary = text(textPaint(th.bodyLarge, th.ink), m, 0f, copyW, maxLines = 2)
    private val primary = TextButton(context, th, "", primary = true, play = true)
    private val secondary = TextButton(context, th, "", primary = false)
    private val cover = MediaCard(context, th, MediaCard.PICTURE).apply { isFocusable = false }
    private var coverUrl: String? = null
    private val updateClock = object : Runnable {
        override fun run() {
            clock.update()
            postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000L)
        }
    }

    init {
        put(clock, right - px(90f), px(56f), px(90f), px(48f))
        put(cover, right - px(550f), px(265f), px(520f), px(520f))
        item(primary, m, 0f, px(160f), th.buttonHeight)
        item(secondary, m, 0f, px(160f), th.buttonHeight)
        for (button in listOf(primary, secondary)) keys(button) { code ->
            code == android.view.KeyEvent.KEYCODE_DPAD_UP && backItem.requestFocus()
        }
        keys(backItem) { code ->
            code == android.view.KeyEvent.KEYCODE_DPAD_DOWN &&
                (if (primary.visibility == View.VISIBLE) primary else secondary).requestFocus()
        }
        primary.visibility = View.GONE
        secondary.visibility = View.GONE
        cover.visibility = View.GONE
    }

    override fun defaultFocus(): View = if (primary.visibility == View.VISIBLE) primary else secondary.takeIf { it.isShown } ?: backItem
    override fun onShown() {
        removeCallbacks(updateClock)
        updateClock.run()
    }

    override fun onHidden() { removeCallbacks(updateClock) }
    override fun reloadPictures() = loadCover()

    fun bind(content: OmniContent) {
        when (content) {
            is OmniContent.Video -> {
                val item = content.details.item
                val episode = content.episode
                val series = item.kind != MediaKind.MOVIE
                val playable = if (item.kind == MediaKind.SERIES) episode else item
                val backdrop = item.image(ImageKind.BACKDROP, 1440) ?: episode?.image(ImageKind.BACKDROP, 1440)
                art = backdrop?.let { ThemeArt.HERO + it } ?: th.pages["watch"]
                coverUrl = null
                kind.text = t(if (series) "search.kind.series" else "search.kind.movie")
                title.text = item.seriesName ?: item.title
                meta.text = if (series && episode != null) {
                    MediaText.join(MediaText.episode(episode, minutes = false), MediaText.left(episode))
                } else if (series) {
                    MediaText.join(item.year.takeIf { it > 0 }?.toString().orEmpty(), MediaText.seasons(item.seasonCount))
                } else MediaText.movie(item, content.details.genres)
                summary.text = episode?.overview ?: item.overview.orEmpty()
                primary.label = t(when {
                    playable?.positionMs?.let { it > 0 } == true -> "omni.continue"
                    series -> "omni.play_episode"
                    else -> "omni.play_movie"
                })
                primary.visibility = if (playable == null) View.GONE else View.VISIBLE
                primary.onClick = { playable?.let { act.playMedia(it.id, null, Player.RESUME) } }
                secondary.label = t(if (series) "omni.episodes" else "action.details")
                secondary.onClick = { openItem(host, item) }
            }
            is OmniContent.Audio -> {
                val entry = content.entry
                val item = entry.item
                art = th.pages["watch"]
                coverUrl = item.largeImageUrl ?: item.imageUrl
                kind.text = t("music.title")
                title.text = item.title
                meta.text = item.subtitle
                summary.text = MediaText.join(entry.service.name,
                    item.durationMs.takeIf { it > 0 }?.let { ch.pburkhalter.navitv.util.TimeText.duration(it) }.orEmpty())
                primary.label = t("action.play")
                primary.visibility = View.VISIBLE
                primary.onClick = { playAndShow(host, entry) }
                secondary.label = t("omni.to_music")
                secondary.onClick = { act.navigate("music") }
            }
        }
        val titleBottom = px(490f) + if (title.text.let { title.paint.measureText(it) > copyW }) title.lineHeight else 0f
        moveY(meta, titleBottom + px(57f) - meta.ascent)
        moveY(summary, titleBottom + px(114f) - summary.ascent)
        val y = titleBottom + px(215f)
        val primaryW = primary.widthFor()
        val secondaryW = secondary.widthFor()
        move(primary, m, y)
        resize(primary, primaryW)
        move(secondary, if (primary.visibility == View.VISIBLE) m + primaryW + px(20f) else m, y)
        resize(secondary, secondaryW)
        secondary.visibility = View.VISIBLE
        loadCover()
        host.artChanged(this)
    }

    private fun loadCover() {
        val url = coverUrl
        cover.visibility = if (url == null) View.GONE else View.VISIBLE
        cover.loadPicture(url, px(520f).toInt(), px(520f).toInt()) { cover.image = it }
    }
}
