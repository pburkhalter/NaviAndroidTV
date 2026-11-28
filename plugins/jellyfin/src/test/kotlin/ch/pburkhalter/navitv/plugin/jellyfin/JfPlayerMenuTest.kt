package ch.pburkhalter.navitv.plugin.jellyfin

import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.TranscodeReason
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the player's menu reads from a resolved stream: track facts, chapters, series/season, the Info's facts. */
class JfPlayerMenuTest {
    private fun item(fixtureName: String, index: Int) = JfParse.items(fixture(fixtureName), BASE)[index]

    @Test fun trackFacts() {
        val info = JSONObject(fixture("playbackinfo_directplay.json"))
        val s = JfPlayback.source(info, item("items_movies.json", 0), BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, false)!!
        val de = s.audioTracks[0]
        assertEquals("ac3", de.codec)
        assertEquals(6, de.channels)
        assertEquals("ger", de.language)
        assertEquals(2, s.audioTracks[1].channels)
        val (srt, pgs, ext) = s.subtitleTracks
        assertFalse(srt.picture)
        assertFalse(srt.external)
        assertEquals("subrip", srt.codec)
        assertTrue(pgs.picture)
        assertEquals("pgssub", pgs.codec)
        assertTrue(ext.external)
        assertFalse(ext.picture)
        // A forced picture track of the transcode fixture.
        val tr = JfPlayback.source(JSONObject(fixture("playbackinfo_transcode.json")), item("episodes.json", 1), BASE, DEVICE,
            emptyMap(), 0, null, null, emptyList(), null, false)!!
        assertTrue(tr.subtitleTracks.single().forced)
        assertTrue(tr.subtitleTracks.single().picture)
    }

    @Test fun factsOfADirectPlay() {
        val info = JSONObject(fixture("playbackinfo_directplay.json"))
        val f = JfPlayback.source(info, item("items_movies.json", 0), BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, false)!!.facts!!
        assertEquals("mkv", f.container)
        assertEquals(12_000_000L, f.bitrate)
        assertEquals("hevc", f.videoCodec)
        assertEquals("Main 10", f.videoProfile)
        assertEquals(10, f.videoBitDepth)
        assertEquals("HDR10", f.videoRange)
        assertEquals(3840, f.sourceWidth)
        assertEquals(23.976025f, f.sourceFrameRate, 0.001f)
        assertNull(f.outContainer)
        assertNull(f.outVideoCodec)
        assertNull(f.outAudioCodec)
        assertEquals(0L, f.outBitrate)
        assertTrue(f.reasons.isEmpty())
    }

    @Test fun factsOfATranscode() {
        val info = JSONObject(fixture("playbackinfo_transcode.json"))
        val s = JfPlayback.source(info, item("episodes.json", 1), BASE, DEVICE, emptyMap(), 0, null, 2, emptyList(), null, false)!!
        val f = s.facts!!
        assertEquals(PlayMethod.TRANSCODE, s.method)
        assertEquals("ts", f.outContainer)
        // The video is encoded (Dolby Vision with EL, a burnt-in subtitle); DTS is not among the stream's audio: AAC.
        assertEquals("h264", f.outVideoCodec)
        assertEquals("aac", f.outAudioCodec)
        assertEquals(2, f.outAudioChannels)
        assertEquals(59_616_000L + 384_000L, f.outBitrate)
        assertEquals(setOf(TranscodeReason.VIDEO_RANGE, TranscodeReason.AUDIO_CODEC, TranscodeReason.SUBTITLE), f.reasons)
    }

    @Test fun factsOfARemux() {
        val info = JSONObject(fixture("playbackinfo_remux.json"))
        val s = JfPlayback.source(info, item("items_movies.json", 1), BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, false)!!
        val f = s.facts!!
        assertEquals(PlayMethod.DIRECT_STREAM, s.method)
        assertEquals(setOf(TranscodeReason.CONTAINER), f.reasons)
        assertNull(f.outVideoCodec)
        assertEquals(0L, f.outBitrate)
    }

    @Test fun chaptersSeriesAndSeason() {
        val o = JSONObject(fixture("episodes.json")).getJSONArray("Items").getJSONObject(1)
        o.put("Chapters", JSONArray()
            .put(JSONObject().put("StartPositionTicks", 0).put("Name", "Anfang").put("ImageTag", "abc"))
            .put(JSONObject().put("StartPositionTicks", 6_000_000_000L)))
        val ep = JfItem.from(o, BASE)
        assertEquals(2, ep.chapters.size)
        assertEquals("Anfang", ep.chapters[0].name)
        assertEquals("$BASE/Items/${ep.id}/Images/Chapter/0?maxWidth=400&quality=80&tag=abc", ep.chapters[0].image)
        assertEquals(600_000L, ep.chapters[1].startMs)
        assertNull(ep.chapters[1].image)
        val info = JSONObject(fixture("playbackinfo_transcode.json"))
        val s = JfPlayback.source(info, ep, BASE, DEVICE, emptyMap(), 0, null, null, emptyList(), null, false)!!
        assertEquals(2, s.chapters.size)
        assertEquals(ep.seriesId, s.seriesId)
        assertEquals(ep.seasonId, s.seasonId)
        // Card lists never ask for chapters.
        assertTrue(item("items_movies.json", 0).chapters.isEmpty())
    }

    @Test fun deviceWithALowerBitrate() {
        val d = boxDevice.withMaxBitrate(4_000_000)
        assertEquals(4_000_000, d.maxBitrate)
        assertEquals(boxDevice.videoCodecs, d.videoCodecs)
        assertEquals(4_000_000, JfPlayback.deviceProfile(d).getInt("MaxStreamingBitrate"))
        assertEquals(4_000_000, JfPlayback.playbackInfoBody(USER, d, JfPlayback.deviceProfile(d), 0, null, null).getInt("MaxStreamingBitrate"))
    }
}
