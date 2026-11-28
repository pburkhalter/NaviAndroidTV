package ch.pburkhalter.navitv.player

import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaTrack
import ch.pburkhalter.navitv.core.PlayMethod
import ch.pburkhalter.navitv.core.PlaybackSource
import ch.pburkhalter.navitv.core.StreamFacts
import ch.pburkhalter.navitv.core.TranscodeReason
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Locale

/** The player menu's rules: languages, track labels, the tracks a stream starts with, quality, speed, picture, Info. */
class PlayerMenuTest {
    private val fields = listOf("texts", "fallback", "language")
    private val saved = HashMap<String, Any?>()

    /** German texts and locale (the owner's), restored afterwards; tests run in the module directory. */
    @Before fun german() {
        val o = JSONObject(File("src/main/assets/i18n/de.json").readText())
        val texts = HashMap<String, String>()
        for (k in o.keys()) texts[k] = o.getString(k)
        for (f in fields) {
            val field = I18n::class.java.getDeclaredField(f).apply { isAccessible = true }
            saved[f] = field.get(null)
            field.set(null, if (f == "language") "de" else texts)
        }
    }

    @After fun restore() {
        for (f in fields) I18n::class.java.getDeclaredField(f).apply { isAccessible = true }.set(null, saved[f])
    }

    private fun track(i: Int, lang: String?, codec: String? = null, channels: Int = 0, default: Boolean = false, forced: Boolean = false,
                      sdh: Boolean = false, external: Boolean = false, picture: Boolean = false, title: String? = null) =
        MediaTrack(i, "label $i", lang, default, codec, channels, forced, sdh, external, picture, title)

    private fun src(
        audio: List<MediaTrack> = emptyList(), subs: List<MediaTrack> = emptyList(), audioIndex: Int? = audio.firstOrNull { it.isDefault }?.index,
        subtitleIndex: Int? = -1, method: PlayMethod = PlayMethod.DIRECT_PLAY, external: Map<Int, String> = subs.filter { !it.picture }.associate { it.index to "u${it.index}" },
        facts: StreamFacts? = null, width: Int = 0, height: Int = 0, hdr: String? = null,
    ) = PlaybackSource("i", "http://s/v", emptyMap(), method, 0, 600_000, "Film", audioTracks = audio, subtitleTracks = subs,
        audioIndex = audioIndex, subtitleIndex = subtitleIndex, subtitles = external, facts = facts, width = width, height = height, hdr = hdr)

    // ---- languages and labels ----

    @Test fun languages() {
        assertEquals("deu", Langs.norm("ger"))
        assertEquals("deu", Langs.norm("de"))
        assertEquals("deu", Langs.norm("de-CH"))
        assertEquals("fra", Langs.norm("fre"))
        assertNull(Langs.norm("und"))
        assertNull(Langs.norm(""))
        assertTrue(Langs.same("eng", "en"))
        assertFalse(Langs.same(null, null))
        assertEquals("Deutsch", Langs.name("ger", Locale.GERMAN))
        assertEquals("Englisch", Langs.name("eng", Locale.GERMAN))
        assertEquals("Französisch", Langs.name("fr", Locale.GERMAN))
        assertNull(Langs.name("qqq", Locale.GERMAN))
    }

    @Test fun trackLabels() {
        assertEquals("Deutsch · E-AC3 · 5.1", PlayerText.audio(track(1, "ger", "eac3", 6), 1))
        assertEquals("Englisch · AAC · Stereo · Kommentar", PlayerText.audio(track(2, "eng", "aac", 2, title = "Director's Commentary"), 2))
        assertEquals("Spur 3 · DTS · 7.1", PlayerText.audio(track(3, null, "dts", 8), 3))
        // A library without facts keeps its own wording.
        assertEquals("label 4", PlayerText.audio(track(4, "ger"), 4))
        assertEquals("Englisch · Erzwungen · Extern", PlayerText.subtitle(track(5, "eng", "subrip", forced = true, external = true), 1))
        assertEquals("Deutsch · SDH", PlayerText.subtitle(track(6, "ger", "subrip", sdh = true), 2))
        assertEquals("Deutsch · Bilduntertitel", PlayerText.subtitle(track(7, "ger", "pgssub", picture = true), 3))
        assertEquals("Spur 2", PlayerText.local("und", 2))
        assertEquals("Italienisch", PlayerText.local("it", 1))
    }

    @Test fun speedDelayQualityPicture() {
        assertEquals(listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f), Speeds.ALL.toList())
        assertEquals("Normal", PlayerText.speed(1f))
        assertEquals("0,5×", PlayerText.speed(0.5f))
        assertEquals("1,25×", PlayerText.speed(1.25f))
        assertEquals("2×", PlayerText.speed(2f))
        assertEquals("0 s", PlayerText.delay(0))
        assertEquals("+0,25 s", PlayerText.delay(250))
        assertEquals("−1,5 s", PlayerText.delay(-1500))
        assertEquals("+2 s", PlayerText.delay(2000))
        assertEquals("Höchstens 10 Mbit/s", PlayerText.quality(10_000_000))
        assertEquals("Original (Direktwiedergabe)", PlayerText.quality(Quality.ORIGINAL))
        assertEquals("Füllen", PlayerText.fit(Fit.FILL))
        assertEquals("Gross", PlayerText.subtitleSize("large"))
        assertEquals("Halbtransparent", PlayerText.subtitleBackground("box"))
    }

    @Test fun qualityAsksTheServerForALimit() {
        // Only the steps below the file's bit rate change anything.
        assertEquals(listOf(Quality.ORIGINAL, Quality.AUTO, 10_000_000, 6_000_000, 4_000_000, 2_000_000), Quality.options(12_000_000))
        assertEquals(2 + Quality.STEPS.size, Quality.options(0).size)
        assertEquals(Quality.UNLIMITED, Quality.maxBitrate(Quality.ORIGINAL, 60_000_000))
        assertEquals(60_000_000, Quality.maxBitrate(Quality.AUTO, 60_000_000))
        assertEquals(6_000_000, Quality.maxBitrate(6_000_000, 60_000_000))
    }

    @Test fun pictureSizes() {
        fun s(f: Fit, vw: Int, vh: Int) = Fit.width(f.size(vw, vh, 1920, 1080)) to Fit.height(f.size(vw, vh, 1920, 1080))
        assertEquals(1920 to 800, s(Fit.FIT, 1920, 800))
        assertEquals(1440 to 1080, s(Fit.FIT, 640, 480))
        assertEquals(1920 to 1440, s(Fit.FILL, 640, 480))
        assertEquals(2592 to 1080, s(Fit.FILL, 1920, 800))
        assertEquals(1920 to 1080, s(Fit.STRETCH, 640, 480))
    }

    // ---- the tracks a stream starts with ----

    private val ger = track(1, "ger", "ac3", 6, default = true)
    private val eng = track(2, "eng", "aac", 2)
    private val engComment = track(3, "eng", "aac", 2, title = "Commentary")
    private val subGer = track(10, "ger", "subrip")
    private val subGerPgs = track(11, "ger", "pgssub", picture = true, default = true)
    private val subEngForced = track(12, "eng", "subrip", forced = true)
    private val subGerForced = track(13, "ger", "subrip", forced = true)
    private val subEng = track(14, "eng", "subrip")

    @Test fun audioByLanguage() {
        val s = src(audio = listOf(ger, engComment, eng))
        assertEquals(1, Tracks.choose(s, TrackPrefs(), null, "de").audio)
        // English preferred: the English track, never the commentary.
        assertEquals(2, Tracks.choose(s, TrackPrefs(audioLanguage = "en"), null, "de").audio)
        // A language the file lacks: the server's choice.
        assertEquals(1, Tracks.choose(s, TrackPrefs(audioLanguage = "fr"), null, "de").audio)
        // The series remembers English (only with perSeries).
        val memo = SeriesChoice("eng", null)
        assertEquals(2, Tracks.choose(s, TrackPrefs(), memo, "de").audio)
        assertEquals(1, Tracks.choose(s, TrackPrefs(perSeries = false), memo, "de").audio)
    }

    @Test fun subtitleModes() {
        val s = src(audio = listOf(ger, eng), subs = listOf(subGerPgs, subGer, subEngForced, subGerForced, subEng), subtitleIndex = 11)
        assertEquals(11, Tracks.choose(s, TrackPrefs(subtitleMode = "default"), null, "de").subtitle)
        assertEquals(-1, Tracks.choose(s, TrackPrefs(subtitleMode = "off"), null, "de").subtitle)
        // Always: the subtitle language (Navi's when empty), text before picture, not a forced one.
        assertEquals(10, Tracks.choose(s, TrackPrefs(subtitleMode = "always"), null, "de").subtitle)
        assertEquals(14, Tracks.choose(s, TrackPrefs(subtitleMode = "always", subtitleLanguage = "en"), null, "de").subtitle)
        assertEquals(11, Tracks.choose(s, TrackPrefs(subtitleMode = "always", subtitleLanguage = "ja"), null, "de").subtitle)
        // Forced only: a forced track in the audio's language (German audio → the German forced one).
        assertEquals(13, Tracks.choose(s, TrackPrefs(subtitleMode = "forced"), null, "fr").subtitle)
        val english = Tracks.choose(s, TrackPrefs(audioLanguage = "en", subtitleMode = "forced"), null, "fr")
        assertEquals(2, english.audio)
        assertEquals(12, english.subtitle)
        assertEquals(-1, Tracks.choose(src(audio = listOf(ger), subs = listOf(subGer, subEng)), TrackPrefs(subtitleMode = "forced"), null, "fr").subtitle)
    }

    @Test fun seriesRemembersSubtitles() {
        val s = src(audio = listOf(ger, eng), subs = listOf(subGer, subEng), subtitleIndex = 10)
        assertEquals(-1, Tracks.choose(s, TrackPrefs(), SeriesChoice("deu", null, subtitleOff = true), "de").subtitle)
        assertEquals(14, Tracks.choose(s, TrackPrefs(), SeriesChoice(null, "eng"), "de").subtitle)
        // Remembered forced, the file has none: the mode decides.
        assertEquals(10, Tracks.choose(s, TrackPrefs(), SeriesChoice(null, "eng", forced = true), "de").subtitle)
        val r = Tracks.remember(s, 2, 14)
        assertEquals("eng", r.audio)
        assertEquals("eng", r.subtitle)
        assertFalse(r.subtitleOff)
        assertTrue(Tracks.remember(s, 1, -1).subtitleOff)
    }

    @Test fun whenTheChoiceNeedsANewStream() {
        val subs = listOf(subGer, subGerPgs)
        val direct = src(audio = listOf(ger, eng), subs = subs)
        assertFalse(Tracks.needsNewStream(direct, TrackChoice(2, -1)))
        assertFalse(Tracks.needsNewStream(direct, TrackChoice(1, 10)))
        assertTrue(Tracks.needsNewStream(direct, TrackChoice(1, 11)))
        val hls = src(audio = listOf(ger, eng), subs = subs, method = PlayMethod.DIRECT_STREAM, facts = StreamFacts(outContainer = "ts"))
        assertTrue(Tracks.needsNewStream(hls, TrackChoice(2, -1)))
        assertFalse(Tracks.needsNewStream(hls, TrackChoice(1, 10)))
        val staticStream = src(audio = listOf(ger, eng), method = PlayMethod.DIRECT_STREAM, facts = StreamFacts())
        assertFalse(Tracks.needsNewStream(staticStream, TrackChoice(2, -1)))
        // A burnt-in subtitle goes away only with a new stream.
        val burned = src(audio = listOf(ger), subs = subs, subtitleIndex = 11, method = PlayMethod.TRANSCODE)
        assertTrue(Tracks.needsNewStream(burned, TrackChoice(1, 10)))
        assertFalse(Tracks.needsNewStream(burned, TrackChoice(1, 11)))
    }

    @Test fun seriesMemoryKeepsTheLatest() {
        var stored: String? = null
        val m = SeriesMemory({ stored }, { stored = it })
        m.put("s1", SeriesChoice("eng", "deu", forced = true))
        val again = SeriesMemory({ stored }, { stored = it })
        val c = again.get("s1")!!
        assertEquals("eng", c.audio)
        assertEquals("deu", c.subtitle)
        assertTrue(c.forced)
        assertNull(again.get("other"))
        assertNull(again.get(null))
        for (i in 0..SeriesMemory.MAX) again.put("x$i", SeriesChoice("deu", null, subtitleOff = true))
        assertNull(again.get("s1"))
        assertNull(again.get("x0"))
        assertTrue(again.get("x${SeriesMemory.MAX}")!!.subtitleOff)
        assertEquals(SeriesMemory.MAX, JSONObject(stored!!).length())
    }

    @Test fun seriesMemoryReadsItsStoreOnce() {
        // read() runs on a worker before the player needs the memory: the main thread's get() then reads nothing.
        var loads = 0
        val m = SeriesMemory({ loads++; """{"s1":{"a":"eng","n":1}}""" }, {})
        m.read()
        assertEquals("eng", m.get("s1")!!.audio)
        m.read()
        assertEquals(1, loads)
    }

    // ---- speed ----

    @Test fun speedWhilePlaying() {
        val rig = Rig().playing()
        assertTrue(rig.session.setSpeed(1.5f))
        assertEquals(listOf(1.5f), rig.engine.speeds)
        assertEquals(1.5f, rig.session.speed)
        // Back to normal needs a call too.
        assertTrue(rig.session.setSpeed(1f))
        assertEquals(listOf(1.5f, 1f), rig.engine.speeds)
    }

    @Test fun speedPausedOrBeforeTheStartWaits() {
        val rig = Rig()
        rig.session.open(null)
        rig.engine.say { onPrepared() }
        // Kept until it plays: the platform would start a paused player.
        assertTrue(rig.session.setSpeed(2f))
        assertTrue(rig.engine.speeds.isEmpty())
        rig.session.begin(0)
        assertEquals(listOf(2f), rig.engine.speeds)
        rig.session.pause()
        assertTrue(rig.session.setSpeed(0.5f))
        assertEquals(listOf(2f), rig.engine.speeds)
        assertFalse(rig.engine.playing)
        rig.session.resume()
        assertEquals(listOf(2f, 0.5f), rig.engine.speeds)
    }

    @Test fun refusedSpeedKeepsTheOld() {
        val rig = Rig().playing()
        rig.engine.refuseSpeed = true
        assertFalse(rig.session.setSpeed(2f))
        assertEquals(1f, rig.session.speed)
        assertTrue(rig.engine.speeds.isEmpty())
        // Refused at the start of a stream (kept from the stream before): 1× again, nothing else changes.
        val next = Rig()
        next.engine.refuseSpeed = true
        next.session.setSpeed(1.5f)
        next.playing()
        assertEquals(1f, next.session.speed)
        assertTrue(next.engine.playing)
    }

    // ---- episodes, Info ----

    private class Ep(override val id: String) : MediaItem {
        override val title = id
        override val subtitle = ""
        override val overview: String? = null
        override val progress = 0f
        override val remainingMinutes = 0
        override fun image(kind: ImageKind, maxWidth: Int): String? = null
    }

    @Test fun previousEpisode() {
        val l = listOf(Ep("a"), Ep("b"), Ep("c"))
        assertEquals("b", Episodes.before(l, "c")!!.id)
        assertNull(Episodes.before(l, "a"))
        assertNull(Episodes.before(l, "z"))
    }

    @Test fun infoOfATranscode() {
        val dts = track(1, "ger", "dts", 6, default = true)
        val facts = StreamFacts(container = "mkv", bitrate = 6_300_000, videoCodec = "hevc", videoProfile = "Main 10", videoBitDepth = 10,
            videoRange = "DOVIWithEL", sourceWidth = 1920, sourceHeight = 1080, sourceFrameRate = 23.976f, outContainer = "ts",
            outVideoCodec = "h264", outAudioCodec = "aac", outAudioChannels = 2, outBitrate = 8_000_000,
            reasons = linkedSetOf(TranscodeReason.VIDEO_RANGE, TranscodeReason.AUDIO_CODEC))
        val s = src(audio = listOf(dts), subs = listOf(subGer), method = PlayMethod.TRANSCODE, facts = facts, width = 1920, height = 1080)
        val rows = PlayerText.info(s, 1, 10, 1.5f, 10_000_000, 1920, 1080,
            OutputFacts(3840, 2160, 50f, listOf("HDR10", "HLG"), setOf("ac3", "eac3"), 6)).toMap()
        assertEquals("Umwandlung durch den Server", rows["Wiedergabe"])
        assertEquals("HDR-Format, Tonformat", rows["Grund"])
        assertEquals("MKV → TS (HLS)", rows["Container"])
        assertEquals("HEVC Main 10 · 1920×1080 · 10 Bit · Dolby Vision · 23,976 fps → H.264 · 1920×1080 · SDR", rows["Video"])
        assertEquals("Deutsch · DTS · 5.1 → AAC Stereo", rows["Ton"])
        assertEquals("Deutsch", rows["Untertitel"])
        assertEquals("6,3 Mbit/s → 8,0 Mbit/s", rows["Bitrate"])
        assertEquals("Höchstens 10 Mbit/s", rows["Qualität"])
        assertEquals("1,5×", rows["Geschwindigkeit"])
        assertEquals("3840×2160 · 50 Hz · HDR10, HLG", rows["Ausgabe der Box"])
        assertEquals("AC3, E-AC3 · 5.1", rows["Ton-Durchleitung"])
        val plain = PlayerText.info(src(audio = listOf(ger)), 1, -1, 1f, Quality.AUTO, 0, 0, null).toMap()
        assertEquals("Direktwiedergabe", plain["Wiedergabe"])
        assertEquals("Aus", plain["Untertitel"])
        assertFalse(plain.containsKey("Grund"))
        assertFalse(plain.containsKey("Geschwindigkeit"))
    }
}
