package ch.pburkhalter.navitv.content

import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaQuery
import ch.pburkhalter.navitv.core.MediaSort
import ch.pburkhalter.navitv.ui.pages.Letters
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * The demo library answers the overviews' queries like a server (docs/design.md → Overview views): filters, both
 * directions of each sort, pages, and the A–Z jump's count, which must land on the letter's first title of the list.
 */
class DemoLibraryTest {
    @Before fun english() {
        val o = JSONObject(File("src/main/assets/i18n/en.json").readText())
        val texts = HashMap<String, String>()
        for (k in o.keys()) texts[k] = o.getString(k)
        for (field in listOf("texts", "fallback")) I18n::class.java.getDeclaredField(field).apply { isAccessible = true }.set(null, texts)
    }

    /** Every title of [q], page by page (60 a page, like the overview asks). */
    private fun all(q: MediaQuery): List<MediaItem> {
        val out = ArrayList<MediaItem>()
        var start = 0
        do {
            val p = DemoLibrary.items(q.copy(start = start, limit = 60))
            out += p.items
            start += 60
        } while (start < p.total)
        return out
    }

    @Test fun theLetterJumpLandsOnTheFirstTitleOfTheLetter() {
        for (kind in listOf(MediaKind.MOVIE, MediaKind.SERIES)) for (reversed in listOf(false, true)) {
            val q = MediaQuery(kind, MediaSort.NAME, reversed = reversed)
            val list = all(q)
            for (letter in Letters.ALL) {
                val bound = Letters.bound(letter, reversed)
                val i = if (bound == null) 0 else Letters.index(DemoLibrary.items(q.copy(nameLessThan = bound, limit = 1)).total, list.size, reversed)
                val first = list.indexOfFirst { Letters.of(it.title) == letter }
                if (first >= 0) assertEquals("$kind ${if (reversed) "Z–A" else "A–Z"} $letter", first, i)
                else {
                    // No title with the letter: the jump lands where it would be (the next title on, or the end).
                    assertTrue(i in 0..list.size)
                }
            }
        }
    }

    @Test fun sortsTurnRoundAndFiltersFilter() {
        val byName = all(MediaQuery(MediaKind.MOVIE, MediaSort.NAME)).map { it.id }
        assertEquals(byName.reversed(), all(MediaQuery(MediaKind.MOVIE, MediaSort.NAME, reversed = true)).map { it.id })
        val newest = all(MediaQuery(MediaKind.MOVIE, MediaSort.ADDED))
        assertTrue(newest.zipWithNext().all { (a, b) -> a.addedAt >= b.addedAt })
        val oldest = all(MediaQuery(MediaKind.MOVIE, MediaSort.ADDED, reversed = true))
        assertTrue(oldest.zipWithNext().all { (a, b) -> a.addedAt <= b.addedAt })
        val unwatched = all(MediaQuery(MediaKind.SERIES, unplayed = true))
        assertTrue(unwatched.isNotEmpty() && unwatched.none { it.played })
        val started = all(MediaQuery(MediaKind.SERIES, resumable = true))
        assertTrue(started.isNotEmpty() && started.all { it.progress > 0f && !it.played && it.unplayedCount > 0 })
        val year = DemoLibrary.years(MediaKind.MOVIE).first()
        assertTrue(all(MediaQuery(MediaKind.MOVIE, year = year)).all { it.year == year })
        assertEquals(DemoLibrary.years(MediaKind.MOVIE).sortedDescending(), DemoLibrary.years(MediaKind.MOVIE))
        // A series has its seasons and a rating; some titles are new.
        val s = all(MediaQuery(MediaKind.SERIES)).first { it.title == "Aurora" }
        assertEquals(3, s.seasonCount)
        assertTrue(s.rating > 0f)
        assertTrue(all(MediaQuery(MediaKind.MOVIE)).any { System.currentTimeMillis() - it.addedAt < 14 * 24 * 3600_000L })
    }

    @Test fun theAgentsSearchesAnswerLikeAServer() {
        // A text over movies and series together; filters on both kinds.
        val hits = all(MediaQuery(MediaKind.OTHER, search = "or"))
        assertTrue(hits.isNotEmpty() && hits.all { it.title.contains("or", ignoreCase = true) })
        assertTrue(hits.any { it.kind == MediaKind.MOVIE } && hits.any { it.kind == MediaKind.SERIES })
        assertTrue(all(MediaQuery(MediaKind.OTHER, unplayed = true, genre = "Komödie")).all { !it.played && "Komödie" in it.genres })
        // The last watched first; never watched at the end.
        val played = all(MediaQuery(MediaKind.SERIES, MediaSort.PLAYED))
        assertEquals("Aurora", played.first().title)
        assertTrue(played.zipWithNext().all { (a, b) -> a.lastPlayedAt >= b.lastPlayedAt })
        assertTrue(DemoLibrary.continueWatching(1).single().lastPlayedAt > 0)
        // A season's episodes and the unwatched ones, as its episode list says.
        val aurora = played.first()
        for (season in DemoLibrary.seasons(aurora.id)) {
            val eps = DemoLibrary.episodes(aurora.id, season.id)
            assertEquals(eps.size, season.episodeCount)
            assertEquals(eps.count { it.progress < 1f }, season.unplayedCount)
        }
        assertEquals(aurora.unplayedCount, DemoLibrary.seasons(aurora.id).sumOf { it.unplayedCount })
    }
}
