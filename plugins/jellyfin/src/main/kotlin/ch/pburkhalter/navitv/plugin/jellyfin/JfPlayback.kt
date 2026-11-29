package ch.pburkhalter.navitv.plugin.jellyfin

import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaSegment
import ch.pburkhalter.navitv.core.MediaTrack
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackDevice
import ch.pburkhalter.navitv.core.PlaybackEvent
import ch.pburkhalter.navitv.core.PlaybackFallback
import ch.pburkhalter.navitv.core.PlaybackReport
import ch.pburkhalter.navitv.core.PlaybackSource
import ch.pburkhalter.navitv.core.StreamFacts
import ch.pburkhalter.navitv.core.TranscodeReason
import ch.pburkhalter.navitv.core.Trickplay
import ch.pburkhalter.navitv.core.net.objects
import ch.pburkhalter.navitv.core.net.str
import ch.pburkhalter.navitv.core.t
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Native playback against Jellyfin's PlaybackInfo API (docs/plugins.md → Jellyfin). Pure: builds the DeviceProfile and
 * the request bodies, reads the answer into a [PlaybackSource]; [JellyfinPlugin] does the HTTP.
 *
 * The decision is the server's (its StreamBuilder evaluates the profile per file): direct play when the box decodes
 * container, codecs, resolution and HDR as they are; else an HLS stream (MPEG-TS segments, the format Android's
 * MediaPlayer plays everywhere) that only remuxes when the codecs fit, or transcodes what does not.
 */
internal object JfPlayback {
    /** Video codecs a container can carry (Jellyfin names); the direct play profiles intersect them with the box's. */
    private val containerVideo = mapOf(
        "mp4" to setOf("h264", "hevc", "av1", "vp9", "mpeg4", "mpeg2video"),
        "m4v" to setOf("h264", "hevc", "mpeg4"),
        "mov" to setOf("h264", "hevc", "mpeg4", "mpeg2video"),
        "webm" to setOf("vp8", "vp9", "av1"),
        "ts" to setOf("h264", "hevc", "mpeg2video", "vc1"),
    )
    /**
     * Audio the box's readers take out of a container (Jellyfin names). Matroska: Android 12's MatroskaExtractor (the
     * box's com.android.media module, checked 2026-11-24) knows A_AAC, A_MPEG/L2+L3, A_FLAC, A_OPUS, A_VORBIS and A_PCM
     * only — no AC3, E-AC3, DTS or TrueHD, so such an MKV played as it is starves the player (no audio, endless
     * buffering). The server then remuxes it into HLS (MPEG-TS) and copies the sound: the TS and MP4 readers take AC3
     * and E-AC3 (incl. Atmos/JOC).
     */
    private val containerAudio = mapOf(
        "mkv" to setOf("aac", "mp3", "mp2", "flac", "opus", "vorbis", "pcm_s16le", "pcm_s24le"),
        "mp4" to setOf("aac", "mp3", "ac3", "eac3", "flac", "opus", "alac"),
        "m4v" to setOf("aac", "mp3", "ac3", "eac3"),
        "mov" to setOf("aac", "mp3", "ac3", "eac3", "alac", "pcm_s16le"),
        "webm" to setOf("vorbis", "opus"),
        "ts" to setOf("aac", "mp3", "mp2", "ac3", "eac3", "dts"),
    )

    /** How Jellyfin names a container in MediaSource.Container (ffprobe's names are kept for older scans). */
    private val containerAliases = mapOf(
        "mkv" to "mkv,matroska",
        "ts" to "ts,mpegts,m2ts",
        "mp4" to "mp4",
        "mov" to "mov",
    )

    /**
     * Audio the HLS (MPEG-TS) stream may carry; the server copies these and encodes to the first. AC3 first when the
     * output takes 5.1 (HDMI passthrough): DTS, the usual reason to transcode in a home library, stays 5.1 then.
     */
    private fun hlsAudio(d: PlaybackDevice): List<String> =
        (if (d.maxAudioChannels > 2 && "ac3" in d.audioCodecs) listOf("ac3", "eac3", "aac", "mp3") else listOf("aac", "ac3", "eac3", "mp3"))
            .filter { it == "aac" || it in d.audioCodecs }

    /**
     * Video codecs for the HLS stream. Only H.264 by default: stock Android's MPEG-TS parser (NuPlayer) has no HEVC,
     * so a remux of HEVC into TS may not play; `plugins.jellyfin.hlsVideoCodecs` ("h264,hevc") opens it once tested
     * on the box.
     */
    val HLS_VIDEO_DEFAULT = listOf("h264")

    /** The previews' width Navi shows (G3: 320 px on the canvas); a set at least this wide is taken. */
    const val TRICKPLAY_WIDTH = 320

    private val textSubtitles = setOf("srt", "subrip", "ass", "ssa", "vtt", "webvtt", "mov_text", "ttml", "text", "smi", "sami")
    private val imageSubtitles = listOf("pgssub", "pgs", "dvdsub", "vobsub", "dvbsub", "xsub")

    /** HDR flavours a decoder/display pair plays; Dolby Vision files with an HDR10/HLG/SDR base layer play as that. */
    fun videoRanges(hdr: Set<String>, codec: String): String {
        if (codec == "h264") return "SDR"
        val r = mutableListOf("SDR")
        // HDR10+ carries HDR10's static metadata: it plays as HDR10 where the dynamic part is not understood.
        val hdr10 = "hdr10" in hdr || "hdr10plus" in hdr
        if (hdr10) r += listOf("HDR10", "HDR10Plus")
        if ("hlg" in hdr) r += "HLG"
        if (codec == "hevc" || codec == "av1") {
            r += "DOVIWithSDR"
            if (hdr10) r += listOf("DOVIWithHDR10", "DOVIWithHDR10Plus")
            if ("hlg" in hdr) r += "DOVIWithHLG"
            if ("dovi" in hdr) r += listOf("DOVI", "DOVIWithEL", "DOVIWithELHDR10Plus")
        }
        return r.joinToString("|")
    }

    /** Codecs whose Jellyfin level numbers match Android's (H.264 51 = 5.1, HEVC 153 = 5.1 × 30). */
    private val levelCodecs = setOf("h264", "hevc")

    /**
     * The limits of one video codec: its decoder's entry in [PlaybackDevice.video] (size, 10-bit, HDR, profiles,
     * level), else the device-wide size, bit depth by codec and the device's HDR.
     */
    private fun codecConditions(d: PlaybackDevice, c: String): JSONArray {
        val k = d.video.firstOrNull { it.codec == c }
        // Per-codec HDR only when the measurement names any (else the device's), and only what the display shows.
        val perCodecHdr = d.video.any { it.hdr.isNotEmpty() }
        val hdr = if (k != null && perCodecHdr) k.hdr.intersect(d.hdr) else d.hdr
        val cond = JSONArray()
            .put(condition("LessThanEqual", "Width", k?.maxWidth?.takeIf { it > 0 } ?: d.maxWidth))
            .put(condition("LessThanEqual", "Height", k?.maxHeight?.takeIf { it > 0 } ?: d.maxHeight))
            .put(condition("LessThanEqual", "VideoBitDepth", when {
                k != null -> if (k.tenBit) 10 else 8
                c == "h264" || c == "mpeg2video" || c == "vp8" -> 8
                else -> 10
            }))
        if (c in setOf("h264", "hevc", "av1", "vp9")) cond.put(condition("EqualsAny", "VideoRangeType", videoRanges(hdr, c)))
        if (k != null && k.profiles.isNotEmpty()) cond.put(condition("EqualsAny", "VideoProfile", k.profiles.sorted().joinToString("|")))
        if (k != null && k.level > 0 && c in levelCodecs) cond.put(condition("LessThanEqual", "VideoLevel", k.level))
        return cond
    }

    /**
     * The DeviceProfile for [d]: direct play profiles per container (its codecs ∩ the box's), one HLS transcoding
     * profile, codec limits (resolution, bit depth, HDR, profile, level; per decoder when [PlaybackDevice.video]
     * names them) and subtitles (text as external SRT, images burnt in).
     */
    fun deviceProfile(d: PlaybackDevice, hlsVideo: List<String> = HLS_VIDEO_DEFAULT): JSONObject {
        val direct = JSONArray()
        for (c in d.containers.sorted()) {
            val v = containerVideo[c]?.let { d.videoCodecs.intersect(it) } ?: d.videoCodecs
            val a = containerAudio[c]?.let { d.audioCodecs.intersect(it) } ?: d.audioCodecs
            if (v.isEmpty() || a.isEmpty()) continue
            direct.put(JSONObject().put("Container", containerAliases[c] ?: c).put("Type", "Video")
                .put("VideoCodec", v.sorted().joinToString(",")).put("AudioCodec", a.sorted().joinToString(",")))
        }
        val video = hlsVideo.filter { it in d.videoCodecs }.ifEmpty { listOf("h264") }
        val audio = hlsAudio(d)
        val transcoding = JSONArray().put(JSONObject()
            .put("Container", "ts").put("Type", "Video").put("Protocol", "hls").put("Context", "Streaming")
            .put("VideoCodec", video.joinToString(",")).put("AudioCodec", audio.joinToString(","))
            .put("MaxAudioChannels", d.maxAudioChannels.toString())
            .put("MinSegments", 1).put("BreakOnNonKeyFrames", true).put("CopyTimestamps", false)
            .put("EnableSubtitlesInManifest", false).put("TranscodeSeekInfo", "Auto")
            .put("Conditions", JSONArray()))
        val codecs = JSONArray()
        for (c in d.videoCodecs.sorted()) {
            codecs.put(JSONObject().put("Type", "Video").put("Codec", c).put("Conditions", codecConditions(d, c)))
        }
        // ASS/SSA as themselves: Jellyfin's StreamBuilder never converts them (it burns them in instead), while its
        // subtitle endpoint does hand them out as SRT, which is what [source] links (the player drops the styling).
        val subs = JSONArray()
        for (f in listOf("srt", "ass", "ssa")) subs.put(JSONObject().put("Format", f).put("Method", "External"))
        for (f in imageSubtitles) subs.put(JSONObject().put("Format", f).put("Method", "Encode"))
        return JSONObject()
            .put("Name", d.name)
            .put("MaxStreamingBitrate", d.maxBitrate)
            .put("MaxStaticBitrate", d.maxBitrate)
            .put("MusicStreamingTranscodingBitrate", 384_000)
            .put("DirectPlayProfiles", direct)
            .put("TranscodingProfiles", transcoding)
            .put("ContainerProfiles", JSONArray())
            .put("CodecProfiles", codecs)
            .put("SubtitleProfiles", subs)
    }

    /** IsRequired=false: a stream that does not state the property (no bit depth known) passes. */
    private fun condition(type: String, property: String, value: Any) = JSONObject()
        .put("Condition", type).put("Property", property).put("Value", value.toString()).put("IsRequired", false)

    /**
     * The PlaybackInfoDto; [subtitleIndex] -1 = none, null = the server's choice from the person's preferences.
     * [fallback] after a stream that did not play, as Jellyfin's own clients ask again: REMUX turns off direct play and
     * the static direct stream (the server sends HLS and copies what the transcoding profile takes), TRANSCODE also
     * every stream copy (the server encodes video and audio).
     */
    fun playbackInfoBody(
        userId: String, d: PlaybackDevice, profile: JSONObject, startTicks: Long, audioIndex: Int?, subtitleIndex: Int?,
        fallback: PlaybackFallback = PlaybackFallback.NONE,
    ): JSONObject {
        val direct = fallback == PlaybackFallback.NONE
        val copy = fallback != PlaybackFallback.TRANSCODE
        return JSONObject()
            .put("UserId", userId)
            .put("DeviceProfile", profile)
            .put("MaxStreamingBitrate", d.maxBitrate)
            .put("MaxAudioChannels", d.maxAudioChannels)
            .put("StartTimeTicks", startTicks)
            .apply { if (audioIndex != null) put("AudioStreamIndex", audioIndex) }
            .apply { if (subtitleIndex != null) put("SubtitleStreamIndex", subtitleIndex) }
            .put("EnableDirectPlay", direct)
            .put("EnableDirectStream", direct)
            .put("EnableTranscoding", true)
            .put("AllowVideoStreamCopy", copy)
            .put("AllowAudioStreamCopy", copy)
            .put("AutoOpenLiveStream", true)
            .put("AlwaysBurnInSubtitleWhenTranscoding", false)
    }

    /** Transcode reasons that only change the container: the server then copies every stream (a remux). */
    private val remuxReasons = setOf("ContainerNotSupported")

    /**
     * Direct play → direct stream → the server's HLS URL (remux or transcode); null when the source offers none. After
     * a [fallback] only the HLS URL (the file as it is did not play), and for TRANSCODE it says "copy nothing" itself
     * where the server's URL does not (the HLS controller decides copy or encode from the URL alone).
     */
    fun choose(
        src: JSONObject, itemId: String, base: String, deviceId: String, playSessionId: String, tokenInUrl: Boolean,
        fallback: PlaybackFallback = PlaybackFallback.NONE,
    ): Pair<PlayMethod, String>? {
        val msId = src.optString("Id")
        fun static() = JfApi.Q("$base/Videos/$itemId/stream").p("static", true).p("mediaSourceId", msId)
            .p("playSessionId", playSessionId.ifEmpty { null }).p("deviceId", deviceId).p("tag", src.str("ETag")).toString()
        val transcoding = src.str("TranscodingUrl")
        val direct = fallback == PlaybackFallback.NONE
        return when {
            direct && src.optBoolean("SupportsDirectPlay") -> PlayMethod.DIRECT_PLAY to static()
            direct && src.optBoolean("SupportsDirectStream") -> PlayMethod.DIRECT_STREAM to static()
            transcoding != null -> {
                val reasons = transcodeReasons(transcoding)
                val method = if (reasons.isNotEmpty() && reasons.all { it in remuxReasons }) PlayMethod.DIRECT_STREAM else PlayMethod.TRANSCODE
                var url = if (transcoding.startsWith("http")) transcoding else base + transcoding
                if (fallback == PlaybackFallback.TRANSCODE) {
                    for (k in listOf("allowVideoStreamCopy", "allowAudioStreamCopy")) {
                        if (query(url, k) == null) url += (if ('?' in url) "&" else "?") + "$k=false"
                    }
                }
                method to if (tokenInUrl) url else withoutToken(url)
            }
            else -> null
        }
    }

    /** The reasons the server names in an HLS URL ("ContainerNotSupported", "AudioCodecNotSupported"); empty = none. */
    fun transcodeReasons(url: String): List<String> =
        query(url, "TranscodeReasons")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

    /** The token goes as a header (MediaPlayer sends it with every HLS request), so it never sits in a URL or a log. */
    fun withoutToken(url: String): String {
        val q = url.indexOf('?')
        if (q < 0) return url
        val kept = url.substring(q + 1).split('&').filter { p ->
            val k = p.substringBefore('=')
            !k.equals("api_key", true) && !k.equals("ApiKey", true)
        }
        return url.substring(0, q) + if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
    }

    private fun query(url: String, name: String): String? = url.substringAfter('?', "").split('&')
        .firstOrNull { it.substringBefore('=').equals(name, true) }
        ?.substringAfter('=')?.let { java.net.URLDecoder.decode(it, "UTF-8") }

    /**
     * A text track that says the same as the server's default subtitle when that one is a picture (PGS, DVD), which
     * would be burnt in: same language, same "forced", deliverable as SRT. Null when the default is text, none, or has
     * no such twin; then the person's choice stands as the server made it.
     */
    fun textAlternative(info: JSONObject): Int? {
        val src = info.optJSONArray("MediaSources")?.objects()?.firstOrNull() ?: return null
        if (src.isNull("DefaultSubtitleStreamIndex")) return null
        val def = src.optInt("DefaultSubtitleStreamIndex", -1).takeIf { it >= 0 } ?: return null
        val subs = src.optJSONArray("MediaStreams")?.objects().orEmpty().filter { it.optString("Type") == "Subtitle" }
        val pic = subs.firstOrNull { it.optInt("Index") == def }?.takeIf { !isText(it) } ?: return null
        val lang = pic.str("Language") ?: return null
        return subs.filter {
            isText(it) && it.str("Language").equals(lang, true) && it.optBoolean("IsForced") == pic.optBoolean("IsForced") &&
                (it.optBoolean("IsExternal") || it.optBoolean("SupportsExternalStream", true))
        }.sortedByDescending { it.optBoolean("IsDefault") == pic.optBoolean("IsDefault") }.firstOrNull()?.optInt("Index")
    }

    private fun isText(s: JSONObject): Boolean =
        if (s.has("IsTextSubtitleStream")) s.optBoolean("IsTextSubtitleStream") else s.optString("Codec").lowercase() in textSubtitles

    private fun track(s: JSONObject): MediaTrack {
        val index = s.optInt("Index")
        val label = s.str("DisplayTitle") ?: s.str("Title") ?: s.str("Language") ?: t("jellyfin.track", index)
        val sub = s.optString("Type") == "Subtitle"
        return MediaTrack(index, label, s.str("Language"), s.optBoolean("IsDefault"),
            codec = s.str("Codec")?.lowercase(), channels = s.optInt("Channels", 0), forced = s.optBoolean("IsForced"),
            hearingImpaired = s.optBoolean("IsHearingImpaired"), external = s.optBoolean("IsExternal"),
            picture = sub && !isText(s), title = s.str("Title"))
    }

    /** Jellyfin's TranscodeReasons in the player's words ([TranscodeReason]). */
    private val reasonNames = mapOf(
        "ContainerNotSupported" to TranscodeReason.CONTAINER,
        "VideoCodecNotSupported" to TranscodeReason.VIDEO_CODEC, "VideoCodecTagNotSupported" to TranscodeReason.VIDEO_CODEC,
        "VideoProfileNotSupported" to TranscodeReason.VIDEO_PROFILE, "VideoLevelNotSupported" to TranscodeReason.VIDEO_PROFILE,
        "RefFramesNotSupported" to TranscodeReason.VIDEO_PROFILE, "AnamorphicVideoNotSupported" to TranscodeReason.VIDEO_PROFILE,
        "InterlacedVideoNotSupported" to TranscodeReason.VIDEO_PROFILE, "VideoRotationNotSupported" to TranscodeReason.VIDEO_PROFILE,
        "VideoResolutionNotSupported" to TranscodeReason.VIDEO_RESOLUTION,
        "VideoBitDepthNotSupported" to TranscodeReason.VIDEO_BIT_DEPTH,
        "VideoRangeTypeNotSupported" to TranscodeReason.VIDEO_RANGE,
        "VideoFramerateNotSupported" to TranscodeReason.VIDEO_FRAMERATE,
        "AudioCodecNotSupported" to TranscodeReason.AUDIO_CODEC, "AudioIsExternal" to TranscodeReason.AUDIO_CODEC,
        "SecondaryAudioNotSupported" to TranscodeReason.AUDIO_CODEC,
        "AudioChannelsNotSupported" to TranscodeReason.AUDIO_CHANNELS,
        "AudioProfileNotSupported" to TranscodeReason.AUDIO_PROFILE, "AudioSampleRateNotSupported" to TranscodeReason.AUDIO_PROFILE,
        "AudioBitDepthNotSupported" to TranscodeReason.AUDIO_PROFILE,
        "SubtitleCodecNotSupported" to TranscodeReason.SUBTITLE,
        "ContainerBitrateExceedsLimit" to TranscodeReason.BITRATE, "VideoBitrateNotSupported" to TranscodeReason.BITRATE,
        "AudioBitrateNotSupported" to TranscodeReason.BITRATE,
    )

    /**
     * The file and what the server makes of it ([StreamFacts], the player's Info): the source's container, bit rate and
     * video; for a server stream its container and, from the URL, what it encodes (video unless [videoCopied]; audio
     * when [audio]'s codec is not among the URL's `AudioCodec` or stream copy is off) and at which bit rate.
     */
    fun facts(src: JSONObject, video: JSONObject?, audio: JSONObject?, method: PlayMethod, url: String): StreamFacts {
        val hls = method != PlayMethod.DIRECT_PLAY && url.contains(".m3u8")
        val reasons = query(url, "TranscodeReasons")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val videoOut = if (video != null && !videoCopied(video, method, url)) query(url, "VideoCodec")?.substringBefore(',')?.lowercase() else null
        val allowed = query(url, "AudioCodec")?.split(',')?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }.orEmpty()
        val audioCodec = audio?.optString("Codec")?.lowercase()
        val audioCopy = query(url, "allowAudioStreamCopy")?.equals("false", true) != true
        val audioOut = if (hls && audio != null && allowed.isNotEmpty() && (!audioCopy || audioCodec !in allowed)) allowed.first() else null
        val channels = audio?.optInt("Channels", 0) ?: 0
        val maxChannels = query(url, "TranscodingMaxAudioChannels")?.toIntOrNull() ?: query(url, "MaxAudioChannels")?.toIntOrNull()
        val encodes = videoOut != null || audioOut != null
        val outRate = if (!encodes) 0L else (query(url, "VideoBitrate")?.toLongOrNull() ?: 0L) + (query(url, "AudioBitrate")?.toLongOrNull() ?: 0L)
        return StreamFacts(
            container = src.str("Container")?.substringBefore(',')?.lowercase(),
            bitrate = src.optLong("Bitrate", 0),
            videoCodec = video?.str("Codec")?.lowercase(),
            videoProfile = video?.str("Profile"),
            videoBitDepth = video?.optInt("BitDepth", 0) ?: 0,
            videoRange = video?.str("VideoRangeType"),
            sourceWidth = video?.optInt("Width") ?: 0,
            sourceHeight = video?.optInt("Height") ?: 0,
            sourceFrameRate = video?.let { v ->
                listOf("ReferenceFrameRate", "AverageFrameRate", "RealFrameRate").map { v.optDouble(it, 0.0).toFloat() }
                    .firstOrNull { it > 0f && it < 200f }
            } ?: 0f,
            outContainer = if (hls) src.str("TranscodingContainer")?.lowercase() ?: "ts" else null,
            outVideoCodec = videoOut,
            outAudioCodec = audioOut,
            outAudioChannels = if (audioOut == null) 0 else if (maxChannels != null && channels > 0) minOf(channels, maxChannels) else channels,
            outBitrate = outRate,
            reasons = reasons.mapTo(LinkedHashSet()) { reasonNames[it] ?: TranscodeReason.OTHER },
        )
    }

    /** Reasons that make the server encode the video (a picture subtitle is burnt into it); others leave it copied. */
    private val videoReasons = setOf(
        "VideoCodecNotSupported", "VideoProfileNotSupported", "VideoLevelNotSupported", "VideoResolutionNotSupported",
        "VideoBitDepthNotSupported", "VideoFramerateNotSupported", "RefFramesNotSupported", "AnamorphicVideoNotSupported",
        "InterlacedVideoNotSupported", "VideoBitrateNotSupported", "VideoRangeTypeNotSupported", "VideoCodecTagNotSupported",
        "VideoRotationNotSupported", "SubtitleCodecNotSupported", "ContainerBitrateExceedsLimit", "UnknownVideoStreamInfo",
    )

    /**
     * The HDR of a source's VideoRangeType as the box shows it: Dolby Vision as "dovi" when [deviceHdr] has it, else
     * its base layer (HDR10, HLG, none for SDR).
     */
    fun hdrOf(rangeType: String?, deviceHdr: Set<String>): String? = when (rangeType) {
        "HDR10" -> "hdr10"
        "HDR10Plus" -> if ("hdr10plus" in deviceHdr) "hdr10plus" else "hdr10"
        "HLG" -> "hlg"
        "DOVI", "DOVIWithEL", "DOVIWithELHDR10Plus", "DOVIInvalid" -> if ("dovi" in deviceHdr) "dovi" else null
        "DOVIWithHDR10", "DOVIWithHDR10Plus" -> if ("dovi" in deviceHdr) "dovi" else "hdr10"
        "DOVIWithHLG" -> if ("dovi" in deviceHdr) "dovi" else "hlg"
        "DOVIWithSDR" -> if ("dovi" in deviceHdr) "dovi" else null
        else -> null
    }

    /** Size, frames per second and HDR of the video as it reaches the box (the source's, or the encoder's target). */
    class VideoOut(val width: Int, val height: Int, val frameRate: Float, val hdr: String?)

    /** Whether the server passes [video] through as it is (direct play, remux, or a transcode of the audio only). */
    fun videoCopied(video: JSONObject, method: PlayMethod, url: String): Boolean {
        if (method != PlayMethod.TRANSCODE) return true
        val reasons = transcodeReasons(url)
        val targets = query(url, "VideoCodec")?.split(',')?.map { it.trim().lowercase() }
        return reasons.none { it in videoReasons } && (targets == null || video.optString("Codec").lowercase() in targets)
    }

    fun videoOut(video: JSONObject?, method: PlayMethod, url: String, deviceHdr: Set<String>): VideoOut {
        if (video == null) return VideoOut(0, 0, 0f, null)
        val w = video.optInt("Width")
        val h = video.optInt("Height")
        val fps = listOf("ReferenceFrameRate", "AverageFrameRate", "RealFrameRate")
            .map { video.optDouble(it, 0.0).toFloat() }.firstOrNull { it > 0f && it < 200f } ?: 0f
        if (videoCopied(video, method, url)) return VideoOut(w, h, fps, hdrOf(video.str("VideoRangeType"), deviceHdr))
        // Encoded: scaled into the limits the server put into the URL, frame rate capped, tone-mapped to SDR.
        var ow = w
        var oh = h
        query(url, "MaxWidth")?.toIntOrNull()?.let { mw -> if (ow > mw && ow > 0) { oh = oh * mw / ow; ow = mw } }
        query(url, "MaxHeight")?.toIntOrNull()?.let { mh -> if (oh > mh && oh > 0) { ow = ow * mh / oh; oh = mh } }
        val cap = query(url, "MaxFramerate")?.toFloatOrNull()
        return VideoOut(ow and 1.inv(), oh and 1.inv(), if (cap != null && cap > 0 && (fps == 0f || cap < fps)) cap else fps, null)
    }

    /**
     * The [PlaybackSource] for Navi's player from PlaybackInfo's answer [info].
     *
     * Conventions for the player: it always seeks to [PlaybackSource.startMs] (Jellyfin's HLS playlists cover the whole
     * file). In direct play the file has all audio tracks and [PlaybackSource.audioIndex] is the stream index to
     * select; an HLS stream already carries only that one. [PlaybackSource.subtitles] holds an SRT URL for every text
     * track (the player shows it itself, no new stream). The first request for an embedded track makes the server read
     * the whole file once (≈ 30 s for a 1080p MKV on a NAS; then every text track of that file answers in
     * milliseconds), so the player fetches one only when it is picked, with a long timeout. A track missing there (a
     * picture subtitle) needs a new `playback(…, subtitleIndex)` from the current position, the server then burns it
     * in. Subtitles off = -1.
     */
    fun source(
        info: JSONObject, item: JfItem, base: String, deviceId: String, headers: Map<String, String>, startMs: Long,
        audioIndex: Int?, subtitleIndex: Int?, segments: List<MediaSegment>, next: MediaItem?, tokenInUrl: Boolean,
        deviceHdr: Set<String> = emptySet(), fallback: PlaybackFallback = PlaybackFallback.NONE,
    ): PlaybackSource? {
        if (info.str("ErrorCode") != null) return null
        val src = info.optJSONArray("MediaSources")?.objects()?.firstOrNull() ?: return null
        val session = info.optString("PlaySessionId")
        val (method, url) = choose(src, item.id, base, deviceId, session, tokenInUrl, fallback) ?: return null
        val msId = src.optString("Id")
        val streams = src.optJSONArray("MediaStreams")?.objects().orEmpty()
        val audio = streams.filter { it.optString("Type") == "Audio" }
        val subs = streams.filter { it.optString("Type") == "Subtitle" }
        val external = HashMap<Int, String>()
        for (s in subs) if (isText(s) && (s.optBoolean("IsExternal") || s.optBoolean("SupportsExternalStream", true))) {
            val i = s.optInt("Index")
            external[i] = "$base/Videos/${item.id}/${URLEncoder.encode(msId, "UTF-8")}/Subtitles/$i/Stream.srt"
        }
        val chosenAudio = audioIndex ?: src.optInt("DefaultAudioStreamIndex", audio.firstOrNull()?.optInt("Index") ?: -1).takeIf { it >= 0 }
        val chosenSub = (subtitleIndex ?: if (src.isNull("DefaultSubtitleStreamIndex")) -1 else src.optInt("DefaultSubtitleStreamIndex", -1))
            .coerceAtLeast(-1)
        val runTicks = src.optLong("RunTimeTicks", 0).takeIf { it > 0 } ?: item.runTicks
        val v = videoOut(streams.firstOrNull { it.optString("Type") == "Video" }, method, url, deviceHdr)
        return PlaybackSource(
            itemId = item.id,
            url = url,
            headers = headers,
            method = method,
            startMs = startMs,
            durationMs = runTicks / TICKS_PER_MS,
            // An episode under its own name; the player builds "Serie · S1 · E2" from the fields below.
            title = if (item.kind == MediaKind.EPISODE) item.name else item.title,
            subtitle = if (item.kind == MediaKind.EPISODE) item.seriesName.orEmpty() else item.subtitle,
            image = item.image(ImageKind.BACKDROP, 1920),
            sessionId = session,
            mediaSourceId = msId,
            audioTracks = audio.map(::track),
            subtitleTracks = subs.map(::track),
            audioIndex = chosenAudio,
            subtitleIndex = chosenSub,
            subtitles = external,
            segments = segments,
            next = next,
            frameRate = v.frameRate,
            width = v.width,
            height = v.height,
            hdr = v.hdr,
            kind = item.kind,
            seriesName = item.seriesName,
            seasonNumber = item.seasonNumber,
            episodeNumber = item.episodeNumber,
            chapters = item.chapters,
            seriesId = item.seriesId,
            seasonId = item.seasonId,
            facts = facts(src, streams.firstOrNull { it.optString("Type") == "Video" }, audio.firstOrNull { it.optInt("Index") == chosenAudio },
                method, url),
            trickplay = trickplay(item.trickplay, item.id, msId, base),
        )
    }

    /**
     * The scrubbing previews (G3) of media source [msId]: the narrowest set at least [TRICKPLAY_WIDTH] wide (else the
     * widest), tiles at `/Videos/{id}/Trickplay/{width}/{n}.jpg?mediaSourceId=…`; null when the server made none.
     */
    fun trickplay(o: JSONObject?, itemId: String, msId: String, base: String): Trickplay? {
        val sets = (o?.optJSONObject(msId) ?: o?.keys()?.asSequence()?.firstOrNull()?.let { o.optJSONObject(it) }) ?: return null
        val all = sets.keys().asSequence().mapNotNull { k -> sets.optJSONObject(k)?.let { k.toIntOrNull()?.let { w -> w to it } } }.toList()
        val (w, t) = all.filter { it.first >= TRICKPLAY_WIDTH }.minByOrNull { it.first } ?: all.maxByOrNull { it.first } ?: return null
        val count = t.optInt("ThumbnailCount", 0)
        val cols = t.optInt("TileWidth", 0)
        val rows = t.optInt("TileHeight", 0)
        val interval = t.optLong("Interval", 0)
        if (count <= 0 || cols <= 0 || rows <= 0 || interval <= 0) return null
        return Trickplay(t.optInt("Width", w), t.optInt("Height", 0), cols, rows, count, interval,
            "$base/Videos/$itemId/Trickplay/$w/{n}.jpg?mediaSourceId=${URLEncoder.encode(msId, "UTF-8")}")
    }

    /** The sessions endpoint and body for [r]: Playing (start), Playing/Progress, Playing/Stopped. */
    fun report(r: PlaybackReport): Pair<String, JSONObject> {
        val s = r.source
        val body = JSONObject()
            .put("ItemId", s.itemId)
            .put("MediaSourceId", s.mediaSourceId)
            .put("PlaySessionId", s.sessionId)
            .put("PositionTicks", r.positionMs.coerceAtLeast(0) * TICKS_PER_MS)
        if (r.event == PlaybackEvent.STOP) return "/Sessions/Playing/Stopped" to body.put("Failed", r.failed)
        body.put("IsPaused", if (r.event == PlaybackEvent.PAUSE) true else if (r.event == PlaybackEvent.RESUME) false else r.paused)
            .put("IsMuted", false)
            .put("CanSeek", true)
            .put("PlayMethod", when (s.method) {
                PlayMethod.DIRECT_PLAY -> "DirectPlay"
                PlayMethod.DIRECT_STREAM -> "DirectStream"
                PlayMethod.TRANSCODE -> "Transcode"
            })
            .put("RepeatMode", "RepeatNone")
            .put("PlaybackOrder", "Default")
        // The tracks playing now when the player switched them locally (a reported -1 = subtitles off), else as resolved.
        (r.audioIndex ?: s.audioIndex)?.let { body.put("AudioStreamIndex", it) }
        body.put("SubtitleStreamIndex", r.subtitleIndex ?: s.subtitleIndex ?: -1)
        return (if (r.event == PlaybackEvent.START) "/Sessions/Playing" else "/Sessions/Playing/Progress") to body
    }
}
