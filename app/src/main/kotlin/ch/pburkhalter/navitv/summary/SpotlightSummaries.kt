package ch.pburkhalter.navitv.summary

import android.content.Context
import ch.pburkhalter.navitv.content.LiveTvRepo
import ch.pburkhalter.navitv.content.MediaRepo
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Images
import ch.pburkhalter.navitv.ui.pages.MediaText
import ch.pburkhalter.navitv.util.TimeText

/** Full-screen Start uses larger artwork and the same playback actions as the existing pages. */
internal object SpotlightSummaries {
    private const val PLAY = "play:"
    const val CHANNEL = "channel:"

    fun source(ctx: Context, key: String): SummarySource? = when (key) {
        "movies" -> Video(ctx, MediaKind.MOVIE)
        "series" -> Video(ctx, MediaKind.SERIES)
        "live" -> Live()
        "music" -> MusicSummary(ctx, highResolution = true)
        "play" -> PlaySummary(ctx, fullscreen = true)
        "apps" -> AppsSummary(ctx, fullscreen = true)
        "home" -> HomeSummary(ctx, fullscreen = true)
        else -> null
    }

    fun startsAtBeginning(action: String): Boolean = action.startsWith(PLAY)
    fun startingItem(action: String): String = action.removePrefix(PLAY)

    private class Video(private val ctx: Context, private val kind: MediaKind) : SummarySource {
        override val refreshMs = 5 * 60_000L
        override fun watch(onChange: () -> Unit) = MediaRepo.listen(onChange)

        override fun load(cb: (DestinationSummary?, Boolean) -> Unit) {
            if (!MediaRepo.ready(ctx)) return cb(null, false)
            MediaRepo.continueWatching(ctx) { recent ->
                val wanted = if (kind == MediaKind.SERIES) MediaKind.EPISODE else MediaKind.MOVIE
                val rank = recent?.indexOfFirst { it.kind == wanted && it.progress in 0.01f..0.95f } ?: -1
                if (rank >= 0) return@continueWatching cb(video(recent!![rank]).copy(resumeRank = rank), false)
                regular(cb)
            }
        }

        private fun regular(cb: (DestinationSummary?, Boolean) -> Unit) {
            MediaRepo.continueRow(ctx, kind) { rows ->
                if (rows == null) return@continueRow cb(null, true)
                rows.firstOrNull()?.let { return@continueRow cb(video(it), false) }
                if (kind == MediaKind.MOVIE) {
                    val query = MediaQuery(kind, sort = MediaSort.PLAYED, played = true, limit = 1)
                    MediaRepo.page(ctx, query) { page ->
                        val movie = page?.items?.firstOrNull()
                        if (movie == null) newest(cb) else cb(video(movie), false)
                    }
                } else newest(cb)
            }
        }

        private fun newest(cb: (DestinationSummary?, Boolean) -> Unit) {
            MediaRepo.newest(ctx, kind) { rows ->
                if (rows == null) return@newest cb(null, true)
                val first = rows.firstOrNull() ?: return@newest cb(null, false)
                if (kind == MediaKind.SERIES) MediaRepo.nextUp(ctx, first.id) { next ->
                    cb(video(next ?: first), false)
                } else cb(video(first), false)
            }
        }

        private fun video(item: MediaItem): DestinationSummary {
            val series = kind == MediaKind.SERIES
            val resume = item.progress in 0.01f..0.95f
            val episode = item.kind == MediaKind.EPISODE
            val episodeLabel = if (episode && item.seasonNumber > 0 && item.episodeNumber > 0)
                t("start.fullscreen.episode", item.seasonNumber, item.episodeNumber)
            else item.subtitle
            val detail = when {
                episode && !resume && episodeLabel.isNotBlank() -> t("start.fullscreen.next", episodeLabel)
                episode -> listOf(episodeLabel, MediaText.left(item)).filter { it.isNotBlank() }.joinToString(" · ")
                resume && item.remainingMinutes > 0 && item.runtimeMinutes > item.remainingMinutes ->
                    listOf(t("start.fullscreen.watched", MediaText.runtime(item.runtimeMinutes - item.remainingMinutes)),
                        MediaText.left(item)).joinToString(" · ")
                resume -> MediaText.left(item).ifBlank { item.subtitle }
                else -> item.subtitle
            }
            val action = when {
                series && !episode -> SummaryAction(WatchSummary.DETAILS + item.id, t("start.card.section.open"), "play_fill")
                resume -> SummaryAction(WatchSummary.RESUME + item.id, t("start.card.section.resume"), "play_fill")
                episode -> SummaryAction(PLAY + item.id, t("start.fullscreen.episode_play"), "play_fill")
                else -> SummaryAction(PLAY + item.id, t("start.fullscreen.play"), "play_fill")
            }
            return DestinationSummary(
                status = t(if (series) "start.fullscreen.series" else "start.fullscreen.movie"),
                title = if (series) item.seriesName ?: item.title else item.title,
                detail = detail,
                image = item.image(ImageKind.BACKDROP, 1920) ?: item.image(ImageKind.CARD, 1280),
                progress = item.progress.takeIf { resume } ?: -1f,
                actions = listOf(action),
            )
        }
    }

    private class Live : SummarySource {
        override val refreshMs = 60_000L

        /** The channel watched last ([LiveTvRepo.last]), what runs there now; OK starts it. */
        override fun load(cb: (DestinationSummary?, Boolean) -> Unit) = LiveTvRepo.last { channel ->
            if (channel == null) return@last cb(null, false)
            val now = System.currentTimeMillis()
            val hour = now - now % 3_600_000L
            LiveTvRepo.guide(listOf(channel), hour, hour + 3_600_000L) { guide ->
                val program = guide?.get(channel.id)?.firstOrNull { now >= it.start && now < it.end }
                val detail = program?.let { "${channel.name} · ${TimeText.clock(it.start)}–${TimeText.clock(it.end)}" }.orEmpty()
                cb(DestinationSummary(
                    status = t("watch.tab.live"),
                    title = program?.title ?: channel.name,
                    detail = detail,
                    image = Images.ASSET + "weather/day-partly-cloudy.jpg",
                    progress = program?.let { (now - it.start).toFloat() / (it.end - it.start) } ?: -1f,
                    actions = listOf(SummaryAction(CHANNEL + channel.id, t("start.fullscreen.live"), "play_fill")),
                ), false)
            }
        }
    }
}
