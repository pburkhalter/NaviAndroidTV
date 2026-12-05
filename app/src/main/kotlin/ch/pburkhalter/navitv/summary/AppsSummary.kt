package ch.pburkhalter.navitv.summary

import android.content.Context
import ch.pburkhalter.navitv.content.AppItem
import ch.pburkhalter.navitv.content.AppsRepo
import ch.pburkhalter.navitv.content.LiveTvRepo
import ch.pburkhalter.navitv.core.TvChannel
import ch.pburkhalter.navitv.core.TvProgram
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.util.TimeText

/**
 * Apps on Start (owner 2026-12-04, drafts `docs/design/apps/` b5): the app Navi started last ([AppsRepo]'s launches),
 * else the first of the page; the operator's TV app with what runs now on the channel watched last ([LiveTvRepo]).
 * OK starts it ([OPEN] + its package: Start launches it the pages' way, live TV resuming the last channel). The
 * full-screen Start ([fullscreen]) adds up to three more apps used last as mini tiles („Ebenfalls zuletzt“).
 */
class AppsSummary(private val ctx: Context, private val fullscreen: Boolean = false) : SummarySource {
    override val refreshMs = 60_000L

    override fun watch(onChange: () -> Unit): AutoCloseable = AppsRepo.listen(onChange)

    override fun load(cb: (DestinationSummary?, Boolean) -> Unit) = AppsRepo.load(ctx) { lists ->
        val recent = AppsRepo.recent(lists.shown, 4)
        val main = recent.firstOrNull() ?: lists.shown.firstOrNull() ?: return@load cb(null, false)
        val used = recent.isNotEmpty()
        val minis = if (fullscreen) recent.drop(1).take(MINIS).map { tile(it) } else emptyList()
        if (!main.live) return@load cb(app(main, used, minis), false)
        LiveTvRepo.lastNow { l ->
            cb(if (l == null) app(main, used, minis) else live(main, used, l.channel, l.now, minis), false)
        }
    }

    private fun status(item: AppItem, used: Boolean): String = when {
        fullscreen && used -> t("apps.used_last_named", item.label)
        used -> t("apps.used_last")
        else -> t("apps.yours")
    }

    private fun app(item: AppItem, used: Boolean, minis: List<SummaryAction>) = DestinationSummary(
        status = status(item, used),
        title = item.label,
        detail = AppsRepo.openedParts(item.pkg).joinToString(" · "),
        image = Images.APP + item.pkg,
        actions = listOf(SummaryAction(OPEN + item.pkg, t("apps.open"), if (fullscreen) "open" else "chevron_right")) + minis,
    )

    private fun live(item: AppItem, used: Boolean, c: TvChannel, p: TvProgram?, minis: List<SummaryAction>): DestinationSummary {
        val now = System.currentTimeMillis()
        val left = p?.let { ((it.end - now) / 60_000L).coerceAtLeast(1) }
        val detail = listOfNotNull(c.name, p?.subtitle?.takeIf { it.isNotBlank() }, left?.let { t("apps.live_left", it) })
        return DestinationSummary(
            status = status(item, used),
            title = p?.title ?: c.name,
            detail = if (fullscreen) detail.joinToString(" · ") else listOfNotNull(c.name, p?.let { "${TimeText.clock(it.start)} – ${TimeText.clock(it.end)}" }).joinToString(" · "),
            image = p?.image ?: LIVE_PICTURE,
            progress = p?.let { (now - it.start).toFloat() / (it.end - it.start) } ?: -1f,
            actions = listOf(SummaryAction(OPEN + item.pkg, t("apps.live_resume", c.name), if (fullscreen) "play_fill" else "chevron_right")) + minis,
        )
    }

    /** A mini tile of the full-screen Start: the app's banner ([SummaryAction.state] = its package). */
    private fun tile(item: AppItem) = SummaryAction(OPEN + item.pkg, item.label, "", state = item.pkg, tile = true, opens = true)

    companion object {
        /** OK starts the app: [SummaryAction.id] = this + its package. */
        const val OPEN = "app:"
        /** The live TV app's picture (the stage's and Start's) when the guide has no still of the broadcast: the design's own landscape. */
        const val LIVE_PICTURE = Images.ASSET + "designs/clear/landscape.jpg"
        /** The full-screen Start's small banners beside the action (b5). */
        const val MINIS = 3
    }
}
