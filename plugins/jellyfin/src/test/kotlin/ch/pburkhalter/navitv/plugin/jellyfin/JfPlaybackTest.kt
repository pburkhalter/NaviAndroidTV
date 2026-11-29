package ch.pburkhalter.navitv.plugin.jellyfin

import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaSegment
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackDevice
import ch.pburkhalter.navitv.core.PlaybackEvent
import ch.pburkhalter.navitv.core.PlaybackFallback
import ch.pburkhalter.navitv.core.PlaybackReport
import ch.pburkhalter.navitv.core.VideoCodecCaps
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JfPlaybackTest {
    private val profile = JfPlayback.deviceProfile(boxDevice)

    private fun JSONArray.objs() = (0 until length()).map { getJSONObject(it) }

    private fun direct(container: String) = profile.getJSONArray("DirectPlayProfiles").objs().single { it.getString("Container") == container }

    private fun codec(c: String) = profile.getJSONArray("CodecProfiles").objs().single { it.getString("Codec") == c }

    private fun JSONObject.cond(property: String) = getJSONArray("Conditions").objs().single { it.getString("Property") == property }

    @Test fun directPlayProfilesIntersectContainerAndBox() {
        val mkv = direct("mkv,matroska")
        assertEquals("Video", mkv.getString("Type"))
        assertEquals("h264,hevc,mpeg2video,vp9", mkv.getString("VideoCodec"))
        // The box's MKV reader has no AC3/E-AC3: those MKVs are remuxed into HLS (the TS reader takes them).
        assertEquals("aac,flac,mp3,opus,vorbis", mkv.getString("AudioCodec"))
        val ts = direct("ts,mpegts,m2ts")
        assertTrue(ts.getString("AudioCodec").split(",").containsAll(listOf("ac3", "eac3")))
        val webm = direct("webm")
        assertEquals("vp9", webm.getString("VideoCodec"))
        assertEquals("opus,vorbis", webm.getString("AudioCodec"))
        val mp4 = direct("mp4")
        assertEquals("h264,hevc,mpeg2video,vp9", mp4.getString("VideoCodec"))
        assertFalse(mp4.getString("AudioCodec").contains("vorbis"))
        assertEquals("h264,hevc,mpeg2video", direct("ts,mpegts,m2ts").getString("VideoCodec"))
        assertEquals(6, profile.getJSONArray("DirectPlayProfiles").length())
    }

    @Test fun hlsTranscodingProfile() {
        val t = profile.getJSONArray("TranscodingProfiles").objs().single()
        assertEquals("ts", t.getString("Container"))
        assertEquals("hls", t.getString("Protocol"))
        assertEquals("Video", t.getString("Type"))
        assertEquals("Streaming", t.getString("Context"))
        assertEquals("h264", t.getString("VideoCodec"))
        assertEquals("aac,ac3,eac3,mp3", t.getString("AudioCodec"))
        assertEquals("2", t.getString("MaxAudioChannels"))
        assertTrue(t.getBoolean("BreakOnNonKeyFrames"))
        // Opened by plugins.jellyfin.hlsVideoCodecs once HEVC in TS is tested on the box.
        val hevc = JfPlayback.deviceProfile(boxDevice, listOf("h264", "hevc")).getJSONArray("TranscodingProfiles").getJSONObject(0)
        assertEquals("h264,hevc", hevc.getString("VideoCodec"))
        // A codec the box lacks never goes into the stream.
        val av1 = JfPlayback.deviceProfile(boxDevice, listOf("av1", "h264")).getJSONArray("TranscodingProfiles").getJSONObject(0)
        assertEquals("h264", av1.getString("VideoCodec"))
    }

    @Test fun codecLimits() {
        val hevc = codec("hevc")
        assertEquals("Video", hevc.getString("Type"))
        assertEquals("3840", hevc.cond("Width").getString("Value"))
        assertEquals("LessThanEqual", hevc.cond("Width").getString("Condition"))
        assertEquals("2160", hevc.cond("Height").getString("Value"))
        assertEquals("10", hevc.cond("VideoBitDepth").getString("Value"))
        assertFalse(hevc.cond("Width").getBoolean("IsRequired"))
        val ranges = hevc.cond("VideoRangeType")
        assertEquals("EqualsAny", ranges.getString("Condition"))
        val r = ranges.getString("Value").split('|')
        assertTrue(r.containsAll(listOf("SDR", "HDR10", "HDR10Plus", "HLG", "DOVIWithHDR10", "DOVIWithHLG", "DOVIWithSDR")))
        // No Dolby Vision decoder: profile 5 (no fallback layer) and dual-layer files go to the server.
        assertFalse("DOVI" in r)
        assertFalse("DOVIWithEL" in r)
        val h264 = codec("h264")
        assertEquals("8", h264.cond("VideoBitDepth").getString("Value"))
        assertEquals("SDR", h264.cond("VideoRangeType").getString("Value"))
    }

    @Test fun sdrBoxGetsSdrOnly() {
        val sdr = PlaybackDevice("SDR", setOf("h264", "hevc"), setOf("aac"), setOf("mkv"), 1920, 1080)
        val hevc = JfPlayback.deviceProfile(sdr).getJSONArray("CodecProfiles").objs().single { it.getString("Codec") == "hevc" }
        assertEquals("SDR|DOVIWithSDR", hevc.cond("VideoRangeType").getString("Value"))
        assertEquals("1920", hevc.cond("Width").getString("Value"))
        assertEquals("1", JfPlayback.deviceProfile(sdr).getJSONArray("DirectPlayProfiles").length().toString())
    }

    @Test fun subtitlesExternalSrtOrBurnIn() {
        val subs = profile.getJSONArray("SubtitleProfiles").objs()
        assertEquals("srt", subs[0].getString("Format"))
        assertEquals("External", subs[0].getString("Method"))
        assertEquals("Encode", subs.single { it.getString("Format") == "pgssub" }.getString("Method"))
        assertEquals("Encode", subs.single { it.getString("Format") == "dvdsub" }.getString("Method"))
        assertEquals(60_000_000, profile.getInt("MaxStaticBitrate"))
        assertEquals(60_000_000, profile.getInt("MaxStreamingBitrate"))
    }

    @Test fun playbackInfoBody() {
        val b = JfPlayback.playbackInfoBody(USER, boxDevice, profile, 23_400_000_000L, audioIndex = 2, subtitleIndex = -1)
        assertEquals(USER, b.getString("UserId"))
        assertEquals(23_400_000_000L, b.getLong("StartTimeTicks"))
        assertEquals(2, b.getInt("AudioStreamIndex"))
        assertEquals(-1, b.getInt("SubtitleStreamIndex"))
        assertEquals(2, b.getInt("MaxAudioChannels"))
        assertEquals(60_000_000, b.getInt("MaxStreamingBitrate"))
        assertTrue(b.getBoolean("EnableDirectPlay"))
        assertTrue(b.getBoolean("EnableTranscoding"))
        assertTrue(b.has("DeviceProfile"))
        val server = JfPlayback.playbackInfoBody(USER, boxDevice, profile, 0, null, null)
        assertFalse(server.has("AudioStreamIndex"))
        assertFalse(server.has("SubtitleStreamIndex"))
    }

    @Test fun aFallbackTurnsOffDirectPlayThenEveryCopy() {
        val switches = listOf("EnableDirectPlay", "EnableDirectStream", "AllowVideoStreamCopy", "AllowAudioStreamCopy")
        val normal = JfPlayback.playbackInfoBody(USER, boxDevice, profile, 0, 1, -1)
        for (k in switches + "EnableTranscoding") assertTrue(k, normal.getBoolean(k))
        // First a server stream that copies what fits (a remux into HLS) …
        val remux = JfPlayback.playbackInfoBody(USER, boxDevice, profile, 23_400_000_000L, 1, 3, PlaybackFallback.REMUX)
        assertFalse(remux.getBoolean("EnableDirectPlay"))
        assertFalse(remux.getBoolean("EnableDirectStream"))
        assertTrue(remux.getBoolean("AllowVideoStreamCopy"))
        assertTrue(remux.getBoolean("AllowAudioStreamCopy"))
        assertTrue(remux.getBoolean("EnableTranscoding"))
        // … at the same place, with the same tracks and profile.
        assertEquals(23_400_000_000L, remux.getLong("StartTimeTicks"))
        assertEquals(1, remux.getInt("AudioStreamIndex"))
        assertEquals(3, remux.getInt("SubtitleStreamIndex"))
        assertEquals(profile.toString(), remux.getJSONObject("DeviceProfile").toString())
        // … then everything encoded.
        val encode = JfPlayback.playbackInfoBody(USER, boxDevice, profile, 0, 1, 3, PlaybackFallback.TRANSCODE)
        for (k in switches) assertFalse(k, encode.getBoolean(k))
        assertTrue(encode.getBoolean("EnableTranscoding"))
    }

    @Test fun aFallbackTakesOnlyTheServersStream() {
        // A server that still offers the file after EnableDirectPlay=false is not believed: the file did not play.
        val info = JSONObject(fixture("playbackinfo_directplay.json"))
        val ms = info.getJSONArray("MediaSources").getJSONObject(0)
        ms.put("TranscodingUrl", "/videos/a0000000000000000000000000000001/master.m3u8?MediaSourceId=a0000000000000000000000000000001" +
            "&VideoCodec=h264&AudioCodec=ac3,eac3&ApiKey=not-a-real-token")
        val movie = item("items_movies.json", 0)
        fun play(f: PlaybackFallback) = JfPlayback.source(info, movie, BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, false, fallback = f)
        assertEquals(PlayMethod.DIRECT_PLAY, play(PlaybackFallback.NONE)!!.method)
        val remux = play(PlaybackFallback.REMUX)!!
        // No reason named: Navi cannot tell a copy from an encode, so it counts as a transcode.
        assertEquals(PlayMethod.TRANSCODE, remux.method)
        assertTrue(remux.url.startsWith("$BASE/videos/a0000000000000000000000000000001/master.m3u8?"))
        assertFalse(remux.url.contains("StreamCopy"))
        assertFalse(remux.url.contains("ApiKey"))
        // The last step says "copy nothing" itself; a server that said it already keeps its URL.
        assertTrue(play(PlaybackFallback.TRANSCODE)!!.url.endsWith("&AudioCodec=ac3,eac3&allowVideoStreamCopy=false&allowAudioStreamCopy=false"))
        ms.put("TranscodingUrl", ms.getString("TranscodingUrl") + "&allowVideoStreamCopy=false&allowAudioStreamCopy=false")
        assertEquals(1, Regex("allowVideoStreamCopy").findAll(play(PlaybackFallback.TRANSCODE)!!.url).count())
        // Without a server stream there is nothing to fall back to.
        ms.remove("TranscodingUrl")
        assertNull(play(PlaybackFallback.REMUX))
        assertEquals(PlayMethod.DIRECT_PLAY, play(PlaybackFallback.NONE)!!.method)
    }

    @Test fun aRemuxStaysARemuxAfterAFallback() {
        val info = JSONObject(fixture("playbackinfo_remux.json"))
        val s = JfPlayback.source(info, item("items_movies.json", 1), BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, false,
            fallback = PlaybackFallback.REMUX)!!
        assertEquals(PlayMethod.DIRECT_STREAM, s.method)
        assertEquals(listOf("ContainerNotSupported"), JfPlayback.transcodeReasons(s.url))
        assertEquals(listOf("VideoRangeTypeNotSupported", "AudioCodecNotSupported", "SubtitleCodecNotSupported"),
            JfPlayback.transcodeReasons(JSONObject(fixture("playbackinfo_transcode.json")).getJSONArray("MediaSources").getJSONObject(0).getString("TranscodingUrl")))
        assertTrue(JfPlayback.transcodeReasons("http://h/master.m3u8?VideoCodec=h264").isEmpty())
    }

    private fun item(fixtureName: String, index: Int) = JfParse.items(fixture(fixtureName), BASE)[index]

    @Test fun directPlay() {
        val info = JSONObject(fixture("playbackinfo_directplay.json"))
        val movie = item("items_movies.json", 0)
        val headers = mapOf("Authorization" to "MediaBrowser Token=\"x\"")
        val segs = listOf(MediaSegment("intro", 0, 1000))
        val s = JfPlayback.source(info, movie, BASE, DEVICE, headers, 1_000L, null, null, segs, null, tokenInUrl = false)!!
        assertEquals(PlayMethod.DIRECT_PLAY, s.method)
        val r = Req("GET", s.url, emptyMap(), null)
        assertEquals("/Videos/a0000000000000000000000000000001/stream", r.path)
        assertEquals("true", r.params["static"])
        assertEquals("a0000000000000000000000000000001", r.params["mediaSourceId"])
        assertEquals("9f8e7d6c5b4a39281706f5e4d3c2b1a0", r.params["playSessionId"])
        assertEquals(DEVICE, r.params["deviceId"])
        assertEquals("5f2c0a9e1b7d4c3a8e6f0b1d2c3a4e5f", r.params["tag"])
        assertEquals(headers, s.headers)
        assertEquals(1_000L, s.startMs)
        assertEquals(9_360_000L, s.durationMs)
        assertEquals("Das Leuchtfeuer", s.title)
        assertEquals("9f8e7d6c5b4a39281706f5e4d3c2b1a0", s.sessionId)
        assertEquals("a0000000000000000000000000000001", s.mediaSourceId)
        assertEquals(listOf(1, 2), s.audioTracks.map { it.index })
        assertEquals("Deutsch - Dolby Digital - 5.1 - Standard", s.audioTracks[0].label)
        assertEquals("ger", s.audioTracks[0].language)
        assertTrue(s.audioTracks[0].isDefault)
        assertEquals(1, s.audioIndex)
        assertEquals(-1, s.subtitleIndex)
        assertEquals(listOf(3, 4, 5), s.subtitleTracks.map { it.index })
        // Text tracks (embedded and external) as SRT without a token; the picture track only by burn-in.
        assertEquals(setOf(3, 5), s.subtitles.keys)
        assertEquals("$BASE/Videos/a0000000000000000000000000000001/a0000000000000000000000000000001/Subtitles/3/Stream.srt", s.subtitles[3])
        assertFalse(s.subtitles.values.any { it.contains("ApiKey") })
        assertEquals(segs, s.segments)
        assertNotNull(s.image)
    }

    @Test fun transcodeUsesTheServersHlsUrlWithoutToken() {
        val info = JSONObject(fixture("playbackinfo_transcode.json"))
        val ep = item("episodes.json", 1)
        val next = item("episodes.json", 2)
        val s = JfPlayback.source(info, ep, BASE, DEVICE, emptyMap(), 734_400L, null, 2, emptyList(), next, tokenInUrl = false)!!
        assertEquals(PlayMethod.TRANSCODE, s.method)
        assertTrue(s.url.startsWith("$BASE/videos/d0000000000000000000000000000102/master.m3u8?DeviceId="))
        assertFalse(s.url.contains("ApiKey"))
        assertFalse(s.url.contains("not-a-real-token"))
        assertTrue(s.url.contains("&PlaySessionId=55aa66bb77cc88dd99ee00ff11223344&SubtitleStreamIndex=2&"))
        assertEquals(2, s.subtitleIndex)
        assertTrue(s.subtitles.isEmpty())
        assertEquals("Nebelhorn", s.title)
        assertEquals("Hafenstadt", s.subtitle)
        assertEquals(next, s.next)
        assertEquals(3_060_000L, s.durationMs)
        // The escape hatch keeps the server's URL as it is.
        val kept = JfPlayback.source(info, ep, BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, tokenInUrl = true)!!
        assertTrue(kept.url.contains("ApiKey=not-a-real-token"))
        // Server default subtitle (forced track 2) when the person chose none.
        assertEquals(2, kept.subtitleIndex)
    }

    @Test fun containerOnlyIsARemux() {
        val info = JSONObject(fixture("playbackinfo_remux.json"))
        val s = JfPlayback.source(info, item("items_movies.json", 1), BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, false)!!
        assertEquals(PlayMethod.DIRECT_STREAM, s.method)
        assertFalse(s.url.contains("api_key"))
        assertTrue(s.url.endsWith("&TranscodeReasons=ContainerNotSupported"))
    }

    @Test fun directStreamWithoutDirectPlay() {
        val info = JSONObject(fixture("playbackinfo_directplay.json"))
        info.getJSONArray("MediaSources").getJSONObject(0).put("SupportsDirectPlay", false)
        val s = JfPlayback.source(info, item("items_movies.json", 0), BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, false)!!
        assertEquals(PlayMethod.DIRECT_STREAM, s.method)
        assertTrue(s.url.contains("/stream?static=true"))
    }

    @Test fun noCompatibleStream() {
        val info = JSONObject(fixture("playbackinfo_error.json"))
        assertNull(JfPlayback.source(info, item("items_movies.json", 0), BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, false))
        val none = JSONObject(fixture("playbackinfo_directplay.json"))
        none.getJSONArray("MediaSources").getJSONObject(0).put("SupportsDirectPlay", false).put("SupportsDirectStream", false)
        assertNull(JfPlayback.source(none, item("items_movies.json", 0), BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, false))
    }

    @Test fun withoutToken() {
        assertEquals("http://h/a?b=1&c=2", JfPlayback.withoutToken("http://h/a?b=1&ApiKey=x&c=2"))
        assertEquals("http://h/a?b=1", JfPlayback.withoutToken("http://h/a?b=1&api_key=x"))
        assertEquals("http://h/a", JfPlayback.withoutToken("http://h/a?API_KEY=x"))
        assertEquals("http://h/a", JfPlayback.withoutToken("http://h/a"))
    }

    @Test fun reports() {
        val info = JSONObject(fixture("playbackinfo_directplay.json"))
        val src = JfPlayback.source(info, item("items_movies.json", 0), BASE, DEVICE, emptyMap(), 0, 2, 3, emptyList(), null, false)!!
        val (startPath, start) = JfPlayback.report(PlaybackReport(PlaybackEvent.START, src, 1_500L, paused = false))
        assertEquals("/Sessions/Playing", startPath)
        assertEquals("a0000000000000000000000000000001", start.getString("ItemId"))
        assertEquals("a0000000000000000000000000000001", start.getString("MediaSourceId"))
        assertEquals("9f8e7d6c5b4a39281706f5e4d3c2b1a0", start.getString("PlaySessionId"))
        assertEquals(15_000_000L, start.getLong("PositionTicks"))
        assertEquals("DirectPlay", start.getString("PlayMethod"))
        assertEquals(2, start.getInt("AudioStreamIndex"))
        assertEquals(3, start.getInt("SubtitleStreamIndex"))
        assertFalse(start.getBoolean("IsPaused"))
        assertTrue(start.getBoolean("CanSeek"))
        val (pausePath, pause) = JfPlayback.report(PlaybackReport(PlaybackEvent.PAUSE, src, 60_000L, paused = false))
        assertEquals("/Sessions/Playing/Progress", pausePath)
        assertTrue(pause.getBoolean("IsPaused"))
        val (_, progress) = JfPlayback.report(PlaybackReport(PlaybackEvent.PROGRESS, src, 70_000L, paused = true))
        assertTrue(progress.getBoolean("IsPaused"))
        val (_, resume) = JfPlayback.report(PlaybackReport(PlaybackEvent.RESUME, src, 70_000L, paused = true))
        assertFalse(resume.getBoolean("IsPaused"))
        val (stopPath, stop) = JfPlayback.report(PlaybackReport(PlaybackEvent.STOP, src, 9_000_000L, paused = false))
        assertEquals("/Sessions/Playing/Stopped", stopPath)
        assertEquals(90_000_000_000L, stop.getLong("PositionTicks"))
        assertFalse(stop.getBoolean("Failed"))
        assertFalse(stop.has("PlayMethod"))
        assertFalse(stop.has("AudioStreamIndex"))
        // A stop after a playback error tells the server to leave the play state alone.
        val (_, failed) = JfPlayback.report(PlaybackReport(PlaybackEvent.STOP, src, 0L, paused = false, failed = true))
        assertTrue(failed.getBoolean("Failed"))
    }

    @Test fun reportsTheTracksThePlayerSwitchedTo() {
        val info = JSONObject(fixture("playbackinfo_directplay.json"))
        val src = JfPlayback.source(info, item("items_movies.json", 0), BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, false)!!
        // As resolved: the server's default audio, no subtitles.
        val (_, resolved) = JfPlayback.report(PlaybackReport(PlaybackEvent.PROGRESS, src, 10_000L, false))
        assertEquals(1, resolved.getInt("AudioStreamIndex"))
        assertEquals(-1, resolved.getInt("SubtitleStreamIndex"))
        // Switched locally in the direct-played file: English audio, the German SRT.
        val (_, switched) = JfPlayback.report(PlaybackReport(PlaybackEvent.PROGRESS, src, 20_000L, false, audioIndex = 2, subtitleIndex = 3))
        assertEquals(2, switched.getInt("AudioStreamIndex"))
        assertEquals(3, switched.getInt("SubtitleStreamIndex"))
        // Subtitles switched off again.
        val withSub = JfPlayback.source(info, item("items_movies.json", 0), BASE, DEVICE, emptyMap(), 0, null, 3, emptyList(), null, false)!!
        val (_, off) = JfPlayback.report(PlaybackReport(PlaybackEvent.PAUSE, withSub, 30_000L, true, subtitleIndex = -1))
        assertEquals(-1, off.getInt("SubtitleStreamIndex"))
        assertEquals(1, off.getInt("AudioStreamIndex"))
        val (stopPath, stop) = JfPlayback.report(PlaybackReport(PlaybackEvent.STOP, src, 40_000L, false, audioIndex = 2, subtitleIndex = 3))
        assertEquals("/Sessions/Playing/Stopped", stopPath)
        assertFalse(stop.has("SubtitleStreamIndex"))
    }

    /** The box as the player measures it: one hardware decoder per codec, 5.1 out over HDMI. */
    private val measured = PlaybackDevice(
        name = "Navi (box)",
        videoCodecs = setOf("h264", "hevc", "vp9"),
        audioCodecs = setOf("aac", "mp3", "ac3", "eac3"),
        containers = setOf("mkv", "mp4", "ts"),
        maxWidth = 3840, maxHeight = 2160, hdr = setOf("hdr10"), maxAudioChannels = 6,
        video = listOf(
            VideoCodecCaps("h264", 1920, 1088, tenBit = false, profiles = setOf("high", "main", "baseline"), level = 42),
            VideoCodecCaps("hevc", 3840, 2160, tenBit = true, hdr = setOf("hdr10", "hlg"), profiles = setOf("main", "main 10"), level = 153),
            VideoCodecCaps("vp9", 3840, 2160, tenBit = false),
        ),
    )

    @Test fun perCodecLimitsFromTheDecoders() {
        val p = JfPlayback.deviceProfile(measured)
        fun codec(c: String) = p.getJSONArray("CodecProfiles").objs().single { it.getString("Codec") == c }
        val h264 = codec("h264")
        assertEquals("1920", h264.cond("Width").getString("Value"))
        assertEquals("1088", h264.cond("Height").getString("Value"))
        assertEquals("8", h264.cond("VideoBitDepth").getString("Value"))
        assertEquals("baseline|high|main", h264.cond("VideoProfile").getString("Value"))
        assertEquals("EqualsAny", h264.cond("VideoProfile").getString("Condition"))
        assertEquals("42", h264.cond("VideoLevel").getString("Value"))
        val hevc = codec("hevc")
        assertEquals("3840", hevc.cond("Width").getString("Value"))
        assertEquals("10", hevc.cond("VideoBitDepth").getString("Value"))
        assertEquals("main|main 10", hevc.cond("VideoProfile").getString("Value"))
        assertEquals("153", hevc.cond("VideoLevel").getString("Value"))
        // The decoder knows HLG, the display does not: HDR10 only.
        val ranges = hevc.cond("VideoRangeType").getString("Value").split('|')
        assertTrue("HDR10" in ranges)
        assertFalse("HLG" in ranges)
        // VP9: 8-bit decoder, no HDR named for it, no level condition (Jellyfin's VP9 levels are not Android's).
        val vp9 = codec("vp9")
        assertEquals("8", vp9.cond("VideoBitDepth").getString("Value"))
        assertEquals("SDR", vp9.cond("VideoRangeType").getString("Value"))
        assertFalse(vp9.getJSONArray("Conditions").objs().any { it.getString("Property") == "VideoLevel" })
        // Without measurements per codec: the device-wide limits as before.
        assertFalse(codec("hevc").getJSONArray("Conditions").objs().isEmpty())
        assertFalse(JfPlayback.deviceProfile(boxDevice).getJSONArray("CodecProfiles").objs()
            .any { o -> o.getJSONArray("Conditions").objs().any { it.getString("Property") == "VideoProfile" } })
    }

    @Test fun fiveOneOutputTranscodesAudioToAc3() {
        val t = JfPlayback.deviceProfile(measured).getJSONArray("TranscodingProfiles").getJSONObject(0)
        assertEquals("ac3,eac3,aac,mp3", t.getString("AudioCodec"))
        assertEquals("6", t.getString("MaxAudioChannels"))
        // Stereo out: AAC first, as before.
        assertEquals("aac,ac3,eac3,mp3", JfPlayback.deviceProfile(boxDevice).getJSONArray("TranscodingProfiles").getJSONObject(0).getString("AudioCodec"))
    }

    @Test fun assAndSsaGoOutAsTextNotBurntIn() {
        val subs = profile.getJSONArray("SubtitleProfiles").objs()
        assertEquals(listOf("srt", "ass", "ssa"), subs.filter { it.getString("Method") == "External" }.map { it.getString("Format") })
    }

    @Test fun hdrAsItReachesTheBox() {
        assertEquals("hdr10", JfPlayback.hdrOf("HDR10", setOf("hdr10")))
        assertEquals("hdr10", JfPlayback.hdrOf("HDR10Plus", setOf("hdr10")))
        assertEquals("hdr10plus", JfPlayback.hdrOf("HDR10Plus", setOf("hdr10", "hdr10plus")))
        assertEquals("hlg", JfPlayback.hdrOf("HLG", emptySet()))
        // Dolby Vision without a DV decoder plays its base layer.
        assertEquals("hdr10", JfPlayback.hdrOf("DOVIWithHDR10Plus", setOf("hdr10")))
        assertEquals("dovi", JfPlayback.hdrOf("DOVIWithHDR10", setOf("hdr10", "dovi")))
        assertNull(JfPlayback.hdrOf("DOVIWithSDR", setOf("hdr10")))
        assertNull(JfPlayback.hdrOf("SDR", setOf("hdr10")))
        assertNull(JfPlayback.hdrOf(null, setOf("hdr10")))
    }

    @Test fun streamFactsOfADirectPlay() {
        val info = JSONObject(fixture("playbackinfo_directplay.json"))
        val s = JfPlayback.source(info, item("items_movies.json", 0), BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, false, setOf("hdr10"))!!
        assertEquals(3840, s.width)
        assertEquals(2160, s.height)
        assertEquals(23.976025f, s.frameRate, 0.0001f)
        assertEquals("hdr10", s.hdr)
        assertEquals(MediaKind.MOVIE, s.kind)
        assertEquals("Das Leuchtfeuer", s.title)
        assertEquals("2021", s.subtitle)
        assertNull(s.seriesName)
    }

    @Test fun streamFactsOfAnEncodedVideo() {
        english()
        val info = JSONObject(fixture("playbackinfo_transcode.json"))
        val ms = info.getJSONArray("MediaSources").getJSONObject(0)
        ms.getJSONArray("MediaStreams").getJSONObject(0).put("RealFrameRate", 50.0)
        ms.put("TranscodingUrl", ms.getString("TranscodingUrl") + "&MaxWidth=1280")
        val s = JfPlayback.source(info, item("episodes.json", 1), BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, false, setOf("hdr10"))!!
        // Dolby Vision + burn-in: encoded to H.264 SDR, scaled into MaxWidth, frame rate capped by the URL's MaxFramerate.
        assertEquals(1280, s.width)
        assertEquals(720, s.height)
        assertEquals(23.976025f, s.frameRate, 0.0001f)
        assertNull(s.hdr)
        assertEquals(MediaKind.EPISODE, s.kind)
        assertEquals("Hafenstadt", s.seriesName)
        assertEquals(1, s.seasonNumber)
        assertEquals(2, s.episodeNumber)
    }

    @Test fun audioOnlyTranscodeKeepsTheVideo() {
        val info = JSONObject(fixture("playbackinfo_remux.json"))
        val ms = info.getJSONArray("MediaSources").getJSONObject(0)
        ms.put("TranscodingUrl", ms.getString("TranscodingUrl").replace("TranscodeReasons=ContainerNotSupported", "TranscodeReasons=AudioCodecNotSupported"))
        val s = JfPlayback.source(info, item("items_movies.json", 1), BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, false)!!
        assertEquals(PlayMethod.TRANSCODE, s.method)
        assertTrue(JfPlayback.videoCopied(ms.getJSONArray("MediaStreams").getJSONObject(0), s.method, s.url))
        assertEquals(1280, s.width)
        assertEquals(720, s.height)
    }

    @Test fun textTwinOfAPictureDefault() {
        val info = JSONObject(fixture("playbackinfo_directplay.json"))
        val ms = info.getJSONArray("MediaSources").getJSONObject(0)
        // Default = the English PGS (4); the German SRT (3) is no twin.
        ms.put("DefaultSubtitleStreamIndex", 4)
        assertNull(JfPlayback.textAlternative(info))
        // An English SRT is.
        ms.getJSONArray("MediaStreams").getJSONObject(3).put("Language", "eng")
        assertEquals(3, JfPlayback.textAlternative(info))
        // A forced picture subtitle needs a forced text twin.
        ms.getJSONArray("MediaStreams").getJSONObject(4).put("IsForced", true)
        assertNull(JfPlayback.textAlternative(info))
        // A text default needs no twin; none at all neither.
        ms.put("DefaultSubtitleStreamIndex", 3)
        assertNull(JfPlayback.textAlternative(info))
        ms.put("DefaultSubtitleStreamIndex", -1)
        assertNull(JfPlayback.textAlternative(info))
    }

    @Test fun trickplayTakesTheNarrowestSetFromTheShownWidth() {
        fun set(w: Int) = JSONObject().put("Width", w).put("Height", w * 9 / 16).put("TileWidth", 10).put("TileHeight", 10)
            .put("ThumbnailCount", 312).put("Interval", 10_000)
        val o = JSONObject().put("ms1", JSONObject().put("240", set(240)).put("320", set(320)).put("640", set(640)))
        val t = JfPlayback.trickplay(o, "it1", "ms1", BASE)!!
        assertEquals(320, t.width)
        assertEquals(180, t.height)
        assertEquals(10, t.columns)
        assertEquals(312, t.count)
        assertEquals(10_000L, t.intervalMs)
        assertEquals("$BASE/Videos/it1/Trickplay/320/3.jpg?mediaSourceId=ms1", t.url(3))
        // Only narrower sets: the widest of them; another media source's key: its first set; none or broken: null.
        assertEquals(240, JfPlayback.trickplay(JSONObject().put("ms1", JSONObject().put("120", set(120)).put("240", set(240))), "it1", "ms1", BASE)!!.width)
        assertNotNull(JfPlayback.trickplay(o, "it1", "other", BASE))
        assertNull(JfPlayback.trickplay(null, "it1", "ms1", BASE))
        assertNull(JfPlayback.trickplay(JSONObject().put("ms1", JSONObject().put("320", set(320).put("Interval", 0))), "it1", "ms1", BASE))
    }
}
