package ch.pburkhalter.navitv.api

import ch.pburkhalter.navitv.core.Genre
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaDetails
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.MediaPage
import ch.pburkhalter.navitv.core.Season
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** The library tools' answers keep the contract another agent builds against (docs/api.md → Library). */
class LibraryJsonTest {
    private val zurich = ZoneId.of("Europe/Zurich")
    private val yesterday = Instant.parse("2026-11-23T20:15:30.789Z").toEpochMilli()

    private class Item(
        override val id: String, override val title: String, override val kind: MediaKind, override val overview: String? = null,
        override val progress: Float = 0f, override val year: Int = 0, override val runtimeMinutes: Int = 0, override val rating: Float = 0f,
        override val genres: List<String> = emptyList(), override val played: Boolean = false, override val unplayedCount: Int = 0,
        override val lastPlayedAt: Long = 0L, override val name: String = title, override val seriesName: String? = null,
        override val seasonNumber: Int = 0, override val episodeNumber: Int = 0,
    ) : MediaItem {
        override val subtitle = ""
        override val remainingMinutes = 0
        override fun image(kind: ImageKind, maxWidth: Int): String? = "http://server/must-not-show"
    }

    private val movie = Item("m1", "Orion", MediaKind.MOVIE, overview = "Ein Signal aus der Tiefe.", progress = 0.624f, year = 2021,
        runtimeMinutes = 118, rating = 7.83f, genres = listOf("Drama", "Science-Fiction"), lastPlayedAt = yesterday)
    private val series = Item("s1", "Aurora", MediaKind.SERIES, progress = 8f / 15f, year = 2025, rating = 8f, played = false, unplayedCount = 7)
    // Jellyfin: an episode's title is its series, its name its own.
    private val episode = Item("e1", "Aurora", MediaKind.EPISODE, name = "Ferne Sterne", seriesName = "Aurora", seasonNumber = 2,
        episodeNumber = 4, progress = 0.42f, lastPlayedAt = yesterday)

    private fun JSONObject.keySet() = keys().asSequence().toSet()

    @Test fun aPageOfTitles() {
        val o = LibraryJson.page(MediaPage(listOf(movie, series), 42), zurich)
        assertEquals(setOf("total", "items"), o.keySet())
        assertEquals(42, o.getInt("total"))
        val m = o.getJSONArray("items").getJSONObject(0)
        assertEquals(setOf("itemId", "kind", "title", "year", "genres", "rating", "runtimeMinutes", "overview", "played",
            "progressPercent", "unplayedEpisodes", "lastPlayed"), m.keySet())
        assertEquals("m1", m.getString("itemId"))
        assertEquals("movie", m.getString("kind"))
        assertEquals("Orion", m.getString("title"))
        assertEquals(2021, m.getInt("year"))
        assertEquals(listOf("Drama", "Science-Fiction"), m.getJSONArray("genres").let { a -> (0 until a.length()).map { a.getString(it) } })
        assertEquals(7.8, m.getDouble("rating"), 0.0)
        assertEquals(118, m.getInt("runtimeMinutes"))
        assertEquals(62, m.getInt("progressPercent"))
        assertTrue(m.isNull("unplayedEpisodes"))
        // The box's local time with its offset, to the second.
        assertEquals("2026-11-23T21:15:30+01:00", m.getString("lastPlayed"))
        val s = o.getJSONArray("items").getJSONObject(1)
        assertEquals("series", s.getString("kind"))
        assertEquals(7, s.getInt("unplayedEpisodes"))
        assertEquals(53, s.getInt("progressPercent"))
        assertFalse(s.getBoolean("played"))
        for (k in listOf("runtimeMinutes", "overview", "lastPlayed")) assertTrue("$k unknown is null", s.isNull(k))
        assertFalse("no pictures", o.toString().contains("must-not-show"))
    }

    @Test fun unknownFactsAreNull() {
        val bare = LibraryJson.item(Item("x", "X", MediaKind.MOVIE), zurich, LibraryJson.OVERVIEW)
        for (k in listOf("year", "rating", "runtimeMinutes", "overview", "progressPercent", "lastPlayed", "unplayedEpisodes")) {
            assertTrue("$k is null", bare.has(k) && bare.isNull(k))
        }
        assertEquals(0, bare.getJSONArray("genres").length())
    }

    @Test fun overviewsAreCutInListsAndWholeInDetails() {
        val long = (1..80).joinToString(" ") { "Wort$it" }
        val cut = LibraryJson.item(Item("x", "X", MediaKind.MOVIE, overview = long), zurich, LibraryJson.OVERVIEW).getString("overview")
        assertTrue(cut.length <= LibraryJson.OVERVIEW)
        assertTrue(cut.endsWith("…"))
        assertTrue("whole words", long.startsWith(cut.removeSuffix("…")) && long[cut.length - 1] == ' ')
        assertEquals("Zwei Zeilen.", LibraryJson.cut("Zwei\n  Zeilen.", 200))
        val d = LibraryJson.details(MediaDetails(Item("x", "X", MediaKind.MOVIE, overview = long)), null, zurich)
        assertEquals(long, d.getString("overview"))
    }

    @Test fun continueWatching() {
        val a: JSONArray = LibraryJson.continueList(listOf(episode, movie), zurich)
        val e = a.getJSONObject(0)
        assertEquals(setOf("itemId", "kind", "title", "series", "season", "episode", "progressPercent", "lastPlayed"), e.keySet())
        assertEquals("episode", e.getString("kind"))
        assertEquals("Ferne Sterne", e.getString("title"))
        assertEquals("Aurora", e.getString("series"))
        assertEquals(2, e.getInt("season"))
        assertEquals(4, e.getInt("episode"))
        assertEquals(42, e.getInt("progressPercent"))
        val m = a.getJSONObject(1)
        assertEquals("Orion", m.getString("title"))
        for (k in listOf("series", "season", "episode")) assertTrue("$k of a movie is null", m.has(k) && m.isNull(k))
    }

    @Test fun detailsOfASeries() {
        val d = MediaDetails(series, listOf("Drama", "Abenteuer"), seasons = listOf(
            Season("se1", "s1", 1, "Staffel 1", episodeCount = 5, unplayedCount = 0),
            Season("se2", "s1", 2, "Staffel 2", episodeCount = 5, unplayedCount = 2),
            Season("se3", "s1", 3, "Staffel 3"),
        ))
        val o = LibraryJson.details(d, episode, zurich)
        assertEquals(setOf("itemId", "kind", "title", "year", "genres", "rating", "runtimeMinutes", "overview", "played",
            "progressPercent", "unplayedEpisodes", "seasons", "nextUp"), o.keySet())
        assertEquals(2, o.getJSONArray("genres").length())
        val seasons = o.getJSONArray("seasons")
        assertEquals(3, seasons.length())
        val s2 = seasons.getJSONObject(1)
        assertEquals(setOf("id", "number", "episodeCount", "unplayed"), s2.keySet())
        assertEquals("se2", s2.getString("id"))
        assertEquals(2, s2.getInt("number"))
        assertEquals(5, s2.getInt("episodeCount"))
        assertEquals(2, s2.getInt("unplayed"))
        assertEquals(0, seasons.getJSONObject(0).getInt("unplayed"))
        // Counts the library does not know: null, not 0.
        assertTrue(seasons.getJSONObject(2).isNull("episodeCount") && seasons.getJSONObject(2).isNull("unplayed"))
        val next = o.getJSONObject("nextUp")
        assertEquals(setOf("itemId", "season", "episode", "title"), next.keySet())
        assertEquals("e1", next.getString("itemId"))
        assertEquals("Ferne Sterne", next.getString("title"))
        assertEquals(2, next.getInt("season"))
        assertEquals(4, next.getInt("episode"))
    }

    @Test fun detailsOfAMovie() {
        val o = LibraryJson.details(MediaDetails(movie, listOf("Drama")), null, zurich)
        assertTrue(o.has("seasons") && o.isNull("seasons"))
        assertTrue(o.has("nextUp") && o.isNull("nextUp"))
        assertFalse(o.has("lastPlayed"))
        assertEquals("Ein Signal aus der Tiefe.", o.getString("overview"))
    }

    @Test fun genres() {
        val o = LibraryJson.genres(listOf(Genre("g1", "Komödie", "http://server/must-not-show")))
        val g = o.getJSONArray("genres").getJSONObject(0)
        assertEquals(setOf("id", "name"), g.keySet())
        assertEquals("Komödie", g.getString("name"))
    }
}
