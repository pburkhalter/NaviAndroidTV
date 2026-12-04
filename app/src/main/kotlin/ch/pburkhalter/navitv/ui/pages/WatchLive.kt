package ch.pburkhalter.navitv.ui.pages

import android.annotation.SuppressLint
import android.widget.FrameLayout
import ch.pburkhalter.navitv.content.LiveTvRepo
import ch.pburkhalter.navitv.core.TvChannel
import ch.pburkhalter.navitv.core.TvProgram
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.theme.Theme
import ch.pburkhalter.navitv.ui.GuideController
import ch.pburkhalter.navitv.ui.GuidePalette
import ch.pburkhalter.navitv.ui.GuideView
import ch.pburkhalter.navitv.ui.Sounds
import ch.pburkhalter.navitv.ui.kit.rimPad
import ch.pburkhalter.navitv.ui.stack.StackPage
import ch.pburkhalter.navitv.util.TimeText

/**
 * The guide in the design's colours and type scale: calm channel cells and blocks, running ones in the focused rows' fill,
 * ink text (titles and channel names in the body size, times and the ruler in the caption size) and the now line (ink at
 * 35 %, its dot on the ruler full) behind the titles; the focus as rim (dark edge + light line) with a light veil (the
 * focus layer lies over the texts), whole rows only.
 */
internal fun guidePalette(th: Theme) = GuidePalette(
    cell = inkAlpha(th, 0x0C), cellFocus = th.veil, block = th.calm, blockRunning = th.calm,
    blockPast = inkAlpha(th, 0x18), blockFocus = th.focusFill, progress = th.ink, now = th.ink, tick = (th.ink and 0xFFFFFF) or 0x59000000,
    text = th.ink, textDim = th.muted, textFaint = (th.muted and 0xFFFFFF) or 0x99000000.toInt(), focusRim = th.focusColor,
    focusWidth = th.focusWidth, focusOuter = th.focusOuter, edge = th.margin.toInt(),
    titleSize = th.body, lineSize = th.caption, focusRoom = rimPad(th) + 1,
    nowLine = (th.ink and 0xFFFFFF) or 0x59000000,
)

/**
 * Live-TV in the library: the programme guide ([GuideView]) in the design's colours, driven by its [GuideController]
 * (what runs at most every 5 minutes, more hours as the focus moves right, nothing while it is hidden or idle; the plugin
 * resolved at every show).
 */
@SuppressLint("ViewConstructor")
class LiveSection(private val page: StackPage) : FrameLayout(page.context) {
    private val act = (page.host).main
    private val th = page.host.th
    val guide = GuideView(context, guidePalette(th))
    private val live = GuideController(120, 60, object : GuideController.Listener {
        override fun onChannels(list: List<TvChannel>) = guide.setChannels(list)
        override fun onLogo(id: String, b: android.graphics.Bitmap) = guide.setLogo(id, b)
        override fun onGuide(from: Long, to: Long, max: Long, programs: Map<String, List<TvProgram>>) {
            guide.emptyText = t("watch.guide.no_info")
            guide.setGuide(from, to, max, programs)
        }
        override fun onMinute() = guide.tick()
    })

    init {
        addView(guide, LayoutParams(-1, -1))
        guide.onPlay = { c -> act.playChannel(c, guide) }
        guide.onLater = { _, p -> act.say(t("watch.guide.later", p.title, TimeText.clock(p.start)), 5) }
        guide.onMoved = { moved = true; act.fairy.follow(guide); Sounds.play("tick") }
        guide.onNeedMore = { to -> live.more(to) }
        guide.emptyText = t("watch.guide.loading")
    }

    /** The person moved in the guide since it showed: the channel watched last no longer takes the focus. */
    private var moved = false
    private var shows = 0

    /** Shown: the guide runs and starts at the channel watched last ([LiveTvRepo.last]: the box may be asked first). */
    fun start() {
        live.start()
        moved = false
        val show = ++shows
        LiveTvRepo.last { c -> if (c != null && show == shows && !moved) guide.focusChannel(c.id) }
    }

    fun stop() = live.stop()
}
