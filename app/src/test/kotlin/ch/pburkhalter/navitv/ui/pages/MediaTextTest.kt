package ch.pburkhalter.navitv.ui.pages

import ch.pburkhalter.navitv.core.I18n
import ch.pburkhalter.navitv.core.ImageKind
import ch.pburkhalter.navitv.core.MediaItem
import ch.pburkhalter.navitv.core.MediaKind
import ch.pburkhalter.navitv.core.SeriesStatus
import ch.pburkhalter.navitv.core.t
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Ansehen's ways of writing (owner 2026-11-29, E3 and the drafts' cards): ages, years, positions, seasons. */
class MediaTextTest {
    @Before fun english() {
        val o = JSONObject(File("src/main/assets/i18n/en.json").readText())
        val texts = HashMap<String, String>()
        for (k in o.keys()) texts[k] = o.getString(k)
        for (field in listOf("texts", "fallback")) I18n::class.java.getDeclaredField(field).apply { isAccessible = true }.set(null, texts)
    }

    private class Item(
        override val year: Int = 0, override val status: SeriesStatus = SeriesStatus.UNKNOWN, override val endYear: Int = 0,
        override val progress: Float = 0f, override val remainingMinutes: Int = 0, override val seasonNumber: Int = 0,
        override val episodeNumber: Int = 0, override val name: String = "",
        override val kind: MediaKind = MediaKind.SERIES, override val played: Boolean = false, override val seasonCount: Int = 0,
        override val playCount: Int = 0, override val lastPlayedAt: Long = 0L, override val genres: List<String> = emptyList(),
    ) : MediaItem {
        override val id = "x"
        override val title = "X"
        override val subtitle = ""
        override val overview: String? = null
        override fun image(kind: ImageKind, maxWidth: Int): String? = null
    }

    @Test fun agesBecomeACalmFormOthersStayAsTheyAre() {
        for (raw in listOf("CH-12", "FSK-12", "FSK 12", "DE-12", "AT-12", "12", "12+", "ch-12", " CH-12 ")) {
            assertEquals(raw, t("media.age", 12), MediaText.age(raw))
        }
        assertEquals(t("media.age", 18), MediaText.age("18+"))
        assertEquals(t("media.age", 0), MediaText.age("CH-0"))
        for (raw in listOf("TV-MA", "PG-13", "R", "TV-14")) assertEquals(raw, MediaText.age(raw))
        for (raw in listOf(null, "", "NR", "Not Rated", "Unrated")) assertEquals("", MediaText.age(raw))
    }

    @Test fun yearsOfASeries() {
        assertEquals("2023–", MediaText.years(Item(2023, SeriesStatus.CONTINUING)))
        assertEquals("2019–2023", MediaText.years(Item(2019, SeriesStatus.ENDED, 2023)))
        assertEquals("2021", MediaText.years(Item(2021, SeriesStatus.ENDED, 2021)))
        assertEquals("2021", MediaText.years(Item(2021)))
        assertEquals("", MediaText.years(Item()))
    }

    @Test fun positionsAsThePlayerShowsThem() {
        assertEquals("39:10", MediaText.clock(2_350_000L))
        assertEquals("0:05", MediaText.clock(5_000L))
        assertEquals("1:05:10", MediaText.clock(3_910_000L))
    }

    @Test fun cardLines() {
        assertEquals(t("remaining", MediaText.runtime(42)), MediaText.left(Item(progress = 0.6f, remainingMinutes = 42)))
        assertEquals("", MediaText.left(Item(remainingMinutes = 42)))
        assertEquals(t("media.episode_code", 2, 4) + " · Lost City", MediaText.episodeLine(Item(seasonNumber = 2, episodeNumber = 4, name = "Lost City")))
        assertEquals("Lost City", MediaText.episodeLine(Item(name = "Lost City")))
        assertEquals(t("media.episodes", 5) + " · " + t("media.watched"), MediaText.seasonLine(5, 0))
        assertEquals(t("media.episodes", 5) + " · " + t("media.unplayed", 2), MediaText.seasonLine(5, 2))
        assertEquals(t("media.episode_one") + " · " + t("media.unplayed", 1), MediaText.seasonLine(1, 1))
        assertEquals("", MediaText.seasonLine(0, 0))
    }

    @Test fun watchedAgainAndAlike() {
        val now = java.time.Instant.parse("2026-11-29T12:00:00Z").toEpochMilli()
        assertEquals(t("media.all_seasons", 2), MediaText.watchedLine(Item(kind = MediaKind.SERIES, played = true, seasonCount = 2), now))
        assertEquals(t("media.all_watched"), MediaText.watchedLine(Item(kind = MediaKind.SERIES, played = true, seasonCount = 1), now))
        assertEquals(t("media.watched_twice"), MediaText.watchedLine(Item(kind = MediaKind.MOVIE, played = true, playCount = 2), now))
        assertEquals(t("media.watched_times", 3), MediaText.watchedLine(Item(kind = MediaKind.MOVIE, played = true, playCount = 3), now))
        val october = java.time.Instant.parse("2026-10-12T20:00:00Z").toEpochMilli()
        assertTrue(MediaText.watchedLine(Item(kind = MediaKind.MOVIE, played = true, playCount = 1, lastPlayedAt = october), now)
            .startsWith(t("media.watched_in", "").trim()))
        val earlier = java.time.Instant.parse("2025-06-01T20:00:00Z").toEpochMilli()
        assertEquals(t("media.watched_year", 2025), MediaText.watchedLine(Item(kind = MediaKind.MOVIE, played = true, lastPlayedAt = earlier), now))
        assertEquals("Drama · " + t("seasons", 2), MediaText.likeLine(Item(kind = MediaKind.SERIES, seasonCount = 2, genres = listOf("Drama"))))
        assertEquals("Drama · 2021", MediaText.likeLine(Item(kind = MediaKind.MOVIE, year = 2021, genres = listOf("Drama"))))
    }
}
