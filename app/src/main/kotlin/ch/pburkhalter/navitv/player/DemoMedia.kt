package ch.pburkhalter.navitv.player

import android.content.Context
import android.util.Log
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaChapter
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaSegment
import ch.pburkhalter.navitv.core.Trickplay
import ch.pburkhalter.navitv.core.MediaTrack
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackDevice
import ch.pburkhalter.navitv.core.PlaybackEvent
import ch.pburkhalter.navitv.core.PlaybackFallback
import ch.pburkhalter.navitv.core.PlaybackReport
import ch.pburkhalter.navitv.core.PlaybackSource
import ch.pburkhalter.navitv.core.StreamFacts
import ch.pburkhalter.navitv.core.TranscodeReason
import ch.pburkhalter.navitv.core.t
import ch.pburkhalter.navitv.data.Config
import ch.pburkhalter.navitv.data.Images

/**
 * The streams of the demo library ([ch.pburkhalter.navitv.content.DemoLibrary], config `ui.demo` without a ready
 * media plugin; its `playback` and `report` land here) for the player on the emulator: public test clips served from
 * the Mac, so streaming over HTTP with headers, seeking, tracks, resume and the next episode can be
 * tried without a media server. Config `ui.demoMedia` = base URL of the files (default `http://10.0.2.2:8642/`, the
 * Mac as the emulator sees it); a server with HTTP range requests (plain `python3 -m http.server` has none, and the
 * platform player seeks with them; `tools/demo_media/demo_media.py fetch` + `serve` is one) must serve:
 *   movie.mp4 (H.264/AAC, a few minutes; a test card with a running clock shows whether seeks land: w3.org's
 *   2010/05/video/movie_300.mp4), e1.mp4 and e2.mp4 (two short clips with audio: the Sintel and Big Buck Bunny
 *   trailers), hd.mp4 (1080p, no sound), movie.de.srt and movie.en.vtt (subtitles for movie.mp4).
 * Items: `demo:movie` (resumes at 1:35, intro 0:05–0:20, credits from 4:45, two audio tracks of which the second "needs a transcode",
 * external SRT and WebVTT subtitles plus one the server would burn in), `demo:s1e1` → `demo:s1e2` (next episode),
 * `demo:hd`, `demo:broken` (404), `demo:fallback` (direct play claims a sound track hd.mp4 lacks, like an E-AC3
 * track the box's MKV reader skips: the player falls back, the "remux" is the clip as it is). Any fallback plays as a
 * server stream would ([PlaybackFallback]: REMUX a direct stream, TRANSCODE a transcode; same file). Any other id
 * plays the movie. Positions are kept in memory like a server would.
 *
 * For the player's menu: the movie's tracks carry codec, channels and flags, it has five chapters with stills (the
 * design's art), a file bit rate of 8 Mbit/s (a lower "Qualität" makes it a transcode, like a server) and its facts for
 * Info; the episodes belong to the series [SERIES] (season 1: `demo:s1e1` … `demo:s1e3`), which
 * [ch.pburkhalter.navitv.content.DemoLibrary.episodes] answers from [episodes] (Folgen, ⏮).
 */
internal object DemoMedia {
    private const val TAG = "NaviPlayer"
    /** The demo series of the player's episodes, and its one season. */
    const val SERIES = "demo:series"
    private const val SEASON = "demo:series:1"
    /** What the movie's file "has" (the quality menu's steps below it make it a transcode). */
    private const val MOVIE_BITRATE = 8_000_000L
    @Volatile private var app: Context? = null
    private val saved = HashMap<String, Long>().apply { put("demo:movie", 95_000L); put("demo:s1e1", 52_200L) }

    private class Demo(
        override val id: String, override val title: String, val file: String, val durationMs: Long,
        val frameRate: Float, val width: Int, val height: Int,
        override val kind: MediaKind = MediaKind.MOVIE, override val episodeNumber: Int = 0,
        val art: String = "designs/clear/landscape.jpg",
    ) : MediaItem {
        override val subtitle: String get() = if (kind == MediaKind.EPISODE) t("player.crumb.season_episode", seasonNumber, episodeNumber) else ""
        override val seriesName: String? get() = if (kind == MediaKind.EPISODE) "Open Movies" else null
        override val seriesId: String? get() = if (kind == MediaKind.EPISODE) SERIES else null
        override val seasonNumber: Int get() = if (kind == MediaKind.EPISODE) 1 else 0
        override val overview: String? = null
        override val progress: Float get() = (saved(id).toFloat() / durationMs).coerceIn(0f, 1f)
        override val remainingMinutes: Int get() = ((durationMs - saved(id)) / 60_000).toInt()
        override val runtimeMinutes: Int get() = ((durationMs + 59_999) / 60_000).toInt()
        override val played: Boolean get() = saved(id) >= durationMs - 10_000
        override fun image(kind: ImageKind, maxWidth: Int): String = "${Images.ASSET}$art"
    }

    /** The season's episodes in order (the demo library's [MediaLibrary.episodes] for [SERIES]). */
    fun episodes(): List<MediaItem> = items().values.filter { it.kind == MediaKind.EPISODE }.sortedBy { it.episodeNumber }

    private fun chapters(): List<MediaChapter> = listOf(
        "landscape" to 0L, "lake" to 60_000L, "aurora" to 120_000L, "kitchen" to 180_000L, "bedroom" to 240_000L,
    ).mapIndexed { i, (art, at) -> MediaChapter(t("player.demo.chapter", i + 1), at, "${Images.ASSET}design/$art.jpg") }

    private fun saved(id: String): Long = synchronized(saved) { saved[id] ?: 0L }

    /** Remembers the application, for the config's `ui.demoMedia` ([Player.library] calls it). */
    fun init(ctx: Context) { app = ctx.applicationContext }

    private fun items(): Map<String, Demo> {
        return listOf(
            Demo("demo:movie", t("player.demo.movie"), "movie.mp4", 300_100, 25f, 320, 240),
            Demo("demo:s1e1", "Sintel", "e1.mp4", 52_200, 24f, 854, 480, MediaKind.EPISODE, 1, "designs/clear/aurora.jpg"),
            Demo("demo:s1e2", "Big Buck Bunny", "e2.mp4", 33_000, 25f, 640, 360, MediaKind.EPISODE, 2, "designs/clear/lake.jpg"),
            Demo("demo:s1e3", t("player.demo.movie"), "movie.mp4", 300_100, 25f, 320, 240, MediaKind.EPISODE, 3,
                "designs/clear/landscape.jpg"),
            Demo("demo:hd", "Big Buck Bunny 1080p", "hd.mp4", 10_000, 30f, 1920, 1080),
            Demo("demo:broken", t("player.demo.broken"), "missing.mp4", 60_000, 0f, 0, 0),
            Demo("demo:fallback", t("player.demo.fallback"), "hd.mp4", 10_000, 30f, 1920, 1080),
        ).associateBy { it.id }
    }

    /** See [ch.pburkhalter.navitv.core.MediaLibrary.playback]. */
    fun playback(
        itemId: String, device: PlaybackDevice, startMs: Long, audioIndex: Int?, subtitleIndex: Int?, fallback: PlaybackFallback,
    ): PlaybackSource {
        // The Play build's samples (docs/release/play-store.md → Reviewer path) have no streams of their own: say so
        // instead of a server that does not answer, unless `ui.demoMedia` names one.
        if (ch.pburkhalter.navitv.BuildConfig.PLAY && app?.let { Config.get(it).obj("ui").optString("demoMedia") }.isNullOrEmpty())
            throw java.io.IOException(t("player.error.demo"))
        val base = app?.let { Config.get(it).demoMedia } ?: "http://10.0.2.2:8642/"
        val all = items()
        val item = all[itemId] ?: all.getValue("demo:movie")
        // Like a server: the caps decide (logged), the second audio track, the burned-in subtitle and a bit rate limit
        // below the file's "transcode".
        val movie = item.id == "demo:movie"
        val limited = movie && device.maxBitrate < MOVIE_BITRATE
        val transcode = movie && (audioIndex == 2 || subtitleIndex == 5 || limited)
        val episode = item.kind == MediaKind.EPISODE
        // The file as it is claims a sound track the clip does not have (the box's MKV reader skipping E-AC3).
        val claimsSound = item.id == "demo:fallback" && fallback == PlaybackFallback.NONE
        Log.i(TAG, "demo playback ${item.id} start=$startMs audio=$audioIndex sub=$subtitleIndex fallback=$fallback" +
            " (h264=${"h264" in device.videoCodecs})")
        return PlaybackSource(
            itemId = item.id,
            url = base + item.file,
            headers = mapOf("Authorization" to "MediaBrowser Token=\"navi-demo\"", "X-Navi-Demo" to "1"),
            method = when {
                transcode || fallback == PlaybackFallback.TRANSCODE -> PlayMethod.TRANSCODE
                fallback == PlaybackFallback.REMUX -> PlayMethod.DIRECT_STREAM
                else -> PlayMethod.DIRECT_PLAY
            },
            startMs = if (startMs >= 0) startMs else saved(item.id),
            durationMs = item.durationMs,
            title = item.title,
            subtitle = item.subtitle,
            image = item.image(ImageKind.BACKDROP, 1920),
            sessionId = "demo-${System.currentTimeMillis()}",
            mediaSourceId = item.id,
            audioTracks = if (movie) listOf(
                MediaTrack(1, t("player.demo.audio_en"), "eng", isDefault = true, codec = "aac", channels = 2),
                MediaTrack(2, t("player.demo.audio_de"), "ger", codec = "eac3", channels = 6),
            ) else if (claimsSound) listOf(MediaTrack(1, t("player.demo.audio_eac3"), "de", isDefault = true)) else emptyList(),
            subtitleTracks = if (movie) listOf(
                MediaTrack(3, t("player.demo.sub_de"), "ger", codec = "subrip", external = true),
                MediaTrack(4, t("player.demo.sub_en"), "eng", codec = "webvtt", external = true, hearingImpaired = true),
                MediaTrack(5, t("player.demo.sub_forced"), "ger", codec = "pgssub", forced = true, picture = true),
            ) else emptyList(),
            audioIndex = if (movie || claimsSound) audioIndex ?: 1 else null,
            subtitleIndex = subtitleIndex?.takeIf { it >= 0 },
            subtitles = if (movie) mapOf(3 to base + "movie.de.srt", 4 to base + "movie.en.vtt") else emptyMap(),
            segments = when (item.id) {
                "demo:movie" -> listOf(MediaSegment("Intro", 5_000, 20_000), MediaSegment("Outro", 285_000, 300_100))
                "demo:s1e1" -> listOf(MediaSegment("Recap", 500, 5_000), MediaSegment("Intro", 6_000, 14_000), MediaSegment("Outro", 40_000, 52_200))
                else -> emptyList()
            },
            next = if (episode) all.values.firstOrNull { it.kind == MediaKind.EPISODE && it.episodeNumber == item.episodeNumber + 1 } else null,
            frameRate = item.frameRate,
            width = item.width,
            height = item.height,
            kind = item.kind,
            seriesName = item.seriesName,
            seasonNumber = item.seasonNumber,
            episodeNumber = item.episodeNumber,
            chapters = if (movie) chapters() else emptyList(),
            // The movie's previews (tools/demo_media: every 2 s, 10 × 10 a tile).
            trickplay = if (item.file == "movie.mp4") Trickplay(320, 240, 10, 10, (item.durationMs / 2000).toInt(), 2000, base + "movie-trickplay-{n}.jpg")
                else null,
            seriesId = if (episode) SERIES else null,
            seasonId = if (episode) SEASON else null,
            facts = if (!movie) null else StreamFacts(
                container = "mp4", bitrate = MOVIE_BITRATE, videoCodec = "h264", videoProfile = "High", videoBitDepth = 8,
                videoRange = "SDR", sourceWidth = item.width, sourceHeight = item.height, sourceFrameRate = item.frameRate,
                outContainer = if (transcode) "ts" else null,
                outVideoCodec = if (transcode && (subtitleIndex == 5 || limited)) "h264" else null,
                outAudioCodec = if (transcode && audioIndex == 2) "ac3" else null, outAudioChannels = if (transcode && audioIndex == 2) 6 else 0,
                outBitrate = if (limited) device.maxBitrate.toLong() else 0L,
                reasons = buildSet {
                    if (audioIndex == 2) add(TranscodeReason.AUDIO_CODEC)
                    if (subtitleIndex == 5) add(TranscodeReason.SUBTITLE)
                    if (limited) add(TranscodeReason.BITRATE)
                },
            ),
        )
    }

    /** See [ch.pburkhalter.navitv.core.MediaLibrary.report]. */
    fun report(report: PlaybackReport) {
        val s = report.source
        Log.i(TAG, "demo report ${report.event} ${s.itemId} at ${report.positionMs} ms paused=${report.paused} method=${s.method}" +
            " audio=${report.audioIndex} sub=${report.subtitleIndex}")
        if (report.event == PlaybackEvent.STOP) synchronized(saved) {
            // Like Jellyfin: near the end counts as watched (no resume point).
            saved[s.itemId] = if (report.positionMs > s.durationMs - 10_000) 0L else report.positionMs
        }
    }
}
