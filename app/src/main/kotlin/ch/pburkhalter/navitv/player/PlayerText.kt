package ch.pburkhalter.navitv.player

import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.MediaTrack
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackSource
import ch.pburkhalter.navitv.core.TranscodeReason
import ch.pburkhalter.navitv.core.t
import java.util.Locale

/** The box's output as the Info shows it: the display mode, its HDR types, the sound passed through untouched. */
internal class OutputFacts(
    val width: Int, val height: Int, val refreshRate: Float, val hdr: List<String>, val passthrough: Set<String>, val channels: Int,
)

/** The player menu's wording (tracks, choices, the Info): pure, so the rules are JVM tests. */
internal object PlayerText {
    private val CODECS = mapOf(
        "ac3" to "AC3", "eac3" to "E-AC3", "truehd" to "TrueHD", "dts" to "DTS", "dca" to "DTS", "aac" to "AAC", "mp3" to "MP3",
        "mp2" to "MP2", "flac" to "FLAC", "opus" to "Opus", "vorbis" to "Vorbis", "alac" to "ALAC", "ac4" to "AC-4",
        "h264" to "H.264", "hevc" to "HEVC", "av1" to "AV1", "vp9" to "VP9", "vp8" to "VP8", "mpeg2video" to "MPEG-2",
        "mpeg4" to "MPEG-4", "vc1" to "VC-1", "subrip" to "SRT", "srt" to "SRT", "ass" to "ASS", "ssa" to "SSA",
        "webvtt" to "WebVTT", "vtt" to "WebVTT", "mov_text" to "MOV-Text", "pgssub" to "PGS", "dvdsub" to "DVD",
        "dvbsub" to "DVB", "ts" to "TS", "mkv" to "MKV", "mp4" to "MP4", "m4v" to "M4V", "mov" to "MOV", "webm" to "WebM",
    )

    /** "E-AC3" for "eac3"; PCM in any flavour as "PCM"; an unknown codec in capitals; null for none. */
    fun codec(c: String?): String? {
        val k = c?.trim()?.lowercase()?.ifEmpty { null } ?: return null
        return CODECS[k] ?: if (k.startsWith("pcm")) "PCM" else k.uppercase(Locale.ROOT)
    }

    /** "Mono", "Stereo", "5.1", "7.1", else "n Kanäle"; null when unknown. */
    fun channels(n: Int): String? = when {
        n <= 0 -> null
        n == 1 -> t("player.track.mono")
        n == 2 -> t("player.track.stereo")
        n == 6 -> "5.1"
        n == 8 -> "7.1"
        else -> t("player.track.channels", n)
    }

    /** The language's name, or "Spur [n]" when the track does not say. */
    private fun language(tr: MediaTrack, n: Int): String = local(tr.language, n)

    /** A platform track (a library without track lists): its language's name, else "Spur [n]". */
    fun local(language: String?, n: Int): String = Langs.name(language, I18n.locale) ?: t("player.track", n)

    /** The subtitle delay: "0 s", "+0,25 s", "−1,5 s" (later / earlier than the file says). */
    fun delay(ms: Long): String {
        if (ms == 0L) return t("player.subs.delay.none")
        val v = String.format(I18n.locale, if (ms % 1000 == 0L) "%.0f" else if (ms % 500 == 0L) "%.1f" else "%.2f", Math.abs(ms) / 1000.0)
        return t("player.subs.delay.value", (if (ms > 0) "+" else "−") + v)
    }

    /**
     * An audio track: "Deutsch · E-AC3 · 5.1", "· Kommentar" for a commentary or description. Without facts (a
     * library that gives only its own wording) the library's [MediaTrack.label]. [n] counts from 1.
     */
    fun audio(tr: MediaTrack, n: Int): String {
        if (tr.codec == null && tr.channels == 0) return tr.label.ifEmpty { language(tr, n) }
        val parts = arrayListOf(language(tr, n))
        codec(tr.codec)?.let { parts += it }
        channels(tr.channels)?.let { parts += it }
        if (Tracks.commentary(tr)) parts += t("player.track.commentary")
        return parts.joinToString(" · ")
    }

    /** A subtitle track: "Englisch · Erzwungen · SDH · Extern", picture tracks "· Bilduntertitel". */
    fun subtitle(tr: MediaTrack, n: Int): String {
        if (tr.codec == null && !tr.forced && !tr.hearingImpaired && !tr.external && !tr.picture) return tr.label.ifEmpty { language(tr, n) }
        val parts = arrayListOf(language(tr, n))
        if (tr.forced) parts += t("player.track.forced")
        if (tr.hearingImpaired) parts += t("player.track.sdh")
        if (tr.external) parts += t("player.track.external")
        if (tr.picture) parts += t("player.track.picture")
        return parts.joinToString(" · ")
    }

    /** "Normal" for 1, else "1,25×" in Navi's language. */
    fun speed(s: Float): String {
        if (s == 1f) return t("player.speed.normal")
        val v = String.format(I18n.locale, if (s % 1f == 0f) "%.0f" else if (s * 100 % 10 == 0f) "%.1f" else "%.2f", s)
        return t("player.speed.value", v)
    }

    fun quality(q: Int): String = when {
        q == Quality.ORIGINAL -> t("player.quality.original")
        q <= Quality.AUTO -> t("player.quality.auto")
        else -> t("player.quality.mbit", q / 1_000_000)
    }

    /** The values of the subtitles' look ([SubtitleStyle]); also the settings' choices. */
    fun subtitleSize(v: String): String = when (v) {
        "small" -> t("player.subs.size.small")
        "large" -> t("player.subs.size.large")
        else -> t("player.subs.size.medium")
    }

    fun subtitleBackground(v: String): String = when (v) {
        "shadow" -> t("player.subs.background.shadow")
        "box" -> t("player.subs.background.box")
        else -> t("player.subs.background.none")
    }

    fun subtitlePosition(v: String): String = if (v == "raised") t("player.subs.position.raised") else t("player.subs.position.bottom")

    fun fit(f: Fit): String = when (f) {
        Fit.FIT -> t("player.fit.fit")
        Fit.FILL -> t("player.fit.fill")
        Fit.STRETCH -> t("player.fit.stretch")
    }

    /** "12,4 Mbit/s". */
    fun mbit(bps: Long): String = t("player.info.mbit", String.format(I18n.locale, "%.1f", bps / 1_000_000.0))

    /** The video's HDR as people know it: "HDR10", "HDR10+", "HLG", "Dolby Vision"; null for SDR or unknown. */
    fun range(r: String?): String? = when {
        r == null || r.equals("SDR", true) || r.equals("Unknown", true) -> null
        r.startsWith("DOVI", true) -> "Dolby Vision"
        r.equals("HDR10Plus", true) || r.equals("hdr10plus", true) -> "HDR10+"
        r.equals("hdr10", true) -> "HDR10"
        r.equals("hlg", true) -> "HLG"
        r.equals("dovi", true) -> "Dolby Vision"
        else -> r
    }

    fun reason(r: TranscodeReason): String = when (r) {
        TranscodeReason.CONTAINER -> t("player.info.reason.container")
        TranscodeReason.VIDEO_CODEC -> t("player.info.reason.video_codec")
        TranscodeReason.VIDEO_PROFILE -> t("player.info.reason.video_profile")
        TranscodeReason.VIDEO_RESOLUTION -> t("player.info.reason.video_resolution")
        TranscodeReason.VIDEO_BIT_DEPTH -> t("player.info.reason.video_bit_depth")
        TranscodeReason.VIDEO_RANGE -> t("player.info.reason.video_range")
        TranscodeReason.VIDEO_FRAMERATE -> t("player.info.reason.video_framerate")
        TranscodeReason.AUDIO_CODEC -> t("player.info.reason.audio_codec")
        TranscodeReason.AUDIO_CHANNELS -> t("player.info.reason.audio_channels")
        TranscodeReason.AUDIO_PROFILE -> t("player.info.reason.audio_profile")
        TranscodeReason.SUBTITLE -> t("player.info.reason.subtitle")
        TranscodeReason.BITRATE -> t("player.info.reason.bitrate")
        TranscodeReason.OTHER -> t("player.info.reason.other")
    }

    private fun fps(f: Float): String = t("player.info.fps", String.format(I18n.locale, if (f % 1f == 0f) "%.0f" else "%.3f", f))

    /**
     * The Info's rows (label, value) for [src] playing [audioIndex]/[subtitleIndex] at [speedNow] with the quality
     * choice [qualityNow]; [videoW]/[videoH] what the decoder reports (0 = not yet); [out] the box's output (null =
     * unknown).
     */
    fun info(
        src: PlaybackSource, audioIndex: Int?, subtitleIndex: Int, speedNow: Float, qualityNow: Int, videoW: Int, videoH: Int,
        out: OutputFacts?,
    ): List<Pair<String, String>> {
        val f = src.facts
        val rows = ArrayList<Pair<String, String>>()
        val method = when (src.method) {
            PlayMethod.DIRECT_PLAY -> t("player.info.direct")
            PlayMethod.DIRECT_STREAM -> if (f?.outContainer != null) t("player.info.remux") else t("player.info.direct_stream")
            PlayMethod.TRANSCODE -> t("player.info.transcode")
        }
        rows += t("player.info.method") to method
        if (src.method != PlayMethod.DIRECT_PLAY && !f?.reasons.isNullOrEmpty()) {
            rows += t("player.info.reason") to f!!.reasons.joinToString(", ") { reason(it) }
        }
        if (f?.container != null) {
            val c = codec(f.container)!!
            rows += t("player.info.container") to (f.outContainer?.let { "$c → ${codec(it)} (HLS)" } ?: c)
        }
        // Video: the file's, and what the box gets when the server encodes it.
        val video = ArrayList<String>()
        codec(f?.videoCodec)?.let { c -> video += listOfNotNull(c, f?.videoProfile).joinToString(" ") }
        val w = f?.sourceWidth?.takeIf { it > 0 } ?: src.width
        val h = f?.sourceHeight?.takeIf { it > 0 } ?: src.height
        if (w > 0 && h > 0) video += "$w×$h"
        if ((f?.videoBitDepth ?: 0) > 8) video += t("player.info.bits", f!!.videoBitDepth)
        (range(f?.videoRange) ?: range(src.hdr))?.let { video += it }
        val rate = f?.sourceFrameRate?.takeIf { it > 0f } ?: src.frameRate
        if (rate > 0f) video += fps(rate)
        if (f?.outVideoCodec != null) {
            val o = arrayListOf(codec(f.outVideoCodec)!!)
            if (src.width > 0 && src.height > 0) o += "${src.width}×${src.height}"
            o += range(src.hdr) ?: "SDR"
            video += "→ " + o.joinToString(" · ")
        }
        if (video.isNotEmpty()) rows += t("player.info.video") to video.joinToString(" · ").replace(" · →", " →")
        // Audio: the track that plays, and what the server makes of it.
        src.audioTracks.firstOrNull { it.index == audioIndex }?.let { a ->
            val parts = arrayListOf(audio(a, src.audioTracks.indexOf(a) + 1))
            if (f?.outAudioCodec != null) parts += "→ " + listOfNotNull(codec(f.outAudioCodec), channels(f.outAudioChannels)).joinToString(" ")
            rows += t("player.info.audio") to parts.joinToString(" ")
        }
        rows += t("player.info.subtitles") to (src.subtitleTracks.firstOrNull { it.index == subtitleIndex }
            ?.let { subtitle(it, src.subtitleTracks.indexOf(it) + 1) } ?: t("player.tracks.off"))
        if (f != null && f.bitrate > 0) {
            rows += t("player.info.bitrate") to (mbit(f.bitrate) + if (f.outBitrate > 0) " → " + mbit(f.outBitrate) else "")
        }
        if (qualityNow != Quality.AUTO) rows += t("player.menu.quality") to quality(qualityNow)
        if (speedNow != 1f) rows += t("player.menu.speed") to speed(speedNow)
        if (videoW > 0 && videoH > 0) rows += t("player.info.decoded") to "$videoW×$videoH"
        if (out != null) {
            val o = arrayListOf<String>()
            if (out.width > 0 && out.height > 0) o += "${out.width}×${out.height}"
            if (out.refreshRate > 0f) o += t("player.info.hz", String.format(I18n.locale, if (out.refreshRate % 1f < 0.01f) "%.0f" else "%.2f", out.refreshRate))
            o += out.hdr.joinToString(", ").ifEmpty { "SDR" }
            rows += t("player.info.output") to o.joinToString(" · ")
            rows += t("player.info.passthrough") to (if (out.passthrough.isEmpty()) t("player.info.passthrough_none")
                else out.passthrough.mapNotNull { codec(it) }.distinct().joinToString(", ") + (channels(out.channels)?.let { " · $it" } ?: ""))
        }
        return rows
    }
}
