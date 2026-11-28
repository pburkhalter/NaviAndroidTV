package ch.pburkhalter.navitv.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodecInfo.CodecProfileLevel as P
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Display
import ch.pburkhalter.navitv.core.PlaybackDevice
import ch.pburkhalter.navitv.core.VideoCodecCaps

/**
 * What this box plays: the decoders of [MediaCodecList] (hardware video decoders per codec: largest picture, 10-bit,
 * HDR, profiles, level; audio decoders), measured once (they never change while the process lives), and the output
 * path, read on every [get] because the TV, an AV receiver or a soundbar can change it: the display's HDR types and
 * the compressed audio the current HDMI output takes as it is (passthrough). The media server uses it to choose
 * direct play, remux or transcode.
 */
object DeviceCaps {
    private const val TAG = "NaviPlayer"
    @Volatile private var decoders: Decoders? = null
    /** The device built for the output path [Built.key] (rebuilt when that changes). */
    @Volatile private var cached: Built? = null

    /** Codec names as Jellyfin uses them. */
    private val VIDEO = linkedMapOf(
        MediaFormat.MIMETYPE_VIDEO_AVC to "h264",
        MediaFormat.MIMETYPE_VIDEO_HEVC to "hevc",
        MediaFormat.MIMETYPE_VIDEO_VP9 to "vp9",
        MediaFormat.MIMETYPE_VIDEO_AV1 to "av1",
        MediaFormat.MIMETYPE_VIDEO_MPEG2 to "mpeg2video",
        MediaFormat.MIMETYPE_VIDEO_VP8 to "vp8",
        MediaFormat.MIMETYPE_VIDEO_MPEG4 to "mpeg4",
    )
    private val AUDIO = linkedMapOf(
        MediaFormat.MIMETYPE_AUDIO_AAC to "aac",
        MediaFormat.MIMETYPE_AUDIO_MPEG to "mp3",
        MediaFormat.MIMETYPE_AUDIO_AC3 to "ac3",
        MediaFormat.MIMETYPE_AUDIO_EAC3 to "eac3",
        MediaFormat.MIMETYPE_AUDIO_EAC3_JOC to "eac3",
        MediaFormat.MIMETYPE_AUDIO_OPUS to "opus",
        MediaFormat.MIMETYPE_AUDIO_FLAC to "flac",
        MediaFormat.MIMETYPE_AUDIO_VORBIS to "vorbis",
        MediaFormat.MIMETYPE_AUDIO_AC4 to "ac4",
        "audio/true-hd" to "truehd",
        "audio/vnd.dts" to "dts",
        "audio/vnd.dts.hd" to "dts",
        "audio/alac" to "alac",
        "audio/mpeg-L2" to "mp2",
    )
    /**
     * Compressed formats MediaPlayer hands to the output as they are when the output takes them (HDMI passthrough, no
     * decoder needed): the Dolby ones. DTS and TrueHD it does not pass through (stock NuPlayer has no path for them):
     * without a decoder of their own the video would play without sound, so they count only with one.
     */
    private val PASSTHROUGH = linkedMapOf(
        AudioFormat.ENCODING_AC3 to "ac3",
        AudioFormat.ENCODING_E_AC3 to "eac3",
        AudioFormat.ENCODING_E_AC3_JOC to "eac3",
        AudioFormat.ENCODING_AC4 to "ac4",
    )
    /** Sizes tried from the largest down. */
    private val SIZES = listOf(7680 to 4320, 3840 to 2160, 2560 to 1440, 1920 to 1080, 1280 to 720, 720 to 576)

    /** Platform profile → Jellyfin/ffprobe profile name (lower case), per codec. */
    private val PROFILES = mapOf(
        "h264" to mapOf(
            P.AVCProfileBaseline to "baseline", P.AVCProfileConstrainedBaseline to "constrained baseline",
            P.AVCProfileMain to "main", P.AVCProfileExtended to "extended", P.AVCProfileHigh to "high",
            P.AVCProfileConstrainedHigh to "constrained high", P.AVCProfileHigh10 to "high 10",
            P.AVCProfileHigh422 to "high 4:2:2", P.AVCProfileHigh444 to "high 4:4:4 predictive",
        ),
        "hevc" to mapOf(
            P.HEVCProfileMain to "main", P.HEVCProfileMainStill to "main still picture", P.HEVCProfileMain10 to "main 10",
            P.HEVCProfileMain10HDR10 to "main 10", P.HEVCProfileMain10HDR10Plus to "main 10",
        ),
        "vp9" to mapOf(
            P.VP9Profile0 to "profile 0", P.VP9Profile1 to "profile 1", P.VP9Profile2 to "profile 2",
            P.VP9Profile3 to "profile 3", P.VP9Profile2HDR to "profile 2", P.VP9Profile3HDR to "profile 3",
            P.VP9Profile2HDR10Plus to "profile 2", P.VP9Profile3HDR10Plus to "profile 3",
        ),
        "av1" to mapOf(
            P.AV1ProfileMain8 to "main", P.AV1ProfileMain10 to "main", P.AV1ProfileMain10HDR10 to "main",
            P.AV1ProfileMain10HDR10Plus to "main",
        ),
        "mpeg2video" to mapOf(
            P.MPEG2ProfileSimple to "simple", P.MPEG2ProfileMain to "main", P.MPEG2Profile422 to "4:2:2",
            P.MPEG2ProfileSNR to "snr scalable", P.MPEG2ProfileSpatial to "spatially scalable", P.MPEG2ProfileHigh to "high",
        ),
    )
    private val TEN_BIT = setOf(
        P.AVCProfileHigh10, P.AVCProfileHigh422, P.AVCProfileHigh444,
        P.HEVCProfileMain10, P.HEVCProfileMain10HDR10, P.HEVCProfileMain10HDR10Plus,
        P.AV1ProfileMain10, P.AV1ProfileMain10HDR10, P.AV1ProfileMain10HDR10Plus,
    )
    private val VP9_TEN_BIT = setOf(P.VP9Profile2, P.VP9Profile3, P.VP9Profile2HDR, P.VP9Profile3HDR,
        P.VP9Profile2HDR10Plus, P.VP9Profile3HDR10Plus)
    /** Levels in codec units by the platform constant's bit: H.264 ×10 (51 = 5.1), HEVC ×30 (153), VP9 ×10. */
    private val AVC_LEVELS = intArrayOf(10, 9, 11, 12, 13, 20, 21, 22, 30, 31, 32, 40, 41, 42, 50, 51, 52, 60, 61, 62)
    private val HEVC_LEVELS = intArrayOf(30, 30, 60, 60, 63, 63, 90, 90, 93, 93, 120, 120, 123, 123, 150, 150, 153, 153,
        156, 156, 180, 180, 183, 183, 186, 186)
    private val VP9_LEVELS = intArrayOf(10, 11, 20, 21, 30, 31, 40, 41, 50, 51, 52, 60, 61, 62)

    /**
     * The box's abilities for the output it has now. Call it on a worker thread: the first call measures the decoders
     * (≈ 10–50 ms); later ones read the output path (a few binder calls) and rebuild only when it changed.
     */
    fun get(ctx: Context): PlaybackDevice {
        val app = ctx.applicationContext
        val dec = decoders ?: synchronized(this) { decoders ?: measure().also { decoders = it } }
        val out = output(app)
        lastOutput = out
        cached?.let { if (it.key == out.key) return it.device }
        return synchronized(this) {
            cached?.takeIf { it.key == out.key }?.device ?: build(dec, out).also { cached = Built(out.key, it) }
        }
    }

    /** What the last [get] found, for logs and reports. */
    @Volatile var summary: String = ""
        private set

    /** The output path the last [get] read (the player's Info shows it without asking the audio service again). */
    @Volatile private var lastOutput: Output? = null

    /**
     * The box's output for the player's Info: the display mode now (it follows the video's frame rate) and the HDR
     * types and passthrough the last [get] found. Cheap (no binder call for the audio path); main thread is fine.
     */
    internal fun outputFacts(ctx: Context): OutputFacts {
        val mode = try { ctx.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)?.mode } catch (e: Exception) { null }
        val out = lastOutput
        val hdr = out?.hdr.orEmpty().sorted().mapNotNull {
            when (it) {
                Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
                Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
                Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
                Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "Dolby Vision"
                else -> null
            }
        }
        return OutputFacts(mode?.physicalWidth ?: 0, mode?.physicalHeight ?: 0, mode?.refreshRate ?: 0f, hdr,
            out?.passthrough.orEmpty(), out?.channels ?: 2)
    }

    /** One decoder of one codec. */
    private class Dec(
        val codec: String, val hw: Boolean, val w: Int, val h: Int, val profiles: Set<Int>, val level: Int,
    )

    /** What [MediaCodecList] offers: the video decoders that count, Dolby Vision profiles, the audio codecs decoded. */
    private class Decoders(val video: List<Dec>, val dolbyVision: Set<Int>, val audio: Set<String>, val softwareOnly: List<String>)

    /** The output path: the display's HDR types, the compressed audio passed through, the channels the output takes. */
    private class Output(val hdr: Set<Int>, val passthrough: Set<String>, val channels: Int) {
        val key = "${hdr.sorted()}|$passthrough|$channels"
    }

    private class Built(val key: String, val device: PlaybackDevice)

    private fun measure(): Decoders {
        val t0 = SystemClock.elapsedRealtime()
        val log = StringBuilder()
        val audio = LinkedHashSet<String>()
        val decoders = ArrayList<Dec>()
        val dolbyVision = HashSet<Int>()
        val infos = try { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos } catch (e: Exception) {
            Log.w(TAG, "codec list: ${e.message}"); emptyArray()
        }
        for (info in infos) {
            // Aliases repeat a decoder; secure ones need protected surfaces (not ours).
            if (info.isEncoder || info.isAlias || info.name.endsWith(".secure")) continue
            for (type in info.supportedTypes) {
                val mime = type.lowercase()
                val caps = try { info.getCapabilitiesForType(type) } catch (e: Exception) { continue }
                val hw = info.isHardwareAccelerated
                val profiles = caps.profileLevels.map { it.profile }.toSet()
                if (mime == MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION) {
                    if (hw) dolbyVision += profiles
                    log.append("  ${info.name} $mime hw=$hw profiles=${profiles.sorted()}\n")
                    continue
                }
                VIDEO[mime]?.let { codec ->
                    val vc = caps.videoCapabilities
                    val size = SIZES.firstOrNull { (w, h) -> vc?.isSizeSupported(w, h) == true }
                        ?: ((vc?.supportedWidths?.upper ?: 0) to (vc?.supportedHeights?.upper ?: 0))
                    val level = caps.profileLevels.maxOfOrNull { levelOf(codec, it.level) } ?: 0
                    decoders += Dec(codec, hw, size.first, size.second, profiles, level)
                    log.append("  ${info.name} $mime hw=$hw max=${size.first}x${size.second} level=$level profiles=${profiles.sorted()}\n")
                }
                AUDIO[mime]?.let { codec ->
                    audio += codec
                    log.append("  ${info.name} $mime hw=$hw channels=${caps.audioCapabilities?.maxInputChannelCount}\n")
                }
            }
        }
        // A codec with only a software decoder (which claims 4K but cannot keep up on the box's cores) is left to the
        // server to transcode; software decoders count only on a device without any hardware ones.
        val used = decoders.filter { it.hw }.ifEmpty { decoders }
        val softwareOnly = decoders.map { it.codec }.distinct().filter { c -> used.none { it.codec == c } }
        Log.i(TAG, "decoders in ${SystemClock.elapsedRealtime() - t0} ms\n$log")
        return Decoders(used, dolbyVision, audio, softwareOnly)
    }

    private fun build(dec: Decoders, out: Output): PlaybackDevice {
        val display = out.hdr
        val video = VIDEO.values.mapNotNull { codec ->
            val ds = dec.video.filter { it.codec == codec }.ifEmpty { return@mapNotNull null }
            val best = ds.maxBy { it.w.toLong() * it.h }
            val profiles = ds.flatMap { it.profiles }.toSet()
            VideoCodecCaps(
                codec = codec,
                maxWidth = best.w,
                maxHeight = best.h,
                tenBit = tenBit(codec, profiles),
                hdr = hdr(codec, profiles, display, dec.dolbyVision),
                profiles = profiles.mapNotNullTo(LinkedHashSet()) { PROFILES[codec]?.get(it) },
                level = ds.maxOf { it.level },
            )
        }
        val audio = LinkedHashSet(dec.audio).apply { addAll(out.passthrough) }
        val main = video.filter { it.codec in setOf("h264", "hevc", "vp9", "av1") }.ifEmpty { video }
        val biggest = main.maxByOrNull { it.maxWidth.toLong() * it.maxHeight }
        val containers = LinkedHashSet(listOf("mp4", "m4v", "mov", "mkv", "ts"))
        if (video.any { it.codec == "vp8" || it.codec == "vp9" || it.codec == "av1" }) containers += "webm"
        val device = PlaybackDevice(
            name = "Navi (${Build.MANUFACTURER} ${Build.MODEL})",
            videoCodecs = video.mapTo(LinkedHashSet()) { it.codec },
            audioCodecs = audio,
            containers = containers,
            maxWidth = biggest?.maxWidth ?: 1920,
            maxHeight = biggest?.maxHeight ?: 1080,
            hdr = video.flatMapTo(LinkedHashSet()) { it.hdr },
            maxAudioChannels = out.channels,
            video = video,
        )
        summary = "video " + video.joinToString("; ") { v ->
            "${v.codec} ${v.maxWidth}x${v.maxHeight} level ${v.level}${if (v.tenBit) " 10-bit" else ""}" +
                (if (v.hdr.isEmpty()) "" else " ${v.hdr.joinToString("/")}") + " [${v.profiles.joinToString(", ")}]"
        } + " (software only, left to the server: ${dec.softwareOnly.joinToString(",").ifEmpty { "none" }})" +
            "; display HDR types ${display.joinToString(",").ifEmpty { "none" }}" +
            "; audio ${audio.joinToString(",")} (passthrough ${out.passthrough.joinToString(",").ifEmpty { "none" }})" +
            ", ${out.channels} ch; containers ${containers.joinToString(",")}"
        Log.i(TAG, "device caps: $summary")
        return device
    }

    private fun tenBit(codec: String, profiles: Set<Int>): Boolean = when (codec) {
        "vp9" -> profiles.any { it in VP9_TEN_BIT }
        "h264", "hevc", "av1" -> profiles.any { it in TEN_BIT }
        else -> false
    }

    /** HDR types the decoder's profiles carry and the display path takes. */
    private fun hdr(codec: String, profiles: Set<Int>, display: Set<Int>, dolbyVision: Set<Int>): Set<String> {
        val out = LinkedHashSet<String>()
        val hdr10 = Display.HdrCapabilities.HDR_TYPE_HDR10 in display
        val plus = Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS in display
        val hlg = Display.HdrCapabilities.HDR_TYPE_HLG in display
        val dv = Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION in display
        when (codec) {
            "hevc" -> {
                if (hdr10 && P.HEVCProfileMain10HDR10 in profiles) out += "hdr10"
                if (plus && P.HEVCProfileMain10HDR10Plus in profiles) out += "hdr10plus"
                if (hlg && tenBit(codec, profiles)) out += "hlg"
                // Dolby Vision profiles 4/5/7/8 ride on HEVC ("dvhe").
                val dvhe = P.DolbyVisionProfileDvheDer or P.DolbyVisionProfileDvheDen or P.DolbyVisionProfileDvheDtr or
                    P.DolbyVisionProfileDvheStn or P.DolbyVisionProfileDvheDth or P.DolbyVisionProfileDvheDtb or
                    P.DolbyVisionProfileDvheSt
                if (dv && dolbyVision.any { it and dvhe != 0 }) out += "dovi"
            }
            "vp9" -> {
                if (hdr10 && (P.VP9Profile2HDR in profiles || P.VP9Profile3HDR in profiles)) out += "hdr10"
                if (plus && (P.VP9Profile2HDR10Plus in profiles || P.VP9Profile3HDR10Plus in profiles)) out += "hdr10plus"
                if (hlg && tenBit(codec, profiles)) out += "hlg"
            }
            "av1" -> {
                if (hdr10 && P.AV1ProfileMain10HDR10 in profiles) out += "hdr10"
                if (plus && P.AV1ProfileMain10HDR10Plus in profiles) out += "hdr10plus"
                if (hlg && tenBit(codec, profiles)) out += "hlg"
                if (dv && dolbyVision.any { it and P.DolbyVisionProfileDvav110 != 0 }) out += "dovi"
            }
        }
        return out
    }

    /** A platform level constant in the codec's own units (0 = unknown). */
    private fun levelOf(codec: String, level: Int): Int {
        if (level <= 0 || level and (level - 1) != 0) return 0
        val bit = Integer.numberOfTrailingZeros(level)
        return when (codec) {
            "h264" -> AVC_LEVELS.getOrElse(bit) { 0 }
            "hevc" -> HEVC_LEVELS.getOrElse(bit) { 0 }
            "vp9" -> VP9_LEVELS.getOrElse(bit) { 0 }
            // AV1: the platform's bits run in seq_level_idx order (2.0 = 0 … 5.1 = 13), as ffprobe reports it.
            "av1" -> bit
            else -> 0
        }
    }

    /** HDR types of the display path (the TV's EDID through HDMI on a box). */
    private fun displayHdr(ctx: Context): Set<Int> = try {
        val d = ctx.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        @Suppress("DEPRECATION")
        d?.hdrCapabilities?.supportedHdrTypes?.toSet() ?: emptySet()
    } catch (e: Exception) { emptySet() }

    /**
     * The output path now: the display's HDR types, the [PASSTHROUGH] formats the HDMI output (TV, ARC, AV receiver)
     * takes as they are, and the channels it takes: 6 once AC3/E-AC3 pass through or it takes 6+ PCM channels, else 2.
     */
    private fun output(ctx: Context): Output {
        val codecs = LinkedHashSet<String>()
        var channels = 2
        try {
            val am = ctx.getSystemService(AudioManager::class.java)
            for (dev in am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()) {
                val hdmi = dev.type == AudioDeviceInfo.TYPE_HDMI || dev.type == AudioDeviceInfo.TYPE_HDMI_ARC ||
                    dev.type == AudioDeviceInfo.TYPE_HDMI_EARC
                if (!hdmi) continue
                for (enc in dev.encodings) PASSTHROUGH[enc]?.let { codecs += it }
                dev.channelCounts.maxOrNull()?.let { if (it >= 6) channels = maxOf(channels, minOf(it, 8)) }
            }
            // The mixer path for the current route: what AudioTrack would pass through untouched (some boxes list no
            // encodings per device).
            val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
            for ((enc, name) in listOf(AudioFormat.ENCODING_AC3 to "ac3", AudioFormat.ENCODING_E_AC3 to "eac3")) {
                if (name in codecs) continue
                val fmt = AudioFormat.Builder().setEncoding(enc).setSampleRate(48000).setChannelMask(AudioFormat.CHANNEL_OUT_5POINT1).build()
                @Suppress("DEPRECATION")
                if (AudioTrack.isDirectPlaybackSupported(fmt, attrs)) codecs += name
            }
        } catch (e: Exception) {
            Log.d(TAG, "audio outputs: ${e.message}")
        }
        if ("ac3" in codecs || "eac3" in codecs) channels = maxOf(channels, 6)
        return Output(displayHdr(ctx), codecs, channels)
    }
}
