package ch.pburkhalter.navitv.ui.focus

import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.Season
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The details' Folgen tab (owner 2026-12-06, variant E): its list with the seasons' heads, the marks and their question. */
class EpisodeLogicTest {
    private class Ep(
        override val seasonNumber: Int, override val episodeNumber: Int, override val played: Boolean = false,
        override val progress: Float = 0f, override val positionMs: Long = 0L,
    ) : MediaItem {
        override val id = "e$seasonNumber.$episodeNumber"
        override val title = "S"
        override val subtitle = ""
        override val overview: String? = null
        override val remainingMinutes = 0
        override val kind = MediaKind.EPISODE
        override fun image(kind: ImageKind, maxWidth: Int): String? = null
    }

    private fun season(n: Int, count: Int) = Season("s$n", "x", n, "Staffel $n", count)

    /** Three seasons like the demo's: the first watched, the second three watched and the fourth started, the third new. */
    private val eps = (1..5).map { Ep(1, it, played = true) } +
        (1..3).map { Ep(2, it, played = true) } + Ep(2, 4, progress = 0.6f, positionMs = 1_786_000L) + Ep(2, 5) +
        (1..4).map { Ep(3, it) }
    private val groups = EpisodeLogic.group(listOf(season(1, 5), season(2, 5), season(3, 4)), eps)

    private fun shape(entries: List<EpisodeEntry>) = entries.joinToString(" ") {
        when (it) { is EpisodeEntry.Head -> "S${it.season.number}"; is EpisodeEntry.Episode -> it.item.id.removePrefix("e") }
    }

    @Test fun everySeasonHasItsHeadBeforeItsEpisodes() {
        val l = EpisodeLogic.arrange(groups, hideSeen = false, newestFirst = false)
        assertEquals("S1 1.1 1.2 1.3 1.4 1.5 S2 2.1 2.2 2.3 2.4 2.5 S3 3.1 3.2 3.3 3.4", shape(l))
        assertFalse(groups[1].complete)
        assertTrue(groups[0].complete)
        assertEquals(3, groups[1].watched)
        assertEquals("e2.4", groups[1].started?.id)
    }

    @Test fun hidingTheWatchedDropsAWholeSeasonAndNewestFirstTurnsAllRound() {
        assertEquals("S2 2.4 2.5 S3 3.1 3.2 3.3 3.4", shape(EpisodeLogic.arrange(groups, hideSeen = true, newestFirst = false)))
        assertEquals("S3 3.4 3.3 3.2 3.1 S2 2.5 2.4", shape(EpisodeLogic.arrange(groups, hideSeen = true, newestFirst = true)))
        assertEquals("S3 3.4 3.3 3.2 3.1 S2 2.5 2.4 2.3 2.2 2.1 S1 1.5 1.4 1.3 1.2 1.1",
            shape(EpisodeLogic.arrange(groups, hideSeen = false, newestFirst = true)))
        assertEquals(listOf("e2.5", "e2.4"), EpisodeLogic.shown(groups[1], hideSeen = true, newestFirst = true).map { it.id })
    }

    @Test fun anEpisodeWithoutAKnownSeasonGetsAHeadOfItsOwn() {
        val g = EpisodeLogic.group(listOf(season(1, 1)), listOf(Ep(1, 1), Ep(0, 1)))
        assertEquals(listOf(1, 0), g.map { it.season.number })
        assertEquals(1, g[1].episodes.size)
    }

    @Test fun folgenStartsOnTheNextEpisodeAndLeftRightJumpSeasons() {
        val l = EpisodeLogic.arrange(groups, hideSeen = false, newestFirst = false)
        val next = eps.first { it.id == "e2.4" }
        val at = EpisodeLogic.startLine(l, next)
        assertEquals("e2.4", (l[at] as EpisodeEntry.Episode).item.id)
        assertEquals("e3.1", (l[EpisodeLogic.seasonJump(l, at, 1)] as EpisodeEntry.Episode).item.id)
        assertEquals("e1.1", (l[EpisodeLogic.seasonJump(l, at, -1)] as EpisodeEntry.Episode).item.id)
        assertEquals(-1, EpisodeLogic.seasonJump(l, 1, -1))
        assertEquals(-1, EpisodeLogic.seasonJump(l, l.size - 1, 1))
        // From a head too; without a next episode: the first one not watched.
        assertEquals("e3.1", (l[EpisodeLogic.seasonJump(l, EpisodeLogic.headOf(l, 1), 1)] as EpisodeEntry.Episode).item.id)
        assertEquals("e2.4", (l[EpisodeLogic.startLine(l, null)] as EpisodeEntry.Episode).item.id)
    }

    @Test fun bisHierMarksWhatIsLeftUpToTheEpisodeAndAsksOnlyForMoreThanOneOrAPosition() {
        // S2 F4: only F4 changes, but it loses its position: asked.
        val f4 = EpisodeLogic.upTo(eps, eps.first { it.id == "e2.4" })
        assertEquals(listOf("e2.4"), f4.episodes.map { it.id })
        assertEquals(1, f4.positions.size)
        assertTrue(f4.asks)
        // S2 F5 after it: F4 and F5.
        assertTrue(EpisodeLogic.upTo(eps, eps.first { it.id == "e2.5" }).asks)
        // One episode without a position: at once.
        val one = EpisodeLogic.change(listOf(eps.first { it.id == "e3.1" }), played = true)
        assertFalse(one.asks)
        assertFalse(one.empty)
        // Already watched: nothing changes.
        assertTrue(EpisodeLogic.upTo(eps, eps.first { it.id == "e1.3" }).empty)
        // Unmarking forgets no position.
        val off = EpisodeLogic.change(groups[1].episodes, played = false)
        assertEquals(3, off.episodes.size)
        assertTrue(off.positions.isEmpty())
    }

    @Test fun aWholeSeasonGoesAsOneCallTheRestOneByOne() {
        val all = EpisodeLogic.upTo(eps, eps.first { it.id == "e3.4" })
        assertEquals(listOf("s3", "e2.4", "e2.5"), EpisodeLogic.calls(groups, all))
    }

    @Test fun theToastNamesTheNextEpisodeAfterTheMark() {
        val marked = groups[1].episodes.filter { !it.played }.map { it.id }
        assertEquals("e3.1", EpisodeLogic.nextAfter(eps, marked)?.id)
        assertNull(EpisodeLogic.nextAfter(eps, groups[2].episodes.map { it.id }))
    }

    @Test fun aSeasonsBarCountsItsWatchedEpisodesAndTheStartedOnesPart() {
        assertEquals(1f, EpisodeLogic.seasonProgress(groups[0]), 0.001f)
        assertEquals((3 + 0.6f) / 5, EpisodeLogic.seasonProgress(groups[1]), 0.001f)
        assertEquals(0f, EpisodeLogic.seasonProgress(groups[2]), 0.001f)
        // A season the library knows without its episodes: nothing to count.
        assertEquals(0f, EpisodeLogic.seasonProgress(SeasonGroup(Season("s9", "x", 9, "", 0), emptyList())), 0.001f)
    }

    @Test fun staffelnFitsAsManyCardsAsTheRoomTakesAndEndsOnItsEdge() {
        // Beside the details: five cards of 168 in 936 (24 apart); across the content's width: nine, the gaps wider.
        val (beside, gap) = EpisodeLogic.columns(936f, 168f, 24f)
        assertEquals(5, beside)
        assertEquals(24f, gap, 0.001f)
        val (across, wide) = EpisodeLogic.columns(1728f, 168f, 24f)
        assertEquals(9, across)
        assertEquals(1728f, across * 168f + (across - 1) * wide, 0.001f)
        assertEquals(1, EpisodeLogic.columns(100f, 168f, 24f).first)
    }

    @Test fun aSeasonsStateInWords() {
        val o = org.json.JSONObject(java.io.File("src/main/assets/i18n/en.json").readText())
        val texts = HashMap<String, String>()
        for (k in o.keys()) texts[k] = o.getString(k)
        for (field in listOf("texts", "fallback")) ch.pburkhalter.navitv.core.I18n::class.java.getDeclaredField(field).apply { isAccessible = true }.set(null, texts)
        assertEquals("5 of 5 watched", SeasonWords.state(groups[0]))
        assertEquals("3 of 5 watched · E4 started", SeasonWords.state(groups[1]))
        assertEquals("4 episodes · new", SeasonWords.state(groups[2]))
        assertEquals("5 episodes · watched", SeasonWords.card(groups[0]))
        assertEquals("3 of 5 watched", SeasonWords.card(groups[1]))
        assertEquals("5 episodes · 3 watched · E4 started", SeasonWords.info(groups[1]))
        // A card always has its name: the library's, else „Season 3“, season 0 „Specials“ (a name of blanks is none).
        assertEquals("Staffel 2", SeasonWords.name(Season("s2", "x", 2, "Staffel 2")))
        assertEquals("Season 3", SeasonWords.name(Season("s3", "x", 3, " ")))
        assertEquals("Specials", SeasonWords.name(Season("", "x", 0, "")))
        // The groups the library's seasons do not know (Jellyfin's specials without their season) are named too.
        val extra = EpisodeLogic.group(listOf(season(1, 1)), listOf(Ep(1, 1), Ep(0, 1)))
        assertEquals(listOf("Staffel 1", "Specials"), extra.map { SeasonWords.name(it.season) })
        assertEquals("1 episode · new", SeasonWords.card(extra[1]))
    }

    @Test fun fewSeasonsFillTheRowWithLargerCardsManyKeepTheDenseGrid() {
        // Without the details (1728 px): twelve seasons nine a row at 168, spread to the edge.
        val many = EpisodeLogic.cardShape(1728f, 12)
        assertEquals(9, many.columns)
        assertEquals(168f, many.picW, 0.001f)
        assertEquals(1728f, 9 * many.picW + 8 * many.gap, 0.001f)
        assertEquals(252f + 72f, many.cellH, 0.001f)
        // Two or three seasons: the large card (280 × 420) with its larger lines, 24 apart from the left.
        val two = EpisodeLogic.cardShape(1728f, 2)
        assertEquals(2, two.columns)
        assertEquals(280f, two.picW, 0.001f)
        assertEquals(420f, two.picH, 0.001f)
        assertEquals(420f + 86f, two.cellH, 0.001f)
        assertEquals(24f, two.gap, 0.001f)
        // Six to eight: as large as the row takes, ending on its edge.
        val seven = EpisodeLogic.cardShape(1728f, 7)
        assertEquals(7, seven.columns)
        assertEquals(1728f, 7 * seven.picW + 6 * seven.gap, 0.001f)
        assertTrue(seven.picW > 168f && seven.picW < 280f)
        // Beside the details (936 px): three seasons large, four between, five and more the dense five a row.
        assertEquals(280f, EpisodeLogic.cardShape(936f, 3).picW, 0.001f)
        assertEquals(216f, EpisodeLogic.cardShape(936f, 4).picW, 0.001f)
        assertEquals(5, EpisodeLogic.cardShape(936f, 5).columns)
        assertEquals(168f, EpisodeLogic.cardShape(936f, 12).picW, 0.001f)
        // Nothing yet: the dense grid. On a screen of another scale everything scales with it.
        assertEquals(168f, EpisodeLogic.cardShape(1728f, 0).picW, 0.001f)
        val half = EpisodeLogic.cardShape(864f, 2, unit = 0.5f)
        assertEquals(140f, half.picW, 0.001f)
        assertEquals(210f + 43f, half.cellH, 0.001f)
    }

    @Test fun aSeasonsConsecutiveEpisodesReadAsARun() {
        assertEquals(4..5, EpisodeLogic.run(groups[1].episodes.drop(3)))
        assertNull(EpisodeLogic.run(listOf(eps[0], eps[2])))
        assertNull(EpisodeLogic.run(listOf(eps[4], eps[5])))
    }
}
