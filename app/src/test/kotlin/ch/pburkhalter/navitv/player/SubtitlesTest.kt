package ch.pburkhalter.navitv.player

import ch.pburkhalter.navitv.core.MediaTrack
import ch.pburkhalter.navitv.core.t
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitlesTest {

    private val srt = "﻿1\r\n00:00:01,000 --> 00:00:03,500\r\n<i>Hallo</i>\r\n\r\n" +
        "2\r\n00:00:05,000 --> 00:00:07,000 X1:0\r\n{\\an8}Oben\r\n  zweite Zeile  \r\n\r\n" +
        "3\r\n01:02:03,04 --> 01:02:04,5\r\nSpät\r\n"

    private val vtt = "WEBVTT\n\nNOTE a comment\nthat spans lines\n\nintro\n00:01.000 --> 00:02.000 align:start\nEins\n\n" +
        "00:00:00.500 --> 00:00:01.500\nNull\n\n00:03.000 --> 00:04.000\n<b></b>\n"

    @Test
    fun parsesSubRip() {
        val c = Subtitles.parse(srt)
        assertEquals(3, c.size)
        assertEquals("", c.textAt(999))
        assertEquals("Hallo", c.textAt(1_000))
        assertEquals("Hallo", c.textAt(3_499))
        assertEquals("", c.textAt(3_500))
        assertEquals("Oben\nzweite Zeile", c.textAt(6_000))
        // Hours, and fractions with fewer digits (",04" = 40 ms, ",5" = 500 ms).
        assertEquals("", c.textAt(3_723_039))
        assertEquals("Spät", c.textAt(3_723_040))
        assertEquals("", c.textAt(3_724_500))
    }

    @Test
    fun parsesWebVttSkippingHeadersNotesAndEmptyCuesAndSortsByStart() {
        val c = Subtitles.parse(vtt)
        assertEquals(2, c.size)
        assertEquals("Null", c.textAt(600))
        assertEquals("Eins", c.textAt(1_600))
        assertEquals("", c.textAt(3_500))
    }

    @Test
    fun overlappingCuesShowTogether() {
        val c = Subtitles.parse("00:00:01.000 --> 00:00:05.000\nA\n\n00:00:02.000 --> 00:00:03.000\nB\n")
        assertEquals("A", c.textAt(1_500))
        assertEquals("A\nB", c.textAt(2_500))
        assertEquals("A", c.textAt(3_500))
    }

    @Test
    fun nextChangeIsTheNextCueEdge() {
        val c = Subtitles.parse(srt)
        assertEquals(1_000, c.nextChange(0))
        assertEquals(3_500, c.nextChange(1_000))
        assertEquals(5_000, c.nextChange(3_500))
        assertEquals(7_000, c.nextChange(6_000))
        assertEquals(3_724_500, c.nextChange(3_723_040))
        assertEquals(Long.MAX_VALUE, c.nextChange(3_724_500))
        val overlap = Subtitles.parse("00:00:01.000 --> 00:00:05.000\nA\n\n00:00:02.000 --> 00:00:03.000\nB\n")
        assertEquals(3_000, overlap.nextChange(2_500))
        assertEquals(5_000, overlap.nextChange(3_000))
    }

    @Test
    fun garbageHoldsNoCues() {
        assertEquals(0, Subtitles.parse("").size)
        assertEquals(0, Subtitles.parse("not a subtitle\n\nat all").size)
    }

    @Test
    fun plainDropsMarkupAndBlankLines() {
        assertEquals("a b\nc", Subtitles.plain("<font color=\"red\">a b</font>\n\n {\\i1}c "))
    }
}

class SubtitleControllerTest {
    private class Shown(val text: String, val status: Boolean)

    private val src = source(subs = listOf(MediaTrack(3, "Deutsch"), MediaTrack(4, "English")),
        subtitles = mapOf(3 to "http://server/3.srt", 4 to "http://server/4.vtt"))
    private val rig = Rig(src).playing()
    private val shown = ArrayList<Shown>()
    private val fetched = ArrayList<String>()
    private var answer: Cues? = Subtitles.parse("00:00:01.000 --> 00:00:02.000\nEins\n\n00:00:04.000 --> 00:00:05.000\nZwei\n")
    private var current: PlaybackSession? = rig.session
    private val subs = SubtitleController(rig.timers, { current }, { t, s -> shown += Shown(t, s) }, { shown += Shown("", false) },
        fetch = { url, _ -> fetched += url; answer }, worker = direct)

    @Test
    fun fetchesOncePicksTheCueAndWaitsForTheNextEdge() {
        rig.session.subtitle = 3
        subs.showExternal(3)
        assertEquals(listOf("http://server/3.srt"), fetched)
        assertTrue(shown.first().status) // "loading" first
        rig.timers.advance(0) // the fetch's answer is posted to the main thread
        assertEquals("", shown.last().text)
        rig.engine.pos = 1_010
        rig.timers.advance(1_010)
        assertEquals("Eins", shown.last().text)
        rig.engine.pos = 2_010
        rig.timers.advance(1_000)
        assertEquals("", shown.last().text)
        // Picked again later: from the cache.
        subs.hide()
        subs.showExternal(3)
        assertEquals(1, fetched.size)
    }

    @Test
    fun aFailedFetchTurnsTheSubtitleOffAndSaysSoForAWhile() {
        answer = null
        rig.session.subtitle = 4
        subs.showExternal(4)
        rig.timers.advance(0)
        assertEquals(-1, rig.session.subtitle)
        // Another test may have loaded texts into I18n, so compare with whatever t() gives.
        assertEquals(t("player.subtitles.failed"), shown.last().text)
        assertTrue(shown.last().status)
        rig.timers.advance(4_000)
        assertEquals("", shown.last().text)
    }

    @Test
    fun anAnswerForAnotherItemOrAfterTheEndIsDropped() {
        rig.session.subtitle = 3
        subs.close()
        subs.showExternal(3)
        rig.timers.advance(0)
        assertTrue(shown.none { it.text == "Eins" })
        rig.engine.pos = 1_500
        subs.tick()
        assertTrue(shown.none { it.text == "Eins" })
    }

    @Test
    fun noTimerWhileThePositionStandsStill() {
        rig.session.subtitle = 3
        subs.showExternal(3)
        rig.timers.advance(0)
        rig.session.pause()
        subs.stop()
        subs.tick()
        val before = shown.size
        rig.engine.pos = 1_500
        rig.timers.advance(3_000)
        assertEquals(before, shown.size) // paused: no cue timer runs
        rig.session.resume()
        subs.tick()
        assertEquals("Eins", shown.last().text)
    }

    @Test
    fun inBandCuesShowOnlyWithoutAnExternalSubtitle() {
        subs.onTimedText("<i>Platform</i>")
        assertEquals("Platform", shown.last().text)
        rig.session.subtitle = 3
        subs.showExternal(3)
        rig.timers.advance(0)
        val before = shown.size
        subs.onTimedText("ignored")
        assertEquals(before, shown.size)
    }
}

class MarksTest {
    private val intro = ch.pburkhalter.navitv.core.MediaSegment("Intro", 5_000, 20_000)
    private val outro = ch.pburkhalter.navitv.core.MediaSegment("Outro", 40_000, 52_000)

    @Test
    fun skipShowsDuringTheIntroUntilShortlyBeforeItsEnd() {
        val segs = listOf(intro, outro)
        assertEquals(null, Marks.segmentAt(segs, 4_999))
        assertEquals(intro, Marks.segmentAt(segs, 5_000))
        assertEquals(intro, Marks.segmentAt(segs, 18_499))
        assertEquals(null, Marks.segmentAt(segs, 18_500))
        assertEquals(outro, Marks.segmentAt(segs, 45_000)) // whether its pill shows: [Marks.skippable]
    }

    @Test
    fun typesModesAndTheNextEpisodeDecideWhatMayBeSkipped() {
        assertEquals("outro", Marks.typeOf(ch.pburkhalter.navitv.core.MediaSegment("Credits", 0, 1)))
        assertEquals("preview", Marks.typeOf(ch.pburkhalter.navitv.core.MediaSegment("Preview", 0, 1)))
        assertEquals(null, Marks.typeOf(ch.pburkhalter.navitv.core.MediaSegment("Commercial", 0, 1)))
        val recap = ch.pburkhalter.navitv.core.MediaSegment("Recap", 0, 4_000)
        val preview = ch.pburkhalter.navitv.core.MediaSegment("Preview", 52_000, 60_000)
        val all = listOf(recap, intro, outro, preview)
        fun src(next: Boolean) = ch.pburkhalter.navitv.core.PlaybackSource(itemId = "e1", url = "u", headers = emptyMap(),
            method = ch.pburkhalter.navitv.core.PlayMethod.DIRECT_PLAY, startMs = 0, durationMs = 60_000, title = "Eins", segments = all,
            next = if (next) object : ch.pburkhalter.navitv.core.MediaItem {
                override val id = "e2"; override val title = "Zwei"; override val subtitle = ""; override val overview: String? = null
                override val progress = 0f; override val remainingMinutes = 0
                override fun image(kind: ch.pburkhalter.navitv.core.ImageKind, maxWidth: Int): String? = null
            } else null)
        // A film (no next episode): every part; with a next episode its card takes the credits' place.
        assertEquals(all, Marks.skippable(src(false), { "ask" }, emptySet()))
        assertEquals(listOf(recap, intro, preview), Marks.skippable(src(true), { "ask" }, emptySet()))
        // „Nie“ and Back leave them out.
        assertEquals(listOf(intro, outro, preview), Marks.skippable(src(false), { if (it == "recap") "never" else "auto" }, emptySet()))
        assertEquals(listOf(recap, outro, preview), Marks.skippable(src(false), { "ask" }, setOf(intro.startMs)))
    }

    @Test
    fun nextEpisodeIsOfferedAtTheCreditsElseBeforeTheEnd() {
        val next = object : ch.pburkhalter.navitv.core.MediaItem {
            override val id = "e2"
            override val title = "Zwei"
            override val subtitle = ""
            override val overview: String? = null
            override val progress = 0f
            override val remainingMinutes = 0
            override fun image(kind: ch.pburkhalter.navitv.core.ImageKind, maxWidth: Int): String? = null
        }
        fun src(segs: List<ch.pburkhalter.navitv.core.MediaSegment>, withNext: Boolean = true) = ch.pburkhalter.navitv.core.PlaybackSource(
            itemId = "e1", url = "u", headers = emptyMap(), method = ch.pburkhalter.navitv.core.PlayMethod.DIRECT_PLAY,
            startMs = 0, durationMs = 52_000, title = "Eins", segments = segs, next = if (withNext) next else null)
        assertEquals(40_000, Marks.nextOfferAt(src(listOf(intro, outro)), 52_000))
        assertEquals(37_000, Marks.nextOfferAt(src(listOf(intro)), 52_000))
        assertEquals(10_000, Marks.nextOfferAt(src(emptyList()), 20_000)) // half the length at least
        assertEquals(-1, Marks.nextOfferAt(src(listOf(outro), withNext = false), 52_000))
        assertEquals(-1, Marks.nextOfferAt(src(listOf(outro)), 0))
    }

    @Test
    fun nextDueIsTheNearestEdge() {
        val segs = listOf(intro, outro)
        assertEquals(5_000, Marks.nextDue(segs, 40_000, 0))
        assertEquals(18_500, Marks.nextDue(segs, 40_000, 6_000))
        assertEquals(40_000, Marks.nextDue(segs, 40_000, 19_000))
        // A film's credits are an edge of their own (their pill); an episode's are left out before ([Marks.skippable]).
        assertEquals(40_000, Marks.nextDue(segs, -1, 19_000))
        assertEquals(Long.MAX_VALUE, Marks.nextDue(listOf(intro), -1, 19_000))
    }
}
