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
            assertEquals(eps.count { !it.played }, season.unplayedCount)
        }
        assertEquals(aurora.unplayedCount, DemoLibrary.seasons(aurora.id).sumOf { it.unplayedCount })
    }

    @Test fun theRowsToContinueAsDrawn() {
        DemoLibrary.forget()
        // a1: every started movie, the last watched first.
        val started = DemoLibrary.items(MediaQuery(MediaKind.MOVIE, MediaSort.PLAYED, resumable = true, limit = 100)).items
        assertEquals(listOf("Orion", "Nebelpfad", "Eiswind", "Lichtfall", "Das Archiv"), started.take(5).map { it.title })
        assertTrue(started.all { it.positionMs > 0 && it.remainingMinutes > 0 })
        // a2: the next episode of each series being watched.
        val next = DemoLibrary.nextUpList(100)
        assertEquals(listOf("Aurora" to (2 to 4), "Nordlicht" to (1 to 3), "Still Water" to (2 to 1), "Monolith" to (1 to 6),
            "Hafenstadt" to (2 to 2)), next.take(5).map { it.seriesName to (it.seasonNumber to it.episodeNumber) })
        assertTrue(next[0].progress > 0f && next[1].progress == 0f)
    }

    @Test fun removedFromTheRowsToContinue() {
        DemoLibrary.forget()
        val q = MediaQuery(MediaKind.MOVIE, MediaSort.PLAYED, resumable = true, limit = 100)
        val orion = DemoLibrary.items(q).items.first()
        DemoLibrary.resetProgress(orion.id)
        assertTrue(DemoLibrary.items(q).items.none { it.id == orion.id })
        assertTrue("its watched state stays", !orion.played)
        val first = DemoLibrary.nextUpList(100).first()
        DemoLibrary.hideNextUp(first.seriesId!!, first.id)
        assertTrue(DemoLibrary.nextUpList(100).none { it.seriesId == first.seriesId })
        // Another episode next: the series is back.
        DemoLibrary.setPlayed(first.id, true)
        assertEquals(first.seriesId, DemoLibrary.nextUpList(100).first().seriesId)
        DemoLibrary.forget()
    }

    @Test fun watchedMarksForEpisodesSeasonsAndSeries() {
        DemoLibrary.forget()
        val seasons = DemoLibrary.seasons("s0")
        assertEquals(listOf(true, false, false), seasons.map { it.played })
        assertEquals(listOf(0, 2, 5), seasons.map { it.unplayedCount })
        DemoLibrary.setPlayed(seasons[2].id, true)
        assertTrue(DemoLibrary.seasons("s0")[2].played)
        DemoLibrary.setPlayed(seasons[0].id, false)
        assertEquals(5, DemoLibrary.seasons("s0")[0].unplayedCount)
        DemoLibrary.setPlayed("s0", true)
        val aurora = DemoLibrary.details("s0")!!
        assertTrue(aurora.item.played)
        assertEquals(0, aurora.item.unplayedCount)
        assertEquals(null, DemoLibrary.nextUp("s0"))
        DemoLibrary.setPlayed("s0", false)
        assertEquals(15, DemoLibrary.details("s0")!!.item.unplayedCount)
        assertEquals("the first episode is next", 1 to 1, DemoLibrary.nextUp("s0")!!.let { it.seasonNumber to it.episodeNumber })
        // A mark forgets the position, as Jellyfin does.
        val started = DemoLibrary.nextUpList(100).first { it.progress > 0f }
        DemoLibrary.setPlayed(started.id, false)
        assertEquals(0f, DemoLibrary.episodes(started.seriesId!!, null).first { it.id == started.id }.progress)
        DemoLibrary.forget()
    }

    @Test fun seriesDetailsCarryThePhaseOneFacts() {
        DemoLibrary.forget()
        val d = DemoLibrary.details("s0")!!
        assertEquals(4, d.upcoming!!.seasonNumber)
        assertTrue(d.upcoming!!.premiereAt > System.currentTimeMillis())
        assertTrue(d.seasons.all { it.image != null })
        assertTrue(d.item.ageRating != null)
        val echoes = DemoLibrary.details("m0")!!
        assertEquals(1, echoes.trailers.size)
        assertTrue(DemoLibrary.details("m1")!!.trailers.isEmpty())
    }

    @Test fun phaseTwoRowsPeopleCollectionsStudiosAndFilters() {
        DemoLibrary.forget()
        // a5: the title finished last and titles like it; a6: what was watched, the last first.
        assertEquals("Aurora", DemoLibrary.lastFinished(MediaKind.SERIES)!!.title)
        val film = DemoLibrary.lastFinished(MediaKind.MOVIE)!!
        assertTrue(film.played)
        val like = DemoLibrary.similar(film.id, 20)
        assertTrue(like.isNotEmpty() && like.none { it.id == film.id })
        val again = DemoLibrary.items(MediaQuery(MediaKind.MOVIE, MediaSort.PLAYED, played = true)).items
        assertTrue(again.isNotEmpty() && again.all { it.played })
        assertTrue(again.zipWithNext().all { (a, b) -> a.lastPlayedAt >= b.lastPlayedAt })
        // e2: Aurora's cast, a person's page with the titles they are in.
        val cast = DemoLibrary.details("s0")!!.people
        assertEquals("Lena Varga", cast[0].name)
        assertEquals("Mara Venn", cast[0].role)
        val person = DemoLibrary.person(cast[0].id)!!
        assertTrue(person.titles.any { it.id == "s0" })
        assertEquals("Mara Venn", person.roles["s0"])
        // e5: Orion and its sequels in order.
        val orion = DemoLibrary.details("m1")!!.collection!!
        assertEquals(1 to 3, orion.index to orion.count)
        assertEquals(listOf(2021, 2023, 2025), DemoLibrary.collection(orion.id).map { it.year })
        // e6: Echoes' extras play like any item.
        assertEquals(4, DemoLibrary.details("m0")!!.extras.size)
        // f5: studios by count, a studio's titles.
        val studios = DemoLibrary.studios(MediaKind.MOVIE)
        assertTrue(studios.zipWithNext().all { (a, b) -> a.count >= b.count })
        assertEquals(studios[0].count, DemoLibrary.items(MediaQuery(MediaKind.MOVIE, studio = studios[0].id)).total)
        // f1: the new filters.
        assertTrue(DemoLibrary.items(MediaQuery(MediaKind.MOVIE, uhd = true)).total in 1 until 38)
        assertTrue(DemoLibrary.items(MediaQuery(MediaKind.MOVIE, audioLanguage = "eng")).items.isNotEmpty())
        val ages = DemoLibrary.ageRatings(MediaKind.MOVIE)
        assertTrue("CH-12" in ages)
        assertTrue(DemoLibrary.items(MediaQuery(MediaKind.MOVIE, ageRatings = listOf("CH-12"), limit = 100)).items.all { it.ageRating == "CH-12" })
    }
}
